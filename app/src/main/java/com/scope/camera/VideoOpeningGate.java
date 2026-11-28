package com.scope.camera;

/** Prevents a video's first frames playing underneath its opening animation. */
final class VideoOpeningGate {
    private VideoOpeningGate() { }

    static boolean shouldStart(boolean pending, boolean animationFinished, boolean active,
                               boolean prepared, boolean isVideo) {
        return pending && animationFinished && active && prepared && isVideo;
    }
}
