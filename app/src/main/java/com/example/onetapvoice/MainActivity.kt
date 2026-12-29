package com.example.onetapvoice

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.provider.Settings
import android.view.inputmethod.InputMethodManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.platform.LocalContext
import com.example.onetapvoice.ui.theme.OneTapVoiceTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            OneTapVoiceTheme {
                GuidanceScreen()
            }
        }
    }
}

@Composable
private fun GuidanceScreen() {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    var micGranted by remember { mutableStateOf(context.hasMicPermission()) }
    var imeEnabled by remember { mutableStateOf(context.isImeEnabled()) }
    var imeSelected by remember { mutableStateOf(context.isImeSelected()) }
    var palette by remember { mutableStateOf(KeyboardPaletteStore.load(context)) }
    var hand by remember { mutableStateOf(HandModeStore.load(context)) }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted -> micGranted = granted }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                micGranted = context.hasMicPermission()
                imeEnabled = context.isImeEnabled()
                imeSelected = context.isImeSelected()
                palette = KeyboardPaletteStore.load(context)
                hand = HandModeStore.load(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    Scaffold(containerColor = MaterialTheme.colorScheme.background) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(start = 22.dp, end = 22.dp, top = 14.dp, bottom = 30.dp)
        ) {
            Header()

            Spacer(Modifier.height(30.dp))
            Text(
                text = stringResource(R.string.steps_section_title),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                letterSpacing = 1.sp
            )
            Spacer(Modifier.height(12.dp))

            StepCard(
                index = 1,
                title = stringResource(R.string.step1_title),
                description = stringResource(R.string.step1_desc),
                done = micGranted,
                doneText = stringResource(R.string.step1_done),
                actionText = stringResource(
                    if (micGranted) R.string.step1_action_done else R.string.step1_action
                ),
                onClick = { permissionLauncher.launch(Manifest.permission.RECORD_AUDIO) }
            )
            Spacer(Modifier.height(12.dp))
            StepCard(
                index = 2,
                title = stringResource(R.string.step2_title),
                description = stringResource(R.string.step2_desc),
                done = imeEnabled,
                doneText = stringResource(R.string.step2_done),
                actionText = stringResource(R.string.step2_action),
                onClick = {
                    runCatching { context.startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS)) }
                        .onFailure {
                            runCatching { context.startActivity(Intent(Settings.ACTION_SETTINGS)) }
                        }
                }
            )
            Spacer(Modifier.height(12.dp))
            StepCard(
                index = 3,
                title = stringResource(R.string.step3_title),
                description = stringResource(R.string.step3_desc),
                done = imeSelected,
                doneText = stringResource(R.string.step3_done),
                actionText = stringResource(R.string.step3_action),
                onClick = {
                    context.getSystemService(InputMethodManager::class.java)
                        ?.showInputMethodPicker()
                }
            )

            Spacer(Modifier.height(30.dp))
            Text(
                text = stringResource(R.string.palette_title),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                letterSpacing = 1.sp
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = stringResource(R.string.palette_desc),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(12.dp))
            KeyboardPalette.entries.forEach { option ->
                PaletteOptionRow(
                    palette = option,
                    selected = palette == option,
                    onSelect = {
                        KeyboardPaletteStore.save(context, option)
                        palette = option
                    }
                )
                Spacer(Modifier.height(10.dp))
            }

            Spacer(Modifier.height(26.dp))
            Text(
                text = stringResource(R.string.hand_title),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                letterSpacing = 1.sp
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = stringResource(R.string.hand_desc),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                HandMode.entries.forEach { option ->
                    HandOption(
                        modifier = Modifier.weight(1f),
                        mode = option,
                        selected = hand == option,
                        onSelect = {
                            HandModeStore.save(context, option)
                            hand = option
                        }
                    )
                }
            }

            Spacer(Modifier.height(26.dp))
            PrivacyNote()
        }
    }
}

@Composable
private fun Header() {
    val colors = MaterialTheme.colorScheme
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .size(60.dp)
                .clip(RoundedCornerShape(20.dp))
                .background(
                    Brush.linearGradient(
                        listOf(colors.primary.copy(alpha = 0.34f), colors.primary.copy(alpha = 0.06f))
                    )
                ),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Rounded.GraphicEq,
                contentDescription = null,
                tint = colors.primary,
                modifier = Modifier.size(30.dp)
            )
        }
        Spacer(Modifier.width(14.dp))
        Column {
            Text(
                text = stringResource(R.string.app_name),
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                color = colors.onBackground
            )
            Spacer(Modifier.height(5.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Rounded.Lock,
                    contentDescription = null,
                    tint = colors.secondary,
                    modifier = Modifier.size(13.dp)
                )
                Spacer(Modifier.width(4.dp))
                Text(
                    text = stringResource(R.string.app_slogan),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.secondary
                )
            }
        }
    }
}

