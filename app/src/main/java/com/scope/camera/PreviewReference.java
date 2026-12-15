package com.scope.camera;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.Arrays;

/** Distribution matching avoids aligning moving subjects or retaining preview images. */
final class PreviewReference {
    final float mid, shade, bright, warmY, blueGreen;

    PreviewReference(float mid, float shade, float bright, float warmY, float blueGreen) {
        this.mid = mid;
        this.shade = shade;
        this.bright = bright;
        this.warmY = warmY;
        this.blueGreen = blueGreen;
    }

    static PreviewReference sample(int[] pixels, int width, int height) {
        float mid = RawDeveloper.previewMidTarget(pixels, width, height);
        if (!(mid > 0f)) return null;
        Meter meter = new Meter(width * height);
        for (int i = 0; i < width * height; i++) {
            int c = pixels[i];
            meter.add(RawDeveloper.srgbByteToLinear((c >> 16) & 255),
                    RawDeveloper.srgbByteToLinear((c >> 8) & 255),
                    RawDeveloper.srgbByteToLinear(c & 255));
        }
        return meter.finish(mid);
    }

    static void write(DataOutputStream out, PreviewReference ref) throws IOException {
        out.writeBoolean(ref != null);
        if (ref == null) return;
        out.writeFloat(ref.shade);
        out.writeFloat(ref.bright);
        out.writeFloat(ref.warmY);
        out.writeFloat(ref.blueGreen);
    }

    static PreviewReference read(DataInputStream in, float mid) throws IOException {
        if (!in.readBoolean()) return null;
        PreviewReference ref = new PreviewReference(mid, in.readFloat(), in.readFloat(),
                in.readFloat(), in.readFloat());
        return mid > 0 && mid <= 1 && ref.shade >= 0 && ref.shade <= ref.bright
                && ref.bright <= 1.001f && ref.warmY >= 0 && ref.warmY <= 1
                && ref.blueGreen >= 0 && ref.blueGreen <= 1.2f ? ref : null;
    }

    static final class Meter {
        private final float[] luminance, warm, ratios;
        private int count, samples;

        Meter(int size) {
            luminance = new float[size];
            warm = new float[size];
            ratios = new float[size];
        }

        void add(float r, float g, float b) {
            float y = .2126f * Math.max(0, r) + .7152f * Math.max(0, g) + .0722f * Math.max(0, b);
            luminance[count++] = y;
            if (y > .012f && y < .55f && warmWeight(r, g, b) > .5f) {
                warm[samples] = y;
                ratios[samples++] = b / g;
            }
        }

        PreviewReference finish(float mid) {
            Arrays.sort(luminance, 0, count);
            boolean enough = samples >= Math.max(12, count / 50);
            if (enough) {
                Arrays.sort(warm, 0, samples);
                Arrays.sort(ratios, 0, samples);
            }
            return new PreviewReference(mid, luminance[count * 3 / 10], luminance[count * 95 / 100],
                    enough ? warm[samples / 3] : 0f, enough ? ratios[samples / 2] : 0f);
        }
    }

    // Soft boundaries exclude neutral walls, saturated amber wood and coloured stage lights.
    static float warmWeight(float r, float g, float b) {
        if (g <= 0f || r <= g || b <= 0f) return 0f;
        float red = r / g, blue = b / g;
        return ramp(1.06f, 1.38f, red) * (1 - ramp(2.9f, 3.8f, red))
                * ramp(.22f, .45f, blue) * (1 - ramp(.98f, 1.18f, blue));
    }

    static float ramp(float lo, float hi, float v) {
        float t = Math.max(0f, Math.min(1f, (v - lo) / (hi - lo)));
        return t * t * (3f - 2f * t);
    }

    static final class Match {
        private float fill;
        float shadeGain = 1f, warmGain = 1f, blue, shoulder;

        void fit(PreviewReference target, PreviewReference raw, float gain, float confidence) {
            // A few lamps can dominate exposure while the whole foreground
            // falls below the normal shadow meter. Require a usable RAW signal
            // and a substantially brighter preview before opening the toe.
            float ratio = target.mid / Math.max(.0025f, raw.mid * gain);
            fill = confidence * ramp(.001f, .0035f, raw.mid)
                    * ramp(.025f, .075f, target.mid) * ramp(2f, 5f, ratio)
                    * Math.min(18f, Math.max(0f, ratio - 1f));
            shadeGain += confidence * lift(target.shade, raw.shade, gain, .55f);
            warmGain += confidence * lift(target.warmY, raw.warmY, gain, 1f);
            if (target.warmY > 0 && raw.warmY > 0) {
                blue = confidence * Math.min(.18f, Math.max(0f, target.blueGreen - raw.blueGreen - .025f));
            }
            shoulder = ramp(.52f, .9f, raw.bright * gain)
                    * ramp(.02f, .25f, raw.bright * gain - target.bright);
        }

        private static float lift(float target, float raw, float gain, float cap) {
            if (raw <= .003f || target <= .015f) return 0f;
            return ramp(.003f, .018f, raw) * Math.min(cap, Math.max(0f, target / (raw * gain) - 1.04f));
        }

        float localGain(float y, float local, float weight) {
            // Compare against the existing local lift to avoid applying the exposure twice.
            float requested = shadeGain + Math.max(0f, warmGain - shadeGain) * weight;
            // Never let a bright neighbour darken a shaded pixel. Blend through unity
            // continuously, including where a grid cell switches to compression.
            if (local < 1f) {
                float knee = .28f * (1f - local);
                local += (1f - local) * knee / (knee + y);
            }
            if (requested > 1f && requested > local) {
                float lift = (requested - 1f) * ramp(.004f, .025f, y) / (1f + 16f * y * y);
                local += Math.max(0f, lift - Math.max(0f, local - 1f));
            }
            // A bright pixel inside a dark grid cell should not inherit the shadow boost.
            if (local > 1f && y > .20f) {
                float excess = (y - .20f) * 3f;
                local = 1f + (local - 1f) / (1f + excess * excess);
            }
            if (fill > 0f && y < 1f) {
                // Bound added luminance and taper it to zero at white.
                float headroom = 1f - y;
                float extra = fill * ramp(.0004f, .0025f, y) * headroom * headroom
                        / (1f + fill * y / .28f);
                local = Math.max(local, 1f + extra);
            }
            return local * (1f - .14f * shoulder * ramp(.38f, 1f, y));
        }
    }
}
