



#include "BinderHook.h"
#include <IO.h>
#include <BoxCore.h>
#include "UnixFileSystemHook.h"
#import "JniHook/JniHook.h"



HOOK_JNI(jint, getCallingUid, JNIEnv *env, jobject obj) {
    int orig = orig_getCallingUid(env, obj);
    return BoxCore::getCallingUid(env, orig);
}


void BinderHook::init(JNIEnv *env) {
    // On Android 10+ (API 29+), android.os.Binder.getCallingUid() is @CriticalNative:
    // ART does not pass JNIEnv*/jclass and keeps thread state in kRunnable, so re-entering
    // JVM via CallStaticIntMethod corrupts ART stack unwinding (SIGABRT in art_method.cc)
    // and also breaks Android 12-16 AttributionSource.enforceCallingUid() (uid 10002 != hostUid).
    if (BoxCore::getApiLevel() >= 29) {
        return;
    }
    const char *clazz = "android/os/Binder";
    JniHook::HookJniFun(env, clazz, "getCallingUid", "()I", (void *) new_getCallingUid,
                        (void **) (&orig_getCallingUid), true);
}