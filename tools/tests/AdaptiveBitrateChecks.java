import com.limelight.nvstream.AdaptiveBitrate;

import java.util.Random;

/**
 * Drives AdaptiveBitrate against a simulated bottleneck: a link of a given
 * capacity with a drop-tail queue, a 20% parity overhead and a video source
 * that fills a configurable share of its budget. Run with -v to print the
 * figures each scenario ends on.
 */
public class AdaptiveBitrateChecks {
    static final int FPS = 60;
    static final int PACKET_BYTES = 1040;

    static boolean verbose;

    static class Link {
        final AdaptiveBitrate controller;
        final Random random = new Random(7);
        long nowMs;
        double queueBits;
        int capacityKbps = 100000;
        int queueLimitMs = 250;
        double activity = 1.0;         // share of the encoder budget the content uses
        int demandKbps;                // if set, what the content needs whatever the budget
        double randomLoss;             // packet loss unrelated to the rate
        long baseDelayUs = 40000;
        long clockDriftUsPerSecond;
        boolean blindToWholeFrameLoss;
        int timedFrames = -1;          // frames per sample that carry a capture time; all of them if negative
        int rttVarianceMs = 2;
        int appliedKbps;
        int lowestKbps;
        int decreases, increases;
        double delayedSeconds;

        Link(int ceilingKbps) {
            controller = new AdaptiveBitrate(ceilingKbps, PACKET_BYTES);
            appliedKbps = ceilingKbps;
            lowestKbps = ceilingKbps;
        }

        void run(double seconds) {
            int steps = (int) Math.round(seconds * 1000 / AdaptiveBitrate.SAMPLE_INTERVAL_MS);
            for (int i = 0; i < steps; i++) {
                step();
            }
        }

        void resetCounters() {
            lowestKbps = appliedKbps;
            decreases = increases = 0;
            delayedSeconds = 0;
        }

        void step() {
            double dt = AdaptiveBitrate.SAMPLE_INTERVAL_MS / 1000.0;
            nowMs += AdaptiveBitrate.SAMPLE_INTERVAL_MS;

            double payloadKbps = payloadKbps();
            double wireKbps = payloadKbps * 1.25 + 300;

            double queueBefore = queueBits;
            queueBits += (wireKbps - capacityKbps) * 1000 * dt;
            double limitBits = capacityKbps * 1000.0 * queueLimitMs / 1000;
            double droppedBits = Math.max(queueBits - limitBits, 0);
            queueBits = Math.max(Math.min(queueBits, limitBits), 0);

            double congestionLoss = droppedBits / Math.max(wireKbps * 1000 * dt, 1);
            double loss = Math.min(congestionLoss + randomLoss, 1);

            // A frame's lowest delay in the window is set by the emptier end of it.
            double queueDelayMs = Math.min(queueBefore, queueBits) / (capacityKbps * 1000.0) * 1000;
            if (queueDelayMs >= 15) {
                delayedSeconds += dt;
            }

            AdaptiveBitrate.Sample s = new AdaptiveBitrate.Sample();
            s.nowMs = nowMs;
            int frames = (int) (FPS * dt);
            int packetsPerFrame = Math.max(1, (int) Math.ceil(payloadKbps * 1000 / 8 / FPS / PACKET_BYTES));
            int lost = 0, recovered = 0;
            for (int f = 0; f < frames; f++) {
                int parity = Math.max(2, (int) Math.ceil(packetsPerFrame * 0.2));
                int missing = 0;
                for (int p = 0; p < packetsPerFrame + parity; p++) {
                    if (random.nextDouble() < loss) {
                        missing++;
                    }
                }
                if (missing > parity) {
                    lost++;
                }
                else {
                    recovered += Math.round(missing * (double) packetsPerFrame / (packetsPerFrame + parity));
                }
            }
            s.frames = frames - lost;
            s.timedFrames = timedFrames < 0 ? s.frames : Math.min(timedFrames, s.frames);
            s.lostFrames = lost;
            s.payloadBytes = (long) (payloadKbps * 1000 / 8 * dt * (frames - lost) / frames);
            if (lost == frames && blindToWholeFrameLoss) {
                // What the client really sees of a swamped link: a couple of
                // abandoned frames, the rest dropped without a trace.
                s.lostFrames = Math.min(lost, 2);
                packetsPerFrame = 1;
            }
            s.minDelayUs = baseDelayUs + (long) (queueDelayMs * 1000) + clockDriftUsPerSecond * nowMs / 1000;
            s.dataPackets = packetsPerFrame * frames;
            s.recoveredPackets = recovered;
            s.rttVarianceMs = rttVarianceMs;

            int target = controller.onSample(s);
            if (controller.getLastAction() == AdaptiveBitrate.Action.DECREASED) {
                decreases++;
            }
            else if (controller.getLastAction() == AdaptiveBitrate.Action.INCREASED) {
                increases++;
            }
            appliedKbps = target;
            lowestKbps = Math.min(lowestKbps, target);
        }

