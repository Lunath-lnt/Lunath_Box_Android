package com.lunath.mobile.ui;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;

import com.lunath.mobile.core.PerfTierController;

import java.util.Locale;

public class Theme {
    public static final int ACCENT_CORAL = Color.rgb(255, 106, 94);   // #FF6A5E
    public static final int ACCENT_BLUE = Color.rgb(74, 158, 255);    // #4A9EFF
    public static final int ACCENT_MINT = Color.rgb(31, 169, 122);    // #1FA97A
    public static final int ACCENT_VIOLET = Color.rgb(139, 92, 246);  // #8B5CF6

    public final boolean dark;
    public final int accent;
    public final boolean liquidGlass;

    // Live mutable performance tier parameters (adjusted by PerfTierController without recreate)
    public PerfTierController.Tier perfTier;
    public float glassIntensity;
    public float animDurationScale;
    public int maxStaggerCards;

    public final int bgPage;
    public final int cardBg;
    public final int cardSolidBg;
    public final int cardStroke;
    public final int cardHighlight;
    public final int textPrimary;
    public final int textSecondary;
    public final int textMuted;
    public final int divider;
    public final int trackBg;
    public final int inputBg;
    public final int inputStroke;
    public final int chipBg;
    public final int tabBarStart;
    public final int tabBarEnd;
    public final int tabBarStroke;
    public final int tabBarHighlight;
    public final int tabPillBg;
    public final int tabPillStroke;
    public final int tabUnselected;
    public final int rippleColor;

    public Theme(boolean dark, int accent) {
        this(dark, accent, false, PerfTierController.Tier.HIGH);
    }

    public Theme(boolean dark, int accent, boolean liquidGlass, PerfTierController.Tier perfTier) {
        this.dark = dark;
        this.accent = accent;
        this.liquidGlass = liquidGlass;
        applyPerfTier(perfTier);
        if (!dark) {
            bgPage = Color.rgb(241, 245, 255);
            cardBg = liquidGlass ? Color.argb(196, 255, 255, 255) : Color.argb(224, 255, 255, 255);
            cardSolidBg = Color.WHITE;
            cardStroke = Color.argb(190, 255, 255, 255);
            cardHighlight = Color.argb(230, 255, 255, 255);
            textPrimary = Color.rgb(23, 24, 26);
            textSecondary = Color.rgb(124, 129, 139);
            textMuted = Color.rgb(160, 165, 175);
            divider = Color.argb(18, 0, 0, 0);
            trackBg = Color.argb(20, 0, 0, 0);
            inputBg = Color.argb(10, 0, 0, 0);
            inputStroke = Color.argb(18, 0, 0, 0);
            chipBg = Color.argb(12, 0, 0, 0);
            tabBarStart = liquidGlass ? Color.argb(212, 255, 255, 255) : Color.argb(242, 255, 255, 255);
            tabBarEnd = liquidGlass ? Color.argb(190, 244, 246, 249) : Color.argb(228, 244, 246, 249);
            tabBarStroke = Color.argb(28, 0, 0, 0);
            tabBarHighlight = Color.argb(245, 255, 255, 255);
            tabPillBg = Color.WHITE;
            tabPillStroke = Color.argb(14, 0, 0, 0);
            tabUnselected = Color.rgb(138, 143, 153);
            rippleColor = Color.argb(26, Color.red(accent), Color.green(accent), Color.blue(accent));
        } else {
            bgPage = Color.rgb(8, 11, 22);
            cardBg = liquidGlass ? Color.argb(190, 22, 26, 40) : Color.argb(216, 22, 26, 40);
            cardSolidBg = Color.rgb(30, 32, 38);
            cardStroke = Color.argb(20, 255, 255, 255);
            cardHighlight = Color.argb(34, 255, 255, 255);
            textPrimary = Color.rgb(242, 243, 245);
            textSecondary = Color.rgb(142, 147, 158);
            textMuted = Color.rgb(104, 109, 120);
            divider = Color.argb(20, 255, 255, 255);
            trackBg = Color.argb(26, 255, 255, 255);
            inputBg = Color.argb(14, 255, 255, 255);
            inputStroke = Color.argb(24, 255, 255, 255);
            chipBg = Color.argb(22, 255, 255, 255);
            tabBarStart = liquidGlass ? Color.argb(192, 34, 36, 43) : Color.argb(220, 34, 36, 43);
            tabBarEnd = liquidGlass ? Color.argb(178, 25, 26, 31) : Color.argb(204, 25, 26, 31);
            tabBarStroke = Color.argb(36, 255, 255, 255);
            tabBarHighlight = Color.argb(72, 255, 255, 255);
            tabPillBg = Color.rgb(46, 49, 59);
            tabPillStroke = Color.argb(30, 255, 255, 255);
            tabUnselected = Color.rgb(142, 147, 158);
            rippleColor = Color.argb(40, Color.red(accent), Color.green(accent), Color.blue(accent));
        }
    }

