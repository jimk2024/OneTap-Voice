package com.example.onetapvoice

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Backspace
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Keyboard
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.SubdirectoryArrowLeft
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.sin

enum class VoicePhase { IDLE, RECORDING, REFINING }

/** 录音模式：点一下开始/结束，或按住说话、松开上屏 */
enum class RecordingMode {
    TAP,
    HOLD
}

data class KeyboardUiState(
    val phase: VoicePhase = VoicePhase.IDLE,
    val mode: RecordingMode = RecordingMode.TAP,
    val amplitude: Float = 0f,
    val notice: String? = null,
    val palette: KeyboardPalette = KeyboardPalette.ORANGE_WHITE,
    val hand: HandMode = HandMode.LEFT
)

/** 按住模式下，手指上滑超过这个距离就进入「松开取消」 */
private val CANCEL_DRAG_THRESHOLD = 56.dp

/** 尺寸常量：辅助按钮统一 44dp 正圆 + 20dp 图标，主胶囊 54dp 高（1.2 倍层级差） */
private val KEY_SIZE = 44.dp
private val KEY_ICON = 20.dp
private val KEY_GAP = 10.dp
private val CAPSULE_HEIGHT = 54.dp
private val CAPSULE_MAX_WIDTH = 132.dp
private val CARD_PADDING = 16.dp
private val SIDE_MIN_GAP = 8.dp

/** 中文/等宽文字默认带字体上下留白，这里统一去掉并把行高对齐到中心，避免"文字偏下" */
@Composable
private fun centeredTextStyle(): TextStyle = LocalTextStyle.current.copy(
    platformStyle = PlatformTextStyle(includeFontPadding = false),
    lineHeightStyle = LineHeightStyle(
        alignment = LineHeightStyle.Alignment.Center,
        trim = LineHeightStyle.Trim.Both
    )
)

/** 按 spec 给圆形/胶囊组件加底色与描边（null 表示透明/无描边） */
private fun Modifier.surface(fill: Color?, border: Color?, shape: Shape): Modifier {
    var result = this
    if (fill != null) result = result.background(fill, shape)
    if (border != null) result = result.border(1.dp, border, shape)
    return result
}

private data class KeyboardColors(
    val card: Color,
    val border: Color,
    val primaryText: Color,
    val secondaryText: Color,
    val ghostFill: Color,
    val ghostBorder: Color,
    val accent: Color,
    val accentDeep: Color
)

/** 橙白：固定白色面板，不跟随系统深色模式（深色系统下键盘依然是白的） */
private val OrangeWhite = KeyboardColors(
    card = Color(0xFFFFFFFF),
    border = Color(0x14000000),
    primaryText = Color(0xFF18181B),
    secondaryText = Color(0xFF71717A),
    ghostFill = Color(0x0A000000),
    ghostBorder = Color(0x1A000000),
    accent = Color(0xFFFF5A36),
    accentDeep = Color(0xFFF2452A)
)

/** 黑绿：固定近黑面板，绿色只做强调，深色下也不会变成灰 */
private val BlackGreenColors = KeyboardColors(
    card = Color(0xF20B1410),
    border = Color(0x2E34D399),
    primaryText = Color(0xFFEAF7F0),
    secondaryText = Color(0xFF7FA894),
    ghostFill = Color(0x1434D399),
    ghostBorder = Color(0x2A34D399),
    accent = Color(0xFF34D399),
    accentDeep = Color(0xFF12A873)
)

private fun paletteFor(palette: KeyboardPalette): KeyboardColors = when (palette) {
    KeyboardPalette.ORANGE_WHITE -> OrangeWhite
    KeyboardPalette.BLACK_GREEN -> BlackGreenColors
}

