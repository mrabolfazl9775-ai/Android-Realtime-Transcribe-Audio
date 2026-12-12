package com.example.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.media.PlaybackParams
import android.os.Build
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicLong

private const val TAG = "AudioOutputManager"
private const val OUTPUT_SAMPLE_RATE = 24000

private data class PcmPacket(
    val bytes: ByteArray,
    val generation: Long
)

class AudioOutputManager(
    context: Context,
    private val scope: CoroutineScope,
    private val onOutputAmplitude: (Float) -> Unit = {}
) {
    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private var audioTrack: AudioTrack? = null

    @Volatile
    private var currentRate: Float = 1.0f

    @Volatile
    private var currentPitch: Float = 1.0f

    @Volatile
    private var duckingLevel: Float = 0.75f

    private var focusReleaseJob: Job? = null

    @Volatile
    private var hasAudioFocus = false
    private val trackLock = Any()
    private val generation = AtomicLong(0L)
    private var lastAmpDispatchMs = 0L

    private val pcmChannel = Channel<PcmPacket>(capacity = Channel.UNLIMITED)
    private val playbackWorker: Job

    private val focusRequest: AudioFocusRequest? by lazy {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ASSISTANCE_ACCESSIBILITY)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
                .setAcceptsDelayedFocusGain(false)
                .setWillPauseWhenDucked(false)
                .build()
        } else {
            null
        }
    }

    init {
        playbackWorker = scope.launch(Dispatchers.IO) {
            try {
                for (packet in pcmChannel) {
                    if (!isActive) break
                    if (packet.generation != generation.get()) continue
                    playPacketBlocking(packet.bytes, packet.generation)
                }
            } catch (_: CancellationException) {
            } catch (e: Exception) {
                Log.e(TAG, "Playback worker exited with error", e)
            }
        }
    }

    fun updateParameters(speechRate: Float, voicePitch: Float, ducking: Float) {
        currentRate = speechRate.coerceIn(0.6f, 1.8f)
        currentPitch = voicePitch.coerceIn(0.75f, 1.35f)
        duckingLevel = ducking.coerceIn(0f, 1f)
        synchronized(trackLock) {
            audioTrack?.let { track ->
                applyPlaybackParams(track)
                applyTrackVolume(track)
            }
        }
        if (duckingLevel < 0.05f && hasAudioFocus) {
            abandonDuckingFocus()
        }
    }

    /**
     * Non-blocking enqueue so network / Gemini Live receive loops never stall waiting on AudioTrack.
     */
    fun writePcm24k(pcmBytes: ByteArray) {
        if (pcmBytes.isEmpty()) return
        pcmChannel.trySend(PcmPacket(pcmBytes, generation.get()))
    }

    private fun playPacketBlocking(pcmBytes: ByteArray, expectedGen: Long) {
        if (expectedGen != generation.get()) return
        ensureDuckingFocus()

        val now = System.currentTimeMillis()
        if (now - lastAmpDispatchMs >= 65L) {
            lastAmpDispatchMs = now
            onOutputAmplitude(WavEncoder.computeRmsNormalized(pcmBytes))
        }

        synchronized(trackLock) {
            if (expectedGen != generation.get()) return
            val track = ensureTrack()
            if (track.playState != AudioTrack.PLAYSTATE_PLAYING) {
                track.play()
            }
            var offset = 0
            while (offset < pcmBytes.size && expectedGen == generation.get()) {
                val written = track.write(
                    pcmBytes,
                    offset,
                    pcmBytes.size - offset,
                    AudioTrack.WRITE_BLOCKING
                )
                if (written <= 0) break
                offset += written
            }
        }
        scheduleFocusRelease()
    }

    fun flushAndStopSpeaking() {
        generation.incrementAndGet()
        while (pcmChannel.tryReceive().isSuccess) {
            // Drain queued audio packets instantaneously
        }
        synchronized(trackLock) {
            audioTrack?.let { track ->
                try {
                    if (track.playState == AudioTrack.PLAYSTATE_PLAYING) {
                        track.pause()
                    }
                    track.flush()
                } catch (e: Exception) {
                    Log.w(TAG, "Error flushing AudioTrack", e)
                }
            }
        }
        onOutputAmplitude(0f)
        abandonDuckingFocus()
    }

    fun release() {
        generation.incrementAndGet()
        pcmChannel.close()
        playbackWorker.cancel()
        focusReleaseJob?.cancel()
        abandonDuckingFocus()
        synchronized(trackLock) {
            audioTrack?.let { track ->
                try {
                    track.stop()
                } catch (_: Exception) {
                }
                try {
                    track.release()
                } catch (_: Exception) {
                }
            }
            audioTrack = null
        }
        onOutputAmplitude(0f)
    }

    private fun ensureTrack(): AudioTrack {
        audioTrack?.let { existing ->
            if (existing.state == AudioTrack.STATE_INITIALIZED) return existing
            existing.release()
        }
        val minBuf = AudioTrack.getMinBufferSize(
            OUTPUT_SAMPLE_RATE,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(OUTPUT_SAMPLE_RATE)

        val attrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ASSISTANCE_ACCESSIBILITY)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
            .build()

        val format = AudioFormat.Builder()
            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .setSampleRate(OUTPUT_SAMPLE_RATE)
            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
            .build()

        val created = AudioTrack.Builder()
            .setAudioAttributes(attrs)
            .setAudioFormat(format)
            .setBufferSizeInBytes(minBuf * 2)
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()

        applyPlaybackParams(created)
        applyTrackVolume(created)
        audioTrack = created
        return created
    }

    private fun applyPlaybackParams(track: AudioTrack) {
        if (kotlin.math.abs(currentRate - 1.0f) < 0.02f && kotlin.math.abs(currentPitch - 1.0f) < 0.02f) {
            return
        }
        try {
            if (track.state == AudioTrack.STATE_INITIALIZED) {
                val params = PlaybackParams()
                    .setSpeed(currentRate)
                    .setPitch(currentPitch)
                track.playbackParams = params
            }
        } catch (e: Exception) {
            Log.w(TAG, "PlaybackParams unsupported for rate=$currentRate pitch=$currentPitch", e)
        }
    }

    private fun applyTrackVolume(track: AudioTrack) {
        try {
            val gain = (0.75f + 0.25f * duckingLevel).coerceIn(0.6f, 1.0f)
            track.setVolume(gain)
        } catch (_: Exception) {
        }
    }

    private fun ensureDuckingFocus() {
        focusReleaseJob?.cancel()
        if (duckingLevel < 0.08f) {
            if (hasAudioFocus) abandonDuckingFocus()
            return
        }
        if (hasAudioFocus) return
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                focusRequest?.let { req ->
                    val res = audioManager.requestAudioFocus(req)
                    hasAudioFocus = res == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
                }
            } else {
                @Suppress("DEPRECATION")
                val res = audioManager.requestAudioFocus(
                    null,
                    AudioManager.STREAM_MUSIC,
                    AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK
                )
                hasAudioFocus = res == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
            }
        } catch (e: Exception) {
            Log.w(TAG, "Unable to request ducking audio focus", e)
        }
    }

    private fun scheduleFocusRelease() {
        focusReleaseJob?.cancel()
        focusReleaseJob = scope.launch(Dispatchers.Default) {
            delay(650L)
            onOutputAmplitude(0f)
            abandonDuckingFocus()
        }
    }

    private fun abandonDuckingFocus() {
        if (!hasAudioFocus) return
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                focusRequest?.let { audioManager.abandonAudioFocusRequest(it) }
            } else {
                @Suppress("DEPRECATION")
                audioManager.abandonAudioFocus(null)
            }
        } catch (_: Exception) {
        }
        hasAudioFocus = false
    }
}
