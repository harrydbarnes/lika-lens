# Capture orientation and processing consistency

The still request freezes its camera characteristics, clockwise orientation, brain recipe,
aspect ratio, selfie mirroring, RAW policy and pre-look preview midtone reference. These
travel with the image/result pair rather than being read again after the camera callback.

## Orientation

- DNG export maps clockwise degrees to TIFF/EXIF orientation values with `CaptureOrientation.toExif`.
  Sensor mosaic samples remain in sensor order.
- JPEG fallback honours all eight EXIF transforms before grading/cropping. An explicit NORMAL
  tag means the HAL has already oriented the pixels. Only a missing tag uses the frozen
  Camera2 orientation. Exported JPEG pixels are upright and tagged NORMAL.
- RAW comparison in the viewer restores `flipHorizontal` from the photo's saved capture recipe,
  so held selfie originals use the same mirror direction as their developed JPEG.
- This affects newly captured files. Existing DNG files are not rewritten.

## Preview

On Android 13 and later, a 33-point RGB cube is generated using the export's
`RawDeveloper.renderDisplayRgb` transform. A RuntimeShader interpolates the cube on the live
camera texture. All six brains, tone controls, white balance adjustments, built-in and imported
LUTs and LUT intensity therefore use the same point colour transform as JPEG development.
Preview AWB metadata supplies the same warm-illuminant attenuation used by RAW development.
Table builds run off the UI thread, coalesce slider changes and discard obsolete results.

Android 8–12 and GPUs that reject the effect use the existing matrix approximation;
that fallback now honours built-in LUT intensity. Imported LUTs still require Android 13+
for the shared live preview.

The Camera2 preview remains an ISP-processed display image, whereas RAW development starts
with sensor data. The pre-effect preview midtone reference guides Easy-mode RAW recovery
at capture time. It is not applied a second time as exposure compensation. Recovery is
bounded by ISO, shadow signal and highlights, and disabled for manual sensor exposures.
RAW archive version 5 persists this exposure intent while retaining readers for versions 1–4.

This is a closer preview, not guaranteed pixel identity: demosaicing, lens corrections,
local RAW tone recovery, grain, halation, borders, sharpening and HDR gallery rendering
can still differ. The six authored looks are not claimed to be measured film-stock profiles.

In Video mode, `LiveLookPreview` is cleared so the viewfinder matches `MediaRecorder`'s ungraded
Camera2 stream, and `VIDEO_SHUTTER_MODE` defaults to `Auto exposure (AE)` (`CONTROL_AE_MODE_ON`)
so computational HDR tone mapping and face-weighted metering stay active. When `180° Shutter
(Auto ISO)` is explicitly enabled, `ExposureAidsAnalyzer` uses center-weighted luma metering so
bright skies do not underexpose foreground subjects.

## Noise and automatic night integration

- Global scene recovery is capped at 3x at low ISO and reduced as ISO rises; nearly black
  sensor noise is not treated as recoverable subject detail.
- Local recovery uses up to 0.85 additional gain at its maximum, with signal/ISO/exposure-intent
  and bright-highlight gating.
- Sensor highlight reconstruction smoothly lifts saturated Bayer photosites toward unclipped
  channel energy before the camera colour matrix so clipped skies and lamps never cast magenta.
  Full-resolution demosaicing uses 5×5 Hamilton-Adams edge-directed green interpolation with
  diagonal chroma weighting; `COLOR_CORRECTION_TRANSFORM` is validated before replacing the DNG
  dual-illuminant matrix.
- The filmic H&D tone curve transitions $C^1$-smoothly across `safePivot`. Each colour brain uses
  smooth angular Oklab DIR hue couplers, Beer-Lambert subtractive CMY dye density (neutral-grey
  invariant), and a paper-white-preserving highlight bell; `BLEACH BYPASS` applies ENR tonal-zone
  silver retention; `MONO / SILVER` uses chroma-aware panchromatic response and darkroom split-tone
  paper toning; built-in 3D LUTs run in linear→Oklab space with anchored black/white endpoints.