@Composable
fun OneTapVoiceKeyboard(
    state: KeyboardUiState,
    onMicClick: () -> Unit,
    onHoldStart: () -> Unit,
    onHoldEnd: () -> Unit,
    onHoldCancel: () -> Unit,
    onToggleMode: () -> Unit,
    onDeleteOnce: () -> Unit,
    onEnter: () -> Unit,
    onSwitchKeyboard: () -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = paletteFor(state.palette)
    val shape = RoundedCornerShape(28.dp)

    Box(
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 12.dp)
            .padding(top = 6.dp, bottom = 12.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .shadow(
                    elevation = 12.dp,
                    shape = shape,
                    clip = false,
                    ambientColor = Color.Black.copy(alpha = 0.22f),
                    spotColor = Color.Black.copy(alpha = 0.3f)
                )
                .clip(shape)
                .background(colors.card)
                .border(1.dp, colors.border, shape)
                .padding(horizontal = CARD_PADDING, vertical = 12.dp)
        ) {
            // 主轴用 Box 的 align 定位：胶囊锁死在中轴，左右按钮组各自贴边，
            // 左右宽度不等也不会把胶囊推偏
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(CAPSULE_HEIGHT)
            ) {
                val leftGroupWidth = KEY_SIZE * 2 + KEY_GAP
                val capsuleWidth = minOf(
                    CAPSULE_MAX_WIDTH,
                    maxWidth - leftGroupWidth * 2 - SIDE_MIN_GAP * 2
                )
                // 右手模式：两组按钮整体镜像到中轴另一侧，胶囊位置不动
                val groupAlign = if (state.hand == HandMode.RIGHT) {
                    Alignment.CenterEnd
                } else {
                    Alignment.CenterStart
                }
                val singleAlign = if (state.hand == HandMode.RIGHT) {
                    Alignment.CenterStart
                } else {
                    Alignment.CenterEnd
                }

                Row(
                    modifier = Modifier.align(groupAlign),
                    horizontalArrangement = Arrangement.spacedBy(KEY_GAP),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    BackspaceButton(colors = colors,  onDelete = onDeleteOnce)
                    MicroActionButton(
                        icon = Icons.Rounded.SubdirectoryArrowLeft,
                        label = stringResource(R.string.kb_enter),
                        colors = colors,
                        
                        onClick = onEnter
                    )
                }

                VoiceCapsule(
                    modifier = Modifier.align(Alignment.Center),
                    width = capsuleWidth,
                    phase = state.phase,
                    mode = state.mode,
                    amplitude = state.amplitude,
                    colors = colors,
                    
                    onClick = onMicClick,
                    onHoldStart = onHoldStart,
                    onHoldEnd = onHoldEnd,
                    onHoldCancel = onHoldCancel
                )

                MicroActionButton(
                    modifier = Modifier.align(singleAlign),
                    icon = Icons.Rounded.Keyboard,
                    label = stringResource(R.string.kb_switch),
                    colors = colors,
                    
                    onClick = onSwitchKeyboard
                )
            }

            Spacer(Modifier.height(12.dp))
            // 固定 24dp 行高：齿轮比模式开关略高，也不会让面板随状态抖动
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(24.dp)
            ) {
                // 齿轮固定在右下角，所以模式开关固定放左侧，避免右手模式下两者相撞
                ModeChip(
                    modifier = Modifier.align(Alignment.CenterStart),
                    mode = state.mode,
                    colors = colors,
                    onClick = onToggleMode
                )
                Text(
                    // 提示语直接占用说明文字这一行，不再额外长高；
                    // 录音时按交互模式给出不同的结束方式提示
                    text = when {
                        state.notice != null -> state.notice
                        state.phase == VoicePhase.RECORDING -> stringResource(
                            if (state.mode == RecordingMode.TAP) {
                                R.string.kb_hint_tap_stop
                            } else {
                                R.string.kb_hint_hold
                            }
                        )
                        else -> stringResource(R.string.kb_footer)
                    },
                    modifier = Modifier
                        .align(Alignment.Center)
                        .padding(horizontal = 78.dp),
                    color = if (state.notice != null || state.phase == VoicePhase.RECORDING) {
                        colors.accent
                    } else {
                        colors.secondaryText.copy(alpha = 0.66f)
                    },
                    style = centeredTextStyle(),
                    fontSize = 9.sp,
                    fontFamily = FontFamily.Monospace,
                    letterSpacing = 0.5.sp,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                SettingsButton(
                    modifier = Modifier.align(Alignment.CenterEnd),
                    colors = colors,
                    onClick = onOpenSettings
                )
            }
        }
    }
}

