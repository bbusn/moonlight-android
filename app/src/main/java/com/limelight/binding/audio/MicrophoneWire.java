package com.limelight.binding.audio;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;

/** Versioned, fixed-size microphone datagrams. Voice bytes are deliberately unencrypted. */
public final class MicrophoneWire {
    public static final int HEADER = 40;
    public static final int SAMPLES = 480;
    public static final int HELLO = 1, PCM = 2, MUTE = 3, ACK = 4, OPUS = 5;
    /** Largest compressed frame the host accepts; speech at 32 kbit/s needs about 40 bytes. */
    public static final int MAX_VOICE = 400;
    public static final int READY = 1, STREAMING = 2, UNAVAILABLE = 3, BUSY = 4;

    private MicrophoneWire() {}

    public static byte[] token(String hex) {
        if (hex == null || !hex.matches("[0-9a-fA-F]{32}")) {
            throw new IllegalArgumentException("Invalid microphone session");
        }
        byte[] result = new byte[16];
        for (int i = 0; i < result.length; i++) {
            result[i] = (byte) Integer.parseInt(hex.substring(i * 2, i * 2 + 2), 16);
        }
        return result;
    }

    public static byte[] packet(byte[] token, int type, int generation, int sequence, short[] pcm) {
        if (token.length != 16 || generation == 0 || type < HELLO || type > MUTE ||
                (type == PCM && (pcm == null || pcm.length != SAMPLES))) {
            throw new IllegalArgumentException("Invalid microphone frame");
        }
        ByteBuffer result = ByteBuffer.allocate(HEADER + (type == PCM ? SAMPLES * 2 : 0));
        result.put(new byte[]{'A','M','I','C',1,(byte)type,0,HEADER});
        result.put(token).putInt(generation).putInt(sequence).putInt(sequence * SAMPLES).putInt(0);
        if (type == PCM) {
            result.order(ByteOrder.LITTLE_ENDIAN);
            for (short sample : pcm) {
                result.putShort(sample);
            }
        }
        return result.array();
    }

    /** The same 10 ms of voice as a PCM packet, compressed with Opus. */
    public static byte[] voice(byte[] token, int generation, int sequence, byte[] payload, int length) {
        if (token.length != 16 || generation == 0 || payload == null ||
                length <= 0 || length > MAX_VOICE || length > payload.length) {
            throw new IllegalArgumentException("Invalid microphone frame");
        }
        ByteBuffer result = ByteBuffer.allocate(HEADER + length);
        result.put(new byte[]{'A','M','I','C',1,(byte)OPUS,0,HEADER});
        result.put(token).putInt(generation).putInt(sequence).putInt(sequence * SAMPLES).putInt(0);
        result.put(payload, 0, length);
        return result.array();
    }

    public static int ack(byte[] packet, int length, byte[] token, int generation) {
        if (packet == null || packet.length < HEADER || token == null || token.length != 16 ||
                length != HEADER || packet[0] != 'A' || packet[1] != 'M' || packet[2] != 'I' ||
                packet[3] != 'C' || packet[4] != 1 || packet[5] != ACK ||
                packet[6] != 0 || packet[7] != HEADER ||
                !Arrays.equals(token, Arrays.copyOfRange(packet, 8, 24))) {
            return -1;
        }
        ByteBuffer buffer = ByteBuffer.wrap(packet);
        if (buffer.getInt(24) != generation || buffer.getInt(36) != 0) {
            return -1;
        }
        int status = buffer.getInt(32);
        return status >= 0 && status <= BUSY ? status : -1;
    }
}
