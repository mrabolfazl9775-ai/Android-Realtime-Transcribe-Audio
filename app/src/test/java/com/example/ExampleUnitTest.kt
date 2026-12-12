package com.example

import com.example.audio.WavEncoder
import com.example.data.model.AccentPalette
import com.example.data.model.EngineMode
import com.example.data.model.SpeakingTone
import com.example.data.model.ThemeMode
import com.example.data.model.UiLanguage
import com.example.data.model.UserSettings
import com.example.data.model.findLanguageOption
import com.example.service.TunnelStateManager
import com.example.service.TunnelStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ExampleUnitTest {

  @Test
  fun wavEncoder_writesValidRiffHeader() {
    val pcm = ByteArray(320) { 0x10 }
    val wav = WavEncoder.pcm16ToWav(pcm, sampleRate = 16000, channels = 1)
    assertEquals(44 + pcm.size, wav.size)
    assertEquals("RIFF", String(wav, 0, 4))
    assertEquals("WAVE", String(wav, 8, 4))
    assertEquals("fmt ", String(wav, 12, 4))
    assertEquals("data", String(wav, 36, 4))
  }

  @Test
  fun userSettings_clampsBoundsAndResolvesEnums() {
    val settings = UserSettings(
      userId = "u1",
      uiLanguage = "en",
      themeMode = "LIGHT",
      accentId = "VIOLET",
      engineMode = "HIGH_ACCURACY",
      speakingTone = "CINEMATIC",
      speechRate = 5.0,
      voicePitch = 0.1,
      duckingLevel = -1.0
    )
    assertEquals(UiLanguage.EN, settings.resolvedUiLanguage())
    assertEquals(ThemeMode.LIGHT, settings.resolvedThemeMode())
    assertEquals(AccentPalette.VIOLET, settings.resolvedAccent())
    assertEquals(EngineMode.HIGH_ACCURACY, settings.resolvedEngineMode())
    assertEquals(SpeakingTone.CINEMATIC, settings.resolvedSpeakingTone())

    val map = settings.toCreateMap("u1")
    assertEquals(1.8, map["speechRate"])
    assertEquals(0.75, map["voicePitch"])
    assertEquals(0.0, map["duckingLevel"])
    assertTrue(findLanguageOption("fa").nameFa.isNotBlank())
  }

  @Test
  fun tunnelStateManager_disablingSubtitlesPreservesActiveStatus() {
    TunnelStateManager.setStatus(TunnelStatus.ACTIVE)
    val initial = UserSettings(userId = "u1", floatingOverlayEnabled = true)
    TunnelStateManager.updateSettings(initial)

    val toggled = initial.copy(floatingOverlayEnabled = false)
    TunnelStateManager.emitServiceSettingsOverride(toggled)

    assertFalse(TunnelStateManager.activeSettings.value.floatingOverlayEnabled)
    assertEquals(TunnelStatus.ACTIVE, TunnelStateManager.state.value.status)

    TunnelStateManager.setStatus(TunnelStatus.IDLE)
  }
}
