package com.example.ai

import android.util.Log
import com.example.audio.AudioOutputManager
import com.example.audio.WavEncoder
import com.example.data.model.SpeakingTone
import com.example.data.model.UserSettings
import com.example.data.model.findLanguageOption
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.ActivityDetectionConfig
import com.google.firebase.ai.type.AudioTranscriptionConfig
import com.google.firebase.ai.type.GenerativeBackend
import com.google.firebase.ai.type.InlineDataPart
import com.google.firebase.ai.type.LiveSession
import com.google.firebase.ai.type.PublicPreviewAPI
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.ResponseModality
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.SpeechConfig
import com.google.firebase.ai.type.SpeechMetadata
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.Voice
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.liveGenerationConfig
import com.google.firebase.ai.type.realtimeInputConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap

private const val TAG = "GeminiDubbingEngine"
private const val LIVE_MODEL_NAME = "gemini-3.1-flash-live-preview"
private const val PRIMARY_TEXT_MODEL = "gemini-4-hydrogen"
private const val FALLBACK_TEXT_MODEL = "gemini-3.5-flash-lite"
private const val PRIMARY_TTS_MODEL = "gemini-3.8-flash-tts"
private const val FALLBACK_TTS_MODEL = "gemini-3.8-flash-lite-tts"
private const val PRIMARY_TIMEOUT_MS = 16_000L
private const val FALLBACK_TIMEOUT_MS = 24_000L

private val TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:429|503|504)\\b")
private val NON_TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:400|401|403)\\b")
private val TRANSIENT_SERVER_ERROR_PHRASES = listOf(
    "unavailable",
    "overloaded",
    "high demand",
    "resource exhausted",
    "resource_exhausted",
    "quota",
    "rate limit",
    "too many requests",
    "deadline exceeded",
)

data class DubbedTranslationResult(
    val hasSpeech: Boolean,
    val sourceText: String,
    val translatedText: String
)

class GeminiDubbingEngine {
    private val ttsModelCache = ConcurrentHashMap<String, GenerativeModel>()

    private val translationSchema by lazy {
        Schema.obj(
            properties = mapOf(
                "hasSpeech" to Schema.boolean("True if intelligible spoken dialogue is present"),
                "sourceText" to Schema.string("Accurate transcription of the spoken audio in its original language"),
                "translatedText" to Schema.string("Natural, fluent dubbing translation in the target language")
            )
        )
    }

    private fun buildTranslationModel(modelName: String, level: ThinkingLevel): GenerativeModel =
        Firebase.ai(backend = GenerativeBackend.googleAI()).generativeModel(
            modelName = modelName,
            generationConfig = generationConfig {
                responseMimeType = "application/json"
                responseSchema = translationSchema
                maxOutputTokens = 2048
                thinkingConfig = thinkingConfig {
                    thinkingLevel = level
                }
            }
        )

    private val primaryTranslationModel by lazy {
        buildTranslationModel(PRIMARY_TEXT_MODEL, ThinkingLevel.LOW)
    }

    private val fallbackTranslationModel by lazy {
        buildTranslationModel(FALLBACK_TEXT_MODEL, ThinkingLevel.MINIMAL)
    }

    @OptIn(PublicPreviewAPI::class)
    private fun getCachedTtsModel(
        modelName: String,
        voiceName: String,
        targetLangCode: String
    ): GenerativeModel {
        val key = "$modelName|$voiceName|$targetLangCode"
        return ttsModelCache.getOrPut(key) {
            Firebase.ai(backend = GenerativeBackend.googleAI()).generativeModel(
                modelName = modelName,
                generationConfig = generationConfig {
                    responseModalities = listOf(ResponseModality.AUDIO)
                    speechConfig = SpeechConfig(
                        voice = Voice(voiceName),
                        languageCode = targetLangCode
                    )
                }
            )
        }
    }

