package com.example.ui.sync

import android.os.SystemClock
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.local.SettingsRepository
import com.example.data.model.StarterSoundType
import com.example.data.model.SyncRole
import com.example.data.model.SyncTransport
import com.example.engine.AudioGunDetector
import com.example.engine.AudioMeterState
import com.example.engine.StarterGunSpeaker
import com.example.sync.DiscoveredSyncPeer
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
import kotlinx.coroutines.launch

data class SyncUiState(
    val connection: SyncConnectionState = SyncConnectionState(),
    val audioMeter: AudioMeterState = AudioMeterState(),
    val audioThreshold: Float = 0.45f,
    val starterSpeakerEnabled: Boolean = true,
    val starterSoundType: StarterSoundType = StarterSoundType.PISTOL_CRACK,
    val starterSpeakerVolume: Float = 1.0f,
    val cadencePhase: String? = null,
    val isCadenceRunning: Boolean = false
)

class SyncViewModel(
    private val syncManager: MultiDeviceSyncManager,
    private val settingsRepository: SettingsRepository,
    private val audioGunDetector: AudioGunDetector
) : ViewModel() {

    private val starterGunSpeaker = StarterGunSpeaker()
    private val cadencePhase = MutableStateFlow<String?>(null)
    private val isCadenceRunning = MutableStateFlow(false)
    private var cadenceJob: Job? = null
    private var bannerClearJob: Job? = null

    val uiState: StateFlow<SyncUiState> = combine(
        syncManager.state,
        audioGunDetector.meterState,
        settingsRepository.preferences,
        cadencePhase,
        isCadenceRunning
    ) { conn, audio, prefs, phase, running ->
        SyncUiState(
            connection = conn,
            audioMeter = audio,
            audioThreshold = prefs.audioThreshold,
            starterSpeakerEnabled = prefs.starterSpeakerEnabled,
            starterSoundType = prefs.starterSoundType,
            starterSpeakerVolume = prefs.starterSpeakerVolume,
            cadencePhase = phase,
            isCadenceRunning = running
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = SyncUiState()
    )

    init {
        viewModelScope.launch(Dispatchers.IO) {
            starterGunSpeaker.prewarm(uiState.value.starterSoundType)
        }
    }

    fun selectRole(role: SyncRole) {
        cancelMarksSetFireSequence()
        audioGunDetector.stopListening()
        syncManager.setRole(role)
        viewModelScope.launch {
            settingsRepository.setSyncRole(role)
        }
        if (role == SyncRole.START_TRIGGER) {
            val sound = uiState.value.starterSoundType
            viewModelScope.launch(Dispatchers.IO) {
                starterGunSpeaker.prewarm(sound)
            }
        }
    }

    fun selectTransport(transport: SyncTransport) {
        syncManager.setTransport(transport)
        viewModelScope.launch {
            settingsRepository.setSyncTransport(transport)
        }
    }

    fun startFinishHost() {
        syncManager.startFinishHost()
    }

    fun startDiscovery() {
        syncManager.startPeerDiscovery()
    }

    fun stopDiscovery() {
        syncManager.stopPeerDiscovery()
    }

    fun connectWifi(host: String, port: Int, label: String = "$host:$port") {
        syncManager.connectWifiDirect(host, port, label)
    }

    fun connectBluetooth(peer: DiscoveredSyncPeer) {
        syncManager.connectBluetoothPeer(peer)
    }

    fun recalibrateClock() {
        syncManager.calibrateClockSync()
    }

    fun toggleStarterSpeaker() {
        val next = !uiState.value.starterSpeakerEnabled
        viewModelScope.launch {
            settingsRepository.setStarterSpeakerEnabled(next)
        }
    }

    fun selectStarterSound(soundType: StarterSoundType) {
        viewModelScope.launch {
            settingsRepository.setStarterSoundType(soundType)
        }
        viewModelScope.launch(Dispatchers.IO) {
            starterGunSpeaker.prewarm(soundType)
        }
    }

    fun setStarterSpeakerVolume(volume: Float) {
        val clamped = volume.coerceIn(0.1f, 1.0f)
        viewModelScope.launch {
            settingsRepository.setStarterSpeakerVolume(clamped)
        }
    }

    fun testStarterSpeaker() {
        val state = uiState.value
        if (audioGunDetector.meterState.value.isArmed) {
            audioGunDetector.disarm()
        }
        starterGunSpeaker.playStarterGun(state.starterSoundType, state.starterSpeakerVolume)
        showTransientPhase("TEST: ${state.starterSoundType.label.uppercase()}", 900L)
    }

    fun sendManualStartTrigger() {
        cancelMarksSetFireSequence()
        fireStarterGunNow(sourceLabel = "Start-Line Starter Gun")
    }

    fun startMarksSetFireSequence() {
        if (isCadenceRunning.value) {
            cancelMarksSetFireSequence()
            return
        }
        bannerClearJob?.cancel()
        cadenceJob?.cancel()
        isCadenceRunning.value = true
        cadenceJob = viewModelScope.launch {
            try {
                val state = uiState.value
                cadencePhase.value = "ON YOUR MARKS..."
                if (state.starterSpeakerEnabled) {
                    if (audioGunDetector.meterState.value.isArmed) {
                        audioGunDetector.disarm()
                    }
                    starterGunSpeaker.playPrepBeep(isSetTone = false, volume = state.starterSpeakerVolume)
                }
                delay(1500L)

                val setState = uiState.value
                cadencePhase.value = "SET..."
                if (setState.starterSpeakerEnabled) {
                    starterGunSpeaker.playPrepBeep(isSetTone = true, volume = setState.starterSpeakerVolume)
                }
                delay(1150L)

                isCadenceRunning.value = false
                fireStarterGunNow(sourceLabel = "Start-Line Starter Gun")
            } finally {
                isCadenceRunning.value = false
            }
        }
    }

    fun cancelMarksSetFireSequence() {
        cadenceJob?.cancel()
        cadenceJob = null
        isCadenceRunning.value = false
        if (cadencePhase.value == "ON YOUR MARKS..." || cadencePhase.value == "SET...") {
            cadencePhase.value = null
        }
    }

    private fun fireStarterGunNow(sourceLabel: String) {
        val state = uiState.value
        val triggerNs = SystemClock.elapsedRealtimeNanos()
        if (state.starterSpeakerEnabled) {
            // Prevent the phone's own speaker blast from triggering its mic relay
            if (audioGunDetector.meterState.value.isArmed) {
                audioGunDetector.disarm()
            }
            starterGunSpeaker.playStarterGun(state.starterSoundType, state.starterSpeakerVolume)
        }
        if (state.connection.connectedPeerName != null) {
            syncManager.sendStartTrigger(
                sourceLabel = sourceLabel,
                triggerNs = triggerNs
            )
            showTransientPhase("BANG! START SENT TO FINISH", 1100L)
        } else {
            showTransientPhase("BANG! (SPEAKER FIRED)", 1000L)
        }
    }

    private fun showTransientPhase(text: String, durationMs: Long) {
        bannerClearJob?.cancel()
        cadencePhase.value = text
        bannerClearJob = viewModelScope.launch {
            delay(durationMs)
            if (cadencePhase.value == text) {
                cadencePhase.value = null
            }
        }
    }

    fun toggleStartLineAudioGun(hasAudioPermission: Boolean) {
        if (!hasAudioPermission) return
        if (audioGunDetector.meterState.value.isArmed) {
            audioGunDetector.stopListening()
        } else {
            audioGunDetector.updateThreshold(uiState.value.audioThreshold)
            audioGunDetector.startListening(
                scope = viewModelScope,
                armImmediately = true
            ) { triggerNs ->
                syncManager.sendStartTrigger(
                    sourceLabel = "Start-Line Audio Gun",
                    triggerNs = triggerNs
                )
            }
        }
    }

    fun disconnect() {
        cancelMarksSetFireSequence()
        audioGunDetector.stopListening()
        syncManager.disconnectAndStopAll()
    }

    override fun onCleared() {
        cancelMarksSetFireSequence()
        starterGunSpeaker.release()
        super.onCleared()
    }

    class Factory(
        private val syncManager: MultiDeviceSyncManager,
        private val settingsRepository: SettingsRepository,
        private val audioGunDetector: AudioGunDetector
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return SyncViewModel(syncManager, settingsRepository, audioGunDetector) as T
        }
    }
}
