package com.example.ui.capture

import android.graphics.Bitmap
import android.graphics.SurfaceTexture
import android.os.SystemClock
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.CaptureRepository
import com.example.data.local.SettingsRepository
import com.example.data.local.TimingPreferences
import com.example.data.model.CameraCapabilityInfo
import com.example.data.model.FpsTarget
import com.example.data.model.TriggerMode
import com.example.engine.AudioGunDetector
import com.example.engine.AudioMeterState
import com.example.engine.CountdownBeepPlayer
import com.example.engine.LiveCaptureStats
import com.example.engine.SlitScanCameraEngine
import com.example.sync.MultiDeviceSyncManager
import com.example.sync.SyncConnectionState
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class CaptureUiState(
    val preferences: TimingPreferences = TimingPreferences(),
    val cameraCapabilities: CameraCapabilityInfo = CameraCapabilityInfo(),
    val liveStats: LiveCaptureStats = LiveCaptureStats(),
    val audioMeter: AudioMeterState = AudioMeterState(),
    val syncState: SyncConnectionState = SyncConnectionState(),
    val countdownRemainingSec: Int? = null,
    val isAudioArmed: Boolean = false,
    val isSaving: Boolean = false,
    val eventTitleDraft: String = "Sprint Heat",
    val statusBanner: String? = null,
    val navigateToCaptureId: Long? = null
)

