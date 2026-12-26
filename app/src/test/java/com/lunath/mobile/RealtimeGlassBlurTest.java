package com.lunath.mobile;

import org.junit.Test;

import static org.junit.Assert.*;

import com.lunath.mobile.ui.RealtimeGlassBlur;

public class RealtimeGlassBlurTest {

    private static int pack(int a, int r, int g, int b) {
        return ((a & 0xFF) << 24) | ((r & 0xFF) << 16) | ((g & 0xFF) << 8) | (b & 0xFF);
    }

    @Test
    public void solidColorImageRemainsUnchangedAfterBoxBlur() {
        int w = 20, h = 10;
        int[] px = new int[w * h];
        int color = pack(200, 120, 180, 250);
        java.util.Arrays.fill(px, color);
        RealtimeGlassBlur.boxBlurInPlace(px, w, h, 3, 3, new int[w * h]);
        for (int p : px) {
            assertEquals(200, (p >>> 24) & 0xFF);
            assertEquals(120, (p >> 16) & 0xFF);
            assertEquals(180, (p >> 8) & 0xFF);
            assertEquals(250, p & 0xFF);
        }
    }

    @Test
    public void sharpStepEdgeGetsSmoothedByBlur() {
        int w = 40, h = 8;
        int[] px = new int[w * h];
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                px[y * w + x] = x < w / 2 ? pack(255, 255, 255, 255) : pack(255, 0, 0, 0);
            }
        }
        RealtimeGlassBlur.boxBlurInPlace(px, w, h, 4, 3, new int[w * h]);
        // Boundary pixels should now be mid-gray instead of pure black or pure white
        int boundaryR = (px[0 * w + w / 2] >> 16) & 0xFF;
        assertTrue("expected blurred intermediate red value, got " + boundaryR, boundaryR > 60 && boundaryR < 195);
        // Far corners remain close to their original solid values
        assertTrue(((px[0] >> 16) & 0xFF) > 230);
        assertTrue(((px[w - 1] >> 16) & 0xFF) < 25);
    }

    @Test
    public void alphaIsNotStrippedDuringBlur() {
        int w = 16, h = 8;
        int[] px = new int[w * h];
        for (int i = 0; i < px.length; i++) {
            px[i] = (i % 2 == 0) ? pack(255, 255, 255, 255) : pack(0, 0, 0, 0);
        }
        RealtimeGlassBlur.boxBlurInPlace(px, w, h, 2, 2, new int[w * h]);
        long sumA = 0;
        for (int p : px) {
            int a = (p >>> 24) & 0xFF;
            // If alpha were stripped and forced to 255, this would fail immediately
            assertTrue("alpha should be blended, got " + a, a > 15 && a < 235);
            sumA += a;
        }
        double meanA = sumA / (double) px.length;
        assertTrue("mean alpha near 128, got " + meanA, meanA > 110 && meanA < 145);
    }
}
