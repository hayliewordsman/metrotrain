#include <jni.h>
#include <dlfcn.h>
#include <stdlib.h>
#include <string.h>
#include <android/log.h>

#define LOG_TAG "MetroTD"
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

typedef int (*fn_td_create_client_id)(void);
typedef void (*fn_td_send)(int client_id, const char *request);
typedef const char *(*fn_td_receive)(double timeout);
typedef const char *(*fn_td_execute)(const char *request);

static void *g_handle = NULL;
static fn_td_create_client_id p_td_create_client_id = NULL;
static fn_td_send p_td_send = NULL;
static fn_td_receive p_td_receive = NULL;
static fn_td_execute p_td_execute = NULL;

static int ensure_loaded(void) {
    if (p_td_create_client_id && p_td_send && p_td_receive && p_td_execute) {
        return 1;
    }
    g_handle = dlopen("libtdjson.so", RTLD_NOW | RTLD_GLOBAL);
    if (!g_handle) {
        LOGE("dlopen(libtdjson.so) failed: %s", dlerror());
        return 0;
    }
    p_td_create_client_id = (fn_td_create_client_id) dlsym(g_handle, "td_create_client_id");
    p_td_send             = (fn_td_send) dlsym(g_handle, "td_send");
    p_td_receive          = (fn_td_receive) dlsym(g_handle, "td_receive");
    p_td_execute          = (fn_td_execute) dlsym(g_handle, "td_execute");
    if (!p_td_create_client_id || !p_td_send || !p_td_receive || !p_td_execute) {
        LOGE("dlsym failed on libtdjson.so");
        return 0;
    }
    return 1;
}

static char *copy_utf8_bytes(JNIEnv *env, jbyteArray arr) {
    if (!arr) return NULL;
    jsize len = (*env)->GetArrayLength(env, arr);
    char *buf = (char *) malloc((size_t) len + 1);
    if (!buf) return NULL;
    if (len > 0) {
        (*env)->GetByteArrayRegion(env, arr, 0, len, (jbyte *) buf);
    }
    buf[len] = '\0';
    return buf;
}

static jbyteArray make_utf8_bytes(JNIEnv *env, const char *str) {
    if (!str) return NULL;
    size_t len = strlen(str);
    jbyteArray out = (*env)->NewByteArray(env, (jsize) len);
    if (!out) return NULL;
    if (len > 0) {
        (*env)->SetByteArrayRegion(env, out, 0, (jsize) len, (const jbyte *) str);
    }
    return out;
}

JNIEXPORT jboolean JNICALL
Java_com_metrosuite_metrogram_TdBridge_nativeInit(JNIEnv *env, jclass clazz) {
    (void) env;
    (void) clazz;
    return ensure_loaded() ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jint JNICALL
Java_com_metrosuite_metrogram_TdBridge_nativeCreateClientId(JNIEnv *env, jclass clazz) {
    (void) env;
    (void) clazz;
    if (!ensure_loaded()) return -1;
    return (jint) p_td_create_client_id();
}

JNIEXPORT void JNICALL
Java_com_metrosuite_metrogram_TdBridge_nativeSend(JNIEnv *env, jclass clazz,
                                                  jint clientId, jbyteArray jsonBytes) {
    (void) clazz;
    if (!ensure_loaded() || !jsonBytes) return;
    char *req = copy_utf8_bytes(env, jsonBytes);
    if (!req) return;
    p_td_send((int) clientId, req);
    free(req);
}

JNIEXPORT jbyteArray JNICALL
Java_com_metrosuite_metrogram_TdBridge_nativeReceive(JNIEnv *env, jclass clazz, jdouble timeout) {
    (void) clazz;
    if (!ensure_loaded()) return NULL;
    const char *res = p_td_receive((double) timeout);
    if (!res) return NULL;
    return make_utf8_bytes(env, res);
}

JNIEXPORT jbyteArray JNICALL
Java_com_metrosuite_metrogram_TdBridge_nativeExecute(JNIEnv *env, jclass clazz, jbyteArray jsonBytes) {
    (void) clazz;
    if (!ensure_loaded() || !jsonBytes) return NULL;
    char *req = copy_utf8_bytes(env, jsonBytes);
    if (!req) return NULL;
    const char *res = p_td_execute(req);
    free(req);
    if (!res) return NULL;
    return make_utf8_bytes(env, res);
}
