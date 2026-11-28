package com.scope.camera;

import org.junit.Test;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class VideoOpeningGateTest {
    @Test public void waitsForAnimationPreparationAndResume() {
        assertFalse(VideoOpeningGate.shouldStart(true, false, true, true, true));
        assertFalse(VideoOpeningGate.shouldStart(true, true, false, true, true));
        assertFalse(VideoOpeningGate.shouldStart(true, true, true, false, true));
        assertFalse(VideoOpeningGate.shouldStart(false, true, true, true, true));
        assertFalse(VideoOpeningGate.shouldStart(true, true, true, true, false));
        assertTrue(VideoOpeningGate.shouldStart(true, true, true, true, true));
    }
}
