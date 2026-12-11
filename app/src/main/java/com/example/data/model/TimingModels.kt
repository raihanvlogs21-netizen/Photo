package com.example.data.model

import kotlinx.serialization.Serializable

enum class FpsTarget(
    val fps: Int,
    val label: String,
    val stepPrecisionMs: Double,
    val precisionLabel: String
) {
    FPS_60(60, "60 FPS", 16.67, "±0.017s"),
    FPS_120(120, "120 FPS", 8.33, "±0.008s"),
    FPS_240(240, "240 FPS", 4.17, "±0.004s")
}

enum class TriggerMode(val label: String, val shortLabel: String) {
    MANUAL("Manual Start", "MANUAL"),
    LINE_WATCH("Auto Line Photo", "AUTO LINE"),
    COUNTDOWN("Delay Timer", "DELAY"),
    AUDIO_GUN("Audio Gun / Clap", "AUDIO GUN"),
    REMOTE_SYNC("Multi-Device Sync", "SYNC")
}

enum class SyncRole(val label: String) {
    FINISH_CAMERA("Finish Line Camera"),
    START_TRIGGER("Start Line Trigger")
}

enum class SyncTransport(val label: String) {
    WIFI_NSD("Wi-Fi LAN / Hotspot"),
    BLUETOOTH_RFCOMM("Bluetooth")
}

enum class StarterSoundType(val label: String, val shortLabel: String) {
    PISTOL_CRACK("Starter Pistol", "Pistol"),
    ELECTRONIC_HORN("Track Horn", "Horn"),
    WHISTLE("Race Whistle", "Whistle")
}

data class CameraCapabilityInfo(
    val cameraId: String = "0",
    val sensorOrientation: Int = 90,
    val supports60Fps: Boolean = true,
    val supports120Fps: Boolean = false,
    val supports240Fps: Boolean = false,
    val maxSupportedFps: Int = 60,
    val previewWidth: Int = 1280,
    val previewHeight: Int = 720,
    val timestampSourceRealtime: Boolean = true
)

@Serializable
data class CrossingPhotoRecord(
    val index: Int,
    val timeMs: Double,
    val wallClockMillis: Long,
    val columnIndex: Int,
    val photoFilePath: String,
    val label: String = ""
)

@Serializable
data class CaptureTimingMetadata(
    val columnTimesMs: List<Double> = emptyList(),
    val slitWidthPx: Int = 1,
    val crossingSnapshots: List<CrossingPhotoRecord> = emptyList()
)

fun formatRaceTime(ms: Double): String {
    val clamped = if (ms < 0.0) 0.0 else ms
    val totalSeconds = clamped / 1000.0
    val minutes = (totalSeconds / 60.0).toInt()
    val seconds = totalSeconds - (minutes * 60)
    return if (minutes > 0) {
        String.format(java.util.Locale.US, "%d:%06.3f", minutes, seconds)
    } else {
        String.format(java.util.Locale.US, "%.3fs", seconds)
    }
}

fun formatDeltaTime(deltaMs: Double): String {
    val sign = if (deltaMs >= 0.0) "+" else "-"
    val absSec = kotlin.math.abs(deltaMs) / 1000.0
    return String.format(java.util.Locale.US, "%s%.3fs", sign, absSec)
}
