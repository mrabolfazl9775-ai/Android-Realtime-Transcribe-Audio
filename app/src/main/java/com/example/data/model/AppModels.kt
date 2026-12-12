package com.example.data.model

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.IgnoreExtraProperties

enum class UiLanguage(val code: String, val nativeLabel: String) {
    FA("fa", "فارسی"),
    EN("en", "English");

    companion object {
        fun fromCode(raw: String?): UiLanguage =
            entries.firstOrNull { it.code.equals(raw, ignoreCase = true) } ?: FA
    }
}

enum class ThemeMode {
    DARK, LIGHT, SYSTEM;

    companion object {
        fun fromRaw(raw: String?): ThemeMode =
            entries.firstOrNull { it.name == raw } ?: DARK
    }
}

enum class AccentPalette(val primaryHex: Long, val secondaryHex: Long, val labelFa: String, val labelEn: String) {
    CYAN(0xFF00D4FF, 0xFF10B981, "فیروزه‌ای نئون", "Electric Cyan"),
    EMERALD(0xFF10B981, 0xFF06B6D4, "زمردی زنده", "Emerald Pulse"),
    VIOLET(0xFF8B5CF6, 0xFFEC4899, "بنفش استودیویی", "Royal Violet"),
    AMBER(0xFFF59E0B, 0xFFEF4444, "کهربایی گرم", "Warm Amber"),
    CORAL(0xFFF43F5E, 0xFFFB7185, "مرجانی پرانرژی", "Crimson Coral");

    companion object {
        fun fromRaw(raw: String?): AccentPalette =
            entries.firstOrNull { it.name == raw } ?: CYAN
    }
}

enum class EngineMode {
    FAST_LIVE, HIGH_ACCURACY;

    companion object {
        fun fromRaw(raw: String?): EngineMode =
            entries.firstOrNull { it.name == raw } ?: FAST_LIVE
    }
}

enum class SpeakingTone(
    val stylePrompt: String,
    val labelFa: String,
    val labelEn: String
) {
    NATURAL("natural, warm, conversational everyday speech", "طبیعی و محاوره‌ای", "Natural Conversational"),
    FORMAL("clear, crisp, polite broadcast news presenter tone", "رسمی و خبری", "Formal Broadcast"),
    CINEMATIC("expressive, dramatic, film dubbing voice actor style", "سینمایی و احساسی", "Expressive Cinematic"),
    DOCUMENTARY("calm, authoritative, measured documentary narrator tone", "مستند و آرام", "Calm Documentary"),
    ENERGETIC("upbeat, lively, enthusiastic creator commentary tone", "پرانرژی و پویا", "Energetic Creator");

    companion object {
        fun fromRaw(raw: String?): SpeakingTone =
            entries.firstOrNull { it.name == raw } ?: NATURAL
    }
}

enum class CaptureSource {
    SYSTEM_AUDIO, MICROPHONE;

    companion object {
        fun fromRaw(raw: String?): CaptureSource =
            entries.firstOrNull { it.name == raw } ?: SYSTEM_AUDIO
    }
}

data class LanguageOption(
    val code: String,
    val nameFa: String,
    val nameEn: String,
    val flagEmoji: String
)

val SOURCE_AUTO_LANGUAGE = LanguageOption("auto", "تشخیص خودکار زبان", "Auto-Detect Language", "🌐")

val SUPPORTED_LANGUAGES = listOf(
    LanguageOption("fa", "فارسی", "Persian", "🇮🇷"),
    LanguageOption("en", "انگلیسی", "English", "🇺🇸"),
    LanguageOption("ar", "عربی", "Arabic", "🇸🇦"),
    LanguageOption("tr", "ترکی استانبولی", "Turkish", "🇹🇷"),
    LanguageOption("de", "آلمانی", "German", "🇩🇪"),
    LanguageOption("fr", "فرانسوی", "French", "🇫🇷"),
    LanguageOption("es", "اسپانیایی", "Spanish", "🇪🇸"),
    LanguageOption("ru", "روسی", "Russian", "🇷🇺"),
    LanguageOption("ja", "ژاپنی", "Japanese", "🇯🇵"),
    LanguageOption("ko", "کره‌ای", "Korean", "🇰🇷"),
    LanguageOption("cmn", "چینی ماندارین", "Chinese (Mandarin)", "🇨🇳"),
    LanguageOption("it", "ایتالیایی", "Italian", "🇮🇹"),
    LanguageOption("pt", "پرتغالی", "Portuguese", "🇧🇷"),
    LanguageOption("hi", "هندی", "Hindi", "🇮🇳"),
    LanguageOption("ur", "اردو", "Urdu", "🇵🇰"),
    LanguageOption("nl", "هلندی", "Dutch", "🇳🇱"),
    LanguageOption("pl", "لهستانی", "Polish", "🇵🇱"),
    LanguageOption("uk", "اوکراینی", "Ukrainian", "🇺🇦"),
    LanguageOption("sv", "سوئدی", "Swedish", "🇸🇪"),
    LanguageOption("id", "اندونزیایی", "Indonesian", "🇮🇩"),
    LanguageOption("th", "تایلندی", "Thai", "🇹🇭"),
    LanguageOption("vi", "ویتنامی", "Vietnamese", "🇻🇳")
)

