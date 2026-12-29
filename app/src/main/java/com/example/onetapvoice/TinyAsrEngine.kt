package com.example.onetapvoice

import android.content.Context
import android.util.Log
import java.io.File

/**
 * 离线语音识别引擎抽象。
 *
 * 约定音频格式：16kHz / 单声道 / PCM 16-bit，按 20ms（320 采样）一帧喂入。
 * 第一遍（startStream + feedAudio）产出实时草稿，第二遍（finishStream）做上下文精修。
 */
interface TinyAsrEngine {

    /** 加载模型；[modelPath] 可以是资源路径或绝对路径 */
    fun initModel(context: Context, modelPath: String)

    /** 开始流式识别；草稿文本与语种通过 [onPartialResult] 回调（语种如 "中"、"EN"） */
    fun startStream(onPartialResult: (text: String, language: String) -> Unit)

    /** 喂入一帧 16kHz 单声道 PCM 音频 */
    fun feedAudio(pcmData: ShortArray)

    /** 停止录音并触发第二遍精修，返回带标点的最终文本；无结果返回空串 */
    fun finishStream(): String

    /** 释放底层资源 */
    fun release()
}

/**
 * 真实 TinyASR 引擎（Telegram TinyASR，经 crate `tinyasr` 0.1 接入）。
 *
 * 调用链：`NativeTinyAsrEngine` →（JNI）`libtinyasr_jni.so` →（C ABI）`libtinyasr_android.so` → `tinyasr` crate。
 * 模型是两个文件：`model.tzf`（识别，未压缩）+ `silero_vad.onnx`（VAD）。
 * 两个库与两个模型都由 [AsrEngineProvider] 做就绪判断；缺任何一个 [AsrEngineProvider.create] 返回 null，
 * 输入法会明确提示「离线模型不可用」，不会退化成假识别。
 *
 * 重新编译原生库：`powershell -ExecutionPolicy Bypass -File native\build-android.ps1 -Abi all`
 */
class NativeTinyAsrEngine(private val languages: String = "zh-Hans") : TinyAsrEngine {

    private var handle: Long = 0L
    private var partialCallback: ((String, String) -> Unit)? = null

    /**
     * [modelPath] 是解压后的 `.tzf` 绝对路径；Silero VAD 要求与它同目录的 `silero_vad.onnx`。
     * 两个文件都由 [ModelInstaller] 从 assets 装到私有目录。
     */
    override fun initModel(context: Context, modelPath: String) {
        require(ensureLoaded()) { "未能加载 libtinyasr_jni.so，请确认 jniLibs 下已有该库" }
        val tzf = File(modelPath)
        check(tzf.isFile) { "找不到识别模型：$modelPath" }
        val vadPath = File(tzf.parentFile, VAD_FILE_NAME).absolutePath
        check(File(vadPath).isFile) { "找不到 VAD 模型：$vadPath" }
        handle = nativeInit(tzf.absolutePath, vadPath, languages)
        check(handle != 0L) { "TinyASR 模型加载失败：$modelPath" }
        Log.i(TAG, "Native 引擎初始化完成：${tzf.name} + $VAD_FILE_NAME，语种=$languages")
    }

    override fun startStream(onPartialResult: (text: String, language: String) -> Unit) {
        check(handle != 0L) { "请先调用 initModel()" }
        partialCallback = onPartialResult
        nativeStartStream(handle, this)
    }

    override fun feedAudio(pcmData: ShortArray) {
        if (handle == 0L || pcmData.isEmpty()) return
        nativeFeedAudio(handle, pcmData, pcmData.size)
    }

    override fun finishStream(): String {
        if (handle == 0L) return ""
        return nativeFinishStream(handle)
    }

    override fun release() {
        if (handle != 0L) {
            nativeRelease(handle)
            handle = 0L
        }
        partialCallback = null
    }

    /** 供 JNI 回调首遍草稿：native 侧通过 CallVoidMethod 调用本方法 */
    private fun onNativePartial(text: String, language: String) {
        partialCallback?.invoke(text, language)
    }

    private companion object {
        const val TAG = "NativeTinyAsr"
        const val VAD_FILE_NAME = "silero_vad.onnx"

        /**
         * 优先加载 JNI 桥接库（依赖 libtinyasr_android.so），
         * 若把 C ABI 与 JNI 合并进同一个库，也会回退尝试 `tinyasr`。
         */
        val LIBRARY_NAMES = arrayOf("tinyasr_jni", "tinyasr_android")

        @Volatile
        private var libraryLoaded = false

        fun ensureLoaded(): Boolean {
            if (libraryLoaded) return true
            for (name in LIBRARY_NAMES) {
                val loaded = runCatching {
                    System.loadLibrary(name)
                    true
                }.getOrElse { error ->
                    Log.w(TAG, "loadLibrary(\"$name\") 失败：${error.message}")
                    false
                }
                if (loaded) {
                    libraryLoaded = true
                    return true
                }
            }
            return false
        }

        @JvmStatic
        private external fun nativeInit(tzfPath: String, vadPath: String, languages: String): Long

        @JvmStatic
        private external fun nativeStartStream(handle: Long, callback: Any)

        @JvmStatic
        private external fun nativeFeedAudio(handle: Long, pcm: ShortArray, length: Int)

        @JvmStatic
        private external fun nativeFinishStream(handle: Long): String

        @JvmStatic
        private external fun nativeRelease(handle: Long)
    }
}
