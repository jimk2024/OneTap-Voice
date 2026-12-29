package com.example.onetapvoice

import android.content.Context
import android.util.Log
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.util.zip.GZIPInputStream

/**
 * 把打包在 `assets/tinyasr/` 下的真实模型装到 App 私有目录。
 *
 * 需要两个文件，缺一不可：
 * - 识别模型 `.tzf`（中文是 `zh.tzf`，37MB），TinyASR 要求**未压缩**；
 * - `silero_vad.onnx`（约 2MB），负责判断说话/静音与句子边界。
 *
 * AGP 合并 assets 时会自动把 `*.gz` 解压并去掉后缀（APK 里看到的是 `zh.tzf` / `silero_vad.onnx`），
 * 但这里仍按 gzip 魔数兜底：万一拿到的是 `.gz`，边读边解压，交给原生层的永远是原始文件。
 * 先写 `*.part` 再原子改名，避免进程中途被杀后加载到半截模型。
 */
object ModelInstaller {

    private const val TAG = "TinyAsrModel"
    private const val ASSET_DIR = "tinyasr"
    private const val INSTALL_DIR = "tinyasr"
    private const val PART_SUFFIX = ".part"
    private const val BUFFER_SIZE = 256 * 1024

    /** 安装好的两个模型文件 */
    data class Installed(val asr: File, val vad: File)

    /** 返回已就绪的模型路径；缺文件返回 null，调用方回退 Mock */
    fun ensureModels(context: Context): Installed? {
        val installDir = File(context.filesDir, INSTALL_DIR)
        if (!installDir.isDirectory && !installDir.mkdirs()) {
            Log.w(TAG, "无法创建模型目录：$installDir")
            return null
        }

        val asr = ensure(
            context,
            installDir,
            candidates = listOf("zh.tzf.gz", "zh.tzf", "model.tzf.gz", "model.tzf"),
            installName = "model.tzf"
        )
        val vad = ensure(
            context,
            installDir,
            candidates = listOf("silero_vad.onnx.gz", "silero_vad.onnx"),
            installName = "silero_vad.onnx"
        )
        if (asr == null || vad == null) {
            Log.w(TAG, "assets/$ASSET_DIR 缺少模型文件（需要 zh.tzf.gz 与 silero_vad.onnx.gz）")
            return null
        }
        return Installed(asr, vad)
    }

    private fun ensure(context: Context, installDir: File, candidates: List<String>, installName: String): File? {
        val target = File(installDir, installName)
        if (target.isFile && target.length() > 0L) return target

        val assetName = candidates.firstOrNull { exists(context, "$ASSET_DIR/$it") }
        if (assetName == null) {
            Log.w(TAG, "assets 里找不到 ${candidates.joinToString("/")}")
            return null
        }

        val part = File(installDir, "$installName$PART_SUFFIX")
        return runCatching {
            context.assets.open("$ASSET_DIR/$assetName").use { input ->
                FileOutputStream(part).use { output -> copyMaybeInflated(input, output) }
            }
            check(part.renameTo(target)) { "改名失败：$part -> $target" }
            Log.i(TAG, "已安装 $installName（${target.length() / 1024 / 1024} MB）")
            target
        }.getOrElse { error ->
            Log.e(TAG, "安装 $installName 失败", error)
            part.delete()
            null
        }
    }

    /** 是 gzip 就边读边解压，否则原样拷贝 —— 全程流式，不把 37MB 读进内存 */
    private fun copyMaybeInflated(input: InputStream, output: FileOutputStream) {
        val head = ByteArray(2)
        val headRead = readFully(input, head)
        val isGzip = headRead == 2 && head[0] == 0x1F.toByte() && head[1] == 0x8B.toByte()
        if (isGzip) {
            GZIPInputStream(input, BUFFER_SIZE).use { gzip -> gzip.copyTo(output, BUFFER_SIZE) }
        } else {
            if (headRead > 0) output.write(head, 0, headRead)
            input.copyTo(output, BUFFER_SIZE)
        }
        output.flush()
    }

    private fun readFully(input: InputStream, buffer: ByteArray): Int {
        var read = 0
        while (read < buffer.size) {
            val count = input.read(buffer, read, buffer.size - read)
            if (count <= 0) break
            read += count
        }
        return read
    }

    private fun exists(context: Context, assetPath: String): Boolean =
        runCatching { context.assets.open(assetPath).use { true } }.getOrDefault(false)
}
