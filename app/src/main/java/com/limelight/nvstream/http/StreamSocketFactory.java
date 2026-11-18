package com.limelight.nvstream.http;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import javax.net.SocketFactory;

/** HTTP/TLS are byte streams; an urgent-marked byte must remain in that stream. */
public final class StreamSocketFactory extends SocketFactory {
    @Override public Socket createSocket() throws IOException {
        Socket socket = new Socket();
        try {
            socket.setOOBInline(true);
            return socket;
        } catch (IOException failure) {
            try { socket.close(); } catch (IOException ignored) {}
            throw failure;
        }
    }

    private Socket connect(InetSocketAddress remote, InetSocketAddress local) throws IOException {
        Socket socket = createSocket();
        try {
            if (local != null) { socket.bind(local); }
            socket.connect(remote);
            return socket;
        } catch (IOException | RuntimeException failure) {
            try { socket.close(); } catch (IOException ignored) {}
            throw failure;
        }
    }

    @Override public Socket createSocket(String host, int port) throws IOException {
        return connect(new InetSocketAddress(host, port), null);
    }
    @Override public Socket createSocket(InetAddress host, int port) throws IOException {
        return connect(new InetSocketAddress(host, port), null);
    }
    @Override public Socket createSocket(String host, int port, InetAddress local, int localPort) throws IOException {
        return connect(new InetSocketAddress(host, port), new InetSocketAddress(local, localPort));
    }
    @Override public Socket createSocket(InetAddress host, int port, InetAddress local, int localPort) throws IOException {
        return connect(new InetSocketAddress(host, port), new InetSocketAddress(local, localPort));
    }
}
