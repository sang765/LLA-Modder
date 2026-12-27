#include <jni.h>
#include <dlfcn.h>

#include "elf_abi.h"
#include "protocol.h"

static void *g_preloaded_handles[32];
static int g_preloaded_count = 0;

extern "C" JNIEXPORT jstring JNICALL
Java_org_levimc_launcher_core_bridge_ArmBridge_nativePreloadLibrary(
    JNIEnv *env,
    jclass,
    jstring jpath) {
    if (env == nullptr || jpath == nullptr) {
        return env == nullptr ? nullptr : env->NewStringUTF("invalid arguments");
    }
    const char *path = env->GetStringUTFChars(jpath, nullptr);
    if (path == nullptr) {
        return env->NewStringUTF("path unavailable");
    }
    void *handle = dlopen(path, RTLD_NOW | RTLD_LOCAL);
    const char *error = handle == nullptr ? dlerror() : nullptr;
    env->ReleaseStringUTFChars(jpath, path);
    if (handle == nullptr) {
        return env->NewStringUTF(error != nullptr ? error : "dlopen failed");
    }
    if (g_preloaded_count < 32) {
        g_preloaded_handles[g_preloaded_count++] = handle;
    }
    return env->NewStringUTF("");
}

extern "C" JNIEXPORT jint JNICALL
Java_org_levimc_launcher_core_bridge_ArmBridge_nativeDetectModAbi(
    JNIEnv *env,
    jclass,
    jstring jpath) {
    if (env == nullptr || jpath == nullptr) {
        return static_cast<jint>(levi::armbridge::ModAbi::Invalid);
    }

    const char *path = env->GetStringUTFChars(jpath, nullptr);
    if (path == nullptr) {
        return static_cast<jint>(levi::armbridge::ModAbi::Invalid);
    }

    const levi::armbridge::ModAbi abi = levi::armbridge::DetectElfAbi(path);
    env->ReleaseStringUTFChars(jpath, path);
    return static_cast<jint>(abi);
}

extern "C" JNIEXPORT jint JNICALL
Java_org_levimc_launcher_core_bridge_ArmBridge_nativeBridgeRole(
    JNIEnv *,
    jclass) {
#if defined(__aarch64__)
    return levi::armbridge::kBridgeRoleHostArm64;
#elif defined(__arm__)
    return levi::armbridge::kBridgeRoleClientArm32;
#else
    return levi::armbridge::kBridgeRoleUnknown;
#endif
}
