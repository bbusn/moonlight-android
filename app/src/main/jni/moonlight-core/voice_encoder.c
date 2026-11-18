// Opus encoder for the microphone uplink: mono, 48 kHz, one 10 ms frame per call.
//
// Uncompressed, the microphone costs about 0.8 Mbit/s of uplink, the narrow side
// of most mobile connections. At 32 kbit/s Opus carries speech transparently in
// roughly a twentieth of the payload. Each frame also holds a coarse copy of the
// previous one, which the host uses when a datagram is lost.
#include <jni.h>
#include <stdint.h>

#include <opus.h>

JNIEXPORT jlong JNICALL
Java_com_limelight_nvstream_jni_MoonBridge_voiceEncoderCreate(JNIEnv *env, jclass clazz, jint bitrate) {
    int error = OPUS_OK;
    OpusEncoder *encoder = opus_encoder_create(48000, 1, OPUS_APPLICATION_VOIP, &error);
    if (error != OPUS_OK || encoder == NULL) {
        return 0;
    }
    opus_encoder_ctl(encoder, OPUS_SET_BITRATE(bitrate));
    opus_encoder_ctl(encoder, OPUS_SET_VBR(1));
    opus_encoder_ctl(encoder, OPUS_SET_SIGNAL(OPUS_SIGNAL_VOICE));
    opus_encoder_ctl(encoder, OPUS_SET_COMPLEXITY(8));
    opus_encoder_ctl(encoder, OPUS_SET_INBAND_FEC(1));
    opus_encoder_ctl(encoder, OPUS_SET_PACKET_LOSS_PERC(10));
    return (jlong) (intptr_t) encoder;
}

// Returns the number of bytes written to out, or a negative value on failure.
JNIEXPORT jint JNICALL
Java_com_limelight_nvstream_jni_MoonBridge_voiceEncoderEncode(JNIEnv *env, jclass clazz, jlong handle,
                                                              jshortArray pcm, jint samples, jbyteArray out) {
    OpusEncoder *encoder = (OpusEncoder *) (intptr_t) handle;
    if (encoder == NULL || pcm == NULL || out == NULL || samples <= 0 ||
        (*env)->GetArrayLength(env, pcm) < samples) {
        return -1;
    }
    jsize capacity = (*env)->GetArrayLength(env, out);
    jshort *input = (*env)->GetShortArrayElements(env, pcm, NULL);
    if (input == NULL) {
        return -1;
    }
    jbyte *output = (*env)->GetByteArrayElements(env, out, NULL);
    if (output == NULL) {
        (*env)->ReleaseShortArrayElements(env, pcm, input, JNI_ABORT);
        return -1;
    }
    int size = opus_encode(encoder, input, samples, (unsigned char *) output, capacity);
    (*env)->ReleaseByteArrayElements(env, out, output, size > 0 ? 0 : JNI_ABORT);
    (*env)->ReleaseShortArrayElements(env, pcm, input, JNI_ABORT);
    return size;
}

JNIEXPORT void JNICALL
Java_com_limelight_nvstream_jni_MoonBridge_voiceEncoderDestroy(JNIEnv *env, jclass clazz, jlong handle) {
    OpusEncoder *encoder = (OpusEncoder *) (intptr_t) handle;
    if (encoder != NULL) {
        opus_encoder_destroy(encoder);
    }
}
