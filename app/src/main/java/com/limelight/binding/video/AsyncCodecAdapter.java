package com.limelight.binding.video;

import android.annotation.TargetApi;
import android.media.MediaCodec;
import android.media.MediaFormat;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Process;
import android.os.SystemClock;

import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.function.IntConsumer;

/**
 * Callback based decoding with latest-frame rendering. The lifecycle barriers follow
 * the approach in Starwire/Artemide; codec calls remain on Moonlight's existing threads.
 */
@TargetApi(Build.VERSION_CODES.M)
final class AsyncCodecAdapter {
    private static final class Output {
        final int index;
        final MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
        final long readyTimeMs = SystemClock.uptimeMillis();

        Output(int index, MediaCodec.BufferInfo source) {
            this.index = index;
            info.set(source.offset, source.size, source.presentationTimeUs, source.flags);
        }
    }

    private final DecoderOutputQueue<Output> outputs = new DecoderOutputQueue<>();
    private final LinkedBlockingQueue<Integer> inputs = new LinkedBlockingQueue<>();
    private HandlerThread thread;
    private Handler handler;
    private volatile MediaCodec.CodecException pendingError;
    private volatile MediaFormat outputFormat;
    private long lastOutputReadyTimeMs;

    void attach(MediaCodec codec) {
        if (thread == null) {
            thread = new HandlerThread("Video - Async codec", Process.THREAD_PRIORITY_DISPLAY);
            thread.start();
            handler = new Handler(thread.getLooper());
        }
        final int token;
        synchronized (outputs) {
            inputs.clear();
            pendingError = null;
            outputFormat = null;
            token = outputs.start();
        }
        codec.setCallback(new MediaCodec.Callback() {
            @Override
            public void onInputBufferAvailable(MediaCodec codec, int index) {
                synchronized (outputs) {
                    if (outputs.accepts(token)) {
                        inputs.offer(index);
                    }
                }
            }

            @Override
            public void onOutputBufferAvailable(MediaCodec codec, int index, MediaCodec.BufferInfo info) {
                outputs.offer(token, new Output(index, info));
            }

            @Override
            public void onOutputFormatChanged(MediaCodec codec, MediaFormat format) {
                synchronized (outputs) {
                    if (outputs.accepts(token)) {
                        outputFormat = format;
                    }
                }
            }

            @Override
            public void onError(MediaCodec codec, MediaCodec.CodecException error) {
                synchronized (outputs) {
                    if (outputs.accepts(token)) {
                        pendingError = error;
                    }
                }
            }
        }, handler);
    }

    int dequeueInput(int timeoutUs) {
        throwPendingError();
        try {
            Integer index = inputs.poll(timeoutUs, TimeUnit.MICROSECONDS);
            return index == null ? MediaCodec.INFO_TRY_AGAIN_LATER : index;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return MediaCodec.INFO_TRY_AGAIN_LATER;
        }
    }

    int dequeueOutput(MediaCodec.BufferInfo info, int timeoutUs) {
        throwPendingError();
        try {
            Output output = outputs.poll(timeoutUs);
            if (output == null) {
                return MediaCodec.INFO_TRY_AGAIN_LATER;
            }
            info.set(output.info.offset, output.info.size, output.info.presentationTimeUs, output.info.flags);
            lastOutputReadyTimeMs = output.readyTimeMs;
            return output.index;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return MediaCodec.INFO_TRY_AGAIN_LATER;
        }
    }

    void releaseDiscarded(IntConsumer release) {
        Output output;
        while ((output = outputs.pollDiscarded()) != null) {
            release.accept(output.index);
        }
    }

    long getLastOutputReadyTimeMs() {
        return lastOutputReadyTimeMs;
    }

    MediaFormat getOutputFormat() {
        return outputFormat;
    }

    private void throwPendingError() {
        MediaCodec.CodecException error = pendingError;
        if (error != null) {
            pendingError = null;
            throw error;
        }
    }

    void invalidate() {
        synchronized (outputs) {
            outputs.pause();
            inputs.clear();
            pendingError = null;
        }
    }

    void resumeAfterFlush() {
        // A barrier behind callbacks queued before flush prevents old buffer indices
        // from reaching the new codec session. start() must be called after posting it.
        int token = outputs.pause();
        handler.post(() -> outputs.resume(token));
    }

    void close() {
        invalidate();
        if (thread != null) {
            thread.quitSafely();
            try {
                thread.join();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            thread = null;
            handler = null;
        }
    }
}
