package com.scope.camera;

import android.graphics.Rect;
import android.media.AudioManager;
import android.util.Log;
import android.util.Range;

import java.util.List;
import java.util.Locale;

/**
 * CameraExposureHelper encapsulates exposure calculations, shutter speed conversions,
 * ISO parsing, zoom interpolation, and sensor crop mathematics.
 *
 * Extracted from MainActivity to modularize camera state management and enable
 * comprehensive unit testing with deterministic inputs.
 */
public final class CameraExposureHelper {
    private static final String TAG = "CameraExposureHelper";

    public static final float MIN_ZOOM = 0.5f;
    public static final float MAX_ZOOM = 5.0f;
    public static final float WIDE_ZOOM_THRESHOLD = 0.98f;
    public static final int ZOOM_SEEKBAR_MAX = 1000;

    private CameraExposureHelper() {}

    /**
     * Converts a shutter speed string (e.g. "1/120 sec", "1/60", "1/1000") to nanoseconds.
     */
    public static long shutterNanoseconds(String value) {
        if (value == null) return 8_333_333L; // default 1/120s
        String clean = value.replace("sec", "").replace("s", "").trim();
        if (clean.startsWith("1/")) {
            try {
                double denominator = Double.parseDouble(clean.substring(2).trim());
                if (denominator > 0) {
                    return Math.round(1_000_000_000.0 / denominator);
                }
            } catch (NumberFormatException e) {
                Log.w(TAG, "Failed to parse shutter speed denominator: " + clean, e);
            }
        }
        if (value.startsWith("1/30")) return 33_333_333L;
        if (value.startsWith("1/60")) return 16_666_667L;
        if (value.startsWith("1/120")) return 8_333_333L;
        if (value.startsWith("1/240")) return 4_166_667L;
        if (value.startsWith("1/500")) return 2_000_000L;
        if (value.startsWith("1/1000")) return 1_000_000L;
        return 8_333_333L;
    }

    /**
     * Formats sensor exposure time in nanoseconds to a clean shutter speed display string.
     */
    public static String formatShutter(long nanoseconds) {
        if (nanoseconds <= 0) return "AUTO";
        double seconds = nanoseconds / 1_000_000_000.0;
        if (seconds >= 0.5) {
            return String.format(Locale.US, "%.1fs", seconds);
        }
        long denominator = Math.round(1.0 / seconds);
        return "1/" + denominator;
    }

    /**
     * Parses an ISO string (e.g. "ISO 100", "ISO 6400", "400") to integer sensitivity.
     */
    public static int parseIso(String value) {
        if (value == null) return 100;
        try {
            return Integer.parseInt(value.replace("ISO", "").trim());
        } catch (NumberFormatException ignored) {
            return 100;
        }
    }

    /**
     * Clamps exposure time within hardware sensor limits.
     */
    public static long clampExposureTime(long requestedNs, Range<Long> hardwareRange) {
        if (hardwareRange == null) return requestedNs;
        return Math.max(hardwareRange.getLower(), Math.min(hardwareRange.getUpper(), requestedNs));
    }

    /**
     * Clamps sensitivity (ISO) within hardware sensor limits.
     */
    public static int clampSensitivity(int requestedIso, Range<Integer> hardwareRange) {
        if (hardwareRange == null) return requestedIso;
        return Math.max(hardwareRange.getLower(), Math.min(hardwareRange.getUpper(), requestedIso));
    }

    /**
     * Calculates AE compensation step index from a target EV offset and step size.
     */
    public static int calculateAeCompensationIndex(float targetEv, float stepSize, Range<Integer> aeRange) {
        if (stepSize <= 0f) return 0;
        int index = Math.round(targetEv / stepSize);
        if (aeRange != null) {
            index = Math.max(aeRange.getLower(), Math.min(aeRange.getUpper(), index));
        }
        return index;
    }

    /**
     * Calculates EV offset from AE compensation index and step size.
     */
    public static float calculateEvFromIndex(int index, float stepSize) {
        return index * stepSize;
    }

