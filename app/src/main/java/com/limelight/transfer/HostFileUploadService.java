package com.limelight.transfer;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.OpenableColumns;
import android.widget.Toast;

import com.limelight.Game;
import com.limelight.LimeLog;
import com.limelight.R;
import com.limelight.binding.PlatformBinding;
import com.limelight.nvstream.http.ComputerDetails;
import com.limelight.nvstream.http.NvHTTP;

import org.json.JSONObject;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.util.UUID;

import okhttp3.Call;
import okhttp3.OkHttpClient;
import okhttp3.Response;

/**
 * Sends one file to the host's Downloads folder, independent of the video
 * Activity's lifecycle: the stream may stop while the file is still on its way.
 *
 * The host takes a file as a sequence of requests of at most CHUNK bytes. Each
 * is acknowledged with the number of bytes it now holds, which is where a
 * transfer resumes after a network error.
 */
public final class HostFileUploadService extends Service {
    public static final String EXTRA_TRANSFER_ID = "TransferId";

    private static final int NOTIFICATION = 7302;
    private static final String CHANNEL = "host-uploads";
    // The host's HTTPS server holds a whole request in memory and caps it at 256 KiB.
    static final int CHUNK = 192 * 1024;
    private static final int MAX_RETRIES = 8;

    /** The host answered, and its answer will not change by asking again. */
    private static final class Refused extends IOException {
        final int status;
        final String reason;

        Refused(int status, String reason) {
            super("HTTP " + status + " " + reason);
            this.status = status;
            this.reason = reason;
        }
    }

    private final Handler main = new Handler(Looper.getMainLooper());
    private volatile boolean cancelled;
    private volatile Call call;
    private Thread worker;
    private NotificationManager notifications;

