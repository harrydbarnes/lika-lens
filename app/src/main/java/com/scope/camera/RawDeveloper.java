package com.scope.camera;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.hardware.camera2.CameraCharacteristics;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Locale;
import org.json.JSONException;
import org.json.JSONObject;

/** Scene-linear RAW development followed by the authored Lika Lens display rendering. */
final class RawDeveloper {
    private static final int MAX_RENDER_PIXELS = 50_000_000;
    private static final int[] SRGB_LUT = buildSrgbLut();
    private static final float[] SRGB_FLOAT_LUT = buildSrgbFloatLut();
    private static final float[] SRGB_TO_LINEAR_256 = buildSrgbToLinear256Lut();
    private RawDeveloper() { }

    static final class Look {
        String brain = "LIKA / FILM";
        String grainStructure = "Fine · 35 mm";
        int whiteBalanceKelvin;
        int tint;
        float exposureEv;
        float warmth;
        float contrast = 1.12f;
        float pivot = .20f;
        float saturation = .98f;
        float colorRollOff = .72f;
        float highlights = .68f;
        float shadows = .36f;
        float grain = .22f;
        float halation = .16f;
        float sharpening = .06f;
        float chromaNr = .15f;
        float vignette = .10f;
        String aspectRatio;
        boolean flipHorizontal;
        String highlightRecovery = AppSettings.HL_REC_AUTO;
        String shadowProfile = AppSettings.SHADOW_PROFILE_AUTO;
        String toneCurve = "Filmic S-Curve";
        String grainResponse = "Luminance-weighted";
        boolean easyMode = true;
        String skinProtectionMode = AppSettings.OVERRIDE_AUTO;
        String smartVibranceMode = AppSettings.OVERRIDE_AUTO;
        boolean skinProtection = true;
        boolean smartVibrance = true;
        boolean opticalCorrection = true;
        String frameBorder = "None";
        String lutName = "None";
        float lutIntensity = 1.0f;
        String colorSpace = AppSettings.COLOR_SPACE_SRGB;
        String filmPushPull = "Box Speed · EI 400 (Standard)";
        boolean ultraHdr = true;

        static Look fromPreferences(Context context) {
            Look look = new Look();
            look.brain = AppSettings.brain(context);
            look.tint = Math.max(-50, Math.min(50, AppSettings.getInt(context, AppSettings.TINT, 0)));
            look.whiteBalanceKelvin = AppSettings.resolveWhiteBalanceKelvin(context);
            look.exposureEv = AppSettings.getInt(context, AppSettings.EXPOSURE, AppSettings.DEFAULT_EXPOSURE) / 10f;
            look.warmth = (AppSettings.getInt(context, AppSettings.WARMTH, AppSettings.DEFAULT_WARMTH) - 50) / 50f;
            look.contrast = AppSettings.getInt(context, AppSettings.CONTRAST, AppSettings.DEFAULT_CONTRAST) / 100f;
            look.pivot = AppSettings.getInt(context, AppSettings.PIVOT, AppSettings.DEFAULT_PIVOT) / 100f;
            look.saturation = AppSettings.getInt(context, AppSettings.SATURATION, AppSettings.DEFAULT_SATURATION) / 100f;
            look.colorRollOff = AppSettings.getInt(context, AppSettings.COLOR_ROLLOFF, AppSettings.DEFAULT_COLOR_ROLLOFF) / 100f;
            look.highlights = AppSettings.getInt(context, AppSettings.HIGHLIGHTS, AppSettings.DEFAULT_HIGHLIGHTS) / 100f;
            look.shadows = AppSettings.getInt(context, AppSettings.SHADOWS, AppSettings.DEFAULT_SHADOWS) / 100f;
            look.grain = AppSettings.getInt(context, AppSettings.GRAIN, AppSettings.DEFAULT_GRAIN) / 100f;
            look.halation = AppSettings.getInt(context, AppSettings.HALATION, AppSettings.DEFAULT_HALATION) / 100f;
            look.sharpening = AppSettings.getInt(context, AppSettings.SHARPEN, AppSettings.DEFAULT_SHARPEN) / 100f;
            look.chromaNr = AppSettings.getInt(context, AppSettings.COLOR_NR, AppSettings.DEFAULT_COLOR_NR) / 100f;
            look.vignette = AppSettings.getInt(context, AppSettings.VIGNETTE, AppSettings.DEFAULT_VIGNETTE) / 100f;
            String grainStruct = AppSettings.get(context, AppSettings.GRAIN_STRUCTURE, AppSettings.GRAIN_STRUCTURE_CHOICES[0]);
            look.grainStructure = "Monochrome".equals(grainStruct) ? AppSettings.GRAIN_STRUCTURE_CHOICES[0] : grainStruct;
            look.aspectRatio = AppSettings.get(context, AppSettings.ASPECT_RATIO, "4:3");
            look.highlightRecovery = AppSettings.get(context, AppSettings.HIGHLIGHT_RECOVERY, AppSettings.HL_REC_AUTO);
            look.shadowProfile = AppSettings.get(context, AppSettings.SHADOW_PROFILE, AppSettings.SHADOW_PROFILE_AUTO);
            look.toneCurve = AppSettings.get(context, AppSettings.TONE_CURVE, "Filmic S-Curve");
            look.grainResponse = AppSettings.get(context, AppSettings.GRAIN_RESPONSE, "Luminance-weighted");
            look.easyMode = AppSettings.getBoolean(context, AppSettings.EASY_MODE, true);
            look.skinProtectionMode = AppSettings.get(context, AppSettings.SKIN_PROTECTION_MODE, AppSettings.OVERRIDE_AUTO);
            look.smartVibranceMode = AppSettings.get(context, AppSettings.SMART_VIBRANCE_MODE, AppSettings.OVERRIDE_AUTO);
            look.skinProtection = !AppSettings.OVERRIDE_OFF.equals(look.skinProtectionMode);
            look.smartVibrance = !AppSettings.OVERRIDE_OFF.equals(look.smartVibranceMode);
            look.opticalCorrection = AppSettings.getBoolean(context, AppSettings.OPTICAL_CORRECTION, true);
            look.frameBorder = AppSettings.get(context, AppSettings.FRAME_BORDER, "None");
            look.lutName = AppSettings.get(context, AppSettings.LUT_NAME, "None");
            look.lutIntensity = AppSettings.getInt(context, AppSettings.LUT_INTENSITY, AppSettings.DEFAULT_LUT_INTENSITY) / 100f;
            String cs = AppSettings.get(context, AppSettings.COLOR_SPACE, AppSettings.COLOR_SPACE_SRGB);
            look.colorSpace = (cs != null && cs.contains("709")) ? AppSettings.COLOR_SPACE_SRGB : cs;
            look.filmPushPull = AppSettings.get(context, AppSettings.FILM_PUSH_PULL, "Box Speed · EI 400 (Standard)");
            look.ultraHdr = AppSettings.getBoolean(context, AppSettings.ULTRA_HDR, true);
            return look;
        }

        Look copy() {
            Look c = new Look();
            c.brain = brain; c.grainStructure = grainStructure;
            c.tint = tint;
            c.whiteBalanceKelvin = whiteBalanceKelvin; c.exposureEv = exposureEv; c.warmth = warmth;
            c.contrast = contrast; c.pivot = pivot; c.saturation = saturation; c.colorRollOff = colorRollOff;
            c.highlights = highlights; c.shadows = shadows; c.grain = grain;
            c.halation = halation; c.sharpening = sharpening; c.chromaNr = chromaNr;
            c.vignette = vignette;
            c.aspectRatio = aspectRatio;
            c.flipHorizontal = flipHorizontal;
            c.highlightRecovery = highlightRecovery;
            c.shadowProfile = shadowProfile;
            c.toneCurve = toneCurve;
            c.grainResponse = grainResponse;
            c.easyMode = easyMode;
            c.skinProtectionMode = skinProtectionMode;
            c.smartVibranceMode = smartVibranceMode;
            c.skinProtection = skinProtection;
            c.smartVibrance = smartVibrance;
            c.opticalCorrection = opticalCorrection;
            c.frameBorder = frameBorder;
            c.lutName = lutName;
            c.lutIntensity = lutIntensity;
            c.colorSpace = colorSpace;
            c.filmPushPull = filmPushPull;
            c.ultraHdr = ultraHdr;
            return c;
        }

        String toJson() {
            try {
                JSONObject o = new JSONObject();
                o.put("brain", brain);
                o.put("grainStructure", grainStructure);
                o.put("tint", tint);
                o.put("whiteBalanceKelvin", whiteBalanceKelvin);
                o.put("exposureEv", (double) exposureEv);
                o.put("warmth", (double) warmth);
                o.put("contrast", (double) contrast);
                o.put("pivot", (double) pivot);
                o.put("saturation", (double) saturation);
                o.put("colorRollOff", (double) colorRollOff);
                o.put("highlights", (double) highlights);
                o.put("shadows", (double) shadows);
                o.put("grain", (double) grain);
                o.put("halation", (double) halation);
                o.put("sharpening", (double) sharpening);
                o.put("chromaNr", (double) chromaNr);
                o.put("vignette", (double) vignette);
                if (aspectRatio != null) o.put("aspectRatio", aspectRatio);
                o.put("flipHorizontal", flipHorizontal);
                o.put("highlightRecovery", highlightRecovery);
                o.put("shadowProfile", shadowProfile);
                o.put("toneCurve", toneCurve);
                o.put("grainResponse", grainResponse);
                o.put("easyMode", easyMode);
                if (skinProtectionMode != null) o.put("skinProtectionMode", skinProtectionMode);
                if (smartVibranceMode != null) o.put("smartVibranceMode", smartVibranceMode);
                o.put("skinProtection", skinProtection);
                o.put("smartVibrance", smartVibrance);
                o.put("opticalCorrection", opticalCorrection);
                o.put("frameBorder", frameBorder);
                o.put("lutName", lutName != null ? lutName : "None");
                o.put("lutIntensity", (double) lutIntensity);
                if (colorSpace != null) o.put("colorSpace", colorSpace);
                if (filmPushPull != null) o.put("filmPushPull", filmPushPull);
                o.put("ultraHdr", ultraHdr);
                return o.toString();
            } catch (JSONException e) {
                return null;
            }
        }

        static Look fromJson(String jsonStr) {
            if (jsonStr == null || jsonStr.trim().isEmpty()) return null;
            try {
                JSONObject o = new JSONObject(jsonStr);
                Look look = new Look();
                if (o.has("brain")) look.brain = o.getString("brain");
                if (o.has("grainStructure")) {
                    String gs = o.getString("grainStructure");
                    look.grainStructure = "Monochrome".equals(gs) ? AppSettings.GRAIN_STRUCTURE_CHOICES[0] : gs;
                }
                look.tint = Math.max(-50, Math.min(50, o.optInt("tint", 0)));
                if (o.has("whiteBalanceKelvin")) look.whiteBalanceKelvin = o.getInt("whiteBalanceKelvin");
                if (o.has("exposureEv")) look.exposureEv = (float) o.getDouble("exposureEv");
                if (o.has("warmth")) look.warmth = (float) o.getDouble("warmth");
                if (o.has("contrast")) look.contrast = (float) o.getDouble("contrast");
                if (o.has("pivot")) look.pivot = (float) o.getDouble("pivot");
                if (o.has("saturation")) look.saturation = (float) o.getDouble("saturation");
                if (o.has("colorRollOff")) look.colorRollOff = (float) o.getDouble("colorRollOff");
                if (o.has("highlights")) look.highlights = (float) o.getDouble("highlights");
                if (o.has("shadows")) look.shadows = (float) o.getDouble("shadows");
                if (o.has("grain")) look.grain = (float) o.getDouble("grain");
                if (o.has("halation")) look.halation = (float) o.getDouble("halation");
                if (o.has("sharpening")) look.sharpening = (float) o.getDouble("sharpening");
                if (o.has("chromaNr")) look.chromaNr = (float) o.getDouble("chromaNr");
                if (o.has("vignette")) look.vignette = (float) o.getDouble("vignette");
                if (o.has("aspectRatio")) look.aspectRatio = o.getString("aspectRatio");
                if (o.has("flipHorizontal")) look.flipHorizontal = o.getBoolean("flipHorizontal");
                if (o.has("highlightRecovery")) look.highlightRecovery = o.getString("highlightRecovery");
                if (o.has("shadowProfile")) look.shadowProfile = o.getString("shadowProfile");
                if (o.has("toneCurve")) look.toneCurve = o.getString("toneCurve");
                if (o.has("grainResponse")) look.grainResponse = o.getString("grainResponse");
                if (o.has("easyMode")) look.easyMode = o.getBoolean("easyMode");
                if (o.has("skinProtectionMode")) {
                    look.skinProtectionMode = o.getString("skinProtectionMode");
                    look.skinProtection = !AppSettings.OVERRIDE_OFF.equals(look.skinProtectionMode);
                } else if (o.has("skinProtection")) {
                    look.skinProtection = o.getBoolean("skinProtection");
                    look.skinProtectionMode = look.skinProtection ? AppSettings.OVERRIDE_AUTO : AppSettings.OVERRIDE_OFF;
                }
                if (o.has("smartVibranceMode")) {
                    look.smartVibranceMode = o.getString("smartVibranceMode");
                    look.smartVibrance = !AppSettings.OVERRIDE_OFF.equals(look.smartVibranceMode);
                } else if (o.has("smartVibrance")) {
                    look.smartVibrance = o.getBoolean("smartVibrance");
                    look.smartVibranceMode = look.smartVibrance ? AppSettings.OVERRIDE_AUTO : AppSettings.OVERRIDE_OFF;
                }
                if (o.has("opticalCorrection")) look.opticalCorrection = o.getBoolean("opticalCorrection");
                if (o.has("frameBorder")) look.frameBorder = o.getString("frameBorder");
                if (o.has("lutName")) look.lutName = o.getString("lutName");
                if (o.has("lutIntensity")) look.lutIntensity = (float) o.getDouble("lutIntensity");
                if (o.has("colorSpace")) {
                    String cs = o.getString("colorSpace");
                    look.colorSpace = cs.contains("709") ? AppSettings.COLOR_SPACE_SRGB : cs;
                }
                if (o.has("filmPushPull")) look.filmPushPull = o.getString("filmPushPull");
                if (o.has("ultraHdr")) look.ultraHdr = o.getBoolean("ultraHdr");
                return look;
            } catch (JSONException e) {
                return null;
            }
        }
    }

    private static final int BRAIN_ID_LIKA_FILM = 0;
    private static final int BRAIN_ID_KODACHROME = 1;
    private static final int BRAIN_ID_FUJI_ETERNA = 2;
    private static final int BRAIN_ID_BLEACH = 3;
    private static final int BRAIN_ID_MONO = 4;
    private static final int BRAIN_ID_NEUTRAL = 5;

    private static final int CURVE_FILMIC = 0;
    private static final int CURVE_LINEAR = 1;
    private static final int CURVE_LOG = 2;

    private static final int HL_AUTO = 0;
    private static final int HL_ADAPTIVE = 1;
    private static final int HL_SUBTRACTIVE = 2;
    private static final int HL_HARD = 3;

    private static final float INV_LOG1P_7 = 1.0f / (float) Math.log1p(7.0);
    private static final int TONE_LUT_SIZE = 2048;
    private static final float TONE_LUT_MAX_Y = 4.0f;
    private static final float TONE_LUT_INV_MAX_Y = 1.0f / TONE_LUT_MAX_Y;

    /** Precomputed frame-invariant look constants to eliminate per-pixel String checks and redundant math. */
    static final class PreparedLook {
        final Look look;
        final boolean displayReferred;
        final boolean outputDisplayP3;
        final int brainId;
        final int curveId;
        final int hlRecId;
        final float autoHlStrength;
        final boolean liftedShadows;
        final float safePivot;
        final float safeContrast;
        final float toeContrast;
        final float logPivot;
        final float invSafeLogPivot;
        final float logContrast;
        final float shadowDepth;
        final float knee;
        final float shoulderSpan;
        final float satBase;
        final float rollOff;
        final float rollOffSlope;
        final boolean applySkinProtection;
        final boolean applySmartVibrance;
        final float ambientWarmthFactor;
        final boolean fluorescentSpike;
        final float grainAmount;
        final int grainScale;
        final int coarseDiv;
        final float fineWeight;
        final float coarseWeight;
        final float grainAmplitude;
        final boolean uniformGrain;
        final LutManager.Lut3D lut;
        final float lutIntensity;
        final float exposureScale;
        final float displayWbShift;
        final float tintRB, tintG;
        boolean highPrecision;
        PreviewReference.Match match;
        SceneLight light;
        final float[] toneLut;

        PreparedLook(Look look, RawArchive.Frame frame, LutManager.Lut3D lut) {
            this(look, frame, lut, false, false);
        }

        PreparedLook(Look look, RawArchive.Frame frame, LutManager.Lut3D lut, boolean displayReferred) {
            this(look, frame, lut, displayReferred, false);
        }

