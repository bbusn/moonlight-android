package com.limelight.nvstream.http;

import java.io.ByteArrayOutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.Arrays;
import java.util.concurrent.atomic.AtomicReference;

/** Regression: a TCP urgent mark must not truncate an HTTP/TLS/RTSP byte stream. */
public final class UrgentStreamChecks {
    public static void main(String[] args) throws Exception {
        int count = 0;
        for (int size : new int[] {1, 2, 52, 155, 368, 16384}) {
            for (int last : new int[] {0, 127, 255}) {
                byte[] expected = new byte[size];
                for (int i = 0; i < size; i++) { expected[i] = (byte)(i * 31 + 7); }
                expected[size-1] = (byte)last;
                AtomicReference<Throwable> error = new AtomicReference<>();
                try (ServerSocket server = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
                    Thread sender = new Thread(() -> {
                        try (Socket peer = server.accept()) {
                            peer.getOutputStream().write(expected, 0, expected.length-1);
                            peer.sendUrgentData(last);
                            peer.shutdownOutput();
                        } catch (Throwable failure) { error.set(failure); }
                    });
                    sender.start();
                    try (Socket client = new StreamSocketFactory().createSocket()) {
                        if (!client.getOOBInline()) { throw new AssertionError("OOB inline missing"); }
                        client.setSoTimeout(5000);
                        client.connect(new InetSocketAddress(server.getInetAddress(),server.getLocalPort()));
                        ByteArrayOutputStream actual = new ByteArrayOutputStream();
                        byte[] buffer = new byte[4096];int read;
                        while ((read = client.getInputStream().read(buffer)) != -1) { actual.write(buffer, 0, read); }
                        if (!Arrays.equals(expected, actual.toByteArray())) { throw new AssertionError("Truncated urgent-marked frame: " + size); }
                    }
                    sender.join(6000);
                    if (sender.isAlive()) { throw new AssertionError("Sender did not close"); }
                    if (error.get() != null) { throw new AssertionError(error.get()); }
                }
                count++;
            }
        }
        System.out.println("PASS: " + count + " urgent-marked TCP frames preserved byte-for-byte, including zero/255 final bytes.");
    }
}
