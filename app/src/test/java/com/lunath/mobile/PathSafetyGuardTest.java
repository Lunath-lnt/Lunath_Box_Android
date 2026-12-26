package com.lunath.mobile;

import com.lunath.mobile.core.PathSafetyGuard;
import org.junit.Test;
import static org.junit.Assert.*;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;

public class PathSafetyGuardTest {
    @Test
    public void protectsRootSymlinkRecentOtherAppsAndCamera() throws Exception {
        Path temp = Files.createTempDirectory("lb-guard-test");
        try {
            File allowed = temp.toFile();
            long now = System.currentTimeMillis();
            long oldTime = now - 10L * 24 * 3600 * 1000;
            PathSafetyGuard guard = new PathSafetyGuard();

            File oldFile = new File(allowed, "old.tmp");
            assertTrue(oldFile.createNewFile());
            assertTrue(oldFile.setLastModified(oldTime));
            assertEquals(PathSafetyGuard.DenyReason.OK, guard.checkFile(oldFile, allowed, "com.lunath.mobile", now));

            File recent = new File(allowed, "recent.tmp");
            assertTrue(recent.createNewFile());
            assertTrue(recent.setLastModified(now - 3600_000L));
            assertEquals(PathSafetyGuard.DenyReason.RECENT_FILE, guard.checkFile(recent, allowed, "com.lunath.mobile", now));

            // Directory instead of file -> rejected (root recursive protection)
            File subDir = new File(allowed, "dir");
            assertTrue(subDir.mkdirs());
            PathSafetyGuard.DenyReason d = guard.checkFile(subDir, allowed, "com.lunath.mobile", now);
            assertTrue(d == PathSafetyGuard.DenyReason.NOT_A_FILE || d == PathSafetyGuard.DenyReason.ROOT_RECURSIVE);

            // Outside allowed root
            File outside = Files.createTempFile("outside", ".tmp").toFile();
            outside.setLastModified(oldTime);
            outside.deleteOnExit();
            assertEquals(PathSafetyGuard.DenyReason.OUTSIDE_ALLOWED_ROOT, guard.checkFile(outside, allowed, "com.lunath.mobile", now));

            // Symlink refusal (override hook to deterministically simulate symlink even without Windows admin privilege)
            PathSafetyGuard symlinkGuard = new PathSafetyGuard() {
                @Override public boolean isSymlink(File file) {
                    return file.getName().equals("old.tmp");
                }
            };
            assertEquals(PathSafetyGuard.DenyReason.SYMLINK, symlinkGuard.checkFile(oldFile, allowed, "com.lunath.mobile", now));

            // Try real symlink too if OS grants privilege
            try {
                Path link = temp.resolve("link.tmp");
                Files.createSymbolicLink(link, oldFile.toPath());
                PathSafetyGuard.DenyReason sd = guard.checkFile(link.toFile(), allowed, "com.lunath.mobile", now);
                assertTrue(sd == PathSafetyGuard.DenyReason.SYMLINK || sd == PathSafetyGuard.DenyReason.NULL_OR_MISSING);
            } catch (Exception ignored) {
            }

            // Traversal outside root via ../
            File traversal = new File(allowed, "sub/../../" + outside.getName());
            assertFalse(guard.isCleanable(traversal, allowed, "com.lunath.mobile", now));

            // DCIM/Camera protection inside allowed root
            File cameraDir = new File(allowed, "DCIM/Camera");
            assertTrue(cameraDir.mkdirs());
            File photo = new File(cameraDir, "old_photo.jpg");
            assertTrue(photo.createNewFile());
            photo.setLastModified(oldTime);
            assertEquals(PathSafetyGuard.DenyReason.DCIM_CAMERA_PROTECTED, guard.checkFile(photo, allowed, "com.lunath.mobile", now));

            // Other app Android/data protection
            File otherDataDir = new File(allowed, "Android/data/com.other.app");
            assertTrue(otherDataDir.mkdirs());
            File otherCache = new File(otherDataDir, "cache.tmp");
            assertTrue(otherCache.createNewFile());
            otherCache.setLastModified(oldTime);
            assertEquals(PathSafetyGuard.DenyReason.ANDROID_DATA_OTHER_APP, guard.checkFile(otherCache, allowed, "com.lunath.mobile", now));

            // Own package Android/data allowed when inside explicit allowed root
            File ownDataDir = new File(allowed, "Android/data/com.lunath.mobile/files");
            assertTrue(ownDataDir.mkdirs());
            File ownTmp = new File(ownDataDir, "test.tmp");
            assertTrue(ownTmp.createNewFile());
            ownTmp.setLastModified(oldTime);
            assertEquals(PathSafetyGuard.DenyReason.OK, guard.checkFile(ownTmp, allowed, "com.lunath.mobile", now));

            // Name matchers
            assertTrue(PathSafetyGuard.matchesTempName("a.TMP"));
            assertTrue(PathSafetyGuard.matchesTempName("b.part"));
            assertFalse(PathSafetyGuard.matchesTempName("important.pdf"));
            assertTrue(PathSafetyGuard.matchesApkName("app.APK"));
        } finally {
            Files.walk(temp).sorted(java.util.Comparator.reverseOrder()).forEach(p -> {
                try { Files.deleteIfExists(p); } catch (Exception ignored) {}
            });
        }
    }
}
