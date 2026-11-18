package com.limelight.binding.video;

import com.limelight.HostCursorController;
import com.limelight.HostShortcuts;
import com.limelight.ui.TouchMode;
import com.limelight.ui.FloatingPosition;
import com.limelight.preferences.PerformanceEstimate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/** Dependency-free regression checks; run with tools/check_custom_features.py. */
public final class FeatureChecks {
    private static int checks;

    private static void check(boolean condition, String message) {
        checks++;
        if (!condition) throw new AssertionError(message);
    }

    private static void queueLifecycle() throws Exception {
        DecoderOutputQueue<Integer> queue = new DecoderOutputQueue<>();
        int first = queue.start();
        queue.offer(first, 10);
        queue.offer(first, 11);
        check(queue.poll(0) == 11, "LFR must present the newest ready frame");
        check(queue.pollDiscarded() == 10, "Older frame must be returned for release");
        check(queue.pollDiscarded() == null, "Never release a frame twice");
        queue.pause();
        queue.offer(first, 12);
        check(queue.poll(0) == null, "Ignore callbacks while the codec is flushing");
        queue.resume(first);
        queue.offer(first, 13);
        check(queue.poll(0) == 13, "Flush/start resumes callbacks");
        int second = queue.start();
        queue.offer(first, 14);
        queue.offer(second, 15);
        check(queue.poll(0) == 15, "Restart must ignore callbacks from the old codec");
        queue.pause();
        queue.resume(first);
        check(!queue.accepts(second), "An old resume barrier must not open a new paused generation");
        queue.resume(second);

        CountDownLatch waiting = new CountDownLatch(1);
        Thread waiter = new Thread(() -> {
            try {
                waiting.countDown();
                queue.poll(5_000_000);
            } catch (InterruptedException e) {
                throw new AssertionError(e);
            }
        });
        waiter.start();
        check(waiting.await(1, TimeUnit.SECONDS), "Consumer starts");
        queue.pause();
        waiter.join(1000);
        check(!waiter.isAlive(), "Pausing wakes a waiting consumer during shutdown");
    }

    private static void concurrentFrameOwnership() throws Exception {
        DecoderOutputQueue<Integer> queue = new DecoderOutputQueue<>();
        int generation = queue.start();
        int frames = 10000;
        Thread producer = new Thread(() -> {
            for (int i = 0; i < frames; i++) queue.offer(generation, i);
        });
        producer.start();
        Set<Integer> released = new HashSet<>();
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (released.size() < frames && System.nanoTime() < deadline) {
            Integer frame = queue.poll(1000);
            if (frame != null) check(released.add(frame), "A presented frame has a single owner");
            while ((frame = queue.pollDiscarded()) != null) {
                check(released.add(frame), "A discarded frame has a single owner");
            }
        }
        producer.join(1000);
        check(released.size() == frames, "Every accepted frame is presented or released, even under backlog");
    }

    private static final class CursorFixture implements HostCursorController.Store, HostCursorController.Link {
        boolean hidden;
        boolean supported = true;
        boolean writable = true;
        final List<Integer> keys = new ArrayList<>();
        final List<Integer> directions = new ArrayList<>();
        final List<Integer> modifiers = new ArrayList<>();
        public boolean isHidden() { return hidden; }
        public boolean setHidden(boolean value) { if (!writable) return false; hidden = value; return true; }
        public boolean isSupportedAndConnected() { return supported; }
        public void sendKey(short key, byte direction, byte modifier) {
            keys.add((int) key); directions.add((int) direction); modifiers.add((int) modifier);
        }
    }

