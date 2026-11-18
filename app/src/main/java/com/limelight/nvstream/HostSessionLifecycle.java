package com.limelight.nvstream;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.CountDownLatch;

/** Register closes before returning to the app list, so a late cancel cannot kill the next launch. */
public final class HostSessionLifecycle {
    private static final Map<String, Ticket> pending = new HashMap<>();

    private HostSessionLifecycle() {}

    public static String hostKey(String uuid, String address) {
        return uuid != null && !uuid.isEmpty() ? "uuid:" + uuid : "address:" + address;
    }

    public static Ticket beginClose(String hostKey) {
        synchronized (pending) {
            Ticket current = pending.get(hostKey);
            if (current != null) return new Ticket(hostKey, current);
            Ticket ticket = new Ticket(hostKey, null);
            pending.put(hostKey, ticket);
            return ticket;
        }
    }

    public static void awaitClose(String hostKey) throws InterruptedException {
        while (true) {
            Ticket ticket;
            synchronized (pending) { ticket = pending.get(hostKey); }
            if (ticket == null) return;
            ticket.await();
        }
    }

    public static final class Ticket {
        private final String hostKey;
        private final Ticket owner;
        private final CountDownLatch done;

        private Ticket(String hostKey, Ticket owner) {
            this.hostKey = hostKey;
            this.owner = owner;
            done = owner == null ? new CountDownLatch(1) : owner.done;
        }

        public boolean isOwner() { return owner == null; }

        public void await() throws InterruptedException { done.await(); }

        public void complete() {
            if (!isOwner()) return;
            synchronized (pending) {
                // A repeated completion must never remove a more recent close operation.
                if (pending.get(hostKey) == this) pending.remove(hostKey);
                done.countDown();
            }
        }
    }
}
