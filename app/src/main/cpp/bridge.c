// JNI bridge between Java and the Blood engine. No logic lives here.
#include <jni.h>
#include <stdlib.h>
#include "djcore.h"

JNIEXPORT jlong JNICALL Java_com_coredj_dl_net_Core_create(JNIEnv *env, jclass c) {
    (void)env; (void)c;
    return (jlong)dj_new();
}

JNIEXPORT void JNICALL Java_com_coredj_dl_net_Core_destroy(JNIEnv *env, jclass c, jlong h) {
    (void)env; (void)c;
    dj_free((uint64_t)h);
}

static void fail(JNIEnv *env, const char *msg) {
    jclass k = (*env)->FindClass(env, "java/lang/IllegalStateException");
    if (k) (*env)->ThrowNew(env, k, msg ? msg : "engine stopped");
}

// Feeds one event; answers the actions to carry out, or null when there are none.
JNIEXPORT jbyteArray JNICALL Java_com_coredj_dl_net_Core_event(JNIEnv *env, jclass c, jlong h, jbyteArray in) {
    (void)c;
    jsize len = (*env)->GetArrayLength(env, in);
    jbyte *bytes = (*env)->GetByteArrayElements(env, in, NULL);
    if (!bytes) return NULL;
    int64_t n = dj_event((uint64_t)h, (const uint8_t *)bytes, (size_t)len);
    (*env)->ReleaseByteArrayElements(env, in, bytes, JNI_ABORT);
    if (n == -2) { fail(env, "engine handle is gone"); return NULL; }
    // A refused call returns 0 and leaves a trap record.
    if (n == 0 && blood_last_trap_code() != 0) { fail(env, blood_last_trap_msg()); return NULL; }
    if (n <= 0) return NULL;
    uint8_t *buf = malloc((size_t)n);
    if (!buf) { fail(env, "out of memory"); return NULL; }
    uint64_t got = dj_take((uint64_t)h, buf, (size_t)n);
    jbyteArray out = got ? (*env)->NewByteArray(env, (jsize)got) : NULL;
    if (out) (*env)->SetByteArrayRegion(env, out, 0, (jsize)got, (const jbyte *)buf);
    free(buf);
    return out;
}

JNIEXPORT jboolean JNICALL Java_com_coredj_dl_net_Core_signature(JNIEnv *env, jclass c, jint format, jbyteArray head) {
    (void)c;
    jsize len = (*env)->GetArrayLength(env, head);
    jbyte *bytes = (*env)->GetByteArrayElements(env, head, NULL);
    if (!bytes) return JNI_FALSE;
    uint32_t ok = dj_signature((uint32_t)format, (const uint8_t *)bytes, (size_t)len);
    (*env)->ReleaseByteArrayElements(env, head, bytes, JNI_ABORT);
    return ok ? JNI_TRUE : JNI_FALSE;
}