    public void applyPerfTier(PerfTierController.Tier tier) {
        this.perfTier = tier == null ? PerfTierController.Tier.HIGH : tier;
        this.glassIntensity = this.perfTier.glassIntensity();
        this.animDurationScale = this.perfTier.animDurationScale();
        this.maxStaggerCards = this.perfTier.maxStaggerCards();
    }

    public static Theme load(Context context) {
        SharedPreferences sp = context.getSharedPreferences("lunath_prefs", Context.MODE_PRIVATE);
        boolean dark = sp.getBoolean("theme_dark", false);
        int accent = sp.getInt("theme_accent", ACCENT_CORAL);
        boolean liquidGlass = sp.getBoolean("liquid_glass", false);
        String overrideMode = sp.getString("perf_profile_override", PerfTierController.MODE_AUTO);
        String savedAutoTier = sp.getString("perf_effective_tier", "HIGH");
        PerfTierController.Tier tier = PerfTierController.resolveInitialTier(overrideMode, savedAutoTier);
        return new Theme(dark, accent, liquidGlass, tier);
    }

    public static void save(Context context, boolean dark, int accent) {
        context.getSharedPreferences("lunath_prefs", Context.MODE_PRIVATE)
                .edit().putBoolean("theme_dark", dark).putInt("theme_accent", accent).apply();
    }

    public int accentSoft(int alpha) {
        return Color.argb(alpha, Color.red(accent), Color.green(accent), Color.blue(accent));
    }

    public int accentPressed() {
        return shiftColor(accent, 0.90f);
    }

    public int accentLight() {
        return blendColors(accent, Color.WHITE, 0.28f);
    }

    public int cardStrokeHairline() {
        return dark ? Color.argb(24, 255, 255, 255) : Color.argb(16, 0, 0, 0);
    }

    public static int shiftColor(int color, float factor) {
        int r = Math.min(255, (int) (Color.red(color) * factor));
        int g = Math.min(255, (int) (Color.green(color) * factor));
        int b = Math.min(255, (int) (Color.blue(color) * factor));
        return Color.argb(Color.alpha(color), r, g, b);
    }

    public static int blendColors(int c1, int c2, float ratio) {
        float inv = 1f - ratio;
        int r = Math.round(Color.red(c1) * inv + Color.red(c2) * ratio);
        int g = Math.round(Color.green(c1) * inv + Color.green(c2) * ratio);
        int b = Math.round(Color.blue(c1) * inv + Color.blue(c2) * ratio);
        int a = Math.round(Color.alpha(c1) * inv + Color.alpha(c2) * ratio);
        return Color.argb(a, r, g, b);
    }

    public GradientDrawable rounded(int radiusPx, int fillColor) {
        GradientDrawable gd = new GradientDrawable();
        gd.setShape(GradientDrawable.RECTANGLE);
        gd.setCornerRadius(radiusPx);
        gd.setColor(fillColor);
        return gd;
    }

    public GradientDrawable cardDrawable(Context context, float radiusDp) {
        GradientDrawable gd = rounded(Views.dp(context, radiusDp), cardBg);
        gd.setStroke(Math.max(1, Math.round(Views.dp(context, 1))), cardStroke);
        return gd;
    }

    public static String formatBytes(long bytes) {
        if (bytes < 0) {
            return "--";
        }
        if (bytes >= 1024L * 1024 * 1024) {
            return String.format(Locale.US, "%.1f GB", bytes / (1024.0 * 1024 * 1024));
        }
        if (bytes >= 1024L * 1024) {
            return String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024));
        }
        if (bytes >= 1024) {
            return String.format(Locale.US, "%.0f KB", bytes / 1024.0);
        }
        return bytes + " B";
    }

    public static String formatMbps(double mbps) {
        if (Double.isNaN(mbps) || mbps < 0) {
            return "--";
        }
        return String.format(Locale.US, "%.1f MB/s", mbps);
    }
}