    @Override
    public void onCreate() {
        super.onCreate();
        notifications = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (Build.VERSION.SDK_INT >= 26) {
            notifications.createNotificationChannel(new NotificationChannel(CHANNEL,
                    getString(R.string.floating_upload), NotificationManager.IMPORTANCE_LOW));
        }
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent == null) {
            stopSelf();
            return START_NOT_STICKY;
        }
        if ("cancel".equals(intent.getAction())) {
            cancel();
            if (worker == null) {
                stopSelf();
            }
            return START_NOT_STICKY;
        }
        if (worker != null) {
            // One file at a time; the menu entry can simply be used again afterwards.
            return START_NOT_STICKY;
        }
        cancelled = false;
        startForeground(NOTIFICATION, notification(getString(R.string.floating_upload), true, 0, 0).build());
        worker = new Thread(() -> transfer(intent), "Moonlight host upload");
        worker.start();
        return START_NOT_STICKY;
    }

    private void cancel() {
        cancelled = true;
        Call active = call;
        if (active != null) {
            active.cancel();
        }
        if (worker != null) {
            worker.interrupt();
        }
    }

    private Notification.Builder notification(String title, boolean ongoing, long done, long total) {
        Notification.Builder builder = Build.VERSION.SDK_INT >= 26 ?
                new Notification.Builder(this, CHANNEL) : new Notification.Builder(this);
        builder.setSmallIcon(ongoing ? android.R.drawable.stat_sys_upload : android.R.drawable.stat_sys_upload_done)
                .setContentTitle(title).setOnlyAlertOnce(true).setOngoing(ongoing).setAutoCancel(!ongoing);
        if (ongoing) {
            builder.setProgress(1000, total > 0 ? (int) (done * 1000.0 / total) : 0, total <= 0);
            Intent stop = new Intent(this, HostFileUploadService.class).setAction("cancel");
            builder.addAction(new Notification.Action.Builder(android.R.drawable.ic_menu_close_clear_cancel,
                    getString(android.R.string.cancel), PendingIntent.getService(this, 1, stop,
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE)).build());
        }
        return builder;
    }

    private void finish(Notification last) {
        if (Build.VERSION.SDK_INT >= 24) {
            stopForeground(STOP_FOREGROUND_DETACH);
            notifications.notify(NOTIFICATION, last);
        } else {
            // Before Android 7, stopping a service always cancels its foreground notification.
            stopForeground(true);
            notifications.notify("completed", NOTIFICATION, last);
        }
    }

    // The stream is full screen and its notifications are silent, so say it on screen too.
    private void toast(String text) {
        main.post(() -> Toast.makeText(getApplicationContext(), text, Toast.LENGTH_LONG).show());
    }

    private static String body(Response response) throws IOException {
        if (response.body() == null) {
            return "";
        }
        String text = response.body().string();
        if (text.length() > 65536) {
            throw new IOException("Oversized reply");
        }
        return text;
    }

    /** Sends one chunk until the host has it; returns the host's acknowledgement. */
    private JSONObject send(NvHTTP http, OkHttpClient client, String id, String name, long size,
                            long offset, byte[] data, int length, boolean last) throws Exception {
        for (int attempt = 0; ; attempt++) {
            if (cancelled) {
                throw new InterruptedIOException();
            }
            try {
                call = http.fileUploadChunk(client, id, name, size, offset, data, length, last);
                try (Response response = call.execute()) {
                    String text = body(response);
                    if (response.code() == 200) {
                        return new JSONObject(text);
                    }
                    JSONObject error = text.startsWith("{") ? new JSONObject(text) : new JSONObject();
                    if (response.code() == 409 && error.optLong("received", -1) == offset + length && !last) {
                        // The host has this chunk already: its first acknowledgement was lost.
                        return error.put("state", "receiving");
                    }
                    if (response.code() >= 500 && response.code() != 500 && response.code() != 503 && response.code() != 507) {
                        throw new IOException("HTTP " + response.code());
                    }
                    throw new Refused(response.code(), error.optString("error", ""));
                }
            } catch (Refused refusal) {
                throw refusal;
            } catch (IOException error) {
                if (cancelled || attempt >= MAX_RETRIES) {
                    throw error;
                }
                Thread.sleep(Math.min(5000, 500L * (attempt + 1)));
            }
        }
    }

    private static int fill(InputStream input, byte[] buffer) throws IOException {
        int length = 0;
        while (length < buffer.length) {
            int count = input.read(buffer, length, buffer.length - length);
            if (count < 0) {
                break;
            }
            length += count;
        }
        return length;
    }

    private void transfer(Intent intent) {
        String name = null;
        NvHTTP http = null;
        OkHttpClient client = null;
        // Chosen by the caller when it wants to recognise this transfer, as the tests do.
        String id = intent.getStringExtra(EXTRA_TRANSFER_ID);
        if (id == null) {
            id = UUID.randomUUID().toString();
        }
        boolean started = false, done = false;
        try {
            Uri source = intent.getData();
            byte[] cert = intent.getByteArrayExtra(Game.EXTRA_SERVER_CERT);
            if (source == null || cert == null) {
                throw new IOException("Nothing to send");
            }
            long size = -1;
            try (Cursor row = getContentResolver().query(source,
                    new String[]{OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE}, null, null, null)) {
                if (row != null && row.moveToFirst()) {
                    name = row.getString(0);
                    if (!row.isNull(1)) {
                        size = row.getLong(1);
                    }
                }
            } catch (RuntimeException ignored) {
                // A provider that will not describe the file can still hand over its bytes.
            }
            if (name == null || name.trim().isEmpty()) {
                name = source.getLastPathSegment();
            }
            if (name == null || name.trim().isEmpty()) {
                name = "fichier";
            }
            if (size < 0 && "file".equals(source.getScheme()) && source.getPath() != null) {
                size = new java.io.File(source.getPath()).length();
            }
            final String shown = name;
            notifications.notify(NOTIFICATION, notification(shown, true, 0, size).build());
            toast(getString(R.string.floating_upload_sending, shown));

            X509Certificate certificate = (X509Certificate) CertificateFactory.getInstance("X.509")
                    .generateCertificate(new ByteArrayInputStream(cert));
            http = new NvHTTP(new ComputerDetails.AddressTuple(intent.getStringExtra(Game.EXTRA_HOST),
                    intent.getIntExtra(Game.EXTRA_PORT, NvHTTP.DEFAULT_HTTP_PORT)),
                    intent.getIntExtra(Game.EXTRA_HTTPS_PORT, 0), intent.getStringExtra(Game.EXTRA_UNIQUEID),
                    certificate, PlatformBinding.getCryptoProvider(this));
            client = http.fileTransferClient();

            String hostName = shown;
            try (InputStream input = getContentResolver().openInputStream(source)) {
                if (input == null) {
                    throw new IOException("Unreadable file");
                }
                // One chunk is read ahead, so the last one can be marked as such.
                byte[] current = new byte[CHUNK], next = new byte[CHUNK];
                int length = fill(input, current);
                long offset = 0, lastNotification = 0;
                while (true) {
                    int nextLength = fill(input, next);
                    boolean last = nextLength == 0;
                    started = true;
                    JSONObject reply = send(http, client, id, shown, size, offset, current, length, last);
                    offset += length;
                    hostName = reply.optString("name", hostName);
                    if (last) {
                        if (!"done".equals(reply.optString("state"))) {
                            throw new IOException("Host did not publish the file");
                        }
                        break;
                    }
                    byte[] swap = current;
                    current = next;
                    next = swap;
                    length = nextLength;
                    long now = SystemClock.elapsedRealtime();
                    if (now - lastNotification > 400) {
                        notifications.notify(NOTIFICATION, notification(shown, true, offset, size).build());
                        lastNotification = now;
                    }
                }
            }
            done = true;
            String message = getString(R.string.floating_upload_done, hostName);
            finish(notification(message, false, 0, 0).build());
            toast(message);
        } catch (Exception error) {
            LimeLog.warning("Host upload failed: " + error.getClass().getSimpleName() +
                    (error instanceof Refused ? " " + error.getMessage() : ""));
            if (!cancelled) {
                boolean permission = error instanceof Refused && ((Refused) error).status == 403;
                String message = getString(permission ? R.string.floating_upload_permission : R.string.floating_upload_failed);
                finish(notification(name == null ? getString(R.string.floating_upload) : name, false, 0, 0)
                        .setSmallIcon(android.R.drawable.stat_notify_error).setContentText(message).build());
                toast(message);
            }
        } finally {
            Thread.interrupted();
            if (http != null && client != null && started && !done) {
                // Let the host drop the partial file now instead of at its timeout.
                try (Response ignored = http.fileUploadDiscard(client, id).execute()) {
                } catch (Exception ignored) {
                }
            }
            if (cancelled) {
                stopForeground(true);
                notifications.cancel(NOTIFICATION);
            }
            stopSelf();
        }
    }

    @Override
    public void onDestroy() {
        cancel();
        super.onDestroy();
    }

    @Override
    public void onTimeout(int startId, int type) {
        cancel();
        stopSelf();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
