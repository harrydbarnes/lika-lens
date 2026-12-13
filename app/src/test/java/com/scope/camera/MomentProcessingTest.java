package com.scope.camera;

import org.junit.Test;
import java.nio.ByteBuffer;
import static org.junit.Assert.*;

public class MomentProcessingTest {
    @Test public void localMotionVetoesStackUntilSettledAndStaleSamplesExpire() {
        SceneMotion motion = new SceneMotion();
        int[] sample = new int[64 * 48];
        motion.sample(sample, 0);
        motion.sample(sample, 150);
        motion.sample(sample, 300);
        assertEquals(SceneMotion.STILL, motion.read(310));
        for (int j = 16; j < 22; j++) java.util.Arrays.fill(sample, j*64+24, j*64+30, 0xffeeeeee);
        motion.sample(sample, 450);
        assertEquals(SceneMotion.MOVING, motion.read(460));
        motion.sample(sample, 600);
        assertEquals(SceneMotion.MOVING, motion.read(615));
        assertEquals(SceneMotion.UNKNOWN, motion.read(1100));
        assertNull(SceneMotion.action(30_000_000L, 6400, 1000, 6400));
        long[] action = SceneMotion.action(32_000_000L, 800, 1000, 6400);
        assertEquals(8_000_000L, action[0]);
        assertEquals(3200L, action[1]);
    }

    @Test public void keepsSubByteStepsAndSceneHeadroom() {
        RawArchive.Frame f = new RawArchive.Frame();
        assertNull(RawDeveloper.calibratedWhite(f, 5000));
        f.xyzToSensor1 = new float[]{1,0,0,0,1,0,0,0,1};
        float[] warm = RawDeveloper.calibratedWhite(f, 3200);
        float[] cool = RawDeveloper.calibratedWhite(f, 6500);
        assertTrue(warm[0] > cool[0] && warm[2] < cool[2]);
        f.xyzToSensor1[0] = Float.NaN;
        assertNull(RawDeveloper.calibratedWhite(f, 5000));
        int prev = -1;
        for (int i = 0; i <= 1023; i++) {
            int c = RawDeveloper.pack10(i*255f/1023, 0, 0);
            assertTrue(c > prev);
            assertEquals(0f, RawDeveloper.blue(c), 0f);
            prev = c;
        }
        SceneLight light = new SceneLight(64, 32);
        light.record(0, 0, 1, 1, 1);
        light.record(32, 0, 2, 2, 2);
        assertTrue(light.gain(32, 0, .95f) > light.gain(0, 0, .95f));
        assertEquals(0f, light.gain(32, 0, .2f), 0f);
        assertTrue(light.bloom(32, 0, 4) > light.bloom(0, 0, 4));
    }

    @Test public void sixLooksPreserveOpaqueOutputAndCachedManualParity() {
        RawArchive.Frame f = new RawArchive.Frame();
        f.width = 128; f.height = 96; f.staticWhiteLevel = 4095;
        f.sensitivityIso = 1600;
        f.colorCorrectionTransform = new float[]{1,0,0,0,1,0,0,0,1};
        f.rawSamples = new byte[f.width*f.height*2];
        ByteBuffer raw = ByteBuffer.wrap(f.rawSamples);
        for (int y=0;y<f.height;y++) for (int x=0;x<f.width;x++)
            raw.putShort((short)(x < 50 ? 200 : (y < 30 ? 4095 : 1600)));
        for (String name : AppSettings.BRAIN_CHOICES) {
            RawDeveloper.Look look = new RawDeveloper.Look();
            look.brain = name; look.easyMode = false; look.tint = 12;
            int[] direct = RawDeveloper.developPixels(f, look, 0);
            RawDeveloper.LinearSceneCache cached = RawDeveloper.prepareLinearScene(f, look, 0);
            assertArrayEquals(direct, RawDeveloper.developFromLinearPixels(cached, look));
            for (int c : direct) assertEquals(255, c >>> 24);
        }
    }

    @Test public void autoProtectsStageLightHueAcrossColourLooks() {
        for (String name : AppSettings.BRAIN_CHOICES) {
            if (name.startsWith("MONO")) continue;
            RawDeveloper.Look look = new RawDeveloper.Look();
            look.brain = name;
            RawDeveloper.PreparedLook p = new RawDeveloper.PreparedLook(look, null, null);
            for (int primary = 0; primary < 3; primary++) {
                float[] rgb = {.02f, .02f, .02f};
                rgb[primary] = 2f;
                int c = RawDeveloper.renderPreparedLook(rgb[0], rgb[1], rgb[2], p, 0, 0, 1);
                int dominant = (c >> (16 - primary * 8)) & 255;
                for (int i = 0; i < 3; i++) if (i != primary)
                    assertTrue(name, dominant > ((c >> (16 - i * 8)) & 255) + 20);
            }
        }
    }

    @Test public void automaticSensorOverridesKeepExposureIntent() {
        RawDeveloper.Look look = new RawDeveloper.Look();
        CaptureRecipe auto = new CaptureRecipe(null, 0, look, null, .18f, true);
        CaptureRecipe manual = new CaptureRecipe(null, 0, look, null, .18f, false);
        assertTrue(auto.automaticExposure);
        assertFalse(manual.automaticExposure);
    }

    @Test public void tintSurvivesRecipesAndChangesPreviewIdentity() {
        RawDeveloper.Look look = new RawDeveloper.Look();
        String key = RawDeveloper.displayLookKey(look, null);
        look.tint = -21;
        assertEquals(-21, look.copy().tint);
        assertEquals(-21, RawDeveloper.Look.fromJson(look.toJson()).tint);
        assertNotEquals(key, RawDeveloper.displayLookKey(look, null));
    }
}