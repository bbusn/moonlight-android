package com.limelight.nvstream;

/**
 * Chooses the stream's bitrate budget from what the video transport observes.
 *
 * The budget never exceeds the bitrate the user configured, so a healthy link
 * streams exactly as it would without this controller. It is lowered when
 * frames start queueing in the network (their delay rises above the recent
 * minimum) or when frames are lost outright, and raised again once the link
 * has been quiet for a while.
 *
 * A desktop stream is mostly idle, so the configured bitrate is rarely what is
 * actually flowing. Cuts are therefore sized from what the host was really
 * sending, and a rate at which the link congested is only retested while video
 * is really using the budget; an idle stream cannot tell whether the link
 * recovered.
 *
 * This class holds no Android or threading dependency: feed it one Sample per
 * SAMPLE_INTERVAL_MS from a single thread.
 */
public final class AdaptiveBitrate {
    public static final int SAMPLE_INTERVAL_MS = 500;

    /** Measurements covering the time since the previous sample. */
    public static final class Sample {
        /** Monotonic time of this sample. */
        public long nowMs;
        /** Frames delivered to the decoder. */
        public int frames;
        /**
         * Those of them that carry the time the host captured them. A frame the host
         * repeats because the picture did not change carries the time its predecessor
         * finished sending instead, which says nothing about the network.
         */
        public int timedFrames;
        /**
         * Frames the network failed to deliver. Frames that arrived and were
         * discarded while waiting for the host's recovery frame do not count.
         */
        public int lostFrames;
        /** Video payload of the delivered frames, in bytes. */
        public long payloadBytes;
        /**
         * Lowest delay between a timed frame's capture and the arrival of its first
         * packet here, the host's own processing time taken out. Host and client
         * clocks share no epoch, so only its variation over time is meaningful.
         * Ignored when timedFrames is zero.
         */
        public long minDelayUs;
        /**
         * Video data packets the host announced, including those of frames that
         * never completed. Each counts as a full packet however small its frame.
         */
        public int dataPackets;
        /** Data packets rebuilt from parity. */
        public int recoveredPackets;
        /** Control channel round trip time variance, or negative if unknown. */
        public int rttVarianceMs;
    }

    public enum Action { NONE, DECREASED, INCREASED }

    // Ignore the session's opening seconds: the first keyframe and the decoder
    // warm-up say nothing about the link.
    private static final long STARTUP_MS = 3000;

    // The delay baseline is the lowest delay seen over this many samples. Long
    // enough to span a congestion episode, short enough to follow clock drift
    // between host and client.
    private static final int BASELINE_SAMPLES = 20;

    // Delay above baseline that counts as a standing queue. Jittery links get a
    // proportionally higher threshold so radio noise is not read as congestion.
    private static final int MIN_DELAY_THRESHOLD_MS = 15;
    private static final int MAX_DELAY_THRESHOLD_MS = 60;

    // Fewest timed frames in a sample for its lowest delay to say anything about
    // a queue: one or two frames may each have waited on something else.
    private static final int MIN_FRAMES_FOR_DELAY = 3;

    private static final long MIN_DECREASE_INTERVAL_MS = 1000;
    private static final long MIN_INCREASE_INTERVAL_MS = 1000;
    private static final long HOLD_AFTER_DECREASE_MS = 3000;
    private static final long HOLD_AFTER_MODERATE_LOSS_MS = 2000;

    // After this many cuts in one episode, a delay that has not moved is not a
    // queue of our making (a new route, someone else's traffic) and cutting
    // further cannot shorten it: by then the stream sends well under what it did
    // when the delay appeared, enough to drain any queue it was feeding.
    private static final int CUTS_BEFORE_REBASE = 4;

    // How long a rate that congested the link stays off limits. Doubles each time
    // congestion recurs soon after the previous episode, up to a bound that also
    // bounds how long an improved link can go unnoticed.
    private static final long MIN_SAFE_RATE_LIFETIME_MS = 20000;
    private static final long MAX_SAFE_RATE_LIFETIME_MS = 120000;

    private final int packetBytes;

    private int ceilingKbps;
    private int floorKbps;
    private int targetKbps;

    private long startMs = -1;
    private long lastSampleMs = -1;
    private long lastDecreaseMs = Long.MIN_VALUE / 2;
    private long lastIncreaseMs = Long.MIN_VALUE / 2;
    private long holdUntilMs = Long.MIN_VALUE / 2;

    private final long[] delayHistoryUs = new long[BASELINE_SAMPLES];
    private int delayHistoryCount;
    private int delayHistoryNext;
    private int consecutiveDelayedSamples;
    private int consecutiveStarvedSamples;
    private int previousExcessMs;