    /**
     * Maps zoom factor (0.5x to 5.0x) to SeekBar integer progress (0 to 1000) using log curve.
     */
    public static int zoomProgressFor(float zoom) {
        float z = Math.max(MIN_ZOOM, Math.min(MAX_ZOOM, zoom));
        float minLog = (float) Math.log(MIN_ZOOM);
        float maxLog = (float) Math.log(MAX_ZOOM);
        float curLog = (float) Math.log(z);
        float ratio = (curLog - minLog) / (maxLog - minLog);
        return Math.round(ratio * ZOOM_SEEKBAR_MAX);
    }

    /**
     * Maps SeekBar integer progress (0 to 1000) to zoom factor (0.5x to 5.0x) using exponential curve.
     */
    public static float zoomForProgress(int progress) {
        float p = Math.max(0, Math.min(ZOOM_SEEKBAR_MAX, progress));
        float ratio = p / (float) ZOOM_SEEKBAR_MAX;
        float minLog = (float) Math.log(MIN_ZOOM);
        float maxLog = (float) Math.log(MAX_ZOOM);
        float curLog = minLog + ratio * (maxLog - minLog);
        return (float) Math.exp(curLog);
    }

    private static Rect makeRect(int left, int top, int right, int bottom) {
        Rect r = new Rect();
        r.left = left;
        r.top = top;
        r.right = right;
        r.bottom = bottom;
        return r;
    }

    /**
     * Computes the digital crop rectangle for optical/digital zoom centered on active sensor array.
     */
    public static Rect computeCropRect(Rect activeArray, float zoomFactor) {
        if (activeArray == null) return new Rect();
        if (zoomFactor <= 1.0f) return makeRect(activeArray.left, activeArray.top, activeArray.right, activeArray.bottom);

        int activeW = activeArray.right - activeArray.left;
        int activeH = activeArray.bottom - activeArray.top;
        int cropWidth = Math.round(activeW / zoomFactor);
        int cropHeight = Math.round(activeH / zoomFactor);
        int cropLeft = activeArray.left + (activeW - cropWidth) / 2;
        int cropTop = activeArray.top + (activeH - cropHeight) / 2;

        return makeRect(cropLeft, cropTop, cropLeft + cropWidth, cropTop + cropHeight);
    }

    /**
     * Computes a bounded metering rectangle within the current crop region for touch-to-focus/AE.
     * Takes into account sensor rotation, digital zoom crop region, and front camera mirroring.
     *
     * @param cropRegion The active sensor crop region (or sensor active array if uncropped).
     * @param nx Normalized touch X within the framing rectangle [0.0 .. 1.0].
     * @param ny Normalized touch Y within the framing rectangle [0.0 .. 1.0].
     * @param isFrontCamera True if front-facing camera with preview mirror.
     * @param boxFraction Fraction of crop dimension for the metering box (e.g. 0.10f for 10%).
     * @return Bounded Rect inside cropRegion in sensor coordinates.
     */
    public static Rect computeMeteringRect(Rect cropRegion, float nx, float ny, boolean isFrontCamera, float boxFraction) {
        if (cropRegion == null) return new Rect();
        float clampedNx = Math.max(0f, Math.min(1f, nx));
        float clampedNy = Math.max(0f, Math.min(1f, ny));

        int w = cropRegion.right - cropRegion.left;
        int h = cropRegion.bottom - cropRegion.top;
        if (w <= 0 || h <= 0) return makeRect(cropRegion.left, cropRegion.top, cropRegion.right, cropRegion.bottom);

        // Android camera sensor coordinates:
        // In default portrait orientation, camera sensor is oriented 90 degrees clockwise (rear).
        // Tap Y corresponds to sensor X, and tap (1 - X) corresponds to sensor Y.
        // For front-facing cameras (which are horizontally mirrored for the user preview),
        // horizontal touch coordinate is mirrored: tap X corresponds to sensor Y.
        int sensorX = cropRegion.left + Math.round(clampedNy * w);
        int sensorY = cropRegion.top + Math.round((isFrontCamera ? clampedNx : (1.0f - clampedNx)) * h);

        float fraction = boxFraction > 0f ? boxFraction : 0.10f;
        int boxW = Math.max(1, Math.min(w, Math.max(50, Math.round(w * fraction))));
        int boxH = Math.max(1, Math.min(h, Math.max(50, Math.round(h * fraction))));

        int left = Math.max(cropRegion.left, Math.min(cropRegion.right - boxW, sensorX - boxW / 2));
        int top = Math.max(cropRegion.top, Math.min(cropRegion.bottom - boxH, sensorY - boxH / 2));
        int right = Math.min(cropRegion.right, left + boxW);
        int bottom = Math.min(cropRegion.bottom, top + boxH);

        return makeRect(left, top, right, bottom);
    }
    static final int NIGHT_STACK_FRAME_COUNT = 4;
    static final long MAX_NIGHT_STACK_FRAME_NS = 1_000_000_000L;

