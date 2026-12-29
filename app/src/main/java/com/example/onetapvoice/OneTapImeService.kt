package com.example.onetapvoice

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.inputmethodservice.InputMethodService
import android.util.Log
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.ComposeView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.example.onetapvoice.ui.theme.OneTapVoiceTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 无键盘语音输入法：只保留一个声波胶囊，音频走 AudioRecord（16k/单声道/16bit），
 * 全程离线，不向任何服务端上传音频。
 */
class OneTapImeService : InputMethodService(), LifecycleOwner, SavedStateRegistryOwner {

    private val lifecycleRegistry = LifecycleRegistry(this)
    private val savedStateController = SavedStateRegistryController.create(this)
    private val uiScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val recorder by lazy { AudioRecorderManager(this) }
    private val uiState = MutableStateFlow(KeyboardUiState())
    private val prefs by lazy { getSharedPreferences("onetap_ime", MODE_PRIVATE) }

    /**
     * 真实 TinyASR 引擎，创建阶段在后台线程完成（解压模型 + 加载 .so）。
     * 没有 Mock 兜底：失败时保持 null，点麦克风会明确提示不可用。
     */
    @Volatile
    private var asrEngine: TinyAsrEngine? = null

    /** 引擎初始化失败（区分「还在加载」和「真的不可用」） */
    @Volatile
    private var engineFailed = false

    /** 本次录音实际使用的引擎（停止时沿用它做第二遍精修） */
    private var sessionEngine: TinyAsrEngine? = null

    /** 输入框里是否留有本次的 composing 草稿 */
    @Volatile
    private var hasComposing = false

    private var noticeJob: Job? = null

    override val lifecycle: Lifecycle get() = lifecycleRegistry
    override val savedStateRegistry: SavedStateRegistry
        get() = savedStateController.savedStateRegistry

    override fun onCreate() {
        super.onCreate()
        savedStateController.performAttach()
        savedStateController.performRestore(null)
        lifecycleRegistry.currentState = Lifecycle.State.CREATED
        // 上次选择的录音模式（点按 / 按住）、配色与左右手在输入法进程重启后仍然保留
        uiState.update {
            it.copy(
                mode = loadRecordingMode(),
                palette = KeyboardPaletteStore.load(this),
                hand = HandModeStore.load(this)
            )
        }
        // 解压模型 + 加载原生库可能要几百毫秒，放到 IO 线程，避免卡住输入法首次弹出
        uiScope.launch(Dispatchers.IO) {
            val engine = AsrEngineProvider.create(this@OneTapImeService)
            if (engine == null) {
                engineFailed = true
                Log.e(TAG, "没有可用的识别引擎，麦克风将提示不可用")
            } else {
                Log.i(TAG, "ASR 引擎就绪：${engine.javaClass.simpleName}")
                asrEngine = engine
            }
        }
        uiScope.launch {
            recorder.amplitude.collect { level ->
                if (uiState.value.phase == VoicePhase.RECORDING) {
                    uiState.update { it.copy(amplitude = level) }
                }
            }
        }
    }

    override fun onCreateInputView(): View {
        val composeView = ComposeView(this)
        // 输入视图挂在 IME 对话框窗口上，Compose 会在窗口根视图上查找 owner
        window?.window?.let { dialogWindow ->
            dialogWindow.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            val decor = dialogWindow.decorView
            decor.setViewTreeLifecycleOwner(this)
            decor.setViewTreeSavedStateRegistryOwner(this)
        }
        composeView.setViewTreeLifecycleOwner(this)
        composeView.setViewTreeSavedStateRegistryOwner(this)
        composeView.setContent {
            val state by uiState.collectAsState()
            OneTapVoiceTheme {
                OneTapVoiceKeyboard(
                    state = state,
                    onMicClick = ::onMicTap,
                    onHoldStart = ::onHoldStart,
                    onHoldEnd = ::onHoldEnd,
                    onHoldCancel = ::onHoldCancel,
                    onToggleMode = ::onToggleMode,
                    onDeleteOnce = ::onBackspace,
                    onEnter = ::onEnter,
                    onSwitchKeyboard = ::onSwitchKeyboard,
                    onOpenSettings = ::onOpenSettings
                )
            }
        }
        return composeView
    }

    override fun onStartInputView(info: EditorInfo?, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        // 在设置页改过配色 / 左右手后，下一次弹出键盘就用新设置
        val palette = KeyboardPaletteStore.load(this)
        val hand = HandModeStore.load(this)
        if (palette != uiState.value.palette || hand != uiState.value.hand) {
            uiState.update { it.copy(palette = palette, hand = hand) }
        }
        if (lifecycleRegistry.currentState == Lifecycle.State.CREATED) {
            lifecycleRegistry.currentState = Lifecycle.State.RESUMED
        }
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        cancelRecording()
        if (lifecycleRegistry.currentState == Lifecycle.State.RESUMED) {
            lifecycleRegistry.currentState = Lifecycle.State.CREATED
        }
        super.onFinishInputView(finishingInput)
    }

    override fun onDestroy() {
        cancelRecording()
        runCatching { asrEngine?.release() }
        uiScope.cancel()
        lifecycleRegistry.currentState = Lifecycle.State.DESTROYED
        super.onDestroy()
    }

    // region UI 回调

    private fun onMicTap() {
        when (uiState.value.phase) {
            VoicePhase.IDLE -> startRecording()
            VoicePhase.RECORDING -> stopRecording()
            VoicePhase.REFINING -> Unit
        }
    }

    private fun onBackspace() {
        currentInputConnection?.deleteSurroundingText(1, 0)
    }

