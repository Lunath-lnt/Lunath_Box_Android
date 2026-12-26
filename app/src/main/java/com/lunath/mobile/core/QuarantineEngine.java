package com.lunath.mobile.core;

import com.google.gson.Gson;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * Soft-delete isolation bin with manifest.json persistence, reconciliation and full undo.
 * Pure java.io so it runs identically in JVM unit tests and on Android.
 */
public class QuarantineEngine {
    public static final String MANIFEST_NAME = "manifest.json";
    private static final Gson GSON = new Gson();

    public static class Item {
        public String originalPath;
        public String storedPath;
        public String name;
        public long size;
        public long lastModified;

        public Item() {
        }

        public Item(String originalPath, String storedPath, String name, long size, long lastModified) {
            this.originalPath = originalPath;
            this.storedPath = storedPath;
            this.name = name;
            this.size = size;
            this.lastModified = lastModified;
        }
    }

    public static class Manifest {
        public String batchId;
        public long createdAt;
        public long estimatedBytes;
        public List<Item> items = new ArrayList<>();
    }

    public static class Result {
        public long estimatedBytes;
        public long actualFreedBytes;
        public int selectedCount;
        public int movedCount;
        public int skippedCount;
        public int failedCount;
        public String batchDirPath;
        public boolean restoredOk;

        public boolean isBalanced() {
            return selectedCount == movedCount + skippedCount + failedCount
                    && actualFreedBytes <= estimatedBytes;
        }
    }

    public interface Mover {
        boolean moveFile(File from, File to) throws IOException;
    }

    private final Mover mover;

    public QuarantineEngine() {
        this.mover = null;
    }

    public QuarantineEngine(Mover mover) {
        this.mover = mover;
    }

    public static Manifest readManifest(File batchDir) throws IOException {
        File mf = new File(batchDir, MANIFEST_NAME);
        byte[] bytes = readBytes(mf);
        return GSON.fromJson(new String(bytes, StandardCharsets.UTF_8), Manifest.class);
    }

    public static void writeManifest(File batchDir, Manifest manifest) throws IOException {
        if (!batchDir.exists() && !batchDir.mkdirs()) {
            throw new IOException("Cannot create quarantine dir");
        }
        File tmp = new File(batchDir, MANIFEST_NAME + ".tmp");
        byte[] data = GSON.toJson(manifest).getBytes(StandardCharsets.UTF_8);
        try (FileOutputStream out = new FileOutputStream(tmp)) {
            out.write(data);
            out.flush();
        }
        File target = new File(batchDir, MANIFEST_NAME);
        if (target.exists() && !target.delete()) {
            throw new IOException("Cannot replace manifest");
        }
        if (!tmp.renameTo(target)) {
            throw new IOException("Cannot commit manifest");
        }
    }

    /**
     * Moves pre-filtered candidate files into batchDir and writes manifest.json.
     * Files that fail safety check are counted as skipped; IO failures as failed.
     */
    public Result isolate(List<File> candidates, File allowedRoot, String ownPackage,
                          File quarantineRoot, String batchId, PathSafetyGuard guard, long nowMs) {
        Result r = new Result();
        r.selectedCount = candidates == null ? 0 : candidates.size();
        File batchDir = new File(quarantineRoot, batchId);
        Manifest mf = new Manifest();
        mf.batchId = batchId;
        mf.createdAt = nowMs;

        if (candidates != null) {
            for (int i = 0; i < candidates.size(); i++) {
                File src = candidates.get(i);
                long estSize = src != null && src.exists() ? src.length() : 0L;
                if (guard != null && !guard.isCleanable(src, allowedRoot, ownPackage, nowMs)) {
                    r.skippedCount++;
                    continue;
                }
                if (!src.exists() || !src.isFile()) {
                    r.skippedCount++;
                    continue;
                }
                r.estimatedBytes += estSize;
                long origMtime = src.lastModified();
                File dst = new File(batchDir, "item_" + i + "_" + safeStoredName(src.getName()));
                boolean ok = false;
                try {
                    if (!batchDir.exists() && !batchDir.mkdirs()) {
                        throw new IOException("mkdir failed");
                    }
                    if (mover != null) {
                        ok = mover.moveFile(src, dst) && dst.exists() && dst.length() == estSize;
                    } else {
                        ok = moveWithFallback(src, dst, estSize);
                    }
                } catch (IOException ignored) {
                    ok = false;
                }
                if (ok) {
                    mf.items.add(new Item(src.getAbsolutePath(), dst.getAbsolutePath(),
                            src.getName(), estSize, origMtime));
                    r.movedCount++;
                    r.actualFreedBytes += estSize;
                } else {
                    r.failedCount++;
                    if (dst.exists()) {
                        dst.delete();
                    }
                }
            }
        }
        r.batchDirPath = batchDir.getAbsolutePath();
        try {
            writeManifest(batchDir, mf);
        } catch (IOException ignored) {
        }
        return r;
    }

