# Workflow ownership and state transitions

This change builds on the capture/preview branch. Existing CameraLifecycleState,
StillCaptureState, VideoStateMachine, comparison/gesture states and encoder states remain
in use. Orthogonal jobs own their own state, so rendering a previous photo does not block
the camera from taking another photo.

## Changes by workflow

| Workflow | Ownership and transitions | Visible behaviour |
| --- | --- | --- |
| Camera open/session creation | RequestEpoch invalidates callbacks from replaced requests; callbacks verify the owning device, session and activity | Old callbacks cannot reopen the camera or replace a new lens session after closing/switching |
| Photo development | CaptureJobs records DEVELOPING, ARCHIVING, PUBLISHING, SAVED/FAILED by capture ID | The existing five-frame development limit remains independent of shutter state |
| Night burst stacking | InFlightBurstCapture pairs up to four burst frames by sensor timestamp while NightStackSession owns accumulator/DNG/job release on the single capture processor | Partial bursts develop completed frames; cancellation or camera close disposes pending images and finishes jobs cleanly |
| Reader resources | ResourceLease moves OPEN → CLOSING → CLOSED and waits for acquired frames | Closing/switching the camera does not invalidate an image still being developed or written as DNG |
| Countdown, torch and screen flash | Delayed capture epoch invalidates obsolete callbacks; cancellation restores flash brightness | Cancelling/leaving does not fire an old capture or let old pulses interfere with a newer countdown |
| Photo/video mode and QuickTake permissions | A take ID owns trigger/permission/preparation; PERMISSION_PENDING and PERMISSION_READY are distinct | Releasing QuickTake, changing mode or stopping the activity cancels the appropriate pending intent; a permission prompt alone cannot start the recorder |
| QuickTake framing morph & EIS crossfade | `quickTakeMorphActive` tracks active video-aspect framing (`shouldUseVideoAspect`); `pendingQuickTakeSessionTicket` + `700 ms` fallback own the `lensTransitionOverlay` reveal per session epoch and clear on switch/stop/close | Starting QuickTake from Photo snapshots the frame, morphs framing to video aspect (`16:9` / `2.39:1`) with matching `previewSize`, and crossfades out on the first new recording frame (`1.08×` push-in only when EIS is enabled: Cinema/Locked/Active; `1.0×` when Optical-only or Off); stopping morphs back cleanly and restores Photo `previewSize` |
| Paused camera switch | VideoStateMachine retains the target state across SWITCHING_CAMERA | A paused recording stays paused after switching cameras |
| Video finalisation | A separate VideoSaveJob owns captured segments through stitching and publication | Recording controls can return to idle while an independent save is in progress |
| Video recovery | Only SAVED jobs can delete source segments; recordings use the private video-recovery directory rather than cache | Failed stitching never silently saves just the first segment. Retry is offered, and preserved segments can be saved individually or discarded after restarting without interrupting active permissions |
| Recording control lock | UNLOCKED, LOCKED and HOLDING states own the unlock countdown | Cancelling a hold resets the required three-second hold |
| Focus/AE & manual focus | CONTINUOUS, TARGETED and LOCKED AF state is separate from AE lock; `FOCUS_MANUAL` switches Camera2 to `CONTROL_AF_MODE_OFF` with clamped `LENS_FOCUS_DISTANCE` | Hiding the reticle does not release locked focus; exiting MF restores the prior AF-C/AF-S mode; 5× loupe activates optionally via pill or drag toggle |
| Mid-take video switching | Preflight size, cadence and HDR orientation (allowing opposite-mounted HLG10 switches when the 10-bit GL bridge is active, blocking them on direct fallback) before closing the camera. `FacingLensMemory` remembers each facing's active lens, zoom, focal factor and wide-JPEG mode across front/back flips (both filming and idle), falling back to the primary lens at `1×` only if a saved auxiliary lens is unavailable or incompatible with the active take. Preserve the recorder, audio input, file and encoder throughout SWITCHING_CAMERA. Snapshot the last clean frame into an offscreen FBO (8-bit RGBA for SDR, `GL_RGB10_A2` for HLG10) to maintain frame cadence through the gap (unless paused), drain stray buffers, apply the next camera's rotation, frozen `MIRROR_FRONT` selfie mirroring (front segments only, in display-horizontal space), and `SENSOR_INFO_TIMESTAMP_SOURCE` clock synchronously in `onConfigured`, gate start/pause frames, ramp directional audio zoom asynchronously off `cameraHandler` via `AudioZoomRamp` (`audioZoomLock` strictly ordered beneath `videoPipelineLock`, cancelled before `stop()`/`release()`), and fall back to direct HLG10 with `TIMESTAMP_BASE_MONOTONIC` if 10-bit EGL/GL support is absent. | A paused take stays paused. On failure or a five-second timeout, finalise the existing file. |
| Editable .sraw archive | Private `.sraw` storage enforces configurable LRU size limits with active-edit pinning (`pinKey`/`unpinKey`) and atomic `.part` writes | Re-editing stays non-destructive under `Processed JPEG only`, active editor sources and MediaStore DNGs are never evicted |
| Viewfinder input | One gesture owner for pinch, zoom row, zoom slider, EV and shadows | Pinch can take over; the previous gesture's release cannot cancel the new owner |
| Stability/detection | Motion uses MOVING/SETTLING/STILL; palm and dirty-lens detection use IDLE/TRACKING/COOLDOWN | Pause resets tracking and motion while preserving detector cooldowns |
| Editor jobs | Source, preview and save each have a JobState and generation; saving freezes its recipe and disables edit inputs | Obsolete previews cannot replace newer results or overwrite saving status; errors have retryable terminal states |
| Editor slider history | IDLE/SCRUBBING edit transaction selects preview quality and undo boundaries | A drag remains one edit with a final-quality render on release |
| GIF source/picker/playback | PHOTOS/VIDEO selection commits on picker success; picker, screen visibility and playback preference are separate states | Cancelling Video selection preserves the previous source; loading frames and resuming preserve a manually paused preview |
| GIF loading/export | Frozen requests, generations, single-flight export, explicit extracting/grading/encoding/saving states, cooperative cancellation | Rapid adjustments cannot display old frames, duplicate exports are blocked, closed screens cannot restart playback; obsolete frame extraction stops between frames |
| Gallery work | BROWSING/SELECTING is separate from the export job; `PhotoRepository` indexes photos, GIFs, and MP4 videos (`Movies/Lika Lens`); copy recipes and selected photo lists are frozen | Videos appear alongside photos with a `Videos` filter and duration badge; batch-copy and proof-sheet callbacks are ignored after closure |
| Settings preview | JobState owns a coalesced worker; ORIGINAL/GRADED comparison is independent of badge visibility | Work uses a private bitmap copy, rejects obsolete output and releases superseded graded images |
| Viewer loading/playback | Generation-owned background image decoding and inline `VideoView` MP4 playback; top header carries title (`INFO`, optional `GRID`) while actions sit in the scrollable bottom deck; comparison callbacks reject destroyed activities | Photo/video decoding leaves the UI thread, title never collides with action pills, and animated GIFs / active videos pause cleanly with the activity |
| Updates | One UpdateSession owns release/APK/state and a download ticket; checks have their own JobState | Duplicate downloads are rejected, obsolete checks are ignored, permission/installer return and deferred installation are handled by the session |
| Media output | Shared MediaOutput allocates a pending output, writes it, closes the stream, then publishes; incomplete outputs roll back | Photo, DNG, GIF, copy, proof-sheet and video saves use the same publication contract; private files remain .part files until complete |
| Live look preview | DISABLED/BUILDING/ACTIVE/FALLBACK/DISPOSED plus an independent GPU capability | Existing generation protection remains; an unsupported GPU stays on the fallback |

