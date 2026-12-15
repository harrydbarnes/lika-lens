package com.scope.camera;

import org.junit.Test;
import java.nio.ByteBuffer;
import static org.junit.Assert.*;

public class MomentProcessingTest {
    @Test public void smallAndFastMovementChooseDifferentExposureBudgets() {
        SceneMotion m = new SceneMotion();
        int[] sample = new int[64*48];
        m.sample(sample, 0);
        java.util.Arrays.fill(sample, 0, 6, 0xff777777);
        m.sample(sample, 100);
        assertEquals(SceneMotion.SMALL, m.speed(110));
        java.util.Arrays.fill(sample, 0, 320, 0xff777777);
        m.sample(sample, 200);
        assertEquals(SceneMotion.ACTIVE, m.speed(215));
        java.util.Arrays.fill(sample, 0, 320, 0);
        m.sample(sample, 300);
        assertEquals(SceneMotion.FAST, m.speed(315));
        assertEquals(0, m.speed(800));
        assertEquals(16_666_667L, SceneMotion.action(32_000_000L, 400, 1000, 6400, SceneMotion.SMALL)[0]);
        assertArrayEquals(new long[]{4_000_000L, 3200}, SceneMotion.action(32_000_000L, 400, 1000, 6400, SceneMotion.FAST));
        assertEquals(25_600_000L, SceneMotion.action(32_000_000L, 3200, 1000, 6400, SceneMotion.FAST)[0]);
        assertTrue(SceneMotion.canAdapt("Auto", true, true, 100));
        assertFalse(SceneMotion.canAdapt("Auto", true, false, 100));
        assertFalse(SceneMotion.canAdapt("Auto", true, true, 301));
        assertFalse(SceneMotion.canAdapt("Auto", false, true, 100));
        assertFalse(SceneMotion.canAdapt("Torch", true, true, 100));
    }

    @Test public void scatteredNoiseAndLightingChangesDoNotForceShortShutters() {
        SceneMotion m = new SceneMotion();
        int[] pixels = new int[64 * 48];
        m.sample(pixels, 0);
        for (int i = 0; i < pixels.length; i += 9) pixels[i] = 0xff181818;
        m.sample(pixels, 100);
        assertEquals(SceneMotion.MOVING, m.read(100));
        assertEquals(0, m.speed(100));
        java.util.Arrays.fill(pixels, 0xff808080);
        m.sample(pixels, 200);
        assertEquals(SceneMotion.UNKNOWN, m.read(200));
        assertEquals(0, m.speed(200));
        m.reset();
        java.util.Random random = new java.util.Random(12);
        for (int i = 0; i < 20; i++) {
            for (int j = 0; j < pixels.length; j++) pixels[j] = (100 + random.nextInt(41)) * 0x010101;
            m.sample(pixels, i * 100L);
            assertEquals(0, m.speed(i * 100L));
        }
    }

    @Test public void indoorMotionPreservesExposureAndRespectsHardware() {
        long ns = 32_940_000L;
        long[] first = SceneMotion.action(ns, 376, 1000, 6400, SceneMotion.ACTIVE);
        assertEquals(8_235_000L, first[0]);
        assertEquals(1504, first[1]);
        for (int speed = 1; speed <= 3; speed++) {
            for (int iso : new int[]{100, 376, 800, 1600, 3200, 6400}) {
                long[] plan = SceneMotion.action(ns, iso, 1000, 6400, speed);
                if (plan == null) continue;
                assertTrue(plan[0] < ns && plan[0] >= 1000);
                assertTrue(plan[1] <= (speed == 3 ? 4000 : speed == 2 ? 2000 : 1200));
                assertEquals((double) ns * iso, (double) plan[0] * plan[1], plan[0]);
            }
        }
        assertNull(SceneMotion.action(ns, 800, 1000, 900, SceneMotion.ACTIVE));
    }

    @Test public void dimSelfiesKeepLightAndLimitMotionIso() {
        long ns = 66_240_839L;
        assertNull(SceneMotion.action(ns, 1231, 1000, 6400, SceneMotion.SMALL, true));
        for (int speed : new int[]{SceneMotion.ACTIVE, SceneMotion.FAST}) {
            long[] plan = SceneMotion.action(ns, 1231, 1000, 6400, speed, true);
            assertTrue(plan[1] <= (speed == SceneMotion.FAST ? 2400 : 1600));
            assertEquals((double) ns * 1231, (double) plan[0] * plan[1], plan[0]);
        }
        assertNull(SceneMotion.action(ns, 1231, 1000, 1300, SceneMotion.FAST, true));
        RawArchive.Frame f = new RawArchive.Frame();
        RawDeveloper.Look l = new RawDeveloper.Look();
        l.easyMode = true;
        l.chromaNr = AppSettings.DEFAULT_COLOR_NR / 100f;
        f.sensitivityIso = 4923;
        assertTrue(RawDeveloper.resolveEffectiveChromaNr(l, f) >= .70f);
        l.chromaNr = 0f;
        assertEquals(0f, RawDeveloper.resolveEffectiveChromaNr(l, f), 0f);
    }

    @Test public void sensorNoiseIsReducedWithoutBlendingAcrossEdges() {
        assertTrue(RawDeveloper.cleanSite(.055f,.05f,.05f,.05f,.05f,1f) < .053f);
        assertEquals(.055f, RawDeveloper.cleanSite(.055f,.05f,.3f,.05f,.05f,1f), 0f);
        RawArchive.Frame f = new RawArchive.Frame();
        RawDeveloper.Look l = new RawDeveloper.Look();
        l.easyMode = true;
        f.sensitivityIso = 400;
        float low = new RawDeveloper.PreparedLook(l, f, null).grainAmount;
        f.sensitivityIso = 3200;
        assertTrue(new RawDeveloper.PreparedLook(l, f, null).grainAmount < low);
        l.easyMode = false;
        assertEquals(0f, RawDeveloper.sensorCleanup(l, f), 0f);
    }

    @Test public void burstKeepsFirstFrameAtMovingEdgesAndBlendsQuietAreas() {
        short[] base = new short[64*48];
        java.util.Arrays.fill(base, (short) 200);
        short[] next = new short[base.length];
        java.util.Arrays.fill(next, (short) 210);
        int centre = 24*64+32;
        next[centre-1] = next[centre+1] = 900;
        NightStacker.RawAccumulator acc = new NightStacker.RawAccumulator(64,48,1023);
        acc.addFrame(base);
        acc.addFrame(next);
        short[] result = acc.finishShorts();
        assertEquals(200, result[centre]);
        assertTrue(result[64*8+8] > 200);
    }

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
        assertEquals(0, motion.speed(615));
        assertEquals(SceneMotion.UNKNOWN, motion.read(1100));
        assertNull(SceneMotion.action(30_000_000L, 6400, 1000, 6400));
        long[] action = SceneMotion.action(32_000_000L, 800, 1000, 6400);
        assertEquals(12_800_000L, action[0]);
        assertEquals(2000L, action[1]);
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