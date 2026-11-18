package com.limelight.preferences;

/** Relative cost of the requested stream, not a benchmark of the device or network. */
public final class PerformanceEstimate {
    public final int position;
    public final int load;
    public final double pixelRateRatio;

    public PerformanceEstimate(int width, int height, int fps, int bitrateKbps, boolean hdr) {
        pixelRateRatio = Math.max(1, width) * (double) Math.max(1, height) * Math.max(1, fps) /
                (1920d * 1080 * 60);
        double networkRatio = Math.max(1, bitrateKbps) / 20000d;
        double cost = pixelRateRatio * (hdr ? 1.25 : 1);
        load = cost > 2 || networkRatio > 2 ? 2 : cost > 0.6 || networkRatio > 0.75 ? 1 : 0;
        // A logarithmic scale keeps 720p and 4K useful on the same gauge. Higher FPS
        // represents smoother motion, with a higher decoding and power cost.
        double score = 50 + 20 * Math.log(Math.max(0.01, cost)) / Math.log(2) +
                10 * Math.log(Math.max(0.01, networkRatio)) / Math.log(2);
        position = (int) Math.round(Math.max(0, Math.min(100, score)));
    }
}