- Halation is anchored to a 240-cell reference long edge with dual-scale tight+wide scatter and
  brain-specific spectral tint (achromatic silver bloom on `MONO / SILVER`, platinum-silver on
  `BLEACH BYPASS`, red-orange anti-halation backscatter on colour film). Chroma NR uses 8-neighbor
  per-neighbor bilateral luminance weights, sharpening is edge-cored luminance-only with halo
  overshoot limiting, and grain uses Hermite interpolation with specular highlight taper anchored
  to a 3000 px reference long edge.
- JPEG fallback and video still captures crop before grading, receive capture/preview `wbGains`
  and exposure metadata, and attach smoothed ISO 21496-1 Ultra HDR gainmaps aligned to any border.
  Editor brain presets reset trim sliders to neutral baselines so brain character is applied once
  and matches the camera viewfinder.
- Warm illumination reduces added Film/Koda warmth rather than stacking a full synthetic
  tint on top of warm indoor light. The user's warmth adjustment remains available.
- Automatic night integration requires a stationary, dim scene (ISO >= 800 and shutter
  >= 25ms), flash off and automatic exposure. It trades sensor ISO for shutter time at the metered
  exposure, capped at 2 seconds. Explicit Always mode retains its long-exposure behaviour.
- Explicit Advanced tonal/color overrides (`SKIN_PROTECTION_MODE`, `SMART_VIBRANCE_MODE`,
  `SHADOW_PROFILE`, `HIGHLIGHT_RECOVERY`) are honoured even when `EASY_MODE` is enabled, while
  defaulting to brain-native / scene-adaptive (`Auto`) behaviour when unpinned.
- `COLOR_SPACE_P3` runs sRGB→Display P3 output gamut conversion in both `RawDeveloper` exports and
  `PreviewLookLut` live preview.
- Under `PHOTO_OUTPUT_JPEG_ONLY` (Option B), processed JPEGs publish to Gallery while app-private
  `.sraw` originals are retained behind a configurable storage budget (`EDITABLE_ARCHIVE_LIMIT`)
  for non-destructive brain switching and re-editing. Explicitly requested DNGs and pinned active
  `.sraw` edits are exempt from LRU cache eviction.
- Live viewfinder on Android 13+ (`LiveLookPreview`) pairs the 33³ colour-science LUT with uniform-only
  AGSL film grain and brain-specific specular halation (`SpatialParams`) so texture slider drags
  update instantaneously without rebuilding the 33³ cube.
- `NightStacker` refines global translational alignment with a coarse-to-fine tile vector field
  (8-step local search, bilinearly interpolated with even Bayer snapping for `RawAccumulator`) and
  a Tukey biweight temporal kernel so moving subjects and local hand rotation are rejected rather than
  ghosted.
- Opt-in `VIDEO_FILM_LOOK` freezes the active `PreviewLookLut` at take start and applies trilinear 33³
  LUT grading inside `VideoRotationSurface` (`highp float` GLES 2.0) alongside mirrored live preview
  during SDR takes, while automatically bypassing when 10-bit HLG10 HDR is active.
- `PhotoEditorActivity` can export any non-destructive `RawDeveloper.Look` recipe as a standard
  UTF-8 33³ Adobe `.cube` LUT (`LutManager.exportLookAsCube`).

## Validation and device checklist

Unit coverage includes the four degree-to-TIFF mappings, all eight JPEG transform mappings,
capture recipe retention, archive v4 compatibility/v5 round trips, `.sraw` cache pinning & limit
enforcement, `AppSettings` v1→v2 migration, all six preview brains, off-grid interpolation,
LUT strength, warm illuminant metadata, ISO/compensation/manual recovery, pre-look metering,
night integration, sensor highlight reconstruction, colour-matrix validation, $C^1$ filmic curve
monotonicity, photochemical per-brain signatures, 12-patch Oklab ColorChecker golden invariants &
throughput sanity, tile-based `NightStacker` alignment & ghost rejection, `LiveLookPreview.SpatialParams`,
achromatic monochrome halation, luminance-only cored sharpening, bilateral chroma NR, built-in LUT
black/white preservation, 33³ `.cube` export round-trip parity, resolution-independent neutral grain,
`ManualFocusHelper`, `CaptureFileNaming`, and `VideoRecordingCoordinator` (25 fps, HLG10 HDR,
`VIDEO_FILM_LOOK` SDR gate, `VideoRotationSurface.packLutRgbaBuffer`, 180° Auto-ISO, audio zoom,
mid-take switches).