class CaptureViewModel(
    private val captureRepository: CaptureRepository,
    private val settingsRepository: SettingsRepository,
    private val cameraEngine: SlitScanCameraEngine,
    private val audioGunDetector: AudioGunDetector,
    private val syncManager: MultiDeviceSyncManager
) : ViewModel() {

    private val countdownSec = MutableStateFlow<Int?>(null)
    private val isSaving = MutableStateFlow(false)
    private val statusBanner = MutableStateFlow<String?>(null)
    private val eventTitleDraft = MutableStateFlow("Sprint Heat")
    private val navigateToCaptureId = MutableStateFlow<Long?>(null)

    private var countdownJob: Job? = null
    private var audioPermissionGranted = false
    private var cameraPermissionGranted = false

    val liveStripPreview: StateFlow<Bitmap?> = cameraEngine.liveStripPreview

    private val localTransientState = combine(
        countdownSec,
        isSaving,
        statusBanner,
        eventTitleDraft,
        navigateToCaptureId
    ) { cd, saving, banner, title, navId ->
        Triple(cd, saving, Triple(banner, title, navId))
    }

    val uiState: StateFlow<CaptureUiState> = combine(
        settingsRepository.preferences,
        cameraEngine.capabilities,
        cameraEngine.stats,
        audioGunDetector.meterState,
        syncManager.state,
        localTransientState
    ) { values ->
        val prefs = values[0] as TimingPreferences
        val caps = values[1] as CameraCapabilityInfo
        val stats = values[2] as LiveCaptureStats
        val audio = values[3] as AudioMeterState
        val sync = values[4] as SyncConnectionState
        @Suppress("UNCHECKED_CAST")
        val transient = values[5] as Triple<Int?, Boolean, Triple<String?, String, Long?>>

        CaptureUiState(
            preferences = prefs,
            cameraCapabilities = caps,
            liveStats = stats,
            audioMeter = audio,
            syncState = sync,
            countdownRemainingSec = transient.first,
            isAudioArmed = audio.isArmed,
            isSaving = transient.second,
            statusBanner = transient.third.first,
            eventTitleDraft = transient.third.second,
            navigateToCaptureId = transient.third.third
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = CaptureUiState()
    )

    init {
        cameraEngine.probeCapabilities()

        // Observe remote triggers from Start-Line phone
        viewModelScope.launch {
            syncManager.incomingTriggers.collect { event ->
                val state = uiState.value
                if (!state.liveStats.isRecording) {
                    cameraEngine.startRecording(t0ElapsedRealtimeNanos = event.t0LocalElapsedRealtimeNs)
                    statusBanner.value = "Remote start triggered (${event.sourceLabel})"
                } else {
                    cameraEngine.markT0Now(event.t0LocalElapsedRealtimeNs)
                    statusBanner.value = "Synced T0 marked (${event.sourceLabel})"
                }
            }
        }
    }

    fun onPermissionsUpdated(cameraGranted: Boolean, audioGranted: Boolean) {
        cameraPermissionGranted = cameraGranted
        audioPermissionGranted = audioGranted
        if (audioGranted && uiState.value.preferences.triggerMode == TriggerMode.AUDIO_GUN) {
            ensureAudioMonitorStarted(arm = false)
        }
    }

    fun onSurfaceTextureAvailable(surfaceTexture: SurfaceTexture, displayRotationDeg: Int) {
        if (!cameraPermissionGranted) return
        cameraEngine.setDisplayRotation(displayRotationDeg)
        cameraEngine.setSlitWidthPx(uiState.value.preferences.slitWidthPx)
        cameraEngine.startCamera(surfaceTexture, uiState.value.preferences.preferredFps)
    }

    fun updateDisplayRotation(displayRotationDeg: Int) {
        cameraEngine.setDisplayRotation(displayRotationDeg)
    }

    fun selectFps(fps: FpsTarget) {
        viewModelScope.launch {
            settingsRepository.setPreferredFps(fps)
            cameraEngine.switchFps(fps)
        }
    }

    fun selectSlitWidth(widthPx: Int) {
        viewModelScope.launch {
            settingsRepository.setSlitWidthPx(widthPx)
            cameraEngine.setSlitWidthPx(widthPx)
        }
    }

    fun selectTriggerMode(mode: TriggerMode) {
        cancelCountdown()
        viewModelScope.launch {
            settingsRepository.setTriggerMode(mode)
        }
        if (mode == TriggerMode.AUDIO_GUN && audioPermissionGranted) {
            ensureAudioMonitorStarted(arm = false)
        } else {
            audioGunDetector.stopListening()
        }
    }

    fun setCountdownDelaySec(sec: Int) {
        viewModelScope.launch {
            settingsRepository.setCountdownDelaySec(sec)
        }
    }

    fun setAudioThreshold(threshold: Float) {
        audioGunDetector.updateThreshold(threshold)
        viewModelScope.launch {
            settingsRepository.setAudioThreshold(threshold)
        }
    }

    fun setEventTitleDraft(title: String) {
        eventTitleDraft.value = title
    }

    private fun ensureAudioMonitorStarted(arm: Boolean) {
        audioGunDetector.updateThreshold(uiState.value.preferences.audioThreshold)
        audioGunDetector.startListening(
            scope = viewModelScope,
            armImmediately = arm
        ) { triggerNs ->
            viewModelScope.launch {
                if (!cameraEngine.stats.value.isRecording) {
                    cameraEngine.startRecording(t0ElapsedRealtimeNanos = triggerNs)
                    statusBanner.value = "Gun/Clap detected — Recording started!"
                } else {
                    cameraEngine.markT0Now(triggerNs)
                    statusBanner.value = "Gun/Clap detected — T0 marked!"
                }
            }
        }
    }

    fun onPrimaryActionPressed() {
        val state = uiState.value
        if (state.liveStats.isRecording) {
            stopAndSaveCapture()
            return
        }
        if (state.countdownRemainingSec != null) {
            cancelCountdown()
            return
        }

        when (state.preferences.triggerMode) {
            TriggerMode.MANUAL -> {
                cameraEngine.startRecording(t0ElapsedRealtimeNanos = SystemClock.elapsedRealtimeNanos())
                statusBanner.value = "Capturing slit-scan strip..."
            }
            TriggerMode.COUNTDOWN -> {
                startCountdown(state.preferences.countdownDelaySec)
            }
            TriggerMode.AUDIO_GUN -> {
                if (!audioPermissionGranted) {
                    statusBanner.value = "Grant Microphone permission to arm Audio Gun"
                    return
                }
                if (audioGunDetector.meterState.value.isArmed) {
                    audioGunDetector.disarm()
                    statusBanner.value = "Audio Gun disarmed"
                } else {
                    if (!audioGunDetector.meterState.value.isListening) {
                        ensureAudioMonitorStarted(arm = true)
                    } else {
                        audioGunDetector.reArm()
                    }
                    statusBanner.value = "Armed: Listening for starting gun, clap, or whistle"
                }
            }
            TriggerMode.REMOTE_SYNC -> {
                if (state.syncState.connectedPeerName == null) {
                    statusBanner.value = "Connect a Start-Line phone in Sync Hub, or tap Mark Start"
                } else {
                    statusBanner.value = "Armed for Remote Start from ${state.syncState.connectedPeerName}"
                }
                // Start rolling buffer immediately so zero frames are lost when remote start arrives
                cameraEngine.startRecording(t0ElapsedRealtimeNanos = SystemClock.elapsedRealtimeNanos())
            }
        }
    }

    fun markT0Manual() {
        cameraEngine.markT0Now(SystemClock.elapsedRealtimeNanos())
        statusBanner.value = "T0 clock zeroed"
    }

    private fun startCountdown(seconds: Int) {
        countdownJob?.cancel()
        countdownJob = viewModelScope.launch {
            for (sec in seconds downTo 1) {
                countdownSec.value = sec
                CountdownBeepPlayer.playTick(isStartTone = false)
                delay(1000L)
            }
            countdownSec.value = null
            CountdownBeepPlayer.playTick(isStartTone = true)
            cameraEngine.startRecording(t0ElapsedRealtimeNanos = SystemClock.elapsedRealtimeNanos())
            statusBanner.value = "GO! Recording slit-scan strip..."
        }
    }

    private fun cancelCountdown() {
        countdownJob?.cancel()
        countdownJob = null
        countdownSec.value = null
    }

    fun stopAndSaveCapture() {
        if (isSaving.value) return
        viewModelScope.launch {
            isSaving.value = true
            audioGunDetector.disarm()
            val result = cameraEngine.stopRecordingAndAssemble()
            if (result == null) {
                statusBanner.value = "No frames captured yet"
                isSaving.value = false
                return@launch
            }
            val prefs = uiState.value.preferences
            val title = eventTitleDraft.value.trim().ifBlank { "Photo Finish" }
            val newId = captureRepository.saveNewCapture(
                bitmap = result.bitmap,
                eventName = title,
                targetFps = prefs.preferredFps.fps,
                actualFps = result.actualFps,
                triggerMode = prefs.triggerMode.shortLabel,
                countdownDelaySec = prefs.countdownDelaySec,
                columnTimesMs = result.columnTimesMs,
                slitWidthPx = result.slitWidthPx
            )
            isSaving.value = false
            statusBanner.value = "Saved ${result.columnTimesMs.size} columns"
            navigateToCaptureId.value = newId
        }
    }

    fun clearStatusBanner() {
        statusBanner.value = null
    }

    fun consumeNavigation() {
        navigateToCaptureId.value = null
    }

    override fun onCleared() {
        cancelCountdown()
        audioGunDetector.stopListening()
        cameraEngine.release()
        super.onCleared()
    }

    class Factory(
        private val captureRepository: CaptureRepository,
        private val settingsRepository: SettingsRepository,
        private val cameraEngine: SlitScanCameraEngine,
        private val audioGunDetector: AudioGunDetector,
        private val syncManager: MultiDeviceSyncManager
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return CaptureViewModel(
                captureRepository,
                settingsRepository,
                cameraEngine,
                audioGunDetector,
                syncManager
            ) as T
        }
    }
}