    private fun isTransientAiFailure(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) {
            return true
        }
        if (e is ServerException) {
            val message = e.message.orEmpty().lowercase()
            if ("app check" in message || NON_TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message)) {
                return false
            }
            return TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message) ||
                TRANSIENT_SERVER_ERROR_PHRASES.any { phrase -> phrase in message }
        }
        return false
    }

    private suspend fun <T> runWithFallback(
        primary: GenerativeModel,
        fallback: GenerativeModel,
        block: suspend (GenerativeModel) -> T
    ): T {
        try {
            return withTimeout(PRIMARY_TIMEOUT_MS) { block(primary) }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary model timed out after ${PRIMARY_TIMEOUT_MS}ms; falling back", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientAiFailure(e)) throw e
            Log.w(TAG, "Primary model hit transient error; falling back", e)
        }
        return withTimeout(FALLBACK_TIMEOUT_MS) { block(fallback) }
    }

    suspend fun translateAudioChunk(
        pcm16kBytes: ByteArray,
        settings: UserSettings
    ): DubbedTranslationResult {
        val wavBytes = WavEncoder.pcm16ToWav(pcm16kBytes, sampleRate = 16000, channels = 1)
        val sourceOpt = findLanguageOption(settings.sourceLang)
        val targetOpt = findLanguageOption(settings.targetLang)
        val tone = settings.resolvedSpeakingTone()

        val sourceInstruction = if (settings.sourceLang == "auto") {
            "Auto-detect spoken language."
        } else {
            "Spoken audio is primarily in ${sourceOpt.nameEn} (${sourceOpt.code})."
        }

        val promptText = """
            Simultaneous dubbing translator. $sourceInstruction
            If only noise/music/silence, return hasSpeech=false and empty strings.
            Otherwise transcribe in sourceText and translate naturally for voice-over dubbing into ${targetOpt.nameEn} (${targetOpt.code}) using a ${tone.stylePrompt}. Keep pacing concise.
        """.trimIndent()

        val requestContent = content {
            text(promptText)
            inlineData(wavBytes, "audio/wav")
        }

        val jsonString = runWithFallback(primaryTranslationModel, fallbackTranslationModel) { model ->
            val buffer = StringBuilder()
            model.generateContentStream(requestContent).collect { chunk ->
                val delta = chunk.text
                if (!delta.isNullOrEmpty()) {
                    buffer.append(delta)
                }
            }
            buffer.toString()
        }

        if (jsonString.isBlank()) {
            return DubbedTranslationResult(false, "", "")
        }

        val json = JSONObject(jsonString)
        return DubbedTranslationResult(
            hasSpeech = json.optBoolean("hasSpeech", false),
            sourceText = json.optString("sourceText", "").trim(),
            translatedText = json.optString("translatedText", "").trim()
        )
    }

    @OptIn(PublicPreviewAPI::class)
    suspend fun synthesizeAndPlaySpeech(
        text: String,
        voiceName: String,
        tone: SpeakingTone,
        targetLangCode: String,
        audioOutputManager: AudioOutputManager
    ) {
        if (text.isBlank()) return
        val primaryTts = getCachedTtsModel(PRIMARY_TTS_MODEL, voiceName, targetLangCode)
        val fallbackTts = getCachedTtsModel(FALLBACK_TTS_MODEL, voiceName, targetLangCode)

        val prompt = content {
            text(
                text = text.trim(),
                speechMetadata = SpeechMetadata(style = tone.stylePrompt)
            )
        }

        runWithFallback(primaryTts, fallbackTts) { model ->
            model.generateContentStream(prompt).collect { chunk ->
                val parts = chunk.candidates.firstOrNull()?.content?.parts.orEmpty()
                for (part in parts) {
                    if (part is InlineDataPart) {
                        audioOutputManager.writePcm24k(part.inlineData)
                    }
                }
            }
        }
    }

    @OptIn(PublicPreviewAPI::class)
    suspend fun connectLiveDubbingSession(settings: UserSettings): LiveSession {
        val sourceOpt = findLanguageOption(settings.sourceLang)
        val targetOpt = findLanguageOption(settings.targetLang)
        val tone = settings.resolvedSpeakingTone()

        val sourceHint = if (settings.sourceLang == "auto") {
            "Detect the incoming spoken language automatically."
        } else {
            "The incoming speech is in ${sourceOpt.nameEn} (${sourceOpt.code})."
        }

        val systemText = """
            You are an ultra-low-latency simultaneous audio dubber.
            $sourceHint
            Translate every spoken phrase immediately into ${targetOpt.nameEn} (${targetOpt.code}) and speak ONLY the dubbed translation aloud in a ${tone.stylePrompt}.
            Never answer questions, never explain, never add filler or commentary, and never echo the source language.
            Stay silent during music or silence.
        """.trimIndent()

        // Tighter silence duration for snappy, lowest-latency dubbing turns
        val silenceMs = ((1.15f - settings.vadSensitivity.toFloat()) * 420f).toInt().coerceIn(220, 620)
        val startSensitivity = if (settings.vadSensitivity >= 0.50) {
            ActivityDetectionConfig.Sensitivity.HIGH
        } else {
            ActivityDetectionConfig.Sensitivity.LOW
        }

        val liveModel = Firebase.ai(backend = GenerativeBackend.googleAI()).liveModel(
            modelName = LIVE_MODEL_NAME,
            generationConfig = liveGenerationConfig {
                responseModality = ResponseModality.AUDIO
                speechConfig = SpeechConfig(voice = Voice(settings.voiceName))
                inputAudioTranscription = AudioTranscriptionConfig()
                outputAudioTranscription = AudioTranscriptionConfig()
                realtimeInputConfig = realtimeInputConfig {
                    automaticActivityDetection = ActivityDetectionConfig.builder()
                        .setStartSensitivity(startSensitivity)
                        .setEndSensitivity(ActivityDetectionConfig.Sensitivity.HIGH)
                        .setPrefixPaddingMs(20)
                        .setSilenceDurationMs(silenceMs)
                        .build()
                }
            },
            systemInstruction = content { text(systemText) }
        )
        return liveModel.connect()
    }
}
