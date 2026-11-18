package com.limelight.binding.video;

import java.util.ArrayDeque;
import java.util.concurrent.TimeUnit;

/** Owns callback generations and keeps at most one frame ready for presentation. */
final class DecoderOutputQueue<T> {
    private final ArrayDeque<T> ready = new ArrayDeque<>();
    private final ArrayDeque<T> discarded = new ArrayDeque<>();
    private int generation;
    private boolean accepting;

    synchronized int start() {
        clear();
        accepting = true;
        return ++generation;
    }

    synchronized boolean accepts(int token) {
        return accepting && token == generation;
    }

    synchronized void offer(int token, T buffer) {
        if (!accepts(token)) {
            return; // flush/stop/reset takes ownership of these invalidated buffers
        }
        while (!ready.isEmpty()) {
            discarded.addLast(ready.removeFirst());
        }
        ready.addLast(buffer);
        notifyAll();
    }

    synchronized T poll(long timeoutUs) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.MICROSECONDS.toNanos(timeoutUs);
        while (ready.isEmpty() && accepting && timeoutUs > 0) {
            long remaining = deadline - System.nanoTime();
            if (remaining <= 0) {
                break;
            }
            TimeUnit.NANOSECONDS.timedWait(this, remaining);
        }
        return ready.pollFirst();
    }

    synchronized T pollDiscarded() {
        return discarded.pollFirst();
    }

    synchronized int pause() {
        accepting = false;
        clear();
        notifyAll();
        return generation;
    }

    synchronized void resume(int token) {
        if (token == generation) {
            accepting = true;
        }
    }

    private void clear() {
        ready.clear();
        discarded.clear();
    }
}
