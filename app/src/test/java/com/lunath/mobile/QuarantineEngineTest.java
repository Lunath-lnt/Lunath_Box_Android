package com.lunath.mobile;

import com.lunath.mobile.core.PathSafetyGuard;
import com.lunath.mobile.core.QuarantineEngine;
import org.junit.Test;
import static org.junit.Assert.*;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class QuarantineEngineTest {
    @Test
    public void quarantineReconciliationAndUndoRestoreExactBytes() throws Exception {
        Path temp = Files.createTempDirectory("lb-quar-test");
        try {
            File root = temp.resolve("data").toFile();
            assertTrue(root.mkdirs());
            File quar = temp.resolve("quar").toFile();
            long now = System.currentTimeMillis();
            long old = now - 9L * 24 * 3600 * 1000;

            List<File> files = new ArrayList<>();
            Map<String, byte[]> contents = new HashMap<>();
            for (int i = 0; i < 4; i++) {
                File f = new File(root, "junk_" + i + ".tmp");
                byte[] data = new byte[1000 * (i + 1)];
                for (int j = 0; j < data.length; j++) data[j] = (byte) (j + i);
                Files.write(f.toPath(), data);
                f.setLastModified(old);
                files.add(f);
                contents.put(f.getAbsolutePath(), data);
            }
            // Recent file is rejected by guard -> skipped
            File recent = new File(root, "recent.tmp");
            Files.write(recent.toPath(), new byte[500]);
            recent.setLastModified(now - 1000);
            files.add(recent);

            long expectedFreed = 1000 + 2000 + 3000 + 4000;
            QuarantineEngine engine = new QuarantineEngine();
            PathSafetyGuard guard = new PathSafetyGuard();
            QuarantineEngine.Result iso = engine.isolate(files, root, "com.lunath.mobile", quar, "batch1", guard, now);

            assertTrue(iso.isBalanced());
            assertEquals(5, iso.selectedCount);
            assertEquals(4, iso.movedCount);
            assertEquals(1, iso.skippedCount);
            assertEquals(0, iso.failedCount);
            assertEquals(expectedFreed, iso.actualFreedBytes);
            assertEquals(expectedFreed, iso.estimatedBytes);
            for (int i = 0; i < 4; i++) assertFalse(files.get(i).exists());
            assertTrue(recent.exists());
            assertTrue(new File(iso.batchDirPath, "manifest.json").isFile());

            // Undo restores exact files and sizes
            QuarantineEngine.Result undo = engine.undoBatch(new File(iso.batchDirPath));
            assertTrue(undo.restoredOk);
            for (int i = 0; i < 4; i++) {
                File f = files.get(i);
                assertTrue(f.exists());
                assertArrayEquals(contents.get(f.getAbsolutePath()), Files.readAllBytes(f.toPath()));
            }
            assertFalse(new File(iso.batchDirPath).exists());
        } finally {
            Files.walk(temp).sorted(java.util.Comparator.reverseOrder()).forEach(p -> {
                try { Files.deleteIfExists(p); } catch (Exception ignored) {}
            });
        }
    }

    @Test
    public void failedMoveDoesNotDeleteSourceAndIsCountedInReconciliation() throws Exception {
        Path temp = Files.createTempDirectory("lb-quar-fail");
        try {
            File root = temp.resolve("data").toFile();
            root.mkdirs();
            long now = System.currentTimeMillis();
            File okFile = new File(root, "a.tmp");
            Files.write(okFile.toPath(), new byte[2048]);
            okFile.setLastModified(now - 10 * 86400_000L);
            File failFile = new File(root, "b.tmp");
            Files.write(failFile.toPath(), new byte[1024]);
            failFile.setLastModified(now - 10 * 86400_000L);

            QuarantineEngine failingEngine = new QuarantineEngine((from, to) -> {
                if (from.getName().equals("b.tmp")) {
                    throw new IOException("simulated locked file");
                }
                return QuarantineEngine.moveWithFallback(from, to, from.length());
            });
            List<File> list = List.of(okFile, failFile);
            QuarantineEngine.Result r = failingEngine.isolate(list, root, "com.lunath.mobile", temp.resolve("q").toFile(), "b1", new PathSafetyGuard(), now);
            assertTrue(r.isBalanced());
            assertEquals(1, r.movedCount);
            assertEquals(1, r.failedCount);
            assertEquals(2048, r.actualFreedBytes);
            assertTrue(failFile.exists());
            assertEquals(1024, failFile.length());
        } finally {
            Files.walk(temp).sorted(java.util.Comparator.reverseOrder()).forEach(p -> {
                try { Files.deleteIfExists(p); } catch (Exception ignored) {}
            });
        }
    }
}
