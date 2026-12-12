package com.example.ui.viewmodel

import android.os.SystemClock
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.audio.VoicePreviewPlayer
import com.example.data.model.AccentPalette
import com.example.data.model.CaptureSource
import com.example.data.model.DubbingPreset
import com.example.data.model.EngineMode
import com.example.data.model.SpeakingTone
import com.example.data.model.ThemeMode
import com.example.data.model.TranslationSession
import com.example.data.model.UiLanguage
import com.example.data.model.UserSettings
import com.example.data.repository.SedaTunnelRepository
import com.example.service.LiveCaptionItem
import com.example.service.TunnelStateManager
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

private const val TAG = "StudioVM"
private const val STOP_TIMEOUT_MS = 5000L
private const val OPTIMISTIC_GUARD_MS = 1800L

sealed interface UiState<out T> {
    data object Loading : UiState<Nothing>
    data class Success<T>(val data: T) : UiState<T>
    data class Error(val message: String) : UiState<Nothing>
}

class StudioViewModel(
    private val repository: SedaTunnelRepository,
    private val voicePreviewPlayer: VoicePreviewPlayer,
    private val currentUserId: String,
    private val currentUser: FirebaseUser?
) : ViewModel() {

    private val _localSettings = MutableStateFlow(
        UserSettings(
            userId = currentUserId,
            displayName = currentUser?.displayName.orEmpty().ifBlank { "SedaTunnel User" },
            email = currentUser?.email.orEmpty()
        )
    )
    val settings: StateFlow<UserSettings> = _localSettings.asStateFlow()

    private val _settingsError = MutableStateFlow<String?>(null)
    val settingsError: StateFlow<String?> = _settingsError.asStateFlow()

    @Volatile
    private var lastLocalMutationAtMs = 0L

    val presetsState: StateFlow<UiState<List<DubbingPreset>>> = repository.observePresets(currentUserId)
        .map<List<DubbingPreset>, UiState<List<DubbingPreset>>> { UiState.Success(it) }
        .catch { error ->
            val firestoreError = generateSequence(error) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            if (firestoreError == null && error is CancellationException) throw error
            val rootError = firestoreError ?: error
            Log.w(TAG, "Error observing presets", rootError)
            emit(UiState.Error(rootError.localizedMessage ?: "Failed to load presets"))
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
            initialValue = UiState.Loading
        )

    val sessionsState: StateFlow<UiState<List<TranslationSession>>> = repository.observeSessions(currentUserId)
        .map<List<TranslationSession>, UiState<List<TranslationSession>>> { UiState.Success(it) }
        .catch { error ->
            val firestoreError = generateSequence(error) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            if (firestoreError == null && error is CancellationException) throw error
            val rootError = firestoreError ?: error
            Log.w(TAG, "Error observing sessions", rootError)
            emit(UiState.Error(rootError.localizedMessage ?: "Failed to load sessions"))
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
            initialValue = UiState.Loading
        )

    private val _isPreviewPlaying = MutableStateFlow(false)
    val isPreviewPlaying: StateFlow<Boolean> = _isPreviewPlaying.asStateFlow()

    private val _snackbarEvents = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val snackbarEvents = _snackbarEvents.asSharedFlow()

    init {
        viewModelScope.launch {
            if (currentUser != null) {
                val initResult = repository.ensureUserSettingsInitialized(currentUser)
                initResult.onFailure { err ->
                    _settingsError.value = err.localizedMessage
                }
            }
            repository.observeUserSettings(currentUserId)
                .onEach { remote ->
                    if (remote != null) {
                        val elapsed = SystemClock.elapsedRealtime() - lastLocalMutationAtMs
                        if (elapsed > OPTIMISTIC_GUARD_MS) {
                            _localSettings.value = remote
                            TunnelStateManager.updateSettings(remote)
                        }
                        _settingsError.value = null
                    }
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val rootError = firestoreError ?: error
                    Log.w(TAG, "Error observing user settings", rootError)
                    _settingsError.value = rootError.localizedMessage ?: "Failed to sync settings"
                }
                .collect { }
        }

        // Sync changes triggered from the XRecorder floating overlay over other apps
        viewModelScope.launch {
            TunnelStateManager.serviceSettingsOverrides.collect { overrideSettings ->
                lastLocalMutationAtMs = SystemClock.elapsedRealtime()
                _localSettings.value = overrideSettings
                persistUpdates(
                    mapOf(
                        "floatingOverlayEnabled" to overrideSettings.floatingOverlayEnabled,
                        "engineMode" to overrideSettings.engineMode
                    )
                )
            }
        }
    }

    fun setUiLanguage(language: UiLanguage) {
        applySettingsMutation(
            transform = { it.copy(uiLanguage = language.code) },
            updates = mapOf("uiLanguage" to language.code)
        )
    }

    fun setThemeMode(mode: ThemeMode) {
        applySettingsMutation(
            transform = { it.copy(themeMode = mode.name) },
            updates = mapOf("themeMode" to mode.name)
        )
    }

    fun setAccentPalette(accent: AccentPalette) {
        applySettingsMutation(
            transform = { it.copy(accentId = accent.name) },
            updates = mapOf("accentId" to accent.name)
        )
    }

    fun setLanguages(sourceLang: String, targetLang: String) {
        applySettingsMutation(
            transform = { it.copy(sourceLang = sourceLang, targetLang = targetLang) },
            updates = mapOf("sourceLang" to sourceLang, "targetLang" to targetLang)
        )
    }

    fun swapLanguages() {
        val current = _localSettings.value
        if (current.sourceLang == "auto") return
        setLanguages(current.targetLang, current.sourceLang)
    }

    fun setEngineMode(mode: EngineMode) {
        applySettingsMutation(
            transform = { it.copy(engineMode = mode.name) },
            updates = mapOf("engineMode" to mode.name)
        )
    }

    fun setCaptureSource(source: CaptureSource) {
        applySettingsMutation(
            transform = { it.copy(captureSource = source.name) },
            updates = mapOf("captureSource" to source.name)
        )
    }

    fun setVoiceName(voiceName: String) {
        applySettingsMutation(
            transform = { it.copy(voiceName = voiceName) },
            updates = mapOf("voiceName" to voiceName)
        )
    }

    fun setSpeakingTone(tone: SpeakingTone) {
        applySettingsMutation(
            transform = { it.copy(speakingTone = tone.name) },
            updates = mapOf("speakingTone" to tone.name)
        )
    }

    fun setSpeechRate(rate: Float, persist: Boolean = true) {
        lastLocalMutationAtMs = SystemClock.elapsedRealtime()
        val clamped = rate.toDouble().coerceIn(0.6, 1.8)
        _localSettings.value = _localSettings.value.copy(speechRate = clamped)
        TunnelStateManager.updateSettings(_localSettings.value)
        if (persist) {
            persistUpdates(mapOf("speechRate" to clamped))
        }
    }

    fun setVoicePitch(pitch: Float, persist: Boolean = true) {
        lastLocalMutationAtMs = SystemClock.elapsedRealtime()
        val clamped = pitch.toDouble().coerceIn(0.75, 1.35)
        _localSettings.value = _localSettings.value.copy(voicePitch = clamped)
        TunnelStateManager.updateSettings(_localSettings.value)
        if (persist) {
            persistUpdates(mapOf("voicePitch" to clamped))
        }
    }

    fun setDuckingLevel(ducking: Float, persist: Boolean = true) {
        lastLocalMutationAtMs = SystemClock.elapsedRealtime()
        val clamped = ducking.toDouble().coerceIn(0.0, 1.0)
        _localSettings.value = _localSettings.value.copy(duckingLevel = clamped)
        TunnelStateManager.updateSettings(_localSettings.value)
        if (persist) {
            persistUpdates(mapOf("duckingLevel" to clamped))
        }
    }

    fun setVadSensitivity(vad: Float, persist: Boolean = true) {
        lastLocalMutationAtMs = SystemClock.elapsedRealtime()
        val clamped = vad.toDouble().coerceIn(0.1, 1.0)
        _localSettings.value = _localSettings.value.copy(vadSensitivity = clamped)
        TunnelStateManager.updateSettings(_localSettings.value)
        if (persist) {
            persistUpdates(mapOf("vadSensitivity" to clamped))
        }
    }

    fun setFloatingOverlayEnabled(enabled: Boolean) {
        applySettingsMutation(
            transform = { it.copy(floatingOverlayEnabled = enabled) },
            updates = mapOf("floatingOverlayEnabled" to enabled)
        )
    }

    fun setOverlayOpacity(opacity: Float, persist: Boolean = true) {
        lastLocalMutationAtMs = SystemClock.elapsedRealtime()
        val clamped = opacity.toDouble().coerceIn(0.3, 1.0)
        _localSettings.value = _localSettings.value.copy(overlayOpacity = clamped)
        TunnelStateManager.updateSettings(_localSettings.value)
        if (persist) {
            persistUpdates(mapOf("overlayOpacity" to clamped))
        }
    }

    fun setCaptionFontScale(scale: Float, persist: Boolean = true) {
        lastLocalMutationAtMs = SystemClock.elapsedRealtime()
        val clamped = scale.toDouble().coerceIn(0.8, 1.5)
        _localSettings.value = _localSettings.value.copy(captionFontScale = clamped)
        TunnelStateManager.updateSettings(_localSettings.value)
        if (persist) {
            persistUpdates(mapOf("captionFontScale" to clamped))
        }
    }

    fun playVoiceSample() {
        if (_isPreviewPlaying.value) return
        viewModelScope.launch {
            _isPreviewPlaying.value = true
            try {
                voicePreviewPlayer.playSample(_localSettings.value)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Voice preview failed", e)
                _snackbarEvents.emit(e.localizedMessage ?: "Voice preview failed")
            } finally {
                _isPreviewPlaying.value = false
            }
        }
    }

    fun saveCurrentAsPreset(name: String, successMessage: String) {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return
        val s = _localSettings.value
        val preset = DubbingPreset(
            userId = currentUserId,
            name = trimmed,
            sourceLang = s.sourceLang,
            targetLang = s.targetLang,
            engineMode = s.engineMode,
            voiceName = s.voiceName,
            speakingTone = s.speakingTone,
            speechRate = s.speechRate,
            voicePitch = s.voicePitch,
            duckingLevel = s.duckingLevel
        )
        viewModelScope.launch {
            repository.createPreset(preset)
                .onSuccess { _snackbarEvents.emit(successMessage) }
                .onFailure { _snackbarEvents.emit(it.localizedMessage ?: "Failed to save preset") }
        }
    }

    fun applyPreset(preset: DubbingPreset, appliedMessage: String) {
        val updates = mapOf(
            "sourceLang" to preset.sourceLang,
            "targetLang" to preset.targetLang,
            "engineMode" to preset.engineMode,
            "voiceName" to preset.voiceName,
            "speakingTone" to preset.speakingTone,
            "speechRate" to preset.speechRate,
            "voicePitch" to preset.voicePitch,
            "duckingLevel" to preset.duckingLevel
        )
        applySettingsMutation(
            transform = {
                it.copy(
                    sourceLang = preset.sourceLang,
                    targetLang = preset.targetLang,
                    engineMode = preset.engineMode,
                    voiceName = preset.voiceName,
                    speakingTone = preset.speakingTone,
                    speechRate = preset.speechRate,
                    voicePitch = preset.voicePitch,
                    duckingLevel = preset.duckingLevel
                )
            },
            updates = updates,
            onSuccessMessage = appliedMessage
        )
    }

    fun deletePreset(presetId: String) {
        viewModelScope.launch {
            repository.deletePreset(presetId)
                .onFailure { _snackbarEvents.emit(it.localizedMessage ?: "Failed to delete preset") }
        }
    }

    fun saveSessionFromCaptions(
        captions: List<LiveCaptionItem>,
        durationSeconds: Long,
        defaultTitle: String,
        successMessage: String
    ) {
        if (captions.isEmpty()) return
        val s = _localSettings.value
        val first = captions.first()
        val session = TranslationSession(
            userId = currentUserId,
            title = defaultTitle,
            sourceLang = s.sourceLang,
            targetLang = s.targetLang,
            engineMode = s.engineMode,
            durationSeconds = durationSeconds,
            segmentCount = captions.size.toLong(),
            previewOriginal = first.original.take(500),
            previewTranslated = first.translated.take(500),
            segments = captions.take(100).map { it.toSegmentData() }
        )
        viewModelScope.launch {
            repository.saveSession(session)
                .onSuccess { _snackbarEvents.emit(successMessage) }
                .onFailure { _snackbarEvents.emit(it.localizedMessage ?: "Failed to save session") }
        }
    }

    fun renameSession(sessionId: String, newTitle: String) {
        viewModelScope.launch {
            repository.renameSession(sessionId, newTitle)
                .onFailure { _snackbarEvents.emit(it.localizedMessage ?: "Failed to rename session") }
        }
    }

    fun deleteSession(sessionId: String) {
        viewModelScope.launch {
            repository.deleteSession(sessionId)
                .onFailure { _snackbarEvents.emit(it.localizedMessage ?: "Failed to delete session") }
        }
    }

    private fun applySettingsMutation(
        transform: (UserSettings) -> UserSettings,
        updates: Map<String, Any>,
        onSuccessMessage: String? = null
    ) {
        lastLocalMutationAtMs = SystemClock.elapsedRealtime()
        val updated = transform(_localSettings.value)
        _localSettings.value = updated
        TunnelStateManager.updateSettings(updated)
        persistUpdates(updates, onSuccessMessage)
    }

    private fun persistUpdates(updates: Map<String, Any>, onSuccessMessage: String? = null) {
        viewModelScope.launch {
            repository.updateUserSettings(currentUserId, updates)
                .onSuccess {
                    if (onSuccessMessage != null) {
                        _snackbarEvents.emit(onSuccessMessage)
                    }
                }
                .onFailure { err ->
                    _snackbarEvents.emit(err.localizedMessage ?: "Cloud sync failed")
                }
        }
    }

    override fun onCleared() {
        voicePreviewPlayer.stop()
        super.onCleared()
    }
}
