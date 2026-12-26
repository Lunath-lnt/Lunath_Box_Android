package com.lunath.mobile.core;

import android.app.ActivityManager;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Point;
import android.hardware.display.DisplayManager;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Environment;
import android.os.StatFs;
import android.os.SystemClock;
import android.view.Display;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Real hardware telemetry: /proc/stat dual-sample delta, ActivityManager, StatFs, BatteryManager.
 * Never fabricates numbers: first CPU sample returns NaN until a delta exists.
 */
public class HardwareMonitor {
    private final Context context;
    private long[] prevTotal;
    private final Map<Integer, long[]> prevCores = new HashMap<>();

    public static class Sample {
        public float cpuPercent = Float.NaN;
        public long memTotalBytes;
        public long memUsedBytes;
        public long storageTotalBytes;
        public long storageAvailBytes;
        public float batteryPercent = Float.NaN;
        public float batteryTempC = Float.NaN;
        public int batteryVoltageMv = -1;
        public int batteryStatus;
        public int batteryHealth;
    }

    public HardwareMonitor(Context context) {
        this.context = context.getApplicationContext();
    }

    public synchronized Sample sample() {
        Sample s = new Sample();
        long[][] cpuRaw = readCpuStat();
        if (cpuRaw != null && cpuRaw.length > 0) {
            long[] tot = cpuRaw[0];
            if (prevTotal != null) {
                s.cpuPercent = calcUsage(prevTotal, tot);
            }
            prevTotal = tot;
        }
        ActivityManager am = (ActivityManager) context.getSystemService(Context.ACTIVITY_SERVICE);
        if (am != null) {
            ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
            am.getMemoryInfo(mi);
            s.memTotalBytes = mi.totalMem;
            s.memUsedBytes = Math.max(0L, mi.totalMem - mi.availMem);
        }
        try {
            StatFs sf = new StatFs(Environment.getDataDirectory().getAbsolutePath());
            s.storageTotalBytes = sf.getTotalBytes();
            s.storageAvailBytes = sf.getAvailableBytes();
        } catch (Exception ignored) {
        }
        readBattery(context, s);
        return s;
    }

