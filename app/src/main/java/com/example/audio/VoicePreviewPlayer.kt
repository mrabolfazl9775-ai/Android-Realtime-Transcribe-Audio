package com.example.audio

import android.content.Context
import com.example.ai.GeminiDubbingEngine
import com.example.data.model.UserSettings
import com.example.localization.stringsFor
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

class VoicePreviewPlayer(context: Context) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val engine = GeminiDubbingEngine()
    private val outputManager = AudioOutputManager(context.applicationContext, scope)

    suspend fun playSample(settings: UserSettings) {
        val strings = stringsFor(settings.resolvedUiLanguage())
        outputManager.updateParameters(
            speechRate = settings.speechRate.toFloat(),
            voicePitch = settings.voicePitch.toFloat(),
            ducking = settings.duckingLevel.toFloat()
        )
        engine.synthesizeAndPlaySpeech(
            text = strings.testVoiceSampleText,
            voiceName = settings.voiceName,
            tone = settings.resolvedSpeakingTone(),
            targetLangCode = settings.targetLang,
            audioOutputManager = outputManager
        )
    }

    fun stop() {
        outputManager.flushAndStopSpeaking()
    }
}