    /** Automatic long integration is only for stable, genuinely dim scenes, never manual exposure. */
    static boolean shouldUseNightIntegration(String setting, boolean stationary, boolean manual,
                                             long exposureNs, int iso) {
        if (manual || setting == null || setting.startsWith("Off")) return false;
        if (setting.startsWith("Always")) return true;
        return stationary && iso >= 800 && exposureNs >= 25_000_000L;
    }

    /** Flash-aware check shared by capture and viewfinder status indicator. */
    static boolean shouldUseNightIntegration(String setting, boolean stationary, boolean manual,
                                             long exposureNs, int iso, String flashMode) {
        if (flashMode != null && !"Off".equals(flashMode)) return false;
        return shouldUseNightIntegration(setting, stationary, manual, exposureNs, iso);
    }

    /**
     * Computes per-frame exposure (ns), sensitivity (ISO), and burst frame count for multi-frame
     * night stacking, trading ISO upward only when preserving metered brightness would exceed 1s/frame.
     */
    static long[] computeNightStackParameters(String setting, long meteredNs, int meteredIso,
                                              long minExpNs, long maxExpNs, int minIso, int maxIso) {
        int lowIso = Math.min(minIso, maxIso);
        int highIso = Math.max(minIso, maxIso);
        long lowExp = Math.min(minExpNs, maxExpNs);
        long highExp = Math.max(minExpNs, maxExpNs);
        int baseIso = Math.max(lowIso, Math.min(highIso, 200));

        if (setting != null && setting.startsWith("Always") && (meteredNs <= 0L || meteredIso <= 0)) {
            long exp = Math.max(lowExp, Math.min(highExp, MAX_NIGHT_STACK_FRAME_NS));
            return new long[]{exp, baseIso, NIGHT_STACK_FRAME_COUNT};
        }

        if (meteredNs <= 0L || meteredIso <= 0) {
            long exp = Math.max(lowExp, Math.min(highExp, MAX_NIGHT_STACK_FRAME_NS));
            return new long[]{exp, baseIso, NIGHT_STACK_FRAME_COUNT};
        }

        double equivalentNs = meteredNs * (meteredIso / (double) baseIso);
        long frameExpCap = Math.min(highExp, MAX_NIGHT_STACK_FRAME_NS);
        int targetIso = baseIso;
        long targetExp;
        if (equivalentNs > frameExpCap && frameExpCap > 0L) {
            long scaledIso = Math.round(baseIso * (equivalentNs / (double) frameExpCap));
            targetIso = (int) Math.max(lowIso, Math.min(highIso, scaledIso));
            targetExp = Math.max(lowExp, frameExpCap);
        } else {
            targetExp = Math.max(lowExp, Math.min(highExp, Math.round(equivalentNs)));
        }
        return new long[]{targetExp, targetIso, NIGHT_STACK_FRAME_COUNT};
    }

    static long matchedNightExposure(long meteredNs, int meteredIso, int targetIso, long maxNs) {
        if (meteredNs <= 0 || meteredIso <= 0 || targetIso <= 0) return 0L;
        double equivalent = meteredNs * (meteredIso / (double) targetIso);
        return (long) Math.min(Math.min(maxNs, 2_000_000_000L), equivalent);
    }

    /**
     * Returns true when a RAW-capable camera must drop its logical RAW_SENSOR stream and switch
     * to a JPEG capture session so CONTROL_ZOOM_RATIO below 1.0x can switch to a wider sensor.
     */
    static boolean shouldUseJpegForWideZoom(boolean rawSupported, float targetZoom) {
        return rawSupported && targetZoom < WIDE_ZOOM_THRESHOLD;
    }

