#ifndef VIRTUAL_APP_AUDIOTRACKHOOK_H
#define VIRTUAL_APP_AUDIOTRACKHOOK_H

#include <jni.h>

class AudioTrackHook {
public:
    static void init(JNIEnv *env);
};

#endif