    private static void cursorLifecycle() {
        CursorFixture state = new CursorFixture();
        HostCursorController cursor = new HostCursorController(true, state, state);
        cursor.onConnected(); cursor.onConnected();
        check(state.hidden && state.keys.size() == 8, "Hide once and remember the host state");
        check(state.keys.get(3) == 0x4E && state.modifiers.get(3) == 7, "N is sent with Ctrl+Alt+Shift held");
        check(state.keys.get(7) == 0xA2 && state.modifiers.get(7) == 0 && state.directions.get(7) == 4,
                "All modifier keys are released in reverse order");
        check(cursor.onStopping(), "Normal stop restores the host cursor");
        check(!cursor.onStopping(), "Repeated stop must not invert the cursor again");
        check(state.hidden, "Keep the recovery record until restoration has left the input queue");
        cursor.onRestoreSent();
        check(!state.hidden && state.keys.size() == 16, "Restoration clears the record");

        CursorFixture lost = new CursorFixture();
        HostCursorController disconnected = new HostCursorController(true, lost, lost);
        disconnected.onConnected();
        disconnected.onConnectionLost();
        check(!disconnected.onStopping() && lost.hidden && lost.keys.size() == 8,
                "A dropped connection retains recovery state without injecting keys");
        new HostCursorController(false, lost, lost).onConnected();
        check(!lost.hidden && lost.keys.size() == 16, "The next connection repairs an interrupted stream");

        CursorFixture race = new CursorFixture();
        HostCursorController interruptedRestore = new HostCursorController(true, race, race);
        interruptedRestore.onConnected();
        interruptedRestore.onStopping();
        interruptedRestore.onConnectionLost();
        interruptedRestore.onRestoreSent();
        check(race.hidden, "A disconnect during restoration must preserve recovery state");

        CursorFixture unsupported = new CursorFixture();
        unsupported.supported = false;
        new HostCursorController(true, unsupported, unsupported).onConnected();
        check(unsupported.keys.isEmpty(), "Never send the shortcut to NVIDIA GameStream");
        CursorFixture unwritable = new CursorFixture();
        unwritable.writable = false;
        new HostCursorController(true, unwritable, unwritable).onConnected();
        check(unwritable.keys.isEmpty(), "Do not hide a cursor whose recovery record cannot be saved");
    }

    private static void metricsAndEstimate() {
        StreamStatsSnapshot stats = new StreamStatsSnapshot(2000, 5_000_000, 120, 120, 6, 4, 21, 7);
        check(stats.videoMbps == 20, "Mbps uses actual bytes and elapsed seconds");
        check(stats.renderedFps == 60, "FPS uses rendered frames, not requested FPS");
        check(Math.abs(stats.droppedPercent - 8.3333) < 0.001, "Drops include both network and decoder losses");
        check(stats.decodeMs == 3, "Decode time uses the timed output sample count");
        StreamStatsSnapshot empty = new StreamStatsSnapshot(0, 0, 0, 0, 0, 0, 0, 0);
        check(empty.videoMbps == 0 && empty.renderedFps == 0 && Float.isNaN(empty.decodeMs),
                "Empty measurements must not fabricate latency or divide by zero");
        PerformanceEstimate low = new PerformanceEstimate(1280, 720, 30, 5000, false);
        PerformanceEstimate medium = new PerformanceEstimate(1920, 1080, 60, 20000, false);
        PerformanceEstimate high = new PerformanceEstimate(3840, 2160, 120, 80000, true);
        check(low.position < medium.position && medium.position < high.position,
                "The quality/cost gauge increases with resolution, motion quality and bitrate");
        check(low.load == 0 && medium.load == 1 && high.load == 2, "Load labels distinguish stream costs");
        check(new PerformanceEstimate(1, 1, 1, 1, false).position == 0, "Gauge clamps at zero");
        check(new PerformanceEstimate(Integer.MAX_VALUE, Integer.MAX_VALUE, 1000, 150000, true).position == 100,
                "Extreme stream dimensions cannot overflow the gauge");
    }