    /**
     * Normalizes SeekBar rounding just below 1.0x when returning to a RAW session so the HAL
     * does not receive CONTROL_ZOOM_RATIO slightly below 1.0f with a logical RAW stream attached.
     */
    static float resolveZoomForSessionMode(float requestedZoom, boolean jpegWideMode) {
        if (!jpegWideMode && requestedZoom >= WIDE_ZOOM_THRESHOLD && requestedZoom < 1.0f) {
            return 1.0f;
        }
        return requestedZoom;
    }

    /**
     * Returns true when staying on the same camera ID still requires recreating the capture session
     * because the stream mode changed between logical RAW and wide-angle JPEG.
     */
    static boolean needsPreviewSessionReconfig(String currentCameraId, String targetCameraId,
            boolean currentForceJpegWide, boolean targetForceJpegWide) {
        return currentCameraId != null
                && currentCameraId.equals(targetCameraId)
                && currentForceJpegWide != targetForceJpegWide;
    }

    /**
     * Evaluates whether the active camera supports the requested zoom factor natively.
     */
    static boolean canZoomOnCamera(boolean hasCharacteristics, Float minZoomRatio, Float maxZoomRatio,
            boolean isMainCamera, float factor) {
        if (!hasCharacteristics) return false;
        if (minZoomRatio != null && maxZoomRatio != null) {
            if (factor >= 1.0f) {
                return factor <= maxZoomRatio + 0.05f;
            }
            return minZoomRatio < WIDE_ZOOM_THRESHOLD;
        }
        return factor >= 1.0f && isMainCamera;
    }

    /**
     * Resolves a clamped wide-angle zoom ratio when CONTROL_ZOOM_RATIO_RANGE extends below 1.0x,
     * or -1f when wide optical zoom is unsupported.
     */
    static float resolveWideZoomRatio(Float minZoomRatio, Float maxZoomRatio, float factor) {
        if (minZoomRatio == null || maxZoomRatio == null
                || minZoomRatio >= WIDE_ZOOM_THRESHOLD || maxZoomRatio < 1.0f) {
            return -1f;
        }
        return Math.max(factor, minZoomRatio);
    }

    static final float WIDE_PRESET_MAX_ZOOM = 0.95f;

    static final class WidePreset {
        final boolean available;
        final float zoom;
        final String label;

        WidePreset(boolean available, float zoom, String label) {
            this.available = available;
            this.zoom = zoom;
            this.label = label;
        }
    }

    static String formatZoomLabel(float factor, boolean withSuffix) {
        float safe = (Float.isFinite(factor) && factor > 0f) ? factor : 1f;
        int tenths = Math.round(safe * 10f);
        if (tenths >= 10 && tenths % 10 == 0) {
            return (tenths / 10) + (withSuffix ? "x" : "");
        }
        String num = String.format(Locale.US, "%.1f", tenths / 10f);
        if (tenths < 10 && num.startsWith("0.")) {
            num = num.substring(1);
        }
        return withSuffix ? (num + "x") : num;
    }

    static WidePreset resolveWidePreset(boolean isFront, Float minZoomRatio, boolean backHasUltraWide) {
        if (minZoomRatio != null && Float.isFinite(minZoomRatio) && minZoomRatio < WIDE_PRESET_MAX_ZOOM) {
            float clamped = Math.max(MIN_ZOOM, minZoomRatio);
            return new WidePreset(true, clamped, formatZoomLabel(clamped, false));
        }
        if (isFront) {
            return new WidePreset(false, MIN_ZOOM, ".5");
        }
        return new WidePreset(backHasUltraWide, MIN_ZOOM, ".5");
    }

    /**
     * Returns a zoom target to animate smoothly in the current session before reconfiguring
     * streams across RAW/wide-JPEG mode boundaries, or -1f to reconfigure immediately.
     */
    static float preReconfigAnimationTarget(boolean currentForceJpegWide, boolean targetForceJpegWide,
            float currentZoom, float targetZoom) {
        if (currentForceJpegWide == targetForceJpegWide) return -1f;
        if (currentForceJpegWide) {
            return targetZoom;
        }
        return currentZoom > 1.05f ? 1.0f : -1f;
    }

