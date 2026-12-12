package com.scope.camera;

/** Render-local highlight measurements before tone mapping. Each output row owns its bins. */
final class SceneLight {
    final int stride;
    private final float[] peaks;
    private final int height, shift;
    SceneLight(int w, int h) {
        shift = Math.max(w, h) >= 3000 ? 4 : Math.max(w, h) >= 1200 ? 3 : 2;
        stride = ((w - 1) >> shift) + 1;
        height = h;
        peaks = new float[stride * h];
    }
    void record(int x, int y, float r, float g, float b) {
        float peak = Math.max(r, Math.max(g, b));
        if (peak <= .65f) return;
        int i = y * stride + (x >> shift);
        float signal = .75f * (.2126f*r + .7152f*g + .0722f*b) + .25f * peak;
        if (signal > peaks[i]) peaks[i] = Math.min(4f, signal);
    }
    float bloom(int x, int y, int size) {
        int end = Math.min(stride, ((x + size - 1) >> shift) + 1);
        float sum = 0, max = 0;
        int count = 0;
        for (int j = y; j < Math.min(height, y + size); j++) {
            for (int i = x >> shift; i < end; i++) {
                float energy = Math.max(0f, peaks[j * stride + i] - .85f);
                sum += energy;
                max = Math.max(max, energy);
                count++;
            }
        }
        return Math.min(1f, .58f * sum / Math.max(1, count) + .12f * max);
    }
    float gain(int x, int y, float display) {
        float headroom = Math.max(0f, peaks[y * stride + (x >> shift)] - .8f);
        float gate = Math.min(1f, Math.max(0f, (display - .60f) / .36f));
        return (float)(Math.log1p(Math.min(1.35f, headroom) * gate * gate) / Math.log(2.35));
    }
}