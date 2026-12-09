package com.example.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.example.data.local.AthleteMarkerEntity
import com.example.data.local.RaceCaptureDao
import com.example.data.local.RaceCaptureEntity
import com.example.data.local.RaceCaptureWithMarkers
import com.example.data.model.CaptureTimingMetadata
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.io.FileOutputStream

class CaptureRepository(
    private val context: Context,
    private val dao: RaceCaptureDao
) {
    private val json = Json { ignoreUnknownKeys = true }

    private val stripsDir: File
        get() = File(context.filesDir, "strips").apply {
            if (!exists()) mkdirs()
        }

    fun observeAllCaptures(): Flow<List<RaceCaptureWithMarkers>> =
        dao.observeAllCapturesWithMarkers()

    fun observeCapture(captureId: Long): Flow<RaceCaptureWithMarkers?> =
        dao.observeCaptureWithMarkers(captureId)

    suspend fun getCapture(captureId: Long): RaceCaptureWithMarkers? =
        dao.getCaptureWithMarkers(captureId)

    suspend fun saveNewCapture(
        bitmap: Bitmap,
        eventName: String,
        targetFps: Int,
        actualFps: Double,
        triggerMode: String,
        countdownDelaySec: Int,
        columnTimesMs: List<Double>,
        slitWidthPx: Int,
        windSpeed: String = "+0.0 m/s",
        notes: String = ""
    ): Long = withContext(Dispatchers.IO) {
        val createdAt = System.currentTimeMillis()
        val file = File(stripsDir, "strip_${createdAt}.png")
        FileOutputStream(file).use { out ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
        }
        val metadataJson = json.encodeToString(
            CaptureTimingMetadata(
                columnTimesMs = columnTimesMs,
                slitWidthPx = slitWidthPx
            )
        )
        val totalDurationMs = columnTimesMs.lastOrNull() ?: 0.0
        val entity = RaceCaptureEntity(
            eventName = eventName,
            createdAtMillis = createdAt,
            targetFps = targetFps,
            actualFps = actualFps,
            triggerMode = triggerMode,
            countdownDelaySec = countdownDelaySec,
            totalDurationMs = totalDurationMs,
            columnCount = columnTimesMs.size,
            stripHeight = bitmap.height,
            slitWidthPx = slitWidthPx,
            windSpeed = windSpeed,
            notes = notes,
            imageFilePath = file.absolutePath,
            timingMetadataJson = metadataJson
        )
        dao.insertCapture(entity)
    }

    suspend fun updateCaptureDetails(
        capture: RaceCaptureEntity,
        eventName: String,
        windSpeed: String,
        notes: String
    ) {
        dao.updateCapture(
            capture.copy(
                eventName = eventName,
                windSpeed = windSpeed,
                notes = notes
            )
        )
    }

    suspend fun deleteCapture(capture: RaceCaptureEntity) = withContext(Dispatchers.IO) {
        dao.deleteCaptureById(capture.id)
        runCatching { File(capture.imageFilePath).delete() }
    }

    suspend fun addMarker(
        captureId: Long,
        laneNumber: Int,
        athleteName: String,
        timeOffsetMs: Double,
        columnIndex: Int,
        colorArgb: Long,
        notes: String = ""
    ): Long {
        return dao.insertMarker(
            AthleteMarkerEntity(
                captureId = captureId,
                laneNumber = laneNumber,
                athleteName = athleteName,
                timeOffsetMs = timeOffsetMs,
                columnIndex = columnIndex,
                colorArgb = colorArgb,
                notes = notes
            )
        )
    }

    suspend fun updateMarker(marker: AthleteMarkerEntity) {
        dao.updateMarker(marker)
    }

    suspend fun deleteMarker(markerId: Long) {
        dao.deleteMarkerById(markerId)
    }

    suspend fun loadStripBitmap(filePath: String): Bitmap? = withContext(Dispatchers.IO) {
        val file = File(filePath)
        if (!file.exists()) return@withContext null
        BitmapFactory.decodeFile(file.absolutePath)
    }

    fun parseTimingMetadata(jsonString: String): CaptureTimingMetadata {
        return runCatching {
            json.decodeFromString<CaptureTimingMetadata>(jsonString)
        }.getOrDefault(CaptureTimingMetadata())
    }
}
