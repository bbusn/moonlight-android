#pragma once

#include <stdint.h>

#include <Limelight.h>

// Per-window video transport measurements for the adaptive bitrate controller.
// Windows are delimited by TelemetryTake(); cumulative fields never reset
// during a connection.
enum {
    TELEMETRY_WINDOW_FRAMES = 0,       // decode units delivered
    TELEMETRY_WINDOW_LOST_FRAMES,      // frame numbers that never reached the decoder, whatever the reason
    TELEMETRY_WINDOW_BYTES,            // decode unit payload bytes
    TELEMETRY_WINDOW_MIN_DELAY_US,     // lowest (first packet arrival - host send time) of the timed frames
    TELEMETRY_WINDOW_MAX_DELAY_US,     // highest of the same
    TELEMETRY_WINDOW_SUM_DELAY_US,     // sum of the same
    TELEMETRY_TOTAL_DATA_PACKETS,      // video data packets announced by the host
    TELEMETRY_TOTAL_RECOVERED_PACKETS, // data packets rebuilt from parity
    TELEMETRY_TOTAL_FAILED_BLOCKS,     // FEC blocks that could not be rebuilt
    TELEMETRY_TOTAL_PARITY_PACKETS,    // parity packets announced by the host
    TELEMETRY_WINDOW_TIMED_FRAMES,     // delivered frames the delay fields were measured on
    TELEMETRY_TOTAL_NETWORK_LOST_FRAMES, // frames the network failed to deliver
    TELEMETRY_FIELDS
};

void TelemetryReset(void);
void TelemetryOnDecodeUnit(const DECODE_UNIT* decodeUnit);

// Copies TELEMETRY_FIELDS values into `out` and starts a new window.
void TelemetryTake(int64_t* out);