    private static void readBattery(Context context, Sample s) {
        try {
            Intent i = context.registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
            if (i != null) {
                int level = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
                int scale = i.getIntExtra(BatteryManager.EXTRA_SCALE, -1);
                if (level >= 0 && scale > 0) {
                    s.batteryPercent = level * 100f / scale;
                }
                int temp = i.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, -1000);
                if (temp != -1000) {
                    s.batteryTempC = temp / 10f;
                }
                s.batteryVoltageMv = i.getIntExtra(BatteryManager.EXTRA_VOLTAGE, -1);
                s.batteryStatus = i.getIntExtra(BatteryManager.EXTRA_STATUS, -1);
                s.batteryHealth = i.getIntExtra(BatteryManager.EXTRA_HEALTH, -1);
            }
        } catch (Exception ignored) {
        }
    }

    /**
     * Reads /proc/stat: index 0 is aggregate cpu, subsequent entries keyed by core index.
     */
    private long[][] readCpuStat() {
        try (BufferedReader br = new BufferedReader(new FileReader("/proc/stat"))) {
            String line;
            List<long[]> coresList = new ArrayList<>();
            long[] total = null;
            Map<Integer, long[]> byIdx = new HashMap<>();
            while ((line = br.readLine()) != null) {
                if (!line.startsWith("cpu")) {
                    if (total != null) {
                        break;
                    }
                    continue;
                }
                if (line.charAt(3) != ' ' && !(line.charAt(3) >= '0' && line.charAt(3) <= '9')) {
                    continue;
                }
                String[] parts = line.trim().split("\\s+");
                if (parts.length < 5) {
                    continue;
                }
                long[] vals = new long[parts.length - 1];
                for (int i = 0; i < vals.length; i++) {
                    try {
                        vals[i] = Long.parseLong(parts[i + 1]);
                    } catch (NumberFormatException ignored) {
                    }
                }
                if (line.startsWith("cpu ")) {
                    total = vals;
                } else {
                    try {
                        int coreIdx = Integer.parseInt(parts[0].substring(3));
                        byIdx.put(coreIdx, vals);
                    } catch (NumberFormatException ignored) {
                    }
                }
            }
            if (total == null) {
                return null;
            }
            List<long[]> all = new ArrayList<>();
            all.add(total);
            int idx = 0;
            while (byIdx.containsKey(idx)) {
                long[] c = byIdx.get(idx);
                all.add(c);
                prevCores.put(idx, c);
                idx++;
            }
            return all.toArray(new long[0][]);
        } catch (Exception e) {
            return null;
        }
    }

    private static float calcUsage(long[] prev, long[] cur) {
        // fields: user(0), nice(1), system(2), idle(3), iowait(4), irq(5), softirq(6), steal(7)
        int fields = Math.min(prev.length, cur.length);
        int n = Math.min(fields, 8);
        long prevTotal = 0;
        long curTotal = 0;
        for (int i = 0; i < n; i++) {
            prevTotal += prev[i];
            curTotal += cur[i];
        }
        long prevIdle = prev.length > 4 ? prev[3] + prev[4] : prev[3];
        long curIdle = cur.length > 4 ? cur[3] + cur[4] : cur[3];
        long totalDelta = curTotal - prevTotal;
        long idleDelta = curIdle - prevIdle;
        if (totalDelta <= 0) {
            return Float.NaN;
        }
        float pct = (float) (totalDelta - idleDelta) * 100f / totalDelta;
        if (pct < 0f) {
            pct = 0f;
        } else if (pct > 100f) {
            pct = 100f;
        }
        return pct;
    }

    /**
     * Per-core CPU usage percentages (0..N-1) with NaN on first sample.
     */
    public synchronized float[] samplePerCore() {
        Map<Integer, long[]> now = new HashMap<>();
        try (BufferedReader br = new BufferedReader(new FileReader("/proc/stat"))) {
            String line;
            while ((line = br.readLine()) != null) {
                if (line.startsWith("cpu ") || !line.startsWith("cpu")) {
                    if (!line.startsWith("cpu ")) {
                        break;
                    }
                    continue;
                }
                char c = line.charAt(3);
                if (c >= '0' && c <= '9') {
                    String[] parts = line.trim().split("\\s+");
                    long[] vals = new long[parts.length - 1];
                    for (int i = 0; i < vals.length; i++) {
                        try {
                            vals[i] = Long.parseLong(parts[i + 1]);
                        } catch (NumberFormatException ignored) {
                        }
                    }
                    now.put(Integer.parseInt(line.substring(3, line.indexOf(' ')).trim()), vals);
                }
            }
        } catch (Exception ignored) {
        }
        if (now.isEmpty()) {
            return new float[0];
        }
        int count = 0;
        while (now.containsKey(count)) {
            count++;
        }
        float[] out = new float[count];
        for (int i = 0; i < count; i++) {
            long[] prev = prevCores.get(i);
            long[] cur = now.get(i);
            out[i] = prev != null ? calcUsage(prev, cur) : Float.NaN;
            prevCores.put(i, cur);
        }
        return out;
    }

    public static int availableCoreCount() {
        File sys = new File("/sys/devices/system/cpu");
        File[] files = sys.listFiles();
        int maxIdx = -1;
        if (files != null) {
            for (File f : files) {
                String n = f.getName();
                if (n.startsWith("cpu") && n.length() > 3 && Character.isDigit(n.charAt(3))) {
                    try {
                        int idx = Integer.parseInt(n.substring(3));
                        if (idx > maxIdx) {
                            maxIdx = idx;
                        }
                    } catch (NumberFormatException ignored) {
                    }
                }
            }
        }
        if (maxIdx >= 0) {
            return maxIdx + 1;
        }
        return Math.max(1, Runtime.getRuntime().availableProcessors());
    }

    public static String detectHardwareBoard() {
        try (BufferedReader br = new BufferedReader(new FileReader("/proc/cpuinfo"))) {
            String line;
            while ((line = br.readLine()) != null) {
                if (line.startsWith("Hardware")) {
                    int colon = line.indexOf(':');
                    if (colon > 0) {
                        return line.substring(colon + 1).trim();
                    }
                }
            }
        } catch (Exception ignored) {
        }
        return Build.HARDWARE != null && !Build.HARDWARE.isEmpty() ? Build.HARDWARE : Build.BOARD;
    }

    public static String screenRefreshRate(Context context) {
        try {
            DisplayManager dm = (DisplayManager) context.getSystemService(Context.DISPLAY_SERVICE);
            Display d = dm != null ? dm.getDisplay(Display.DEFAULT_DISPLAY) : null;
            if (d != null) {
                return String.format(java.util.Locale.US, "%.0f Hz", d.getMode().getRefreshRate());
            }
        } catch (Exception ignored) {
        }
        return "--";
    }

    public static String screenResolution(Context context) {
        try {
            DisplayManager dm = (DisplayManager) context.getSystemService(Context.DISPLAY_SERVICE);
            Display d = dm != null ? dm.getDisplay(Display.DEFAULT_DISPLAY) : null;
            if (d != null) {
                Point p = new Point();
                d.getRealSize(p);
                return p.x + " x " + p.y;
            }
        } catch (Exception ignored) {
        }
        return "--";
    }

    public static String formatUptime() {
        long sec = SystemClock.elapsedRealtime() / 1000L;
        long days = sec / 86400L;
        long hours = (sec % 86400L) / 3600L;
        long mins = (sec % 3600L) / 60L;
        if (days > 0) {
            return days + "d " + hours + "h " + mins + "m";
        }
        return hours + "h " + mins + "m";
    }
}
