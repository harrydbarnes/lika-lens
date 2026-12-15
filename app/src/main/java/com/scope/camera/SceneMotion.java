package com.scope.camera;

/** Small pre-look preview samples. Missing or stale evidence never permits an auto stack. */
final class SceneMotion {
    static final int UNKNOWN = 0, STILL = 1, MOVING = 2;
    private final int[] previous = new int[64 * 48];
    private long last = -1;
    private int state, steadyPairs, speed;
    private boolean fastCandidate;
    static final int SMALL = 1, ACTIVE = 2, FAST = 3;
    synchronized int speed(long now) { return read(now) == MOVING ? speed : 0; }

    static boolean canAdapt(String flash, boolean rear, boolean clear, long age) {
        return age >= 0 && age <= 300 && ("Off".equals(flash)
                || ("Auto".equals(flash) && rear && clear));
    }
    synchronized void reset() { last = -1; state = UNKNOWN; steadyPairs = 0; }
    synchronized int read(long now) { return last >= 0 && now >= last && now - last <= 450 ? state : UNKNOWN; }

    synchronized void sample(int[] pixels, long now) {
        boolean paired = (last >= 0 && now >= last && now - last <= 450);
        // Compensate uniform lighting changes before counting local differences.
        int sum = 0;
        for (int i = 0; i < previous.length; i++) {
            int c = pixels[i];
            sum += ((54 * ((c >> 16) & 255) + 183 * ((c >> 8) & 255) + 19 * (c & 255)) >> 8) - previous[i];
        }
        int offset = sum / previous.length;
        int changed = 0, peak = 0, strongPeak = 0, strongCount = 0;
        for (int y = 0; y < 48; y += 8) for (int x = 0; x < 64; x += 8) {
            int tile = 0, strong = 0;
            for (int j = y; j < y + 8; j++) for (int i = j * 64 + x; i < j * 64 + x + 8; i++) {
                int c = pixels[i];
                int luma = (54 * ((c >> 16) & 255) + 183 * ((c >> 8) & 255) + 19 * (c & 255)) >> 8;
                int delta = Math.abs(luma - previous[i] - offset);
                if (delta > 16) tile++;
                if (delta > 32) strong++;
                previous[i] = luma;
            }
            peak = Math.max(peak, tile);
            strongPeak = Math.max(strongPeak, strong);
            strongCount += strong;
            changed += tile;
        }
        // Keep the stack veto through a quiet pair, but expire shutter overrides immediately.
        boolean repeated = paired && fastCandidate;
        last = now;
        speed = 0;
        fastCandidate = false;
        if (!paired || Math.abs(offset) > 18) {
            steadyPairs = 0;
            state = UNKNOWN;
        } else if (peak >= 5 || changed >= 60) {
            steadyPairs = 0;
            state = MOVING;
            // Scattered low-contrast changes are enough to reject stacking, but
            // only a concentrated change justifies trading sensor light for speed.
            int average = changed / 48;
            int strongAverage = strongCount / 48;
            boolean concentrated = peak >= 16 && peak >= average * 2 + 4;
            boolean distinct = strongPeak >= 5 && strongPeak >= strongAverage * 2 + 4 + average / 3;
            if (strongPeak >= 40 || (distinct && strongPeak >= 12)
                    || (concentrated && peak >= 24 && strongPeak >= 6)) {
                fastCandidate = strongPeak >= 48 || (strongCount >= 210 && strongPeak >= 24);
                speed = fastCandidate && repeated ? FAST : ACTIVE;
            } else if (distinct || concentrated) {
                speed = SMALL;
            }
        } else if (++steadyPairs >= 2) state = STILL;
    }

    // Preserve metered brightness, with a hard ISO ceiling.
    static long[] action(long ns, int iso, long minNs, int maxIso) {
        return action(ns, iso, minNs, maxIso, ACTIVE);
    }

    static long[] action(long ns, int iso, long minNs, int maxIso, int speed) {
        return action(ns, iso, minNs, maxIso, speed, false);
    }

    static long[] action(long ns, int iso, long minNs, int maxIso, int speed, boolean selfie) {
        // Leave dim selfies on camera AE for small movements. Reserve shorter
        // exposures for clear motion without pushing the front sensor to ISO 6400.
        if (selfie) {
            if (speed == SMALL && iso >= 1000) return null;
            maxIso = Math.min(maxIso, speed == FAST ? 2400 : 1600);
        } else {
            // Reserve the largest ISO trade for sustained, high-contrast action.
            maxIso = Math.min(maxIso, speed == FAST ? 4000 : speed == ACTIVE ? 2000 : 1200);
        }
        long goal = speed == FAST ? 4_000_000L : speed == ACTIVE ? 8_000_000L : 16_666_667L;
        if (speed <= 0 || ns <= goal || iso <= 0 || maxIso <= iso) return null;
        int limit = Math.min(maxIso, 6400);
        if (limit <= iso) return null;
        long target = Math.max(Math.max(minNs, goal), Math.max(ns / (speed == FAST ? 8 : 4), (long)Math.ceil(ns * (double)iso / limit)));
        if (target > ns * .85) return null;
        return new long[]{target, Math.round(ns * (double)iso / target)};
    }
}