/** 右下角的小齿轮：一键跳到 OneTap Voice 的设置页 */
@Composable
private fun SettingsButton(
    modifier: Modifier = Modifier,
    colors: KeyboardColors,
    onClick: () -> Unit
) {
    val haptics = LocalHapticFeedback.current
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.86f else 1f,
        animationSpec = tween(90),
        label = "settingsPressScale"
    )
    Box(
        modifier = modifier
            .size(24.dp)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(CircleShape)
            .clickable(
                interactionSource = interaction,
                indication = null
            ) {
                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                onClick()
            },
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = Icons.Rounded.Settings,
            contentDescription = stringResource(R.string.kb_settings),
            tint = colors.secondaryText.copy(alpha = 0.85f),
            modifier = Modifier.size(15.dp)
        )
    }
}

@Composable
private fun VoiceCapsule(
    modifier: Modifier = Modifier,
    width: Dp,
    phase: VoicePhase,
    mode: RecordingMode,
    amplitude: Float,
    colors: KeyboardColors,
    onClick: () -> Unit,
    onHoldStart: () -> Unit,
    onHoldEnd: () -> Unit,
    onHoldCancel: () -> Unit
) {
    val shape = RoundedCornerShape(50)
    val recording = phase == VoicePhase.RECORDING
    // 手持手势闭包只在首次组合时创建，这里必须是稳定的 state（不能 remember(phase)，
    // 否则 IDLE→RECORDING 的切换会重建对象，手势写到旧对象上，UI 永远看不到取消态）
    var cancelArmed by remember { mutableStateOf(false) }
    val pulse by rememberInfiniteTransition(label = "capsulePulse").animateFloat(
        initialValue = 0.985f,
        targetValue = 1.015f,
        animationSpec = infiniteRepeatable(
            animation = tween(1600, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "capsulePulseScale"
    )
    val active by animateFloatAsState(
        targetValue = if (recording) 1f else 0f,
        animationSpec = tween(280),
        label = "capsuleActive"
    )

    val surfaceModifier = when {
        recording && cancelArmed -> Modifier
            .background(colors.primaryText.copy(alpha = 0.10f), shape)
            .border(1.dp, colors.accent.copy(alpha = 0.6f), shape)
        phase == VoicePhase.IDLE -> Modifier
            .background(colors.ghostFill, shape)
            .border(1.dp, colors.ghostBorder, shape)
        phase == VoicePhase.RECORDING -> Modifier.background(
            // 与图标一致：左上偏亮 → 右下偏深的对角渐变
            Brush.linearGradient(
                listOf(lerp(colors.accent, Color.White, 0.18f), colors.accent, colors.accentDeep)
            ),
            shape
        )
        else -> Modifier
            .background(colors.accent.copy(alpha = 0.14f), shape)
            .border(1.dp, colors.accent.copy(alpha = 0.4f), shape)
    }

    Box(
        modifier = modifier
            .size(width = width, height = CAPSULE_HEIGHT)
            .graphicsLayer {
                val scale = if (recording) pulse else 1f
                scaleX = scale
                scaleY = scale
            }
            .shadow(
                elevation = (20 * active).dp,
                shape = shape,
                clip = false,
                ambientColor = colors.accent,
                spotColor = colors.accent
            )
            .clip(shape)
            .then(surfaceModifier)
            .then(
                if (mode == RecordingMode.HOLD) {
                    Modifier.holdAction(
                        onStart = onHoldStart,
                        onEnd = onHoldEnd,
                        onCancel = onHoldCancel,
                        onArmedChange = { cancelArmed = it }
                    )
                } else {
                    Modifier.tapAction(onClick)
                }
            ),
        contentAlignment = Alignment.Center
    ) {
        when {
            phase == VoicePhase.IDLE -> IdleContent(colors = colors, mode = mode)
            phase == VoicePhase.RECORDING && cancelArmed -> CancelContent(colors = colors)
            phase == VoicePhase.RECORDING -> {
                Waveform(amplitude = amplitude)
                // 点按模式：右侧加一枚小方块，暗示"再点一下结束"；
                // 按住模式靠松手结束，不加任何多余图形，保持图标原样
                if (mode == RecordingMode.TAP) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.CenterEnd)
                            .padding(end = 13.dp)
                            .size(9.dp)
                            .clip(RoundedCornerShape(2.dp))
                            .background(Color.White.copy(alpha = 0.9f))
                    )
                }
            }
            else -> RefiningContent(colors)
        }
    }
}

