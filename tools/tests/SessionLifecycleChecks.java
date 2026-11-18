import com.limelight.nvstream.HostSessionLifecycle;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

public final class SessionLifecycleChecks {
    private static void check(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }

    private static Thread reopen(String host, CountDownLatch entered, CountDownLatch launched) {
        Thread thread = new Thread(() -> {
            entered.countDown();
            try {
                HostSessionLifecycle.awaitClose(host);
                launched.countDown();
            } catch (InterruptedException expected) {
                Thread.currentThread().interrupt();
            }
        });
        thread.setDaemon(true);
        thread.start();
        return thread;
    }

    public static void main(String[] args) throws Exception {
        String host = HostSessionLifecycle.hostKey("host-1", "192.0.2.1");
        check(host.equals(HostSessionLifecycle.hostKey("host-1", "192.0.2.2")), "UUID gates the same host across address changes");
        HostSessionLifecycle.Ticket close = HostSessionLifecycle.beginClose(host);
        HostSessionLifecycle.Ticket duplicate = HostSessionLifecycle.beginClose(host);
        check(close.isOwner() && !duplicate.isOwner(), "Only one cancel request owns a close operation");
        CountDownLatch entered = new CountDownLatch(1), launched = new CountDownLatch(1);
        Thread launch = reopen(host, entered, launched);
        check(entered.await(1, TimeUnit.SECONDS), "Launch worker started");
        check(!launched.await(40, TimeUnit.MILLISECONDS), "A reopen cannot pass an unfinished cancel");
        duplicate.complete();
        check(!launched.await(40, TimeUnit.MILLISECONDS), "A duplicate request cannot unblock a reopen");
        CountDownLatch otherEntered = new CountDownLatch(1), otherLaunched = new CountDownLatch(1);
        Thread other = reopen("other-host", otherEntered, otherLaunched);
        check(otherLaunched.await(1, TimeUnit.SECONDS), "A close never blocks unrelated PCs");
        close.complete();
        check(launched.await(1, TimeUnit.SECONDS), "Reopen proceeds immediately after cancel acknowledgement");
        launch.join(); other.join();

        HostSessionLifecycle.Ticket second = HostSessionLifecycle.beginClose(host);
        close.complete();
        CountDownLatch enteredAgain = new CountDownLatch(1), launchedAgain = new CountDownLatch(1);
        Thread next = reopen(host, enteredAgain, launchedAgain);
        check(enteredAgain.await(1, TimeUnit.SECONDS), "Next launch worker started");
        check(!launchedAgain.await(40, TimeUnit.MILLISECONDS), "A stale completion cannot clear a newer close");
        second.complete();
        check(launchedAgain.await(1, TimeUnit.SECONDS), "The new close releases its own launch");
        next.join();

        HostSessionLifecycle.Ticket interruptedClose = HostSessionLifecycle.beginClose(host);
        AtomicBoolean interrupted = new AtomicBoolean();
        CountDownLatch waiting = new CountDownLatch(1);
        Thread cancelled = new Thread(() -> {
            waiting.countDown();
            try { HostSessionLifecycle.awaitClose(host); }
            catch (InterruptedException expected) { interrupted.set(true); }
        });
        cancelled.setDaemon(true);
        cancelled.start(); waiting.await(); cancelled.interrupt(); cancelled.join(1000);
        check(interrupted.get() && !cancelled.isAlive(), "A cancelled queued launch stops waiting without launching");
        interruptedClose.complete();
        HostSessionLifecycle.awaitClose(host);
        System.out.println("PASS: deduplication, close/reopen ordering, independent hosts, stale completion and interrupted launch.");
    }
}
