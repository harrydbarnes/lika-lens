package com.scope.camera;

/** A sampled version of the export's point colour transform. Spatial effects stay export-only. */
final class PreviewLookLut {
    static final int SIZE = 33;
    // Every cube uses the same sRGB coordinates, independent of the recipe.
    private static final float[] LINEAR_AXIS = new float[SIZE];
    static {
        for (int i = 0; i < SIZE; i++) LINEAR_AXIS[i] = RawDeveloper.srgbToLinear(i / (SIZE - 1f));
    }
    final int[] pixels;

    private PreviewLookLut(int[] pixels) { this.pixels = pixels; }

    static PreviewLookLut build(RawDeveloper.Look look) {
        return build(look, null);
    }

    static PreviewLookLut build(RawDeveloper.Look look, RawArchive.Frame frame) {
        RawDeveloper.PreparedLook prepared = RawDeveloper.preparePreviewCubeLook(look.copy(), frame);
        final int[] pixels = new int[SIZE * SIZE * SIZE];
        java.util.stream.IntStream.range(0, SIZE).parallel().forEach(b -> {
            float bf = LINEAR_AXIS[b];
            int bOff = SIZE * b;
            for (int g = 0; g < SIZE; g++) {
                float gf = LINEAR_AXIS[g];
                int bgOff = SIZE * (g + bOff);
                for (int r = 0; r < SIZE; r++) {
                    pixels[r + bgOff] = RawDeveloper.renderDisplayLinear(LINEAR_AXIS[r], gf, bf, prepared);
                }
            }
        });
        return new PreviewLookLut(pixels);
    }
}
