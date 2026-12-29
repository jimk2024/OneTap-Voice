package com.example.onetapvoice

import android.content.Context

/**
 * 左右手模式：右手模式下把主行两侧的按钮组整体镜像到中轴另一侧，
 * 方便单手握持时拇指够到退格 / 换行。
 */
enum class HandMode {
    LEFT,
    RIGHT;

    companion object {
        fun fromName(name: String?): HandMode =
            entries.firstOrNull { it.name == name } ?: LEFT
    }
}

/** 左右手选择的持久化（与配色、录音模式共用 onetap_ime 这份偏好） */
object HandModeStore {

    private const val PREFS = "onetap_ime"
    private const val KEY_HAND = "hand_mode"

    fun load(context: Context): HandMode {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return HandMode.fromName(prefs.getString(KEY_HAND, null))
    }

    fun save(context: Context, mode: HandMode) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_HAND, mode.name)
            .apply()
    }
}
