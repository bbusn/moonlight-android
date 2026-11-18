package com.limelight.binding.video;

/** Units and empty-window handling shared by the compact performance overlay. */
final class StreamStatsSnapshot {
    final float videoMbps;
    final float renderedFps;
    final float droppedPercent;
    final float decodeMs;

    StreamStatsSnapshot(long elapsedMs, long videoBytes, int totalFrames, int renderedFrames,
                        int networkLosses, int decoderDrops, long decodeTimeMs, int decodeSamples) {
        float elapsed = Math.max(1, elapsedMs);
        videoMbps = videoBytes * 8f / (elapsed * 1000);
        renderedFps = renderedFrames * 1000f / elapsed;
        droppedPercent = totalFrames <= 0 ? 0 : Math.min(100,
                Math.max(0, networkLosses + decoderDrops) * 100f / totalFrames);
        decodeMs = decodeSamples <= 0 ? Float.NaN : (float) decodeTimeMs / decodeSamples;
    }
}
