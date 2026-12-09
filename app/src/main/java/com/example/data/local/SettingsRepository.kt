package com.example.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.data.model.FpsTarget
import com.example.data.model.SyncRole
import com.example.data.model.SyncTransport
import com.example.data.model.TriggerMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.splitLineDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "splitline_settings"
)

data class TimingPreferences(
    val preferredFps: FpsTarget = FpsTarget.FPS_120,
    val slitWidthPx: Int = 2,
    val triggerMode: TriggerMode = TriggerMode.MANUAL,
    val countdownDelaySec: Int = 3,
    val audioThreshold: Float = 0.45f,
    val syncRole: SyncRole = SyncRole.FINISH_CAMERA,
    val syncTransport: SyncTransport = SyncTransport.WIFI_NSD
)

class SettingsRepository(private val context: Context) {
    private object Keys {
        val PREFERRED_FPS = intPreferencesKey("preferred_fps")
        val SLIT_WIDTH_PX = intPreferencesKey("slit_width_px")
        val TRIGGER_MODE = stringPreferencesKey("trigger_mode")
        val COUNTDOWN_DELAY_SEC = intPreferencesKey("countdown_delay_sec")
        val AUDIO_THRESHOLD = floatPreferencesKey("audio_threshold")
        val SYNC_ROLE = stringPreferencesKey("sync_role")
        val SYNC_TRANSPORT = stringPreferencesKey("sync_transport")
    }

    val preferences: Flow<TimingPreferences> = context.splitLineDataStore.data.map { prefs ->
        val fpsValue = prefs[Keys.PREFERRED_FPS] ?: 120
        val fps = FpsTarget.entries.firstOrNull { it.fps == fpsValue } ?: FpsTarget.FPS_120
        val triggerName = prefs[Keys.TRIGGER_MODE] ?: TriggerMode.MANUAL.name
        val trigger = TriggerMode.entries.firstOrNull { it.name == triggerName } ?: TriggerMode.MANUAL
        val roleName = prefs[Keys.SYNC_ROLE] ?: SyncRole.FINISH_CAMERA.name
        val role = SyncRole.entries.firstOrNull { it.name == roleName } ?: SyncRole.FINISH_CAMERA
        val transportName = prefs[Keys.SYNC_TRANSPORT] ?: SyncTransport.WIFI_NSD.name
        val transport = SyncTransport.entries.firstOrNull { it.name == transportName } ?: SyncTransport.WIFI_NSD

        TimingPreferences(
            preferredFps = fps,
            slitWidthPx = (prefs[Keys.SLIT_WIDTH_PX] ?: 2).coerceIn(1, 4),
            triggerMode = trigger,
            countdownDelaySec = (prefs[Keys.COUNTDOWN_DELAY_SEC] ?: 3).coerceIn(1, 15),
            audioThreshold = (prefs[Keys.AUDIO_THRESHOLD] ?: 0.45f).coerceIn(0.10f, 0.95f),
            syncRole = role,
            syncTransport = transport
        )
    }

    suspend fun setPreferredFps(fps: FpsTarget) {
        context.splitLineDataStore.edit { it[Keys.PREFERRED_FPS] = fps.fps }
    }

    suspend fun setSlitWidthPx(width: Int) {
        context.splitLineDataStore.edit { it[Keys.SLIT_WIDTH_PX] = width.coerceIn(1, 4) }
    }

    suspend fun setTriggerMode(mode: TriggerMode) {
        context.splitLineDataStore.edit { it[Keys.TRIGGER_MODE] = mode.name }
    }

    suspend fun setCountdownDelaySec(sec: Int) {
        context.splitLineDataStore.edit { it[Keys.COUNTDOWN_DELAY_SEC] = sec.coerceIn(1, 15) }
    }

    suspend fun setAudioThreshold(threshold: Float) {
        context.splitLineDataStore.edit { it[Keys.AUDIO_THRESHOLD] = threshold.coerceIn(0.10f, 0.95f) }
    }

    suspend fun setSyncRole(role: SyncRole) {
        context.splitLineDataStore.edit { it[Keys.SYNC_ROLE] = role.name }
    }

    suspend fun setSyncTransport(transport: SyncTransport) {
        context.splitLineDataStore.edit { it[Keys.SYNC_TRANSPORT] = transport.name }
    }
}