    private fun onEnter() {
        val connection = currentInputConnection ?: return
        connection.sendKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ENTER))
        connection.sendKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_ENTER))
    }

    private fun onSwitchKeyboard() {
        Log.i(TAG, "onSwitchKeyboard：弹出输入法选择器")
        (getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager)
            ?.showInputMethodPicker()
    }

    /** 右下角齿轮：直接拉起 OneTap Voice 的设置页 */
    private fun onOpenSettings() {
        Log.i(TAG, "onOpenSettings：跳转设置页")
        startActivity(
            Intent(this, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            }
        )
    }

    // region 录音模式（点按 / 按住）

    private fun loadRecordingMode(): RecordingMode =
        if (prefs.getString(KEY_RECORDING_MODE, null) == RecordingMode.HOLD.name) {
            RecordingMode.HOLD
        } else {
            RecordingMode.TAP
        }

    private fun onToggleMode() {
        // 录音中切模式容易把状态搞乱，先收尾再切
        if (uiState.value.phase == VoicePhase.RECORDING) {
            stopRecording()
        }
        val next = when (uiState.value.mode) {
            RecordingMode.TAP -> RecordingMode.HOLD
            RecordingMode.HOLD -> RecordingMode.TAP
        }
        prefs.edit().putString(KEY_RECORDING_MODE, next.name).apply()
        uiState.update { it.copy(mode = next) }
        Log.i(TAG, "录音模式切换为 $next")
    }

    /** 按住说话：按下即开始 */
    private fun onHoldStart() {
        if (uiState.value.phase == VoicePhase.IDLE) {
            startRecording()
        }
    }

    /** 按住说话：松手上屏 */
    private fun onHoldEnd() {
        if (uiState.value.phase == VoicePhase.RECORDING) {
            stopRecording()
        }
    }

    /** 按住说话：上滑后松手 —— 丢弃这段录音，不上屏 */
    private fun onHoldCancel() {
        if (uiState.value.phase == VoicePhase.RECORDING) {
            Log.i(TAG, "上滑取消本次录音")
            cancelRecording()
        }
    }

    // endregion

    // endregion

    private fun startRecording() {
        if (!hasMicPermission()) {
            showNotice(getString(R.string.ime_need_permission))
            return
        }
        val engine = asrEngine
        if (engine == null) {
            showNotice(
                getString(
                    if (engineFailed) R.string.ime_engine_unavailable else R.string.ime_engine_loading
                )
            )
            return
        }
        sessionEngine = engine
        hasComposing = false
        uiState.update {
            it.copy(phase = VoicePhase.RECORDING, notice = null, amplitude = 0f)
        }
        engine.startStream { text, _ ->
            // 实时草稿直接写进输入框，不再在键盘上显示（也就不会撑高面板）
            pushDraft(text)
        }
        val started = recorder.start { samples, _ ->
            engine.feedAudio(samples)
        }
        if (!started) {
            sessionEngine = null
            uiScope.launch(Dispatchers.Default) { runCatching { engine.finishStream() } }
            showNotice(getString(R.string.ime_error_audio))
        }
    }

    private fun stopRecording() {
        if (uiState.value.phase != VoicePhase.RECORDING) return
        recorder.stop()
        uiState.update { it.copy(phase = VoicePhase.REFINING, amplitude = 0f) }

        val engine = sessionEngine
        sessionEngine = null
        uiScope.launch {
            // 第二遍精修在后台线程完成，完成后回主线程上屏
            val finalText = withContext(Dispatchers.Default) {
                if (engine == null) "" else runCatching { engine.finishStream() }.getOrDefault("")
            }
            if (finalText.isBlank()) {
                clearDraft()
                uiState.update { it.copy(phase = VoicePhase.IDLE, amplitude = 0f) }
                showNotice(getString(R.string.ime_status_empty))
                return@launch
            }
            // commitText 会覆盖刚才的 composing 草稿，不会重复
            val connection = currentInputConnection
            connection?.commitText(finalText, 1)
            connection?.finishComposingText()
            hasComposing = false
            uiState.update {
                it.copy(phase = VoicePhase.IDLE, amplitude = 0f, notice = null)
            }
        }
    }

    private fun cancelRecording() {
        recorder.stop()
        val engine = sessionEngine
        sessionEngine = null
        if (engine != null) {
            uiScope.launch(Dispatchers.Default) { runCatching { engine.finishStream() } }
        }
        clearDraft()
        uiState.update {
            it.copy(phase = VoicePhase.IDLE, amplitude = 0f, notice = null)
        }
    }

    /** 把实时草稿写进输入框的 composing 区：引擎回传的是累积文本，整段替换天然不会重复 */
    private fun pushDraft(text: String) {
        if (text.isEmpty()) return
        uiScope.launch {
            val connection = currentInputConnection ?: return@launch
            connection.setComposingText(text, 1)
            hasComposing = true
        }
    }

    /** 丢弃输入框里未定稿的草稿（取消录音 / 无结果时） */
    private fun clearDraft() {
        if (!hasComposing) return
        hasComposing = false
        val connection = currentInputConnection ?: return
        connection.setComposingText("", 1)
        connection.finishComposingText()
    }

    private fun showNotice(message: String) {
        uiState.update {
            it.copy(phase = VoicePhase.IDLE, amplitude = 0f, notice = message)
        }
        // 提示只借用底部说明文字那一行，2.5 秒后自动复原，面板高度全程不变
        noticeJob?.cancel()
        noticeJob = uiScope.launch {
            delay(NOTICE_DURATION_MS)
            uiState.update { it.copy(notice = null) }
        }
    }

    private fun hasMicPermission(): Boolean =
        ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED

    private companion object {
        const val TAG = "OneTapImeService"
        const val KEY_RECORDING_MODE = "recording_mode"
        const val NOTICE_DURATION_MS = 2_500L
    }
}