    // What the host was sending over the last few samples. A link that congests
    // delivers less and less, so the latest sample alone would mistake a stream
    // that has just swamped the link for one that was idle all along.
    private static final int SENT_HISTORY_SAMPLES = 6;
    private final int[] sentHistoryKbps = new int[SENT_HISTORY_SAMPLES];
    private int sentHistoryNext;

    // One congestion episode runs from its first cut until the link looks clear.
    private int episodeCuts;
    private int episodeFirstExcessMs;

    // Highest rate believed sustainable after the last congestion episode, and
    // the rate that provoked it. Zero when unknown or expired.
    private int safeRateKbps;
    private int congestedRateKbps;
    private long safeRateExpiresMs;
    private long safeRateLifetimeMs = MIN_SAFE_RATE_LIFETIME_MS;
    private long lastCongestionMs = Long.MIN_VALUE / 2;

    private Action lastAction = Action.NONE;
    private int lastExcessDelayMs;

    /**
     * @param ceilingKbps the bitrate the user configured
     * @param packetBytes the video packet size negotiated with the host
     */
    public AdaptiveBitrate(int ceilingKbps, int packetBytes) {
        this.packetBytes = Math.max(packetBytes, 1);
        setCeiling(ceilingKbps);
    }

    /** Restarts from a newly chosen maximum, e.g. when the user moves the bitrate slider. */
    public void setCeiling(int kbps) {
        ceilingKbps = Math.max(kbps, 1);
        floorKbps = Math.min(ceilingKbps, Math.max(1000, Math.min(ceilingKbps / 10, 3000)));
        targetKbps = ceilingKbps;
        safeRateKbps = 0;
        congestedRateKbps = 0;
        safeRateLifetimeMs = MIN_SAFE_RATE_LIFETIME_MS;
        consecutiveDelayedSamples = 0;
        episodeCuts = 0;
        holdUntilMs = Long.MIN_VALUE / 2;
    }

    public int getTargetKbps() {
        return targetKbps;
    }

    public int getCeilingKbps() {
        return ceilingKbps;
    }

    public int getFloorKbps() {
        return floorKbps;
    }

    public Action getLastAction() {
        return lastAction;
    }

    /** Delay above baseline measured by the latest sample, for diagnostics. */
    public int getLastExcessDelayMs() {
        return lastExcessDelayMs;
    }

    /**
     * Video bitrate a Sunshine-family host gives its encoder for a total budget:
     * a fifth is reserved for parity, then audio and packet overhead are taken
     * off within the same caps the host applies.
     */
    public static int encoderKbpsForBudget(int budgetKbps) {
        int kbps = budgetKbps * 80 / 100;
        kbps -= Math.min(192, kbps / 5);
        kbps -= Math.min(500, kbps / 10);
        return Math.max(kbps, 1);
    }