fun findLanguageOption(code: String): LanguageOption {
    if (code == "auto") return SOURCE_AUTO_LANGUAGE
    return SUPPORTED_LANGUAGES.firstOrNull { it.code.equals(code, ignoreCase = true) }
        ?: SUPPORTED_LANGUAGES.first()
}

data class AiVoiceOption(
    val name: String,
    val genderFa: String,
    val genderEn: String,
    val traitFa: String,
    val traitEn: String
)

val AI_VOICES = listOf(
    AiVoiceOption("Sulafat", "زن", "Female", "گرم و صمیمی", "Warm & Inviting"),
    AiVoiceOption("Aoede", "زن", "Female", "نرم و دلنشین", "Breezy & Smooth"),
    AiVoiceOption("Zephyr", "زن", "Female", "روشن و شفاف", "Bright & Clear"),
    AiVoiceOption("Kore", "زن", "Female", "قاطع و استوار", "Firm & Confident"),
    AiVoiceOption("Leda", "زن", "Female", "جوان و پرنشاط", "Youthful & Fresh"),
    AiVoiceOption("Gacrux", "زن", "Female", "پخته و مستند", "Mature & Poised"),
    AiVoiceOption("Erinome", "زن", "Female", "دقیق و خوانا", "Crisp & Articulate"),
    AiVoiceOption("Achernar", "زن", "Female", "ملایم و آرامش‌بخش", "Soft & Gentle"),
    AiVoiceOption("Charon", "مرد", "Male", "خبری و معتبر", "Informative & Deep"),
    AiVoiceOption("Puck", "مرد", "Male", "پرانرژی و سریع", "Upbeat & Lively"),
    AiVoiceOption("Fenrir", "مرد", "Male", "پرهیجان و سینمایی", "Excitable & Dynamic"),
    AiVoiceOption("Orus", "مرد", "Male", "جدی و محکم", "Firm & Authoritative"),
    AiVoiceOption("Achird", "مرد", "Male", "دوستانه و طبیعی", "Friendly & Casual"),
    AiVoiceOption("Algieba", "مرد", "Male", "روان و متعادل", "Smooth & Balanced"),
    AiVoiceOption("Umbriel", "مرد", "Male", "راحت و محاوره‌ای", "Easy-going"),
    AiVoiceOption("Schedar", "مرد", "Male", "متین و یکنواخت", "Even & Steady")
)

@Keep
@IgnoreExtraProperties
data class UserSettings(
    val userId: String = "",
    val displayName: String = "",
    val email: String = "",
    val uiLanguage: String = UiLanguage.FA.code,
    val themeMode: String = ThemeMode.DARK.name,
    val accentId: String = AccentPalette.CYAN.name,
    val sourceLang: String = "auto",
    val targetLang: String = "fa",
    val engineMode: String = EngineMode.FAST_LIVE.name,
    val voiceName: String = "Sulafat",
    val speakingTone: String = SpeakingTone.NATURAL.name,
    val speechRate: Double = 1.0,
    val voicePitch: Double = 1.0,
    val duckingLevel: Double = 0.75,
    val captureSource: String = CaptureSource.SYSTEM_AUDIO.name,
    val vadSensitivity: Double = 0.55,
    val floatingOverlayEnabled: Boolean = true,
    val overlayOpacity: Double = 0.88,
    val captionFontScale: Double = 1.0,
    val createdAt: Timestamp? = null,
    val updatedAt: Timestamp? = null
) {
    fun resolvedUiLanguage(): UiLanguage = UiLanguage.fromCode(uiLanguage)
    fun resolvedThemeMode(): ThemeMode = ThemeMode.fromRaw(themeMode)
    fun resolvedAccent(): AccentPalette = AccentPalette.fromRaw(accentId)
    fun resolvedEngineMode(): EngineMode = EngineMode.fromRaw(engineMode)
    fun resolvedSpeakingTone(): SpeakingTone = SpeakingTone.fromRaw(speakingTone)
    fun resolvedCaptureSource(): CaptureSource = CaptureSource.fromRaw(captureSource)

    fun toCreateMap(uid: String): Map<String, Any> = mapOf(
        "userId" to uid,
        "displayName" to displayName.take(100),
        "email" to email.take(200),
        "uiLanguage" to uiLanguage,
        "themeMode" to themeMode,
        "accentId" to accentId,
        "sourceLang" to sourceLang.take(16),
        "targetLang" to targetLang.take(16),
        "engineMode" to engineMode,
        "voiceName" to voiceName.take(40),
        "speakingTone" to speakingTone,
        "speechRate" to speechRate.coerceIn(0.6, 1.8),
        "voicePitch" to voicePitch.coerceIn(0.75, 1.35),
        "duckingLevel" to duckingLevel.coerceIn(0.0, 1.0),
        "captureSource" to captureSource,
        "vadSensitivity" to vadSensitivity.coerceIn(0.1, 1.0),
        "floatingOverlayEnabled" to floatingOverlayEnabled,
        "overlayOpacity" to overlayOpacity.coerceIn(0.3, 1.0),
        "captionFontScale" to captionFontScale.coerceIn(0.8, 1.5),
        "createdAt" to FieldValue.serverTimestamp(),
        "updatedAt" to FieldValue.serverTimestamp()
    )
}

