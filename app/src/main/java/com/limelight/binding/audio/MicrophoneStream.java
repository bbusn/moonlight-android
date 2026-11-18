package com.limelight.binding.audio;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.media.AudioDeviceCallback;
import android.media.AudioDeviceInfo;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioRecord;
import android.media.AudioRecordingConfiguration;
import android.media.MediaRecorder;
import android.media.audiofx.AcousticEchoCanceler;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.Process;
import android.os.SystemClock;

import com.limelight.R;
import com.limelight.nvstream.jni.MoonBridge;

import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.SocketTimeoutException;
import java.util.concurrent.atomic.AtomicInteger;

/** One session owns one capture thread. Off stops AudioRecord and relinquishes the actual mic. */
public final class MicrophoneStream implements AutoCloseable {
    public interface Listener { void changed(int status); }

    // Speech is transparent at this rate; the uncompressed stream is 768 kbit/s.
    private static final int VOICE_BITRATE = 32000;

    private final Context context;
    private final String host;
    private final int port;
    private final byte[] token;
    private final boolean compressed;
    private final Listener listener;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Object wake = new Object();
    private final AtomicInteger revision = new AtomicInteger();
    private final AtomicInteger generation = new AtomicInteger();
    private volatile boolean enabled, visible = true, closed;
    private volatile AudioRecord recorder;
    private volatile boolean silenced;
    private volatile long lastRead;
    private int displayed = -1;
    private final Thread worker;
    private final AudioManager manager;
    private AudioDeviceCallback devices;
    private final Runnable watchdog = new Runnable() {
        @Override public void run() {
            if (closed) { return; }
            if (recorder != null && !silenced && SystemClock.elapsedRealtime() - lastRead > 2000) {
                retry();
            }
            main.postDelayed(this, 500);
        }
    };

    /** Uncompressed voice, which every host with a microphone endpoint accepts. */
    public MicrophoneStream(Context context, String host, int port, String token, Listener listener) {
        this(context, host, port, token, false, listener);
    }

    /** compressed: send Opus instead of raw samples; only for a host that announced it. */
    public MicrophoneStream(Context context, String host, int port, String token, boolean compressed,
                            Listener listener) {
        this.context = context.getApplicationContext();
        this.host = host;
        this.port = port;
        this.token = MicrophoneWire.token(token);
        this.compressed = compressed;
        this.listener = listener;
        manager = (AudioManager) context.getSystemService(Context.AUDIO_SERVICE);
        if (Build.VERSION.SDK_INT >= 23) {
            devices = new AudioDeviceCallback() {
                @Override public void onAudioDevicesAdded(AudioDeviceInfo[] added) { retry(); }
                @Override public void onAudioDevicesRemoved(AudioDeviceInfo[] removed) { retry(); }
            };
            manager.registerAudioDeviceCallback(devices, main);
        }
        worker = new Thread(this::run, "ApolloMicrophone");
        worker.start();
        main.postDelayed(watchdog, 500);
    }

    public void enable(boolean value) {
        enabled = value;
        retry();
    }

    public void visible(boolean value) {
        visible = value;
        retry();
    }

    public void retry() {
        revision.incrementAndGet();
        AudioRecord current = recorder;
        if (current != null) {
            try { current.stop(); } catch (IllegalStateException ignored) {}
        }
        synchronized (wake) { wake.notifyAll(); }
    }

    public boolean permitted() {
        return Build.VERSION.SDK_INT < 23 ||
                context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED;
    }

    private boolean active(int version) {
        return !closed && enabled && visible && revision.get() == version;
    }

    private void publish(int status, int version) {
        main.post(() -> {
            if (!closed && revision.get() == version && displayed != status) {
                displayed = status;
                listener.changed(status);
            }
        });
    }

    private void waitFor(long millis, int version) throws InterruptedException {
        synchronized (wake) {
            if (!closed && revision.get() == version) {
                wake.wait(millis);
            }
        }
    }

