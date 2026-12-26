package com.lunath.mobile.core;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Pure Java adaptive performance tier controller with hysteresis and minimum dwell time.
 * All time values are injected by callers (SystemClock.elapsedRealtime on Android, virtual time in tests).
 * Frame intervals fed to onFrame come from real android.view.Choreographer callbacks.
 */
public final class PerfTierController {
    public static final String MODE_AUTO = "auto";
    public static final String MODE_HIGH = "high";
    public static final String MODE_BALANCED = "balanced";
    public static final String MODE_POWER_SAVE = "power_save";

    public static final long WINDOW_MS = 1000L;
    public static final long MIN_DWELL_MS = 4000L;
    public static final int DOWNGRADE_CONSECUTIVE_WINDOWS = 2;
    public static final int UPGRADE_CONSECUTIVE_WINDOWS = 4;

    // Hysteresis thresholds: upgrade recovery criteria are strictly tighter than downgrade criteria.
    public static final double HIGH_TO_BALANCED_JANK = 0.22;
    public static final double HIGH_TO_BALANCED_AVG_MS = 22.0;
    public static final double BALANCED_TO_SAVE_JANK = 0.38;
    public static final double BALANCED_TO_SAVE_AVG_MS = 32.0;

    public static final double SAVE_TO_BALANCED_JANK = 0.12;
    public static final double SAVE_TO_BALANCED_AVG_MS = 24.0;
    public static final double BALANCED_TO_HIGH_JANK = 0.06;
    public static final double BALANCED_TO_HIGH_AVG_MS = 18.5;

    public enum Tier {
        HIGH(1.0f, 1.0f, 10),
        BALANCED(0.62f, 0.85f, 6),
        POWER_SAVE(0.25f, 0.65f, 0);

        private final float glassIntensity;
        private final float animDurationScale;
        private final int maxStaggerCards;

        Tier(float glassIntensity, float animDurationScale, int maxStaggerCards) {
            this.glassIntensity = glassIntensity;
            this.animDurationScale = animDurationScale;
            this.maxStaggerCards = maxStaggerCards;
        }

        public float glassIntensity() {
            return glassIntensity;
        }

        public float animDurationScale() {
            return animDurationScale;
        }

        public int maxStaggerCards() {
            return maxStaggerCards;
        }
    }

    private Tier tier;
    private String overrideMode = MODE_AUTO;
    private long lastChangeMs = Long.MIN_VALUE;
    private int badWindows = 0;
    private int goodWindows = 0;

    private double lastAvgFrameMs = Double.NaN;
    private double lastJankRatio = Double.NaN;
    private long completedWindows = 0;

    // Rolling window accumulator fed by Choreographer samples
    private long windowStartMs = -1L;
    private int windowFrames = 0;
    private double windowDeltaSum = 0.0;
    private int windowJankCount = 0;
    private final List<Double> recentIntervals = new ArrayList<>();

    public PerfTierController() {
        this(Tier.HIGH);
    }

    public PerfTierController(Tier initialTier) {
        this.tier = initialTier == null ? Tier.HIGH : initialTier;
    }

    public synchronized Tier getEffectiveTier() {
        return tier;
    }

    public synchronized String getOverrideMode() {
        return overrideMode;
    }

    public synchronized boolean isAutoMode() {
        return MODE_AUTO.equals(overrideMode);
    }

    public static Tier tierForMode(String mode) {
        switch (mode) {
            case MODE_HIGH:
                return Tier.HIGH;
            case MODE_BALANCED:
                return Tier.BALANCED;
            case MODE_POWER_SAVE:
                return Tier.POWER_SAVE;
            default:
                return Tier.HIGH;
        }
    }

    public static Tier resolveInitialTier(String overrideMode, String savedAutoTier) {
        String m = normalizeMode(overrideMode);
        if (m != null && !MODE_AUTO.equals(m)) {
            return tierForMode(m);
        }
        if (savedAutoTier != null) {
            try {
                return Tier.valueOf(savedAutoTier.trim().toUpperCase(Locale.US));
            } catch (Exception ignored) {
            }
        }
        return Tier.HIGH;
    }

    private static String normalizeMode(String mode) {
        return mode == null ? null : mode.trim().toLowerCase(Locale.US);
    }

    public synchronized void setOverride(String mode) {
        String m = normalizeMode(mode);
        if (!MODE_AUTO.equals(m) && !MODE_HIGH.equals(m) && !MODE_BALANCED.equals(m) && !MODE_POWER_SAVE.equals(m)) {
            throw new IllegalArgumentException("Unsupported performance override mode: " + mode);
        }
        this.overrideMode = m;
        this.badWindows = 0;
        this.goodWindows = 0;
        resetWindowAccumulator();
        if (!MODE_AUTO.equals(m)) {
            // Manual override takes effect immediately and disables auto adjustment.
            this.tier = tierForMode(m);
        }
    }

    public synchronized double getLastAvgFrameMs() {
        return lastAvgFrameMs;
    }

