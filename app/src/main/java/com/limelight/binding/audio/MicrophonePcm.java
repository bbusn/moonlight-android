package com.limelight.binding.audio;

/** Streaming linear rate conversion, DC rejection and bounded speech gain. No platform state. */
public final class MicrophonePcm {
    public interface Sink { void frame(short[] samples) throws Exception; }

    private final double step;
    private final short[] frame = new short[MicrophoneWire.SAMPLES];
    private long inputIndex;
    private double nextOutput;
    private short previous;
    private int count;
    private double inputBefore, filteredBefore, gain = 1;

    public MicrophonePcm(int sourceRate) {
        if (sourceRate < 8000 || sourceRate > 192000) {
            throw new IllegalArgumentException("Unsupported sample rate");
        }
        step = sourceRate / 48000.0;
    }

    public void feed(short[] input, int length, Sink sink) throws Exception {
        if (length < 0 || length > input.length) {
            throw new IllegalArgumentException("Invalid capture size");
        }
        for (int i = 0; i < length; i++) {
            short current = input[i];
            if (inputIndex == 0) {
                previous = current;
            }
            while (nextOutput <= inputIndex) {
                double fraction = Math.max(0, nextOutput - inputIndex + 1);
                double sample = previous + (current - previous) * fraction;
                double filtered = sample - inputBefore + 0.995 * filteredBefore;
                inputBefore = sample;
                filteredBefore = filtered;
                frame[count++] = (short) Math.max(-32768, Math.min(32767, filtered));
                nextOutput += step;
                if (count == frame.length) {
                    normalize();
                    sink.frame(frame);
                    count = 0;
                }
            }
            previous = current;
            inputIndex++;
        }
    }

    private void normalize() {
        double energy = 0;
        int peak = 0;
        for (short sample : frame) {
            energy += (double) sample * sample;
            peak = Math.max(peak, Math.abs((int) sample));
        }
        double rms = Math.sqrt(energy / frame.length);
        // Quiet input must not drive the gain upward and amplify room noise.
        if (rms >= 115) {
            double target = Math.max(0.5, Math.min(4, 3900 / rms));
            double speed = target < gain ? 0.2 : 0.01;
            gain += (target - gain) * speed;
        }
        double applied = Math.min(gain, 31000.0 / Math.max(1, peak));
        for (int i = 0; i < frame.length; i++) {
            frame[i] = (short) Math.round(frame[i] * applied);
        }
    }
}