Before releasing to users, test a real camera device:

1. Capture rear-camera DNG/JPEG pairs in portrait, reverse portrait and both landscape
   orientations. Inspect DNG TIFF Orientation and open each in Google Photos and a RAW editor.
2. Turn/move the phone and change brain settings immediately after pressing the shutter.
   Both outputs should retain the submitted shot's settings and orientation.
3. Photograph the same warm indoor scene with Film, Koda and Neutral, with grain at 0 and 22.
   Compare preview and saved SDR image for brightness and neutral surfaces. Repeat with HDR
   display and Display P3 enabled to distinguish gallery HDR brightness and wide gamut output.
4. Repeat daylight, skin, foliage and high-contrast window scenes through all six brains.
   Use a tripod and identical exposure/recipe settings, then render the same archived RAW
   through every brain to isolate the colour transform from capture differences.
5. Check imported LUT strengths 0/50/100%, toggle live preview, scrub grain/halation/sliders,
   switch lenses, background/resume the app, and confirm no stale effect or flickering ungraded
   frames. Export an editor look as `.cube` and re-import it to confirm parity.
6. Confirm a steady, normally lit scene does not activate night integration. In dim light,
   check that automatic integration reduces ISO without a brightness jump and rejects walking
   subjects without ghosting.
7. Verify Option B `Processed JPEG only` saves only JPEG to MediaStore Gallery, retains private
   `.sraw` for re-editing, enforces the storage limit without removing open edits or DNGs, and
   clears unpinned `.sraw` caches cleanly from General settings.
8. Verify Camera2 manual focus diopter range, optional 5× loupe activation (`LOUPE_ON_MF_ADJUST`
   and manual pill), 25 fps PAL / HLG10 HDR / SDR `Bake film look into SDR video` / 180° shutter
   Auto-ISO video, and ringer-mode shutter sound compliance.
9. Capture front-camera selfies with mirroring enabled and disabled; hold to compare the RAW original
   and confirm its display direction matches the processed JPEG.

## Preview and profile regression checks

The preview cube reuses the 33 linearised axis values. Compare the cube with direct sRGB evaluation after rapid changes of look and exposure. Scrub temperature, release and check the final frame against a reopened copy. For RAW without a capture colour transform, check D50, D65 and D75 profiles in both orders. Equal nominal temperatures select the first profile to avoid division by zero.

## Motion and colour update

Easy-mode stills use 64×48 preview changes in dim light. Unknown or stale scene motion blocks Auto night integration. Scattered noise can veto stacking without requesting a fast shutter. Rear RAW motion overrides target 16.7, 8 and 4 ms with ISO ceilings of 1200, 2000 and 4000 respectively. The fastest tier requires two consecutive strong changes. These ceilings apply only to motion overrides. Check a dim static wall, sudden lighting change, a child starting to move and sustained running. Confirm a quiet pair immediately drops the shutter override while a second quiet pair is needed to permit stacking. A quiet handheld scene can use two frames and a stationary Auto RAW stack uses three metered frames on manual-sensor devices. Always retains its deliberate long exposures. Check AE lock, flash, unsupported sensors and manual controls separately. The first DNG remains a single reference exposure.

New v6 archives add two calibrated XYZ-to-sensor profiles. Readers accept v1–5 and use relative AWB correction when input profiles are missing. Auto preserves the captured gains. Manual temperature estimates a Planckian white and interpolates available input profiles in reciprocal Kelvin. Tint is a luminance-normalised linear adjustment after the scene cache. Legacy recipes default to zero tint. Existing files stay untouched, re-rendering uses the current engine and can differ.

RAW grading uses float LUT samples and display-encoded RGB10 in one int through spatial operations. Dither once before ARGB8 output. SceneLight retains bounded, horizontally pooled scene peaks before local adjustment. It drives the two scatter radii and a capped HDR/SDR gain estimate. This is a rendering choice, not a measured HDR master. Spatial blending remains display-referred. The six looks are artistic interpretations, not measured emulsion profiles.