@Keep
@IgnoreExtraProperties
data class DubbingPreset(
    @DocumentId val id: String = "",
    val userId: String = "",
    val name: String = "",
    val sourceLang: String = "auto",
    val targetLang: String = "fa",
    val engineMode: String = EngineMode.FAST_LIVE.name,
    val voiceName: String = "Sulafat",
    val speakingTone: String = SpeakingTone.NATURAL.name,
    val speechRate: Double = 1.0,
    val voicePitch: Double = 1.0,
    val duckingLevel: Double = 0.75,
    val createdAt: Timestamp? = null,
    val updatedAt: Timestamp? = null
) {
    fun toCreateMap(uid: String): Map<String, Any> = mapOf(
        "userId" to uid,
        "name" to name.trim().take(60),
        "sourceLang" to sourceLang.take(16),
        "targetLang" to targetLang.take(16),
        "engineMode" to engineMode,
        "voiceName" to voiceName.take(40),
        "speakingTone" to speakingTone,
        "speechRate" to speechRate.coerceIn(0.6, 1.8),
        "voicePitch" to voicePitch.coerceIn(0.75, 1.35),
        "duckingLevel" to duckingLevel.coerceIn(0.0, 1.0),
        "createdAt" to FieldValue.serverTimestamp(),
        "updatedAt" to FieldValue.serverTimestamp()
    )
}

@Keep
@IgnoreExtraProperties
data class CaptionSegmentData(
    val original: String = "",
    val translated: String = "",
    val latencyMs: Long = 0L,
    val timestampMs: Long = 0L
) {
    fun toMap(): Map<String, Any> = mapOf(
        "original" to original.take(1000),
        "translated" to translated.take(1000),
        "latencyMs" to latencyMs.coerceAtLeast(0L),
        "timestampMs" to timestampMs.coerceAtLeast(0L)
    )
}

@Keep
@IgnoreExtraProperties
data class TranslationSession(
    @DocumentId val id: String = "",
    val userId: String = "",
    val title: String = "",
    val sourceLang: String = "auto",
    val targetLang: String = "fa",
    val engineMode: String = EngineMode.FAST_LIVE.name,
    val durationSeconds: Long = 0L,
    val segmentCount: Long = 0L,
    val previewOriginal: String = "",
    val previewTranslated: String = "",
    val segments: List<CaptionSegmentData> = emptyList(),
    val createdAt: Timestamp? = null,
    val updatedAt: Timestamp? = null
) {
    fun toCreateMap(uid: String): Map<String, Any> {
        val boundedSegments = segments.take(100).map { it.toMap() }
        return mapOf(
            "userId" to uid,
            "title" to title.trim().ifBlank { "Dubbing Session" }.take(120),
            "sourceLang" to sourceLang.take(16),
            "targetLang" to targetLang.take(16),
            "engineMode" to engineMode,
            "durationSeconds" to durationSeconds.coerceIn(0L, 86400L),
            "segmentCount" to segmentCount.coerceIn(0L, 500L),
            "previewOriginal" to previewOriginal.take(500),
            "previewTranslated" to previewTranslated.take(500),
            "segments" to boundedSegments,
            "createdAt" to FieldValue.serverTimestamp(),
            "updatedAt" to FieldValue.serverTimestamp()
        )
    }
}