        double payloadKbps() {
            int encoder = AdaptiveBitrate.encoderKbpsForBudget(appliedKbps);
            return demandKbps > 0 ? Math.min(encoder, demandKbps) : encoder * activity;
        }

        double wireKbps() {
            return payloadKbps() * 1.25 + 300;
        }
    }

    static void check(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }

    static void report(String scenario, Link link) {
        if (verbose) {
            System.out.printf("%-34s target=%5d lowest=%5d wire=%6.0f cuts=%3d raises=%3d delayed=%5.1fs%n",
                    scenario, link.appliedKbps, link.lowestKbps, link.wireKbps(),
                    link.decreases, link.increases, link.delayedSeconds);
        }
    }

    public static void main(String[] args) {
        verbose = args.length > 0 && args[0].equals("-v");

        // A link with room to spare is never touched.
        Link healthy = new Link(15000);
        healthy.run(120);
        report("healthy", healthy);
        check(healthy.appliedKbps == 15000 && healthy.decreases == 0, "healthy link was throttled: " + healthy.appliedKbps);

        // Clock drift between host and client is not congestion.
        Link drifting = new Link(15000);
        drifting.clockDriftUsPerSecond = 200;
        drifting.run(300);
        check(drifting.decreases == 0, "clock drift read as congestion");
        drifting.clockDriftUsPerSecond = -200;
        drifting.run(300);
        report("clock drift", drifting);
        check(drifting.decreases == 0, "negative clock drift read as congestion");

        // A link that cannot carry the configured rate: settle below capacity,
        // quickly, and stay there without collapsing to the floor.
        Link narrow = new Link(15000);
        narrow.run(10);
        narrow.capacityKbps = 6000;
        narrow.run(8);
        report("narrow, first 8 s", narrow);
        check(narrow.wireKbps() <= 6000, "still above capacity after 8 s: " + narrow.wireKbps());
        narrow.resetCounters();
        narrow.run(120);
        report("narrow, next 120 s", narrow);
        check(narrow.wireKbps() <= 6600, "drifted above capacity: " + narrow.wireKbps());
        check(narrow.wireKbps() >= 4200, "left too much of a 6 Mbps link unused: " + narrow.wireKbps());
        check(narrow.lowestKbps >= 3000, "over-reacted on a 6 Mbps link: " + narrow.lowestKbps);
        check(narrow.delayedSeconds <= 12, "queue stood for " + narrow.delayedSeconds + " of 120 s");

        // Once the link recovers, so does the stream. The memory of the narrow
        // link has to expire first, which bounds how long this may take.
        narrow.capacityKbps = 100000;
        narrow.resetCounters();
        narrow.run(180);
        report("narrow, link restored 180 s", narrow);
        check(narrow.appliedKbps >= 14000, "did not recover: " + narrow.appliedKbps);

        // Sparse random loss with no queueing must not starve the stream.
        Link lossy = new Link(15000);
        lossy.randomLoss = 0.01;
        lossy.run(180);
        report("1% random loss", lossy);
        check(lossy.appliedKbps >= 12000, "1% random loss starved the stream: " + lossy.appliedKbps);

        // An idle desktop sends a trickle that congests nothing: whatever the delay
        // does, its budget is left alone.
        Link idle = new Link(15000);
        idle.demandKbps = 100;
        idle.run(10);
        idle.baseDelayUs += 80000;
        idle.run(60);
        report("idle, route change", idle);
        check(idle.decreases == 0 && idle.appliedKbps == 15000, "idle stream was cut: " + idle.appliedKbps);

        // An idle desktop the host keeps alive by repeating its last frame. Repeats
        // carry no capture time; the odd real frame (a blinking cursor) does, but one
        // or two of them cannot tell a queue from a frame that waited on something
        // else, however late they look.
        Link repeats = new Link(15000);
        repeats.demandKbps = 100;
        Random blink = new Random(5);
        for (int i = 0; i < 240; i++) {
            repeats.timedFrames = blink.nextInt(4) == 0 ? 1 + blink.nextInt(2) : 0;
            repeats.baseDelayUs = 40000 + blink.nextInt(1000000);
            repeats.run(0.5);
        }
        report("idle, repeated frames", repeats);
        check(repeats.decreases == 0 && repeats.appliedKbps == 15000, "repeated frames read as congestion: " + repeats.appliedKbps);

        // A window opening on that desktop: half a second of heavier frames that
        // arrive a little late, then quiet again. One late sample is not a queue.
        Link blip = new Link(15000);
        blip.timedFrames = 4;
        blip.demandKbps = 100;
        blip.run(10);
        for (int i = 0; i < 20; i++) {
            blip.timedFrames = -1;
            blip.demandKbps = 800;
            blip.baseDelayUs = 40000 + 25000;
            blip.run(0.5);
            blip.timedFrames = 4;
            blip.demandKbps = 100;
            blip.baseDelayUs = 40000;
            blip.run(3);
        }
        report("idle, isolated late bursts", blip);
        check(blip.decreases == 0 && blip.appliedKbps == 15000, "isolated late bursts read as congestion: " + blip.appliedKbps);

        // Light use that fills a small part of the budget, on a link too narrow even
        // for that: the budget has to come down to what is really being sent.
        Link light = new Link(15000);
        light.demandKbps = 1650;
        light.run(10);
        light.capacityKbps = 1800;
        light.run(10);
        report("light use on 1.8 Mbps, 10 s", light);
        check(light.wireKbps() <= 1800 * 1.06, "light use still congests a 1.8 Mbps link after 10 s: " + light.wireKbps());
        light.resetCounters();
        light.run(60);
        report("light use on 1.8 Mbps, next 60 s", light);
        check(light.delayedSeconds <= 8, "queue stood for " + light.delayedSeconds + " of 60 s under light use");
        check(light.wireKbps() >= 1300, "light use left too much of a 1.8 Mbps link unused: " + light.wireKbps());

        // The same light use on a link whose delay merely shifted: the cuts stop
        // before they reach what the content needs.
        Link shifted = new Link(15000);
        shifted.demandKbps = 1650;
        shifted.run(10);
        shifted.baseDelayUs += 80000;
        shifted.run(30);
        report("light use, route change", shifted);
        check(AdaptiveBitrate.encoderKbpsForBudget(shifted.lowestKbps) >= 650, "a route change starved light use: " + shifted.lowestKbps);
        shifted.run(120);
        check(shifted.appliedKbps >= 14000, "light use did not get its budget back: " + shifted.appliedKbps);

        // A persistently narrow link with bursty content: every burst after a
        // quiet period must not start from the full configured rate again.
        Link bursty = new Link(15000);
        bursty.capacityKbps = 4000;
        int burstsFromCeiling = 0;
        for (int cycle = 0; cycle < 12; cycle++) {
            bursty.activity = 0.05;
            bursty.run(15);
            if (bursty.appliedKbps > 12000) {
                burstsFromCeiling++;
            }
            bursty.activity = 1.0;
            bursty.run(6);
        }
        report("bursty on 4 Mbps (" + burstsFromCeiling + " from top)", bursty);
        check(burstsFromCeiling <= 4, "narrow link retested from the ceiling " + burstsFromCeiling + " times in 12 bursts");

        // A jittery radio link raises the delay threshold instead of the cut count.
        Link radio = new Link(15000);
        radio.rttVarianceMs = 20;
        Random jitter = new Random(3);
        for (int i = 0; i < 240; i++) {
            radio.baseDelayUs = 40000 + jitter.nextInt(30000);
            radio.run(0.5);
        }
        report("radio jitter", radio);
        check(radio.appliedKbps >= 9000, "radio jitter starved the stream: " + radio.appliedKbps);

        // A link that suddenly carries a fraction of the stream lets no frame through
        // whole. The few traces of it that reach the client must be enough.
        Link swamped = new Link(15000);
        swamped.blindToWholeFrameLoss = true;
        swamped.queueLimitMs = 40;
        swamped.run(10);
        swamped.capacityKbps = 2500;
        swamped.run(8);
        report("swamped: 15 Mbps into 2.5 Mbps", swamped);
        check(swamped.wireKbps() <= 2500, "still swamping a 2.5 Mbps link after 8 s: " + swamped.wireKbps());

        // Light use on a link that suddenly carries a fraction of it. What still
        // arrives is a trickle that looks like an idle stream; the controller has to
        // remember that it was not idle a moment ago.
        Link choked = new Link(15000);
        choked.demandKbps = 1650;
        choked.blindToWholeFrameLoss = true;
        choked.queueLimitMs = 40;
        choked.run(10);
        choked.capacityKbps = 500;
        choked.run(8);
        report("light use choked to 0.5 Mbps", choked);
        check(choked.appliedKbps <= 3000, "light use on a choked link kept its budget: " + choked.appliedKbps);

        // The floor holds even on a link that is far too slow.
        Link hopeless = new Link(15000);
        hopeless.capacityKbps = 500;
        hopeless.run(60);
        report("0.5 Mbps link", hopeless);
        check(hopeless.appliedKbps == hopeless.controller.getFloorKbps(), "floor not reached or crossed: " + hopeless.appliedKbps);

        // A ceiling at or under the floor disables adaptation.
        Link tiny = new Link(800);
        tiny.capacityKbps = 300;
        tiny.run(30);
        check(tiny.appliedKbps == 800, "sub-floor ceiling was modified");

        System.out.println("Passed adaptive bitrate checks.");
    }
}
