/*
 * TinyASR 的 JNI 桥接层。
 *
 *   Kotlin(NativeTinyAsrEngine)  --JNI-->  libtinyasr_jni.so  --C ABI-->  libtinyasr_android.so（tinyasr crate）
 *
 * 之所以拆成两个 .so：Rust 侧只暴露 C ABI（native/tinyasr-android/include/tinyasr.h），不依赖 JNI 头文件；
 * 这一层负责句柄封装、jshortArray→int16_t*、草稿回调回到 Kotlin 线程的切换。
 */
#include <jni.h>
#include <android/log.h>

#include "tinyasr.h"

#define LOG_TAG "TinyAsrJni"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

namespace {

JavaVM *g_vm = nullptr;

struct Session {
    TinyAsrHandle *handle = nullptr;
    jobject callback = nullptr;  // NativeTinyAsrEngine 的全局引用
};

inline Session *fromRaw(jlong raw) { return reinterpret_cast<Session *>(raw); }

/** 第一遍草稿回调：可能来自 Rust 的识别线程，需要临时 attach 到 JVM */
void onPartial(const char *text, const char *language, void *userData) {
    auto *session = static_cast<Session *>(userData);
    if (session == nullptr || session->callback == nullptr || g_vm == nullptr) return;

    JNIEnv *env = nullptr;
    bool attached = false;
    const jint state = g_vm->GetEnv(reinterpret_cast<void **>(&env), JNI_VERSION_1_6);
    if (state == JNI_EDETACHED) {
        if (g_vm->AttachCurrentThread(&env, nullptr) != JNI_OK) return;
        attached = true;
    } else if (state != JNI_OK || env == nullptr) {
        return;
    }

    jclass cls = env->GetObjectClass(session->callback);
    if (cls != nullptr) {
        jmethodID method =
            env->GetMethodID(cls, "onNativePartial", "(Ljava/lang/String;Ljava/lang/String;)V");
        if (method != nullptr) {
            jstring jText = env->NewStringUTF(text != nullptr ? text : "");
            jstring jLang = env->NewStringUTF(language != nullptr ? language : "");
            env->CallVoidMethod(session->callback, method, jText, jLang);
            if (env->ExceptionCheck()) {
                env->ExceptionDescribe();
                env->ExceptionClear();
            }
            env->DeleteLocalRef(jText);
            env->DeleteLocalRef(jLang);
        } else {
            LOGE("找不到 onNativePartial(Ljava/lang/String;Ljava/lang/String;)V");
        }
        env->DeleteLocalRef(cls);
    }

    if (attached) g_vm->DetachCurrentThread();
}

}  // namespace

extern "C" JNIEXPORT jint JNICALL JNI_OnLoad(JavaVM *vm, void * /*reserved*/) {
    g_vm = vm;
    LOGI("libtinyasr_jni 已加载：tinyasr=%s stub=%d", tinyasr_version(), tinyasr_is_stub());
    return JNI_VERSION_1_6;
}

extern "C" JNIEXPORT jlong JNICALL
Java_com_example_onetapvoice_NativeTinyAsrEngine_nativeInit(
    JNIEnv *env, jclass, jstring tzfPath, jstring vadPath, jstring langs) {
    if (tzfPath == nullptr || vadPath == nullptr) return 0;
    const char *tzf = env->GetStringUTFChars(tzfPath, nullptr);
    const char *vad = env->GetStringUTFChars(vadPath, nullptr);
    const char *lang = langs != nullptr ? env->GetStringUTFChars(langs, nullptr) : nullptr;

    TinyAsrHandle *handle = tinyasr_create(tzf, vad, lang);

    if (lang != nullptr) env->ReleaseStringUTFChars(langs, lang);
    env->ReleaseStringUTFChars(vadPath, vad);
    env->ReleaseStringUTFChars(tzfPath, tzf);
    if (handle == nullptr) {
        LOGE("tinyasr_create 返回空句柄（模型或 VAD 加载失败，见 TinyAsrRust 日志）");
        return 0;
    }

    auto *session = new Session();
    session->handle = handle;
    return reinterpret_cast<jlong>(session);
}

extern "C" JNIEXPORT void JNICALL
Java_com_example_onetapvoice_NativeTinyAsrEngine_nativeStartStream(
    JNIEnv *env, jclass, jlong rawHandle, jobject callback) {
    Session *session = fromRaw(rawHandle);
    if (session == nullptr || session->handle == nullptr) return;

    if (session->callback != nullptr) {
        env->DeleteGlobalRef(session->callback);
        session->callback = nullptr;
    }
    if (callback != nullptr) {
        session->callback = env->NewGlobalRef(callback);
    }
    tinyasr_set_partial_callback(session->handle, onPartial, session);
    if (tinyasr_start(session->handle) != 0) {
        LOGE("tinyasr_start 失败");
    }
}

extern "C" JNIEXPORT void JNICALL
Java_com_example_onetapvoice_NativeTinyAsrEngine_nativeFeedAudio(
    JNIEnv *env, jclass, jlong rawHandle, jshortArray pcm, jint length) {
    Session *session = fromRaw(rawHandle);
    if (session == nullptr || session->handle == nullptr || pcm == nullptr) return;

    const jsize size = env->GetArrayLength(pcm);
    jsize usable = length > 0 && length <= size ? length : size;
    if (usable <= 0) return;

    jshort *samples = env->GetShortArrayElements(pcm, nullptr);
    if (samples == nullptr) return;
    tinyasr_feed(session->handle, reinterpret_cast<const int16_t *>(samples), usable);
    env->ReleaseShortArrayElements(pcm, samples, JNI_ABORT);
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_example_onetapvoice_NativeTinyAsrEngine_nativeFinishStream(JNIEnv *env, jclass, jlong rawHandle) {
    Session *session = fromRaw(rawHandle);
    if (session == nullptr || session->handle == nullptr) return env->NewStringUTF("");

    char *result = tinyasr_finish(session->handle);
    jstring text = env->NewStringUTF(result != nullptr ? result : "");
    tinyasr_string_free(result);
    return text;
}

extern "C" JNIEXPORT void JNICALL
Java_com_example_onetapvoice_NativeTinyAsrEngine_nativeRelease(JNIEnv *env, jclass, jlong rawHandle) {
    Session *session = fromRaw(rawHandle);
    if (session == nullptr) return;

    if (session->callback != nullptr) {
        env->DeleteGlobalRef(session->callback);
        session->callback = nullptr;
    }
    if (session->handle != nullptr) {
        tinyasr_destroy(session->handle);
        session->handle = nullptr;
    }
    delete session;
}