        PreparedLook(Look look, RawArchive.Frame frame, LutManager.Lut3D lut, boolean displayReferred, boolean forSrgbCube) {
            this.look = look != null ? look : new Look();
            this.displayReferred = displayReferred;
            this.outputDisplayP3 = !forSrgbCube
                    && android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O
                    && this.look.colorSpace != null
                    && this.look.colorSpace.contains("Display P3");
            this.exposureScale = (float) Math.pow(2.0, this.look.exposureEv);
            this.displayWbShift = temperatureShift(frame, this.look.whiteBalanceKelvin);
            float green = (float)Math.pow(2, -clamp(this.look.tint, -50, 50) / 160f);
            this.tintRB = 1f / (.2848f + .7152f * green);
            this.tintG = green * tintRB;
            String brain = this.look.brain == null ? "LIKA / FILM" : this.look.brain;
            if (brain.startsWith("MONO")) {
                this.brainId = BRAIN_ID_MONO;
            } else if (brain.startsWith("KODACHROME")) {
                this.brainId = BRAIN_ID_KODACHROME;
            } else if (brain.startsWith("FUJI") || brain.contains("ETERNA")) {
                this.brainId = BRAIN_ID_FUJI_ETERNA;
            } else if (brain.startsWith("BLEACH")) {
                this.brainId = BRAIN_ID_BLEACH;
            } else if (brain.startsWith("NEUTRAL")) {
                this.brainId = BRAIN_ID_NEUTRAL;
            } else {
                this.brainId = BRAIN_ID_LIKA_FILM;
            }

            String pushPull = this.look.filmPushPull == null ? "Box Speed" : this.look.filmPushPull;
            boolean push1 = pushPull.startsWith("+1");
            boolean push2 = pushPull.startsWith("+2");
            boolean pull1 = pushPull.startsWith("-1");

            float effectiveContrast = this.look.contrast;
            float effectivePivot = this.look.pivot;
            if (this.brainId == BRAIN_ID_KODACHROME) {
                effectiveContrast = this.look.contrast * 1.24f;
                effectivePivot = Math.max(0.12f, this.look.pivot * 0.90f);
            } else if (this.brainId == BRAIN_ID_FUJI_ETERNA) {
                effectiveContrast = this.look.contrast * 0.84f;
                effectivePivot = this.look.pivot * 1.10f;
            } else if (this.brainId == BRAIN_ID_BLEACH) {
                effectiveContrast = this.look.contrast * 1.38f;
                effectivePivot = this.look.pivot * 1.10f;
            } else if (this.brainId == BRAIN_ID_MONO) {
                effectiveContrast = this.look.contrast * 1.14f;
            } else if (this.brainId == BRAIN_ID_NEUTRAL) {
                effectiveContrast = this.look.contrast * 0.86f;
                effectivePivot = this.look.pivot * 1.10f;
            } else {
                effectiveContrast = this.look.contrast * 1.06f;
            }
            if (displayReferred) {
                // Camera2 preview and JPEG inputs already include the ISP baseline S-curve (~1.12);
                // normalize relative to 1.12 so NEUTRAL stays display-neutral and film brains don't double-stack.
                if (this.brainId == BRAIN_ID_NEUTRAL) {
                    effectiveContrast = this.look.contrast / 1.12f;
                } else {
                    effectiveContrast = 1.0f + (effectiveContrast - 1.12f) * 0.72f;
                }
                effectivePivot = clamp(effectivePivot * 1.15f, 0.18f, 0.45f);
            }
            if (push1) {
                effectiveContrast *= 1.14f;
                effectivePivot *= 0.92f;
            } else if (push2) {
                effectiveContrast *= 1.28f;
                effectivePivot *= 0.85f;
            } else if (pull1) {
                effectiveContrast *= 0.86f;
                effectivePivot *= 1.12f;
            }
            this.safePivot = clamp(effectivePivot, 0.02f, 0.85f);
            this.safeContrast = clamp(effectiveContrast, 0.35f, 2.50f);
            if (this.look.easyMode && !push1 && !push2) {
                if (displayReferred) {
                    this.toeContrast = this.brainId == BRAIN_ID_NEUTRAL
                            ? this.safeContrast
                            : clamp(this.safeContrast * 0.94f, 0.86f, 1.25f);
                } else if (this.brainId == BRAIN_ID_KODACHROME) {
                    this.toeContrast = clamp(this.safeContrast * 0.78f, 0.95f, 1.12f);
                } else if (this.brainId == BRAIN_ID_BLEACH) {
                    this.toeContrast = clamp(this.safeContrast * 0.96f, 1.05f, 1.45f);
                } else if (this.brainId == BRAIN_ID_FUJI_ETERNA) {
                    this.toeContrast = clamp(this.safeContrast * 0.88f, 0.78f, 0.92f);
                } else if (this.brainId == BRAIN_ID_NEUTRAL) {
                    this.toeContrast = clamp(this.safeContrast * 0.92f, 0.80f, 0.94f);
                } else if (this.brainId == BRAIN_ID_MONO) {
                    this.toeContrast = clamp(this.safeContrast * 0.92f, 0.88f, 1.25f);
                } else {
                    this.toeContrast = clamp(this.safeContrast * 0.88f, 0.88f, 1.05f);
                }
            } else {
                this.toeContrast = this.safeContrast;
            }

            String curve = this.look.toneCurve == null ? "Filmic S-Curve" : this.look.toneCurve;
            if (curve.startsWith("Linear")) {
                this.curveId = CURVE_LINEAR;
            } else if (curve.startsWith("Log")) {
                this.curveId = CURVE_LOG;
            } else {
                this.curveId = CURVE_FILMIC;
            }
            this.logPivot = (float) Math.log1p(this.safePivot * 7.0f) * INV_LOG1P_7;
            this.invSafeLogPivot = 1.0f / Math.max(0.01f, this.logPivot);
            this.logContrast = this.safeContrast * 0.78f;

            String shadowProf = this.look.shadowProfile == null ? AppSettings.SHADOW_PROFILE_AUTO : this.look.shadowProfile;
            float sDepth = clamp(this.look.shadows, 0f, 1f);
            boolean isAutoShadow = shadowProf.startsWith("Auto");
            boolean wantsLifted = shadowProf.startsWith("Lifted")
                    || (isAutoShadow && (this.brainId == BRAIN_ID_FUJI_ETERNA || pull1));
            boolean wantsNeutral = shadowProf.startsWith("Neutral")
                    || (isAutoShadow && this.brainId == BRAIN_ID_NEUTRAL && !pull1);
            if (wantsLifted) {
                this.liftedShadows = !push1 && !push2;
                sDepth *= pull1 ? 0.28f : 0.32f;
                if (displayReferred) {
                    sDepth *= 0.45f;
                }
            } else if (wantsNeutral) {
                this.liftedShadows = false;
                if (this.brainId == BRAIN_ID_NEUTRAL && !push1 && !push2 && !pull1) {
                    sDepth = Math.max(0f, sDepth - 0.36f) * 0.50f;
                } else {
                    sDepth *= 0.45f;
                    if (displayReferred) {
                        sDepth *= 0.45f;
                    }
                }
            } else {
                // Deep Cinema Blacks (explicit override, or Auto brain default for Kodachrome / Bleach / Lika / Mono)
                this.liftedShadows = false;
                if (this.brainId == BRAIN_ID_KODACHROME) {
                    sDepth = Math.min(1.25f, sDepth * 1.15f);
                } else if (this.brainId == BRAIN_ID_BLEACH) {
                    sDepth = Math.min(1.35f, sDepth * 1.30f);
                } else if (this.brainId == BRAIN_ID_NEUTRAL) {
                    sDepth *= 0.85f;
                } else {
                    sDepth *= 0.68f;
                }
                if (displayReferred) {
                    sDepth *= 0.45f;
                }
            }
            if (push1) sDepth = Math.min(1.30f, sDepth * 1.25f + 0.15f);
            else if (push2) sDepth = Math.min(1.45f, sDepth * 1.45f + 0.25f);
            this.shadowDepth = sDepth;

            float shoulder = clamp(this.look.highlights, 0f, 1f);
            if (pull1) shoulder = Math.min(1.0f, shoulder + 0.18f);
            if (this.brainId == BRAIN_ID_FUJI_ETERNA) {
                shoulder = Math.min(1.0f, shoulder + 0.08f);
            }

            String hlRec = this.look.highlightRecovery == null ? AppSettings.HL_REC_AUTO : this.look.highlightRecovery;
            if (hlRec.startsWith("Hard")) {
                this.hlRecId = HL_HARD;
            } else if (hlRec.startsWith("Subtractive")) {
                this.hlRecId = HL_SUBTRACTIVE;
            } else if (hlRec.startsWith("Adaptive")) {
                this.hlRecId = HL_ADAPTIVE;
            } else {
                this.hlRecId = HL_AUTO;
            }

            if (this.hlRecId == HL_HARD) {
                this.knee = 0.90f - 0.10f * shoulder;
                float shoulderCeil = 1.12f - 0.08f * shoulder;
                this.shoulderSpan = Math.max(0.08f, shoulderCeil - this.knee);
            } else {
                this.knee = this.look.easyMode ? (0.78f - 0.30f * shoulder) : (0.86f - 0.24f * shoulder);
                float shoulderCeil = 1.15f - 0.13f * shoulder;
                this.shoulderSpan = Math.max(0.10f, shoulderCeil - this.knee);
            }

            float sb = this.look.saturation;
            if (this.brainId == BRAIN_ID_BLEACH) {
                // ENR silver-retention base: midtones retain gritty muted dye bleed-through while
                // renderPreparedLook suppresses chroma further in dense silver shadows.
                sb *= 0.44f;
            } else if (this.brainId == BRAIN_ID_KODACHROME) {
                sb *= 1.18f;
            } else if (this.brainId == BRAIN_ID_FUJI_ETERNA) {
                sb *= 0.85f;
            } else if (this.brainId == BRAIN_ID_LIKA_FILM) {
                sb *= 1.04f;
            } else if (this.brainId == BRAIN_ID_NEUTRAL) {
                sb = Math.abs(sb - 0.98f) < 0.01f ? 1.00f : sb;
            }
            if (push1) sb *= 1.06f;
            else if (push2) sb *= 0.94f;
            else if (pull1) sb *= 0.90f;
            this.satBase = sb;

            this.rollOff = clamp(this.look.colorRollOff, 0f, 1f);
            this.rollOffSlope = 2f + this.rollOff * 5.5f;

            String skinMode = this.look.skinProtectionMode != null ? this.look.skinProtectionMode
                    : (this.look.skinProtection ? AppSettings.OVERRIDE_AUTO : AppSettings.OVERRIDE_OFF);
            if (AppSettings.OVERRIDE_OFF.equals(skinMode)) {
                this.applySkinProtection = false;
            } else if (AppSettings.OVERRIDE_ON.equals(skinMode)) {
                this.applySkinProtection = this.brainId != BRAIN_ID_MONO;
            } else {
                this.applySkinProtection = this.brainId == BRAIN_ID_LIKA_FILM
                        || this.brainId == BRAIN_ID_KODACHROME
                        || this.brainId == BRAIN_ID_FUJI_ETERNA;
            }

            String vibMode = this.look.smartVibranceMode != null ? this.look.smartVibranceMode
                    : (this.look.smartVibrance ? AppSettings.OVERRIDE_AUTO : AppSettings.OVERRIDE_OFF);
            if (AppSettings.OVERRIDE_OFF.equals(vibMode)) {
                this.applySmartVibrance = false;
            } else if (AppSettings.OVERRIDE_ON.equals(vibMode)) {
                this.applySmartVibrance = this.brainId != BRAIN_ID_MONO;
            } else {
                this.applySmartVibrance = this.brainId == BRAIN_ID_LIKA_FILM
                        || this.brainId == BRAIN_ID_KODACHROME
                        || this.brainId == BRAIN_ID_FUJI_ETERNA;
            }

            this.fluorescentSpike = isFluorescentSpike(this.look, frame);
            this.ambientWarmthFactor = computeAmbientWarmth(this.look, frame, this.fluorescentSpike);

            float hlPressure = this.look.easyMode ? 0.35f : 0.25f;
            if (this.look.exposureEv > 0f) {
                hlPressure += 0.25f * clamp(this.look.exposureEv / 1.5f, 0f, 1f);
            }
            if (this.ambientWarmthFactor < 0.75f) {
                hlPressure += 0.20f * clamp((0.75f - this.ambientWarmthFactor) / 0.40f, 0f, 1f);
            }
            if (this.brainId == BRAIN_ID_KODACHROME || this.brainId == BRAIN_ID_BLEACH) {
                hlPressure += 0.20f;
            }
            if (frame != null && (frame.previewMidTarget > 0.22f || frame.aeCompensationEv < -0.3f)) {
                hlPressure += 0.15f;
            }
            this.autoHlStrength = clamp(hlPressure, 0.15f, 1.0f);

            float gAmt = clamp(this.look.grain, 0f, 1f);
            if (this.look.easyMode && frame != null && frame.sensitivityIso > 0) {
                if (frame.sensitivityIso < 100) {
                    gAmt *= 0.75f;
                } else {
                    gAmt *= 1f - .38f * smoothstep(320f, 1600f, frame.sensitivityIso)
                            - .35f * smoothstep(1600f, 6400f, frame.sensitivityIso);
                }
            }
            if (push1) gAmt = clamp(gAmt * 1.35f + 0.04f, 0f, 1f);
            else if (push2) gAmt = clamp(gAmt * 1.75f + 0.09f, 0f, 1f);
            else if (pull1) gAmt *= 0.65f;
            this.grainAmount = gAmt;
            String gStruct = this.look.grainStructure == null ? AppSettings.GRAIN_STRUCTURE_CHOICES[0] : this.look.grainStructure;
            if ("Monochrome".equals(gStruct)) gStruct = AppSettings.GRAIN_STRUCTURE_CHOICES[0];
            int baseScale = gStruct.startsWith("Coarse") ? 5 : gStruct.startsWith("Soft") ? 2 : 1;
            if (push2 && baseScale < 2) baseScale = 2;
            this.grainScale = baseScale;
            this.coarseDiv = this.grainScale * 3;
            if (gStruct.startsWith("Coarse")) {
                this.fineWeight = 0.28f;
                this.coarseWeight = 0.72f;
                this.grainAmplitude = 16.5f;
            } else if (gStruct.startsWith("Soft")) {
                this.fineWeight = 0.25f;
                this.coarseWeight = 0.75f;
                this.grainAmplitude = 10.5f;
            } else {
                this.fineWeight = 0.72f;
                this.coarseWeight = 0.28f;
                this.grainAmplitude = 13.0f;
            }
            String gResp = this.look.grainResponse == null ? "Luminance-weighted" : this.look.grainResponse;
            this.uniformGrain = gResp.startsWith("Uniform");
            this.lut = lut;
            this.lutIntensity = this.look.lutIntensity;
            this.toneLut = buildToneLut();
        }

        private float[] buildToneLut() {
            if (this.curveId == CURVE_LINEAR) return null;
            float[] table = new float[TONE_LUT_SIZE];
            float invMaxIdx = 1.0f / (TONE_LUT_SIZE - 1);
            for (int i = 0; i < TONE_LUT_SIZE; i++) {
                float u = i * invMaxIdx;
                float y = TONE_LUT_MAX_Y * u * u;
                table[i] = evalToneCurveExact(y);
            }
            return table;
        }

        float evalToneCurveExact(float oldY) {
            if (curveId == CURVE_LINEAR) return oldY;
            if (oldY <= 0f) return 0f;
            if (curveId == CURVE_LOG) {
                float logY = (float) Math.log1p(oldY * 7.0f) * INV_LOG1P_7;
                return logY <= 0f ? 0f : logPivot * (float) Math.pow(logY * invSafeLogPivot, logContrast);
            }
            // C1-continuous H&D filmic transition across the midtone pivot (no derivative kink at safePivot).
            float rel = oldY / safePivot;
            float blend = smoothstep(0.45f, 1.85f, rel);
            // Ease the upper slope before the shoulder so pink clouds retain colour separation.
            float upper = safeContrast;
            if (brainId == BRAIN_ID_KODACHROME && look.easyMode && upper > 1f) {
                upper -= (upper - 1f) * .48f * smoothstep(1f, 2.5f, rel);
            }
            float gamma = toeContrast + (upper - toeContrast) * blend;
            return safePivot * (float) Math.pow(rel, gamma);
        }

        float evalToneCurve(float oldY) {
            if (curveId == CURVE_LINEAR) return oldY;
            if (oldY <= 0f) return 0f;
            if (toneLut != null && oldY <= TONE_LUT_MAX_Y) {
                float pos = (float) Math.sqrt(oldY * TONE_LUT_INV_MAX_Y) * (TONE_LUT_SIZE - 1);
                int idx = (int) pos;
                if (idx >= TONE_LUT_SIZE - 1) return toneLut[TONE_LUT_SIZE - 1];
                float frac = pos - idx;
                return toneLut[idx] + (toneLut[idx + 1] - toneLut[idx]) * frac;
            }
            return evalToneCurveExact(oldY);
        }
    }

    private static boolean isFluorescentSpike(Look look, RawArchive.Frame frame) {
        if (look != null && look.whiteBalanceKelvin > 0 && look.whiteBalanceKelvin < 4000) return false;
        if (frame == null || frame.wbGains == null || frame.wbGains.length < 4) return false;
        float greenGain = (frame.wbGains[1] + frame.wbGains[2]) * .5f;
        return greenGain > 1.35f * frame.wbGains[0] && greenGain > 1.35f * frame.wbGains[3];
    }

    private static float computeAmbientWarmth(Look look, RawArchive.Frame frame, boolean fluo) {
        if (look != null && look.whiteBalanceKelvin > 0 && look.whiteBalanceKelvin < 4000) {
            return clamp(0.5f + 0.5f * (look.whiteBalanceKelvin - 2800f) / 1200f, 0.35f, 1.0f);
        }
        if (frame != null && frame.wbGains != null && frame.wbGains.length >= 4) {
            // Low red / high blue AWB gains indicate warm illumination. Do not add a second
            // full tungsten tint on top of a scene that has already been white balanced.
            float redBlue = frame.wbGains[0] / Math.max(.01f, frame.wbGains[3]);
            float ambWarmth = .35f + .65f * smoothstep(.5f, 1.1f, redBlue);
            if (fluo) {
                ambWarmth = Math.min(ambWarmth, look != null && look.easyMode ? 0.50f : 0.65f);
            }
            return ambWarmth;
        }
        return 1.0f;
    }

    /** Cached scene-linear RGB buffer before user EV & tone/colour grading for fast editor scrubbing. */
    static final class LinearSceneCache {
        final String frameKey;
        final RawArchive.Frame frame;
        final int maxDimension;
        final String aspect;
        final boolean flipHorizontal;
        final int whiteBalanceKelvin;
        final boolean easyMode;
        final float cleanup;
        final boolean opticalCorrection;
        final int outW;
        final int outH;
        final float[] baseRgb;
        final float autoSceneGain;
        final PreviewReference.Match match;
        final int seed;

        LinearSceneCache(RawArchive.Frame frame, int maxDimension, String aspect,
                         boolean flipHorizontal, int whiteBalanceKelvin, boolean easyMode, float cleanup,
                         boolean opticalCorrection, int outW, int outH,
                         float[] baseRgb, float autoSceneGain, int seed, PreviewReference.Match match) {
            this.match = match;
            this.frameKey = frame.key;
            this.frame = frame;
            this.maxDimension = maxDimension;
            this.aspect = aspect;
            this.flipHorizontal = flipHorizontal;
            this.whiteBalanceKelvin = whiteBalanceKelvin;
            this.easyMode = easyMode;
            this.cleanup = cleanup;
            this.opticalCorrection = opticalCorrection;
            this.outW = outW;
            this.outH = outH;
            this.baseRgb = baseRgb;
            this.autoSceneGain = autoSceneGain;
            this.seed = seed;
        }

        boolean matches(RawArchive.Frame candidate, Look look, int targetMaxDim) {
            if (candidate == null || look == null || candidate != this.frame) return false;
            String candidateAspect = look.aspectRatio != null ? look.aspectRatio : candidate.aspectRatio;
            boolean opt = look.opticalCorrection && candidate.lsmGains != null && candidate.lsmCols > 1 && candidate.lsmRows > 1;
            return this.maxDimension == targetMaxDim
                    && this.flipHorizontal == look.flipHorizontal
                    && this.whiteBalanceKelvin == look.whiteBalanceKelvin
                    && this.easyMode == look.easyMode && cleanup == sensorCleanup(look, candidate)
                    && this.opticalCorrection == opt
                    && java.util.Objects.equals(this.aspect, candidateAspect)
                    && java.util.Objects.equals(this.frameKey, candidate.key);
        }
    }

    private static short[] extractRawShorts(RawArchive.Frame frame, ByteBuffer raw) {
        int width = frame.width, height = frame.height;
        java.lang.ref.SoftReference<short[]> cached = frame.decodedSamples;
        if (frame.rawSamples != null && cached != null) {
            short[] existing = cached.get();
            if (existing != null && existing.length == width * height) return existing;
        }
        short[] rawShorts = new short[width * height];
        int totalBytes = width * height * 2;
        if (frame.rawSamples != null && raw.limit() >= totalBytes) {
            raw.position(0);
            raw.asShortBuffer().get(rawShorts);
        } else {
            int rowStride = frame.rowStride;
            int pixelStride = frame.pixelStride;
            if (pixelStride == 2 && rowStride == width * 2 && raw.limit() >= totalBytes) {
                raw.position(0);
                raw.asShortBuffer().get(rawShorts);
            } else if (pixelStride == 2 && raw.limit() >= (height - 1) * rowStride + width * 2) {
                ByteOrder order = raw.order();
                for (int y = 0; y < height; y++) {
                    raw.position(y * rowStride);
                    ByteBuffer slice = raw.slice().order(order);
                    slice.limit(width * 2);
                    slice.asShortBuffer().get(rawShorts, y * width, width);
                }
            } else {
                for (int y = 0; y < height; y++) {
                    int rowStart = y * rowStride;
                    int dstRow = y * width;
                    for (int x = 0; x < width; x++) {
                        int off = rowStart + x * pixelStride;
                        rawShorts[dstRow + x] = (off >= 0 && off + 1 < raw.limit()) ? raw.getShort(off) : 0;
                    }
                }
            }
        }
        if (frame.rawSamples != null && totalBytes <= Runtime.getRuntime().maxMemory() / 8)
            frame.decodedSamples = new java.lang.ref.SoftReference<>(rawShorts);
        return rawShorts;
    }

    static boolean isValidColorMatrix(float[] m) {
        if (m == null || m.length < 9) return false;
        for (int i = 0; i < 9; i++) {
            if (!Float.isFinite(m[i])) return false;
        }
        if (m[0] <= 0.30f || m[4] <= 0.30f || m[8] <= 0.30f) return false;
        float r0 = m[0] + m[1] + m[2];
        float r1 = m[3] + m[4] + m[5];
        float r2 = m[6] + m[7] + m[8];
        if (r0 < 0.65f || r0 > 1.35f || r1 < 0.65f || r1 > 1.35f || r2 < 0.65f || r2 > 1.35f) return false;
        float det = m[0] * (m[4] * m[8] - m[5] * m[7])
                - m[1] * (m[3] * m[8] - m[5] * m[6])
                + m[2] * (m[3] * m[7] - m[4] * m[6]);
        return Math.abs(det) > 0.05f;
    }

    private static void sampleSensorLinearRgb(short[] rawShorts, RawArchive.Frame frame, float white,
                                              int width, int height, int orientation, float dx, float dy,
                                              boolean useQuad, boolean applyLsm,
                                              float gainR, float gainG, float gainB,
                                              boolean hasCct, float[] cct, float[] cameraToXyz,
                                              float[] rgb, float[] lsm, float[] outLinear, float cleanup) {
        int sx, sy;
        switch (orientation) {
            case 90: sx = Math.min(width - 1, (int) dy); sy = Math.max(0, Math.min(height - 1, height - 1 - (int) dx)); break;
            case 180: sx = Math.max(0, Math.min(width - 1, width - 1 - (int) dx)); sy = Math.max(0, Math.min(height - 1, height - 1 - (int) dy)); break;
            case 270: sx = Math.max(0, Math.min(width - 1, width - 1 - (int) dy)); sy = Math.min(height - 1, (int) dx); break;
            default: sx = Math.min(width - 1, (int) dx); sy = Math.min(height - 1, (int) dy); break;
        }
        if (useQuad) sampleQuad(rawShorts, frame, white, sx, sy, rgb, cleanup);
        else demosaicPixel(rawShorts, frame, white, sx, sy, rgb, cleanup);
        float rawR = rgb[0], rawG = rgb[1], rawB = rgb[2];
        float r = rawR, g = rawG, b = rawB;
        if (applyLsm) {
            sampleLsm(frame, sx, sy, lsm);
            float sig = Math.max(r, Math.max(g, b));
            float lsmWeight = smoothstep(0.003f, 0.030f, sig);
            r *= 1f + (lsm[0] - 1f) * lsmWeight;
            g *= 1f + ((lsm[1] + lsm[2]) * 0.5f - 1f) * lsmWeight;
            b *= 1f + (lsm[3] - 1f) * lsmWeight;
        }
        r *= gainR;
        g *= gainG;
        b *= gainB;
        // Sensor highlight clipping reconstruction: when one or more Bayer channels saturate at the
        // photosite (most commonly Green before Red/Blue under daylight WB), multiplying by WB gains
        // creates magenta/pink highlights. Smoothly reconstruct clipped channels toward unclipped
        // channel energy (or peak neutral when all 3 clip), preserving monotonic highlight roll-off.
        if (rawR > 0.92f || rawG > 0.92f || rawB > 0.92f) {
            float cR = smoothstep(0.92f, 0.995f, rawR);
            float cG = smoothstep(0.92f, 0.995f, rawG);
            float cB = smoothstep(0.92f, 0.995f, rawB);
            float uR = 1f - cR, uG = 1f - cG, uB = 1f - cB;
            float unclippedW = uR + uG + uB;
            float peakWb = Math.max(r, Math.max(g, b));
            float ref;
            if (unclippedW > 0.05f) {
                float unclippedMean = (uR * r + uG * g + uB * b) / unclippedW;
                float allClipBlend = smoothstep(0.60f, 0.05f, unclippedW);
                ref = unclippedMean + (peakWb - unclippedMean) * allClipBlend;
            } else {
                ref = peakWb;
            }
            if (cR > 0f && r < ref) r += (ref - r) * cR;
            if (cG > 0f && g < ref) g += (ref - g) * cG;
            if (cB > 0f && b < ref) b += (ref - b) * cB;
        }
        if (hasCct) {
            outLinear[0] = cct[0] * r + cct[1] * g + cct[2] * b;
            outLinear[1] = cct[3] * r + cct[4] * g + cct[5] * b;
            outLinear[2] = cct[6] * r + cct[7] * g + cct[8] * b;
        } else {
            float x = cameraToXyz[0] * r + cameraToXyz[1] * g + cameraToXyz[2] * b;
            float y = cameraToXyz[3] * r + cameraToXyz[4] * g + cameraToXyz[5] * b;
            float z = cameraToXyz[6] * r + cameraToXyz[7] * g + cameraToXyz[8] * b;
            // XYZ D50 to linear sRGB. The camera profile is kept separate from the authored look.
            outLinear[0] = 3.1339f * x - 1.6169f * y - .4906f * z;
            outLinear[1] = -.9785f * x + 1.9160f * y + .0333f * z;
            outLinear[2] = .0720f * x - .2290f * y + 1.4057f * z;
        }
    }

