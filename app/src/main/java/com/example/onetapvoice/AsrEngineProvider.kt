package com.example.onetapvoice

import android.content.Context
import android.util.Log

/**
 * 识别引擎工厂：只提供真实的 TinyASR（crate `tinyasr` + 打包的中文模型）。
 *
 * 没有 Mock 兜底 —— 模型缺失、ABI 不匹配或模型损坏时返回 null，
 * 由 [OneTapImeService] 给出明确提示，避免出现「假识别」把不存在的文字打上屏。
 */
object AsrEngineProvider {

    private const val TAG = "AsrEngineProvider"

    /** 中文模型自报语种是 "zh-Hans" / "zh-Hant"；写 "zh" 匹配不上会被当成「全部语种」 */
    private const val LANGUAGES = "zh-Hans"

    /** 返回已加载模型的真实引擎；模型/原生库不可用返回 null（原因见 logcat） */
    fun create(context: Context): TinyAsrEngine? {
        val models = ModelInstaller.ensureModels(context)
        if (models == null) {
            Log.e(TAG, "模型未就位：assets/tinyasr 下需要 zh.tzf.gz 与 silero_vad.onnx.gz")
            return null
        }

        val engine = NativeTinyAsrEngine(LANGUAGES)
        return runCatching {
            engine.initModel(context, models.asr.absolutePath)
            Log.i(TAG, "已启用真实 TinyASR：${models.asr.name} + ${models.vad.name}，语种 $LANGUAGES")
            engine
        }.getOrElse { error ->
            Log.e(TAG, "原生引擎初始化失败：${error.message}", error)
            runCatching { engine.release() }
            null
        }
    }
}