@Composable
private fun IdleContent(colors: KeyboardColors, mode: RecordingMode) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)
    ) {
        // 与图标同一套视觉语言：5 根圆头竖条（中间最高），静止时用强调色
        BarMark(color = colors.accent)
        Text(
            text = stringResource(
                if (mode == RecordingMode.HOLD) R.string.kb_idle_hold else R.string.kb_idle
            ),
            style = centeredTextStyle(),
            color = colors.primaryText,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
            letterSpacing = 0.3.sp
        )
    }
}

/** 静态竖条标记：图标里胶囊内的声波缩样 */
@Composable
private fun BarMark(
    color: Color,
    heights: List<Dp> = listOf(5.dp, 8.dp, 11.dp, 8.dp, 5.dp),
    barWidth: Dp = 2.5.dp,
    gap: Dp = 2.5.dp
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(gap)
    ) {
        heights.forEach { height ->
            Box(
                modifier = Modifier
                    .width(barWidth)
                    .height(height)
                    .clip(RoundedCornerShape(barWidth / 2))
                    .background(color)
            )
        }
    }
}

@Composable
private fun Waveform(amplitude: Float) {
    val level by animateFloatAsState(
        targetValue = amplitude.coerceIn(0f, 1f),
        animationSpec = tween(110),
        label = "waveAmplitude"
    )
    val phase by rememberInfiniteTransition(label = "wavePhase").animateFloat(
        initialValue = 0f,
        targetValue = (2f * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(1200, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "wavePhaseValue"
    )
    Row(
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        repeat(5) { index ->
            // 固定的图标轮廓比例（中间最高），音量只缩放整体高度，
            // 这样安静时也保留图标里的那根"最高的中柱"，不会塌成一样高的平条
            val shape = WAVE_PROFILE[index]
            val wave = 0.88f + 0.12f * sin(phase + index * 0.9f) * level
            val barHeight = shape * (12f + 24f * level * wave)
            Box(
                modifier = Modifier
                    .width(4.dp)
                    .height(barHeight.coerceIn(6f, 36f).dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(Color.White.copy(alpha = 0.94f))
            )
        }
    }
}

/** 图标里 5 根竖条的相对高度：短-中-高-中-短 */
private val WAVE_PROFILE = listOf(0.5f, 0.78f, 1f, 0.78f, 0.5f)

@Composable
private fun RefiningContent(colors: KeyboardColors) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally)
    ) {
        CircularProgressIndicator(
            modifier = Modifier.size(14.dp),
            color = colors.accent,
            strokeWidth = 1.6.dp
        )
        Text(
            text = stringResource(R.string.kb_refining),
            style = centeredTextStyle(),
            color = colors.primaryText,
            fontSize = 13.sp
        )
    }
}

@Composable
private fun MicroActionButton(
    modifier: Modifier = Modifier,
    icon: ImageVector,
    label: String,
    colors: KeyboardColors,
    onClick: () -> Unit
) {
    val haptics = LocalHapticFeedback.current
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.9f else 1f,
        animationSpec = tween(90),
        label = "microPressScale"
    )
    Box(
        modifier = modifier
            .size(KEY_SIZE)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(CircleShape)
            .surface(colors.ghostFill, colors.ghostBorder, CircleShape)
            .clickable(
                interactionSource = interaction,
                indication = null
            ) {
                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                onClick()
            },
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = colors.secondaryText,
            modifier = Modifier.size(KEY_ICON)
        )
    }
}

