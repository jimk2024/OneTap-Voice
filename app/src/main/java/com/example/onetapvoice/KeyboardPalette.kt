package com.example.onetapvoice

import android.content.Context

/**
 * 输入法面板的两套配色。
 * 只换颜色，不改布局与尺寸：所有按钮、胶囊的位置在任意配色下完全一致。
 */
enum class KeyboardPalette(val swatchAccent: Long, val swatchSurface: Long) {

    /** 橙白 · 默认：固定纯白面板 + 电光橙，不随系统深浅色变化 */
    ORANGE_WHITE(0xFFFF5A36, 0xFFFFFFFF),

    /** 黑绿：固定近黑面板 + 荧光绿强调色（不随系统深浅色变化） */
    BLACK_GREEN(0xFF34D399, 0xFF0B1410);

    companion object {
        fun fromName(name: String?): KeyboardPalette =
            entries.firstOrNull { it.name == name } ?: ORANGE_WHITE
    }
}

/** 配色选择的持久化（与录音模式共用 onetap_ime 这份偏好） */
object KeyboardPaletteStore {

    private const val PREFS = "onetap_ime"
    private const val KEY_PALETTE = "keyboard_palette"

    fun load(context: Context): KeyboardPalette {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return KeyboardPalette.fromName(prefs.getString(KEY_PALETTE, null))
    }

    fun save(context: Context, palette: KeyboardPalette) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_PALETTE, palette.name)
            .apply()
    }
}
