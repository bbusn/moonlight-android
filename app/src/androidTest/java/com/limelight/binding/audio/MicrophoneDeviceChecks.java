package com.limelight.binding.audio;

import android.app.Instrumentation;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.os.SystemClock;
import android.view.View;
import android.widget.Switch;
import com.limelight.FloatingMenuPreview;
import com.limelight.R;
import com.limelight.ui.FloatingMenu;
import com.limelight.ui.TouchMode;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicBoolean;
import java.io.File;
import java.io.FileOutputStream;

public final class MicrophoneDeviceChecks {
    public static void verifyWindowsUDP(Instrumentation instrumentation, android.os.Bundle arguments) throws Exception {
        String address = arguments.getString("microphoneHost");
        int port = Integer.parseInt(arguments.getString("microphonePort","49998"));
        check(address != null && !address.isEmpty(),"Explicit Windows test host required");
        // microphoneCodec=opus sends the same tone compressed by the app's own encoder.
        boolean compressed = "opus".equals(arguments.getString("microphoneCodec"));
        long encoder = compressed ? com.limelight.nvstream.jni.MoonBridge.voiceEncoderCreate(32000) : 0;
        check(!compressed || encoder != 0,"Opus encoder available on this device");
        byte[] voice = new byte[MicrophoneWire.MAX_VOICE];
        AtomicInteger voiceBytes = new AtomicInteger();
        byte[] token = MicrophoneWire.token("00112233445566778899aabbccddeeff");
        try (DatagramSocket socket = new DatagramSocket()) {
            socket.connect(InetAddress.getByName(address),port);
            socket.setSoTimeout(100);
            byte[] reply = new byte[41];
            boolean ready = false;
            for (int n=0; n<50 && !ready; ++n) {
                byte[] hello = MicrophoneWire.packet(token,MicrophoneWire.HELLO,1,0,null);
                socket.send(new DatagramPacket(hello,hello.length));
                DatagramPacket ack = new DatagramPacket(reply,reply.length);
                try {
                    socket.receive(ack);
                    int state = MicrophoneWire.ack(reply,ack.getLength(),token,1);
                    ready = state == MicrophoneWire.READY || state == MicrophoneWire.STREAMING;
                } catch (java.net.SocketTimeoutException ignored) {}
            }
            check(ready,"Windows driver acknowledged readiness");
            socket.setSoTimeout(20);
            MicrophonePcm processor = new MicrophonePcm(48000);
            AtomicInteger sequence = new AtomicInteger();
            int streaming = 0;
            long start = SystemClock.elapsedRealtime();
            for (int tick=0; tick<200; ++tick) {
                short[] input = new short[480];
                for (int i=0; i<input.length; ++i) {
                    input[i] = (short)(4000*Math.sin(2*Math.PI*440*(tick*480+i)/48000.0));
                }
                processor.feed(input,input.length,pcm -> {
                    byte[] bytes;
                    if (compressed) {
                        int size = com.limelight.nvstream.jni.MoonBridge.voiceEncoderEncode(encoder,pcm,pcm.length,voice);
                        check(size > 0 && size <= MicrophoneWire.MAX_VOICE,"Opus frame fits the wire");
                        voiceBytes.addAndGet(size);
                        bytes = MicrophoneWire.voice(token,1,sequence.getAndIncrement(),voice,size);
                    } else {
                        bytes = MicrophoneWire.packet(token,MicrophoneWire.PCM,1,sequence.getAndIncrement(),pcm);
                    }
                    socket.send(new DatagramPacket(bytes,bytes.length));
                });
                if (sequence.get() > 0) {
                    DatagramPacket ack = new DatagramPacket(reply,reply.length);
                    try {
                        socket.receive(ack);
                        int state = MicrophoneWire.ack(reply,ack.getLength(),token,1);
                        if (state == MicrophoneWire.STREAMING) { ++streaming; }
                        check(state != MicrophoneWire.UNAVAILABLE && state != MicrophoneWire.BUSY,
                                "Windows driver remained available during UDP capture");
                    } catch (java.net.SocketTimeoutException ignored) {}
                }
                long remaining = start+(tick+1)*10-SystemClock.elapsedRealtime();
                if (remaining > 0) { SystemClock.sleep(remaining); }
            }
            for (int i=0; i<3; ++i) {
                byte[] mute = MicrophoneWire.packet(token,MicrophoneWire.MUTE,2,0,null);
                socket.send(new DatagramPacket(mute,mute.length));
            }
            check(sequence.get() >= 195 && streaming >= 100,
                    compressed ? "Android Opus reached the real Windows driver" : "Android PCM reached the real Windows driver");
            // A tone at 32 kbit/s is about 40 bytes per 10 ms frame; raw samples are 960.
            check(!compressed || voiceBytes.get() / sequence.get() < 120,"Compressed voice is a fraction of the raw size");
        } finally {
            if (encoder != 0) { com.limelight.nvstream.jni.MoonBridge.voiceEncoderDestroy(encoder); }
        }
    }
    public static void verifyPermissionDenied(Instrumentation instrumentation) throws Exception {
        AtomicInteger status = new AtomicInteger();
        try (Host host = new Host(); MicrophoneStream stream = new MicrophoneStream(
                instrumentation.getTargetContext(),"127.0.0.1",host.socket.getLocalPort(),
                "000102030405060708090a0b0c0d0e0f",status::set)) {
            check(!stream.permitted(),"Permission must be revoked before this test");
            stream.enable(true);
            await(() -> status.get() == R.string.microphone_permission,2500,"Denied permission is visible");
            SystemClock.sleep(500);
            check(!stream.capturing() && host.frames.get() == 0,"Denied permission never captures or sends voice");
            stream.enable(false);
            await(() -> status.get() == R.string.microphone_off,2000,"Denied permission does not prevent switching off");
            stream.close();
            await(stream::stopped,2000,"Permission failure leaves no worker behind");
        }
    }
    private static void check(boolean valid, String message) {
        if (!valid) { throw new AssertionError(message); }
    }
    private static void await(java.util.function.BooleanSupplier predicate, long timeout, String message) {
        long until = SystemClock.elapsedRealtime() + timeout;
        while (!predicate.getAsBoolean() && SystemClock.elapsedRealtime() < until) {
            SystemClock.sleep(20);
        }
        check(predicate.getAsBoolean(), message);
    }
    private static final class Host implements AutoCloseable {
        final DatagramSocket socket;
        final Thread thread;
        final AtomicInteger frames = new AtomicInteger();
        volatile boolean closed, acknowledge = true, available = true;
        Host() throws Exception {
            socket = new DatagramSocket(0, InetAddress.getByName("127.0.0.1"));
            socket.setSoTimeout(100);
            thread = new Thread(this::run, "MicrophoneTestHost");
            thread.start();
        }
        void run() {
            while (!closed) {
                try {
                    byte[] bytes = new byte[1200];
                    DatagramPacket packet = new DatagramPacket(bytes,bytes.length);
                    socket.receive(packet);
                    if (packet.getLength() < 40) { continue; }
                    int kind = bytes[5];
                    if (kind == MicrophoneWire.PCM) { frames.incrementAndGet(); }
                    if (!acknowledge) { continue; }
                    byte[] ack = Arrays.copyOf(bytes,40);
                    ack[5] = MicrophoneWire.ACK;
                    int status = available ? (kind == MicrophoneWire.PCM ?
                            MicrophoneWire.STREAMING : MicrophoneWire.READY) : MicrophoneWire.UNAVAILABLE;
                    ByteBuffer.wrap(ack).putInt(32,status);
                    socket.send(new DatagramPacket(ack,ack.length,packet.getSocketAddress()));
                } catch (Exception error) {
                    if (closed) { return; }
                }
            }
        }
        public void close() throws Exception {
            closed = true;
            socket.close();
            thread.join(1000);
            check(!thread.isAlive(),"Fixture host stopped");
        }
    }
    private static void screenshot(Instrumentation instrumentation, FloatingMenuPreview activity, String name) throws Exception {
        final Bitmap[] bitmap = new Bitmap[1];
        instrumentation.runOnMainSync(() -> {
            View status = activity.menu.findViewById(R.id.floatingMicrophoneStatus);
            android.graphics.Rect visible = new android.graphics.Rect();
            check(status.getGlobalVisibleRect(visible) && visible.height() == status.getHeight(),
                    "Microphone status must be fully visible without scrolling");
            View root = activity.getWindow().getDecorView();
            bitmap[0] = Bitmap.createBitmap(root.getWidth(),root.getHeight(),Bitmap.Config.ARGB_8888);
            root.draw(new Canvas(bitmap[0]));
        });
        File path = new File(activity.getExternalFilesDir(null),name);
        try (FileOutputStream file = new FileOutputStream(path)) {
            bitmap[0].compress(Bitmap.CompressFormat.PNG,100,file);
        }
        bitmap[0].recycle();
    }
    public static void verify(Instrumentation instrumentation) throws Exception {
        Intent intent = new Intent(instrumentation.getTargetContext(),FloatingMenuPreview.class);
        intent.putExtra("locale","fr");
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        FloatingMenuPreview activity = (FloatingMenuPreview)instrumentation.startActivitySync(intent);
        AtomicInteger status = new AtomicInteger();
        AtomicBoolean wanted = new AtomicBoolean();
        MicrophoneStream stream = null;
        try (Host host = new Host()) {
            host.available = false;
            stream = new MicrophoneStream(activity,"127.0.0.1",host.socket.getLocalPort(),
                    "000102030405060708090a0b0c0d0e0f",value -> {
                        status.set(value);
                        activity.menu.setMicrophone(true,wanted.get(),value);
                    });
            MicrophoneStream microphone = stream;
            check(microphone.permitted(),"Fixture requires microphone permission");
            instrumentation.runOnMainSync(() -> {
                activity.menu.setListener(new FloatingMenu.Listener() {
                    public void onMenuChanged(boolean open) {}
                    public void onTaskManager() {}
                    public void onCursorChanged(boolean visible) {}
                    public void onTouchChanged(TouchMode mode) {}
                    public void onMicrophoneChanged(boolean enabled) {
                        wanted.set(enabled);
                        microphone.enable(enabled);
                        activity.menu.setMicrophone(true,enabled, enabled ?
                                R.string.microphone_reconnecting : R.string.microphone_off);
                    }
                    public void onMicrophoneRetry() { microphone.retry(); }
                });
                activity.menu.setMicrophone(true,false,R.string.microphone_off);
                activity.menu.show();
                ((Switch)activity.menu.findViewById(R.id.floatingMicrophone)).setChecked(true);
            });
            await(() -> status.get() == R.string.microphone_unavailable,4000,"Missing driver is visible");
            check(!microphone.capturing() && host.frames.get() == 0,"Missing endpoint never holds the Android microphone");
            screenshot(instrumentation,activity,"microphone-unavailable.png");
            host.available = true;
            instrumentation.runOnMainSync(() ->
                    activity.menu.findViewById(R.id.floatingMicrophoneRetry).performClick());
            await(() -> host.frames.get() > 8 && status.get() == R.string.microphone_on,6000,"Real capture reaches host");
            screenshot(instrumentation,activity,"microphone-on.png");
            for (int n = 0; n < 20; n++) {
                instrumentation.runOnMainSync(() ->
                        ((Switch)activity.menu.findViewById(R.id.floatingMicrophone)).setChecked(false));
                await(() -> !microphone.capturing(),2000,"Off releases AudioRecord");
                int frames = host.frames.get();
                SystemClock.sleep(120);
                check(host.frames.get() == frames,"Off sends no voice");
                instrumentation.runOnMainSync(() ->
                        ((Switch)activity.menu.findViewById(R.id.floatingMicrophone)).setChecked(true));
                await(() -> host.frames.get() > frames+2,4000,"On recaptures without restarting the session");
            }
            host.acknowledge = false;
            await(() -> !microphone.capturing(),3500,"Lost host stops capture");
            host.acknowledge = true;
            final int recovered = host.frames.get();
            await(() -> host.frames.get() > recovered+3 && status.get() == R.string.microphone_on,6500,"Network recovers automatically");
            microphone.visible(false);
            await(() -> !microphone.capturing(),2000,"PiP/background releases capture");
            int before = host.frames.get();
            SystemClock.sleep(150);
            check(host.frames.get() == before,"Hidden session transmits no voice");
            microphone.visible(true);
            final int resumed = before;
            await(() -> host.frames.get() > resumed+3,5000,"Visible session recovers");
            microphone.close();
            await(microphone::stopped,2500,"Closed session releases worker and recorder");
            check(!microphone.capturing(),"No capture after session stop");
        } finally {
            if (stream != null) { stream.close(); }
            instrumentation.runOnMainSync(activity::finish);
        }
    }
}
