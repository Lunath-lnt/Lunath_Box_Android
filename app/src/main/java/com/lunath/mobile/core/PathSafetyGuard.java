package com.lunath.mobile.core;

import java.io.File;
import java.io.IOException;
import java.util.Locale;

/**
 * Pure-Java safety guard for cleanup candidates.
 * Protects root directories, symlinks, path traversal, Android/data of other packages,
 * DCIM/Camera, recent files (<7 days), and enforces canonical containment under allowed roots.
 */
public class PathSafetyGuard {
    public static final long MIN_AGE_MS = 7L * 24L * 3600L * 1000L;

    public enum DenyReason {
        OK,
        NULL_OR_MISSING,
        NOT_A_FILE,
        SYMLINK,
        TRAVERSAL,
        ROOT_RECURSIVE,
        OUTSIDE_ALLOWED_ROOT,
        ANDROID_DATA_OTHER_APP,
        DCIM_CAMERA_PROTECTED,
        RECENT_FILE,
        QUARANTINE_INTERNAL
    }

    public boolean isSymlink(File file) {
        try {
            File canonical = file.getCanonicalFile();
            File parentCanonical = file.getParentFile() != null
                    ? file.getParentFile().getCanonicalFile() : null;
            File selfViaCanonicalParent = parentCanonical == null
                    ? canonical : new File(parentCanonical, file.getName());
            return !selfViaCanonicalParent.getCanonicalPath().equals(canonical.getCanonicalPath());
        } catch (IOException e) {
            return true;
        }
    }

    public DenyReason checkFile(File file, File allowedRoot, String ownPackage, long nowMs) {
        if (file == null || !file.exists()) {
            return DenyReason.NULL_OR_MISSING;
        }
        if (isSymlink(file)) {
            return DenyReason.SYMLINK;
        }
        if (!file.isFile()) {
            return DenyReason.NOT_A_FILE;
        }
        try {
            String canonicalPath = file.getCanonicalPath();
            String canonicalParent = file.getParentFile() != null
                    ? file.getParentFile().getCanonicalPath() : "";
            String rebuilt = canonicalParent + File.separator + file.getName();
            if (!canonicalPath.equals(rebuilt)) {
                return DenyReason.TRAVERSAL;
            }
            File root = file.getCanonicalFile();
            if (root.getParentFile() == null || canonicalParent.length() < 2 || canonicalParent.equals("/")) {
                return DenyReason.ROOT_RECURSIVE;
            }
            if (allowedRoot == null) {
                return DenyReason.OUTSIDE_ALLOWED_ROOT;
            }
            String rootCanonical = allowedRoot.getCanonicalPath();
            if (!canonicalPath.startsWith(rootCanonical + File.separator)) {
                return DenyReason.OUTSIDE_ALLOWED_ROOT;
            }
            String norm = canonicalPath.replace('\\', '/').toLowerCase(Locale.US);
            if (norm.contains("/dcim/camera/")) {
                return DenyReason.DCIM_CAMERA_PROTECTED;
            }
            String androidDataMarker = "/android/data/";
            int idx = norm.indexOf(androidDataMarker);
            if (idx >= 0) {
                String after = norm.substring(idx + androidDataMarker.length());
                String pkg = after.contains("/") ? after.substring(0, after.indexOf('/')) : after;
                String own = ownPackage == null ? "" : ownPackage.toLowerCase(Locale.US);
                if (!pkg.equals(own)) {
                    return DenyReason.ANDROID_DATA_OTHER_APP;
                }
            }
            if (norm.contains("/quarantine/")) {
                return DenyReason.QUARANTINE_INTERNAL;
            }
            long mtime = file.lastModified();
            if (mtime > 0 && nowMs - mtime < MIN_AGE_MS) {
                return DenyReason.RECENT_FILE;
            }
            return DenyReason.OK;
        } catch (IOException e) {
            return DenyReason.TRAVERSAL;
        }
    }

    public boolean isCleanable(File file, File allowedRoot, String ownPackage, long nowMs) {
        return checkFile(file, allowedRoot, ownPackage, nowMs) == DenyReason.OK;
    }

    /**
     * Filename-level check for temp/log/apk leftovers within an allowed root.
     */
    public static boolean matchesTempName(String name) {
        if (name == null) {
            return false;
        }
        String n = name.toLowerCase(Locale.US);
        return n.endsWith(".tmp") || n.endsWith(".part") || n.endsWith(".log");
    }

    public static boolean matchesApkName(String name) {
        return name != null && name.toLowerCase(Locale.US).endsWith(".apk");
    }
}
