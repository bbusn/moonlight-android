package com.limelight.binding.video;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.SharedPreferences;
import android.graphics.SurfaceTexture;
import android.media.MediaCodec;
import android.media.MediaCodecInfo;
import android.media.MediaFormat;
import android.os.Bundle;
import android.os.SystemClock;
import android.preference.PreferenceManager;
import android.view.Surface;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import com.limelight.preferences.PreferenceConfiguration;

/** Exercises real callback decoding, flush/start, and stop/reconfigure without a PC host. */
public final class DecoderInstrumentation extends com.limelight.FloatingMenuInstrumentation {
    private static final int WIDTH = 256, HEIGHT = 144;
    private boolean floatingSuite;

    @Override
    public void onCreate(Bundle arguments) {
        floatingSuite = "floating".equals(arguments.getString("suite"));
        super.onCreate(arguments);
    }

    @Override
    public void onStart() {
        if (floatingSuite) {
            super.onStart();
            return;
        }
        Bundle result = new Bundle();
        try {
            verifyPreferences();
            verifyDecoderLifecycle();
            result.putString("stream", "PASS: V-Sync/Async preferences, real H.264 callback decoding, flush/start, stop/reconfigure.\n");
            finish(Activity.RESULT_OK, result);
        } catch (Throwable failure) {
            StringWriter trace = new StringWriter();
            failure.printStackTrace(new PrintWriter(trace));
            result.putString("stream", trace.toString());
            result.putString("shortMsg", failure.toString());
            finish(Activity.RESULT_CANCELED, result);
        }
    }

    private void verifyPreferences() {
        SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(getTargetContext());
        Map<String, ?> saved = prefs.getAll();
        String[] keys = { "list_vsync", "frame_pacing", "checkbox_async_lfr",
                "checkbox_ultra_low_latency", "checkbox_hide_cursor" };
        try {
            prefs.edit().putString("list_vsync", "auto").putString("frame_pacing", "cap-fps")
                    .putBoolean("checkbox_async_lfr", false).commit();
            expectPacing(PreferenceConfiguration.FRAME_PACING_CAP_FPS);
            prefs.edit().putString("list_vsync", "off").commit();
            expectPacing(PreferenceConfiguration.FRAME_PACING_MIN_LATENCY);
            if (!"cap-fps".equals(prefs.getString("frame_pacing", null))) {
                throw new AssertionError("V-Sync must preserve the user's original frame pacing preference");
            }
            prefs.edit().putString("list_vsync", "on").putBoolean("checkbox_async_lfr", true).commit();
            expectPacing(PreferenceConfiguration.FRAME_PACING_BALANCED);
            prefs.edit().putString("list_vsync", "auto").putBoolean("checkbox_ultra_low_latency", true)
                    .putBoolean("checkbox_hide_cursor", true).commit();
            expectPacing(PreferenceConfiguration.FRAME_PACING_MIN_LATENCY);
            PreferenceConfiguration config = PreferenceConfiguration.readPreferences(getTargetContext());
            if (!config.ultraLowLatency || !config.hideCursor || !config.asyncLfr) {
                throw new AssertionError("New options must reach the streaming configuration");
            }
        } finally {
            SharedPreferences.Editor editor = prefs.edit();
            for (String key : keys) {
                Object value = saved.get(key);
                if (value instanceof String) editor.putString(key, (String) value);
                else if (value instanceof Boolean) editor.putBoolean(key, (Boolean) value);
                else editor.remove(key);
            }
            editor.commit();
        }
    }

    private void expectPacing(int expected) {
        if (PreferenceConfiguration.readPreferences(getTargetContext()).framePacing != expected) {
            throw new AssertionError("Unexpected effective frame pacing mode");
        }
    }

    private void verifyDecoderLifecycle() throws Exception {
        List<byte[]> frames = new ArrayList<>();
        MediaFormat format = encodeFrames(frames);
        SurfaceTexture texture = new SurfaceTexture(false);
        Surface surface = new Surface(texture);
        MediaCodec decoder = MediaCodec.createDecoderByType("video/avc");
        AsyncCodecAdapter adapter = new AsyncCodecAdapter();
        try {
            adapter.attach(decoder);
            decoder.configure(format, surface, null, 0);
            decoder.start();
            decodeSequence(decoder, adapter, frames);

            adapter.invalidate();
            decoder.flush();
            adapter.resumeAfterFlush();
            decoder.start();
            decodeSequence(decoder, adapter, frames);

            adapter.invalidate();
            decoder.stop();
            adapter.attach(decoder);
            decoder.configure(format, surface, null, 0);
            decoder.start();
            decodeSequence(decoder, adapter, frames);
        } finally {
            adapter.invalidate();
            decoder.release();
            adapter.close();
            surface.release();
            texture.release();
        }
    }

