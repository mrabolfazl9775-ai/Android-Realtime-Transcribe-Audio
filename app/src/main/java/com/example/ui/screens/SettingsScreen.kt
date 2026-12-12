package com.example.ui.screens

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.model.AI_VOICES
import com.example.data.model.AccentPalette
import com.example.data.model.SpeakingTone
import com.example.data.model.ThemeMode
import com.example.data.model.UiLanguage
import com.example.data.model.UserSettings
import com.example.localization.stringsFor
import com.example.service.DubbingForegroundService
import com.example.service.TunnelStateManager
import com.example.service.TunnelStatus
import com.example.ui.components.StudioGlassCard
import com.example.ui.viewmodel.StudioViewModel

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    settings: UserSettings,
    isPreviewPlaying: Boolean,
    viewModel: StudioViewModel,
    onSignOut: () -> Unit
) {
    val context = LocalContext.current
    val uiLang = settings.resolvedUiLanguage()
    val strings = remember(uiLang) { stringsFor(uiLang) }

    fun notifyServiceSettingsChanged() {
        if (TunnelStateManager.state.value.status != TunnelStatus.IDLE) {
            runCatching {
                context.startService(
                    Intent(context, DubbingForegroundService::class.java)
                        .setAction(DubbingForegroundService.ACTION_UPDATE_SETTINGS)
                )
            }
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 720.dp)
                .align(Alignment.TopCenter),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            item(key = "settings_header") {
                Text(
                    text = strings.settingsTitle,
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onBackground
                )
            }

            // 1. Theme & Appearance
            item(key = "section_appearance") {
                SettingsSectionCard(
                    icon = Icons.Rounded.Palette,
                    title = strings.sectionAppearance
                ) {
                    Text(
                        text = strings.uiLanguageLabel,
                        style = MaterialTheme.typography.titleMedium
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        UiLanguage.entries.forEach { lang ->
                            FilterChip(
                                selected = uiLang == lang,
                                onClick = {
                                    viewModel.setUiLanguage(lang)
                                    notifyServiceSettingsChanged()
                                },
                                label = { Text(lang.nativeLabel) },
                                modifier = Modifier.testTag("settings_ui_lang_${lang.code}")
                            )
                        }
                    }

                    Spacer(Modifier.height(14.dp))
                    Text(
                        text = strings.themeModeLabel,
                        style = MaterialTheme.typography.titleMedium
                    )
                    Spacer(Modifier.height(8.dp))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(
                            ThemeMode.DARK to strings.themeDark,
                            ThemeMode.LIGHT to strings.themeLight,
                            ThemeMode.SYSTEM to strings.themeSystem
                        ).forEach { (mode, label) ->
                            FilterChip(
                                selected = settings.resolvedThemeMode() == mode,
                                onClick = { viewModel.setThemeMode(mode) },
                                label = { Text(label) },
                                modifier = Modifier.testTag("settings_theme_${mode.name}")
                            )
                        }
                    }

                    Spacer(Modifier.height(14.dp))
                    Text(
                        text = strings.accentColorLabel,
                        style = MaterialTheme.typography.titleMedium
                    )
                    Spacer(Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        AccentPalette.entries.forEach { palette ->
                            val selected = settings.resolvedAccent() == palette
                            Box(
                                modifier = Modifier
                                    .size(44.dp)
                                    .clip(CircleShape)
                                    .background(Color(palette.primaryHex))
                                    .border(
                                        width = if (selected) 3.dp else 0.dp,
                                        color = if (selected) MaterialTheme.colorScheme.onBackground else Color.Transparent,
                                        shape = CircleShape
                                    )
                                    .clickable {
                                        viewModel.setAccentPalette(palette)
                                        notifyServiceSettingsChanged()
                                    }
                                    .testTag("accent_swatch_${palette.name}"),
                                contentAlignment = Alignment.Center
                            ) {
                                if (selected) {
                                    Icon(
                                        imageVector = Icons.Rounded.Check,
                                        contentDescription = if (uiLang == UiLanguage.FA) palette.labelFa else palette.labelEn,
                                        tint = Color(0xFF061018)
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // 2. Voice, Speed & Tone
            item(key = "section_voice") {
                SettingsSectionCard(
                    icon = Icons.Rounded.RecordVoiceOver,
                    title = strings.sectionVoiceDubbing
                ) {
                    Text(
                        text = strings.voiceCharacterLabel,
                        style = MaterialTheme.typography.titleMedium
                    )
                    Spacer(Modifier.height(8.dp))
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(AI_VOICES, key = { it.name }) { voice ->
                            val selected = settings.voiceName == voice.name
                            Surface(
                                color = if (selected) {
                                    MaterialTheme.colorScheme.primaryContainer
                                } else {
                                    MaterialTheme.colorScheme.surfaceVariant
                                },
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .clip(RoundedCornerShape(14.dp))
                                    .border(
                                        1.dp,
                                        if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                                        RoundedCornerShape(14.dp)
                                    )
                                    .clickable {
                                        viewModel.setVoiceName(voice.name)
                                        notifyServiceSettingsChanged()
                                    }
                                    .testTag("voice_option_${voice.name}")
                            ) {
                                Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                                    Text(
                                        text = voice.name,
                                        style = MaterialTheme.typography.titleMedium,
                                        color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                                    )
                                    Text(
                                        text = if (uiLang == UiLanguage.FA) "${voice.genderFa} • ${voice.traitFa}" else "${voice.genderEn} • ${voice.traitEn}",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }

                    Spacer(Modifier.height(14.dp))
                    Text(
                        text = strings.speakingToneLabel,
                        style = MaterialTheme.typography.titleMedium
                    )
                    Spacer(Modifier.height(8.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        SpeakingTone.entries.forEach { tone ->
                            FilterChip(
                                selected = settings.resolvedSpeakingTone() == tone,
                                onClick = {
                                    viewModel.setSpeakingTone(tone)
                                    notifyServiceSettingsChanged()
                                },
                                label = { Text(if (uiLang == UiLanguage.FA) tone.labelFa else tone.labelEn) },
                                modifier = Modifier.testTag("tone_chip_${tone.name}")
                            )
                        }
                    }

                    Spacer(Modifier.height(14.dp))
                    LabeledSlider(
                        label = strings.speechRateLabel,
                        valueText = String.format("%.2fx", settings.speechRate),
                        value = settings.speechRate.toFloat(),
                        range = 0.6f..1.8f,
                        testTag = "speech_rate_slider",
                        onValueChange = { viewModel.setSpeechRate(it, persist = false) },
                        onValueChangeFinished = {
                            viewModel.setSpeechRate(settings.speechRate.toFloat(), persist = true)
                            notifyServiceSettingsChanged()
                        }
                    )

                    Spacer(Modifier.height(8.dp))
                    LabeledSlider(
                        label = strings.voicePitchLabel,
                        valueText = String.format("%.2fx", settings.voicePitch),
                        value = settings.voicePitch.toFloat(),
                        range = 0.75f..1.35f,
                        testTag = "voice_pitch_slider",
                        onValueChange = { viewModel.setVoicePitch(it, persist = false) },
                        onValueChangeFinished = {
                            viewModel.setVoicePitch(settings.voicePitch.toFloat(), persist = true)
                            notifyServiceSettingsChanged()
                        }
                    )

                    Spacer(Modifier.height(12.dp))
                    Button(
                        onClick = { viewModel.playVoiceSample() },
                        enabled = !isPreviewPlaying,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp)
                            .testTag("test_voice_button")
                    ) {
                        if (isPreviewPlaying) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                color = MaterialTheme.colorScheme.onPrimary,
                                strokeWidth = 2.dp
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(strings.testingVoice)
                        } else {
                            Icon(Icons.Rounded.PlayArrow, contentDescription = strings.testVoiceButton)
                            Spacer(Modifier.width(6.dp))
                            Text(strings.testVoiceButton)
                        }
                    }
                }
            }

            // 3. Audio Tunnel & Overlay Tuning
            item(key = "section_audio_tunnel") {
                SettingsSectionCard(
                    icon = Icons.Rounded.Tune,
                    title = strings.sectionAudioTunnel
                ) {
                    LabeledSlider(
                        label = strings.sourceDuckingLabel,
                        valueText = "${(settings.duckingLevel * 100).toInt()}%",
                        value = settings.duckingLevel.toFloat(),
                        range = 0f..1f,
                        testTag = "settings_ducking_slider",
                        onValueChange = { viewModel.setDuckingLevel(it, persist = false) },
                        onValueChangeFinished = {
                            viewModel.setDuckingLevel(settings.duckingLevel.toFloat(), persist = true)
                            notifyServiceSettingsChanged()
                        }
                    )

                    Spacer(Modifier.height(8.dp))
                    LabeledSlider(
                        label = strings.vadSensitivityLabel,
                        valueText = "${(settings.vadSensitivity * 100).toInt()}%",
                        value = settings.vadSensitivity.toFloat(),
                        range = 0.1f..1.0f,
                        testTag = "settings_vad_slider",
                        onValueChange = { viewModel.setVadSensitivity(it, persist = false) },
                        onValueChangeFinished = {
                            viewModel.setVadSensitivity(settings.vadSensitivity.toFloat(), persist = true)
                            notifyServiceSettingsChanged()
                        }
                    )

                    Spacer(Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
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
                        Spacer(Modifier.width(8.dp))
                        Switch(
                            checked = settings.floatingOverlayEnabled,
                            onCheckedChange = {
                                viewModel.setFloatingOverlayEnabled(it)
                                notifyServiceSettingsChanged()
                            },
                            modifier = Modifier.testTag("settings_overlay_switch")
                        )
                    }

                    Spacer(Modifier.height(8.dp))
                    LabeledSlider(
                        label = strings.overlayOpacityLabel,
                        valueText = "${(settings.overlayOpacity * 100).toInt()}%",
                        value = settings.overlayOpacity.toFloat(),
                        range = 0.3f..1.0f,
                        testTag = "settings_overlay_opacity_slider",
                        onValueChange = { viewModel.setOverlayOpacity(it, persist = false) },
                        onValueChangeFinished = {
                            viewModel.setOverlayOpacity(settings.overlayOpacity.toFloat(), persist = true)
                            notifyServiceSettingsChanged()
                        }
                    )

                    Spacer(Modifier.height(8.dp))
                    LabeledSlider(
                        label = strings.captionFontScaleLabel,
                        valueText = String.format("%.1fx", settings.captionFontScale),
                        value = settings.captionFontScale.toFloat(),
                        range = 0.8f..1.5f,
                        testTag = "settings_caption_scale_slider",
                        onValueChange = { viewModel.setCaptionFontScale(it, persist = false) },
                        onValueChangeFinished = {
                            viewModel.setCaptionFontScale(settings.captionFontScale.toFloat(), persist = true)
                            notifyServiceSettingsChanged()
                        }
                    )
                }
            }

            // 4. Account & Cloud Sync
            item(key = "section_account") {
                SettingsSectionCard(
                    icon = Icons.Rounded.CloudDone,
                    title = strings.sectionAccount
                ) {
                    Text(
                        text = settings.displayName.ifBlank { "SedaTunnel User" },
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold
                    )
                    if (settings.email.isNotBlank()) {
                        Text(
                            text = settings.email,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = strings.cloudSyncedLabel,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.secondary
                    )
                    Spacer(Modifier.height(14.dp))
                    OutlinedButton(
                        onClick = onSignOut,
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp)
                            .testTag("sign_out_button")
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.Logout, contentDescription = strings.signOutButton)
                        Spacer(Modifier.width(8.dp))
                        Text(strings.signOutButton)
                    }
                }
            }

            item(key = "settings_bottom_spacer") { Spacer(Modifier.height(12.dp)) }
        }
    }
}

@Composable
private fun SettingsSectionCard(
    icon: ImageVector,
    title: String,
    content: @Composable () -> Unit
) {
    StudioGlassCard(
        modifier = Modifier.fillMaxWidth(),
        cornerRadius = 22.dp,
        contentPadding = 16.dp
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                imageVector = icon,
                contentDescription = title,
                tint = MaterialTheme.colorScheme.primary
            )
            Spacer(Modifier.width(10.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
        Spacer(Modifier.height(14.dp))
        content()
    }
}

@Composable
private fun LabeledSlider(
    label: String,
    valueText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    testTag: String,
    onValueChange: (Float) -> Unit,
    onValueChangeFinished: () -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = valueText,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary
            )
        }
        Slider(
            value = value.coerceIn(range.start, range.endInclusive),
            onValueChange = onValueChange,
            onValueChangeFinished = onValueChangeFinished,
            valueRange = range,
            modifier = Modifier.testTag(testTag)
        )
    }
}
