package com.limelight.ui;

/** Values shared by the session menu, HTTP bitrate control and stream renegotiation. */
public final class StreamQuality {
    public final int width, height, fps, bitrate;
    public StreamQuality(int width, int height, int fps, int bitrate) {
        if (width < 320 || width > 7680 || height < 240 || height > 4320 ||
                fps < 1 || fps > 240 || bitrate < 500 || bitrate > 500000) {
            throw new IllegalArgumentException("Invalid stream quality");
        }
        this.width=width; this.height=height; this.fps=fps; this.bitrate=bitrate;
    }
}
