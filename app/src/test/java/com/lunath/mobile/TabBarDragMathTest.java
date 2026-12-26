package com.lunath.mobile;

import org.junit.Test;

import static org.junit.Assert.*;

import com.lunath.mobile.ui.ScreenOrientationPolicy;
import com.lunath.mobile.ui.TabBarDragMath;

public class TabBarDragMathTest {

    @Test
    public void alignmentMapsFirstAndLastSlotSymmetrically() {
        assertEquals(-1.0, TabBarDragMath.computeAlignment(0, 5), 1e-6);
        assertEquals(1.0, TabBarDragMath.computeAlignment(4, 5), 1e-6);
        assertEquals(0.0, TabBarDragMath.computeAlignment(2, 5), 1e-6);
    }

    @Test
    public void fingerPositionMapsToExactSlotCenterWithoutJump() {
        float trackLeft = 18f; // 6dp * 3 density
        float trackWidth = 990f;
        int count = 5;
        float slotW = trackWidth / count;
        for (int i = 0; i < count; i++) {
            float fingerX = trackLeft + (i + 0.5f) * slotW;
            double align = TabBarDragMath.alignmentFromPosition(fingerX, trackLeft, trackWidth, count);
            assertEquals("alignment at slot center " + i, TabBarDragMath.computeAlignment(i, count), align, 1e-4);
            float centerX = TabBarDragMath.alignToCenterX(align, trackLeft, trackWidth, count);
            assertEquals("roundtrip center at slot " + i, fingerX, centerX, 0.05f);
        }
    }

    @Test
    public void dragMappingRoundtripIsContinuousBetweenSlots() {
        float trackLeft = 10f, trackWidth = 400f;
        for (float x = trackLeft + 40f; x <= trackLeft + trackWidth - 40f; x += 7.3f) {
            double align = TabBarDragMath.alignmentFromPosition(x, trackLeft, trackWidth, 5);
            float back = TabBarDragMath.alignToCenterX(align, trackLeft, trackWidth, 5);
            assertEquals(x, back, 0.02f);
        }
    }

    @Test
    public void rubberBandResistanceDampsOverdragAndBoundsIt() {
        // Direct resistance math: factor 0.4 and cap 0.3 (matches DraggableIndicatorPhysics)
        assertEquals(1.04, TabBarDragMath.applyRubberBandResistance(1.1), 1e-9);
        assertEquals(1.3, TabBarDragMath.applyRubberBandResistance(2.0), 1e-9);
        assertEquals(-0.04, TabBarDragMath.applyRubberBandResistance(-0.1), 1e-9);
        assertEquals(-0.3, TabBarDragMath.applyRubberBandResistance(-2.0), 1e-9);

        float trackLeft = 0f, trackWidth = 500f;
        // Monotonic pull toward left, and rawX clamps at 0 once finger leaves track so bar never runs away
        double insideAlign = TabBarDragMath.alignmentFromPosition(trackLeft + 60f, trackLeft, trackWidth, 5);
        double leftEdgeAlign = TabBarDragMath.alignmentFromPosition(trackLeft, trackLeft, trackWidth, 5);
        double farLeftAlign = TabBarDragMath.alignmentFromPosition(-4000f, trackLeft, trackWidth, 5);
        assertTrue(insideAlign > leftEdgeAlign);
        assertEquals(leftEdgeAlign, farLeftAlign, 1e-9);
        assertTrue(leftEdgeAlign > -1.5);
        double farRightAlign = TabBarDragMath.alignmentFromPosition(6000f, trackLeft, trackWidth, 5);
        assertTrue(farRightAlign < 1.5);
    }

    @Test
    public void tapSlicesDivideTrackEquallyAndClampOutOfRange() {
        assertEquals(0, TabBarDragMath.indexForTap(0f, 0f, 500f, 5));
        assertEquals(0, TabBarDragMath.indexForTap(99.9f, 0f, 500f, 5));
        assertEquals(1, TabBarDragMath.indexForTap(100f, 0f, 500f, 5));
        assertEquals(4, TabBarDragMath.indexForTap(499f, 0f, 500f, 5));
        assertEquals(0, TabBarDragMath.indexForTap(-20f, 0f, 500f, 5));
        assertEquals(4, TabBarDragMath.indexForTap(900f, 0f, 500f, 5));
    }

    @Test
    public void dropIndexSnapsNearestAndFlingVelocityPushesOneExtraSlot() {
        float trackW = 500f; // 5 slots of 100px -> centers at 50, 150, 250, 350, 450
        // Drop near slot 1 center (x = 160) with slow velocity -> slot 1
        double alignSlow = TabBarDragMath.alignmentFromPosition(160f, 0f, trackW, 5);
        assertEquals(1, TabBarDragMath.resolveDropIndex(alignSlow, 0.0, trackW, 5));
        // Fast flick right (vel > 0.5 * trackW = 250 px/s) pushes from slot 1 to slot 2
        assertEquals(2, TabBarDragMath.resolveDropIndex(alignSlow, 900.0, trackW, 5));
        // Fast flick left pulls to slot 0
        assertEquals(0, TabBarDragMath.resolveDropIndex(alignSlow, -900.0, trackW, 5));
        // Fling at last tab never goes out of bounds
        double alignLast = TabBarDragMath.alignmentFromPosition(450f, 0f, trackW, 5);
        assertEquals(4, TabBarDragMath.resolveDropIndex(alignLast, 5000.0, trackW, 5));
        // Fling at first tab never goes negative
        double alignFirst = TabBarDragMath.alignmentFromPosition(50f, 0f, trackW, 5);
        assertEquals(0, TabBarDragMath.resolveDropIndex(alignFirst, -5000.0, trackW, 5));
    }

    @Test
    public void jellyStretchIsBoundedAndPreservesReasonableAspect() {
        assertEquals(1f, TabBarDragMath.jellyScaleX(0f, 100f), 1e-4);
        float sX = TabBarDragMath.jellyScaleX(80f, 100f);
        assertTrue(sX > 1f && sX <= 1.22f);
        float sY = TabBarDragMath.jellyScaleY(sX);
        assertTrue(sY < 1f && sY >= 0.89f);
    }

    @Test
    public void screenOrientationPolicyNormalizesAndDetectsWideLandscape() {
        assertEquals("auto", ScreenOrientationPolicy.normalize(null));
        assertEquals("auto", ScreenOrientationPolicy.normalize("bogus"));
        assertEquals("portrait", ScreenOrientationPolicy.normalize("portrait"));
        assertEquals("landscape", ScreenOrientationPolicy.normalize("landscape"));
        assertTrue(ScreenOrientationPolicy.isWideLandscapeLayout(2400, 1080, 3f)); // 800dp landscape
        assertFalse(ScreenOrientationPolicy.isWideLandscapeLayout(1080, 2400, 3f)); // portrait
        assertFalse(ScreenOrientationPolicy.isWideLandscapeLayout(1200, 1000, 2.5f)); // 480dp narrow split window
    }
}
