package com.example.onetapvoice

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.log10
import kotlin.math.sqrt

/**
 * AudioRecord 采集器：16kHz、单声道、PCM 16-bit，并按 20ms 一帧
 * 计算 RMS 音量归一化到 0f..1f，同时把 PCM 块交给识别引擎。
 */
class AudioRecorderManager(private val context: Context) {

    private val _amplitude = MutableStateFlow(0f)
    val amplitude: StateFlow<Float> = _amplitude.asStateFlow()

    private var audioRecord: AudioRecord? = null
    private var worker: Thread? = null

    @Volatile
    private var recording = false

    fun start(onChunk: (ShortArray, Int) -> Unit): Boolean {
        if (recording) return true
        if (!hasMicPermission()) return false

        val minBufferBytes = AudioRecord.getMinBufferSize(SAMPLE_RATE, CHANNEL_CONFIG, AUDIO_FORMAT)
        if (minBufferBytes <= 0) return false
        val bufferBytes = maxOf(minBufferBytes, FRAME_SAMPLES * 2 * 4)

        val record = runCatching {
            AudioRecord(
                MediaRecorder.AudioSource.VOICE_RECOGNITION,
                SAMPLE_RATE,
                CHANNEL_CONFIG,
                AUDIO_FORMAT,
                bufferBytes
            )
        }.getOrNull() ?: return false

        if (record.state != AudioRecord.STATE_INITIALIZED) {
            record.release()
            return false
        }

        audioRecord = record
        recording = true
        return runCatching {
            record.startRecording()
            worker = Thread({ readLoop(record, onChunk) }, "OneTapAudioRecord").apply {
                priority = Thread.MAX_PRIORITY
                start()
            }
            true
        }.getOrElse {
            recording = false
            audioRecord = null
            runCatching { record.release() }
            false
        }
    }

    fun stop() {
        recording = false
        val record = audioRecord
        runCatching { record?.stop() }
        worker?.let { runCatching { it.join(300) } }
        worker = null
        runCatching { record?.release() }
        audioRecord = null
        _amplitude.value = 0f
    }

    private fun readLoop(record: AudioRecord, onChunk: (ShortArray, Int) -> Unit) {
        val frame = ShortArray(FRAME_SAMPLES)
        while (recording) {
            val read = runCatching { record.read(frame, 0, frame.size) }.getOrDefault(0)
            if (read <= 0) {
                if (read == AudioRecord.ERROR_INVALID_OPERATION || read == AudioRecord.ERROR_DEAD_OBJECT) break
                continue
            }
            _amplitude.value = normalizeRms(frame, read)
            onChunk(frame.copyOf(read), read)
        }
    }

    /** RMS → dBFS，以 -60dB 为静音下限，线性映射到 0f..1f */
    private fun normalizeRms(samples: ShortArray, count: Int): Float {
        var sum = 0.0
        for (index in 0 until count) {
            val value = samples[index].toDouble()
            sum += value * value
        }
        val rms = sqrt(sum / count)
        if (rms < 1.0) return 0f
        val dbfs = 20.0 * log10(rms / Short.MAX_VALUE)
        return ((dbfs + 60.0) / 60.0).coerceIn(0.0, 1.0).toFloat()
    }

    private fun hasMicPermission(): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED

    companion object {
        const val SAMPLE_RATE = 16_000
        const val FRAME_DURATION_MS = 20
        private const val FRAME_SAMPLES = SAMPLE_RATE / 1000 * FRAME_DURATION_MS
        private const val CHANNEL_CONFIG = AudioFormat.CHANNEL_IN_MONO
        private const val AUDIO_FORMAT = AudioFormat.ENCODING_PCM_16BIT
    }
}