    private static int gradeLinearPixel(float lr, float lg, float lb,
                                        float[] localGainGrid, int lgW, int lgH,
                                        int ox, int oy, int outW, int outH, float nySq,
                                        float vigAmount, PreparedLook prep, int seed) {
        if (prep.light != null) prep.light.record(ox, oy, lr, lg, lb);
        if (localGainGrid != null) {
            float lgain = sampleLocalGain(localGainGrid, lgW, lgH, ox, oy, outW, outH);
            if (lgain > 1.0f) {
                float pixY = Math.max(0f, .2126f * Math.max(0f, lr) + .7152f * Math.max(0f, lg) + .0722f * Math.max(0f, lb));
                float signalGate = smoothstep(0.0020f, 0.012f, pixY);
                lgain = 1.0f + (lgain - 1.0f) * signalGate;
            }
            if (prep.match != null) {
                float y = Math.max(0f, .2126f * lr + .7152f * lg + .0722f * lb);
                float warm = prep.match.warmGain > prep.match.shadeGain || prep.match.blue > 0f
                        ? PreviewReference.warmWeight(lr, lg, lb) : 0f;
                lgain = prep.match.localGain(y, lgain, warm);
                if (warm > 0 && prep.match.blue > 0 && prep.applySkinProtection && prep.brainId != BRAIN_ID_MONO
                        && prep.look.whiteBalanceKelvin == 0 && prep.look.tint == 0) {
                    float restore = prep.match.blue * warm * smoothstep(.01f, .04f, y)
                            * (1f - smoothstep(.24f, .55f, y));
                    lb += lg * restore;
                    lr += lg * restore * .30f;
                }
            }
            lr *= lgain;
            lg *= lgain;
            lb *= lgain;
        }
        int color = renderPreparedLook(lr, lg, lb, prep, ox, oy, seed);
        if (vigAmount > 0f) {
            float nx = outW <= 1 ? 0f : ox / (float) (outW - 1) * 2f - 1f;
            float falloff = Math.max(.72f, 1f - vigAmount * .18f * (nx * nx + nySq));
            color = pack10(red(color) * falloff, green(color) * falloff, blue(color) * falloff);
        }
        return color;
    }

    static float resolveEffectiveChromaNr(Look look, RawArchive.Frame frame) {
        float effectiveChromaNr = look.chromaNr;
        if (look.easyMode && frame.sensitivityIso >= 400
                && Math.abs(effectiveChromaNr - AppSettings.DEFAULT_COLOR_NR / 100f) < 0.01f) {
            effectiveChromaNr = Math.max(effectiveChromaNr,
                    .25f + .15f * (1f - shadowRecoveryConfidence(frame.sensitivityIso))
                            + .45f * smoothstep(640f, 2400f, frame.sensitivityIso));
        }
        return effectiveChromaNr;
    }

    static LinearSceneCache prepareLinearScene(RawArchive.Frame frame, Look look, int maxDimension) {
        if (frame == null || (frame.rawSamples == null && frame.captureBuffer == null)) return null;
        if (look == null) look = new Look();
        final int width = frame.width, height = frame.height;
        final int orientation = normalizeOrientation(frame.orientation);
        final int displayWidth = orientation == 90 || orientation == 270 ? height : width;
        final int displayHeight = orientation == 90 || orientation == 270 ? width : height;
        final String aspect = look.aspectRatio != null ? look.aspectRatio : frame.aspectRatio;
        final float[] crop = cropRect(displayWidth, displayHeight, aspect);
        final float cropWidth = crop[2], cropHeight = crop[3];
        long cropPixels = Math.max(1L, (long) (cropWidth * cropHeight));
        final int step = maxDimension > 0
                ? Math.max(1, (int) Math.ceil(Math.max(cropWidth, cropHeight) / maxDimension))
                : Math.max(1, (int) Math.ceil(Math.sqrt(cropPixels / (double) renderPixelBudget(frame))));
        final int outW = Math.max(1, (int) Math.ceil(cropWidth / step));
        final int outH = Math.max(1, (int) Math.ceil(cropHeight / step));

        final short[] rawShorts = extractRawShorts(frame, frame.rawBuffer());
        final float[] cameraToXyz = profileFor(frame, look.whiteBalanceKelvin);
        final float rawWhite = frame.dynamicWhiteLevel > 0 ? frame.dynamicWhiteLevel : frame.staticWhiteLevel;
        final float white = rawWhite <= 0 ? 65535f : rawWhite;
        final float[] gains = whiteBalanceGains(frame, look.whiteBalanceKelvin);
        final boolean applyLsm = look.opticalCorrection && frame.lsmGains != null && frame.lsmCols > 1 && frame.lsmRows > 1;
        final PreviewReference.Match match = frame.preview != null && look.easyMode && !frame.manualExposure
                ? new PreviewReference.Match() : null;
        final float autoSceneGain = computeSceneExposureGain(rawShorts, frame, white, gains, cameraToXyz,
                crop, orientation, applyLsm, look, match);
        final boolean hasCct = isValidColorMatrix(frame.colorCorrectionTransform);
        final float[] cct = frame.colorCorrectionTransform;
        final boolean flipH = look.flipHorizontal;
        final float cleanup = sensorCleanup(look, frame);
        final boolean useQuad = step >= 2 && width >= 2 && height >= 2;
        final float[] baseRgb = new float[outW * outH * 3];
        final float gainR = gains[0] * autoSceneGain;
        final float gainG = (gains[1] + gains[2]) * 0.5f * autoSceneGain;
        final float gainB = gains[3] * autoSceneGain;

        java.util.stream.IntStream.range(0, outH).parallel().forEach(oy -> {
            float dy = Math.min(crop[1] + cropHeight - .5f, crop[1] + (oy + .5f) * cropHeight / outH);
            int rowBase = oy * outW * 3;
            float[] rgb = new float[3];
            float[] lsm = applyLsm ? new float[4] : null;
            float[] linear = new float[3];
            for (int ox = 0; ox < outW; ox++) {
                float effectiveOx = flipH ? (outW - 1 - ox) : ox;
                float dx = Math.min(crop[0] + cropWidth - .5f, crop[0] + (effectiveOx + .5f) * cropWidth / outW);
                sampleSensorLinearRgb(rawShorts, frame, white, width, height, orientation, dx, dy,
                        useQuad, applyLsm, gainR, gainG, gainB, hasCct, cct, cameraToXyz, rgb, lsm, linear, cleanup);
                int idx = rowBase + ox * 3;
                baseRgb[idx] = linear[0];
                baseRgb[idx + 1] = linear[1];
                baseRgb[idx + 2] = linear[2];
            }
        });

        int seed = frame.key == null ? width * 31 + height : frame.key.hashCode();
        return new LinearSceneCache(frame, maxDimension, aspect, flipH, look.whiteBalanceKelvin,
                look.easyMode, cleanup, applyLsm, outW, outH, baseRgb, autoSceneGain, seed, match);
    }

    static int[] developFromLinearPixels(LinearSceneCache scene, Look look) {
        return developFromLinearPixels(scene, look, null);
    }

    private static int[] developFromLinearPixels(LinearSceneCache scene, Look look, SceneLight[] result) {
        if (scene == null) return null;
        if (look == null) look = new Look();
        final int outW = scene.outW, outH = scene.outH;
        final float[] baseRgb = scene.baseRgb;
        final float evScale = (float) Math.pow(2.0, look.exposureEv);
        final float exposureScale = evScale * scene.autoSceneGain;
        final LutManager.Lut3D lut = (look.lutName != null && !look.lutName.equals("None") && look.lutIntensity > 0.001f)
                ? LutManager.get(look.lutName) : null;
        final PreparedLook prep = new PreparedLook(look, scene.frame, lut);
        prep.match = scene.match;
        prep.highPrecision = true;
        if (look.halation > 0f || (result != null && look.ultraHdr)) prep.light = new SceneLight(outW, outH);
        if (result != null) result[0] = prep.light;
        final int lgW = look.easyMode && !scene.frame.manualExposure ? Math.min(48, Math.max(4, outW)) : 0;
        final int lgH = look.easyMode && !scene.frame.manualExposure ? Math.min(36, Math.max(4, outH)) : 0;
        final float[] localGainGrid = lgW > 0
                ? buildLocalToneGainGridFromLinear(baseRgb, outW, outH, evScale, exposureScale, scene.frame, lgW, lgH, prep.brainId)
                : null;
        final int[] allPixels = new int[outW * outH];
        final float vigAmount = look.vignette;

        java.util.stream.IntStream.range(0, outH).parallel().forEach(oy -> {
            int rowOffset = oy * outW;
            int rgbRowBase = rowOffset * 3;
            float ny = outH <= 1 ? 0f : oy / (float) (outH - 1) * 2f - 1f;
            float nySq = ny * ny;
            for (int ox = 0; ox < outW; ox++) {
                int rIdx = rgbRowBase + ox * 3;
                allPixels[rowOffset + ox] = gradeLinearPixel(
                        baseRgb[rIdx] * evScale, baseRgb[rIdx + 1] * evScale, baseRgb[rIdx + 2] * evScale,
                        localGainGrid, lgW, lgH, ox, oy, outW, outH, nySq, vigAmount, prep, scene.seed);
            }
        });

        applyPostGradeEffects(allPixels, outW, outH, look, prep, scene.frame, scene.seed,
                resolveEffectiveChromaNr(look, scene.frame));
        return allPixels;
    }

    static Bitmap developFromLinear(LinearSceneCache scene, Look look) {
        if (scene == null) return null;
        if (look == null) look = new Look();
        SceneLight[] result = new SceneLight[1];
        int[] pixels = developFromLinearPixels(scene, look, result);
        return finishBitmap(pixels, scene.outW, scene.outH, look, scene.frame, result[0]);
    }

    static int[] developPixels(RawArchive.Frame frame, Look look, int maxDimension) {
        return developPixels(frame, look, maxDimension, null);
    }

    static int[] developPixels(RawArchive.Frame frame, Look look, int maxDimension, int[] outSize) {
        return developPixels(frame, look, maxDimension, outSize, null);
    }

    private static int[] developPixels(RawArchive.Frame frame, Look look, int maxDimension, int[] outSize, SceneLight[] result) {
        if (frame == null || (frame.rawSamples == null && frame.captureBuffer == null)) return null;
        if (look == null) look = new Look();
        final int width = frame.width, height = frame.height;
        final int orientation = normalizeOrientation(frame.orientation);
        final int displayWidth = orientation == 90 || orientation == 270 ? height : width;
        final int displayHeight = orientation == 90 || orientation == 270 ? width : height;
        final String aspect = look.aspectRatio != null ? look.aspectRatio : frame.aspectRatio;
        final float[] crop = cropRect(displayWidth, displayHeight, aspect);
        final float cropWidth = crop[2], cropHeight = crop[3];
        long cropPixels = Math.max(1L, (long) (cropWidth * cropHeight));
        final int step = maxDimension > 0
                ? Math.max(1, (int) Math.ceil(Math.max(cropWidth, cropHeight) / maxDimension))
                : Math.max(1, (int) Math.ceil(Math.sqrt(cropPixels / (double) renderPixelBudget(frame))));
        final int outW = Math.max(1, (int) Math.ceil(cropWidth / step));
        final int outH = Math.max(1, (int) Math.ceil(cropHeight / step));
        if (outSize != null && outSize.length >= 2) {
            outSize[0] = outW;
            outSize[1] = outH;
        }
        final int seed = frame.key == null ? width * 31 + height : frame.key.hashCode();
        final LutManager.Lut3D lut = (look.lutName != null && !look.lutName.equals("None") && look.lutIntensity > 0.001f)
                ? LutManager.get(look.lutName) : null;
        final PreparedLook prep = new PreparedLook(look, frame, lut);
        prep.highPrecision = true;
        if (look.halation > 0f || (result != null && look.ultraHdr)) prep.light = new SceneLight(outW, outH);
        if (result != null) result[0] = prep.light;
        final int[] allPixels = demosaicAndGradePixels(
                frame, look, prep, orientation, crop, cropWidth, cropHeight, step, outW, outH, seed);

        applyPostGradeEffects(allPixels, outW, outH, look, prep, frame, seed,
                resolveEffectiveChromaNr(look, frame));
        return allPixels;
    }

    private static int[] demosaicAndGradePixels(RawArchive.Frame frame, Look look, PreparedLook prep,
                                                int orientation, float[] crop, float cropWidth, float cropHeight,
                                                int step, int outW, int outH, int seed) {
        final int width = frame.width, height = frame.height;
        final short[] rawShorts = extractRawShorts(frame, frame.rawBuffer());
        final float[] cameraToXyz = profileFor(frame, look.whiteBalanceKelvin);
        final float rawWhite = frame.dynamicWhiteLevel > 0 ? frame.dynamicWhiteLevel : frame.staticWhiteLevel;
        final float white = rawWhite <= 0 ? 65535f : rawWhite;
        final float[] gains = whiteBalanceGains(frame, look.whiteBalanceKelvin);
        final boolean applyLsm = look.opticalCorrection && frame.lsmGains != null && frame.lsmCols > 1 && frame.lsmRows > 1;
        final PreviewReference.Match match = frame.preview != null && look.easyMode && !frame.manualExposure
                ? new PreviewReference.Match() : null;
        final float autoSceneGain = computeSceneExposureGain(rawShorts, frame, white, gains, cameraToXyz,
                crop, orientation, applyLsm, look, match);
        prep.match = match;
        final float evScale = (float) Math.pow(2.0, look.exposureEv);
        final int[] allPixels = new int[outW * outH];
        final boolean hasCct = isValidColorMatrix(frame.colorCorrectionTransform);
        final float[] cct = frame.colorCorrectionTransform;
        final boolean flipH = look.flipHorizontal;
        final float vigAmount = look.vignette;
        final float cleanup = sensorCleanup(look, frame);
        final boolean useQuad = step >= 2 && width >= 2 && height >= 2;
        final int lgW = look.easyMode && !frame.manualExposure ? Math.min(48, Math.max(4, outW)) : 0;
        final int lgH = look.easyMode && !frame.manualExposure ? Math.min(36, Math.max(4, outH)) : 0;
        final float[] localGainGrid = lgW > 0
                ? buildLocalToneGainGrid(rawShorts, frame, white, gains, cameraToXyz, hasCct, cct,
                        autoSceneGain, crop, cropWidth, cropHeight, orientation, applyLsm, flipH,
                        outW, outH, lgW, lgH, prep.brainId, useQuad, evScale, cleanup)
                : null;
        final float gainR = gains[0] * autoSceneGain;
        final float gainG = (gains[1] + gains[2]) * 0.5f * autoSceneGain;
        final float gainB = gains[3] * autoSceneGain;

        java.util.stream.IntStream.range(0, outH).parallel().forEach(oy -> {
            float dy = Math.min(crop[1] + cropHeight - .5f,
                    crop[1] + (oy + .5f) * cropHeight / outH);
            int rowOffset = oy * outW;
            float ny = outH <= 1 ? 0f : oy / (float) (outH - 1) * 2f - 1f;
            float nySq = ny * ny;
            float[] rgb = new float[3];
            float[] lsm = applyLsm ? new float[4] : null;
            float[] linear = new float[3];
            for (int ox = 0; ox < outW; ox++) {
                float effectiveOx = flipH ? (outW - 1 - ox) : ox;
                float dx = Math.min(crop[0] + cropWidth - .5f,
                        crop[0] + (effectiveOx + .5f) * cropWidth / outW);
                sampleSensorLinearRgb(rawShorts, frame, white, width, height, orientation, dx, dy,
                        useQuad, applyLsm, gainR, gainG, gainB, hasCct, cct, cameraToXyz, rgb, lsm, linear, cleanup);
                allPixels[rowOffset + ox] = gradeLinearPixel(
                        linear[0] * evScale, linear[1] * evScale, linear[2] * evScale,
                        localGainGrid, lgW, lgH, ox, oy, outW, outH, nySq, vigAmount, prep, seed);
            }
        });
        return allPixels;
    }

    /** maxDimension=0 renders at the sensor's available resolution, within the safety pixel budget. */
    static Bitmap develop(RawArchive.Frame frame, Look look, int maxDimension) {
        if (frame == null || (frame.rawSamples == null && frame.captureBuffer == null)) return null;
        if (look == null) look = new Look();
        int[] outSize = new int[2];
        SceneLight[] result = new SceneLight[1];
        int[] allPixels = developPixels(frame, look, maxDimension, outSize, result);
        if (allPixels == null) return null;
        return finishBitmap(allPixels, outSize[0], outSize[1], look, frame, result[0]);
    }

    private static void applyPostGradeEffects(int[] pixels, int outW, int outH, Look look,
                                              PreparedLook prep, RawArchive.Frame frame, int seed,
                                              float effectiveChromaNr) {
        if (effectiveChromaNr > 0f) applyChromaDenoise(pixels, outW, outH, effectiveChromaNr);
        if (look.halation > 0f) {
            applyHalation(pixels, outW, outH, look.halation,
                    look.aspectRatio != null ? look.aspectRatio : (frame != null ? frame.aspectRatio : null),
                    prep.brainId, prep.light);
        }
        if (look.sharpening > 0f) {
            float confidence = look.easyMode && frame != null ? shadowRecoveryConfidence(frame.sensitivityIso) : 1f;
            applySharpen(pixels, outW, outH, Math.min(.18f, look.sharpening * .18f) * confidence);
        }
        applyFilmGrain(pixels, outW, outH, prep, seed);
        // Grain writes the final dithered pixels directly when enabled.
        if (prep.highPrecision && prep.grainAmount <= 0f) {
            java.util.stream.IntStream.range(0, outH).parallel().forEach(y -> {
                for (int x = 0, i = y * outW; x < outW; x++, i++) {
                    int c = pixels[i];
                    float d = hashNoise(x, y, seed ^ 0x3a19) * .45f;
                    pixels[i] = repack(-1, red(c) + d, green(c) + d, blue(c) + d);
                }
            });
        }
    }

    private static Bitmap finishBitmap(int[] pixels, int outW, int outH, Look look, RawArchive.Frame frame, SceneLight light) {
        boolean hasBorder = look.frameBorder != null && !look.frameBorder.startsWith("None");
        Bitmap bitmap = createColorSpaceAwareBitmap(pixels, outW, outH, look, !hasBorder, light);
        if (hasBorder) {
            int[] pad = borderPadding(outW, outH, look);
            bitmap = applyFrameBorder(bitmap, look, frame);
            if (look.ultraHdr && android.os.Build.VERSION.SDK_INT >= 34 && bitmap != null) {
                attachUltraHdrGainmap(bitmap, pixels, outW, outH, look, light,
                        pad[0], pad[1], outW + pad[0] * 2, outH + pad[1] + pad[2]);
            }
        }
        return bitmap;
    }

    private static Bitmap finishPixels(int[] pixels, int outW, int outH, Look look,
                                       PreparedLook prep, RawArchive.Frame frame, int seed,
                                       float effectiveChromaNr) {
        applyPostGradeEffects(pixels, outW, outH, look, prep, frame, seed, effectiveChromaNr);
        return finishBitmap(pixels, outW, outH, look, frame, null);
    }