    private void run() {
        Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO);
        int failures = 0;
        while (!closed) {
            int version = revision.get();
            try {
                if (!enabled || !visible || !permitted()) {
                    int status = enabled && !permitted() ? R.string.microphone_permission : R.string.microphone_off;
                    publish(status, version);
                    waitFor(1000, version);
                    failures = 0;
                    continue;
                }
                publish(R.string.microphone_reconnecting, version);
                attempt(version);
                failures = 0;
            } catch (SecurityException failure) {
                publish(R.string.microphone_permission, version);
                try { waitFor(1000, version); } catch (InterruptedException ignored) {}
            } catch (Exception failure) {
                publish(R.string.microphone_reconnecting, version);
                long delay = Math.min(5000, 250L << Math.min(failures++, 5));
                try { waitFor(delay, version); } catch (InterruptedException ignored) {}
            }
        }
    }

    private void send(DatagramSocket socket, int type, int epoch, int sequence, short[] pcm) throws Exception {
        byte[] data = MicrophoneWire.packet(token, type, epoch, sequence, pcm);
        socket.send(new DatagramPacket(data, data.length));
    }

    private int receive(DatagramSocket socket, int epoch) throws Exception {
        byte[] bytes = new byte[MicrophoneWire.HEADER + 1];
        DatagramPacket packet = new DatagramPacket(bytes, bytes.length);
        try {
            socket.receive(packet);
            return MicrophoneWire.ack(bytes, packet.getLength(), token, epoch);
        } catch (SocketTimeoutException ignored) {
            return -1;
        }
    }

    private void attempt(int version) throws Exception {
        int epoch = nextGeneration();
        try (DatagramSocket socket = new DatagramSocket()) {
            socket.connect(InetAddress.getByName(host), port);
            socket.setSoTimeout(3);
            try {
                long start = SystemClock.elapsedRealtime();
                int status = 0;
                while (active(version) && SystemClock.elapsedRealtime() - start < 3000) {
                    send(socket, MicrophoneWire.HELLO, epoch, 0, null);
                    status = receive(socket, epoch);
                    if (status == MicrophoneWire.READY || status == MicrophoneWire.STREAMING) { break; }
                    publish(status == MicrophoneWire.BUSY ? R.string.microphone_busy :
                            status == MicrophoneWire.UNAVAILABLE ? R.string.microphone_unavailable :
                            R.string.microphone_reconnecting, version);
                    waitFor(100, version);
                }
                if (!active(version)) { return; }
                if (status != MicrophoneWire.READY && status != MicrophoneWire.STREAMING) {
                    throw new IllegalStateException("Microphone endpoint is not ready");
                }
                capture(socket, epoch, version);
            } finally {
                int muteEpoch = nextGeneration();
                for (int i = 0; i < 3; i++) {
                    try { send(socket, MicrophoneWire.MUTE, muteEpoch, 0, null); } catch (Exception ignored) {}
                }
            }
        }
    }

    private AudioRecord open() {
        if (Build.VERSION.SDK_INT >= 23 &&
                context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            throw new SecurityException("Microphone permission required");
        }
        // Keep the voice intact for the meeting application's own processing.
        // Communication presets can add a second AGC/noise gate before our DSP.
        int[] sources = {MediaRecorder.AudioSource.VOICE_RECOGNITION,
                MediaRecorder.AudioSource.VOICE_COMMUNICATION, MediaRecorder.AudioSource.MIC};
        int[] rates = {48000, 44100, 16000};
        for (int rate : rates) {
            int minimum = AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
            if (minimum <= 0) { continue; }
            for (int source : sources) {
                AudioRecord candidate = null;
                try {
                    candidate = new AudioRecord(source, rate, AudioFormat.CHANNEL_IN_MONO,
                            AudioFormat.ENCODING_PCM_16BIT, Math.max(minimum * 2, rate / 5));
                    if (candidate.getState() == AudioRecord.STATE_INITIALIZED) {
                        candidate.startRecording();
                        if (candidate.getRecordingState() == AudioRecord.RECORDSTATE_RECORDING) { return candidate; }
                    }
                } catch (SecurityException denied) {
                    if (candidate != null) { candidate.release(); }
                    throw denied;
                } catch (IllegalArgumentException | IllegalStateException ignored) {}
                if (candidate != null) { candidate.release(); }
            }
        }
        throw new IllegalStateException("Microphone capture unavailable");
    }

    private int nextGeneration() {
        int epoch = generation.incrementAndGet();
        if (epoch == 0) { epoch = generation.incrementAndGet(); }
        return epoch;
    }

    private void capture(DatagramSocket socket, int epoch, int version) throws Exception {
        AudioRecord input = open();
        AcousticEchoCanceler echo = null;
        recorder = input;
        lastRead = SystemClock.elapsedRealtime();
        silenced = false;
        AudioManager.AudioRecordingCallback callback = null;
        // Without an encoder the voice goes out uncompressed, as before.
        final long encoder = compressed ? MoonBridge.voiceEncoderCreate(VOICE_BITRATE) : 0;
        final byte[] voice = new byte[MicrophoneWire.MAX_VOICE];
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                callback = new AudioManager.AudioRecordingCallback() {
                    @Override public void onRecordingConfigChanged(java.util.List<AudioRecordingConfiguration> configs) {
                        if (Build.VERSION.SDK_INT >= 29) {
                            for (AudioRecordingConfiguration config : configs) {
                                if (config.getClientAudioSessionId() == input.getAudioSessionId()) {
                                    silenced = config.isClientSilenced();
                                }
                            }
                        }
                    }
                };
                input.registerAudioRecordingCallback(context.getMainExecutor(), callback);
                AudioRecordingConfiguration configuration = input.getActiveRecordingConfiguration();
                if (configuration != null) {
                    silenced = configuration.isClientSilenced();
                }
            }
            if (AcousticEchoCanceler.isAvailable()) {
                echo = AcousticEchoCanceler.create(input.getAudioSessionId());
                if (echo != null) { echo.setEnabled(true); }
            }
            short[] buffer = new short[Math.max(160, input.getSampleRate() / 100)];
            MicrophonePcm processor = new MicrophonePcm(input.getSampleRate());
            final int[] sequence = {0};
            final long[] lastAck = {SystemClock.elapsedRealtime()};
            while (active(version)) {
                int length = input.read(buffer, 0, buffer.length);
                if (!active(version)) { break; }
                if (length < 0) { throw new IllegalStateException("Microphone read failed"); }
                if (length == 0) { waitFor(10, version); continue; }
                lastRead = SystemClock.elapsedRealtime();
                processor.feed(buffer, length, samples -> {
                    if (!active(version)) {
                        return;
                    }
                    int size = encoder != 0 ?
                            MoonBridge.voiceEncoderEncode(encoder, samples, samples.length, voice) : -1;
                    if (size > 0) {
                        byte[] data = MicrophoneWire.voice(token, epoch, sequence[0]++, voice, size);
                        socket.send(new DatagramPacket(data, data.length));
                    } else {
                        send(socket, MicrophoneWire.PCM, epoch, sequence[0]++, samples);
                    }
                });
                int ack = receive(socket, epoch);
                if (ack >= 0) {
                    lastAck[0] = SystemClock.elapsedRealtime();
                    publish(silenced || ack == MicrophoneWire.BUSY ? R.string.microphone_busy :
                            ack == MicrophoneWire.STREAMING || ack == MicrophoneWire.READY ? R.string.microphone_on :
                            ack == MicrophoneWire.UNAVAILABLE ? R.string.microphone_unavailable :
                            R.string.microphone_reconnecting, version);
                    if (ack == MicrophoneWire.UNAVAILABLE || ack == MicrophoneWire.BUSY) { return; }
                }
                if (SystemClock.elapsedRealtime() - lastAck[0] > 1500) {
                    throw new IllegalStateException("Microphone acknowledgement timed out");
                }
            }
        } finally {
            recorder = null;
            if (Build.VERSION.SDK_INT >= 29 && callback != null) { input.unregisterAudioRecordingCallback(callback); }
            try { input.stop(); } catch (IllegalStateException ignored) {}
            if (echo != null) { echo.release(); }
            input.release();
            if (encoder != 0) { MoonBridge.voiceEncoderDestroy(encoder); }
        }
    }

    @Override public synchronized void close() {
        if (closed) { return; }
        closed = true;
        retry();
        if (Build.VERSION.SDK_INT >= 23) { manager.unregisterAudioDeviceCallback(devices); }
        main.removeCallbacksAndMessages(null);
    }

    boolean stopped() {
        return !worker.isAlive();
    }

    boolean capturing() {
        return recorder != null;
    }
}