    public Result undoBatch(File batchDir) throws IOException {
        Manifest mf = readManifest(batchDir);
        Result r = new Result();
        r.batchDirPath = batchDir.getAbsolutePath();
        r.selectedCount = mf.items.size();
        r.estimatedBytes = mf.estimatedBytes;
        int restoredCount = 0;
        for (Item item : mf.items) {
            File stored = new File(item.storedPath);
            File dest = new File(item.originalPath);
            if (!stored.exists()) {
                // Already restored or missing: if original exists with exact size count as restored
                if (dest.exists() && dest.length() == item.size) {
                    r.actualFreedBytes += 0;
                    r.skippedCount++;
                    continue;
                }
                r.failedCount++;
                continue;
            }
            try {
                if (!dest.getParentFile().exists()) {
                    dest.getParentFile().mkdirs();
                }
                if (dest.exists()) {
                    dest = uniqueSibling(dest.getParentFile(), item.name);
                }
                boolean ok = moveWithFallback(stored, dest, item.size);
                if (ok && item.lastModified > 0) {
                    dest.setLastModified(item.lastModified);
                }
                if (ok && dest.length() == item.size) {
                    restoredCount++;
                    r.movedCount++;
                } else {
                    r.failedCount++;
                }
            } catch (IOException e) {
                r.failedCount++;
            }
        }
        r.restoredOk = r.failedCount == 0 && (restoredCount + r.skippedCount == mf.items.size());
        if (r.restoredOk) {
            deleteDirectoryContents(batchDir);
            batchDir.delete();
        } else {
            try {
                mf.estimatedBytes = r.estimatedBytes;
                List<Item> remain = new ArrayList<>();
                for (Item item : mf.items) {
                    File st = new File(item.storedPath);
                    if (st.exists()) {
                        remain.add(item);
                    }
                }
                mf.items = remain;
                writeManifest(batchDir, mf);
            } catch (IOException ignored) {
            }
        }
        return r;
    }

    public static void emptyBin(File quarantineRoot) throws IOException {
        if (!quarantineRoot.exists()) {
            return;
        }
        File canonicalRoot = quarantineRoot.getCanonicalFile();
        if (canonicalRoot.getParentFile() == null) {
            throw new IOException("Refuse root quarantine deletion");
        }
        deleteDirectoryContents(canonicalRoot);
    }

    private static void deleteDirectoryContents(File dir) {
        File[] children = dir.listFiles();
        if (children == null) {
            return;
        }
        for (File child : children) {
            if (child.isDirectory()) {
                deleteDirectoryContents(child);
            }
            child.delete();
        }
    }

    private static String safeStoredName(String name) {
        String clean = LanProtocol.sanitizeFileName(name);
        if (clean == null) {
            clean = "file.bin";
        }
        return clean.length() > 64 ? clean.substring(clean.length() - 64) : clean;
    }

    private static File uniqueSibling(File dir, String name) {
        File f = new File(dir, name);
        if (!f.exists()) {
            return f;
        }
        int dot = name.lastIndexOf('.');
        String stem = dot > 0 ? name.substring(0, dot) : name;
        String ext = dot > 0 ? name.substring(dot) : "";
        for (int i = 1; i < 10000; i++) {
            File cand = new File(dir, stem + " (restored " + i + ")" + ext);
            if (!cand.exists()) {
                return cand;
            }
        }
        return new File(dir, name + "." + System.nanoTime());
    }

    public static boolean moveWithFallback(File from, File to, long expectedSize) throws IOException {
        if (to.exists() && !to.delete()) {
            return false;
        }
        if (from.renameTo(to)) {
            return to.exists() && to.length() == expectedSize;
        }
        try (InputStream in = new FileInputStream(from);
             FileOutputStream out = new FileOutputStream(to)) {
            byte[] buf = new byte[32768];
            int n;
            while ((n = in.read(buf)) != -1) {
                out.write(buf, 0, n);
            }
            out.flush();
        } catch (IOException e) {
            to.delete();
            throw e;
        }
        if (!to.exists() || to.length() != expectedSize) {
            to.delete();
            return false;
        }
        if (!from.delete()) {
            // Keep destination consistent: if source could not be removed, remove copy to avoid duplicates
            to.delete();
            return false;
        }
        return true;
    }

    private static byte[] readBytes(File f) throws IOException {
        try (FileInputStream in = new FileInputStream(f)) {
            return LanProtocol.readAll(in, 16 * 1024 * 1024L);
        }
    }
}
