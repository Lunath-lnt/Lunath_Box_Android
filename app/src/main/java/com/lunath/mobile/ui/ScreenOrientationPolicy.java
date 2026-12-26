package com.lunath.mobile.ui;

/**
 * Pure-Java helpers for the user-selectable screen orientation / layout adaptation mode.
 * Stored in SharedPreferences under "screen_orientation_mode".
 */
public final class ScreenOrientationPolicy {
    public static final String MODE_AUTO = "auto";
    public static final String MODE_PORTRAIT = "portrait";
    public static final String MODE_LANDSCAPE = "landscape";
    public static final String PREF_KEY = "screen_orientation_mode";

    private ScreenOrientationPolicy() {}

    public static String normalize(String mode) {
        if (MODE_PORTRAIT.equals(mode)) return MODE_PORTRAIT;
        if (MODE_LANDSCAPE.equals(mode)) return MODE_LANDSCAPE;
        return MODE_AUTO;
    }

    public static boolean isLandscapeMode(String mode) {
        return MODE_LANDSCAPE.equals(normalize(mode));
    }

    public static boolean isPortraitMode(String mode) {
        return MODE_PORTRAIT.equals(normalize(mode));
    }

    /**
     * Decides whether the wide/landscape content adaptation should be active.
     * Requires width > height and width at least 560dp so narrow split-screen windows
     * do not accidentally get cramped multi-column rows.
     */
    public static boolean isWideLandscapeLayout(int widthPx, int heightPx, float density) {
        if (heightPx <= 0 || density <= 0f) return false;
        float widthDp = widthPx / density;
        return widthPx > heightPx && widthDp >= 560f;
    }
}
