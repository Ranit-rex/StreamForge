#include <jni.h>
#include <stdint.h>
#include <stdlib.h>
#include <string.h>
#include "tinyasr.h"

static tinyasr_models *model = NULL;
static tinyasr_session *session = NULL;

JNIEXPORT jstring JNICALL Java_app_streamforge_ui_TinyAsrNative_open(JNIEnv *env, jobject self, jstring modelPath, jstring vadPath, jstring language) {
    const char *asr = (*env)->GetStringUTFChars(env, modelPath, NULL);
    const char *vad = (*env)->GetStringUTFChars(env, vadPath, NULL);
    const char *lang = (*env)->GetStringUTFChars(env, language, NULL);
    char err[512] = {0};
    if (session) { tinyasr_session_free(session); session = NULL; }
    if (model) { tinyasr_free(model); model = NULL; }
    model = tinyasr_load_file(asr, vad, err, sizeof(err));
    if (model) {
        tinyasr_set_threads(model, 2);
        session = tinyasr_session_new(model, lang, NULL, 1, 0, err, sizeof(err));
        if (!session) { tinyasr_free(model); model = NULL; }
    }
    (*env)->ReleaseStringUTFChars(env, modelPath, asr);
    (*env)->ReleaseStringUTFChars(env, vadPath, vad);
    (*env)->ReleaseStringUTFChars(env, language, lang);
    return (*env)->NewStringUTF(env, session ? "" : (err[0] ? err : "TinyASR load failed"));
}
JNIEXPORT jstring JNICALL Java_app_streamforge_ui_TinyAsrNative_push(JNIEnv *env, jobject self, jshortArray samples, jint count) {
    if (!session || count <= 0) return (*env)->NewStringUTF(env, "[]");
    jshort *pcm = (*env)->GetShortArrayElements(env, samples, NULL);
    float *floats = malloc(sizeof(float) * (size_t)count);
    if (!floats) { (*env)->ReleaseShortArrayElements(env, samples, pcm, JNI_ABORT); return (*env)->NewStringUTF(env, "[]"); }
    for (int i = 0; i < count; i++) floats[i] = pcm[i] / 32768.0f;
    const char *result = tinyasr_session_push(session, floats, (size_t)count);
    jstring json = (*env)->NewStringUTF(env, result ? result : "[]");
    free(floats);
    (*env)->ReleaseShortArrayElements(env, samples, pcm, JNI_ABORT);
    return json;
}
JNIEXPORT jstring JNICALL Java_app_streamforge_ui_TinyAsrNative_finish(JNIEnv *env, jobject self) {
    const char *result = session ? tinyasr_session_finish(session) : NULL;
    jstring json = (*env)->NewStringUTF(env, result ? result : "[]");
    if (session) { tinyasr_session_free(session); session = NULL; }
    return json;
}
JNIEXPORT void JNICALL Java_app_streamforge_ui_TinyAsrNative_close(JNIEnv *env, jobject self) {
    if (session) { tinyasr_session_free(session); session = NULL; }
    if (model) { tinyasr_free(model); model = NULL; }
}
