package com.example.engine

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.ToneGenerator
import android.os.SystemClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.sqrt

data class AudioMeterState(
    val isListening: Boolean = false,
    val isArmed: Boolean = false,
    val peakNormalized: Float = 0f,
    val rmsNormalized: Float = 0f,
    val decibels: Float = -60f,
    val ambientFloor: Float = 0.05f,
    val lastTriggerElapsedNs: Long = 0L,
    val error: String? = null
)

class AudioGunDetector {
    companion object {
        private const val SAMPLE_RATE = 44100
        private const val READ_SAMPLES = 256
    }

    private val _meterState = MutableStateFlow(AudioMeterState())
    val meterState: StateFlow<AudioMeterState> = _meterState.asStateFlow()

    private var listenJob: Job? = null
    private var thresholdNormalized = 0.45f
    private var armed = false
    private var onTriggerCallback: ((Long) -> Unit)? = null

    fun updateThreshold(threshold: Float) {
        thresholdNormalized = threshold.coerceIn(0.10f, 0.95f)
    }

    @SuppressLint("MissingPermission")
    fun startListening(
        scope: CoroutineScope,
        armImmediately: Boolean = true,
        onGunDetected: (elapsedRealtimeNanos: Long) -> Unit
    ) {
        stopListening()
        onTriggerCallback = onGunDetected
        armed = armImmediately

        listenJob = scope.launch(Dispatchers.IO) {
            val minBuf = AudioRecord.getMinBufferSize(
                SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            ).coerceAtLeast(READ_SAMPLES * 4)

            val record = try {
                AudioRecord(
                    MediaRecorder.AudioSource.MIC,
                    SAMPLE_RATE,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    minBuf
                )
            } catch (e: Exception) {
                _meterState.value = AudioMeterState(error = e.message ?: "Mic unavailable")
                return@launch
            }

            if (record.state != AudioRecord.STATE_INITIALIZED) {
                runCatching { record.release() }
                _meterState.value = AudioMeterState(error = "AudioRecord failed to initialize")
                return@launch
            }

            val buffer = ShortArray(READ_SAMPLES)
            var ambientFloor = 0.03f
            var lastUiPushMs = 0L

            try {
                record.startRecording()
                _meterState.value = _meterState.value.copy(
                    isListening = true,
                    isArmed = armed,
                    error = null
                )

                while (isActive) {
                    val read = record.read(buffer, 0, buffer.size)
                    if (read <= 0) continue

                    var maxAbs = 0
                    var sumSq = 0.0
                    for (i in 0 until read) {
                        val s = buffer[i].toInt()
                        val a = abs(s)
                        if (a > maxAbs) maxAbs = a
                        sumSq += s.toDouble() * s.toDouble()
                    }

                    val peakNorm = (maxAbs / 32767f).coerceIn(0f, 1f)
                    val rmsNorm = (sqrt(sumSq / read) / 32767.0).toFloat().coerceIn(0f, 1f)
                    val db = if (rmsNorm > 1e-4f) (20f * log10(rmsNorm)).coerceIn(-60f, 0f) else -60f

                    // Detect sharp acoustic impulse (starting pistol, clap, whistle spike)
                    val impulseTriggered = armed &&
                        peakNorm >= thresholdNormalized &&
                        peakNorm > (ambientFloor * 1.85f + 0.08f)

                    if (impulseTriggered) {
                        val triggerNs = SystemClock.elapsedRealtimeNanos()
                        armed = false
                        _meterState.value = _meterState.value.copy(
                            isArmed = false,
                            peakNormalized = peakNorm,
                            rmsNormalized = rmsNorm,
                            decibels = db,
                            ambientFloor = ambientFloor,
                            lastTriggerElapsedNs = triggerNs
                        )
                        onTriggerCallback?.invoke(triggerNs)
                    } else {
                        ambientFloor = ambientFloor * 0.94f + rmsNorm * 0.06f
                        val nowMs = SystemClock.uptimeMillis()
                        if (nowMs - lastUiPushMs >= 33L) {
                            lastUiPushMs = nowMs
                            _meterState.value = _meterState.value.copy(
                                isListening = true,
                                isArmed = armed,
                                peakNormalized = peakNorm,
                                rmsNormalized = rmsNorm,
                                decibels = db,
                                ambientFloor = ambientFloor
                            )
                        }
                    }
                }
            } catch (e: Exception) {
                _meterState.value = AudioMeterState(error = e.message ?: "Audio capture error")
            } finally {
                runCatching { record.stop() }
                runCatching { record.release() }
                _meterState.value = _meterState.value.copy(isListening = false, isArmed = false)
            }
        }
    }

    fun reArm() {
        armed = true
        _meterState.value = _meterState.value.copy(isArmed = true)
    }

    fun disarm() {
        armed = false
        _meterState.value = _meterState.value.copy(isArmed = false)
    }

    fun stopListening() {
        armed = false
        listenJob?.cancel()
        listenJob = null
        _meterState.value = _meterState.value.copy(isListening = false, isArmed = false)
    }
}

object CountdownBeepPlayer {
    fun playTick(isStartTone: Boolean) {
        runCatching {
            val tone = ToneGenerator(AudioManager.STREAM_MUSIC, 85)
            val type = if (isStartTone) ToneGenerator.TONE_PROP_BEEP2 else ToneGenerator.TONE_PROP_BEEP
            val dur = if (isStartTone) 280 else 110
            tone.startTone(type, dur)
            android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
                runCatching { tone.release() }
            }, (dur + 80).toLong())
        }
    }
}
