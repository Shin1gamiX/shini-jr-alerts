package com.shin1gamix.shinijralerts

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.os.Build
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import kotlin.math.PI
import kotlin.math.sin

/** A repeating two-tone alarm. The phone retains control of alarm volume and DND. */
internal class AlarmOutput(context: Context, onFocusLost: () -> Unit) : AutoCloseable {
    private val audio = requireNotNull(context.getSystemService(AudioManager::class.java))
    private val attributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_ALARM)
        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
        .build()
    private val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
        .setAudioAttributes(attributes)
        .setOnAudioFocusChangeListener { change ->
            if (change == AudioManager.AUDIOFOCUS_LOSS || change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) {
                onFocusLost()
            }
        }
        .build()

    private val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        context.getSystemService(VibratorManager::class.java)?.defaultVibrator
    } else {
        context.getSystemService(Vibrator::class.java)
    }
    private var track: AudioTrack? = null
    private var hasFocus = false
    private var vibrating = false

    fun start(): Boolean {
        hasFocus = audio.requestAudioFocus(focus) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        if (!hasFocus) return false
        val samples = tone()
        val player = AudioTrack.Builder()
            .setAudioAttributes(attributes)
            .setAudioFormat(AudioFormat.Builder()
                .setSampleRate(SAMPLE_RATE)
                .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .build())
            .setBufferSizeInBytes(samples.size * Short.SIZE_BYTES)
            .setTransferMode(AudioTrack.MODE_STATIC)
            .build()
        track = player
        if (player.write(samples, 0, samples.size) != samples.size) return false
        if (player.setLoopPoints(0, samples.size, CYCLES - 1) != AudioTrack.SUCCESS) return false
        player.play()
        startVibration()
        return true
    }

    private fun startVibration() {
        val device = vibrator ?: return
        try {
            if (!device.hasVibrator()) return
            val beat = longArrayOf(330, 140, 330, CYCLE_MS - 800L)
            val times = LongArray(beat.size * CYCLES) { beat[it % beat.size] }
            val amplitudes = IntArray(times.size) { if (it % 2 == 0) 255 else 0 }
            val effect = VibrationEffect.createWaveform(times, amplitudes, -1)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                device.vibrate(effect, VibrationAttributes.createForUsage(VibrationAttributes.USAGE_ALARM))
            } else {
                // API 26–32 only. Remove this overload when minSdk reaches 33.
                @Suppress("DEPRECATION")
                device.vibrate(effect, attributes)
            }
            vibrating = true
        } catch (_: SecurityException) {
            // A disabled haptic device must not interrupt working alarm audio.
        }
    }

    override fun close() {
        track?.release()
        track = null
        if (hasFocus) audio.abandonAudioFocusRequest(focus)
        if (vibrating) {
            try {
                vibrator?.cancel()
            } catch (_: SecurityException) {
                // The device may have revoked access. The pattern is finite.
            }
        }
        vibrating = false
        hasFocus = false
    }

    companion object {
        const val DURATION_MS = 60_000L
        private const val SAMPLE_RATE = 24_000
        private const val CYCLE_MS = 1_500
        private val CYCLES = (DURATION_MS / CYCLE_MS).toInt()

        // Two pairs of rising notes with short fades to avoid clicks at the edges.
        private fun tone(): ShortArray = ShortArray(SAMPLE_RATE * CYCLE_MS / 1000) { frame ->
            val t = frame.toDouble() / SAMPLE_RATE
            val note = (t / 0.235).toInt()
            val local = t - note * 0.235
            val gain = minOf(1.0, local / 0.012, (0.19 - local) / 0.025).coerceAtLeast(0.0)
            val hz = if (note % 2 == 0) 740.0 else 988.0
            if (note < 4) (19_000 * gain * sin(2 * PI * hz * local)).toInt().toShort() else 0
        }
    }
}
