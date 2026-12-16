package com.example.engine

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.media.ToneGenerator
import android.os.Handler
import android.os.Looper
import com.example.data.model.StarterSoundType
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin
import kotlin.math.tanh

/**
 * Pure-Kotlin PCM waveform generator for realistic start-line starter gun,
 * electronic track horn, sports whistle, and Marks/Set cadence tones.
 */
object StarterGunSynth {
    const val SAMPLE_RATE = 44100

    fun generateStarterGunPcm(type: StarterSoundType): ShortArray = when (type) {
        StarterSoundType.PISTOL_CRACK -> generatePistolCrack()
        StarterSoundType.ELECTRONIC_HORN -> generateElectronicHorn()
        StarterSoundType.WHISTLE -> generateRaceWhistle()
    }

    fun generatePrepBeepPcm(isSetTone: Boolean): ShortArray {
        val durationSec = if (isSetTone) 0.22 else 0.17
        val freqHz = if (isSetTone) 1140.0 else 740.0
        val count = (SAMPLE_RATE * durationSec).toInt()
        val out = ShortArray(count)
        val fadeSamples = (SAMPLE_RATE * 0.008).toInt().coerceAtLeast(1)

        for (i in 0 until count) {
            val t = i.toDouble() / SAMPLE_RATE
            val fadeIn = if (i < fadeSamples) i.toDouble() / fadeSamples else 1.0
            val fadeOut = if (i > count - fadeSamples) (count - i).toDouble() / fadeSamples else 1.0
            val env = (fadeIn * fadeOut).coerceIn(0.0, 1.0)
            val tone = sin(2.0 * PI * freqHz * t) + 0.18 * sin(2.0 * PI * (freqHz * 2.0) * t)
            out[i] = (tone * env * 0.68 * Short.MAX_VALUE).toInt()
                .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                .toShort()
        }
        return out
    }

    private fun generatePistolCrack(): ShortArray {
        val durationSec = 0.46
        val count = (SAMPLE_RATE * durationSec).toInt()
        val out = ShortArray(count)
        // Deterministic LCG noise so pistol crack is consistent and repeatable
        var seed = 0x5A17C0DEL
        val rawNoise = DoubleArray(count)
        for (i in 0 until count) {
            seed = seed * 6364136223846793005L + 1442695040888963407L
            val u = ((seed ushr 33).toLong().toDouble() / 2147483647.0) * 2.0 - 1.0
            rawNoise[i] = u
        }

        val echoOffsetSamples = (SAMPLE_RATE * 0.055).toInt()
        for (i in 0 until count) {
            val t = i.toDouble() / SAMPLE_RATE
            // 1.5 ms crisp impulse transient + warm low-mid body punch
            val attack = (i / (SAMPLE_RATE * 0.0012)).coerceIn(0.0, 1.0)
            val bodyFreq = 195.0 * exp(-t * 28.0) + 62.0
            val bodyPunch = sin(2.0 * PI * bodyFreq * t) * exp(-t * 22.0) * 0.85

            // Sharp high-energy crack noise + metallic primer snap
            val crackEnv = exp(-t * 15.5)
            val snap = sin(2.0 * PI * 1820.0 * t) * exp(-t * 52.0) * 0.45
            val noiseCrack = rawNoise[i] * crackEnv * 1.15

            // Subtle stadium slapback tail
            val echo = if (i >= echoOffsetSamples) {
                rawNoise[i - echoOffsetSamples] * exp(-(t - 0.055) * 11.0) * 0.24
            } else {
                0.0
            }

            val mixed = (bodyPunch + noiseCrack + snap + echo) * attack
            val saturated = tanh(mixed * 1.85)
            out[i] = (saturated * 0.96 * Short.MAX_VALUE).toInt()
                .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                .toShort()
        }
        return out
    }

    private fun generateElectronicHorn(): ShortArray {
        val durationSec = 0.40
        val count = (SAMPLE_RATE * durationSec).toInt()
        val out = ShortArray(count)
        for (i in 0 until count) {
            val t = i.toDouble() / SAMPLE_RATE
            val attack = (i / (SAMPLE_RATE * 0.003)).coerceIn(0.0, 1.0)
            val release = if (t > 0.28) exp(-(t - 0.28) * 24.0) else 1.0
            val env = attack * release

            val f1 = 784.0
            val f2 = 1175.0
            val horn = 0.60 * sin(2.0 * PI * f1 * t) +
                0.45 * sin(2.0 * PI * f2 * t) +
                0.22 * sin(2.0 * PI * (f1 * 3.0) * t)
            val saturated = tanh(horn * 1.35) * env
            out[i] = (saturated * 0.92 * Short.MAX_VALUE).toInt()
                .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                .toShort()
        }
        return out
    }

