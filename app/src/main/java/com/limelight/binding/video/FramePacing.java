package com.limelight.binding.video;

/**
 * Whether a frame pacing mode can show a stream on a display. Free of Android
 * classes so it can be checked on a desktop (tools/tests/FeatureChecks.java).
 */
public final class FramePacing {
    private FramePacing() {}

    /**
     * Frames a second the one-frame-per-refresh pacing can show. It renders at a
     * refresh only once 80 % of a frame period has passed since the frame before
     * (MediaCodecDecoderRenderer.doFrame), so on a display that does not refresh
     * a whole number of times per frame it skips refreshes: a 90 FPS stream on a
     * 120 Hz display is shown at 60.
     */
    public static int balancedCapacity(int fps, int displayHz) {
        if (fps <= 0 || displayHz <= 0) {
            return 0;
        }
        // Whole refreshes needed to cover 80 % of a frame period.
        int refreshesPerFrame = Math.max(1, (4 * displayHz + 5 * fps - 1) / (5 * fps));
        return displayHz / refreshesPerFrame;
    }

    /** Whether one frame per refresh would leave frames of this stream unshown, every second. */
    public static boolean balancedLosesFrames(int fps, int displayHz) {
        return balancedCapacity(fps, displayHz) < fps - 3;
    }

    /** Whether the stream brings more frames than the display refreshes. */
    public static boolean fasterThanDisplay(int fps, int displayHz) {
        return fps > displayHz + 3;
    }
}
