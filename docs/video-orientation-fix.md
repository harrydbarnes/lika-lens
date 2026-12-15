## Continuous recording update

The previous device results below apply to the segmented implementation only. New takes use one recorder and file. The SDR renderer retains the last encoded picture through the camera gap by advancing the next frame timestamp. HLG stays direct and requires compatible orientation. Concurrent camera access is not assumed.

On device, record continuous counted speech through ten rear/selfie switches in both orientations. Inspect decoded AAC for missing syllables and timestamps, look for black frames, and measure picture hold and lip sync before and after each switch. Repeat while paused, muted, locked, and interrupted. Verify cancellation and forced switch failure preserve the take. Compare 1080p and 4K, 25/30/60 fps, H.264 and HEVC, HLG constraints, all six SDR looks, mixed lighting, focus tracking and a sustained warm-device run. Check the selected bitrate, actual resolution, free space cut-off and thermal fallback.

# Camera-switch video orientation

The take keeps one playback rotation matrix, taken from the camera at recording start. Rear and front sensors can have opposite mounts (90° and 270° on the tested Pixel 11 Pro). Assigning the same MP4 orientation hint to every segment does not change their encoded pixels, so the switched camera could play upside down.

When a segment needs a different rotation, `VideoRotationSurface` inserts a recordable EGL surface between Camera2 and MediaRecorder. It retains the SurfaceTexture's valid crop, removes preview-specific producer rotation/mirroring, and rotates the pixels into the original take's coordinates before encoding. Segments with matching rotation retain the direct recording surface. The preview is independent, and selfie recordings retain the existing non-mirrored output.

Quarter-turn corrections fit the frame without stretching. Camera sessions, `VideoRotationSurface` draining/closing, `MediaRecorder.stop()`, and `CameraDevice.close()` run off the UI thread on `cameraHandler` synchronized via `videoPipelineLock`, handing off to the target camera cleanly in `onClosed` (with a 500 ms fallback) while skipping still `ImageReader` allocation and reusing cached HEVC Main10 / audio-capability probes. An initialization/render failure reports the error and retains footage already recorded instead of silently producing incorrectly oriented pixels.

## Opening preview checks

- Open an existing selfie and rear video containing visible text and motion. Confirm the camera thumbnail and expansion show the first video frame, and that playback starts only after the expansion.
- Repeat after creating a new video, with a slow load, and after backgrounding during the transition. Confirm an unavailable first frame does not animate a different item.

## Verification

- `assembleDebug` and `testDebugUnitTest`: passed, 81 tests, zero failures/errors.
- Regression tests cover both opposite-sensor switch directions, matching orientations, clockwise quarter turns, half-turn vertex mapping, producer-transform removal, and crop preservation.
- Reproduced the original upside-down selfie in a saved MP4 on Pixel 11 Pro.
- Recorded and decoded finalized rear → selfie → rear and selfie → rear → selfie takes. Selfie frames are upright; return switches complete. Video and stereo AAC tracks decode at native timestamp precision without errors.
- Live configuration: portrait, H.264, 1080p, 24 fps. Other devices, codecs, HDR and frame rates were not live-tested.
- QA videos are local-only and excluded from Git. Only videos created by this QA run were removed from the phone; pre-existing recordings were preserved.

References: [MediaRecorder orientation hints](https://developer.android.com/reference/android/media/MediaRecorder#setOrientationHint(int)), [SurfaceTexture transforms](https://developer.android.com/reference/android/graphics/SurfaceTexture#getTransformMatrix(float[])).

### Regression after phone sleep

Record a short spoken clip after the phone has slept, including rear to front and back. Inspect both stream start times as well as duration with ffprobe. A previous clip had 3.59 seconds of video starting at 6738.9893 seconds against audio at zero. Check that both tracks begin close together, that seeking and playback work from zero, and that lips stay in sync. Repeat without switching and with pause/resume.
