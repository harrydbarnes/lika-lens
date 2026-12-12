package com.scope.camera;

/** Small pre-look preview samples. Missing or stale evidence never permits an auto stack. */
final class SceneMotion {
    static final int UNKNOWN = 0, STILL = 1, MOVING = 2;
    private final int[] previous = new int[64 * 48];
    private long last = -1;
    private int state, steadyPairs;
    synchronized void reset() { last = -1; state = UNKNOWN; steadyPairs = 0; }
    synchronized int read(long now) { return last >= 0 && now >= last && now - last <= 450 ? state : UNKNOWN; }

    synchronized void sample(int[] pixels, long now) {
        boolean paired = (last >= 0 && now >= last && now - last <= 450);
        int changed = 0, peak = 0;
        for (int y = 0; y < 48; y += 8) for (int x = 0; x < 64; x += 8) {
            int tile = 0;
            for (int j = y; j < y + 8; j++) for (int i = j * 64 + x; i < j * 64 + x + 8; i++) {
                int c = pixels[i];
                int luma = (54 * ((c >> 16) & 255) + 183 * ((c >> 8) & 255) + 19 * (c & 255)) >> 8;
                if (Math.abs(luma - previous[i]) > 21) tile++;
                previous[i] = luma;
            }
            peak = Math.max(peak, tile);
            changed += tile;
        }
        last = now;
        if (!paired) { steadyPairs = 0; state = UNKNOWN; }
        else if (peak >= 12 || changed >= 100) { steadyPairs = 0; state = MOVING; }
        else if (++steadyPairs >= 2) state = STILL;
    }

    // Trade at most two stops of ISO for time, preserving the metered exposure product.
    static long[] action(long ns, int iso, long minNs, int maxIso) {
        if (ns <= 10_000_000L || iso <= 0 || maxIso <= iso) return null;
        int limit = Math.min(maxIso, 6400);
        if (limit <= iso) return null;
        long target = Math.max(Math.max(minNs, 8_000_000L), Math.max(ns / 4, (long)Math.ceil(ns * (double)iso / limit)));
        if (target > ns * .85) return null;
        return new long[]{target, Math.round(ns * (double)iso / target)};
    }
}