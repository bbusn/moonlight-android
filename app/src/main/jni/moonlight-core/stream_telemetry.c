#include "stream_telemetry.h"

#include <pthread.h>
#include <string.h>

static pthread_mutex_t Lock = PTHREAD_MUTEX_INITIALIZER;

static int64_t WindowFrames;
static int64_t WindowTimedFrames;
static int64_t WindowLostFrames;
static int64_t WindowBytes;
static int64_t WindowMinDelayUs;
static int64_t WindowMaxDelayUs;
static int64_t WindowSumDelayUs;

static int HaveFrame;
static int LastFrameNumber;
static uint32_t LastRtpTimestamp;
static int64_t HostTicks;      // 90 kHz ticks since the first frame, unwrapped
static uint64_t FirstReceiveUs;

void TelemetryReset(void) {
    pthread_mutex_lock(&Lock);
    WindowFrames = WindowTimedFrames = WindowLostFrames = WindowBytes = 0;
    WindowMinDelayUs = WindowMaxDelayUs = WindowSumDelayUs = 0;
    HaveFrame = 0;
    LastFrameNumber = 0;
    LastRtpTimestamp = 0;
    HostTicks = 0;
    FirstReceiveUs = 0;
    pthread_mutex_unlock(&Lock);
}

void TelemetryOnDecodeUnit(const DECODE_UNIT* decodeUnit) {
    pthread_mutex_lock(&Lock);

    if (!HaveFrame) {
        HaveFrame = 1;
        HostTicks = 0;
        FirstReceiveUs = decodeUnit->receiveTimeUs;
    }
    else {
        // The RTP timestamp is a 32-bit 90 kHz counter that wraps after about
        // 13 hours; signed differences keep the host timeline continuous.
        HostTicks += (int32_t)(decodeUnit->rtpTimestamp - LastRtpTimestamp);

        if (decodeUnit->frameNumber > LastFrameNumber + 1) {
            WindowLostFrames += decodeUnit->frameNumber - LastFrameNumber - 1;
        }
    }
    LastRtpTimestamp = decodeUnit->rtpTimestamp;
    LastFrameNumber = decodeUnit->frameNumber;

    WindowFrames++;
    WindowBytes += decodeUnit->fullLength;

    // A Sunshine-family host reports how long each frame spent in it between
    // capture and send, in tenths of a millisecond. Zero marks a frame the host
    // repeated because the picture did not change: its timestamp is the end of
    // the previous frame's send, often long before this one left, so it says
    // nothing about the network. Only frames with a real capture time are timed.
    if (decodeUnit->frameHostProcessingLatency != 0) {
        // Host and client clocks share no epoch, so this delay is only meaningful
        // relative to other frames of the same connection.
        //
        // The arrival of the frame's first packet is what is timed, not the frame's
        // completion: a large frame takes longer to cross the link than a small one
        // with no queue anywhere, a full frame interval on a link the stream fills,
        // and at 30 frames per second that alone would pass for a standing queue.
        int64_t hostUs = HostTicks * 100 / 9;
        int64_t delayUs = (int64_t)(decodeUnit->receiveTimeUs - FirstReceiveUs) - hostUs;

        // Taking the host's own time out leaves the time spent on the network:
        // a host that is slow to encode is not a congested link.
        delayUs -= (int64_t)decodeUnit->frameHostProcessingLatency * 100;

        if (WindowTimedFrames == 0) {
            WindowMinDelayUs = WindowMaxDelayUs = delayUs;
        }
        else {
            if (delayUs < WindowMinDelayUs) WindowMinDelayUs = delayUs;
            if (delayUs > WindowMaxDelayUs) WindowMaxDelayUs = delayUs;
        }
        WindowSumDelayUs += delayUs;
        WindowTimedFrames++;
    }

    pthread_mutex_unlock(&Lock);
}

void TelemetryTake(int64_t* out) {
    const RTP_VIDEO_STATS* rtp = LiGetRTPVideoStats();

    pthread_mutex_lock(&Lock);
    out[TELEMETRY_WINDOW_FRAMES] = WindowFrames;
    out[TELEMETRY_WINDOW_LOST_FRAMES] = WindowLostFrames;
    out[TELEMETRY_WINDOW_BYTES] = WindowBytes;
    out[TELEMETRY_WINDOW_MIN_DELAY_US] = WindowMinDelayUs;
    out[TELEMETRY_WINDOW_MAX_DELAY_US] = WindowMaxDelayUs;
    out[TELEMETRY_WINDOW_SUM_DELAY_US] = WindowSumDelayUs;
    out[TELEMETRY_WINDOW_TIMED_FRAMES] = WindowTimedFrames;
    WindowFrames = WindowTimedFrames = WindowLostFrames = WindowBytes = 0;
    WindowMinDelayUs = WindowMaxDelayUs = WindowSumDelayUs = 0;
    pthread_mutex_unlock(&Lock);

    // Read without the queue's lock: these are monotonic counters and a
    // slightly stale value only shifts a packet into the next window.
    out[TELEMETRY_TOTAL_DATA_PACKETS] = rtp ? rtp->packetCountVideo : 0;
    out[TELEMETRY_TOTAL_RECOVERED_PACKETS] = rtp ? rtp->packetCountFecRecovered : 0;
    out[TELEMETRY_TOTAL_FAILED_BLOCKS] = rtp ? rtp->packetCountFecFailed : 0;
    out[TELEMETRY_TOTAL_PARITY_PACKETS] = rtp ? rtp->packetCountFec : 0;
    out[TELEMETRY_TOTAL_NETWORK_LOST_FRAMES] = LiGetVideoFramesLostToNetwork();
}
