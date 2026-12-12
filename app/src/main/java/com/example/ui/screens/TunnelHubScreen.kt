package com.example.ui.screens

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeDown
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.material.icons.rounded.ClearAll
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.model.CaptureSource
import com.example.data.model.EngineMode
import com.example.data.model.UiLanguage
import com.example.data.model.UserSettings
import com.example.data.model.findLanguageOption
import com.example.localization.stringsFor
import com.example.service.DubbingForegroundService
import com.example.service.LiveCaptionItem
import com.example.service.TunnelRuntimeState
import com.example.service.TunnelStateManager
import com.example.service.TunnelStatus
import com.example.ui.components.LanguagePickerSheet
import com.example.ui.components.StudioGlassCard
import com.example.ui.theme.StatusActiveEmerald
import com.example.ui.theme.StatusDuckingAmber
import com.example.ui.theme.StatusErrorRose

@Composable
fun TunnelHubScreen(
    settings: UserSettings,
    runtimeState: TunnelRuntimeState,
    onToggleUiLanguage: () -> Unit,
    onSelectLanguages: (String, String) -> Unit,
    onSwapLanguages: () -> Unit,
    onSelectEngineMode: (EngineMode) -> Unit,
    onSelectCaptureSource: (CaptureSource) -> Unit,
    onDuckingChange: (Float, Boolean) -> Unit,
    onToggleOverlay: (Boolean) -> Unit,
    onSaveSession: (List<LiveCaptionItem>, Long) -> Unit,
    onShowMessage: (String) -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val uiLang = settings.resolvedUiLanguage()
    val strings = remember(uiLang) { stringsFor(uiLang) }

    var pickingSourceLang by remember { mutableStateOf(false) }
    var pickingTargetLang by remember { mutableStateOf(false) }
    var pendingStartTunnel by remember { mutableStateOf(false) }

    var hasOverlayPermission by remember {
        mutableStateOf(Build.VERSION.SDK_INT < Build.VERSION_CODES.M || Settings.canDrawOverlays(context))
    }

    // Re-check overlay permission automatically when returning from Android Settings
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                hasOverlayPermission = Build.VERSION.SDK_INT < Build.VERSION_CODES.M || Settings.canDrawOverlays(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val mediaProjectionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK && result.data != null) {
            val startIntent = Intent(context, DubbingForegroundService::class.java).apply {
                action = DubbingForegroundService.ACTION_START
                putExtra(DubbingForegroundService.EXTRA_RESULT_CODE, result.resultCode)
                putExtra(DubbingForegroundService.EXTRA_PROJECTION_DATA, result.data)
            }
            ContextCompat.startForegroundService(context, startIntent)
        } else {
            onShowMessage(strings.projectionCancelled)
        }
    }

    fun launchCaptureFlow() {
        TunnelStateManager.updateSettings(settings)
        val wantSystemAudio = settings.resolvedCaptureSource() == CaptureSource.SYSTEM_AUDIO
        if (wantSystemAudio && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val projMgr = context.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            mediaProjectionLauncher.launch(projMgr.createScreenCaptureIntent())
        } else {
            if (wantSystemAudio && Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
                onSelectCaptureSource(CaptureSource.MICROPHONE)
                onShowMessage(strings.androidVersionTooOld)
            }
            val startIntent = Intent(context, DubbingForegroundService::class.java).apply {
                action = DubbingForegroundService.ACTION_START
            }
            ContextCompat.startForegroundService(context, startIntent)
        }
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) {
        if (pendingStartTunnel) {
            pendingStartTunnel = false
            launchCaptureFlow()
        }
    }

    val audioPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
            ) {
                pendingStartTunnel = true
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            } else {
                launchCaptureFlow()
            }
        } else {
            onShowMessage(strings.audioPermissionRequired)
        }
    }

    fun handlePowerButtonTap() {
        when (runtimeState.status) {
            TunnelStatus.ACTIVE, TunnelStatus.PAUSED, TunnelStatus.CONNECTING -> {
                runCatching {
                    context.startService(
                        Intent(context, DubbingForegroundService::class.java)
                            .setAction(DubbingForegroundService.ACTION_STOP)
                    )
                }
            }
            TunnelStatus.IDLE, TunnelStatus.ERROR -> {
                if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                    audioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                    ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                ) {
                    pendingStartTunnel = true
                    notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                } else {
                    launchCaptureFlow()
                }
            }
        }
    }

    val reversedCaptions = remember(runtimeState.liveCaptions) {
        runtimeState.liveCaptions.reversed()
    }

    Box(modifier = Modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 720.dp)
                .align(Alignment.TopCenter),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Top Studio Status Header
            item(key = "header") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(
                            text = strings.appTitle,
                            style = MaterialTheme.typography.headlineSmall,
                            color = MaterialTheme.colorScheme.onBackground
                        )
                        StatusPillBadge(runtimeState = runtimeState, uiLanguage = uiLang)
                    }

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (runtimeState.status == TunnelStatus.ACTIVE || runtimeState.status == TunnelStatus.PAUSED) {
                            IconButton(
                                onClick = {
                                    val action = if (runtimeState.status == TunnelStatus.PAUSED) {
                                        DubbingForegroundService.ACTION_RESUME
                                    } else {
                                        DubbingForegroundService.ACTION_PAUSE
                                    }
                                    runCatching {
                                        context.startService(
                                            Intent(context, DubbingForegroundService::class.java).setAction(action)
                                        )
                                    }
                                },
                                modifier = Modifier.testTag("tunnel_pause_resume_button")
                            ) {
                                Icon(
                                    imageVector = if (runtimeState.status == TunnelStatus.PAUSED) {
                                        Icons.Rounded.PlayArrow
                                    } else {
                                        Icons.Rounded.Pause
                                    },
                                    contentDescription = if (runtimeState.status == TunnelStatus.PAUSED) {
                                        strings.resumeTunnel
                                    } else {
                                        strings.pauseTunnel
                                    },
                                    tint = MaterialTheme.colorScheme.primary
                                )
                            }
                        }

                        FilledTonalButton(
                            onClick = onToggleUiLanguage,
                            modifier = Modifier.testTag("hub_language_toggle")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Translate,
                                contentDescription = strings.uiLanguageLabel,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(if (uiLang == UiLanguage.FA) "EN" else "فا")
                        }
                    }
                }
            }

            // Glass Language Bridge Card
            item(key = "lang_bridge") {
                val srcOpt = findLanguageOption(settings.sourceLang)
                val tgtOpt = findLanguageOption(settings.targetLang)
                StudioGlassCard(
                    modifier = Modifier.fillMaxWidth(),
                    cornerRadius = 22.dp,
                    contentPadding = 10.dp
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        LanguageChipBox(
                            label = strings.sourceLanguage,
                            flag = srcOpt.flagEmoji,
                            languageName = if (uiLang == UiLanguage.FA) srcOpt.nameFa else srcOpt.nameEn,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("source_lang_button"),
                            onClick = { pickingSourceLang = true }
                        )
                        IconButton(
                            onClick = onSwapLanguages,
                            enabled = settings.sourceLang != "auto",
                            modifier = Modifier.testTag("swap_languages_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.SwapHoriz,
                                contentDescription = strings.swapLanguages,
                                tint = if (settings.sourceLang == "auto") {
                                    MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)
                                } else {
                                    MaterialTheme.colorScheme.primary
                                }
                            )
                        }
                        LanguageChipBox(
                            label = strings.targetLanguage,
                            flag = tgtOpt.flagEmoji,
                            languageName = if (uiLang == UiLanguage.FA) tgtOpt.nameFa else tgtOpt.nameEn,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("target_lang_button"),
                            onClick = { pickingTargetLang = true }
                        )
                    }
                }
            }

            // Sculpted Power Core (AudioMeterState collected ONLY inside this widget!)
            item(key = "power_core") {
                TunnelPowerCore(
                    status = runtimeState.status,
                    uiLanguage = uiLang,
                    onClick = ::handlePowerButtonTap
                )
            }

            // Overlay Permission Banner (so XRecorder orb + subtitles work on YouTube)
            if (!hasOverlayPermission) {
                item(key = "overlay_perm_banner") {
                    StudioGlassCard(
                        modifier = Modifier.fillMaxWidth(),
                        cornerRadius = 18.dp,
                        highlightAccent = true,
                        contentPadding = 12.dp
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = strings.overlayPermissionNeeded,
                                style = MaterialTheme.typography.bodyMedium,
                                color = StatusDuckingAmber,
                                modifier = Modifier.weight(1f)
                            )
                            Spacer(Modifier.width(8.dp))
                            TextButton(
                                onClick = {
                                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                                        val intent = Intent(
                                            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                            Uri.parse("package:${context.packageName}")
                                        )
                                        context.startActivity(intent)
                                    }
                                },
                                modifier = Modifier.testTag("grant_overlay_button")
                            ) {
                                Text(strings.grantPermission)
                            }
                        }
                    }
                }
            }

            // Error Alert if any
            if (!runtimeState.errorMessage.isNullOrBlank()) {
                item(key = "error_alert") {
                    Surface(
                        color = StatusErrorRose.copy(alpha = 0.14f),
                        shape = RoundedCornerShape(18.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(1.dp, StatusErrorRose.copy(alpha = 0.45f), RoundedCornerShape(18.dp))
                    ) {
                        Text(
                            text = runtimeState.errorMessage,
                            style = MaterialTheme.typography.bodyMedium,
                            color = StatusErrorRose,
                            modifier = Modifier.padding(14.dp)
                        )
                    }
                }
            }

            // Engine, Source & Decoupled Subtitles Glass Card
            item(key = "controls_card") {
                StudioGlassCard(
                    modifier = Modifier.fillMaxWidth(),
                    cornerRadius = 22.dp,
                    contentPadding = 16.dp
                ) {
                    Text(
                        text = strings.engineModeLabel,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        val selectedEngine = settings.resolvedEngineMode()
                        FilterChip(
                            selected = selectedEngine == EngineMode.FAST_LIVE,
                            onClick = { onSelectEngineMode(EngineMode.FAST_LIVE) },
                            label = { Text(strings.fastLiveMode) },
                            leadingIcon = {
                                Icon(Icons.Rounded.Speed, contentDescription = null, modifier = Modifier.size(16.dp))
                            },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("engine_fast_live_chip"),
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = MaterialTheme.colorScheme.primaryContainer
                            )
                        )
                        FilterChip(
                            selected = selectedEngine == EngineMode.HIGH_ACCURACY,
                            onClick = { onSelectEngineMode(EngineMode.HIGH_ACCURACY) },
                            label = { Text(strings.highAccuracyMode) },
                            leadingIcon = {
                                Icon(Icons.Rounded.GraphicEq, contentDescription = null, modifier = Modifier.size(16.dp))
                            },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("engine_high_accuracy_chip"),
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = MaterialTheme.colorScheme.primaryContainer
                            )
                        )
                    }
                    Text(
                        text = if (settings.resolvedEngineMode() == EngineMode.FAST_LIVE) {
                            strings.fastLiveDesc
                        } else {
                            strings.highAccuracyDesc
                        },
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 4.dp)
                    )

                    Spacer(Modifier.height(14.dp))

                    Text(
                        text = strings.captureSourceLabel,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        val src = settings.resolvedCaptureSource()
                        FilterChip(
                            selected = src == CaptureSource.SYSTEM_AUDIO,
                            onClick = { onSelectCaptureSource(CaptureSource.SYSTEM_AUDIO) },
                            label = { Text(strings.systemAudioSource, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            leadingIcon = {
                                Icon(Icons.Rounded.Headphones, contentDescription = null, modifier = Modifier.size(16.dp))
                            },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("source_system_audio_chip")
                        )
                        FilterChip(
                            selected = src == CaptureSource.MICROPHONE,
                            onClick = { onSelectCaptureSource(CaptureSource.MICROPHONE) },
                            label = { Text(strings.microphoneSource, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            leadingIcon = {
                                Icon(Icons.Rounded.Mic, contentDescription = null, modifier = Modifier.size(16.dp))
                            },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("source_microphone_chip")
                        )
                    }

                    Spacer(Modifier.height(14.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.VolumeDown,
                                contentDescription = strings.sourceDuckingLabel,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = strings.sourceDuckingLabel,
                                style = MaterialTheme.typography.titleMedium
                            )
                        }
                        Text(
                            text = "${(settings.duckingLevel * 100).toInt()}%",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    Slider(
                        value = settings.duckingLevel.toFloat(),
                        onValueChange = { onDuckingChange(it, false) },
                        onValueChangeFinished = {
                            onDuckingChange(settings.duckingLevel.toFloat(), true)
                        },
                        valueRange = 0f..1f,
                        modifier = Modifier.testTag("hub_ducking_slider")
                    )

                    Spacer(Modifier.height(4.dp))

                    // Strictly decoupled Subtitles Switch
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Layers,
                                contentDescription = strings.floatingSubtitles,
                                tint = MaterialTheme.colorScheme.secondary,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                            Column {
                                Text(
                                    text = strings.floatingSubtitles,
                                    style = MaterialTheme.typography.titleMedium
                                )
                                Text(
                                    text = strings.floatingSubtitlesHint,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        Spacer(Modifier.width(8.dp))
                        Switch(
                            checked = settings.floatingOverlayEnabled,
                            onCheckedChange = { enabled -> onToggleOverlay(enabled) },
                            modifier = Modifier.testTag("hub_overlay_switch")
                        )
                    }
                }
            }

            // Live Dual-Caption Stage Header
            item(key = "captions_header") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = strings.liveCaptionsTitle,
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    if (runtimeState.liveCaptions.isNotEmpty()) {
                        Row {
                            TextButton(
                                onClick = {
                                    onSaveSession(runtimeState.liveCaptions, runtimeState.elapsedSeconds)
                                },
                                modifier = Modifier.testTag("save_session_button")
                            ) {
                                Icon(Icons.Rounded.BookmarkAdd, contentDescription = strings.saveSession, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(4.dp))
                                Text(strings.saveSession)
                            }
                            IconButton(
                                onClick = { TunnelStateManager.clearCaptions() },
                                modifier = Modifier.testTag("clear_captions_button")
                            ) {
                                Icon(Icons.Rounded.ClearAll, contentDescription = strings.clearCaptions)
                            }
                        }
                    }
                }
            }

            if (runtimeState.pendingOriginalLine.isNotBlank() || runtimeState.pendingTranslatedLine.isNotBlank()) {
                item(key = "pending_caption") {
                    CaptionBubbleCard(
                        originalLabel = strings.originalLabel,
                        dubbedLabel = strings.dubbedLabel,
                        originalText = runtimeState.pendingOriginalLine,
                        translatedText = runtimeState.pendingTranslatedLine,
                        latencyMs = null,
                        fontScale = settings.captionFontScale.toFloat(),
                        isStreaming = true
                    )
                }
            }

            if (reversedCaptions.isEmpty() &&
                runtimeState.pendingOriginalLine.isBlank() &&
                runtimeState.pendingTranslatedLine.isBlank()
            ) {
                item(key = "empty_captions") {
                    StudioGlassCard(
                        modifier = Modifier.fillMaxWidth(),
                        cornerRadius = 18.dp,
                        contentPadding = 16.dp
                    ) {
                        Text(
                            text = strings.liveCaptionsEmpty,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = strings.systemAudioCompatibilityNote,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f)
                        )
                    }
                }
            } else {
                items(reversedCaptions, key = { it.id }) { caption ->
                    CaptionBubbleCard(
                        originalLabel = strings.originalLabel,
                        dubbedLabel = strings.dubbedLabel,
                        originalText = caption.original,
                        translatedText = caption.translated,
                        latencyMs = caption.latencyMs,
                        fontScale = settings.captionFontScale.toFloat(),
                        isStreaming = false
                    )
                }
            }

            item(key = "bottom_spacer") { Spacer(Modifier.height(12.dp)) }
        }
    }

    if (pickingSourceLang) {
        LanguagePickerSheet(
            title = strings.sourceLanguage,
            selectedCode = settings.sourceLang,
            includeAutoDetect = true,
            uiLanguage = uiLang,
            onSelect = { opt -> onSelectLanguages(opt.code, settings.targetLang) },
            onDismiss = { pickingSourceLang = false }
        )
    }

    if (pickingTargetLang) {
        LanguagePickerSheet(
            title = strings.targetLanguage,
            selectedCode = settings.targetLang,
            includeAutoDetect = false,
            uiLanguage = uiLang,
            onSelect = { opt -> onSelectLanguages(settings.sourceLang, opt.code) },
            onDismiss = { pickingTargetLang = false }
        )
    }
}

