package com.lunath.mobile.ui;

/**
 * Pure-Java math for the floating glass tab bar indicator.
 * Coordinate mapping, rubber-band overdrag resistance, tap slicing and velocity snapping follow
 * the public iOS 26 Liquid Glass tab bar design rules (verified against liquid_glass_widgets 1.14.0
 * DraggableIndicatorPhysics / TabDragGestureMixin). Zero Android dependencies so JUnit can test it directly.
 */
public final class TabBarDragMath {
    public static final double DEFAULT_RESISTANCE = 0.4;
    public static final double MAX_OVERDRAG = 0.3;
    public static final double FLING_VELOCITY_RATIO = 0.5; // fraction of bar width per second

    private TabBarDragMath() {}

    public static float clamp(float v, float lo, float hi) {
        return v < lo ? lo : (v > hi ? hi : v);
    }

    public static double clamp(double v, double lo, double hi) {
        return v < lo ? lo : (v > hi ? hi : v);
    }

    public static int clampInt(int v, int lo, int hi) {
        return v < lo ? lo : (v > hi ? hi : v);
    }

    /** Maps a tab index to alignment in [-1, 1]: index 0 -> -1, last index -> 1. */
    public static double computeAlignment(int index, int itemCount) {
        if (itemCount <= 1) return 0.0;
        double relativeIndex = clamp((double) index / (double) (itemCount - 1), 0.0, 1.0);
        return relativeIndex * 2.0 - 1.0;
    }

    /** iOS-style rubber band resistance beyond [0, 1]. */
    public static double applyRubberBandResistance(double value) {
        if (value < 0) {
            return -Math.min(MAX_OVERDRAG, (-value) * DEFAULT_RESISTANCE);
        }
        if (value > 1) {
            return 1.0 + Math.min(MAX_OVERDRAG, (value - 1.0) * DEFAULT_RESISTANCE);
        }
        return value;
    }

    /**
     * Continuous drag tracking: maps finger X to indicator alignment using indicator-center travel
     * (first slot center at x = trackLeft + slotW/2 maps to align -1; last slot center to align +1).
     * Because the finger's initial press on the selected pill sits inside this range, the pill center
     * tracks the finger 1:1 with zero initial jump.
     */
    public static double alignmentFromPosition(float x, float trackLeft, float trackWidth, int itemCount) {
        if (itemCount <= 1 || trackWidth <= 0f) return 0.0;
        double indicatorWidth = 1.0 / (double) itemCount;
        double draggableRange = 1.0 - indicatorWidth;
        double padding = indicatorWidth / 2.0;
        double rawRelativeX = clamp((double) (x - trackLeft) / (double) trackWidth, 0.0, 1.0);
        double normalizedX = (rawRelativeX - padding) / draggableRange;
        double adjusted = applyRubberBandResistance(normalizedX);
        return adjusted * 2.0 - 1.0;
    }

    /**
     * Inverse of alignmentFromPosition: returns the indicator center X inside the parent view
     * (where track spans [trackLeft, trackLeft + trackWidth]).
     * Supports overdrag (u outside [0,1]) proportionally for smooth rubber band pull.
     */
    public static float alignToCenterX(double align, float trackLeft, float trackWidth, int itemCount) {
        if (itemCount <= 1 || trackWidth <= 0f) return trackLeft + trackWidth / 2f;
        double u = (align + 1.0) / 2.0;
        double slotW = (double) trackWidth / (double) itemCount;
        double firstCenter = trackLeft + slotW / 2.0;
        double lastCenter = trackLeft + trackWidth - slotW / 2.0;
        return (float) (firstCenter + (lastCenter - firstCenter) * u);
    }

    /** Discrete tap hit-testing: divides the track into itemCount equal slices. */
    public static int indexForTap(float x, float trackLeft, float trackWidth, int itemCount) {
        if (itemCount <= 1 || trackWidth <= 0f) return 0;
        float fraction = (x - trackLeft) / trackWidth;
        int idx = (int) Math.floor(fraction * itemCount);
        return clampInt(idx, 0, itemCount - 1);
    }

    /**
     * Release snapping: nearest tab center by position, plus velocity fling (|vx| > 0.5 bar-widths/sec
     * pushes one extra slot in fling direction), clamped to [0, itemCount-1].
     */
    public static int resolveDropIndex(double align, double velocityPxPerSec, float trackWidth, int itemCount) {
        if (itemCount <= 1) return 0;
        double relX = (align + 1.0) / 2.0;
        int positionIndex = clampInt((int) Math.round(relX * (itemCount - 1)), 0, itemCount - 1);
        double rawVelX = velocityPxPerSec / Math.max(1f, trackWidth);
        int target = positionIndex;
        if (rawVelX > FLING_VELOCITY_RATIO && positionIndex < itemCount - 1) {
            target = positionIndex + 1;
        } else if (rawVelX < -FLING_VELOCITY_RATIO && positionIndex > 0) {
            target = positionIndex - 1;
        }
        return clampInt(target, 0, itemCount - 1);
    }

    /** Jelly stretch scaleX based on instantaneous horizontal movement per frame (px). */
    public static float jellyScaleX(float absDeltaPx, float slotWidthPx) {
        if (slotWidthPx <= 1f || absDeltaPx <= 0.2f) return 1.0f;
        float ratio = absDeltaPx / slotWidthPx;
        return 1.0f + (float) Math.min(0.22, ratio * 0.62);
    }

    /** Volume-preserving squash perpendicular to stretch direction. */
    public static float jellyScaleY(float scaleX) {
        return 1.0f - (scaleX - 1.0f) * 0.45f;
    }
}
