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
import com.example.data.model.CrossingPhotoRecord
import com.example.data.model.FpsTarget
import com.example.data.model.TriggerMode
import com.example.data.model.formatRaceTime
import com.example.engine.AudioGunDetector
import com.example.engine.AudioMeterState
import com.example.engine.CountdownBeepPlayer
import com.example.engine.LiveCaptureStats
import com.example.engine.SlitScanCameraEngine
import com.example.sync.MultiDeviceSyncManager
import com.example.sync.SyncConnectionState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicInteger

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
    val navigateToCaptureId: Long? = null,
    val capturedCrossings: List<CrossingPhotoRecord> = emptyList()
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
    private val capturedCrossings = MutableStateFlow<List<CrossingPhotoRecord>>(emptyList())
    private val crossingCounter = AtomicInteger(0)

    private var countdownJob: Job? = null
    private var audioPermissionGranted = false
    private var cameraPermissionGranted = false

    val liveStripPreview: StateFlow<Bitmap?> = cameraEngine.liveStripPreview

    private val localTransientState = combine(
        countdownSec,
        isSaving,
        statusBanner,
        eventTitleDraft,
        navigateToCaptureId,
        capturedCrossings
    ) { values ->
        val cd = values[0] as Int?
        val saving = values[1] as Boolean
        val banner = values[2] as String?
        val title = values[3] as String
        val navId = values[4] as Long?
        @Suppress("UNCHECKED_CAST")
        val crossings = values[5] as List<CrossingPhotoRecord>
        LocalTransientBundle(cd, saving, banner, title, navId, crossings)
    }

    private data class LocalTransientBundle(
        val countdownSec: Int?,
        val isSaving: Boolean,
        val statusBanner: String?,
        val eventTitle: String,
        val navigateToCaptureId: Long?,
        val crossings: List<CrossingPhotoRecord>
    )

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
        val transient = values[5] as LocalTransientBundle

        CaptureUiState(
            preferences = prefs,
            cameraCapabilities = caps,
            liveStats = stats,
            audioMeter = audio,
            syncState = sync,
            countdownRemainingSec = transient.countdownSec,
            isAudioArmed = audio.isArmed,
            isSaving = transient.isSaving,
            statusBanner = transient.statusBanner,
            eventTitleDraft = transient.eventTitle,
            navigateToCaptureId = transient.navigateToCaptureId,
            capturedCrossings = transient.crossings
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = CaptureUiState()
    )

    init {
        cameraEngine.probeCapabilities()

        // Keep center-line sensitivity & auto-capture preference synced to engine
        viewModelScope.launch {
            settingsRepository.preferences.collect { prefs ->
                cameraEngine.setAutoLineDuringRecord(
                    enabled = prefs.autoLinePhotoOnRecord,
                    sensitivity = prefs.lineSensitivity
                )
            }
        }

        // Handle center-line crossing photo triggers concurrently off the main/camera threads
        viewModelScope.launch {
            cameraEngine.centerLineTriggers.collect { event ->
                CountdownBeepPlayer.playTick(isStartTone = true)
                val nextIndex = crossingCounter.incrementAndGet()
                val state = uiState.value
                val fps = if (state.liveStats.measuredFps > 5.0) {
                    state.liveStats.measuredFps
                } else {
                    state.preferences.preferredFps.fps.toDouble()
                }
                val eventTitle = eventTitleDraft.value.ifBlank { "Photo Finish" }
                viewModelScope.launch(Dispatchers.Default) {
                    runCatching {
                        val bitmap = event.rawFrame.toBitmap()
                        val record = captureRepository.saveCrossingPhoto(
                            rawFrame = bitmap,
                            crossingIndex = nextIndex,
                            elapsedMs = event.elapsedMs,
                            wallClockMillis = event.wallClockMillis,
                            columnIndex = event.columnIndex,
                            eventName = eventTitle,
                            fps = fps
                        )
                        capturedCrossings.update { current ->
                            (current + record).sortedBy { it.index }
                        }
                        statusBanner.value = "Line crossed! Photo #$nextIndex • ${formatRaceTime(event.elapsedMs)}"
                        launch(Dispatchers.IO) {
                            captureRepository.copyCrossingToGallery(record.photoFilePath)
                        }
                    }
                }
            }
        }

        // Observe remote triggers from Start-Line phone
        viewModelScope.launch {
            syncManager.incomingTriggers.collect { event ->
                val state = uiState.value
                if (!state.liveStats.isRecording) {
                    resetSessionCrossings()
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
        if (mode != TriggerMode.LINE_WATCH) {
            cameraEngine.setLineWatchArmed(false, uiState.value.preferences.lineSensitivity)
        }
        viewModelScope.launch {
            settingsRepository.setTriggerMode(mode)
        }
        if (mode == TriggerMode.AUDIO_GUN && audioPermissionGranted) {
            ensureAudioMonitorStarted(arm = false)
        } else {
            audioGunDetector.stopListening()
        }
    }

    fun toggleAutoLinePhotoOnRecord() {
        val next = !uiState.value.preferences.autoLinePhotoOnRecord
        viewModelScope.launch {
            settingsRepository.setAutoLinePhotoOnRecord(next)
        }
        statusBanner.value = if (next) {
            "Auto Line Photo ON during recording"
        } else {
            "Auto Line Photo OFF"
        }
    }

    fun setLineSensitivity(sensitivity: Float) {
        val clamped = sensitivity.coerceIn(0.15f, 0.95f)
        cameraEngine.setAutoLineDuringRecord(uiState.value.preferences.autoLinePhotoOnRecord, clamped)
        viewModelScope.launch {
            settingsRepository.setLineSensitivity(clamped)
        }
    }

    fun clearCrossings() {
        crossingCounter.set(0)
        capturedCrossings.value = emptyList()
    }

    private fun resetSessionCrossings() {
        crossingCounter.set(0)
        capturedCrossings.value = emptyList()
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
                    resetSessionCrossings()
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
                resetSessionCrossings()
                cameraEngine.startRecording(t0ElapsedRealtimeNanos = SystemClock.elapsedRealtimeNanos())
                statusBanner.value = "Capturing slit-scan strip..."
            }
            TriggerMode.LINE_WATCH -> {
                if (state.liveStats.isLineWatchArmed) {
                    cameraEngine.setLineWatchArmed(false, state.preferences.lineSensitivity)
                    statusBanner.value = "Center-Line Watch stopped"
                } else {
                    resetSessionCrossings()
                    cameraEngine.setLineWatchArmed(
                        armed = true,
                        sensitivity = state.preferences.lineSensitivity,
                        startClockReset = true
                    )
                    statusBanner.value = "Watching center line — pass an object to capture photo & time"
                }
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
                resetSessionCrossings()
                // Start rolling buffer immediately so zero frames are lost when remote start arrives
                cameraEngine.startRecording(t0ElapsedRealtimeNanos = SystemClock.elapsedRealtimeNanos())
            }
        }
    }

    fun markT0Manual() {
        if (uiState.value.liveStats.isLineWatchArmed && !uiState.value.liveStats.isRecording) {
            cameraEngine.setLineWatchArmed(
                armed = true,
                sensitivity = uiState.value.preferences.lineSensitivity,
                startClockReset = true
            )
            resetSessionCrossings()
            statusBanner.value = "Watch clock zeroed"
        } else {
            cameraEngine.markT0Now(SystemClock.elapsedRealtimeNanos())
            statusBanner.value = "T0 clock zeroed"
        }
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
            resetSessionCrossings()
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
            val crossings = capturedCrossings.value
            val newId = captureRepository.saveNewCapture(
                bitmap = result.bitmap,
                eventName = title,
                targetFps = prefs.preferredFps.fps,
                actualFps = result.actualFps,
                triggerMode = prefs.triggerMode.shortLabel,
                countdownDelaySec = prefs.countdownDelaySec,
                columnTimesMs = result.columnTimesMs,
                slitWidthPx = result.slitWidthPx,
                crossingSnapshots = crossings
            )
            resetSessionCrossings()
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
