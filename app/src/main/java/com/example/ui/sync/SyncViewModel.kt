package com.example.ui.sync

import android.os.SystemClock
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.local.SettingsRepository
import com.example.data.model.SyncRole
import com.example.data.model.SyncTransport
import com.example.engine.AudioGunDetector
import com.example.engine.AudioMeterState
import com.example.sync.DiscoveredSyncPeer
import com.example.sync.MultiDeviceSyncManager
import com.example.sync.SyncConnectionState
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class SyncUiState(
    val connection: SyncConnectionState = SyncConnectionState(),
    val audioMeter: AudioMeterState = AudioMeterState(),
    val audioThreshold: Float = 0.45f
)

class SyncViewModel(
    private val syncManager: MultiDeviceSyncManager,
    private val settingsRepository: SettingsRepository,
    private val audioGunDetector: AudioGunDetector
) : ViewModel() {

    val uiState: StateFlow<SyncUiState> = combine(
        syncManager.state,
        audioGunDetector.meterState,
        settingsRepository.preferences
    ) { conn, audio, prefs ->
        SyncUiState(
            connection = conn,
            audioMeter = audio,
            audioThreshold = prefs.audioThreshold
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = SyncUiState()
    )

    fun selectRole(role: SyncRole) {
        audioGunDetector.stopListening()
        syncManager.setRole(role)
        viewModelScope.launch {
            settingsRepository.setSyncRole(role)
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

    fun sendManualStartTrigger() {
        syncManager.sendStartTrigger(
            sourceLabel = "Start-Line Manual",
            triggerNs = SystemClock.elapsedRealtimeNanos()
        )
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
        audioGunDetector.stopListening()
        syncManager.disconnectAndStopAll()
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
