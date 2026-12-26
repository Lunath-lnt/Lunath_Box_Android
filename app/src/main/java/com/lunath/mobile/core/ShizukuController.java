package com.lunath.mobile.core;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;

import rikka.shizuku.Shizuku;

/**
 * Official Shizuku API wrapper with graceful degradation and safe shell execution.
 */
public class ShizukuController {
    public static class ExecResult {
        public int exitCode = -1;
        public String stdout = "";
        public String stderr = "";
    }

    public static boolean isAvailable() {
        try {
            return Shizuku.pingBinder();
        } catch (Throwable t) {
            return false;
        }
    }

    public static boolean isGranted() {
        try {
            return isAvailable() && !Shizuku.isPreV11() && Shizuku.checkSelfPermission() == 0;
        } catch (Throwable t) {
            return false;
        }
    }

    public static void requestPermission(int requestCode) {
        try {
            if (isAvailable() && !isGranted()) {
                Shizuku.requestPermission(requestCode);
            }
        } catch (Throwable ignored) {
        }
    }

    public static void addPermissionListener(Shizuku.OnRequestPermissionResultListener listener) {
        try {
            Shizuku.addRequestPermissionResultListener(listener);
        } catch (Throwable ignored) {
        }
    }

    public static void removePermissionListener(Shizuku.OnRequestPermissionResultListener listener) {
        try {
            Shizuku.removeRequestPermissionResultListener(listener);
        } catch (Throwable ignored) {
        }
    }

    public static ExecResult execShell(String... command) {
        ExecResult r = new ExecResult();
        if (!isGranted()) {
            r.stderr = "shizuku_not_granted";
            return r;
        }
        Process proc = null;
        try {
            Method target = null;
            for (Method m : Shizuku.class.getDeclaredMethods()) {
                if (m.getName().equals("newProcess") && m.getParameterTypes().length == 3) {
                    target = m;
                    break;
                }
            }
            if (target == null) {
                throw new IllegalStateException("Shizuku.newProcess not found");
            }
            target.setAccessible(true);
            proc = (Process) target.invoke(null, command, null, null);
            if (proc == null) {
                r.exitCode = -1;
                r.stderr = "process null";
                return r;
            }
            final StringBuilder outSb = new StringBuilder();
            final StringBuilder errSb = new StringBuilder();
            final Process fProc = proc;
            Thread tOut = new Thread(() -> appendStream(fProc.getInputStream(), outSb), "shz-out");
            Thread tErr = new Thread(() -> appendStream(fProc.getErrorStream(), errSb), "shz-err");
            tOut.start();
            tErr.start();
            tOut.join(10000L);
            tErr.join(10000L);
            r.exitCode = proc.waitFor();
            r.stdout = outSb.toString().trim();
            r.stderr = errSb.toString().trim();
        } catch (Throwable t) {
            r.exitCode = -1;
            r.stderr = String.valueOf(t.getMessage());
        } finally {
            if (proc != null) {
                try {
                    proc.destroy();
                } catch (Throwable ignored) {
                }
            }
        }
        return r;
    }

    private static void appendStream(InputStream in, StringBuilder sb) {
        try (InputStream stream = in) {
            ByteArrayOutputStream buf = new ByteArrayOutputStream();
            byte[] tmp = new byte[4096];
            int n;
            while ((n = stream.read(tmp)) != -1) {
                buf.write(tmp, 0, n);
                if (buf.size() > 512 * 1024) {
                    break;
                }
            }
            sb.append(new String(buf.toByteArray(), StandardCharsets.UTF_8));
        } catch (Throwable ignored) {
        }
    }
}