    /**
     * Shutter sound plays only when platform mandates it (e.g. regional MediaActionSound law)
     * or when the user enabled shutter sound AND the device ringer mode is normal (not silent/vibrate).
     */
    static boolean shouldPlayShutterSound(boolean userEnabled, int ringerMode, boolean platformMandatory) {
        if (platformMandatory) return true;
        return userEnabled && ringerMode == AudioManager.RINGER_MODE_NORMAL;
    }

    static boolean isShutterNanosecondsSupported(long ns, Long minNs, Long maxNs) {
        if (minNs == null || maxNs == null) return true;
        long lo = Math.min(minNs, maxNs);
        long hi = Math.max(minNs, maxNs);
        return ns >= lo && ns <= hi;
    }

    static boolean isIsoSupported(int iso, Integer minIso, Integer maxIso) {
        if (minIso == null || maxIso == null) return true;
        int lo = Math.min(minIso, maxIso);
        int hi = Math.max(minIso, maxIso);
        return iso >= lo && iso <= hi;
    }

    static final class LensCandidate {
        final String id;
        final boolean isBack;
        final boolean hasRaw;
        final long maxArea;
        final float focalLength;
        final Float minZoomRatio;
        final Float maxZoomRatio;

        LensCandidate(String id, boolean isBack, boolean hasRaw, long maxArea, float focalLength,
                      Float minZoomRatio, Float maxZoomRatio) {
            this.id = id;
            this.isBack = isBack;
            this.hasRaw = hasRaw;
            this.maxArea = maxArea;
            this.focalLength = focalLength > 0f ? focalLength : 1f;
            this.minZoomRatio = minZoomRatio;
            this.maxZoomRatio = maxZoomRatio;
        }
    }

    static final class StartupLensChoice {
        final String mainCameraId;
        final float primaryFocalLength;
        final String activeCameraId;
        final float initialZoom;
        final float physicalFocalFactor;
        final boolean forceJpegForWide;

        StartupLensChoice(String mainCameraId, float primaryFocalLength, String activeCameraId,
                          float initialZoom, float physicalFocalFactor, boolean forceJpegForWide) {
            this.mainCameraId = mainCameraId;
            this.primaryFocalLength = primaryFocalLength;
            this.activeCameraId = activeCameraId;
            this.initialZoom = initialZoom;
            this.physicalFocalFactor = physicalFocalFactor;
            this.forceJpegForWide = forceJpegForWide;
        }
    }

    static LensCandidate selectPrimaryBackCamera(List<LensCandidate> candidates) {
        if (candidates == null || candidates.isEmpty()) return null;
        LensCandidate best = null;
        for (LensCandidate c : candidates) {
            if (c == null || !c.isBack) continue;
            if (best == null) {
                best = c;
                continue;
            }
            if ((c.hasRaw && !best.hasRaw) || (c.hasRaw == best.hasRaw && c.maxArea > best.maxArea)) {
                best = c;
            }
        }
        if (best == null) {
            for (LensCandidate c : candidates) {
                if (c != null) {
                    best = c;
                    break;
                }
            }
        }
        return best;
    }

    static final class FacingLensState {
        final String cameraId;
        final float requestedZoom;
        final float physicalFocalFactor;
        final boolean forceJpegForWide;

        FacingLensState(String cameraId, float requestedZoom, float physicalFocalFactor, boolean forceJpegForWide) {
            this.cameraId = cameraId;
            this.requestedZoom = (Float.isFinite(requestedZoom) && requestedZoom > 0f) ? requestedZoom : 1f;
            this.physicalFocalFactor = (Float.isFinite(physicalFocalFactor) && physicalFocalFactor > 0f)
                    ? physicalFocalFactor : 1f;
            this.forceJpegForWide = forceJpegForWide;
        }
    }

    /** Remembers the last active lens and zoom separately for rear and front cameras. */
    static final class FacingLensMemory {
        private FacingLensState back;
        private FacingLensState front;

        void remember(boolean isFront, String cameraId, float requestedZoom,
                      float physicalFocalFactor, boolean forceJpegForWide) {
            if (cameraId == null || cameraId.isEmpty()) return;
            FacingLensState state = new FacingLensState(
                    cameraId, requestedZoom, physicalFocalFactor, forceJpegForWide);
            if (isFront) {
                front = state;
            } else {
                back = state;
            }
        }