@Composable
private fun BackspaceButton(colors: KeyboardColors, onDelete: () -> Unit) {
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    var repeatJob by remember { mutableStateOf<Job?>(null) }

    fun stopRepeating() {
        repeatJob?.cancel()
        repeatJob = null
    }

    Box(
        modifier = Modifier
            .size(KEY_SIZE)
            .clip(CircleShape)
            .surface(colors.ghostFill, colors.ghostBorder, CircleShape)
            .pointerInput(Unit) {
                detectTapGestures(
                    onPress = {
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        onDelete()
                        try {
                            awaitRelease()
                        } finally {
                            stopRepeating()
                        }
                    },
                    onLongPress = {
                        stopRepeating()
                        repeatJob = scope.launch {
                            while (isActive) {
                                delay(60)
                                onDelete()
                            }
                        }
                    }
                )
            },
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = Icons.AutoMirrored.Rounded.Backspace,
            contentDescription = stringResource(R.string.kb_backspace),
            tint = colors.secondaryText,
            modifier = Modifier.size(KEY_ICON)
        )
    }
}

@Composable
private fun Modifier.tapAction(onClick: () -> Unit): Modifier {
    val haptics = LocalHapticFeedback.current
    return clickable(
        interactionSource = remember { MutableInteractionSource() },
        indication = null
    ) {
        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
        onClick()
    }
}

/** 按住说话：按下立刻开始录音；向上滑过阈值进入「松开取消」，松手即丢弃这段录音 */
@Composable
private fun Modifier.holdAction(
    onStart: () -> Unit,
    onEnd: () -> Unit,
    onCancel: () -> Unit,
    onArmedChange: (Boolean) -> Unit
): Modifier {
    val haptics = LocalHapticFeedback.current
    val density = LocalDensity.current
    return pointerInput(Unit) {
        val thresholdPx = with(density) { CANCEL_DRAG_THRESHOLD.toPx() }
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
            onStart()
            var armed = false
            try {
                while (true) {
                    val event = awaitPointerEvent()
                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                    if (!change.pressed) break
                    val shouldArm = (down.position.y - change.position.y) > thresholdPx
                    if (shouldArm != armed) {
                        armed = shouldArm
                        onArmedChange(armed)
                        // 进入取消区时补一次震动，手感上明确"这一下会丢"
                        if (armed) haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    }
                    change.consume()
                }
            } finally {
                onArmedChange(false)
                if (armed) onCancel() else onEnd()
            }
        }
    }
}

/** 上滑进入取消态时胶囊里的内容 */
@Composable
private fun CancelContent(colors: KeyboardColors) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally)
    ) {
        Icon(
            imageVector = Icons.Rounded.Close,
            contentDescription = null,
            tint = colors.accent,
            modifier = Modifier.size(16.dp)
        )
        Text(
            text = stringResource(R.string.kb_release_cancel),
            style = centeredTextStyle(),
            color = colors.primaryText,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            letterSpacing = 0.3.sp
        )
    }
}

/** 底部左侧的录音模式开关：点按 / 按住 */
@Composable
private fun ModeChip(
    modifier: Modifier = Modifier,
    mode: RecordingMode,
    colors: KeyboardColors,
    onClick: () -> Unit
) {
    val haptics = LocalHapticFeedback.current
    val shape = RoundedCornerShape(8.dp)
    val holdMode = mode == RecordingMode.HOLD
    Row(
        modifier = modifier
            .size(width = 70.dp, height = 20.dp)
            .clip(shape)
            .surface(colors.ghostFill, colors.ghostBorder, shape)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null
            ) {
                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                onClick()
            },
        horizontalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier
                .size(4.dp)
                .clip(CircleShape)
                .background(if (holdMode) colors.accent else colors.secondaryText.copy(alpha = 0.45f))
        )
        Text(
            text = stringResource(if (holdMode) R.string.kb_mode_hold else R.string.kb_mode_tap),
            style = centeredTextStyle(),
            color = colors.secondaryText,
            fontSize = 9.sp,
            fontFamily = FontFamily.Monospace,
            letterSpacing = 0.6.sp
        )
    }
}
