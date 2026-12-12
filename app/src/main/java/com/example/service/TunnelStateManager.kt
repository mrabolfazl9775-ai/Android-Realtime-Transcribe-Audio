package com.example.service

import com.example.data.model.CaptionSegmentData
import com.example.data.model.UserSettings
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

enum class TunnelStatus {
    IDLE,
    CONNECTING,
    ACTIVE,
    PAUSED,
    ERROR
}

data class AudioMeterState(
    val inputAmplitude: Float = 0f,
    val outputAmplitude: Float = 0f
)

data class LiveCaptionItem(
    val id: Long,
    val original: String,
    val translated: String,
    val latencyMs: Long,
    val timestampMs: Long
) {
    fun toSegmentData(): CaptionSegmentData = CaptionSegmentData(
        original = original,
        translated = translated,
        latencyMs = latencyMs,
        timestampMs = timestampMs
    )
}

data class TunnelRuntimeState(
    val status: TunnelStatus = TunnelStatus.IDLE,
    val activeLatencyMs: Long = 0L,
    val elapsedSeconds: Long = 0L,
    val liveCaptions: List<LiveCaptionItem> = emptyList(),
    val pendingOriginalLine: String = "",
    val pendingTranslatedLine: String = "",
    val errorMessage: String? = null
)

object TunnelStateManager {
    private val _state = MutableStateFlow(TunnelRuntimeState())
    val state: StateFlow<TunnelRuntimeState> = _state.asStateFlow()

    private val _audioMeter = MutableStateFlow(AudioMeterState())
    val audioMeter: StateFlow<AudioMeterState> = _audioMeter.asStateFlow()

    private val _activeSettings = MutableStateFlow(UserSettings())
    val activeSettings: StateFlow<UserSettings> = _activeSettings.asStateFlow()

    private val _serviceSettingsOverrides = MutableSharedFlow<UserSettings>(extraBufferCapacity = 8)
    val serviceSettingsOverrides: SharedFlow<UserSettings> = _serviceSettingsOverrides.asSharedFlow()

    private var captionCounter = 1L

    @Volatile
    private var lastInputUpdateMs = 0L

    @Volatile
    private var lastOutputUpdateMs = 0L

    fun updateSettings(settings: UserSettings) {
        _activeSettings.value = settings
    }

    fun emitServiceSettingsOverride(settings: UserSettings) {
        _activeSettings.value = settings
        _serviceSettingsOverrides.tryEmit(settings)
    }

    fun setStatus(status: TunnelStatus, error: String? = null) {
        _state.update {
            it.copy(
                status = status,
                errorMessage = error
            )
        }
        if (status != TunnelStatus.ACTIVE) {
            _audioMeter.value = AudioMeterState(0f, 0f)
        }
    }

    fun updateInputAmplitude(amp: Float) {
        val now = System.currentTimeMillis()
        if (amp > 0f && now - lastInputUpdateMs < 65L) return
        lastInputUpdateMs = now
        _audioMeter.update { it.copy(inputAmplitude = amp) }
    }

    fun updateOutputAmplitude(amp: Float) {
        val now = System.currentTimeMillis()
        if (amp > 0f && now - lastOutputUpdateMs < 65L) return
        lastOutputUpdateMs = now
        _audioMeter.update { it.copy(outputAmplitude = amp) }
    }

    fun incrementElapsedSeconds() {
        _state.update { it.copy(elapsedSeconds = it.elapsedSeconds + 1L) }
    }

    fun resetSessionMetrics() {
        _audioMeter.value = AudioMeterState(0f, 0f)
        _state.update {
            it.copy(
                elapsedSeconds = 0L,
                activeLatencyMs = 0L,
                pendingOriginalLine = "",
                pendingTranslatedLine = "",
                errorMessage = null
            )
        }
    }

    fun updateStreamingCaption(originalDelta: String?, translatedDelta: String?) {
        _state.update { current ->
            val nextOrig = if (!originalDelta.isNullOrBlank()) {
                (current.pendingOriginalLine + " " + originalDelta.trim()).trim()
            } else {
                current.pendingOriginalLine
            }
            val nextTrans = if (!translatedDelta.isNullOrBlank()) {
                (current.pendingTranslatedLine + " " + translatedDelta.trim()).trim()
            } else {
                current.pendingTranslatedLine
            }
            current.copy(
                pendingOriginalLine = nextOrig,
                pendingTranslatedLine = nextTrans
            )
        }
    }

    fun commitStreamingCaption(latencyMs: Long) {
        _state.update { current ->
            val orig = current.pendingOriginalLine.trim()
            val trans = current.pendingTranslatedLine.trim()
            if (orig.isBlank() && trans.isBlank()) {
                return@update current
            }
            val item = LiveCaptionItem(
                id = captionCounter++,
                original = orig.ifBlank { "..." },
                translated = trans.ifBlank { "..." },
                latencyMs = latencyMs.coerceAtLeast(0L),
                timestampMs = System.currentTimeMillis()
            )
            current.copy(
                activeLatencyMs = latencyMs,
                liveCaptions = (current.liveCaptions + item).takeLast(100),
                pendingOriginalLine = "",
                pendingTranslatedLine = ""
            )
        }
    }

    fun appendCaption(original: String, translated: String, latencyMs: Long) {
        if (original.isBlank() && translated.isBlank()) return
        _state.update { current ->
            val item = LiveCaptionItem(
                id = captionCounter++,
                original = original.trim(),
                translated = translated.trim(),
                latencyMs = latencyMs.coerceAtLeast(0L),
                timestampMs = System.currentTimeMillis()
            )
            current.copy(
                activeLatencyMs = latencyMs,
                liveCaptions = (current.liveCaptions + item).takeLast(100),
                pendingOriginalLine = "",
                pendingTranslatedLine = ""
            )
        }
    }

    fun clearCaptions() {
        _state.update {
            it.copy(
                liveCaptions = emptyList(),
                pendingOriginalLine = "",
                pendingTranslatedLine = "",
                activeLatencyMs = 0L
            )
        }
    }
}