    private fun generateRaceWhistle(): ShortArray {
        val durationSec = 0.36
        val count = (SAMPLE_RATE * durationSec).toInt()
        val out = ShortArray(count)
        for (i in 0 until count) {
            val t = i.toDouble() / SAMPLE_RATE
            val attack = (i / (SAMPLE_RATE * 0.006)).coerceIn(0.0, 1.0)
            val release = if (t > 0.26) exp(-(t - 0.26) * 26.0) else 1.0
            val trill = 0.72 + 0.28 * sin(2.0 * PI * 38.0 * t)
            val env = attack * release * trill

            val tone = 0.65 * sin(2.0 * PI * 2780.0 * t) +
                0.40 * sin(2.0 * PI * 3040.0 * t)
            out[i] = (tone * env * 0.85 * Short.MAX_VALUE).toInt()
                .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                .toShort()
        }
        return out
    }
}

/**
 * Pre-buffered low-latency loudspeaker starter gun player using AudioTrack.MODE_STATIC
 * over USAGE_MEDIA so audio routes cleanly through the phone speaker, wired jack, or Bluetooth PA speaker.
 */
class StarterGunSpeaker {
    private val lock = Any()
    private val tracks = mutableMapOf<String, AudioTrack>()
    private val mainHandler = Handler(Looper.getMainLooper())

    fun prewarm(soundType: StarterSoundType) {
        runCatching {
            synchronized(lock) {
                getOrCreateTrack("gun_${soundType.name}") {
                    StarterGunSynth.generateStarterGunPcm(soundType)
                }
                getOrCreateTrack("prep_marks") {
                    StarterGunSynth.generatePrepBeepPcm(isSetTone = false)
                }
                getOrCreateTrack("prep_set") {
                    StarterGunSynth.generatePrepBeepPcm(isSetTone = true)
                }
            }
        }
    }

    fun playStarterGun(soundType: StarterSoundType, volume: Float = 1.0f) {
        val key = "gun_${soundType.name}"
        val played = playStaticTrack(key, volume) {
            StarterGunSynth.generateStarterGunPcm(soundType)
        }
        if (!played) {
            playFallbackTone(isStartTone = true, volume = volume)
        }
    }

    fun playPrepBeep(isSetTone: Boolean, volume: Float = 1.0f) {
        val key = if (isSetTone) "prep_set" else "prep_marks"
        val played = playStaticTrack(key, volume) {
            StarterGunSynth.generatePrepBeepPcm(isSetTone)
        }
        if (!played) {
            playFallbackTone(isStartTone = isSetTone, volume = volume)
        }
    }

    private fun getOrCreateTrack(key: String, pcmProvider: () -> ShortArray): AudioTrack {
        return tracks.getOrPut(key) {
            val pcm = pcmProvider()
            val bufferBytes = pcm.size * 2
            val attrs = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()
            val format = AudioFormat.Builder()
                .setSampleRate(StarterGunSynth.SAMPLE_RATE)
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                .build()
            val audioTrack = AudioTrack.Builder()
                .setAudioAttributes(attrs)
                .setAudioFormat(format)
                .setBufferSizeInBytes(bufferBytes)
                .setTransferMode(AudioTrack.MODE_STATIC)
                .build()
            if (audioTrack.state != AudioTrack.STATE_INITIALIZED) {
                audioTrack.release()
                error("AudioTrack failed to initialize")
            }
            audioTrack.write(pcm, 0, pcm.size)
            audioTrack
        }
    }

    private fun playStaticTrack(
        key: String,
        volume: Float,
        pcmProvider: () -> ShortArray
    ): Boolean {
        val clampedVol = volume.coerceIn(0.05f, 1.0f)
        return runCatching {
            synchronized(lock) {
                var track = getOrCreateTrack(key, pcmProvider)

                if (track.playState != AudioTrack.PLAYSTATE_STOPPED) {
                    runCatching { track.stop() }
                }
                val reloadRes = track.reloadStaticData()
                val headRes = track.setPlaybackHeadPosition(0)
                if (reloadRes != AudioTrack.SUCCESS || headRes != AudioTrack.SUCCESS) {
                    runCatching { track.release() }
                    tracks.remove(key)
                    track = getOrCreateTrack(key, pcmProvider)
                }
                track.setVolume(clampedVol)
                track.play()
                true
            }
        }.getOrElse { false }
    }

    private fun playFallbackTone(isStartTone: Boolean, volume: Float) {
        runCatching {
            val pct = (volume.coerceIn(0.1f, 1.0f) * 100).toInt()
            val tone = ToneGenerator(AudioManager.STREAM_MUSIC, pct)
            val type = if (isStartTone) ToneGenerator.TONE_PROP_BEEP2 else ToneGenerator.TONE_PROP_BEEP
            val dur = if (isStartTone) 300 else 150
            tone.startTone(type, dur)
            mainHandler.postDelayed({ runCatching { tone.release() } }, (dur + 80).toLong())
        }
    }

    fun release() {
        synchronized(lock) {
            tracks.values.forEach { track ->
                runCatching {
                    track.stop()
                    track.release()
                }
            }
            tracks.clear()
        }
    }
}