        FacingLensState recall(boolean targetIsFront, String fallbackCameraId,
                               java.util.Set<String> validIdsForFacing) {
            FacingLensState saved = targetIsFront ? front : back;
            if (saved != null && saved.cameraId != null
                    && (validIdsForFacing == null || validIdsForFacing.contains(saved.cameraId))) {
                return saved;
            }
            return new FacingLensState(fallbackCameraId, 1f, 1f, false);
        }
    }

    static StartupLensChoice resolveStartupLens(List<LensCandidate> candidates, String defaultLens, String lastCameraId) {
        LensCandidate primary = selectPrimaryBackCamera(candidates);
        if (primary == null) {
            return new StartupLensChoice(null, 1f, null, 1f, 1f, false);
        }
        float primaryFocal = primary.focalLength;

        if ("Last used".equals(defaultLens) && lastCameraId != null) {
            for (LensCandidate c : candidates) {
                if (c != null && lastCameraId.equals(c.id)) {
                    float factor = 1f;
                    if (c.isBack && !c.id.equals(primary.id)) {
                        factor = c.focalLength / primaryFocal;
                    }
                    return new StartupLensChoice(primary.id, primaryFocal, c.id, Math.max(0.5f, factor), factor, false);
                }
            }
        }

        if (defaultLens != null && defaultLens.contains("Ultra-wide")) {
            float logicalWide = resolveWideZoomRatio(primary.minZoomRatio, primary.maxZoomRatio, 0.5f);
            if (logicalWide > 0f) {
                return new StartupLensChoice(primary.id, primaryFocal, primary.id,
                        logicalWide, 1f, shouldUseJpegForWideZoom(primary.hasRaw, logicalWide));
            }
            LensCandidate bestWide = null;
            float bestScore = Float.MAX_VALUE;
            for (LensCandidate c : candidates) {
                if (c == null || !c.isBack) continue;
                float physical = c.focalLength / primaryFocal;
                if (physical >= 0.95f) continue;
                float score = Math.abs((float) Math.log(physical / 0.5f));
                boolean betterRaw = c.hasRaw && (bestWide == null || !bestWide.hasRaw);
                boolean sameRaw = bestWide != null && c.hasRaw == bestWide.hasRaw;
                if (bestWide == null || betterRaw || (sameRaw && score < bestScore)) {
                    bestWide = c;
                    bestScore = score;
                }
            }
            if (bestWide != null) {
                float factor = bestWide.focalLength / primaryFocal;
                return new StartupLensChoice(primary.id, primaryFocal, bestWide.id,
                        Math.max(0.5f, factor), factor, false);
            }
        }

        if (defaultLens != null && defaultLens.contains("Telephoto")) {
            LensCandidate bestTele = null;
            float bestScore = Float.MAX_VALUE;
            for (LensCandidate c : candidates) {
                if (c == null || !c.isBack || c.id.equals(primary.id)) continue;
                float physical = c.focalLength / primaryFocal;
                if (physical < 1.7f) continue;
                float score = Math.abs((float) Math.log(physical / 2.0f));
                boolean betterRaw = c.hasRaw && (bestTele == null || !bestTele.hasRaw);
                boolean sameRaw = bestTele != null && c.hasRaw == bestTele.hasRaw;
                if (bestTele == null || betterRaw || (sameRaw && score < bestScore)) {
                    bestTele = c;
                    bestScore = score;
                }
            }
            if (bestTele != null) {
                float factor = bestTele.focalLength / primaryFocal;
                return new StartupLensChoice(primary.id, primaryFocal, bestTele.id, factor, factor, false);
            }
            if (primary.maxZoomRatio != null && primary.maxZoomRatio >= 2.0f) {
                return new StartupLensChoice(primary.id, primaryFocal, primary.id, 2.0f, 1f, false);
            }
        }

        return new StartupLensChoice(primary.id, primaryFocal, primary.id, 1f, 1f, false);
    }