@Composable
private fun StepCard(
    index: Int,
    title: String,
    description: String,
    done: Boolean,
    doneText: String,
    actionText: String,
    onClick: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = colors.surface,
        border = BorderStroke(1.dp, colors.outline)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(32.dp)
                    .clip(CircleShape)
                    .background(if (done) colors.primary.copy(alpha = 0.18f) else colors.surfaceVariant),
                contentAlignment = Alignment.Center
            ) {
                if (done) {
                    Icon(
                        imageVector = Icons.Rounded.Check,
                        contentDescription = null,
                        tint = colors.primary,
                        modifier = Modifier.size(18.dp)
                    )
                } else {
                    Text(
                        text = index.toString(),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.onSurfaceVariant
                    )
                }
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.onSurface
                )
                Spacer(Modifier.height(3.dp))
                Text(
                    text = description,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant
                )
                if (done) {
                    Spacer(Modifier.height(6.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            Modifier
                                .size(6.dp)
                                .clip(CircleShape)
                                .background(colors.primary)
                        )
                        Spacer(Modifier.width(5.dp))
                        Text(
                            text = doneText,
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.primary
                        )
                    }
                }
            }
            Spacer(Modifier.width(10.dp))
            Surface(
                onClick = onClick,
                shape = RoundedCornerShape(50),
                color = if (done) colors.surfaceVariant else colors.primary,
                contentColor = if (done) colors.onSurfaceVariant else colors.onPrimary
            ) {
                Text(
                    text = actionText,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp)
                )
            }
        }
    }
}

@Composable
private fun PrivacyNote() {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(colors.surfaceVariant.copy(alpha = 0.5f))
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = Icons.Rounded.Lock,
            contentDescription = null,
            tint = colors.secondary,
            modifier = Modifier.size(16.dp)
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = stringResource(R.string.privacy_note),
            style = MaterialTheme.typography.bodySmall,
            color = colors.onSurfaceVariant
        )
    }
}

/** 左手 / 右手二选一的分段按钮 */
@Composable
private fun HandOption(
    modifier: Modifier = Modifier,
    mode: HandMode,
    selected: Boolean,
    onSelect: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        onClick = onSelect,
        modifier = modifier,
        shape = RoundedCornerShape(16.dp),
        color = if (selected) colors.primary.copy(alpha = 0.12f) else colors.surface,
        border = BorderStroke(
            1.dp,
            if (selected) colors.primary.copy(alpha = 0.6f) else colors.outline
        )
    ) {
        Row(
            modifier = Modifier.padding(vertical = 14.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = stringResource(
                    if (mode == HandMode.RIGHT) R.string.hand_right else R.string.hand_left
                ),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = if (selected) colors.primary else colors.onSurface
            )
        }
    }
}

@Composable
private fun PaletteOptionRow(palette: KeyboardPalette, selected: Boolean, onSelect: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(
        onClick = onSelect,
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = if (selected) colors.primary.copy(alpha = 0.09f) else colors.surface,
        border = BorderStroke(
            1.dp,
            if (selected) colors.primary.copy(alpha = 0.55f) else colors.outline
        )
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            PaletteSwatch(palette)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = stringResource(palette.titleRes()),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.onSurface
                )
                Spacer(Modifier.height(3.dp))
                Text(
                    text = stringResource(palette.descRes()),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant
                )
            }
            if (selected) {
                Icon(
                    imageVector = Icons.Rounded.Check,
                    contentDescription = null,
                    tint = colors.primary,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

/** 用该配色的面板底色 + 强调色画一枚缩略胶囊，直接看出配色差异 */
@Composable
private fun PaletteSwatch(palette: KeyboardPalette) {
    val surfaceColor = Color(palette.swatchSurface)
    val accentColor = Color(palette.swatchAccent)
    Row(
        modifier = Modifier
            .width(70.dp)
            .height(32.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(surfaceColor)
            .border(1.dp, Color.Black.copy(alpha = 0.14f), RoundedCornerShape(10.dp))
            .padding(horizontal = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier
                .size(8.dp)
                .clip(RoundedCornerShape(50))
                .background(accentColor.copy(alpha = 0.55f))
        )
        Spacer(Modifier.weight(1f))
        Box(
            Modifier
                .width(26.dp)
                .height(11.dp)
                .clip(RoundedCornerShape(50))
                .background(accentColor)
        )
        Spacer(Modifier.weight(1f))
        Box(
            Modifier
                .size(8.dp)
                .clip(RoundedCornerShape(50))
                .background(accentColor.copy(alpha = 0.55f))
        )
    }
}

private fun KeyboardPalette.titleRes(): Int = when (this) {
    KeyboardPalette.ORANGE_WHITE -> R.string.palette_orange_white
    KeyboardPalette.BLACK_GREEN -> R.string.palette_black_green
}

private fun KeyboardPalette.descRes(): Int = when (this) {
    KeyboardPalette.ORANGE_WHITE -> R.string.palette_orange_white_desc
    KeyboardPalette.BLACK_GREEN -> R.string.palette_black_green_desc
}

private fun Context.hasMicPermission(): Boolean =
    ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) ==
        PackageManager.PERMISSION_GRANTED

private fun Context.isImeEnabled(): Boolean {
    val imm = getSystemService(InputMethodManager::class.java) ?: return false
    return imm.enabledInputMethodList.any { it.packageName == packageName }
}

private fun Context.isImeSelected(): Boolean {
    val current = Settings.Secure.getString(contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD)
    return current != null && current.startsWith(packageName)
}