    public synchronized double getLastJankRatio() {
        return lastJankRatio;
    }

    public synchronized long getCompletedWindows() {
        return completedWindows;
    }

    /**
     * Feed one real frame interval measured from Choreographer frameTimeNanos deltas (milliseconds).
     * Gaps outside 2..250ms are treated as idle pauses and excluded from metrics.
     */
    public synchronized void onFrame(double deltaMs, long nowMs) {
        if (Double.isNaN(deltaMs) || deltaMs < 2.0 || deltaMs > 250.0) {
            resetWindowAccumulator();
            windowStartMs = nowMs;
            return;
        }
        if (windowStartMs < 0) {
            windowStartMs = nowMs;
        }
        double expectedMs = estimateExpectedFrameMs();
        double jankLimit = Math.max(12.0, expectedMs * 1.7);

        recentIntervals.add(deltaMs);
        if (recentIntervals.size() > 60) {
            recentIntervals.remove(0);
        }

        windowFrames++;
        windowDeltaSum += deltaMs;
        if (deltaMs > jankLimit) {
            windowJankCount++;
        }

        if (nowMs - windowStartMs >= WINDOW_MS) {
            if (windowFrames >= 10) {
                double avg = windowDeltaSum / windowFrames;
                double jank = (double) windowJankCount / (double) windowFrames;
                int framesInWindow = windowFrames;
                resetWindowAccumulator();
                windowStartMs = nowMs;
                onWindow(avg, jank, nowMs);
                completedWindows++;
                lastReportedFrameCount = framesInWindow;
            } else {
                resetWindowAccumulator();
                windowStartMs = nowMs;
            }
        }
    }

    private int lastReportedFrameCount = 0;

    public synchronized int getLastWindowFrameCount() {
        return lastReportedFrameCount;
    }

    private double estimateExpectedFrameMs() {
        if (recentIntervals.size() < 8) {
            return 16.7;
        }
        List<Double> sorted = new ArrayList<>(recentIntervals);
        sorted.sort(null);
        double median = sorted.get(sorted.size() / 2);
        return Math.max(6.0, Math.min(22.0, median));
    }

    private void resetWindowAccumulator() {
        windowFrames = 0;
        windowDeltaSum = 0.0;
        windowJankCount = 0;
    }

    /**
     * Pure window-level evaluation with hysteresis, consecutive-window confirmation and minimum dwell.
     */
    public synchronized Tier onWindow(double avgFrameMs, double jankRatio, long nowMs) {
        if (!Double.isNaN(avgFrameMs)) {
            lastAvgFrameMs = avgFrameMs;
            lastJankRatio = jankRatio;
        }

        if (!MODE_AUTO.equals(overrideMode)) {
            badWindows = 0;
            goodWindows = 0;
            return tier;
        }

        // Minimum dwell after the last tier transition: no tier switch allowed, reset streak evidence.
        if (lastChangeMs != Long.MIN_VALUE && nowMs - lastChangeMs < MIN_DWELL_MS) {
            badWindows = 0;
            goodWindows = 0;
            return tier;
        }

        boolean bad = false;
        boolean good = false;
        if (tier == Tier.HIGH) {
            bad = jankRatio > HIGH_TO_BALANCED_JANK || avgFrameMs > HIGH_TO_BALANCED_AVG_MS;
        } else if (tier == Tier.BALANCED) {
            bad = jankRatio > BALANCED_TO_SAVE_JANK || avgFrameMs > BALANCED_TO_SAVE_AVG_MS;
            good = jankRatio < BALANCED_TO_HIGH_JANK && avgFrameMs < BALANCED_TO_HIGH_AVG_MS;
        } else {
            good = jankRatio < SAVE_TO_BALANCED_JANK && avgFrameMs < SAVE_TO_BALANCED_AVG_MS;
        }

        if (bad) {
            badWindows++;
            goodWindows = 0;
        } else if (good) {
            goodWindows++;
            badWindows = 0;
        } else {
            // Neutral deadband window: require fresh consecutive streaks for either direction.
            badWindows = 0;
            goodWindows = 0;
        }

        if (badWindows >= DOWNGRADE_CONSECUTIVE_WINDOWS && tier != Tier.POWER_SAVE) {
            tier = tier == Tier.HIGH ? Tier.BALANCED : Tier.POWER_SAVE;
            lastChangeMs = nowMs;
            badWindows = 0;
            goodWindows = 0;
        } else if (goodWindows >= UPGRADE_CONSECUTIVE_WINDOWS && tier != Tier.HIGH) {
            tier = tier == Tier.POWER_SAVE ? Tier.BALANCED : Tier.HIGH;
            lastChangeMs = nowMs;
            badWindows = 0;
            goodWindows = 0;
        }
        return tier;
    }

    public static String labelResKeyName(Tier t) {
        switch (t) {
            case HIGH:
                return "high";
            case BALANCED:
                return "balanced";
            default:
                return "power_save";
        }
    }
}
