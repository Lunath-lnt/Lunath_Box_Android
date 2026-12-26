package com.lunath.mobile.ui;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.PorterDuff;
import android.view.View;

/**
 * Lightweight pure-native real-time frosted glass backdrop (no third-party library).
 * Captures only the small slice of background content directly underneath the floating view into a
 * heavily downscaled bitmap, runs fast separable box blurs on the int pixel array, and lets the
 * caller draw the blurred bitmap inside a rounded capsule path with a glass tint on top.
 */
public final class RealtimeGlassBlur {
    private RealtimeGlassBlur() {}

    /**
     * Captures [sources] overlapping target's bounds into destBitmap (which must be preallocated
     * at downscaled size) and blurs it. Returns true on success.
     */
    public static boolean captureAndBlur(View[] sources, View target, Bitmap destBitmap,
                                         int[] pixelBuf, int[] tmpBuf, int iterations) {
        if (target == null || destBitmap == null) return false;
        int tw = target.getWidth();
        int th = target.getHeight();
        int bw = destBitmap.getWidth();
        int bh = destBitmap.getHeight();
        if (tw <= 0 || th <= 0 || bw <= 0 || bh <= 0) return false;
        if (pixelBuf.length < bw * bh || tmpBuf.length < bw * bh) return false;

        int[] barLoc = new int[2];
        target.getLocationInWindow(barLoc);

        Canvas canvas = new Canvas(destBitmap);
        canvas.drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR);
        float scale = (float) bw / (float) tw;

        if (sources != null) {
            int[] srcLoc = new int[2];
            for (View src : sources) {
                if (src == null || src.getVisibility() != View.VISIBLE) continue;
                if (src.getWidth() <= 0 || src.getHeight() <= 0) continue;
                src.getLocationInWindow(srcLoc);
                float dx = srcLoc[0] - barLoc[0];
                float dy = srcLoc[1] - barLoc[1];
                // Skip sources that do not intersect the target's vertical band in window space.
                if (srcLoc[1] + src.getHeight() <= barLoc[1] || srcLoc[1] >= barLoc[1] + th) continue;
                if (srcLoc[0] + src.getWidth() <= barLoc[0] || srcLoc[0] >= barLoc[0] + tw) continue;
                canvas.save();
                canvas.scale(scale, scale);
                canvas.translate(dx, dy);
                src.draw(canvas);
                canvas.restore();
            }
        }

        destBitmap.getPixels(pixelBuf, 0, bw, 0, 0, bw, bh);
        int radius = Math.max(1, Math.round(bw / 30f));
        boxBlurInPlace(pixelBuf, bw, bh, radius, Math.max(1, iterations), tmpBuf);
        destBitmap.setPixels(pixelBuf, 0, bw, 0, 0, bw, bh);
        return true;
    }

    /**
     * Pure-Java in-place separable box blur on packed ARGB ints (pure bit ops, no Android calls).
     * Three passes approximate a Gaussian bell curve while staying extremely fast.
     */
    public static void boxBlurInPlace(int[] pixels, int w, int h, int radius, int iterations, int[] tmp) {
        if (pixels == null || w <= 0 || h <= 0 || iterations <= 0) return;
        int r = Math.min(radius, Math.max(0, Math.min(w - 1, h - 1)));
        if (r <= 0) return;
        for (int it = 0; it < iterations; it++) {
            blurHorizontal(pixels, tmp, w, h, r);
            blurVertical(tmp, pixels, w, h, r);
        }
    }

    private static void blurHorizontal(int[] src, int[] dst, int w, int h, int r) {
        int div = r * 2 + 1;
        for (int y = 0; y < h; y++) {
            int row = y * w;
            long sa = 0, sr = 0, sg = 0, sb = 0;
            for (int i = -r; i <= r; i++) {
                int p = src[row + clampInt(i, 0, w - 1)];
                sa += (p >>> 24) & 0xFF;
                sr += (p >> 16) & 0xFF;
                sg += (p >> 8) & 0xFF;
                sb += p & 0xFF;
            }
            for (int x = 0; x < w; x++) {
                int a = (int) (sa / div);
                int rr = (int) (sr / div);
                int gg = (int) (sg / div);
                int bb = (int) (sb / div);
                dst[row + x] = (a << 24) | (rr << 16) | (gg << 8) | bb;
                int outP = src[row + clampInt(x - r, 0, w - 1)];
                int inP = src[row + clampInt(x + r + 1, 0, w - 1)];
                sa += ((inP >>> 24) & 0xFF) - ((outP >>> 24) & 0xFF);
                sr += ((inP >> 16) & 0xFF) - ((outP >> 16) & 0xFF);
                sg += ((inP >> 8) & 0xFF) - ((outP >> 8) & 0xFF);
                sb += (inP & 0xFF) - (outP & 0xFF);
            }
        }
    }

    private static void blurVertical(int[] src, int[] dst, int w, int h, int r) {
        int div = r * 2 + 1;
        for (int x = 0; x < w; x++) {
            long sa = 0, sr = 0, sg = 0, sb = 0;
            for (int i = -r; i <= r; i++) {
                int p = src[clampInt(i, 0, h - 1) * w + x];
                sa += (p >>> 24) & 0xFF;
                sr += (p >> 16) & 0xFF;
                sg += (p >> 8) & 0xFF;
                sb += p & 0xFF;
            }
            for (int y = 0; y < h; y++) {
                int a = (int) (sa / div);
                int rr = (int) (sr / div);
                int gg = (int) (sg / div);
                int bb = (int) (sb / div);
                dst[y * w + x] = (a << 24) | (rr << 16) | (gg << 8) | bb;
                int outP = src[clampInt(y - r, 0, h - 1) * w + x];
                int inP = src[clampInt(y + r + 1, 0, h - 1) * w + x];
                sa += ((inP >>> 24) & 0xFF) - ((outP >>> 24) & 0xFF);
                sr += ((inP >> 16) & 0xFF) - ((outP >> 16) & 0xFF);
                sg += ((inP >> 8) & 0xFF) - ((outP >> 8) & 0xFF);
                sb += (inP & 0xFF) - (outP & 0xFF);
            }
        }
    }

    private static int clampInt(int v, int lo, int hi) {
        return v < lo ? lo : (v > hi ? hi : v);
    }
}
