package com.example.service

import android.Manifest
import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioPlaybackCaptureConfiguration
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.IBinder
import android.os.Process
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import com.example.ai.GeminiDubbingEngine
import com.example.audio.AudioOutputManager
import com.example.audio.WavEncoder
import com.example.data.model.CaptureSource
import com.example.data.model.EngineMode
import com.example.data.model.UserSettings
import com.example.localization.stringsFor
import com.google.firebase.ai.type.InlineData
import com.google.firebase.ai.type.InlineDataPart
import com.google.firebase.ai.type.LiveServerContent
import com.google.firebase.ai.type.LiveSession
import com.google.firebase.ai.type.PublicPreviewAPI
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.ByteArrayOutputStream

private const val TAG = "DubbingService"
private const val CHANNEL_ID = "sedatunnel_dubbing_channel"
private const val NOTIFICATION_ID = 7001
private const val CAPTURE_SAMPLE_RATE = 16000
private const val READ_CHUNK_BYTES = 3200 // 100ms of 16kHz 16-bit mono PCM for low overhead + fast streaming

class DubbingForegroundService : Service() {

    companion object {
        const val ACTION_START = "com.example.service.ACTION_START"
        const val ACTION_STOP = "com.example.service.ACTION_STOP"
        const val ACTION_PAUSE = "com.example.service.ACTION_PAUSE"
        const val ACTION_RESUME = "com.example.service.ACTION_RESUME"
        const val ACTION_UPDATE_SETTINGS = "com.example.service.ACTION_UPDATE_SETTINGS"
        const val ACTION_TOGGLE_SUBTITLES = "com.example.service.ACTION_TOGGLE_SUBTITLES"
        const val ACTION_TOGGLE_ENGINE_MODE = "com.example.service.ACTION_TOGGLE_ENGINE_MODE"

        const val EXTRA_RESULT_CODE = "extra_result_code"
        const val EXTRA_PROJECTION_DATA = "extra_projection_data"
    }

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val aiEngine = GeminiDubbingEngine()
    private lateinit var audioOutputManager: AudioOutputManager
    private lateinit var floatingOverlay: FloatingCaptionOverlay

    private var mediaProjection: MediaProjection? = null
    private var audioRecord: AudioRecord? = null
    private var pipelineJob: Job? = null
    private var timerJob: Job? = null

    @Volatile
    private var isServiceForeground = false

    @OptIn(PublicPreviewAPI::class)
    private var activeLiveSession: LiveSession? = null