Device validation: compare static and moving subjects with a backlit window, moving pet in dim light, coloured LEDs and stage flicker. Check shutter lag, brightness, banding, double edges, skin and small light sources. Record memory and render time on the same originals before/after. Check P3 colour and HDR gainmap on saved and reopened images with and without borders. Verify manual Kelvin and Tint across preview, saved copies and reopened edits.

### Koda daylight check

In Easy Mode at box speed, compare a shaded subject against a broad bright sky with the same subject against trees. Koda softens RAW shadow contrast and restores full local recovery as bright coverage increases. A small stage light should leave the low-key recovery setting intact. Both preview and capture favour golden midtones with less blue in open shadows. Check neutral whites, warm indoor skin and dark fabric. The unit test compares identical inputs to the two grades. Measure actual preview agreement separately with a paired viewfinder screenshot and saved image on device.

### Easy RAW preview reference (archive v7)

Use the same pre-look TextureView sample for centre-weighted midtones, unweighted 30th/95th percentiles and moderate warm-tone luminance and blue/green ratio. The archive adds a presence flag and four optional floats. Earlier archives retain the original metering path. No preview pixels or face coordinates are stored. Colour matching uses a hue range, so it can also affect fabric or wood. It does not identify people.

- Capture a shaded subject by a bright window in each look. Compare matching crops with a colour-managed screenshot, allowing for movement. Check forehead highlights, dark clothing and neutral whites.
- Repeat with tungsten, a dim room, isolated LEDs and deliberate negative EV. Check for noisy black lift, halos and colour shifts. Confirm manual exposure bypasses reference fitting and manual WB/tint bypass the colour adjustment.
- Compare capture, cached editor and full-size copy. Reopen v6 and v7 originals. Test both stacked and single RAW, flash, rotated crops, P3 and HDR. Validate on device before claiming preview agreement.


### Easy motion and indoor noise

Compare slow head turns, walking, running and still scenes at the same illumination. Check EXIF exposure and ISO, shutter lag, next-shot readiness, LED banding, fine texture and double edges. Rear Auto flash may adapt only with a recent converged auto-flash reading. Verify flash-required, searching, screen flash, torch, AE lock and manual exposures. With auto night integration and a steady phone, compare noisy two-frame shots against a single frame. Fast motion should stay single. Check that the first RAW frame supplies moving edges and shaded detail survives cleanup.

### Koda sunset and indoor portrait

Check a pink sky over a dark garden. Compare the red channel and cloud texture, roof detail and grass above black. Check a shaded portrait with a ceiling bulb and fairy lights. Look for continuous gradients around the bulb as the framing moves, peach skin, separated red decorations and a clean black point. Repeat with skin protection disabled, high ISO and an isolated stage light. Check all looks for abrupt changes where interpolated gain crosses unity. Use paired images from the same build and retain the Lika RAW archive for replay. A separate camera's DNG cannot reproduce the Lika exposure.

For Koda Easy Mode, compare rosy cheeks and forehead in mixed café lighting against white clothing. Check the change with skin protection on and off in both preview and saved output. Check pink skies and saturated red fabric separately. This is a colour-range adjustment and can affect similarly coloured objects.

Check Koda Easy Mode under warm lamps with automatic white balance. Compare skin and pale walls with a red ribbon, foliage and small lights. Verify peach tones retain warmth and manual Kelvin and tint bypass the amber correction.

### Dim front camera regression

Compare Easy Mode JPEG + DNG with flash off and with screen flash under a warm lamp. Check still faces, small movements and a quick turn. With preview post-RAW boost above 100%, automatic selfies should retain camera AE. Otherwise check motion overrides stay within ISO 1600 (active) or 2400 (fast). Compare shadow colour speckles, hair detail and motion blur. Confirm screen brightness restores after capture and interruption. Repeat with manual settings and colour NR disabled.

### Dim foreground with bright fixtures

In Easy Mode, compare a shaded subject against the finder with a lamp and window in frame. Check the face and wall separately from the bulb. Verify a dark preview stays dark, black remains black, lamps retain their colour and the direct and cached RAW paths agree. Repeat with negative EV, manual exposure and a high ISO to check noise. The extra luminance lift requires a captured preview and a substantial mismatch after scene gain.