    private static Bitmap createColorSpaceAwareBitmap(int[] pixels, int w, int h, Look look, boolean attachHdr, SceneLight light) {
        String colorSpace = look != null ? look.colorSpace : null;
        Bitmap bmp = null;
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O
                && colorSpace != null && colorSpace.contains("Display P3")) {
            try {
                android.graphics.ColorSpace p3 = android.graphics.ColorSpace.get(android.graphics.ColorSpace.Named.DISPLAY_P3);
                if (p3 != null) {
                    // The components have already been transformed into Display P3.
                    // setPixels on a P3 bitmap would interpret them as sRGB and convert again.
                    if (android.os.Build.VERSION.SDK_INT >= 29) {
                        bmp = Bitmap.createBitmap(pixels, w, h, Bitmap.Config.ARGB_8888);
                        bmp.setColorSpace(p3);
                    } else {
                        bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888, false, p3);
                        for (int i = 0; i < pixels.length; i++) {
                            int c = pixels[i];
                            pixels[i] = (c & 0xff00ff00) | ((c & 255) << 16) | ((c >>> 16) & 255);
                        }
                        try {
                            bmp.copyPixelsFromBuffer(java.nio.IntBuffer.wrap(pixels));
                        } finally {
                            for (int i = 0; i < pixels.length; i++) {
                                int c = pixels[i];
                                pixels[i] = (c & 0xff00ff00) | ((c & 255) << 16) | ((c >>> 16) & 255);
                            }
                        }
                    }
                }
            } catch (RuntimeException error) {
                bmp = null;
            }
        }
        if (bmp == null) {
            bmp = Bitmap.createBitmap(pixels, w, h, Bitmap.Config.ARGB_8888);
        }
        if (attachHdr && look != null && look.ultraHdr && android.os.Build.VERSION.SDK_INT >= 34) {
            attachUltraHdrGainmap(bmp, pixels, w, h, look, light, 0, 0, w, h);
        }
        return bmp;
    }

    /**
     * Generates and attaches an ISO 21496-1 Ultra HDR Gainmap on Android 14+ (API 34+) so bright
     * film highlights and warm halation blooms radiate with true optical HDR headroom on OLED displays.
     */
    private static void attachUltraHdrGainmap(Bitmap bmp, int[] pixels, int w, int h, Look look, SceneLight light,
                                              int padLeft, int padTop, int targetW, int targetH) {
        if (bmp == null || pixels == null || w < 8 || h < 8) return;
        if (android.os.Build.VERSION.SDK_INT < 34) return;
        try {
            int gw = Math.max(4, targetW / 4);
            int gh = Math.max(4, targetH / 4);
            float[] gainField = new float[gw * gh];
            int photoGw = Math.max(1, (w * gw + targetW / 2) / targetW);
            int photoGh = Math.max(1, (h * gh + targetH / 2) / targetH);
            int gx0 = Math.max(0, (padLeft * gw + targetW / 2) / targetW);
            int gy0 = Math.max(0, (padTop * gh + targetH / 2) / targetH);
            int gxEnd = Math.min(gw, gx0 + photoGw);
            int gyEnd = Math.min(gh, gy0 + photoGh);
            float halBoost /* display fallback only */ = 1.0f + clamp(look.halation, 0f, 1f) * 0.40f;
            for (int gy = gy0; gy < gyEnd; gy++) {
                int sy = Math.min(h - 1, ((gy - gy0) * h) / Math.max(1, photoGh));
                int rowOff = sy * w;
                int gRowOff = gy * gw;
                for (int gx = gx0; gx < gxEnd; gx++) {
                    int sx = Math.min(w - 1, ((gx - gx0) * w) / Math.max(1, photoGw));
                    int c = pixels[rowOff + sx];
                    int r = (c >> 16) & 0xFF;
                    int g = (c >> 8) & 0xFF;
                    int b = c & 0xFF;
                    float luma = (0.2126f * r + 0.7152f * g + 0.0722f * b) * 0.003921569f;
                    float peak = Math.max(r, Math.max(g, b)) * 0.003921569f;
                    float sig = luma * 0.65f + peak * 0.35f;
                    float lift = smoothstep(0.66f, 0.99f, sig);
                    gainField[gRowOff + gx] = light != null ? light.gain(sx, sy, sig) : clamp(lift * (0.45f + 0.55f * lift) * halBoost, 0f, 1f);
                }
            }
            if (gw >= 8 && gh >= 8) {
                float[] tmp = new float[gw * gh];
                blur(gainField, tmp, gw, gh, true);
                blur(tmp, gainField, gw, gh, false);
            }
            Bitmap gainBmp = Bitmap.createBitmap(gw, gh, Bitmap.Config.ALPHA_8);
            int stride = gainBmp.getRowBytes();
            byte[] gainBytes = new byte[stride * gh];
            for (int gy = gy0; gy < gyEnd; gy++) {
                int gRowOff = gy * gw;
                for (int gx = gx0; gx < gxEnd; gx++) {
                    gainBytes[gy * stride + gx] = (byte) Math.min(255, Math.max(0, Math.round(clamp(gainField[gRowOff + gx], 0f, 1f) * 255f)));
                }
            }
            gainBmp.copyPixelsFromBuffer(java.nio.ByteBuffer.wrap(gainBytes));
            android.graphics.Gainmap gainmap = new android.graphics.Gainmap(gainBmp);
            float maxHdrRatio = 2.35f;
            gainmap.setRatioMin(1.0f, 1.0f, 1.0f);
            gainmap.setRatioMax(maxHdrRatio, maxHdrRatio, maxHdrRatio);
            gainmap.setGamma(1.0f, 1.0f, 1.0f);
            gainmap.setEpsilonSdr(0.01f, 0.01f, 0.01f);
            gainmap.setEpsilonHdr(0.01f, 0.01f, 0.01f);
            gainmap.setMinDisplayRatioForHdrTransition(1.0f);
            gainmap.setDisplayRatioForFullHdr(maxHdrRatio);
            bmp.setGainmap(gainmap);
        } catch (Throwable ignored) {
        }
    }

    /** JPEG fallback keeps the file usable, but cannot undo the phone's baked image processing. */
    public static Bitmap developJpeg(byte[] bytes, Context context) {
        return developJpeg(bytes, context, false);
    }

    public static Bitmap developJpeg(byte[] bytes, Context context, boolean flipHorizontal) {
        Look look = Look.fromPreferences(context);
        look.flipHorizontal = flipHorizontal;
        return developJpeg(bytes, look);
    }

    public static Bitmap developJpeg(byte[] bytes, Look look) {
        return developJpeg(bytes, look, 0);
    }

    static Bitmap decodeOrientedJpegForGrading(byte[] bytes, int fallbackOrientation) {
        if (bytes == null || bytes.length == 0) return null;
        int maxSide = 3000;
        BitmapFactory.Options opts = new BitmapFactory.Options();
        opts.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(bytes, 0, bytes.length, opts);
        int sampleSize = 1;
        int rawMax = Math.max(opts.outWidth, opts.outHeight);
        while (rawMax / (sampleSize * 2) >= maxSide) {
            sampleSize *= 2;
        }
        BitmapFactory.Options decodeOpts = new BitmapFactory.Options();
        decodeOpts.inSampleSize = sampleSize;
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
            decodeOpts.inPreferredColorSpace = android.graphics.ColorSpace.get(android.graphics.ColorSpace.Named.SRGB);
        }
        Bitmap source = BitmapFactory.decodeByteArray(bytes, 0, bytes.length, decodeOpts);
        if (source == null) return null;
        source = CaptureOrientation.orientJpeg(source, bytes, fallbackOrientation);
        float scale = Math.min(1f, maxSide / (float) Math.max(source.getWidth(), source.getHeight()));
        Bitmap bitmap = scale < 1 ? Bitmap.createScaledBitmap(source,
                Math.max(1, Math.round(source.getWidth() * scale)), Math.max(1, Math.round(source.getHeight() * scale)), true) : source;
        if (bitmap != source) source.recycle();
        return bitmap;
    }

    public static Bitmap developJpeg(byte[] bytes, Look look, int fallbackOrientation) {
        Bitmap bitmap = decodeOrientedJpegForGrading(bytes, fallbackOrientation);
        if (bitmap == null) return null;
        return developBitmap(bitmap, look, true);
    }

    /**
     * Develops an in-memory Bitmap applying the full look pipeline (color science, LUT, tone curve,
     * shadows, halation, sharpening, vignette, and optional frame border).
     */
    public static Bitmap developBitmap(Bitmap bitmap, Look look, boolean recycleSource) {
        return developBitmap(bitmap, look, null, recycleSource);
    }

    static Bitmap developBitmap(Bitmap bitmap, Look look, RawArchive.Frame metadataFrame, boolean recycleSource) {
        if (bitmap == null) return null;
        if (look == null) look = new Look();

        final int w = bitmap.getWidth(), h = bitmap.getHeight();
        final int[] pixels = new int[w * h];
        bitmap.getPixels(pixels, 0, w, 0, 0, w, h);
        if (recycleSource && !bitmap.isRecycled()) {
            bitmap.recycle();
        }

        final PreparedLook prep = prepareDisplayLook(look, metadataFrame);
        final boolean flipH = look.flipHorizontal;
        final float vigAmount = look.vignette;

        java.util.stream.IntStream.range(0, h).parallel().forEach(y -> {
            int rowOffset = y * w;
            if (flipH) {
                for (int x = 0, rx = w - 1; x < rx; x++, rx--) {
                    int tmp = pixels[rowOffset + x];
                    pixels[rowOffset + x] = pixels[rowOffset + rx];
                    pixels[rowOffset + rx] = tmp;
                }
            }
            float ny = h <= 1 ? 0f : y / (float) (h - 1) * 2f - 1f;
            float nySq = ny * ny;
            for (int x = 0; x < w; x++) {
                int c = pixels[rowOffset + x];
                int rendered = renderDisplayRgb8((c >> 16) & 0xff, (c >> 8) & 0xff, c & 0xff, prep);
                if (vigAmount > 0f) {
                    float nx = w <= 1 ? 0f : x / (float) (w - 1) * 2f - 1f;
                    float falloff = Math.max(.72f, 1f - vigAmount * .18f * (nx * nx + nySq));
                    rendered = scaleColor(rendered, falloff);
                }
                pixels[rowOffset + x] = rendered;
            }
        });

        float effectiveJpegChromaNr = Math.max(0f, look.chromaNr);
        return finishPixels(pixels, w, h, look, prep, metadataFrame, 0x53434f50, effectiveJpegChromaNr);
    }

    static PreparedLook prepareDisplayLook(Look look) {
        return prepareDisplayLook(look, null);
    }

    static PreparedLook prepareDisplayLook(Look look, RawArchive.Frame frame) {
        Look resolved = look != null ? look : new Look();
        LutManager.Lut3D lut = resolved.lutName != null && !"None".equalsIgnoreCase(resolved.lutName)
                && resolved.lutIntensity > .001f ? LutManager.get(resolved.lutName) : null;
        return new PreparedLook(resolved, frame, lut, true, false);
    }

    static PreparedLook preparePreviewCubeLook(Look look, RawArchive.Frame frame) {
        Look resolved = look != null ? look : new Look();
        LutManager.Lut3D lut = resolved.lutName != null && !"None".equalsIgnoreCase(resolved.lutName)
                && resolved.lutIntensity > .001f ? LutManager.get(resolved.lutName) : null;
        return new PreparedLook(resolved, frame, lut, true, true);
    }

    /** Lightweight cache key for display-referred 3D LUT generation without JSON or LUT I/O. */
    static String displayLookKey(Look look, RawArchive.Frame frame) {
        Look l = look != null ? look : new Look();
        boolean fluo = isFluorescentSpike(l, frame);
        float ambWarmth = computeAmbientWarmth(l, frame, fluo);
        return new StringBuilder(192)
                .append(l.brain).append('|')
                .append(l.tint).append('|')
                .append(l.whiteBalanceKelvin > 0 ? temperatureShift(frame, l.whiteBalanceKelvin) : 1f).append('|')
                .append(l.whiteBalanceKelvin).append('|')
                .append(l.exposureEv).append('|')
                .append(l.warmth).append('|')
                .append(l.contrast).append('|')
                .append(l.pivot).append('|')
                .append(l.saturation).append('|')
                .append(l.colorRollOff).append('|')
                .append(l.highlights).append('|')
                .append(l.shadows).append('|')
                .append(l.highlightRecovery).append('|')
                .append(l.shadowProfile).append('|')
                .append(l.toneCurve).append('|')
                .append(l.easyMode).append('|')
                .append(l.skinProtectionMode).append('|')
                .append(l.smartVibranceMode).append('|')
                .append(l.skinProtection).append('|')
                .append(l.smartVibrance).append('|')
                .append(l.lutName).append('|')
                .append(l.lutIntensity).append('|')
                .append(l.filmPushPull).append('|')
                .append(Math.round(ambWarmth * 20f)).append('|')
                .append(fluo)
                .toString();
    }

    static int renderDisplayRgb(float r, float g, float b, PreparedLook prep) {
        return renderDisplayLinear(srgbToLinear(r), srgbToLinear(g), srgbToLinear(b), prep);
    }

    static int renderDisplayRgb8(int r8, int g8, int b8, PreparedLook prep) {
        return renderDisplayLinear(srgbByteToLinear(r8), srgbByteToLinear(g8), srgbByteToLinear(b8), prep);
    }

    static int renderDisplayLinear(float linR, float linG, float linB, PreparedLook prep) {
        float lr = linR * prep.exposureScale * prep.displayWbShift;
        float lg = linG * prep.exposureScale;
        float lb = linB * prep.exposureScale / prep.displayWbShift;
        float y = .2126f * lr + .7152f * lg + .0722f * lb;
        if (y > 0.55f) {
            // Display-referred Camera2/JPEG inputs have already been ISP-compressed below 1.0;
            // expand luminance smoothly above 0.55 so whites and bright highlights feed the shoulder cleanly.
            float yc = Math.min(y, 1.02f);
            float yExpanded = 0.55f + 0.51f * (yc - 0.55f) / Math.max(0.04f, 1.06f - yc);
            if (y > 1.02f) {
                yExpanded += (y - 1.02f) * 3.0f;
            }
            float scale = yExpanded / y;
            lr *= scale;
            lg *= scale;
            lb *= scale;
        }
        return renderPreparedLook(lr, lg, lb, prep, 0, 0, 0);
    }

    static float previewMidTarget(int[] pixels, int w, int h) {
        if (pixels == null || w <= 0 || h <= 0 || pixels.length < w * h) return 0f;
        float[] values = new float[w * h * 3];
        int count = 0;
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
            int c = pixels[y * w + x];
            float luma = .2126f * srgbByteToLinear((c >> 16) & 255)
                    + .7152f * srgbByteToLinear((c >> 8) & 255)
                    + .0722f * srgbByteToLinear(c & 255);
            if (luma >= .92f) continue;
            int weight = x >= w / 4 && x < w * 3 / 4 && y >= h / 4 && y < h * 3 / 4 ? 3 : 1;
            for (int i = 0; i < weight; i++) values[count++] = luma;
        }
        if (count < 16) return 0f;
        java.util.Arrays.sort(values, 0, count);
        return .65f * values[(int) ((count - 1) * .50f)] + .35f * values[(int) ((count - 1) * .70f)];
    }

    static float shadowRecoveryConfidence(int iso) {
        if (iso <= 400) return 1f;
        return clamp((float) Math.sqrt(400f / iso), .25f, 1f);
    }

    /** Grain is an output texture, added after sensor-noise cleanup and sharpening. */
    static void applyFilmGrain(int[] pixels, int w, int h, PreparedLook prep, int seed) {
        if (prep.grainAmount <= 0f) return;
        // Anchor grain to a 3000-pixel reference long edge, independent of output resolution.
        final float coordinateScale = 3000f / Math.max(w, h);
        final float invFine = coordinateScale / prep.grainScale;
        final float invCoarse = coordinateScale / prep.coarseDiv;
        final int seedCoarse = seed ^ 0x51ed270b;
        final float grainScaleAmt = prep.grainAmount * prep.grainAmplitude;
        final float fineW = prep.fineWeight;
        final float coarseW = prep.coarseWeight;
        final boolean uniform = prep.uniformGrain;

        java.util.stream.IntStream.range(0, h).parallel().forEach(y -> {
            int rowOff = y * w;
            float fyFine = y * invFine;
            float fyCoarse = y * invCoarse;
            for (int x = 0; x < w; x++) {
                int c = pixels[rowOff + x];
                float r = red(c), g = green(c), b = blue(c);
                float lightness = (.2126f * r + .7152f * g + .0722f * b) * 0.003921569f;
                float fine = grainNoise(x * invFine, fyFine, seed);
                float coarse = grainNoise(x * invCoarse, fyCoarse, seedCoarse);
                float texture = (fine * fineW + coarse * coarseW)
                        * grainScaleAmt * smoothstep(.025f, .11f, lightness);
                if (!uniform) {
                    float hlTaper = 1f - 0.50f * smoothstep(0.80f, 0.99f, lightness);
                    texture *= (.38f + .62f * 4f * lightness * (1f - lightness)) * hlTaper;
                }
                if (prep.highPrecision) texture += hashNoise(x, y, seed ^ 0x3a19) * .45f;
                pixels[rowOff + x] = repack(-1, r + texture, g + texture, b + texture);
            }
        });
    }

    private static float grainNoise(float x, float y, int seed) {
        int ix = (int) Math.floor(x), iy = (int) Math.floor(y);
        float dx = x - ix, dy = y - iy;
        // Smooth Hermite interpolation removes bilinear square-grid plaid artifacts on 16mm/8mm grain.
        float ux = dx * dx * (3f - 2f * dx);
        float uy = dy * dy * (3f - 2f * dy);
        float top = hashNoise(ix, iy, seed) * (1f - ux) + hashNoise(ix + 1, iy, seed) * ux;
        float bottom = hashNoise(ix, iy + 1, seed) * (1f - ux) + hashNoise(ix + 1, iy + 1, seed) * ux;
        return top * (1f - uy) + bottom * uy;
    }

    private static void sampleLsm(RawArchive.Frame frame, int sx, int sy, float[] out) {
        float gx = clamp(sx / (float) Math.max(1, frame.width - 1), 0f, 1f) * (frame.lsmCols - 1);
        float gy = clamp(sy / (float) Math.max(1, frame.height - 1), 0f, 1f) * (frame.lsmRows - 1);
        int x0 = (int) gx, y0 = (int) gy;
        int x1 = Math.min(frame.lsmCols - 1, x0 + 1);
        int y1 = Math.min(frame.lsmRows - 1, y0 + 1);
        float tx = gx - x0, ty = gy - y0;
        int i00 = (y0 * frame.lsmCols + x0) * 4;
        int i10 = (y0 * frame.lsmCols + x1) * 4;
        int i01 = (y1 * frame.lsmCols + x0) * 4;
        int i11 = (y1 * frame.lsmCols + x1) * 4;
        for (int c = 0; c < 4; c++) {
            float top = frame.lsmGains[i00 + c] * (1f - tx) + frame.lsmGains[i10 + c] * tx;
            float bot = frame.lsmGains[i01 + c] * (1f - tx) + frame.lsmGains[i11 + c] * tx;
            out[c] = clamp(top * (1f - ty) + bot * ty, 0.5f, 3.5f);
        }
    }

    private static int[] borderPadding(int w, int h, Look look) {
        String border = look.frameBorder;
        boolean mediumFormat = border.contains("Medium Format");
        boolean cinemascope = border.contains("Cinemascope");
        int padSide, padTop, padBottom;
        if (mediumFormat) {
            padSide = Math.max(26, Math.round(Math.min(w, h) * 0.075f));
            padTop = padSide;
            padBottom = Math.max(34, Math.round(Math.min(w, h) * 0.095f));
        } else if (cinemascope) {
            padSide = Math.max(16, Math.round(w * 0.025f));
            float currentAspect = w / (float) Math.max(1, h);
            int desiredTotalH = currentAspect < 2.35f
                    ? Math.round(w / 2.39f)
                    : Math.round(h * 1.14f);
            int extraH = Math.max(dpToPx(48, Math.min(w, h)), desiredTotalH - h);
            padTop = extraH / 2;
            padBottom = extraH - padTop;
        } else {
            padSide = Math.max(16, Math.round(Math.min(w, h) * 0.045f));
            padTop = padSide;
            padBottom = Math.max(36, Math.round(Math.min(w, h) * 0.115f));
        }
        return new int[]{padSide, padTop, padBottom};
    }

    static Bitmap applyFrameBorder(Bitmap src, Look look, RawArchive.Frame frame) {
        if (src == null || look == null || look.frameBorder == null || look.frameBorder.startsWith("None")) return src;
        int w = src.getWidth(), h = src.getHeight();
        String border = look.frameBorder;
        boolean museum = border.startsWith("Museum");
        boolean mediumFormat = border.contains("Medium Format");
        boolean cinemascope = border.contains("Cinemascope");

        int[] pad = borderPadding(w, h, look);
        int padSide = pad[0], padTop = pad[1], padBottom = pad[2];

        int outW = w + padSide * 2;
        int outH = h + padTop + padBottom;
        Bitmap bordered = null;
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O && src.getColorSpace() != null) {
            try {
                bordered = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888, false, src.getColorSpace());
            } catch (IllegalArgumentException ignored) {
            }
        }
        if (bordered == null) {
            bordered = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888);
        }
        Canvas canvas = new Canvas(bordered);
        int bgColor = museum ? 0xFFF7F5EF : cinemascope ? 0xFF000000 : mediumFormat ? 0xFF060708 : 0xFF0A0C0D;
        canvas.drawColor(bgColor);
        canvas.drawBitmap(src, padSide, padTop, null);

        Paint linePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        linePaint.setStyle(Paint.Style.STROKE);
        linePaint.setStrokeWidth(Math.max(1f, Math.min(w, h) * 0.002f));
        linePaint.setColor(museum ? 0x331A1D1E : cinemascope ? 0x22FFFFFF : 0x55D7B574);
        canvas.drawRect(padSide, padTop, padSide + w, padTop + h, linePaint);

        if (mediumFormat) {
            // Authentic Hasselblad film gate notches: two characteristic semicircular magazine cutouts along the left edge
            Paint notchPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
            notchPaint.setColor(bgColor);
            notchPaint.setStyle(Paint.Style.FILL);
            float notchR = Math.max(5f, padSide * 0.28f);
            float n1Y = padTop + h * 0.33f;
            float n2Y = padTop + h * 0.67f;
            canvas.drawCircle(padSide, n1Y, notchR, notchPaint);
            canvas.drawCircle(padSide, n2Y, notchR, notchPaint);
        }

        Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        textPaint.setTypeface(Typeface.create(Typeface.MONOSPACE, Typeface.BOLD));
        float textSize = Math.max(10f, Math.min(padBottom, padTop) * 0.32f);
        textPaint.setTextSize(textSize);
        textPaint.setLetterSpacing(0.14f);
        textPaint.setColor(museum ? 0xFF1F2324 : cinemascope ? 0xFFECEEEA : 0xFFD7B574);

        String brainName = look.brain == null ? "LIKA / FILM" : look.brain;
        String meta = brainName;
        if (frame != null) {
            String shutter = frame.exposureTimeNs > 0
                    ? (frame.exposureTimeNs < 1_000_000_000L
                        ? String.format(Locale.US, "1/%ds", Math.max(1, Math.round(1_000_000_000.0 / frame.exposureTimeNs)))
                        : String.format(Locale.US, "%.1fs", frame.exposureTimeNs / 1_000_000_000.0))
                    : "";
            String iso = frame.sensitivityIso > 0 ? ("ISO " + frame.sensitivityIso) : "";
            if (!shutter.isEmpty()) meta += "  ·  " + shutter;
            if (!iso.isEmpty()) meta += "  ·  " + iso;
        }

        if (mediumFormat) {
            // Medium Format 120 edge markings
            Paint topTextPaint = new Paint(textPaint);
            topTextPaint.setColor(0x99D7B574);
            topTextPaint.setTextSize(textSize * 0.90f);
            String topTag = "▲ 120 FILM  ·  HASSELBLAD 500 C/M  ·  PORTRA 400";
            canvas.drawText(topTag, padSide, padTop * 0.62f, topTextPaint);

            float textY = padTop + h + (padBottom * 0.60f);
            String bottomTag = "● 12 ●  " + meta;
            canvas.drawText(bottomTag, padSide, textY, textPaint);
        } else if (cinemascope) {
            // Cinemascope 2.39:1 slate markings
            float textY = padTop + h + (padBottom * 0.62f);
            String slate = "SCENE A · TAKE 1 · 24 FPS · 180° SHUTTER";
            canvas.drawText(slate, padSide, textY, textPaint);
            String rightCinema = "LIKA CINEMASCOPE · " + meta;
            float rw = textPaint.measureText(rightCinema);
            if (padSide + rw < outW - padSide - 16) {
                Paint subPaint = new Paint(textPaint);
                subPaint.setColor(0x88FFFFFF);
                canvas.drawText(rightCinema, outW - padSide - rw, textY, subPaint);
            }
        } else {
            // 35mm film rebate or Museum matte
            float textY = padTop + h + (padBottom * 0.58f);
            canvas.drawText(meta, padSide, textY, textPaint);

            String rightTag = museum ? "LIKA LENS ARCHIVE" : "► 500T  ·  KODAK SAFETY FILM";
            float rightWidth = textPaint.measureText(rightTag);
            if (padSide + rightWidth < outW - padSide - textPaint.measureText(meta) - 24) {
                textPaint.setColor(museum ? 0xFF767D79 : 0x99D7B574);
                canvas.drawText(rightTag, outW - padSide - rightWidth, textY, textPaint);
            }
        }
        src.recycle();
        return bordered;
    }

    private static int dpToPx(int dp, int baseDim) {
        return Math.max(16, Math.round(dp * (baseDim / 1000f)));
    }

    /** Fast downscaled 2x2 Bayer quad sampler: reads each quad directly, averaging G1+G2 for zero aliasing. */
    private static void sampleQuad(short[] raw, RawArchive.Frame frame, float white,
                                   int sx, int sy, float[] rgbOut, float cleanup) {
        int qx = Math.min(frame.width - 2, sx & ~1);
        int qy = Math.min(frame.height - 2, sy & ~1);
        if (qx < 0) qx = 0;
        if (qy < 0) qy = 0;
        float v00 = sensorSite(raw, frame, white, qx, qy, cleanup);
        float v10 = sensorSite(raw, frame, white, qx + 1, qy, cleanup);
        float v01 = sensorSite(raw, frame, white, qx, qy + 1, cleanup);
        float v11 = sensorSite(raw, frame, white, qx + 1, qy + 1, cleanup);
        switch (frame.cfa) {
            case CameraCharacteristics.SENSOR_INFO_COLOR_FILTER_ARRANGEMENT_GRBG:
                rgbOut[0] = v10; rgbOut[1] = 0.5f * (v00 + v11); rgbOut[2] = v01; break;
            case CameraCharacteristics.SENSOR_INFO_COLOR_FILTER_ARRANGEMENT_GBRG:
                rgbOut[0] = v01; rgbOut[1] = 0.5f * (v00 + v11); rgbOut[2] = v10; break;
            case CameraCharacteristics.SENSOR_INFO_COLOR_FILTER_ARRANGEMENT_BGGR:
                rgbOut[0] = v11; rgbOut[1] = 0.5f * (v10 + v01); rgbOut[2] = v00; break;
            default: // RGGB
                rgbOut[0] = v00; rgbOut[1] = 0.5f * (v10 + v01); rgbOut[2] = v11; break;
        }
    }

    private static float sensorSite(short[] raw, RawArchive.Frame frame, float white, int x, int y, float cleanup) {
        float value = rawValue(raw, frame, white, x, y);
        if (cleanup > 0f && value < .35f && x >= 2 && y >= 2 && x + 2 < frame.width && y + 2 < frame.height) {
            value = cleanSite(value, rawValue(raw, frame, white, x - 2, y), rawValue(raw, frame, white, x + 2, y),
                    rawValue(raw, frame, white, x, y - 2), rawValue(raw, frame, white, x, y + 2), cleanup);
        }
        return value;
    }

    static float sensorCleanup(Look look, RawArchive.Frame frame) {
        if (!look.easyMode || look.chromaNr <= 0f) return 0f;
        return smoothstep(320f, 1800f, frame.sensitivityIso) * Math.min(1f, look.chromaNr / .15f);
    }

    static float cleanSite(float centre, float left, float right, float up, float down, float strength) {
        float limit = .009f + .055f * strength;
        float spread = Math.max(Math.max(Math.abs(left - centre), Math.abs(right - centre)),
                Math.max(Math.abs(up - centre), Math.abs(down - centre)));
        float weight = .70f * strength * (1f - smoothstep(.25f * limit, limit, spread))
                * (1f - smoothstep(.08f, .35f, centre));
        return centre + weight * (.25f * (left + right + up + down) - centre);
    }

    /** Single-pass 5x5 Hamilton-Adams edge-directed Bayer demosaicing with diagonal chroma weighting. */
    private static void demosaicPixel(short[] raw, RawArchive.Frame frame, float white,
                                      int x, int y, float[] rgbOut, float cleanup) {
        int w = frame.width, h = frame.height;
        int xm = x > 0 ? x - 1 : 0;
        int xp = x + 1 < w ? x + 1 : w - 1;
        int ym = y > 0 ? y - 1 : 0;
        int yp = y + 1 < h ? y + 1 : h - 1;
        float c00 = rawValue(raw, frame, white, xm, ym);
        float c10 = rawValue(raw, frame, white, x, ym);
        float c20 = rawValue(raw, frame, white, xp, ym);
        float c01 = rawValue(raw, frame, white, xm, y);
        float c11 = sensorSite(raw, frame, white, x, y, cleanup);
        float c21 = rawValue(raw, frame, white, xp, y);
        float c02 = rawValue(raw, frame, white, xm, yp);
        float c12 = rawValue(raw, frame, white, x, yp);
        float c22 = rawValue(raw, frame, white, xp, yp);

        int site = colorAt(x, y, frame.cfa);
        if (site == 1) {
            float g = c11;
            float gh = Math.max(0f, g + 0.5f * ((c01 - 0.5f * (c00 + c02)) + (c21 - 0.5f * (c20 + c22))));
            float gv = Math.max(0f, g + 0.5f * ((c10 - 0.5f * (c00 + c20)) + (c12 - 0.5f * (c02 + c22))));
            boolean horizIsRed = colorAt(x + 1 < w ? x + 1 : x - 1, y, frame.cfa) == 0;
            rgbOut[0] = horizIsRed ? gh : gv;
            rgbOut[1] = g;
            rgbOut[2] = horizIsRed ? gv : gh;
        } else {
            int xm2 = x > 1 ? x - 2 : xm;
            int xp2 = x + 2 < w ? x + 2 : xp;
            int ym2 = y > 1 ? y - 2 : ym;
            int yp2 = y + 2 < h ? y + 2 : yp;
            float lapH = 2f * c11 - rawValue(raw, frame, white, xm2, y) - rawValue(raw, frame, white, xp2, y);
            float lapV = 2f * c11 - rawValue(raw, frame, white, x, ym2) - rawValue(raw, frame, white, x, yp2);
            float dh = Math.abs(c01 - c21) + 0.5f * Math.abs(lapH);
            float dv = Math.abs(c10 - c12) + 0.5f * Math.abs(lapV);
            float wh = 1f / (1f + dh * dh * 256f);
            float wv = 1f / (1f + dv * dv * 256f);
            float gH = 0.5f * (c01 + c21) + 0.25f * lapH;
            float gV = 0.5f * (c10 + c12) + 0.25f * lapV;
            float g = clamp((wh * gH + wv * gV) / (wh + wv), 0f, 4f);

            float d1 = Math.abs(c00 - c22);
            float d2 = Math.abs(c20 - c02);
            float w1 = 1f / (1f + d1 * d1 * 256f);
            float w2 = 1f / (1f + d2 * d2 * 256f);
            float oppDiag = (w1 * 0.5f * (c00 + c22) + w2 * 0.5f * (c20 + c02)) / (w1 + w2);
            float opp = Math.max(0f, g + oppDiag - 0.25f * (c01 + c21 + c10 + c12));
            if (site == 0) {
                rgbOut[0] = c11;
                rgbOut[1] = g;
                rgbOut[2] = opp;
            } else {
                rgbOut[0] = opp;
                rgbOut[1] = g;
                rgbOut[2] = c11;
            }
        }
    }

    private static float rawValue(short[] raw, RawArchive.Frame frame, float white, int x, int y) {
        int sample = raw[y * frame.width + x] & 0xffff;
        float black = frame.blackLevels[(y & 1) * 2 + (x & 1)];
        float norm = (sample - black) / Math.max(1f, white - black);
        // Subtract a small read-noise floor around black level when real black levels are present
        if (black > 0.5f) {
            norm = (norm - 0.0012f) / 0.9988f;
        }
        return clamp(norm, 0f, 4f);
    }

    // Relative correction from the recorded AWB. Quantise the estimated white point
    // to keep preview table caching stable under small metering fluctuations.
    static float temperatureShift(RawArchive.Frame frame, int kelvin) {
        if (kelvin <= 0) return 1f;
        float base = 5600f;
        if (frame != null && frame.wbGains != null && frame.wbGains.length >= 4) {
            float red = frame.wbGains[0], blue = frame.wbGains[3];
            if (red > 0 && blue > 0 && Float.isFinite(red) && Float.isFinite(blue)) {
                float estimate = 5500f * (float)Math.pow(red / blue, .65);
                base = 100f * Math.round(clamp(estimate, 2800f, 8500f) / 100f);
            }
        }
        return (float)Math.sqrt(clamp(kelvin / base, .45f, 2.2f));
    }

    // Approximate Planckian locus in CIE xy for the editor's Kelvin range.
    // The input profiles map XYZ directly into this camera's unbalanced sensor space.
    static float[] calibratedWhite(RawArchive.Frame frame, int kelvin) {
        if (kelvin < 2500 || kelvin > 10000) return null;
        float[] m = frame.xyzToSensor1, second = frame.xyzToSensor2;
        if (m == null) m = second;
        if (m == null || m.length != 9) return null;
        if (second != null && second.length == 9 && frame.illuminant1 != 0 && frame.illuminant2 != 0) {
            float a = 1f / illuminantKelvin(frame.illuminant1), b = 1f / illuminantKelvin(frame.illuminant2);
            if (a != b) m = blend(m, second, clamp((1f / kelvin - a) / (b - a), 0f, 1f));
        }
        double k = 1000.0 / kelvin;
        double x = kelvin <= 4000 ? ((-.2661239*k - .2343589)*k + .8776956)*k + .179910
                : ((-3.0258469*k + 2.1070379)*k + .2226347)*k + .240390;
        double y = kelvin <= 4000 ? ((-.9549476*x - 1.37418593)*x + 2.09137015)*x - .16748867
                : ((3.081758*x - 5.8733867)*x + 3.75112997)*x - .37001483;
        float[] white = new float[3];
        for (int i = 0; i < 3; i++) {
            int j = 3*i;
            white[i] = (float)((m[j]*x + m[j+1]*y + m[j+2]*(1-x-y)) / y);
            if (!Float.isFinite(white[i]) || white[i] <= .01f) return null;
        }
        return white;
    }

    private static float[] whiteBalanceGains(RawArchive.Frame frame, int kelvin) {
        float[] gains = frame.wbGains == null ? new float[]{1f, 1f, 1f, 1f} : frame.wbGains.clone();
        if (kelvin > 0) {
            float[] target = calibratedWhite(frame, kelvin);
            if (target != null) {
                float greenMean = (gains[1] + gains[2]) * .5f;
                gains[0] = greenMean * target[1] / target[0];
                gains[3] = greenMean * target[1] / target[2];
            } else {
                float shift = temperatureShift(frame, kelvin);
                gains[0] *= shift;
                gains[3] /= shift;
            }
        }
        float green = Math.max(.01f, (gains[1] + gains[2]) * .5f);
        float normal = 1f / green;
        for (int i = 0; i < gains.length; i++) gains[i] = clamp(gains[i] * normal, .25f, 4f);
        return gains;
    }

    static float[] profileFor(RawArchive.Frame frame, int kelvin) {
        float[] first = frame.sensorToXyz1;
        float[] second = frame.sensorToXyz2;
        if (first == null && second == null) {
            return new float[]{1.75f,-.48f,-.20f, -.22f,1.42f,-.20f, .03f,-.53f,1.50f};
        }
        if (first == null) return second;
        if (second == null || frame.illuminant1 == 0 || frame.illuminant2 == 0 || frame.illuminant1 == frame.illuminant2) return first;
        float a = illuminantKelvin(frame.illuminant1), b = illuminantKelvin(frame.illuminant2);
        if (a == b) return first;
        float t;
        if (kelvin > 0) {
            t = clamp((kelvin - a) / (b - a), 0f, 1f);
        } else if (frame.neutralPoint != null && frame.neutralPoint.length >= 3
                && (frame.neutralPoint[0] + frame.neutralPoint[1] + frame.neutralPoint[2]) > .0001f) {
            float rNorm = frame.neutralPoint[0] / Math.max(0.0001f, frame.neutralPoint[1]);
            float bNorm = frame.neutralPoint[2] / Math.max(0.0001f, frame.neutralPoint[1]);
            float estimatedKelvin = 5500f * (float) Math.pow(bNorm / Math.max(0.001f, rNorm), 0.65f);
            t = clamp((estimatedKelvin - a) / (b - a), 0f, 1f);
        } else {
            t = clamp((5600f - a) / (b - a), 0f, 1f);
        }
        return blend(first, second, t);
    }

    private static float[] blend(float[] first, float[] second, float t) {
        float[] blend = new float[9];
        for (int i = 0; i < 9; i++) blend[i] = first[i] * (1f - t) + second[i] * t;
        return blend;
    }

    private static int renderPixelBudget(RawArchive.Frame frame) {
        long heap = Runtime.getRuntime().maxMemory();
        long rawBytes = frame.rawSamples == null ? 0L : frame.rawSamples.length;
        long workingBytes = Math.max(0L, (long) (heap * .75d) - rawBytes - 32L * 1024L * 1024L);
        long pixels = workingBytes / 5L;
        return (int) Math.max(1_000_000L, Math.min(MAX_RENDER_PIXELS, pixels));
    }

    private static float illuminantKelvin(int illuminant) {
        switch (illuminant) {
            case 17: return 2856f;
            case 18: return 4874f;
            case 19: return 6774f;
            case 20: return 5500f;
            case 21: return 6500f; // D65
            case 22: return 7500f; // D75
            case 23: return 5000f; // D50
            case 24: return 3200f; // ISO studio tungsten
            case 3: return 3200f;
            case 4: return 4000f;
            case 10: return 6500f;
            case 11: return 7500f;
            default: return 5600f;
        }
    }

    private static int colorAt(int x, int y, int cfa) {
        int parity = ((y & 1) << 1) | (x & 1);
        switch (cfa) {
            case CameraCharacteristics.SENSOR_INFO_COLOR_FILTER_ARRANGEMENT_GRBG:
                return parity == 0 || parity == 3 ? 1 : parity == 1 ? 0 : 2;
            case CameraCharacteristics.SENSOR_INFO_COLOR_FILTER_ARRANGEMENT_GBRG:
                return parity == 0 || parity == 3 ? 1 : parity == 1 ? 2 : 0;
            case CameraCharacteristics.SENSOR_INFO_COLOR_FILTER_ARRANGEMENT_BGGR:
                return parity == 0 ? 2 : parity == 3 ? 0 : 1;
            default:
                return parity == 0 ? 0 : parity == 3 ? 2 : 1;
        }
    }

    /**
     * Computes scene-linear exposure normalization for RAW frames.
     * Applies Camera2 CONTROL_POST_RAW_SENSITIVITY_BOOST and, when Easy Mode is active,
     * uses center-weighted metering to compensate for highlight-protecting RAW exposure so
     * subjects match viewfinder perception while highlights roll off through the filmic shoulder.
     */
    static float computeSceneExposureGain(short[] rawShorts, RawArchive.Frame frame, float white,
                                          float[] gains, float[] cameraToXyz, float[] crop,
                                          int orientation, boolean applyLsm, Look look) {
        return computeSceneExposureGain(rawShorts, frame, white, gains, cameraToXyz, crop,
                orientation, applyLsm, look, null);
    }

    private static float computeSceneExposureGain(short[] rawShorts, RawArchive.Frame frame, float white,
                                          float[] gains, float[] cameraToXyz, float[] crop,
                                          int orientation, boolean applyLsm, Look look, PreviewReference.Match match) {
        if (frame == null) return 1.0f;
        float boostScale = frame.postRawSensitivityBoost > 100
                ? clamp(frame.postRawSensitivityBoost / 100f, 1.0f, 8.0f)
                : 1.0f;
        if (look == null || !look.easyMode || frame.manualExposure || rawShorts == null || frame.width <= 0 || frame.height <= 0) {
            return boostScale;
        }
        int width = frame.width, height = frame.height;
        float cropX = crop != null && crop.length >= 4 ? crop[0] : 0f;
        float cropY = crop != null && crop.length >= 4 ? crop[1] : 0f;
        float cropW = crop != null && crop.length >= 4 ? crop[2] : width;
        float cropH = crop != null && crop.length >= 4 ? crop[3] : height;
        int gridX = 32, gridY = 24;
        PreviewReference.Meter meter = match == null ? null : new PreviewReference.Meter(gridX * gridY);
        float[] allLuma = new float[gridX * gridY * 3];
        float[] midLuma = new float[gridX * gridY * 3];
        int allCount = 0, midCount = 0;
        boolean hasCct = isValidColorMatrix(frame.colorCorrectionTransform);
        float[] cct = frame.colorCorrectionTransform;
        float[] rgb = new float[3];
        float[] lsm = applyLsm ? new float[4] : null;
        boolean useQuad = width >= 2 && height >= 2;
        float g0 = gains[0] * boostScale, gg = (gains[1] + gains[2]) * 0.5f * boostScale, g3 = gains[3] * boostScale;

        for (int gy = 0; gy < gridY; gy++) {
            float dy = Math.min(cropY + cropH - .5f, cropY + (gy + .5f) * cropH / gridY);
            boolean centerY = (gy >= gridY / 4 && gy < (gridY * 3) / 4);
            for (int gx = 0; gx < gridX; gx++) {
                float dx = Math.min(cropX + cropW - .5f, cropX + (gx + .5f) * cropW / gridX);
                boolean centerX = (gx >= gridX / 4 && gx < (gridX * 3) / 4);
                int weight = (centerX && centerY) ? 3 : 1;
                int sx, sy;
                switch (orientation) {
                    case 90: sx = Math.min(width - 1, (int) dy); sy = Math.max(0, Math.min(height - 1, height - 1 - (int) dx)); break;
                    case 180: sx = Math.max(0, Math.min(width - 1, width - 1 - (int) dx)); sy = Math.max(0, Math.min(height - 1, height - 1 - (int) dy)); break;
                    case 270: sx = Math.max(0, Math.min(width - 1, width - 1 - (int) dy)); sy = Math.min(height - 1, (int) dx); break;
                    default: sx = Math.min(width - 1, (int) dx); sy = Math.min(height - 1, (int) dy); break;
                }
                if (useQuad) sampleQuad(rawShorts, frame, white, sx, sy, rgb, 0f);
                else demosaicPixel(rawShorts, frame, white, sx, sy, rgb, 0f);
                float r = rgb[0], g = rgb[1], b = rgb[2];
                if (applyLsm) {
                    sampleLsm(frame, sx, sy, lsm);
                    float sig = Math.max(r, Math.max(g, b));
                    float lsmWeight = smoothstep(0.003f, 0.030f, sig);
                    r *= 1f + (lsm[0] - 1f) * lsmWeight;
                    g *= 1f + ((lsm[1] + lsm[2]) * 0.5f - 1f) * lsmWeight;
                    b *= 1f + (lsm[3] - 1f) * lsmWeight;
                }
                r *= g0;
                g *= gg;
                b *= g3;

                float lr, lg, lb;
                if (hasCct) {
                    lr = cct[0] * r + cct[1] * g + cct[2] * b;
                    lg = cct[3] * r + cct[4] * g + cct[5] * b;
                    lb = cct[6] * r + cct[7] * g + cct[8] * b;
                } else {
                    float x = cameraToXyz[0] * r + cameraToXyz[1] * g + cameraToXyz[2] * b;
                    float y = cameraToXyz[3] * r + cameraToXyz[4] * g + cameraToXyz[5] * b;
                    float z = cameraToXyz[6] * r + cameraToXyz[7] * g + cameraToXyz[8] * b;
                    lr = 3.1339f * x - 1.6169f * y - .4906f * z;
                    lg = -.9785f * x + 1.9160f * y + .0333f * z;
                    lb = .0720f * x - .2290f * y + 1.4057f * z;
                }
                float luma = Math.max(0f, .2126f * Math.max(0f, lr) + .7152f * Math.max(0f, lg) + .0722f * Math.max(0f, lb));
                if (meter != null) meter.add(lr, lg, lb);
                for (int w = 0; w < weight; w++) {
                    allLuma[allCount++] = luma;
                    if (luma >= 0f && luma < 0.92f) {
                        midLuma[midCount++] = luma;
                    }
                }
            }
        }
        if (midCount < 16 || allCount < 16) return boostScale;
        java.util.Arrays.sort(allLuma, 0, allCount);
        java.util.Arrays.sort(midLuma, 0, midCount);
        float p50 = midLuma[(int) ((midCount - 1) * 0.50f)];
        float p70 = midLuma[(int) ((midCount - 1) * 0.70f)];
        float p96 = allLuma[(int) ((allCount - 1) * 0.96f)];
        float midMetric = 0.65f * p50 + 0.35f * p70;
        // Respect capture compensation and noise instead of lifting every dark scene to daylight.
        // The pre-look preview already includes Camera2 exposure compensation, so do not add it twice.
        float targetMid = frame.previewMidTarget > 0f ? clamp(frame.previewMidTarget, .01f, .50f)
                : 0.18f * (float) Math.pow(2.0, clamp(frame.aeCompensationEv, -3f, 2f));
        float neededGain = (float) Math.pow(targetMid / Math.max(0.004f, midMetric), 0.88);
        float isoConfidence = shadowRecoveryConfidence(frame.sensitivityIso);
        float maxGain = 1.5f + 1.5f * isoConfidence;
        float maxHighlightGain = p96 > 0.40f ? Math.max(1f, 2.8f / p96) : maxGain;
        float signalConfidence = smoothstep(.002f, .008f, p50 / boostScale);
        float sceneGain = 1f + (clamp(Math.min(neededGain, maxHighlightGain), 1f, maxGain) - 1f) * signalConfidence;
        if (meter != null) {
            float intent = (float) Math.pow(2.0, Math.min(0f, frame.aeCompensationEv));
            match.fit(frame.preview, meter.finish(midMetric), sceneGain, isoConfidence * intent);
        }
        return boostScale * sceneGain;
    }

    /**
     * Builds a smoothed coarse spatial local-luminance gain map so Easy Mode recovers dark
     * indoor shadows to match Pixel HDR+ / viewfinder latitude while keeping bright highlights clean.
     */
    static float[] buildLocalToneGainGrid(
            short[] rawShorts, RawArchive.Frame frame, float white, float[] gains,
            float[] cameraToXyz, boolean hasCct, float[] cct, float exposureScale,
            float[] crop, float cropWidth, float cropHeight, int orientation,
            boolean applyLsm, boolean flipH, int outW, int outH, int lgW, int lgH, int brainId) {
        return buildLocalToneGainGrid(rawShorts, frame, white, gains, cameraToXyz, hasCct, cct,
                exposureScale, crop, cropWidth, cropHeight, orientation, applyLsm, flipH,
                outW, outH, lgW, lgH, brainId, false, 1f, 0f);
    }

    private static float[] buildLocalToneGainGrid(
            short[] rawShorts, RawArchive.Frame frame, float white, float[] gains,
            float[] cameraToXyz, boolean hasCct, float[] cct, float exposureScale,
            float[] crop, float cropWidth, float cropHeight, int orientation,
            boolean applyLsm, boolean flipH, int outW, int outH, int lgW, int lgH, int brainId, boolean useQuad, float evScale, float cleanup) {
        if (lgW <= 0 || lgH <= 0 || rawShorts == null || frame == null) return null;
        int width = frame.width, height = frame.height;
        float[] logY = new float[lgW * lgH];
        float[] linear = new float[3];
        float[] rgb = new float[3];
        float[] lsm = applyLsm ? new float[4] : null;
        float g0 = gains[0] * exposureScale, gg = (gains[1] + gains[2]) * 0.5f * exposureScale, g3 = gains[3] * exposureScale;
        for (int gy = 0; gy < lgH; gy++) {
            int oy = Math.min(outH - 1, (int) ((gy + .5f) * outH / lgH));
            float dy = Math.min(crop[1] + cropHeight - .5f, crop[1] + (oy + .5f) * cropHeight / outH);
            int rowOff = gy * lgW;
            for (int gx = 0; gx < lgW; gx++) {
                int ox = Math.min(outW - 1, (int) ((gx + .5f) * outW / lgW));
                float effectiveOx = flipH ? (outW - 1 - ox) : ox;
                float dx = Math.min(crop[0] + cropWidth - .5f, crop[0] + (effectiveOx + .5f) * cropWidth / outW);
                sampleSensorLinearRgb(rawShorts, frame, white, width, height, orientation, dx, dy,
                        useQuad, applyLsm, g0, gg, g3, hasCct, cct, cameraToXyz, rgb, lsm, linear, cleanup);
                float lr = linear[0] * evScale, lg = linear[1] * evScale, lb = linear[2] * evScale;
                float luma = Math.max(0f, .2126f * Math.max(0f, lr) + .7152f * Math.max(0f, lg) + .0722f * Math.max(0f, lb));
                logY[rowOff + gx] = (float) Math.log(luma + 0.005f);
            }
        }
        return finishLocalToneGrid(logY, lgW, lgH, frame, exposureScale * evScale, brainId);
    }

    private static float[] buildLocalToneGainGridFromLinear(
            float[] baseRgb, int outW, int outH, float evScale, float exposureScale,
            RawArchive.Frame frame, int lgW, int lgH, int brainId) {
        if (lgW <= 0 || lgH <= 0 || baseRgb == null || frame == null) return null;
        float[] logY = new float[lgW * lgH];
        for (int gy = 0; gy < lgH; gy++) {
            int oy = Math.min(outH - 1, (int) ((gy + 0.5f) * outH / lgH));
            int rowOff = gy * lgW;
            int srcRow = oy * outW;
            for (int gx = 0; gx < lgW; gx++) {
                int ox = Math.min(outW - 1, (int) ((gx + 0.5f) * outW / lgW));
                int idx = (srcRow + ox) * 3;
                float lr = baseRgb[idx] * evScale;
                float lg = baseRgb[idx + 1] * evScale;
                float lb = baseRgb[idx + 2] * evScale;
                float luma = Math.max(0f, .2126f * Math.max(0f, lr) + .7152f * Math.max(0f, lg) + .0722f * Math.max(0f, lb));
                logY[rowOff + gx] = (float) Math.log(luma + 0.005f);
            }
        }
        return finishLocalToneGrid(logY, lgW, lgH, frame, exposureScale, brainId);
    }

    private static float[] finishLocalToneGrid(float[] logY, int lgW, int lgH,
                                               RawArchive.Frame frame, float exposureScale, int brainId) {
        float[] tmp = new float[logY.length];
        blur(logY, tmp, lgW, lgH, true);
        blur(tmp, logY, lgW, lgH, false);
        blur(logY, tmp, lgW, lgH, true);
        blur(tmp, logY, lgW, lgH, false);

        // A broad bright area warrants extra foreground lift. Isolated stage lights do not.
        int brightCells = 0;
        for (float y : logY) if (y > -.60f) brightCells++;
        float backlight = smoothstep(.08f, .32f, brightCells / (float) logY.length);
        // A coloured sky may be well below white. Require both broad light and deep shade.
        if (brainId == BRAIN_ID_KODACHROME) {
            int sky = 0, dark = 0;
            for (float y : logY) {
                if (y > -1.40f) sky++;
                if (y < -3f) dark++;
            }
            backlight = Math.max(backlight, smoothstep(.12f, .30f, sky / (float) logY.length)
                    * smoothstep(.08f, .25f, dark / (float) logY.length));
        }
        // Keep Koda's dense low-key look, but allow full recovery beneath a broad bright sky.
        float brainRecoveryScale = brainId == BRAIN_ID_BLEACH ? 0.45f
                : brainId == BRAIN_ID_KODACHROME ? 0.70f + 0.30f * backlight : 1.0f;
        float[] gainGrid = new float[logY.length];
        float exposureIntent = (float) Math.pow(2.0, Math.min(0f, frame.aeCompensationEv));
        float shadowConf = shadowRecoveryConfidence(frame.sensitivityIso);
        float invExp = 1f / Math.max(1f, exposureScale);
        for (int i = 0; i < logY.length; i++) {
            float avgY = Math.max(0f, (float) Math.exp(logY[i]) - 0.005f);
            if (avgY > 0.42f) {
                float excess = avgY - 0.42f;
                float compressed = 0.42f + excess / (1.0f + excess * 1.10f);
                gainGrid[i] = compressed / avgY;
            } else {
                float shadowNeed = smoothstep(0.22f, 0.015f, avgY);
                float signalConfidence = smoothstep(.002f, .008f, avgY * invExp);
                gainGrid[i] = 1.0f + (.85f + (brainId == BRAIN_ID_KODACHROME ? 1.12f : .38f) * backlight * signalConfidence) * brainRecoveryScale * shadowNeed * signalConfidence
                        * shadowConf * exposureIntent;
            }
        }
        return gainGrid;
    }

    private static float sampleLocalGain(float[] grid, int lgW, int lgH, int ox, int oy, int outW, int outH) {
        float gx = clamp((ox + 0.5f) / Math.max(1f, outW) * lgW - 0.5f, 0f, Math.max(0f, lgW - 1f));
        float gy = clamp((oy + 0.5f) / Math.max(1f, outH) * lgH - 0.5f, 0f, Math.max(0f, lgH - 1f));
        int x0 = (int) gx, y0 = (int) gy;
        int x1 = Math.min(lgW - 1, x0 + 1);
        int y1 = Math.min(lgH - 1, y0 + 1);
        float tx = gx - x0, ty = gy - y0;
        float v00 = grid[y0 * lgW + x0];
        float v10 = grid[y0 * lgW + x1];
        float v01 = grid[y1 * lgW + x0];
        float v11 = grid[y1 * lgW + x1];
        float top = v00 * (1f - tx) + v10 * tx;
        float bot = v01 * (1f - tx) + v11 * tx;
        return top * (1f - ty) + bot * ty;
    }

    /** A coupled display transform: tonal response, hue, chroma and gamut are shaped together. */
    static int renderLook(float r, float g, float b, Look look, int x, int y, int seed) {
        return renderLook(r, g, b, look, x, y, seed, null, null);
    }

    static int renderLook(float r, float g, float b, Look look, int x, int y, int seed, RawArchive.Frame frame) {
        return renderLook(r, g, b, look, x, y, seed, frame, null);
    }

    static int renderLook(float r, float g, float b, Look look, int x, int y, int seed, RawArchive.Frame frame, LutManager.Lut3D lut) {
        return renderPreparedLook(r, g, b, new PreparedLook(look, frame, lut), x, y, seed);
    }

    /** Smooth C1 angular hue weight in Oklab without transcendental calls. */
    private static float hueLobe(float cosH, float sinH, float targetCos, float targetSin, float minDot) {
        float dot = cosH * targetCos + sinH * targetSin;
        if (dot <= minDot) return 0f;
        float t = (dot - minDot) / (1f - minDot);
        return t * t * (3f - 2f * t);
    }

    // RAW intermediates use RGB10 in the lower 30 bits. Display inputs use opaque ARGB8.
    private static final ThreadLocal<float[]> LUT_RGB = ThreadLocal.withInitial(() -> new float[3]);
    static int pack10(float r, float g, float b) {
        return (Math.round(clamp(r, 0f, 255f) * (1023f/255f)) << 20)
                | (Math.round(clamp(g, 0f, 255f) * (1023f/255f)) << 10)
                | Math.round(clamp(b, 0f, 255f) * (1023f/255f));
    }
    static float red(int c) { return c < 0 ? (c >> 16) & 255 : (c >> 20) * (255f/1023f); }
    static float green(int c) { return c < 0 ? (c >> 8) & 255 : ((c >> 10) & 1023) * (255f/1023f); }
    static float blue(int c) { return c < 0 ? c & 255 : (c & 1023) * (255f/1023f); }
    private static int repack(int c, float r, float g, float b) {
        return c >= 0 ? pack10(r, g, b) : 0xff000000 | (clamp255(r) << 16) | (clamp255(g) << 8) | clamp255(b);
    }

    static int renderPreparedLook(float r, float g, float b, PreparedLook prep, int x, int y, int seed) {
        // Clamp negative off-diagonal matrix excursions before computing luminance so near-black
        // read noise never produces an artificially tiny denominator in `contrasted / oldY`.
        r = Math.max(0f, r);
        g = Math.max(0f, g);
        b = Math.max(0f, b);

        r *= prep.tintRB;
        g *= prep.tintG;
        b *= prep.tintRB;
        final int brainId = prep.brainId;
        if (brainId == BRAIN_ID_MONO) {
            // Panchromatic silver halide spectral response (Kodak Tri-X 400):
            // Elevated red/orange sensitivity renders skin tones smooth and luminous while
            // chroma-aware blue-sky darkening deepens skies for natural cloud separation.
            // Strictly invariant on neutral greys (r == g == b).
            float baseLuma = .3300f * r + .5900f * g + .0800f * b;
            float blueExcess = Math.max(0f, b - Math.max(r, g));
            float warmExcess = Math.max(0f, r - g) * smoothstep(0.01f, 0.10f, baseLuma);
            float luma = Math.max(baseLuma * 0.35f, baseLuma - 0.085f * blueExcess + 0.045f * warmExcess);
            r = g = b = luma;
        } else if (brainId == BRAIN_ID_LIKA_FILM) {
            // Kodak Vision3 500T dye crosstalk (unit row sums for exact neutral preservation)
            float fr = 1.07f * r - 0.05f * g - 0.02f * b;
            float fg = -0.02f * r + 1.01f * g + 0.01f * b;
            float fb = -0.03f * r + 0.04f * g + 0.99f * b;
            r = Math.max(0f, fr); g = Math.max(0f, fg); b = Math.max(0f, fb);
        } else if (brainId == BRAIN_ID_KODACHROME) {
            // K-14 Color Reversal: punchy crimson reds, clean golds, and deep cobalt blues
            float fr = 1.11f * r - 0.08f * g - 0.03f * b;
            float fg = 0.02f * r + 0.95f * g + 0.03f * b;
            float fb = -0.04f * r + 0.01f * g + 1.03f * b;
            r = Math.max(0f, fr); g = Math.max(0f, fg); b = Math.max(0f, fb);
        } else if (brainId == BRAIN_ID_FUJI_ETERNA) {
            // Fuji Eterna 500T 4th-layer sensitivity: restrained reds, cool emerald-cyan separation
            float fr = 0.94f * r + 0.05f * g + 0.01f * b;
            float fg = -0.03f * r + 1.02f * g + 0.01f * b;
            float fb = -0.02f * r + 0.05f * g + 0.97f * b;
            r = Math.max(0f, fr); g = Math.max(0f, fg); b = Math.max(0f, fb);
        } else if (brainId == BRAIN_ID_BLEACH) {
            // ENR Skip-Bleach silver-retained dye profile
            float fr = 1.06f * r - 0.05f * g - 0.01f * b;
            float fg = 0.02f * r + 0.97f * g + 0.01f * b;
            float fb = 0.05f * g + 0.95f * b;
            r = Math.max(0f, fr); g = Math.max(0f, fg); b = Math.max(0f, fb);
        }

        float oldY = Math.max(.0001f, .2126f * r + .7152f * g + .0722f * b);
        float contrasted = prep.evalToneCurve(oldY);

        float shadowWeight = 1f - smoothstep(.02f, .44f, contrasted);
        if (prep.liftedShadows) {
            float lift = 0.018f * smoothstep(0.002f, 0.022f, oldY);
            contrasted = lift + contrasted * (1.0f - 0.5f * lift);
        }
        contrasted *= 1f - prep.shadowDepth * .22f * shadowWeight;

        if (contrasted > prep.knee) {
            float excess = contrasted - prep.knee;
            contrasted = prep.knee + prep.shoulderSpan * excess / (prep.shoulderSpan + excess);
        }
        float ratio = Math.min(4.0f, contrasted / oldY);
        // A single saturated LED can exceed the display gamut while luma is modest.
        // Roll its peak off with a common RGB scale before gamut mapping loses its hue.
        if (prep.hlRecId == HL_AUTO && brainId != BRAIN_ID_MONO) {
            float peak = Math.max(r, Math.max(g, b)) * ratio;
            if (peak > .86f) {
                float low = Math.min(r, Math.min(g, b)) * ratio;
                float purity = smoothstep(.62f, .95f, 1f - low / peak);
                if (brainId == BRAIN_ID_KODACHROME && prep.look.easyMode) {
                    purity = Math.max(purity, .88f * smoothstep(.24f, .68f, 1f - low / peak));
                }
                float excess = peak - .86f;
                float rolled = .86f + .26f * excess / (.26f + excess);
                ratio *= 1f - purity * (1f - rolled / peak);
            }
        }
        r *= ratio; g *= ratio; b *= ratio;

        r = Math.max(0f, r); g = Math.max(0f, g); b = Math.max(0f, b);
        float lRoot = fastCbrt(.41222147f*r + .53633254f*g + .05144599f*b);
        float mRoot = fastCbrt(.21190350f*r + .68069955f*g + .10739696f*b);
        float sRoot = fastCbrt(.08830246f*r + .28171884f*g + .62997870f*b);
        float lightness = clamp(.21045426f*lRoot + .79361779f*mRoot - .00407205f*sRoot, 0f, 1.25f);
        float a = 1.97799850f*lRoot - 2.42859221f*mRoot + .45059371f*sRoot;
        float bb = .02590404f*lRoot + .78277177f*mRoot - .80867577f*sRoot;

        // Silver-retention / silver-gelatin tonal micro-presence in perceptual lightness (0 and 1 invariant)
        if (brainId == BRAIN_ID_BLEACH) {
            // Retained metallic silver deepens Zone II-IV mid-darks while keeping speculars platinum-crisp.
            float lc = clamp(lightness, 0f, 1f);
            float silverCurve = -0.032f * smoothstep(0.06f, 0.34f, lc) * (1f - smoothstep(0.42f, 0.72f, lc))
                    + 0.018f * smoothstep(0.62f, 0.88f, lc) * (1f - smoothstep(0.92f, 1.0f, lc));
            lightness = clamp(lightness + silverCurve, 0f, 1.25f);
        } else if (brainId == BRAIN_ID_MONO) {
            // Classic Tri-X / baryta paper Zone IV-VII sculptural S-presence.
            float lc = clamp(lightness, 0f, 1f);
            float trixCurve = -0.014f * smoothstep(0.05f, 0.30f, lc) * (1f - smoothstep(0.36f, 0.62f, lc))
                    + 0.014f * smoothstep(0.56f, 0.82f, lc) * (1f - smoothstep(0.90f, 1.0f, lc));
            lightness = clamp(lightness + trixCurve, 0f, 1.25f);
        }

        float highlightWeight = smoothstep(.62f, 1f, lightness);
        // Tapered highlight bell peaks in upper-midtones/shoulder and returns cleanly toward paper white at L=1.
        float highlightBell = smoothstep(0.56f, 0.80f, lightness) * (1f - 0.90f * smoothstep(0.88f, 0.995f, lightness));
        float midBell = smoothstep(0.14f, 0.42f, lightness) * (1f - smoothstep(0.64f, 0.94f, lightness));
        shadowWeight = 1f - smoothstep(.12f, .50f, lightness);

        float rawChromaSq = a * a + bb * bb;
        float rawChroma = rawChromaSq > 1e-8f ? (float) Math.sqrt(rawChromaSq) : 0f;

        float highlightDesat;
        if (prep.hlRecId == HL_SUBTRACTIVE) {
            highlightDesat = 1f - .46f * smoothstep(.60f, 0.98f, lightness);
        } else if (prep.hlRecId == HL_HARD) {
            highlightDesat = 1.0f;
        } else if (prep.hlRecId == HL_ADAPTIVE) {
            highlightDesat = 1f - .35f * smoothstep(.70f, 1.0f, lightness);
        } else if (brainId == BRAIN_ID_NEUTRAL) {
            highlightDesat = 1f - .20f * smoothstep(.72f, 1.0f, lightness);
        } else {
            // HL_AUTO: scale roll-off with scene highlight pressure and pixel saturation
            float chromaNeed = smoothstep(0.03f, 0.16f, rawChroma);
            // Preserve saturated stage lighting. Neutral glare can still roll towards white.
            float autoDesat = (0.24f + 0.22f * prep.autoHlStrength) * (1f - .56f * chromaNeed);
            float autoStart = 0.70f - 0.10f * prep.autoHlStrength;
            highlightDesat = 1f - autoDesat * smoothstep(autoStart, 0.99f, lightness);
        }

        float satBase = prep.satBase;
        if (brainId == BRAIN_ID_BLEACH) {
            // Real ENR skip-bleach: dense shadow silver absorbs dye chroma (~0.58x), while
            // thinner midtone silver lets gritty muted earth/crimson/steel dyes bleed through.
            float silverChromaMask = 0.56f + 0.44f * smoothstep(0.14f, 0.46f, lightness);
            satBase *= silverChromaMask;
        }

        // Smooth unit hue vector in Oklab for skin detection and photochemical DIR dye couplers.
        float cosH = 0f, sinH = 0f;
        if (rawChroma > 1e-4f) {
            float invRawC = 1f / rawChroma;
            cosH = a * invRawC;
            sinH = bb * invRawC;
        }

        // Skin tone hue lobe centered at ~50° (0.88 rad: cos=0.637, sin=0.771).
        float skinFactor = 0f;
        boolean needSkinFactor = (prep.applySmartVibrance && brainId != BRAIN_ID_MONO)
                || prep.applySkinProtection;
        if (needSkinFactor && rawChroma > 0.015f) {
            skinFactor = hueLobe(cosH, sinH, 0.637f, 0.771f, 0.78f);
        }

        float vibranceBoost = 1.0f;
        if (prep.applySmartVibrance && brainId != BRAIN_ID_MONO) {
            // Boost moderate chroma tones without magnifying low-chroma tungsten wall tints
            float vibranceWeight = smoothstep(0.015f, 0.065f, rawChroma)
                    * (1.0f - skinFactor * 0.85f)
                    * (1.0f - smoothstep(0.12f, 0.35f, rawChroma));
            vibranceBoost += 0.18f * vibranceWeight;
        }

        if (prep.applySkinProtection && skinFactor > 0.05f) {
            // Keep skin saturation in an optimal, flattering corridor (avoiding sunburn or overly flushed skin)
            float maxSkinChroma = 0.145f;
            if (rawChroma * satBase > maxSkinChroma) {
                float excess = (rawChroma * satBase) - maxSkinChroma;
                satBase = (maxSkinChroma + excess * 0.30f) / Math.max(0.001f, rawChroma);
            }
        }

        // Suppress color read-noise speckles in deep near-black shadows (e.g. turned-off screens, dark corners)
        float shadowNoiseGate = smoothstep(0.0015f, 0.016f, oldY);
        float chromaScale = clamp(satBase * vibranceBoost, 0f, 1.8f) * (1f - .10f * highlightWeight) * highlightDesat * shadowNoiseGate;
        a *= chromaScale;
        bb *= chromaScale;
        float chroma = rawChroma * chromaScale;

        // Photochemical DIR Inter-Image Hue Couplers & Beer-Lambert Subtractive CMY Dye Density:
        // Strictly neutral-grey invariant (gates smoothly to 0 as chroma -> 0) and C1-smooth across 360°.
        if (brainId != BRAIN_ID_MONO && brainId != BRAIN_ID_NEUTRAL && chroma > 0.006f) {
            float chromaGate = smoothstep(0.006f, 0.042f, chroma);
            float densityGate = smoothstep(0.06f, 0.22f, lightness) * (1f - smoothstep(0.68f, 0.96f, lightness));
            float hueRot = 0f;
            float hueSat = 1f;
            float dyeDensity = 0f;

            if (brainId == BRAIN_ID_LIKA_FILM) {
                // Kodak Vision3 500T / 2383 Print: rich cinema reds, natural olive-pine foliage, deep slate skies
                float wRed = hueLobe(cosH, sinH, 0.883f, 0.469f, 0.65f);       // ~+28° red/crimson
                float wGreen = hueLobe(cosH, sinH, -0.707f, 0.707f, 0.58f);    // ~+135° yellow-green foliage
                float wBlue = hueLobe(cosH, sinH, -0.242f, -0.970f, 0.60f);    // ~-104° sky/cobalt blue
                hueRot = (0.035f * wRed + 0.068f * wGreen - 0.042f * wBlue) * chromaGate;
                hueSat = 1f + (0.04f * wRed - 0.07f * wGreen + 0.02f * wBlue) * chromaGate;
                dyeDensity = 0.17f * wRed + 0.13f * wGreen + 0.20f * wBlue + 0.04f * skinFactor;
            } else if (brainId == BRAIN_ID_KODACHROME) {
                // Kodachrome 64 (K-14): velvety archival crimson, golden-ochre yellows, restrained olive greens, deep cobalt skies
                float wRed = hueLobe(cosH, sinH, 0.883f, 0.469f, 0.65f);       // ~+28° crimson
                float wYellow = hueLobe(cosH, sinH, -0.087f, 0.996f, 0.65f);   // ~+95° yellow/gold
                float wGreen = hueLobe(cosH, sinH, -0.707f, 0.707f, 0.60f);    // ~+135° foliage
                float wSky = hueLobe(cosH, sinH, -0.342f, -0.940f, 0.62f);     // ~-110° cyan-sky -> cobalt (leaves violet untouched)
                hueRot = (-0.048f * wRed - 0.092f * wYellow - 0.035f * wGreen + 0.105f * wSky) * chromaGate;
                hueSat = 1f + (0.08f * wRed + 0.04f * wYellow - 0.14f * wGreen + 0.05f * wSky) * chromaGate;
                dyeDensity = 0.27f * wRed + 0.03f * wYellow + 0.15f * wGreen + 0.30f * wSky;
                if (prep.look.easyMode && prep.applySkinProtection) {
                    // Keep orange midtones luminous. Fade before saturated decorations and bulbs.
                    float portrait = skinFactor * smoothstep(.018f, .055f, rawChroma)
                            * (1f - smoothstep(.13f, .21f, rawChroma))
                            * smoothstep(.12f, .30f, lightness) * (1f - smoothstep(.46f, .76f, lightness));
                    dyeDensity *= 1f - .85f * portrait;
                    lightness += .045f * portrait;
                    bb *= 1f - .19f * portrait;
                }
            } else if (brainId == BRAIN_ID_FUJI_ETERNA) {
                // Fuji Eterna 500T (4th cyan layer): restrained porcelain reds/skin, emerald/celadon foliage, airy cerulean skies
                float wRedSkin = hueLobe(cosH, sinH, 0.766f, 0.643f, 0.62f);   // ~+40° red-to-skin
                float wGreen = hueLobe(cosH, sinH, -0.707f, 0.707f, 0.55f);    // ~+135° foliage -> celadon/emerald
                float wSky = hueLobe(cosH, sinH, -0.469f, -0.883f, 0.58f);     // ~-118° sky/cyan
                hueRot = (0.155f * wGreen - 0.055f * wSky) * chromaGate;
                hueSat = 1f + (-0.08f * wRedSkin + 0.04f * wGreen - 0.04f * wSky) * chromaGate;
                dyeDensity = 0.06f * wRedSkin + 0.14f * wGreen + 0.10f * wSky;
            } else if (brainId == BRAIN_ID_BLEACH) {
                // ENR Skip-Bleach: gritty rust-crimson retention, muted military olive greens, petroleum-steel blues
                float wRed = hueLobe(cosH, sinH, 0.848f, 0.530f, 0.62f);       // ~+32° crimson/rust
                float wGreen = hueLobe(cosH, sinH, -0.707f, 0.707f, 0.58f);    // ~+135° foliage -> olive khaki
                float wBlue = hueLobe(cosH, sinH, -0.423f, -0.906f, 0.58f);    // ~-115° steel blue
                hueRot = (-0.045f * wRed - 0.065f * wGreen) * chromaGate;
                hueSat = 1f + (0.24f * wRed - 0.22f * wGreen - 0.08f * wBlue) * chromaGate;
                dyeDensity = 0.24f * wRed + 0.18f * wGreen + 0.22f * wBlue;
            }

            if (Math.abs(hueRot) > 1e-4f) {
                float r2 = hueRot * hueRot;
                float cRot = 1f - 0.5f * r2;
                float sRot = hueRot * (1f - 0.1666667f * r2);
                float na = a * cRot - bb * sRot;
                float nb = a * sRot + bb * cRot;
                a = na;
                bb = nb;
            }
            if (Math.abs(hueSat - 1f) > 1e-4f) {
                a *= hueSat;
                bb *= hueSat;
                chroma *= hueSat;
            }
            if (dyeDensity > 0f) {
                lightness = Math.max(0f, lightness - dyeDensity * chroma * densityGate);
            }
        }

        if (prep.rollOff > 0f && chroma > .13f) {
            float excess = chroma - .13f;
            float compressed = .13f + excess / (1f + excess * prep.rollOffSlope);
            float scale = compressed / chroma;
            a *= scale;
            bb *= scale;
        }

        float warmthGate = smoothstep(0.03f, 0.16f, lightness);
        float midWarmGate = smoothstep(0.08f, 0.30f, lightness);
        float whitePointTaper = 1f - 0.80f * smoothstep(0.89f, 0.996f, lightness);
        if (brainId == BRAIN_ID_MONO) {
            // Authentic darkroom paper split-toning on MONO / SILVER when warmth slider is shifted:
            // warmth > 0: warmtone chlorobromide / selenium (plum-warm shadows, warm ivory midtones);
            // warmth < 0: coldtone bromide / platinum (cool blue-slate shadows, crisp silver midtones).
            // Strictly achromatic (a == 0, bb == 0) when warmth == 0.
            if (Math.abs(prep.look.warmth) > 0.01f) {
                float wShift = clamp(prep.look.warmth, -1f, 1f);
                float toneMidHigh = warmthGate * whitePointTaper;
                float toneShadow = shadowWeight * warmthGate;
                if (wShift > 0f) {
                    a += wShift * (0.0045f * toneMidHigh + 0.0025f * toneShadow);
                    bb += wShift * (0.0110f * toneMidHigh + 0.0020f * toneShadow);
                } else {
                    a += wShift * (0.0025f * toneMidHigh);
                    bb += wShift * (0.0090f * toneMidHigh + 0.0065f * toneShadow);
                }
            }
        } else {
            // Attenuate synthetic film warmth when the pixel is already warm (e.g. tungsten lighting / warm skin)
            // and keep film warmth in midtones/highlights so dark shadows don't crush Blue into muddy yellow-green.
            float alreadyWarmAtten = 1.0f - 0.85f * smoothstep(0.012f, 0.065f, bb);
            float baseWarmth;
            if (brainId == BRAIN_ID_NEUTRAL) {
                baseWarmth = 0f;
            } else if (brainId == BRAIN_ID_KODACHROME) {
                baseWarmth = 0.26f * prep.ambientWarmthFactor * alreadyWarmAtten;
            } else if (brainId == BRAIN_ID_FUJI_ETERNA) {
                baseWarmth = -0.10f * prep.ambientWarmthFactor;
            } else if (brainId == BRAIN_ID_BLEACH) {
                baseWarmth = -0.10f;
            } else {
                baseWarmth = 0.22f * prep.ambientWarmthFactor * alreadyWarmAtten;
            }

            float filmWarm = clamp(baseWarmth, -1f, 1f) * midWarmGate * whitePointTaper
                    * (1f - .5f * skinFactor);
            float userWarm = clamp(prep.look.warmth, -1f, 1f) * warmthGate;
            float warmth = clamp(filmWarm + userWarm, -1f, 1f);
            a += warmth * (.008f + .003f * highlightBell);
            bb += warmth * (.010f + .004f * highlightBell);

            // Illuminant-Adaptive Neutralization in Easy Mode:
            // Neutralizes the yellow-green jaundiced tint under fluorescent lighting
            if (prep.look.easyMode && prep.fluorescentSpike) {
                a += 0.0035f * warmthGate * whitePointTaper;
                bb -= 0.0070f * warmthGate * whitePointTaper;
            }

            float beforeA = a, beforeB = bb;
            // 3-Zone Photochemical Split Harmony (paper-white-preserving highlight shoulder):
            if (brainId == BRAIN_ID_LIKA_FILM) {
                // Kodak Vision3 500T: tungsten cool-teal shadow undertow + golden-ivory highlight shoulder
                bb -= 0.009f * shadowWeight * warmthGate;
                a -= 0.003f * shadowWeight * warmthGate;
                a += 0.004f * highlightBell;
                bb += 0.007f * highlightBell;
            } else if (brainId == BRAIN_ID_KODACHROME) {
                // Kodachrome 64: crisp neutral-cool D-max shadows, warm crimson-gold midtones, clean ivory shoulder
                float warmSceneGate = prep.ambientWarmthFactor * alreadyWarmAtten;
                bb -= 0.003f * shadowWeight * warmthGate * (1f - midWarmGate);
                a += 0.009f * midBell * midWarmGate * warmSceneGate;
                bb += 0.014f * midBell * midWarmGate * warmSceneGate;
                a += 0.002f * highlightBell * warmSceneGate;
                bb += 0.004f * highlightBell * warmSceneGate;
            } else if (brainId == BRAIN_ID_FUJI_ETERNA) {
                // Fuji Eterna 500T: signature celadon/cyan shadow atmosphere + airy cool-neutral shoulder
                bb -= 0.015f * shadowWeight * warmthGate;
                a -= 0.010f * shadowWeight * warmthGate;
                bb -= 0.003f * highlightBell;
                a -= 0.001f * highlightBell;
            } else if (brainId == BRAIN_ID_BLEACH) {
                // ENR Bleach Bypass: steely cyan-slate shadows + cool platinum highlight shoulder
                bb -= 0.014f * shadowWeight * warmthGate + 0.005f * highlightBell;
                a -= 0.004f * shadowWeight * warmthGate;
            }
            float tintWeight = (1f - .60f * skinFactor) * whitePointTaper
                    * (1f - .45f * smoothstep(.12f, .25f, rawChroma));
            a = beforeA + (a - beforeA) * tintWeight;
            bb = beforeB + (bb - beforeB) * tintWeight;
        }
        // Rosy midtones can sit outside the orange skin lobe. Ease the red axis
        // after dye rendering, retaining peach warmth and leaving vivid reds alone.
        if (brainId == BRAIN_ID_KODACHROME && prep.look.easyMode && prep.applySkinProtection
                && a > .025f && bb > -.01f) {
            float blush = smoothstep(-.06f, 0f, g - b)
                    * smoothstep(.025f, .065f, a) * smoothstep(-.01f, .025f, bb)
                    * (1f - smoothstep(.48f, .80f, sinH))
                    * (1f - smoothstep(.115f, .18f, rawChroma))
                    * smoothstep(.43f, .64f, lightness) * (1f - smoothstep(.78f, .91f, lightness));
            a *= 1f - .32f * blush;
            bb += .005f * blush;
            lightness += .039f * blush;
        }
        // Under warm lamps, compress excess amber in skin and cream highlights.
        // Use the same illuminant estimate as the preview LUT. Keep manual WB intact.
        if (brainId == BRAIN_ID_KODACHROME && prep.look.easyMode
                && prep.look.whiteBalanceKelvin == 0 && prep.look.tint == 0
                && prep.ambientWarmthFactor < .75f && bb > .018f && a > -.012f) {
            float amber = (1f - smoothstep(.35f, .75f, prep.ambientWarmthFactor))
                    * smoothstep(-.012f, .012f, a) * smoothstep(.018f, .06f, bb)
                    * smoothstep(.40f, .65f, lightness) * (1f - smoothstep(.92f, .99f, lightness))
                    * (1f - smoothstep(.14f, .20f, rawChroma));
            float cream = 1f - smoothstep(.045f, .085f, rawChroma);
            float protect = prep.applySkinProtection ? skinFactor : 0f;
            amber *= Math.max(cream, protect);
            bb *= 1f - .28f * amber;
            a *= 1f - .12f * amber;
        }
        lightness = clamp(lightness, 0f, 1f);

        float lp = lightness + .39633778f*a + .21580376f*bb;
        float mp = lightness - .10556135f*a - .06385417f*bb;
        float sp = lightness - .08948418f*a - 1.29148555f*bb;
        lp *= lp * lp; mp *= mp * mp; sp *= sp * sp;
        float outR = 4.07674166f*lp - 3.30771159f*mp + .23096993f*sp;
        float outG = -1.26843800f*lp + 2.60975740f*mp - .34131940f*sp;
        float outB = -.00419609f*lp - .70341861f*mp + 1.70761470f*sp;
        if (prep.outputDisplayP3 && prep.lut == null) {
            float p3R = 0.8224620f * outR + 0.1775380f * outG;
            float p3G = 0.0331942f * outR + 0.9668058f * outG;
            float p3B = 0.0170826f * outR + 0.0723974f * outG + 0.9105199f * outB;
            for (int i = 0; i < 10 && (p3R < 0f || p3R > 1f || p3G < 0f || p3G > 1f || p3B < 0f || p3B > 1f); i++) {
                float pull = (p3R < -0.15f || p3G < -0.15f || p3B < -0.15f || p3R > 1.15f || p3G > 1.15f || p3B > 1.15f) ? 0.76f : 0.84f;
                a *= pull; bb *= pull;
                lp = lightness + .39633778f*a + .21580376f*bb;
                mp = lightness - .10556135f*a - .06385417f*bb;
                sp = lightness - .08948418f*a - 1.29148555f*bb;
                lp *= lp * lp; mp *= mp * mp; sp *= sp * sp;
                outR = 4.07674166f*lp - 3.30771159f*mp + .23096993f*sp;
                outG = -1.26843800f*lp + 2.60975740f*mp - .34131940f*sp;
                outB = -.00419609f*lp - .70341861f*mp + 1.70761470f*sp;
                p3R = 0.8224620f * outR + 0.1775380f * outG;
                p3G = 0.0331942f * outR + 0.9668058f * outG;
                p3B = 0.0170826f * outR + 0.0723974f * outG + 0.9105199f * outB;
            }
            if (prep.highPrecision) return pack10(255f * toSrgbFloat(p3R), 255f * toSrgbFloat(p3G), 255f * toSrgbFloat(p3B));
            return (0xFF << 24) | ((toSrgb(p3R) & 0xFF) << 16) | ((toSrgb(p3G) & 0xFF) << 8) | (toSrgb(p3B) & 0xFF);
        }
        for (int i = 0; i < 10 && (outR < 0f || outR > 1f || outG < 0f || outG > 1f || outB < 0f || outB > 1f); i++) {
            float pull = (outR < -0.15f || outG < -0.15f || outB < -0.15f || outR > 1.15f || outG > 1.15f || outB > 1.15f) ? 0.76f : 0.84f;
            a *= pull; bb *= pull;
            lp = lightness + .39633778f*a + .21580376f*bb;
            mp = lightness - .10556135f*a - .06385417f*bb;
            sp = lightness - .08948418f*a - 1.29148555f*bb;
            lp *= lp * lp; mp *= mp * mp; sp *= sp * sp;
            outR = 4.07674166f*lp - 3.30771159f*mp + .23096993f*sp;
            outG = -1.26843800f*lp + 2.60975740f*mp - .34131940f*sp;
            outB = -.00419609f*lp - .70341861f*mp + 1.70761470f*sp;
        }

        if (prep.lut != null) {
            float[] graded = LUT_RGB.get();
            prep.lut.sample(toSrgbFloat(outR), toSrgbFloat(outG), toSrgbFloat(outB), prep.lutIntensity, graded);
            if (prep.outputDisplayP3) {
                float lr = srgbToLinear(graded[0]);
                float lg = srgbToLinear(graded[1]);
                float lb = srgbToLinear(graded[2]);
                float p3R = 0.8224620f * lr + 0.1775380f * lg;
                float p3G = 0.0331942f * lr + 0.9668058f * lg;
                float p3B = 0.0170826f * lr + 0.0723974f * lg + 0.9105199f * lb;
                if (prep.highPrecision) return pack10(255f * toSrgbFloat(p3R), 255f * toSrgbFloat(p3G), 255f * toSrgbFloat(p3B));
                return (0xFF << 24) | ((toSrgb(p3R) & 0xFF) << 16) | ((toSrgb(p3G) & 0xFF) << 8) | (toSrgb(p3B) & 0xFF);
            }
            return repack(prep.highPrecision ? 0 : -1, 255f*graded[0], 255f*graded[1], 255f*graded[2]);
        }
        if (prep.highPrecision) return pack10(255f * toSrgbFloat(outR), 255f * toSrgbFloat(outG), 255f * toSrgbFloat(outB));
        return (0xFF << 24) | ((toSrgb(outR) & 0xFF) << 16) | ((toSrgb(outG) & 0xFF) << 8) | (toSrgb(outB) & 0xFF);
    }

    /**
     * Resolution-independent, dual-scale, brain-aware optical film halation.
     * Color stocks model red-orange emulsion backscatter; MONO / SILVER produces pure achromatic
     * silver bloom; BLEACH BYPASS produces cool platinum-silver sheen.
     */
    static void applyHalation(int[] pixels, int w, int h, float amount, String aspect, int brainId) {
        applyHalation(pixels, w, h, amount, aspect, brainId, null);
    }

    private static void applyHalation(int[] pixels, int w, int h, float amount, String aspect, int brainId, SceneLight light) {
        if (pixels == null || w <= 0 || h <= 0 || amount <= 0f) return;
        // Anchor halation grid to a common 240-cell long edge so spread is identical across preview & full-res export.
        int scale = Math.max(1, Math.round(Math.max(w, h) / 240f));
        int sw = Math.max(1, (w + scale - 1) / scale);
        int sh = Math.max(1, (h + scale - 1) / scale);
        float[] tight = new float[sw * sh];
        for (int y = 0; y < sh; y++) {
            int y0 = Math.min(h - 1, y * scale);
            int y1 = Math.min(h - 1, y0 + (scale >> 1));
            int gy = y * sw;
            for (int x = 0; x < sw; x++) {
                int x0 = Math.min(w - 1, x * scale);
                int x1 = Math.min(w - 1, x0 + (scale >> 1));
                if (light != null) {
                    tight[gy + x] = light.bloom(x0, y0, scale);
                    continue;
                }
                // Multi-sample 2x2 peak/avg within each cell so small specular light sources are never missed.
                int c00 = pixels[y0 * w + x0];
                float e00 = specularHalationEnergy(c00);
                if (scale > 1) {
                    float e10 = specularHalationEnergy(pixels[y0 * w + x1]);
                    float e01 = specularHalationEnergy(pixels[y1 * w + x0]);
                    float e11 = specularHalationEnergy(pixels[y1 * w + x1]);
                    float avg = 0.25f * (e00 + e10 + e01 + e11);
                    float peak = Math.max(Math.max(e00, e10), Math.max(e01, e11));
                    tight[gy + x] = 0.55f * avg + 0.45f * peak;
                } else {
                    tight[gy + x] = e00;
                }
            }
        }
        float[] temp = new float[tight.length];
        float[] wide = new float[tight.length];
        // Pass 1: tight inner specular fringe
        blur(tight, temp, sw, sh, true);
        blur(temp, tight, sw, sh, false);
        // Passes 2-4: wide atmospheric emulsion scatter
        System.arraycopy(tight, 0, wide, 0, tight.length);
        blur(wide, temp, sw, sh, true);
        blur(temp, wide, sw, sh, false);
        blur(wide, temp, sw, sh, true);
        blur(temp, wide, sw, sh, false);


        // Spectral tint per film stock (tight inner fringe + wide outer scatter)
        final float tR, tG, tB, wR, wG, wB;
        if (brainId == BRAIN_ID_MONO) {
            // Pure achromatic silver bloom — never red-orange tint on B&W monochrome film
            tR = 54f; tG = 54f; tB = 54f;
            wR = 38f; wG = 38f; wB = 38f;
        } else if (brainId == BRAIN_ID_BLEACH) {
            // Cool platinum-silver sheen (retained metallic silver suppresses dye backscatter)
            tR = 50f; tG = 54f; tB = 60f;
            wR = 34f; wG = 38f; wB = 44f;
        } else if (brainId == BRAIN_ID_FUJI_ETERNA) {
            // Delicate cinema coral-amber bloom
            tR = 76f; tG = 36f; tB = 14f;
            wR = 58f; wG = 22f; wB = 8f;
        } else if (brainId == BRAIN_ID_KODACHROME) {
            // Crisp K-14 warm crimson-gold optical flare
            tR = 92f; tG = 34f; tB = 8f;
            wR = 64f; wG = 16f; wB = 2f;
        } else if (brainId == BRAIN_ID_NEUTRAL) {
            // Clean neutral-warm optical lens glow
            tR = 52f; tG = 46f; tB = 38f;
            wR = 36f; wG = 32f; wB = 26f;
        } else {
            // LIKA / FILM (Vision3 500T): authentic crimson-orange anti-halation backscatter
            tR = 96f; tG = 30f; tB = 6f;
            wR = 82f; wG = 16f; wB = 2f;
        }

        final float strength = clamp(amount, 0f, 1f) * 1.45f;
        final float invScale = 1f / scale;
        final float maxGx = sw - 1f, maxGy = sh - 1f;
        java.util.stream.IntStream.range(0, h).parallel().forEach(y -> {
            int rowOffset = y * w;
            float gyf = Math.min(maxGy, y * invScale);
            int gy0 = (int) gyf;
            int gy1 = Math.min(sh - 1, gy0 + 1);
            float ty = gyf - gy0;
            float wy0 = 1f - ty;
            int gRow0 = gy0 * sw;
            int gRow1 = gy1 * sw;
            for (int x = 0; x < w; x++) {
                float gxf = Math.min(maxGx, x * invScale);
                int gx0 = (int) gxf;
                int gx1 = Math.min(sw - 1, gx0 + 1);
                float tx = gxf - gx0;
                float wx0 = 1f - tx;

                float tTop = tight[gRow0 + gx0] * wx0 + tight[gRow0 + gx1] * tx;
                float tBot = tight[gRow1 + gx0] * wx0 + tight[gRow1 + gx1] * tx;
                float hTight = (tTop * wy0 + tBot * ty) * strength;

                float wTop = wide[gRow0 + gx0] * wx0 + wide[gRow0 + gx1] * tx;
                float wBot = wide[gRow1 + gx0] * wx0 + wide[gRow1 + gx1] * tx;
                float hWide = (wTop * wy0 + wBot * ty) * strength;

                if (hTight + hWide < 1e-4f) continue;
                int c = pixels[rowOffset + x];
                float r = red(c), g = green(c), b = blue(c);
                // Soft screen-headroom blend prevents flat neon-yellow clipping when red approaches 255.
                float addR = (hTight * tR + hWide * wR) * (1f - r * 0.0022f);
                float addG = (hTight * tG + hWide * wG) * (1f - g * 0.0022f);
                float addB = (hTight * tB + hWide * wB) * (1f - b * 0.0022f);
                pixels[rowOffset + x] = repack(c, r + addR, g + addG, b + addB);
            }
        });
    }

    private static float specularHalationEnergy(int c) {
        int r = (c >> 16) & 0xff;
        int g = (c >> 8) & 0xff;
        int b = c & 0xff;
        float luma = (.2126f * r + .7152f * g + .0722f * b) * 0.003921569f;
        float peak = Math.max(r, Math.max(g, b)) * 0.003921569f;
        float sig = 0.65f * luma + 0.35f * peak;
        float t = smoothstep(0.68f, 0.99f, sig);
        return t * t;
    }

    /** Edge-preserving 8-neighbor bilateral chroma noise reduction in Y + (R-Y, G-Y, B-Y). */
    static void applyChromaDenoise(int[] pixels, int w, int h, float amount) {
        if (pixels == null || w < 3 || h < 3 || amount <= 0f) return;
        final float strength = clamp(amount, 0f, 1f) * .78f;
        final int interiorRows = h - 2;
        final int numStrips = interiorRows < 32 ? 1
                : Math.min(Runtime.getRuntime().availableProcessors() * 2, Math.max(1, interiorRows / 32));
        final int rowsPerStrip = (interiorRows + numStrips - 1) / numStrips;
        final int[][] seamBefore = new int[numStrips][w];
        final int[][] seamAfter = new int[numStrips][w];
        for (int s = 0; s < numStrips; s++) {
            int yStart = 1 + s * rowsPerStrip;
            if (yStart > h - 2) break;
            int yEnd = Math.min(h - 2, yStart + rowsPerStrip - 1);
            System.arraycopy(pixels, (yStart - 1) * w, seamBefore[s], 0, w);
            System.arraycopy(pixels, (yEnd + 1) * w, seamAfter[s], 0, w);
        }
        java.util.stream.IntStream stripStream = java.util.stream.IntStream.range(0, numStrips);
        if (numStrips > 1) stripStream = stripStream.parallel();
        stripStream.forEach(s -> {
            int yStart = 1 + s * rowsPerStrip;
            if (yStart > h - 2) return;
            int yEnd = Math.min(h - 2, yStart + rowsPerStrip - 1);
            int[] prevRow = seamBefore[s].clone();
            int[] currRow = new int[w];
            System.arraycopy(pixels, yStart * w, currRow, 0, w);
            int[] nextRow = new int[w];
            if (yStart == yEnd) {
                System.arraycopy(seamAfter[s], 0, nextRow, 0, w);
            } else {
                System.arraycopy(pixels, (yStart + 1) * w, nextRow, 0, w);
            }
            for (int y = yStart; y <= yEnd; y++) {
                int rowOffset = y * w;
                for (int x = 1; x < w - 1; x++) {
                    int c = currRow[x];
                    float r = red(c) * 0.003921569f;
                    float g = green(c) * 0.003921569f;
                    float b = blue(c) * 0.003921569f;
                    float luma = .2126f * r + .7152f * g + .0722f * b;
                    float cr = r - luma, cg = g - luma, cb = b - luma;

                    // Per-neighbor bilateral luminance weights prevent chroma bleeding across sharp edges.
                    float sumR = 0f, sumG = 0f, sumB = 0f, sumW = 0f;
                    int n0 = currRow[x - 1], n1 = currRow[x + 1], n2 = prevRow[x], n3 = nextRow[x];
                    int n4 = prevRow[x - 1], n5 = prevRow[x + 1], n6 = nextRow[x - 1], n7 = nextRow[x + 1];

                    for (int k = 0; k < 8; k++) {
                        int nc = k == 0 ? n0 : k == 1 ? n1 : k == 2 ? n2 : k == 3 ? n3
                                : k == 4 ? n4 : k == 5 ? n5 : k == 6 ? n6 : n7;
                        float nr = red(nc) * 0.003921569f;
                        float ng = green(nc) * 0.003921569f;
                        float nb = blue(nc) * 0.003921569f;
                        float nl = .2126f * nr + .7152f * ng + .0722f * nb;
                        float dl = luma - nl;
                        float spatialW = k < 4 ? 1.0f : 0.707f;
                        float wt = spatialW / (1f + dl * dl * 110f);
                        sumR += (nr - nl) * wt;
                        sumG += (ng - nl) * wt;
                        sumB += (nb - nl) * wt;
                        sumW += wt;
                    }

                    if (sumW <= 1e-5f) continue;
                    float invW = 1f / sumW;
                    float mr = sumR * invW, mg = sumG * invW, mb = sumB * invW;
                    // Slightly stronger chroma cleanup in dark shadows where sensor color noise concentrates.
                    float shadowBoost = 1f + 0.25f * (1f - smoothstep(0.08f, 0.38f, luma));
                    float blend = clamp(strength * shadowBoost, 0f, 0.90f);
                    float resultR = luma + cr * (1f - blend) + mr * blend;
                    float resultG = luma + cg * (1f - blend) + mg * blend;
                    float resultB = luma + cb * (1f - blend) + mb * blend;

                    pixels[rowOffset + x] = repack(c, resultR * 255f, resultG * 255f, resultB * 255f);
                }
                if (y < yEnd) {
                    int[] reuse = prevRow;
                    prevRow = currRow;
                    currRow = nextRow;
                    nextRow = reuse;
                    if (y + 1 == yEnd) {
                        System.arraycopy(seamAfter[s], 0, nextRow, 0, w);
                    } else {
                        System.arraycopy(pixels, (y + 2) * w, nextRow, 0, w);
                    }
                }
            }
        });
    }

    private static void blur(float[] src, float[] dst, int w, int h, boolean horizontal) {
        final int radius = 2;
        final float invCount = 0.2f;
        java.util.stream.IntStream rows = java.util.stream.IntStream.range(0, h);
        if (h >= 64 && w * h >= 4096) rows = rows.parallel();
        if (horizontal) {
            rows.forEach(y -> {
                int rowOffset = y * w;
                int leftEnd = Math.min(w, radius);
                for (int x = 0; x < leftEnd; x++) {
                    float sum = 0f;
                    for (int d = -radius; d <= radius; d++) sum += src[rowOffset + clampIndex(x + d, w)];
                    dst[rowOffset + x] = sum * invCount;
                }
                int rightStart = Math.max(leftEnd, w - radius);
                for (int x = leftEnd; x < rightStart; x++) {
                    int p = rowOffset + x;
                    dst[p] = (src[p - 2] + src[p - 1] + src[p] + src[p + 1] + src[p + 2]) * invCount;
                }
                for (int x = rightStart; x < w; x++) {
                    float sum = 0f;
                    for (int d = -radius; d <= radius; d++) sum += src[rowOffset + clampIndex(x + d, w)];
                    dst[rowOffset + x] = sum * invCount;
                }
            });
        } else {
            final int w2 = w * 2;
            rows.forEach(y -> {
                int rowOffset = y * w;
                if (y >= radius && y < h - radius) {
                    for (int x = 0; x < w; x++) {
                        int p = rowOffset + x;
                        dst[p] = (src[p - w2] + src[p - w] + src[p] + src[p + w] + src[p + w2]) * invCount;
                    }
                } else {
                    int ym2 = clampIndex(y - 2, h) * w;
                    int ym1 = clampIndex(y - 1, h) * w;
                    int y0 = y * w;
                    int yp1 = clampIndex(y + 1, h) * w;
                    int yp2 = clampIndex(y + 2, h) * w;
                    for (int x = 0; x < w; x++) {
                        dst[rowOffset + x] = (src[ym2 + x] + src[ym1 + x] + src[y0 + x] + src[yp1 + x] + src[yp2 + x]) * invCount;
                    }
                }
            });
        }
    }

    /** Edge-cored, halo-limited luminance-only sharpening (preserves hue/chroma and suppresses flat noise). */
    static void applySharpen(int[] pixels, int w, int h, float amount) {
        if (pixels == null || w < 3 || h < 3 || amount <= 0f) return;
        final float gain = amount * 4.0f;
        final int interiorRows = h - 2;
        final int numStrips = interiorRows < 32 ? 1
                : Math.min(Runtime.getRuntime().availableProcessors() * 2, Math.max(1, interiorRows / 32));
        final int rowsPerStrip = (interiorRows + numStrips - 1) / numStrips;
        final int[][] seamBefore = new int[numStrips][w];
        final int[][] seamAfter = new int[numStrips][w];
        for (int s = 0; s < numStrips; s++) {
            int yStart = 1 + s * rowsPerStrip;
            if (yStart > h - 2) break;
            int yEnd = Math.min(h - 2, yStart + rowsPerStrip - 1);
            System.arraycopy(pixels, (yStart - 1) * w, seamBefore[s], 0, w);
            System.arraycopy(pixels, (yEnd + 1) * w, seamAfter[s], 0, w);
        }
        java.util.stream.IntStream stripStream = java.util.stream.IntStream.range(0, numStrips);
        if (numStrips > 1) stripStream = stripStream.parallel();
        stripStream.forEach(s -> {
            int yStart = 1 + s * rowsPerStrip;
            if (yStart > h - 2) return;
            int yEnd = Math.min(h - 2, yStart + rowsPerStrip - 1);
            int[] prevRow = seamBefore[s].clone();
            int[] currRow = new int[w];
            System.arraycopy(pixels, yStart * w, currRow, 0, w);
            int[] nextRow = new int[w];
            if (yStart == yEnd) {
                System.arraycopy(seamAfter[s], 0, nextRow, 0, w);
            } else {
                System.arraycopy(pixels, (yStart + 1) * w, nextRow, 0, w);
            }
            for (int y = yStart; y <= yEnd; y++) {
                int rowOffset = y * w;
                for (int x = 1; x < w - 1; x++) {
                    int c = currRow[x];
                    float r = red(c), g = green(c), b = blue(c);
                    float yC = 0.2126f * r + 0.7152f * g + 0.0722f * b;

                    int left = currRow[x - 1];
                    int right = currRow[x + 1];
                    int up = prevRow[x];
                    int down = nextRow[x];
                    float yAvg = 0.25f * (
                            (0.2126f * red(left) + 0.7152f * green(left) + 0.0722f * blue(left))
                          + (0.2126f * red(right) + 0.7152f * green(right) + 0.0722f * blue(right))
                          + (0.2126f * red(up) + 0.7152f * green(up) + 0.0722f * blue(up))
                          + (0.2126f * red(down) + 0.7152f * green(down) + 0.0722f * blue(down)));

                    float detail = yC - yAvg;
                    float absDetail = Math.abs(detail);
                    // Noise coring suppresses fine shadow/sky noise (< ~2.2 levels) without blunting real texture.
                    float core = smoothstep(1.5f, 4.5f, absDetail);
                    // Soft overshoot limiter prevents white/black ringing halos on high-contrast edges.
                    float limited = detail / (1f + absDetail * 0.035f);
                    float deltaY = limited * gain * core;

                    pixels[rowOffset + x] = repack(c, r + deltaY, g + deltaY, b + deltaY);
                }
                if (y < yEnd) {
                    int[] reuse = prevRow;
                    prevRow = currRow;
                    currRow = nextRow;
                    nextRow = reuse;
                    if (y + 1 == yEnd) {
                        System.arraycopy(seamAfter[s], 0, nextRow, 0, w);
                    } else {
                        System.arraycopy(pixels, (y + 2) * w, nextRow, 0, w);
                    }
                }
            }
        });
    }

    private static float fastCbrt(float x) {
        if (x <= 0f) return 0f;
        int i = Float.floatToRawIntBits(x);
        i = (i / 3) + 0x2a514067;
        float y = Float.intBitsToFloat(i);
        y = (2f * y + x / (y * y)) * 0.33333333f;
        y = (2f * y + x / (y * y)) * 0.33333333f;
        return y;
    }

    static float[] cropRect(int width, int height, String aspect) {
        float ratio = AppSettings.parseAspectRatio(aspect);
        if (ratio <= 0f) return new float[]{0f, 0f, width, height};
        if (width < height) ratio = 1f / ratio;
        float current = width / (float) height;
        if (Math.abs(current - ratio) < .001f) return new float[]{0f, 0f, width, height};
        if (current > ratio) {
            float cropWidth = height * ratio;
            return new float[]{(width - cropWidth) * .5f, 0f, cropWidth, height};
        }
        float cropHeight = width / ratio;
        return new float[]{0f, (height - cropHeight) * .5f, width, cropHeight};
    }

    private static int normalizeOrientation(int orientation) {
        int normalized = ((orientation % 360) + 360) % 360;
        return normalized == 90 || normalized == 180 || normalized == 270 ? normalized : 0;
    }

    private static int[] buildSrgbLut() {
        int[] lut = new int[65536];
        for (int i = 0; i < lut.length; i++) {
            float linear = i / 65535f;
            float encoded = linear <= .0031308f ? linear * 12.92f
                    : 1.055f * (float) Math.pow(linear, 1f / 2.4f) - .055f;
            lut[i] = clamp255(encoded * 255f);
        }
        return lut;
    }

    private static float[] buildSrgbFloatLut() {
        float[] lut = new float[65536];
        for (int i = 0; i < lut.length; i++) {
            float linear = i / 65535f;
            lut[i] = linear <= .0031308f ? linear * 12.92f
                    : 1.055f * (float) Math.pow(linear, 1f / 2.4f) - .055f;
        }
        return lut;
    }

    private static int scaleColor(int color, float scale) {
        int r = clamp255(((color >> 16) & 0xFF) * scale);
        int g = clamp255(((color >> 8) & 0xFF) * scale);
        int b = clamp255((color & 0xFF) * scale);
        return (0xFF << 24) | (r << 16) | (g << 8) | b;
    }
    private static float smoothstep(float edge0, float edge1, float x) {
        float t = clamp((x-edge0)/(edge1-edge0), 0f, 1f); return t*t*(3f-2f*t);
    }
    private static float hashNoise(int x, int y, int seed) {
        int n = x * 0x1f123bb5 ^ y * 0x5f356495 ^ seed;
        n ^= n >>> 16; n *= 0x7feb352d; n ^= n >>> 15; n *= 0x846ca68b; n ^= n >>> 16;
        return ((n & 0x00ffffff) / 8388607.5f) - 1f;
    }
    private static int clampIndex(int v, int size) { return Math.max(0, Math.min(size-1, v)); }
    private static float clamp(float v, float min, float max) { return Math.max(min, Math.min(max, v)); }
    private static int clamp255(float v) { return Math.max(0, Math.min(255, Math.round(v))); }
    private static int toSrgb(float linear) {
        int index = Math.max(0, Math.min(65535, Math.round(clamp(linear, 0f, 1f) * 65535f)));
        return SRGB_LUT[index];
    }
    private static float toSrgbFloat(float linear) {
        int index = Math.max(0, Math.min(65535, Math.round(clamp(linear, 0f, 1f) * 65535f)));
        return SRGB_FLOAT_LUT[index];
    }
    private static float[] buildSrgbToLinear256Lut() {
        float[] lut = new float[256];
        for (int i = 0; i < 256; i++) {
            float encoded = i / 255f;
            lut[i] = encoded <= .04045f ? encoded / 12.92f : (float) Math.pow((encoded + .055f) / 1.055f, 2.4);
        }
        return lut;
    }

    static float srgbByteToLinear(int channel) {
        return SRGB_TO_LINEAR_256[Math.max(0, Math.min(255, channel))];
    }

    static float srgbToLinear(float encoded) {
        return encoded <= .04045f ? encoded / 12.92f : (float) Math.pow((encoded + .055f) / 1.055f, 2.4);
    }
}
