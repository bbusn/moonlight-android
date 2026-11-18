package com.limelight.nvstream;

import com.limelight.BuildConfig;
import com.limelight.LimeLog;
import com.limelight.nvstream.jni.MoonBridge;

/**
 * Samples the running stream for AdaptiveBitrate and sends its decisions to the host.
 *
 * Decisions travel on the stream's control channel when the host accepts them
 * there: it is reliable, already open, and unlike a new HTTPS request it does
 * not need several round trips across a link that has just congested.
 */
public final class AdaptiveBitrateRunner {
    public interface Listener {
        /** Called from the sampling thread whenever the host has been given a new budget. */
        void onBitrateBudgetChanged(int kbps, int ceilingKbps);
    }

    private final NvConnection connection;
    private final AdaptiveBitrate controller;
    private final Listener listener;
    private final Thread thread;
    private final Object lock = new Object();
    private volatile boolean stopped;
    private int appliedKbps;

    public AdaptiveBitrateRunner(NvConnection connection, int ceilingKbps, Listener listener) {
        this.connection = connection;
        this.controller = new AdaptiveBitrate(ceilingKbps, connection.getNegotiatedPacketSize());
        this.listener = listener;
        this.appliedKbps = ceilingKbps;
        this.thread = new Thread(this::run, "Moonlight adaptive bitrate");
    }

    /** True if this host can retarget a running stream at all. */
    public static boolean isSupported(NvConnection connection) {
        return connection.hasRuntimeBitrateControl() || connection.hasRuntimeBitrate();
    }

    public void start() {
        thread.start();
    }

    /** Asks the sampling thread to stop; returns at once. */
    public void stop() {
        stopped = true;
        thread.interrupt();
    }

    /**
     * Waits for the sampling thread to leave native code. Must complete before the
     * connection is torn down, which frees the control channel it sends on.
     */
    public void join(long timeoutMs) throws InterruptedException {
        thread.join(timeoutMs);
    }

    /** The user chose a new maximum and the host has already been told to use it. */
    public void setCeiling(int kbps) {
        synchronized (lock) {
            controller.setCeiling(kbps);
            appliedKbps = kbps;
        }
    }

    public int getAppliedKbps() {
        synchronized (lock) {
            return appliedKbps;
        }
    }

    private void run() {
        long[] values = new long[MoonBridge.TELEMETRY_FIELDS];
        AdaptiveBitrate.Sample sample = new AdaptiveBitrate.Sample();

        // Open the first window and note where the cumulative counters stand.
        MoonBridge.takeStreamTelemetry(values);
        long dataPackets = values[MoonBridge.TELEMETRY_TOTAL_DATA_PACKETS];
        long recoveredPackets = values[MoonBridge.TELEMETRY_TOTAL_RECOVERED_PACKETS];
        long lostFrames = values[MoonBridge.TELEMETRY_TOTAL_NETWORK_LOST_FRAMES];

        while (!stopped) {
            try {
                Thread.sleep(AdaptiveBitrate.SAMPLE_INTERVAL_MS);
            } catch (InterruptedException e) {
                return;
            }
            if (stopped || !MoonBridge.takeStreamTelemetry(values)) {
                return;
            }

            sample.nowMs = System.nanoTime() / 1000000;
            sample.frames = (int) values[MoonBridge.TELEMETRY_WINDOW_FRAMES];
            sample.timedFrames = (int) values[MoonBridge.TELEMETRY_WINDOW_TIMED_FRAMES];
            // Only what the network lost. After one lost frame, those that follow are
            // discarded here until the host's recovery frame arrives; counting that
            // gap in frame numbers would turn every isolated loss into a dozen. Nor
            // is a decoder that fell behind and dropped its queue a network loss.
            sample.lostFrames = (int) Math.max(values[MoonBridge.TELEMETRY_TOTAL_NETWORK_LOST_FRAMES] - lostFrames, 0);
            lostFrames = values[MoonBridge.TELEMETRY_TOTAL_NETWORK_LOST_FRAMES];
            sample.payloadBytes = values[MoonBridge.TELEMETRY_WINDOW_BYTES];
            sample.minDelayUs = values[MoonBridge.TELEMETRY_WINDOW_MIN_DELAY_US];
            sample.dataPackets = (int) Math.max(values[MoonBridge.TELEMETRY_TOTAL_DATA_PACKETS] - dataPackets, 0);
            sample.recoveredPackets = (int) Math.max(values[MoonBridge.TELEMETRY_TOTAL_RECOVERED_PACKETS] - recoveredPackets, 0);
            dataPackets = values[MoonBridge.TELEMETRY_TOTAL_DATA_PACKETS];
            recoveredPackets = values[MoonBridge.TELEMETRY_TOTAL_RECOVERED_PACKETS];

            long rttInfo = MoonBridge.getEstimatedRttInfo();
            sample.rttVarianceMs = rttInfo < 0 ? -1 : (int) (rttInfo & 0xFFFFFFFFL);

            int target, ceiling;
            boolean changed;
            synchronized (lock) {
                target = controller.onSample(sample);
                ceiling = controller.getCeilingKbps();
                changed = target != appliedKbps;
            }
            if (BuildConfig.DEBUG) {
                // The controller's whole input, for reading a test session's log.
                LimeLog.info("Adaptive bitrate sample: frames " + sample.frames + " (" + sample.timedFrames +
                        " timed), lost " + sample.lostFrames +
                        ", " + (sample.payloadBytes * 8 / AdaptiveBitrate.SAMPLE_INTERVAL_MS) + " kbps, delay +" +
                        controller.getLastExcessDelayMs() + " ms, packets " + sample.dataPackets +
                        ", recovered " + sample.recoveredPackets + ", jitter " + sample.rttVarianceMs +
                        " ms -> " + target + " kbps");
            }
            if (!changed || stopped) {
                continue;
            }

            if (send(target)) {
                synchronized (lock) {
                    // The user may have picked a new maximum while this was in flight.
                    if (controller.getCeilingKbps() != ceiling) {
                        continue;
                    }
                    appliedKbps = target;
                }
                LimeLog.info("Adaptive bitrate: " + target + " kbps (delay +" +
                        controller.getLastExcessDelayMs() + " ms, lost " + sample.lostFrames + ")");
                listener.onBitrateBudgetChanged(target, ceiling);
            }
            // On failure the controller keeps its decision and the next sample retries it.
        }
    }

    private boolean send(int kbps) {
        if (connection.hasRuntimeBitrateControl()) {
            return MoonBridge.sendRuntimeBitrate(kbps) == 0;
        }
        try {
            return connection.setBitrate(kbps) > 0;
        } catch (Exception e) {
            LimeLog.warning("Adaptive bitrate: host refused " + kbps + " kbps: " + e);
            return false;
        }
    }
}
