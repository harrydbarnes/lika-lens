package com.scope.camera;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class ModeTransitionMotionTest {

    @Test
    public void lerpColorInterpolatesEndpointsAndMidpoint() {
        int white = 0xfffaf9f5;
        int crimson = 0xffd93632;
        assertEquals(white, ModeTransitionMotion.lerpColor(white, crimson, 0f));
        assertEquals(crimson, ModeTransitionMotion.lerpColor(white, crimson, 1f));
        assertEquals(white, ModeTransitionMotion.lerpColor(white, crimson, -0.5f));
        assertEquals(crimson, ModeTransitionMotion.lerpColor(white, crimson, 1.5f));

        int mid = ModeTransitionMotion.lerpColor(0xff000000, 0xffffffff, 0.5f);
        assertEquals(0xff808080, mid);
    }

    @Test
    public void pillStretchAndSquashReturnToIdentityAtEndpoints() {
        assertEquals(1.0f, ModeTransitionMotion.pillStretchScaleX(0f), 1e-5f);
        assertEquals(1.0f, ModeTransitionMotion.pillStretchScaleX(1f), 1e-5f);
        assertEquals(1.0f, ModeTransitionMotion.pillSquashScaleY(0f), 1e-5f);
        assertEquals(1.0f, ModeTransitionMotion.pillSquashScaleY(1f), 1e-5f);

        assertTrue(ModeTransitionMotion.pillStretchScaleX(0.5f) > 1.0f);
        assertTrue(ModeTransitionMotion.pillSquashScaleY(0.5f) < 1.0f);
    }

    @Test
    public void shutterTargetsDistinguishPhotoVideoIdleAndRecording() {
        float photoScale = ModeTransitionMotion.shutterRestingScale(false, false);
        float videoIdleScale = ModeTransitionMotion.shutterRestingScale(true, false);
        float recordingScale = ModeTransitionMotion.shutterRestingScale(true, true);

        assertTrue(photoScale > videoIdleScale);
        assertTrue(videoIdleScale > recordingScale);

        assertEquals(1.0f, ModeTransitionMotion.shutterCornerFraction(false, false), 1e-5f);
        assertEquals(1.0f, ModeTransitionMotion.shutterCornerFraction(true, false), 1e-5f);
        assertTrue(ModeTransitionMotion.shutterCornerFraction(true, true) < 0.5f);
    }

    @Test
    public void lerpBoundsInterpolatesRectCoordinates() {
        float[] out = new float[4];
        ModeTransitionMotion.lerpBounds(0f, 100f, 1000f, 900f, 100f, 200f, 900f, 800f, 0.5f, out);
        assertEquals(50f, out[0], 1e-4f);
        assertEquals(150f, out[1], 1e-4f);
        assertEquals(950f, out[2], 1e-4f);
        assertEquals(850f, out[3], 1e-4f);
    }

    @Test
    public void frameAnchoredOffsetTracksBottomEdgeThroughMorph() {
        float[] out = new float[4];
        float startBottom = 1100f;
        float targetBottom = 1500f;
        ModeTransitionMotion.lerpBounds(0f, 100f, 1000f, startBottom, 0f, 100f, 1000f, targetBottom, 0f, out);
        assertEquals(-400f, ModeTransitionMotion.frameAnchoredOffsetY(out[3], targetBottom), 1e-4f);

        ModeTransitionMotion.lerpBounds(0f, 100f, 1000f, startBottom, 0f, 100f, 1000f, targetBottom, 0.5f, out);
        assertEquals(-200f, ModeTransitionMotion.frameAnchoredOffsetY(out[3], targetBottom), 1e-4f);

        ModeTransitionMotion.lerpBounds(0f, 100f, 1000f, startBottom, 0f, 100f, 1000f, targetBottom, 1f, out);
        assertEquals(0f, ModeTransitionMotion.frameAnchoredOffsetY(out[3], targetBottom), 1e-4f);
    }

    @Test
    public void quickTakeMorphAspectAndCrossfadeScaleFollowStabilization() {
        org.junit.Assert.assertFalse(ModeTransitionMotion.shouldUseVideoAspect(false, false));
        assertTrue(ModeTransitionMotion.shouldUseVideoAspect(true, false));
        assertTrue(ModeTransitionMotion.shouldUseVideoAspect(false, true));
        assertTrue(ModeTransitionMotion.shouldUseVideoAspect(true, true));

        assertTrue(ModeTransitionMotion.isVideoEisEnabled("Cinema OIS + EIS"));
        assertTrue(ModeTransitionMotion.isVideoEisEnabled("Locked (Tripod)"));
        assertTrue(ModeTransitionMotion.isVideoEisEnabled("Active (Action run)"));
        org.junit.Assert.assertFalse(ModeTransitionMotion.isVideoEisEnabled("Optical only (OIS)"));
        org.junit.Assert.assertFalse(ModeTransitionMotion.isVideoEisEnabled("Off (Gimbal / Manual)"));
        org.junit.Assert.assertFalse(ModeTransitionMotion.isVideoEisEnabled(null));

        assertEquals(
                ModeTransitionMotion.QUICKTAKE_EIS_PUSH_SCALE,
                ModeTransitionMotion.quickTakeCrossfadeEndScale(true),
                1e-5f);
        assertEquals(1.0f, ModeTransitionMotion.quickTakeCrossfadeEndScale(false), 1e-5f);
        assertTrue(ModeTransitionMotion.QUICKTAKE_CROSSFADE_DURATION_MS > 0L);
        assertTrue(ModeTransitionMotion.QUICKTAKE_REVEAL_TIMEOUT_MS
                > ModeTransitionMotion.QUICKTAKE_CROSSFADE_DURATION_MS);
    }
}