    /**
     * Consumes one sample and returns the bitrate budget to use from now on.
     */
    public int onSample(Sample s) {
        lastAction = Action.NONE;
        if (startMs < 0) {
            startMs = s.nowMs;
            lastSampleMs = s.nowMs;
            return targetKbps;
        }

        long elapsedMs = Math.max(s.nowMs - lastSampleMs, 1);
        lastSampleMs = s.nowMs;

        sentHistoryKbps[sentHistoryNext] = sentKbps(s, elapsedMs);
        sentHistoryNext = (sentHistoryNext + 1) % SENT_HISTORY_SAMPLES;

        int excessMs = 0;
        if (s.timedFrames > 0) {
            long baselineUs = s.minDelayUs;
            for (int i = 0; i < delayHistoryCount; i++) {
                baselineUs = Math.min(baselineUs, delayHistoryUs[i]);
            }
            excessMs = (int) Math.min((s.minDelayUs - baselineUs) / 1000, Integer.MAX_VALUE);

            delayHistoryUs[delayHistoryNext] = s.minDelayUs;
            delayHistoryNext = (delayHistoryNext + 1) % BASELINE_SAMPLES;
            delayHistoryCount = Math.min(delayHistoryCount + 1, BASELINE_SAMPLES);
        }
        int growthMs = excessMs - previousExcessMs;
        previousExcessMs = excessMs;
        lastExcessDelayMs = excessMs;

        if (s.nowMs - startMs < STARTUP_MS || ceilingKbps <= floorKbps) {
            return targetKbps;
        }

        int jitterMs = Math.max(s.rttVarianceMs, 0);
        int thresholdMs = Math.max(MIN_DELAY_THRESHOLD_MS, Math.min(2 * jitterMs + 5, MAX_DELAY_THRESHOLD_MS));
        boolean delayed = s.timedFrames >= MIN_FRAMES_FOR_DELAY && excessMs >= thresholdMs;
        // A standing queue shows in consecutive samples. Frames that stop coming
        // end the run: a link that carries nothing whole is caught as starved below.
        consecutiveDelayedSamples = delayed ? consecutiveDelayedSamples + 1 : 0;
        boolean standingQueue = consecutiveDelayedSamples >= 2 || (delayed && excessMs >= 3 * thresholdMs);

        // Loss thresholds follow the usual 2% / 10% split: above a tenth the rate is
        // clearly too high, in between it is not safe to raise, and below that it is
        // a property of the medium (Wi-Fi, cellular) that cutting would not cure.
        int expectedFrames = s.frames + s.lostFrames;
        boolean enoughPackets = s.dataPackets >= 50;
        boolean heavyLoss = (s.lostFrames >= 3 && s.lostFrames * 10 >= expectedFrames) ||
                (enoughPackets && s.recoveredPackets * 10 >= s.dataPackets);
        boolean moderateLoss = s.lostFrames >= 2 ||
                (enoughPackets && s.recoveredPackets * 50 >= s.dataPackets);
        boolean lossy = heavyLoss || moderateLoss;

        // The host is sending and nothing arrives whole. Frames the network swallowed
        // entirely leave no trace here, so the loss count can look small; two such
        // samples in a row mean the rate is far beyond what the link carries.
        boolean starved = s.frames == 0 && (s.lostFrames > 0 || s.dataPackets > 0);
        consecutiveStarvedSamples = starved ? consecutiveStarvedSamples + 1 : 0;
        boolean collapsed = consecutiveStarvedSamples >= 2;

        boolean congested = standingQueue || heavyLoss || (moderateLoss && delayed) || collapsed;

        // What the host was pushing when the signal appeared: detection lags the
        // cause, and once the link is swamped little of it still arrives.
        int sentKbps = 0;
        for (int kbps : sentHistoryKbps) {
            sentKbps = Math.max(sentKbps, kbps);
        }
        int encoderKbps = encoderKbpsForBudget(targetKbps);
        // A stream that sends next to nothing, an idle desktop, neither causes the
        // congestion nor relieves it by having its budget cut. During a collapse too
        // little arrives to measure what was sent, but only a busy stream swamps a link.
        boolean sending = collapsed || sentKbps * 2L >= encoderKbpsForBudget(floorKbps);

        if (safeRateKbps != 0 && s.nowMs >= safeRateExpiresMs) {
            safeRateKbps = 0;
            congestedRateKbps = 0;
        }

        if (!congested && !delayed) {
            episodeCuts = 0;
        }

        if (congested && !sending) {
            holdUntilMs = Math.max(holdUntilMs, s.nowMs + HOLD_AFTER_DECREASE_MS);
            return targetKbps;
        }

        if (congested) {
            if (episodeCuts >= CUTS_BEFORE_REBASE && !lossy && !collapsed && growthMs <= thresholdMs / 2 &&
                    excessMs * 4L >= episodeFirstExcessMs * 3L) {
                // The cuts so far left the delay neither shorter nor still growing,
                // with nothing lost. Accept it as the new normal instead of starving
                // the stream for it.
                delayHistoryCount = 0;
                delayHistoryNext = 0;
                previousExcessMs = 0;
                consecutiveDelayedSamples = 0;
                episodeCuts = 0;
                return targetKbps;
            }

            if (s.nowMs - lastDecreaseMs >= MIN_DECREASE_INTERVAL_MS && targetKbps > floorKbps) {
                int previous = targetKbps;

                // Per mille of the current budget to keep. A cut only changes anything
                // once the encoder may produce less than it does now, so aim just
                // under what is really being sent, whatever share of the budget that is.
                long keep = collapsed ? 500 : Math.min(850, 850L * sentKbps / encoderKbps);
                if (heavyLoss && expectedFrames > 0) {
                    // Parity already absorbs about a sixth of the packets, so lost
                    // frames mean at least that much overload, and more the more
                    // of them are lost.
                    keep = Math.min(keep, 830 - 330L * s.lostFrames / expectedFrames);
                }
                if (delayed && growthMs > 0) {
                    // A queue that grew by g ms in a sample of d ms is fed at
                    // (1 + g/d) times what the link carries.
                    keep = Math.min(keep, 900L * elapsedMs / (elapsedMs + growthMs));
                }
                // One measurement never justifies more than halving. While the budget
                // is still above what the stream uses, a cut costs no quality, so a
                // false alarm is cheap and a real one converges in a few steps.
                keep = Math.max(keep, 500);

                targetKbps = quantize((int) Math.max((long) targetKbps * keep / 1000, floorKbps));

                if (episodeCuts == 0) {
                    episodeFirstExcessMs = excessMs;
                    // An episode that follows closely on the previous one means the
                    // link is persistently narrow: remember its limit for longer.
                    safeRateLifetimeMs = s.nowMs - lastCongestionMs < 3 * safeRateLifetimeMs ?
                            Math.min(safeRateLifetimeMs * 2, MAX_SAFE_RATE_LIFETIME_MS) :
                            MIN_SAFE_RATE_LIFETIME_MS;
                }
                lastCongestionMs = s.nowMs;
                safeRateKbps = targetKbps;
                // The budget that corresponds to what was flowing when the link congested.
                congestedRateKbps = collapsed ? previous :
                        (int) Math.max(Math.min(previous, (long) previous * sentKbps / encoderKbps), floorKbps);
                safeRateExpiresMs = s.nowMs + safeRateLifetimeMs;

                episodeCuts++;
                lastDecreaseMs = s.nowMs;
                consecutiveDelayedSamples = 0;
                if (targetKbps != previous) {
                    lastAction = Action.DECREASED;
                }
            }
            holdUntilMs = Math.max(holdUntilMs, s.nowMs + HOLD_AFTER_DECREASE_MS);
            return targetKbps;
        }

        if (moderateLoss || delayed) {
            holdUntilMs = Math.max(holdUntilMs, s.nowMs + HOLD_AFTER_MODERATE_LOSS_MS);
        }

        if (targetKbps < ceilingKbps && s.nowMs >= holdUntilMs &&
                s.nowMs - lastIncreaseMs >= MIN_INCREASE_INTERVAL_MS) {
            int previous = targetKbps;
            boolean filling = sentKbps * 10L >= encoderKbps * 7L;
            if (safeRateKbps == 0) {
                // No rate is currently known to congest. Return quickly, except when
                // live video is riding the budget up a link that congested not long
                // ago: there each step is a real test and should be a gentle one.
                boolean recentlyConstrained = s.nowMs - lastCongestionMs < 3 * safeRateLifetimeMs;
                targetKbps = (int) Math.min((long) targetKbps * (recentlyConstrained && filling ? 104 : 115) / 100, ceilingKbps);
            }
            else if (targetKbps * 100L < safeRateKbps * 95L) {
                targetKbps = (int) Math.min((long) targetKbps * 115 / 100, safeRateKbps);
            }
            else if (filling) {
                // Past the known-safe rate, only real traffic can prove more capacity,
                // and there is no point walking back into the rate that just congested:
                // settle a little under it until that memory expires.
                int limit = (int) Math.min(congestedRateKbps * 90L / 100, ceilingKbps);
                if (targetKbps < limit) {
                    targetKbps = (int) Math.min((long) targetKbps * 104 / 100, limit);
                }
            }
            targetKbps = Math.min(quantizeUp(targetKbps, previous), ceilingKbps);
            if (targetKbps != previous) {
                lastIncreaseMs = s.nowMs;
                lastAction = Action.INCREASED;
            }
        }

        return targetKbps;
    }

    /**
     * Video bitrate the host was producing over the sample. The delivered frames
     * give it exactly; frames that were lost are assumed to have been like them.
     * When nothing was delivered, the announced packets are all there is to go on,
     * and they also bound the estimate: a frame is never more than its packets.
     */
    private int sentKbps(Sample s, long elapsedMs) {
        long announced = (long) s.dataPackets * packetBytes * 8 / elapsedMs;
        if (s.frames <= 0) {
            return (int) Math.min(announced, Integer.MAX_VALUE);
        }
        long delivered = s.payloadBytes * 8 / elapsedMs;
        long sent = delivered * (s.frames + s.lostFrames) / s.frames;
        if (s.dataPackets > 0) {
            sent = Math.min(sent, announced);
        }
        return (int) Math.min(sent, Integer.MAX_VALUE);
    }

    private static int quantize(int kbps) {
        return Math.max(50, (kbps + 25) / 50 * 50);
    }

    // Rounds a raised target to the grid without letting rounding cancel the raise.
    private static int quantizeUp(int kbps, int previous) {
        int rounded = quantize(kbps);
        return kbps > previous && rounded <= previous ? previous + 50 : rounded;
    }
}