@Composable
private fun StatusPillBadge(runtimeState: TunnelRuntimeState, uiLanguage: UiLanguage) {
    val strings = remember(uiLanguage) { stringsFor(uiLanguage) }
    val (label, color) = when (runtimeState.status) {
        TunnelStatus.IDLE -> strings.statusReady to MaterialTheme.colorScheme.onSurfaceVariant
        TunnelStatus.CONNECTING -> strings.statusConnecting to StatusDuckingAmber
        TunnelStatus.ACTIVE -> strings.statusActive to StatusActiveEmerald
        TunnelStatus.PAUSED -> strings.statusPaused to StatusDuckingAmber
        TunnelStatus.ERROR -> strings.statusError to StatusErrorRose
    }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.padding(top = 4.dp)
    ) {
        Box(
            modifier = Modifier
                .size(8.dp)
                .clip(CircleShape)
                .background(color)
        )
        Spacer(Modifier.width(6.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            color = color
        )
        if (runtimeState.status == TunnelStatus.ACTIVE || runtimeState.status == TunnelStatus.PAUSED) {
            val mins = runtimeState.elapsedSeconds / 60
            val secs = runtimeState.elapsedSeconds % 60
            Spacer(Modifier.width(10.dp))
            Text(
                text = String.format("%02d:%02d", mins, secs),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (runtimeState.activeLatencyMs > 0L) {
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "${runtimeState.activeLatencyMs}ms",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        }
    }
}

@Composable
private fun LanguageChipBox(
    label: String,
    flag: String,
    languageName: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant,
        shape = RoundedCornerShape(14.dp),
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(text = flag, style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.width(8.dp))
            Column {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = languageName,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

/**
 * Isolated hot-telemetry component: collects audioMeter independently so 15fps meter updates
 * NEVER recompose the surrounding LazyColumn or settings controls.
 */
@Composable
private fun TunnelPowerCore(
    status: TunnelStatus,
    uiLanguage: UiLanguage,
    onClick: () -> Unit
) {
    val strings = remember(uiLanguage) { stringsFor(uiLanguage) }
    val audioMeter by TunnelStateManager.audioMeter.collectAsStateWithLifecycle()

    val isActive = status == TunnelStatus.ACTIVE
    val isConnecting = status == TunnelStatus.CONNECTING
    val isPaused = status == TunnelStatus.PAUSED

    val primaryColor = MaterialTheme.colorScheme.primary
    val secondaryColor = MaterialTheme.colorScheme.secondary
    val coreColor = when {
        isActive -> StatusActiveEmerald
        isPaused || isConnecting -> StatusDuckingAmber
        else -> primaryColor
    }

    val infiniteTransition = rememberInfiniteTransition(label = "pulse")
    val idlePulse by infiniteTransition.animateFloat(
        initialValue = 0.94f,
        targetValue = 1.06f,
        animationSpec = infiniteRepeatable(
            animation = tween(1600, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulseScale"
    )
    val audioEnergy by animateFloatAsState(
        targetValue = (audioMeter.inputAmplitude * 0.6f + audioMeter.outputAmplitude * 0.8f).coerceIn(0f, 1f),
        animationSpec = tween(120),
        label = "audioEnergy"
    )

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier
                .size(204.dp)
                .clip(CircleShape)
                .clickable(onClick = onClick)
                .testTag("tunnel_power_button"),
            contentAlignment = Alignment.Center
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val center = Offset(size.width / 2f, size.height / 2f)
                val maxR = size.minDimension / 2f

                val outerRadius = maxR * (0.86f + audioEnergy * 0.14f) * (if (isActive) idlePulse else 1f)
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(coreColor.copy(alpha = 0.30f), Color.Transparent),
                        center = center,
                        radius = outerRadius
                    ),
                    radius = outerRadius,
                    center = center
                )

                drawCircle(
                    color = coreColor.copy(alpha = if (isActive) 0.50f else 0.22f),
                    radius = maxR * (0.76f + audioEnergy * 0.10f),
                    center = center,
                    style = Stroke(width = 3.dp.toPx())
                )
                drawCircle(
                    color = secondaryColor.copy(alpha = if (isActive) 0.42f else 0.14f),
                    radius = maxR * (0.64f + audioMeter.outputAmplitude * 0.08f),
                    center = center,
                    style = Stroke(width = 2.dp.toPx())
                )
            }

            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surfaceContainer,
                shadowElevation = 12.dp,
                modifier = Modifier
                    .size(124.dp)
                    .border(2.5.dp, coreColor, CircleShape)
            ) {
                Column(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Icon(
                        imageVector = Icons.Rounded.PowerSettingsNew,
                        contentDescription = if (isActive || isPaused || isConnecting) {
                            strings.tapToDisconnect
                        } else {
                            strings.tapToConnect
                        },
                        tint = coreColor,
                        modifier = Modifier.size(42.dp)
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = if (isActive || isPaused || isConnecting) {
                            strings.tapToDisconnect
                        } else {
                            strings.tapToConnect
                        },
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }
        }
    }
}

@Composable
private fun CaptionBubbleCard(
    originalLabel: String,
    dubbedLabel: String,
    originalText: String,
    translatedText: String,
    latencyMs: Long?,
    fontScale: Float,
    isStreaming: Boolean
) {
    StudioGlassCard(
        modifier = Modifier.fillMaxWidth(),
        cornerRadius = 18.dp,
        highlightAccent = isStreaming,
        contentPadding = 14.dp
    ) {
        if (originalText.isNotBlank()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = originalLabel,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (latencyMs != null && latencyMs > 0L) {
                    Text(
                        text = "${latencyMs}ms",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }
            Spacer(Modifier.height(2.dp))
            Text(
                text = originalText,
                style = MaterialTheme.typography.bodyMedium.copy(
                    fontSize = MaterialTheme.typography.bodyMedium.fontSize * fontScale
                ),
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(8.dp))
        }
        if (translatedText.isNotBlank()) {
            Text(
                text = dubbedLabel,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = translatedText,
                style = MaterialTheme.typography.bodyLarge.copy(
                    fontSize = MaterialTheme.typography.bodyLarge.fontSize * fontScale,
                    fontWeight = FontWeight.Medium
                ),
                color = MaterialTheme.colorScheme.onSurface
            )
        }
    }
}
