#include "AudioTrackHook.h"
#include "BoxCore.h"
#include "Log.h"
#include "xdl.h"
#include "Dobby/dobby.h"
#include <JniHook/JniHook.h>

static jmethodID g_reportAudioStreamId = nullptr;

static void notifyJavaAudioStream(JNIEnv *env, int sampleRate, int bitDepth, int channels, const char *engine) {
    if (!env || sampleRate <= 0) return;
    jclass cls = env->FindClass(VMCORE_CLASS);
    if (env->ExceptionCheck()) { env->ExceptionClear(); return; }
    if (!cls) return;
    if (!g_reportAudioStreamId) {
        g_reportAudioStreamId = env->GetStaticMethodID(cls, "reportAudioStream", "(IIILjava/lang/String;)V");
        if (env->ExceptionCheck()) { env->ExceptionClear(); g_reportAudioStreamId = nullptr; return; }
    }
    if (g_reportAudioStreamId) {
        jstring jEngine = env->NewStringUTF(engine ? engine : "AudioTrack");
        env->CallStaticVoidMethod(cls, g_reportAudioStreamId, sampleRate, bitDepth, channels, jEngine);
        if (env->ExceptionCheck()) env->ExceptionClear();
        if (jEngine) env->DeleteLocalRef(jEngine);
    }
    env->DeleteLocalRef(cls);
}

static int encodingToBitDepth(int encoding) {
    switch (encoding) {
        case 3:  return 8;   // ENCODING_PCM_8BIT
        case 2:  return 16;  // ENCODING_PCM_16BIT
        case 21: return 24;  // ENCODING_PCM_24BIT_PACKED
        case 4:  return 32;  // ENCODING_PCM_FLOAT
        case 22: return 32;  // ENCODING_PCM_32BIT
        default: return 16;
    }
}

HOOK_JNI(jint, AudioTrack_native_start, JNIEnv *env, jobject thiz) {
    jint ret = orig_AudioTrack_native_start(env, thiz);
    if (env && thiz) {
        jclass trackCls = env->GetObjectClass(thiz);
        if (trackCls && !env->ExceptionCheck()) {
            jmethodID getRate = env->GetMethodID(trackCls, "getSampleRate", "()I");
            jmethodID getFmt  = env->GetMethodID(trackCls, "getAudioFormat", "()I");
            jmethodID getCh   = env->GetMethodID(trackCls, "getChannelCount", "()I");
            if (!env->ExceptionCheck() && getRate && getFmt && getCh) {
                int rate = env->CallIntMethod(thiz, getRate);
                int fmt  = env->CallIntMethod(thiz, getFmt);
                int ch   = env->CallIntMethod(thiz, getCh);
                if (!env->ExceptionCheck() && rate > 0) {
                    notifyJavaAudioStream(env, rate, encodingToBitDepth(fmt), ch, "AudioTrack");
                }
            }
            if (env->ExceptionCheck()) env->ExceptionClear();
            env->DeleteLocalRef(trackCls);
        } else if (env->ExceptionCheck()) {
            env->ExceptionClear();
        }
    }
    return ret;
}

typedef int (*aaudio_open_stream_t)(void *builder, void **stream);
typedef int32_t (*aaudio_get_int_t)(void *stream);
static aaudio_open_stream_t orig_AAudioStreamBuilder_openStream = nullptr;
static aaudio_get_int_t fn_AAudioStream_getSampleRate = nullptr;
static aaudio_get_int_t fn_AAudioStream_getFormat = nullptr;
static aaudio_get_int_t fn_AAudioStream_getChannelCount = nullptr;

static int aaudioFormatToBits(int fmt) {
    switch (fmt) {
        case 1: return 16; // AAUDIO_FORMAT_PCM_I16
        case 2: return 32; // AAUDIO_FORMAT_PCM_FLOAT
        case 3: return 24; // AAUDIO_FORMAT_PCM_I24_PACKED
        case 4: return 32; // AAUDIO_FORMAT_PCM_I32
        default: return 16;
    }
}

static int new_AAudioStreamBuilder_openStream(void *builder, void **stream) {
    int res = orig_AAudioStreamBuilder_openStream(builder, stream);
    if (res == 0 && stream && *stream) {
        int rate = fn_AAudioStream_getSampleRate ? fn_AAudioStream_getSampleRate(*stream) : 0;
        int fmt  = fn_AAudioStream_getFormat ? fn_AAudioStream_getFormat(*stream) : 1;
        int ch   = fn_AAudioStream_getChannelCount ? fn_AAudioStream_getChannelCount(*stream) : 2;
        if (rate > 0 && BoxCore::getJavaVM()) {
            JNIEnv *env = nullptr;
            bool attached = false;
            if (BoxCore::getJavaVM()->GetEnv((void**)&env, JNI_VERSION_1_6) != JNI_OK) {
                if (BoxCore::getJavaVM()->AttachCurrentThread(&env, nullptr) == JNI_OK) {
                    attached = true;
                }
            }
            if (env) {
                notifyJavaAudioStream(env, rate, aaudioFormatToBits(fmt), ch, "AAudio");
            }
            if (attached) {
                BoxCore::getJavaVM()->DetachCurrentThread();
            }
        }
    }
    return res;
}

void AudioTrackHook::init(JNIEnv *env) {
    JniHook::HookJniFun(env, "android/media/AudioTrack", "native_start", "()I",
                        (void *) new_AudioTrack_native_start,
                        (void **) &orig_AudioTrack_native_start, false);
    if (env->ExceptionCheck()) env->ExceptionClear();

    void *handle = xdl_open("libaaudio.so", XDL_DEFAULT);
    if (handle) {
        void *openSym = xdl_sym(handle, "AAudioStreamBuilder_openStream", nullptr);
        fn_AAudioStream_getSampleRate = (aaudio_get_int_t) xdl_sym(handle, "AAudioStream_getSampleRate", nullptr);
        fn_AAudioStream_getFormat = (aaudio_get_int_t) xdl_sym(handle, "AAudioStream_getFormat", nullptr);
        fn_AAudioStream_getChannelCount = (aaudio_get_int_t) xdl_sym(handle, "AAudioStream_getChannelCount", nullptr);
        if (openSym) {
            DobbyHook(openSym, (void *) new_AAudioStreamBuilder_openStream, (void **) &orig_AAudioStreamBuilder_openStream);
        }
        xdl_close(handle);
    }
}