## Job and publication contracts

- A new request invalidates previous callbacks. Cancellation and disposal invalidate the current
  generation. READY and FAILED are terminal for that generation; retry creates a new one.
- UI callbacks must validate their job and screen before displaying a result. Rejected bitmaps
  are recycled. A closed screen cannot be revived by completing background work.
- Photo-copy and video publication may finish after their activity closes while the process
  remains alive. GIF extraction/encoding cancels cooperatively when the studio is destroyed.
- MediaOutput may publish only after a successful stream close. A stream-open, encode, write,
  close or publication failure leaves the transaction unpublished and eligible for rollback.
- Video source segments are deleted only after the entire output is published. If the process
  dies, the recovery folder remains. Restart recovery saves each segment individually so that
  recordings from unrelated takes are never accidentally joined together.
- These are process-local jobs, not a persistent background scheduler. An Android process kill
  can interrupt image/GIF computation. The recoverable video files and fully published media
  are durable; partial image work is not promised to resume automatically.

## Regression coverage

WorkflowStateTest exercises stale callbacks, cancellation/disposal, single-flight exports,
terminal job states, take invalidation and permission resolution, paused camera switches,
segment retention, capture outcomes, output publication guards, reader leases, gesture
ownership, unlock cancellation, detector cooldowns, motion settling, frozen GIF selections
and update download ownership. NightStackerTest and CameraExposureHelperTest cover multi-frame
burst timestamp pairing, partial/cancelled burst handling, Bayer/RGB alignment and outlier
rejection, and night-integration gating. Existing image/colour and state-machine tests also run.

## Device verification before release

1. Stop a multi-camera recording. Exercise stitch/publication failure and confirm all source
   segments remain, Retry works, and restart recovery saves the preserved segments.
2. Start QuickTake without microphone permission, release it, then grant permission. It must
   not start recording. Also test standard video permission grant, denial, Home and mode changes.
3. Pause a video, switch the front/rear camera and lenses, and confirm recording stays paused.
4. Rapidly switch lenses, background/resume during opening, and take a RAW/DNG photo immediately
   before leaving the camera. Check for stale sessions, reader-close errors and corrupt outputs.
5. Cancel/restart timers and interrupt screen flash. Confirm no delayed capture, stale torch
   pulse or persistent display-brightness override. Verify AE/AF remains locked after 3.5s.
6. Scrub editor/GIF/settings controls rapidly, cancel pickers, close/reopen screens, and rotate.
   Check preview identity, pause preference, input disabling during save, and undo boundaries.
7. Interrupt saves and downloads. Verify incomplete media stays unpublished, retry labels are
   correct, update dialogs detach on pause, and completed APKs can be installed on return.

No physical camera/GPU/permission-dialog testing was available in the development environment.
