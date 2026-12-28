#include <jni.h>
#include <stdlib.h>
#include <string.h>

static char *g_saved_buffer = NULL;
static size_t g_saved_length = 0;

JNIEXPORT jstring JNICALL
Java_org_levimc_launcher_util_ProcessNameNative_rename(JNIEnv *env, jclass cls, jstring name) {
    if (name == NULL) {
        return NULL;
    }
    const char *wanted = (*env)->GetStringUTFChars(env, name, NULL);
    if (wanted == NULL) {
        return NULL;
    }
    char *current = (char *) getprogname();
    jstring saved = NULL;
    if (current != NULL && g_saved_buffer == NULL) {
        size_t current_length = strlen(current);
        size_t wanted_length = strlen(wanted);
        if (wanted_length > 0 && wanted_length <= current_length) {
            saved = (*env)->NewStringUTF(env, current);
            if (saved != NULL) {
                memcpy(current, wanted, wanted_length);
                memset(current + wanted_length, 0, current_length - wanted_length);
                setprogname(current);
                g_saved_buffer = current;
                g_saved_length = current_length;
            }
        }
    }
    (*env)->ReleaseStringUTFChars(env, name, wanted);
    return saved;
}

JNIEXPORT jboolean JNICALL
Java_org_levimc_launcher_util_ProcessNameNative_restore(JNIEnv *env, jclass cls, jstring name) {
    if (name == NULL) {
        return JNI_FALSE;
    }
    const char *wanted = (*env)->GetStringUTFChars(env, name, NULL);
    if (wanted == NULL) {
        return JNI_FALSE;
    }
    char *current = (char *) getprogname();
    jboolean restored = JNI_FALSE;
    size_t wanted_length = strlen(wanted);
    if (current != NULL && current == g_saved_buffer && wanted_length <= g_saved_length) {
        memcpy(current, wanted, wanted_length + 1);
        setprogname(current);
        restored = JNI_TRUE;
    }
    if (restored == JNI_TRUE) {
        g_saved_buffer = NULL;
        g_saved_length = 0;
    }
    (*env)->ReleaseStringUTFChars(env, name, wanted);
    return restored;
}