    private static void floatingControls() {
        check(TouchMode.read(null, true) == TouchMode.TRACKPAD, "Preserve legacy trackpad default");
        check(TouchMode.read(null, false) == TouchMode.DIRECT, "Preserve legacy direct-touch default");
        check(TouchMode.read("future", false) == TouchMode.DIRECT, "Recover unknown persisted modes");
        for (TouchMode mode : TouchMode.values()) {
            check(TouchMode.read(mode.name(), false) == mode, "Every touch mode round trips");
        }
        check(TouchMode.TRACKPAD_NATURAL.isTrackpad() && !TouchMode.MULTI_TOUCH.isTrackpad(), "Mode semantics");
        check(FloatingPosition.fraction(700, 500) == 1, "Dragging stays within the right edge");
        check(FloatingPosition.fraction(-50, 500) == 0, "Dragging stays within the left edge");
        check(FloatingPosition.fraction(0, 0) == 0, "No division by zero on tiny windows");
        check(FloatingPosition.pixels(Float.NaN, 500, .25f) == 125, "Repair corrupt saved positions");
        check(FloatingPosition.pixels(.75f, 1000, 0) == 750, "Resizing retains relative position");
        check(FloatingPosition.clamp(Float.NaN, 100) == 0, "Ignore invalid drag coordinates");

        CursorFixture fixture = new CursorFixture();
        HostCursorController cursor = new HostCursorController(false, fixture, fixture);
        cursor.onConnected();
        check(cursor.isVisible() && cursor.setVisible(false) && fixture.hidden, "Menu hides host cursor");
        check(!cursor.isVisible() && cursor.setVisible(true) && !fixture.hidden, "Menu restores host cursor");
        int sent = fixture.keys.size();
        check(cursor.setVisible(true) && fixture.keys.size() == sent, "Repeated cursor selection is idempotent");
        cursor.setVisible(false);
        check(cursor.onStopping(), "Closing stream restores a cursor hidden from the menu");
        cursor.onRestoreSent();
        check(!fixture.hidden && !cursor.setVisible(false), "A stopped session cannot hide the cursor");

        CursorFixture windows = new CursorFixture();
        HostShortcuts.taskManager(windows, false);
        check(windows.keys.size() == 6, "Windows task manager chord presses and releases all three keys");
        check(windows.keys.get(2) == 27, "Windows task manager uses Escape");
        check(windows.keys.get(3) == 27 && windows.modifiers.get(5) == 0,
                "Windows chord releases in reverse order with no modifiers left down");
        CursorFixture nativeHost = new CursorFixture();
        HostShortcuts.taskManager(nativeHost, true);
        check(nativeHost.keys.size() == 8, "Native task manager chord releases all four keys");
        check(nativeHost.keys.get(3) == 84, "Apollo native monitor uses reserved T shortcut");
        check(nativeHost.keys.get(4) == 84 && nativeHost.modifiers.get(7) == 0,
                "Native chord releases in reverse order with no modifiers left down");
    }

    private static void framePacing() {
        check(FramePacing.balancedCapacity(60, 60) == 60 && !FramePacing.balancedLosesFrames(60, 60),
                "One frame per refresh shows a 60 FPS stream on a 60 Hz display");
        check(!FramePacing.balancedLosesFrames(60, 120) && !FramePacing.balancedLosesFrames(120, 120)
                && !FramePacing.balancedLosesFrames(30, 60), "Whole multiples lose nothing");
        check(FramePacing.balancedCapacity(60, 144) == 72 && !FramePacing.balancedLosesFrames(60, 144),
                "A display fast enough to skip refreshes still shows every frame");
        check(FramePacing.balancedCapacity(90, 60) == 60 && FramePacing.balancedLosesFrames(90, 60)
                && FramePacing.balancedLosesFrames(120, 60), "A 60 Hz display holds a faster stream at 60");
        check(FramePacing.balancedCapacity(90, 120) == 60 && FramePacing.balancedLosesFrames(90, 120),
                "90 FPS on 120 Hz is shown every other refresh");
        check(FramePacing.balancedCapacity(60, 90) == 45 && FramePacing.balancedLosesFrames(60, 90),
                "60 FPS on a 90 Hz display loses a quarter of its frames");
        check(!FramePacing.balancedLosesFrames(60, 59), "A display reported at 59 Hz is a 60 Hz one");
        check(FramePacing.fasterThanDisplay(90, 60) && FramePacing.fasterThanDisplay(120, 90)
                && !FramePacing.fasterThanDisplay(90, 120) && !FramePacing.fasterThanDisplay(60, 59),
                "Faster than the display only beyond the usual rounding");
        check(FramePacing.balancedCapacity(0, 60) == 0 && FramePacing.balancedCapacity(60, 0) == 0, "Unknown rates divide nothing");
    }

    public static void main(String[] args) throws Exception {
        queueLifecycle();
        framePacing();
        concurrentFrameOwnership();
        cursorLifecycle();
        metricsAndEstimate();
        floatingControls();
        System.out.println("Passed " + checks + " assertions: callback ownership/recovery, frame pacing, cursor lifecycle, statistics and estimates.");
    }
}
