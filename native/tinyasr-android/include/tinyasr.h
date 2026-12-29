/*
 * TinyASR 的 Android C ABI。
 *
 *   Kotlin(NativeTinyAsrEngine) --JNI--> libtinyasr_jni.so --C ABI--> libtinyasr_android.so（本 crate）
 *
 * 本 crate 不重新实现识别算法，直接把官方 `tinyasr` crate（Telegram TinyASR，Zipformer2 流式 +
 * 全上下文精修 + Silero VAD）包一层 C 接口：喂 i16 PCM 进来，拿草稿回调和最终文本出去。
 */
#ifndef TINYASR_H
#define TINYASR_H

#include <stdint.h>

#ifdef __cplusplus
extern "C" {
#endif

typedef struct TinyAsrHandle TinyAsrHandle;

/*
 * 第一遍实时草稿回调（在识别线程上调用，实现方需自行保证线程安全）。
 * text:     UTF-8 草稿文本（整段覆盖语义）
 * language: UTF-8 语种代码，例如 "zh" / "en"
 */
typedef void (*tinyasr_partial_cb)(const char *text, const char *language, void *user_data);

/*
 * 加载模型。
 * tzf_path:      识别模型 .tzf（**未压缩**，.tzf.gz 需要先解压）
 * vad_onnx_path: silero_vad.onnx（v5 / v6）
 * langs:         逗号分隔的语种代码（"zh" / "zh,en" / "" 表示模型全部语种）
 * 失败返回 NULL（原因打在 logcat: TinyAsrRust）。
 */
TinyAsrHandle *tinyasr_create(const char *tzf_path, const char *vad_onnx_path, const char *langs);

/* 注册草稿回调（在 tinyasr_start 之前调用） */
void tinyasr_set_partial_callback(TinyAsrHandle *handle, tinyasr_partial_cb cb, void *user_data);

/* 开始一次流式识别（非阻塞，真正解码在内部识别线程） */
int32_t tinyasr_start(TinyAsrHandle *handle);

/* 喂入 16kHz / 单声道 / PCM16（非阻塞，音频入队后立即返回） */
int32_t tinyasr_feed(TinyAsrHandle *handle, const int16_t *samples, int32_t count);

/*
 * 结束录音：等识别线程把队列里的音频跑完，再做全上下文精修，返回 UTF-8 最终文本。
 * 返回串由本库分配，调用方用完必须交给 tinyasr_string_free。
 */
char *tinyasr_finish(TinyAsrHandle *handle);

/* 释放 tinyasr_finish 返回的字符串 */
void tinyasr_string_free(char *text);

/* 销毁句柄、停止识别线程并释放模型内存 */
void tinyasr_destroy(TinyAsrHandle *handle);

/* 版本信息（静态字符串，无需释放） */
const char *tinyasr_version(void);

/* 恒为 0：这里已经是真实的 tinyasr 运行时，不再是桩 */
int32_t tinyasr_is_stub(void);

#ifdef __cplusplus
}
#endif

#endif /* TINYASR_H */
