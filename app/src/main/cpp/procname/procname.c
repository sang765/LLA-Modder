#include <jni.h>
#include <stdlib.h>
#include <string.h>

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
    if (current != NULL) {
        size_t current_length = strlen(current);
        size_t wanted_length = strlen(wanted);
        if (wanted_length > 0 && wanted_length <= current_length) {
            saved = (*env)->NewStringUTF(env, current);
            if (saved != NULL) {
                memcpy(current, wanted, wanted_length);
                memset(current + wanted_length, 0, current_length - wanted_length);
                setprogname(current);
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
    if (current != NULL) {
        memcpy(current, wanted, strlen(wanted) + 1);
        setprogname(current);
        restored = JNI_TRUE;
    }
    (*env)->ReleaseStringUTFChars(env, name, wanted);
    return restored;
}