    /**
     * Selects the longest physical rear lens not exceeding requested factor.
     * Never excludes non-RAW physical lenses; prefers RAW only as a tie-breaker at equivalent focal length.
     */
    static LensCandidate selectContinuousPhysicalLens(List<LensCandidate> candidates, LensCandidate primary, float factor) {
        if (primary == null) return null;
        LensCandidate best = primary;
        float bestPhysical = 1f;
        if (candidates != null) {
            for (LensCandidate c : candidates) {
                if (c == null || !c.isBack) continue;
                float physical = c.focalLength / primary.focalLength;
                if (physical > factor + 0.001f) continue;
                if (physical > bestPhysical + 0.05f
                        || (Math.abs(physical - bestPhysical) <= 0.05f && c.hasRaw && !best.hasRaw)) {
                    best = c;
                    bestPhysical = physical;
                }
            }
        }
        return best;
    }

    /**
     * Resolves the initial zoom applied when creating the reconfigured preview session.
     * For discrete taps into wide mode, starts at >= 1.0x so the FOV matches the previous RAW
     * session before smoothly gliding down to the wide target inside the new JPEG session.
     */
    static float sessionInitialZoomForReconfig(boolean targetForceJpegWide, float currentZoom,
            float targetZoom, boolean interactiveGesture) {
        if (!interactiveGesture && targetForceJpegWide && targetZoom < WIDE_ZOOM_THRESHOLD) {
            return Math.max(1.0f, currentZoom);
        }
        return targetZoom;
    }

    /**
     * Returns the final wide zoom target to glide toward once the reconfigured JPEG session is
     * active, or -1f when no post-configuration animation is needed.
     */
    static float postReconfigZoomTarget(boolean targetForceJpegWide, float sessionStartZoom,
            float targetZoom, boolean interactiveGesture) {
        if (!interactiveGesture && targetForceJpegWide
                && sessionStartZoom >= 1.0f && targetZoom < WIDE_ZOOM_THRESHOLD) {
            return targetZoom;
        }
        return -1f;
    }

    /**
     * Interpolates between two positive zoom ratios in logarithmic space so perceived
     * magnification / FOV changes at a constant optical rate across the transition.
     */
    static float interpolateZoom(float startZoom, float targetZoom, float fraction) {
        float t = Math.max(0f, Math.min(1f, fraction));
        if (startZoom <= 0f || targetZoom <= 0f) {
            return startZoom + (targetZoom - startZoom) * t;
        }
        if (t <= 0f) return startZoom;
        if (t >= 1f) return targetZoom;
        return (float) (startZoom * Math.pow(targetZoom / startZoom, t));
    }

    /**
     * Computes the GPU TextureView scale factor needed to match the previous FOV across a
     * wide/main session reconfiguration (e.g. 1.0x -> 0.5x starts the 0.5x feed at 2.0x scale
     * and eases to 1.0x; 0.5x -> 1.0x eases the 0.5x feed from 1.0x to 2.0x before switching).
     */
    static float wideBridgeScale(float fromZoom, float toZoom) {
        if (fromZoom <= 0f || toZoom <= 0f) return 1.0f;
        float ratio = Math.max(fromZoom, toZoom) / Math.min(fromZoom, toZoom);
        return Math.max(1.0f, Math.min(2.5f, ratio));
    }

    /**
     * Determines whether a SurfaceTexture frame timestamp belongs to the newly configured
     * capture session rather than a buffered frame from the previous session.
     */
    static boolean isNewSessionSurfaceFrame(boolean newSessionStarted, long surfaceTimestampNs,
            long expectedFirstFrameTimestampNs, long preReconfigSurfaceTimestampNs) {
        if (!newSessionStarted) return false;
        if (expectedFirstFrameTimestampNs > 0L) {
            if (surfaceTimestampNs >= expectedFirstFrameTimestampNs) {
                return true;
            }
            // Fallback when SurfaceTexture and SENSOR_TIMESTAMP use different clock domains (>10s apart).
            return Math.abs(surfaceTimestampNs - expectedFirstFrameTimestampNs) > 10_000_000_000L
                    && surfaceTimestampNs != preReconfigSurfaceTimestampNs;
        }
        return surfaceTimestampNs != preReconfigSurfaceTimestampNs;
    }

}
