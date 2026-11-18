// SPDX-License-Identifier: GPL-3.0-or-later
#include "moonlight-common-c/src/Limelight-internal.h"

// RTSP has no out-of-band byte semantics. Some TCP/NAT implementations mark
// the last response byte urgent. Preserve it in the authenticated RTSP frame
// instead of letting the socket silently remove it from normal recv() calls.
static SOCKET apolloConnectRtspSocket(struct sockaddr_storage* address,
                                     SOCKADDR_LEN addressLength,
                                     unsigned short port, int timeoutSec) {
    SOCKET socket = connectTcpSocket(address, addressLength, port, timeoutSec);
    if (socket != INVALID_SOCKET) {
        int enabled = 1;
        if (setsockopt(socket, SOL_SOCKET, SO_OOBINLINE, &enabled, sizeof(enabled)) == SOCKET_ERROR) {
            int error = LastSocketError();
            closeSocket(socket);
            errno = error;
            return INVALID_SOCKET;
        }
    }
    return socket;
}

// Keep upstream moonlight-common-c unchanged; only its RTSP connector needs
// this stream-preserving socket option.
#define connectTcpSocket apolloConnectRtspSocket
#include "moonlight-common-c/src/RtspConnection.c"
#undef connectTcpSocket