    private void decodeSequence(MediaCodec decoder, AsyncCodecAdapter adapter, List<byte[]> frames) {
        int submitted = 0;
        long finalPts = (frames.size() - 1) * 33333L;
        long deadline = SystemClock.uptimeMillis() + 8000;
        MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
        while (SystemClock.uptimeMillis() < deadline) {
            adapter.releaseDiscarded(index -> decoder.releaseOutputBuffer(index, false));
            int output = adapter.dequeueOutput(info, 1000);
            if (output >= 0) {
                decoder.releaseOutputBuffer(output, false);
                if (info.presentationTimeUs == finalPts) {
                    return;
                }
            }
            if (submitted < frames.size()) {
                int input = adapter.dequeueInput(1000);
                if (input >= 0) {
                    ByteBuffer buffer = decoder.getInputBuffer(input);
                    buffer.clear();
                    byte[] frame = frames.get(submitted);
                    buffer.put(frame);
                    decoder.queueInputBuffer(input, 0, frame.length, submitted * 33333L, 0);
                    submitted++;
                }
            }
        }
        throw new AssertionError("Async decoder did not produce the final frame after submitting " + submitted);
    }

    private MediaFormat encodeFrames(List<byte[]> frames) throws Exception {
        MediaCodec encoder = MediaCodec.createEncoderByType("video/avc");
        try {
            MediaFormat format = MediaFormat.createVideoFormat("video/avc", WIDTH, HEIGHT);
            format.setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible);
            format.setInteger(MediaFormat.KEY_BIT_RATE, 500000);
            format.setInteger(MediaFormat.KEY_FRAME_RATE, 30);
            format.setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1);
            format.setInteger(MediaFormat.KEY_MAX_B_FRAMES, 0);
            encoder.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE);
            encoder.start();
            byte[] pixels = new byte[WIDTH * HEIGHT * 3 / 2];
            Arrays.fill(pixels, 0, WIDTH * HEIGHT, (byte) 16);
            Arrays.fill(pixels, WIDTH * HEIGHT, pixels.length, (byte) 128);
            int submitted = 0;
            MediaFormat outputFormat = null;
            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            long deadline = SystemClock.uptimeMillis() + 8000;
            while (SystemClock.uptimeMillis() < deadline) {
                if (submitted <= 8) {
                    int input = encoder.dequeueInputBuffer(1000);
                    if (input >= 0) {
                        ByteBuffer buffer = encoder.getInputBuffer(input);
                        buffer.clear();
                        if (submitted < 8) buffer.put(pixels);
                        encoder.queueInputBuffer(input, 0, submitted < 8 ? pixels.length : 0,
                                submitted * 33333L, submitted < 8 ? 0 : MediaCodec.BUFFER_FLAG_END_OF_STREAM);
                        submitted++;
                    }
                }
                int output = encoder.dequeueOutputBuffer(info, 1000);
                if (output == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    outputFormat = encoder.getOutputFormat();
                }
                else if (output >= 0) {
                    if ((info.flags & MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0 && info.size > 0) {
                        ByteBuffer buffer = encoder.getOutputBuffer(output);
                        buffer.position(info.offset);
                        buffer.limit(info.offset + info.size);
                        byte[] frame = new byte[info.size];
                        buffer.get(frame);
                        frames.add(frame);
                    }
                    boolean finished = (info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0;
                    encoder.releaseOutputBuffer(output, false);
                    if (finished) {
                        if (frames.size() != 8 || outputFormat == null) {
                            throw new AssertionError("H.264 test encoder did not produce eight frames");
                        }
                        MediaFormat decoderFormat = MediaFormat.createVideoFormat("video/avc", WIDTH, HEIGHT);
                        for (String key : new String[] { "csd-0", "csd-1" }) {
                            if (outputFormat.containsKey(key)) {
                                decoderFormat.setByteBuffer(key, outputFormat.getByteBuffer(key).duplicate());
                            }
                        }
                        return decoderFormat;
                    }
                }
            }
            throw new AssertionError("H.264 test encoder timed out");
        } finally {
            encoder.release();
        }
    }
}
