#include <jni.h>
#include <sys/auxv.h>
#include <asm/hwcap.h>
extern "C" JNIEXPORT jboolean JNICALL Java_kr_moa_cine_Engine_canAccelerate(JNIEnv*,jclass) {
#if defined(__aarch64__)
    constexpr unsigned long mask=HWCAP_ASIMDDP|HWCAP_FPHP|HWCAP_ASIMDHP;
    return (getauxval(AT_HWCAP)&mask)==mask;
#else
    return false;
#endif
}