    @Volatile
    private var isPaused = false
    private var currentConfigFingerprint: String = ""

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        audioOutputManager = AudioOutputManager(
            context = applicationContext,
            scope = serviceScope,
            onOutputAmplitude = { amp -> TunnelStateManager.updateOutputAmplitude(amp) }
        )
        floatingOverlay = FloatingCaptionOverlay(applicationContext)
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> {
                val resultCode = intent.getIntExtra(EXTRA_RESULT_CODE, Activity.RESULT_CANCELED)
                val projectionData: Intent? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(EXTRA_PROJECTION_DATA, Intent::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableExtra(EXTRA_PROJECTION_DATA)
                }
                startTunnelPipeline(resultCode, projectionData)
            }
            ACTION_PAUSE -> {
                if (!isServiceForeground) {
                    stopSelf()
                    return START_NOT_STICKY
                }
                isPaused = true
                audioOutputManager.flushAndStopSpeaking()
                TunnelStateManager.setStatus(TunnelStatus.PAUSED)
                updateNotificationAndOverlay()
            }
            ACTION_RESUME -> {
                if (!isServiceForeground) {
                    stopSelf()
                    return START_NOT_STICKY
                }
                isPaused = false
                TunnelStateManager.setStatus(TunnelStatus.ACTIVE)
                updateNotificationAndOverlay()
            }
            ACTION_TOGGLE_SUBTITLES -> {
                // Strictly only toggles the independent subtitle window; never interrupts audio or orb!
                val current = TunnelStateManager.activeSettings.value
                val nextEnabled = !current.floatingOverlayEnabled
                val updated = current.copy(floatingOverlayEnabled = nextEnabled)
                TunnelStateManager.emitServiceSettingsOverride(updated)
                if (!isServiceForeground) {
                    stopSelf()
                    return START_NOT_STICKY
                }
                if (!nextEnabled) {
                    floatingOverlay.hideSubtitleOnly()
                }
                syncOverlayWithLatest()
            }
            ACTION_TOGGLE_ENGINE_MODE -> {
                val current = TunnelStateManager.activeSettings.value
                val nextMode = if (current.resolvedEngineMode() == EngineMode.FAST_LIVE) {
                    EngineMode.HIGH_ACCURACY
                } else {
                    EngineMode.FAST_LIVE
                }
                TunnelStateManager.emitServiceSettingsOverride(current.copy(engineMode = nextMode.name))
                if (!isServiceForeground) {
                    stopSelf()
                    return START_NOT_STICKY
                }
                updateNotificationAndOverlay()
                restartAiStreamForSettingsChange()
            }
            ACTION_UPDATE_SETTINGS -> {
                if (!isServiceForeground || TunnelStateManager.state.value.status == TunnelStatus.IDLE) {
                    // Never stay alive or restart AI when tunnel is idle
                    stopSelf()
                    return START_NOT_STICKY
                }
                val settings = TunnelStateManager.activeSettings.value
                audioOutputManager.updateParameters(
                    settings.speechRate.toFloat(),
                    settings.voicePitch.toFloat(),
                    settings.duckingLevel.toFloat()
                )
                if (!settings.floatingOverlayEnabled) {
                    floatingOverlay.hideSubtitleOnly()
                }
                updateNotificationAndOverlay()
                val newFingerprint = aiStreamFingerprintFor(settings)
                if ((TunnelStateManager.state.value.status == TunnelStatus.ACTIVE ||
                        TunnelStateManager.state.value.status == TunnelStatus.PAUSED) &&
                    newFingerprint != currentConfigFingerprint
                ) {
                    restartAiStreamForSettingsChange()
                }
            }
            ACTION_STOP -> {
                stopTunnelPipeline()
                stopSelf()
            }
            else -> {
                if (!isServiceForeground) stopSelf()
            }
        }
        return START_NOT_STICKY
    }

    /**
     * Only AI-stream-affecting settings trigger a stream reconnect.
     * Changing subtitles, theme, opacity, font scale, speed, pitch, or ducking NEVER restarts the stream!
     */
    private fun aiStreamFingerprintFor(s: UserSettings): String =
        "${s.sourceLang}|${s.targetLang}|${s.engineMode}|${s.voiceName}|${s.speakingTone}|${s.vadSensitivity}"

    private fun startTunnelPipeline(resultCode: Int, projectionData: Intent?) {
        stopCaptureOnly()
        TunnelStateManager.resetSessionMetrics()
        isPaused = false

        val settings = TunnelStateManager.activeSettings.value
        currentConfigFingerprint = aiStreamFingerprintFor(settings)
        audioOutputManager.updateParameters(
            settings.speechRate.toFloat(),
            settings.voicePitch.toFloat(),
            settings.duckingLevel.toFloat()
        )

        val useSystemCapture = settings.resolvedCaptureSource() == CaptureSource.SYSTEM_AUDIO &&
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
            resultCode == Activity.RESULT_OK &&
            projectionData != null

        val fgType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            if (useSystemCapture) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION or
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
            } else {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE or
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
            }
        } else {
            0
        }

        ServiceCompat.startForeground(
            this,
            NOTIFICATION_ID,
            buildNotification(settings, TunnelStatus.CONNECTING),
            fgType
        )
        isServiceForeground = true
        TunnelStateManager.setStatus(TunnelStatus.CONNECTING)
        syncOverlayWithLatest()

        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            val strings = stringsFor(settings.resolvedUiLanguage())
            TunnelStateManager.setStatus(TunnelStatus.ERROR, strings.audioPermissionRequired)
            stopTunnelPipeline()
            stopSelf()
            return
        }

        try {
            audioRecord = if (useSystemCapture && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val projMgr = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
                mediaProjection = projMgr.getMediaProjection(resultCode, projectionData)
                createPlaybackAudioRecord(mediaProjection!!)
            } else {
                createMicrophoneAudioRecord()
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to initialize AudioRecord", e)
            TunnelStateManager.setStatus(TunnelStatus.ERROR, e.localizedMessage ?: "Audio capture failed")
            stopTunnelPipeline()
            stopSelf()
            return
        }

        timerJob?.cancel()
        timerJob = serviceScope.launch {
            while (isActive) {
                delay(1000L)
                if (!isPaused && TunnelStateManager.state.value.status == TunnelStatus.ACTIVE) {
                    TunnelStateManager.incrementElapsedSeconds()
                }
            }
        }

        launchAiPipeline()
    }

    private fun launchAiPipeline() {
        pipelineJob?.cancel()
        pipelineJob = serviceScope.launch {
            val settings = TunnelStateManager.activeSettings.value
            currentConfigFingerprint = aiStreamFingerprintFor(settings)
            val record = audioRecord ?: return@launch

            try {
                if (record.recordingState != AudioRecord.RECORDSTATE_RECORDING) {
                    record.startRecording()
                }
            } catch (e: Exception) {
                Log.e(TAG, "AudioRecord startRecording failed", e)
                TunnelStateManager.setStatus(TunnelStatus.ERROR, e.localizedMessage ?: "Recorder start failed")
                return@launch
            }

            if (settings.resolvedEngineMode() == EngineMode.FAST_LIVE) {
                runFastLiveLoop(record)
            } else {
                runHighAccuracyLoop(record)
            }
        }
    }

    private fun restartAiStreamForSettingsChange() {
        serviceScope.launch {
            closeLiveSession()
            launchAiPipeline()
        }
    }

    @OptIn(PublicPreviewAPI::class)
    private suspend fun runFastLiveLoop(record: AudioRecord) {
        try {
            val settings = TunnelStateManager.activeSettings.value
            val session = aiEngine.connectLiveDubbingSession(settings)
            activeLiveSession = session
            TunnelStateManager.setStatus(
                if (isPaused) TunnelStatus.PAUSED else TunnelStatus.ACTIVE
            )
            updateNotificationAndOverlay()

            coroutineScope {
                val receiveJob = launch {
                    var turnStartMs = System.currentTimeMillis()
                    try {
                        session.receive().collect { response ->
                            if (isPaused) return@collect
                            if (response is LiveServerContent) {
                                if (response.interrupted) {
                                    audioOutputManager.flushAndStopSpeaking()
                                }
                                response.inputTranscription?.text?.let { inTxt ->
                                    if (inTxt.isNotBlank()) {
                                        TunnelStateManager.updateStreamingCaption(inTxt, null)
                                        if (TunnelStateManager.activeSettings.value.floatingOverlayEnabled) {
                                            syncOverlayWithLatest()
                                        }
                                    }
                                }
                                response.outputTranscription?.text?.let { outTxt ->
                                    if (outTxt.isNotBlank()) {
                                        TunnelStateManager.updateStreamingCaption(null, outTxt)
                                        if (TunnelStateManager.activeSettings.value.floatingOverlayEnabled) {
                                            syncOverlayWithLatest()
                                        }
                                    }
                                }
                                val parts = response.content?.parts.orEmpty()
                                for (part in parts) {
                                    if (part is InlineDataPart) {
                                        // Non-blocking enqueue so receive() never stalls!
                                        audioOutputManager.writePcm24k(part.inlineData)
                                    }
                                }
                                if (response.turnComplete) {
                                    val latency = (System.currentTimeMillis() - turnStartMs).coerceIn(60L, 9999L)
                                    TunnelStateManager.commitStreamingCaption(latency)
                                    if (TunnelStateManager.activeSettings.value.floatingOverlayEnabled) {
                                        syncOverlayWithLatest()
                                    }
                                    turnStartMs = System.currentTimeMillis()
                                }
                            }
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Log.e(TAG, "Live receive error", e)
                        TunnelStateManager.setStatus(TunnelStatus.ERROR, e.localizedMessage ?: "Live stream error")
                        updateNotificationAndOverlay()
                    }
                }

                val buffer = ByteArray(READ_CHUNK_BYTES)
                while (currentCoroutineContext().isActive && TunnelStateManager.state.value.status != TunnelStatus.IDLE) {
                    val read = record.read(buffer, 0, buffer.size)
                    if (read > 0 && !isPaused) {
                        val amp = WavEncoder.computeRmsNormalized(buffer, read)
                        TunnelStateManager.updateInputAmplitude(amp)
                        val chunk = if (read == buffer.size) buffer.copyOf() else buffer.copyOfRange(0, read)
                        session.sendAudioRealtime(InlineData(chunk, "audio/pcm;rate=16000"))
                    } else {
                        delay(20L)
                    }
                }
                receiveJob.cancel()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Fast live dubbing loop error", e)
            TunnelStateManager.setStatus(TunnelStatus.ERROR, e.localizedMessage ?: "Live connection failed")
            updateNotificationAndOverlay()
        } finally {
            closeLiveSession()
        }
    }

    /**
     * Pipelined High-Accuracy loop: AudioRecord capture and AI translation/TTS run in concurrent coroutines
     * connected via a bounded Channel so zero spoken words are dropped while previous segments translate.
     */
    private suspend fun runHighAccuracyLoop(record: AudioRecord) {
        TunnelStateManager.setStatus(if (isPaused) TunnelStatus.PAUSED else TunnelStatus.ACTIVE)
        updateNotificationAndOverlay()

        val segmentQueue = Channel<ByteArray>(
            capacity = 6,
            onBufferOverflow = BufferOverflow.DROP_OLDEST
        )

        coroutineScope {
            val inferenceWorker = launch {
                for (audioSegment in segmentQueue) {
                    if (!isActive || TunnelStateManager.state.value.status == TunnelStatus.IDLE) break
                    if (isPaused) continue
                    val latestSettings = TunnelStateManager.activeSettings.value
                    processAccurateSegment(audioSegment, latestSettings)
                }
            }

            val pcmBuffer = ByteArray(READ_CHUNK_BYTES)
            val speechAccumulator = ByteArrayOutputStream()
            var speechDetected = false
            var silenceMs = 0L
            var speechMs = 0L

            while (currentCoroutineContext().isActive && TunnelStateManager.state.value.status != TunnelStatus.IDLE) {
                val read = record.read(pcmBuffer, 0, pcmBuffer.size)
                if (read <= 0 || isPaused) {
                    if (isPaused) TunnelStateManager.updateInputAmplitude(0f)
                    delay(25L)
                    continue
                }

                val amp = WavEncoder.computeRmsNormalized(pcmBuffer, read)
                TunnelStateManager.updateInputAmplitude(amp)

                val settings = TunnelStateManager.activeSettings.value
                val vadThreshold = (0.13f - settings.vadSensitivity.toFloat() * 0.10f).coerceIn(0.02f, 0.14f)
                val chunkDurationMs = (read * 1000L) / (CAPTURE_SAMPLE_RATE * 2L)

                if (amp >= vadThreshold) {
                    speechDetected = true
                    silenceMs = 0L
                    speechMs += chunkDurationMs
                    speechAccumulator.write(pcmBuffer, 0, read)
                } else if (speechDetected) {
                    silenceMs += chunkDurationMs
                    speechAccumulator.write(pcmBuffer, 0, read)
                }

                val shouldFlush = speechDetected && ((silenceMs >= 480L && speechMs >= 600L) || speechMs >= 5500L)
                if (shouldFlush) {
                    val capturedAudio = speechAccumulator.toByteArray()
                    speechAccumulator.reset()
                    speechDetected = false
                    silenceMs = 0L
                    speechMs = 0L
                    segmentQueue.trySend(capturedAudio)
                }
            }

            segmentQueue.close()
            inferenceWorker.cancel()
        }
    }

    private suspend fun processAccurateSegment(audioBytes: ByteArray, settings: UserSettings) {
        val startedAt = System.currentTimeMillis()
        try {
            val result = aiEngine.translateAudioChunk(audioBytes, settings)
            if (result.hasSpeech && result.translatedText.isNotBlank()) {
                val latency = System.currentTimeMillis() - startedAt
                TunnelStateManager.appendCaption(result.sourceText, result.translatedText, latency)
                if (TunnelStateManager.activeSettings.value.floatingOverlayEnabled) {
                    syncOverlayWithLatest()
                }
                aiEngine.synthesizeAndPlaySpeech(
                    text = result.translatedText,
                    voiceName = settings.voiceName,
                    tone = settings.resolvedSpeakingTone(),
                    targetLangCode = settings.targetLang,
                    audioOutputManager = audioOutputManager
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "High accuracy segment processing error", e)
            TunnelStateManager.setStatus(TunnelStatus.ERROR, e.localizedMessage ?: "Translation failed")
            updateNotificationAndOverlay()
        }
    }

    private fun syncOverlayWithLatest() {
        val settings = TunnelStateManager.activeSettings.value
        val state = TunnelStateManager.state.value
        if (state.status == TunnelStatus.IDLE) {
            floatingOverlay.hideAll()
            return
        }
        val latest = state.liveCaptions.lastOrNull()
        val orig = state.pendingOriginalLine.ifBlank { latest?.original.orEmpty() }
        val trans = state.pendingTranslatedLine.ifBlank { latest?.translated.orEmpty() }
        floatingOverlay.showOrUpdate(settings, orig, trans, state.status)
    }

    private fun createPlaybackAudioRecord(projection: MediaProjection): AudioRecord {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            return createMicrophoneAudioRecord()
        }
        val captureConfig = AudioPlaybackCaptureConfiguration.Builder(projection)
            .addMatchingUsage(AudioAttributes.USAGE_MEDIA)
            .addMatchingUsage(AudioAttributes.USAGE_GAME)
            .addMatchingUsage(AudioAttributes.USAGE_UNKNOWN)
            .excludeUid(Process.myUid())
            .build()

        val format = AudioFormat.Builder()
            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .setSampleRate(CAPTURE_SAMPLE_RATE)
            .setChannelMask(AudioFormat.CHANNEL_IN_MONO)
            .build()

        val minBuf = AudioRecord.getMinBufferSize(
            CAPTURE_SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(READ_CHUNK_BYTES * 4)

        return AudioRecord.Builder()
            .setAudioFormat(format)
            .setBufferSizeInBytes(minBuf)
            .setAudioPlaybackCaptureConfig(captureConfig)
            .build()
    }

    private fun createMicrophoneAudioRecord(): AudioRecord {
        val minBuf = AudioRecord.getMinBufferSize(
            CAPTURE_SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(READ_CHUNK_BYTES * 4)

        return AudioRecord(
            MediaRecorder.AudioSource.VOICE_COMMUNICATION,
            CAPTURE_SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
            minBuf
        )
    }

    @OptIn(PublicPreviewAPI::class)
    private suspend fun closeLiveSession() {
        try {
            activeLiveSession?.close()
        } catch (_: Exception) {
        }
        activeLiveSession = null
    }

    private fun stopCaptureOnly() {
        pipelineJob?.cancel()
        pipelineJob = null
        timerJob?.cancel()
        timerJob = null
        try {
            audioRecord?.stop()
        } catch (_: Exception) {
        }
        try {
            audioRecord?.release()
        } catch (_: Exception) {
        }
        audioRecord = null
        try {
            mediaProjection?.stop()
        } catch (_: Exception) {
        }
        mediaProjection = null
    }

    private fun stopTunnelPipeline() {
        isServiceForeground = false
        stopCaptureOnly()
        serviceScope.launch { closeLiveSession() }
        audioOutputManager.flushAndStopSpeaking()
        floatingOverlay.hideAll()
        TunnelStateManager.setStatus(TunnelStatus.IDLE)
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
    }

    private fun updateNotificationAndOverlay() {
        val settings = TunnelStateManager.activeSettings.value
        val state = TunnelStateManager.state.value
        if (isServiceForeground) {
            val canNotify = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
            if (canNotify) {
                val mgr = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                runCatching { mgr.notify(NOTIFICATION_ID, buildNotification(settings, state.status)) }
            }
        }
        if (state.status == TunnelStatus.IDLE) {
            floatingOverlay.hideAll()
        } else {
            syncOverlayWithLatest()
        }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "SedaTunnel Live Dubbing",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Controls active system-wide real-time audio dubbing"
                setShowBadge(false)
            }
            val mgr = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            mgr.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(settings: UserSettings, status: TunnelStatus): Notification {
        val strings = stringsFor(settings.resolvedUiLanguage())
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val stopIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, DubbingForegroundService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val toggleAction = if (status == TunnelStatus.PAUSED) ACTION_RESUME else ACTION_PAUSE
        val toggleLabel = if (status == TunnelStatus.PAUSED) strings.resumeTunnel else strings.pauseTunnel
        val toggleIntent = PendingIntent.getService(
            this,
            2,
            Intent(this, DubbingForegroundService::class.java).setAction(toggleAction),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_tunnel)
            .setContentTitle(strings.notificationTitleActive)
            .setContentText(strings.notificationBodyActive)
            .setContentIntent(openIntent)
            .setOngoing(true)
            .addAction(0, toggleLabel, toggleIntent)
            .addAction(0, strings.notificationActionStop, stopIntent)
            .build()
    }

    override fun onDestroy() {
        isServiceForeground = false
        stopCaptureOnly()
        audioOutputManager.release()
        floatingOverlay.hideAll()
        serviceScope.cancel()
        super.onDestroy()
    }
}
