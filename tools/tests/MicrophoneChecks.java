package com.limelight.binding.audio;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;

public final class MicrophoneChecks {
    private static int assertions;
    private static void check(boolean valid, String message) {
        assertions++;
        if (!valid) { throw new AssertionError(message); }
    }

    public static void main(String[] args) throws Exception {
        byte[] token = MicrophoneWire.token("000102030405060708090a0b0c0d0e0f");
        short[] pcm = new short[480];
        pcm[0] = Short.MIN_VALUE; pcm[1] = Short.MAX_VALUE;
        byte[] bytes = MicrophoneWire.packet(token, MicrophoneWire.PCM, 7, 99, pcm);
        check(bytes.length == 1000, "MTU-safe packet");
        check(bytes[40] == 0 && bytes[41] == (byte)128, "signed little-endian PCM");
        check(bytes[42] == (byte)255 && bytes[43] == 127, "positive PCM");
        check(ByteBuffer.wrap(bytes).getInt(28) == 99, "network-order sequence");
        byte[] ack = Arrays.copyOf(bytes, 40); ack[5] = 4;
        ByteBuffer.wrap(ack).putInt(32, 2);
        check(MicrophoneWire.ack(ack,40,token,7) == 2, "matching acknowledgement");
        check(MicrophoneWire.ack(ack,40,token,8) == -1, "stale activation");
        byte[] other = token.clone(); other[0]++;
        check(MicrophoneWire.ack(ack,40,other,7) == -1, "foreign session");
        for (int n = 0; n < 40; n++) {
            check(MicrophoneWire.ack(ack,n,token,7) == -1, "truncated acknowledgement");
        }
        boolean rejected = false;
        try { MicrophoneWire.token("not-a-token"); } catch (IllegalArgumentException expected) { rejected = true; }
        check(rejected,"malformed token");

        // Compressed voice: the PCM header with another type, then the Opus bytes as they are.
        byte[] payload = new byte[MicrophoneWire.MAX_VOICE];
        for (int n = 0; n < payload.length; n++) { payload[n] = (byte) (n + 1); }
        byte[] voice = MicrophoneWire.voice(token, 7, 99, payload, 41);
        check(voice.length == 40 + 41, "compressed packet carries only its voice");
        check(voice[5] == MicrophoneWire.OPUS && voice[7] == 40 && voice[6] == 0, "compressed packet type");
        check(Arrays.equals(Arrays.copyOfRange(voice, 0, 5), Arrays.copyOfRange(bytes, 0, 5)) &&
                Arrays.equals(Arrays.copyOfRange(voice, 6, 40), Arrays.copyOfRange(bytes, 6, 40)),
                "compressed packet shares the PCM header");
        check(voice[40] == 1 && voice[80] == 41, "compressed voice bytes unchanged");
        for (int length : new int[]{0, -1, MicrophoneWire.MAX_VOICE + 1}) {
            rejected = false;
            try { MicrophoneWire.voice(token, 7, 99, new byte[MicrophoneWire.MAX_VOICE + 1], length); }
            catch (IllegalArgumentException expected) { rejected = true; }
            check(rejected, "compressed frame size bounds");
        }
        rejected = false;
        try { MicrophoneWire.voice(token, 0, 99, payload, 41); } catch (IllegalArgumentException expected) { rejected = true; }
        check(rejected, "compressed frame needs an activation");

        for (int rate : new int[]{8000,16000,44100,48000,96000,192000}) {
            MicrophonePcm processor = new MicrophonePcm(rate);
            final int[] frames = {0};
            short[] samples = new short[137]; // Capture reads need not align with packets.
            int total = 0;
            while (total < rate * 3) {
                int length = Math.min(samples.length, rate*3-total);
                for (int i = 0; i < length; i++) {
                    samples[i] = (short)Math.round(12000*Math.sin(2*Math.PI*440*(total+i)/rate));
                }
                processor.feed(samples,length,frame -> {
                    check(frame.length == 480,"fixed packet duration");
                    for (short sample : frame) {
                        check(Math.abs((int)sample) <= 31001,"limiter");
                    }
                    frames[0]++;
                });
                total += length;
            }
            check(frames[0] >= 299 && frames[0] <= 300,"resampling duration");
        }
        MicrophonePcm silence = new MicrophonePcm(48000);
        for (int n = 0; n < 1000; n++) {
            silence.feed(new short[480],480,frame -> {
                for (short sample : frame) { check(sample == 0,"silence remains silence"); }
            });
        }
        MicrophonePcm dc = new MicrophonePcm(48000);
        short[] constant = new short[480]; Arrays.fill(constant,(short)20000);
        final int[] peak = {0};
        for (int n = 0; n < 200; n++) {
            dc.feed(constant,480,frame -> {
                peak[0] = 0;
                for (short sample : frame) { peak[0] = Math.max(peak[0],Math.abs((int)sample)); }
            });
        }
        check(peak[0] <= 1,"DC offset decays to silence");
        System.out.println("PASS: " + assertions + " Java assertions; protocol, stale replies, rate conversion, clipping, silence and DC.");
    }
}
