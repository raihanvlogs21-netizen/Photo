package com.example.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.example.data.local.AthleteMarkerEntity
import com.example.data.local.RaceCaptureDao
import com.example.data.local.RaceCaptureEntity
import com.example.data.local.RaceCaptureWithMarkers
import com.example.data.model.CaptureTimingMetadata
import com.example.data.model.CrossingPhotoRecord
import com.example.data.remote.CloudRace
import com.example.export.CrossingPhotoExporter
import com.example.ui.theme.LaneColors
import androidx.compose.ui.graphics.toArgb
import com.example.data.remote.CloudSyncRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.io.FileOutputStream

class CaptureRepository(
    private val context: Context,
    private val dao: RaceCaptureDao,
    private val cloudSync: CloudSyncRepository
) {
    private val json = Json { ignoreUnknownKeys = true }

    private val stripsDir: File
        get() = File(context.filesDir, "strips").apply {
            if (!exists()) mkdirs()
        }

    fun observeAllCaptures(): Flow<List<RaceCaptureWithMarkers>> =
        dao.observeAllCapturesWithMarkers()

    fun observeCloudRaces(userId: String): Flow<List<CloudRace>> =
        cloudSync.observeCloudRaces(userId)

    fun observeCapture(captureId: Long): Flow<RaceCaptureWithMarkers?> =
        dao.observeCaptureWithMarkers(captureId)

    suspend fun getCapture(captureId: Long): RaceCaptureWithMarkers? =
        dao.getCaptureWithMarkers(captureId)

    suspend fun saveCrossingPhoto(
        rawFrame: Bitmap,
        crossingIndex: Int,
        elapsedMs: Double,
        wallClockMillis: Long,
        columnIndex: Int,
        eventName: String,
        fps: Double
    ): CrossingPhotoRecord {
        return CrossingPhotoExporter.saveStampedCrossingPhoto(
            context = context,
            rawFrame = rawFrame,
            crossingIndex = crossingIndex,
            elapsedMs = elapsedMs,
            wallClockMillis = wallClockMillis,
            columnIndex = columnIndex,
            eventName = eventName,
            fps = fps
        )
    }

    suspend fun copyCrossingToGallery(localFilePath: String) {
        CrossingPhotoExporter.copyCrossingToGallery(context, localFilePath)
    }

    suspend fun saveNewCapture(
        bitmap: Bitmap,
        eventName: String,
        targetFps: Int,
        actualFps: Double,
        triggerMode: String,
        countdownDelaySec: Int,
        columnTimesMs: List<Double>,
        slitWidthPx: Int,
        crossingSnapshots: List<CrossingPhotoRecord> = emptyList(),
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
                slitWidthPx = slitWidthPx,
                crossingSnapshots = crossingSnapshots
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
        val insertedId = dao.insertCapture(entity)
        val savedEntity = entity.copy(id = insertedId)
        val winTime = crossingSnapshots.minByOrNull { it.timeMs }?.timeMs
        cloudSync.createCloudRace(
            savedEntity,
            winningTimeMs = winTime,
            athleteCount = crossingSnapshots.size
        )
        crossingSnapshots.forEachIndexed { idx, snap ->
            val lane = (idx % 8) + 1
            val color = LaneColors[idx % LaneColors.size].toArgb().toLong() and 0xFFFFFFFFL
            val marker = AthleteMarkerEntity(
                captureId = insertedId,
                laneNumber = lane,
                athleteName = snap.label.ifBlank { "Auto #${snap.index}" },
                timeOffsetMs = snap.timeMs,
                columnIndex = snap.columnIndex.coerceIn(0, (columnTimesMs.size - 1).coerceAtLeast(0)),
                colorArgb = color,
                notes = "Auto line photo"
            )
            val markerId = dao.insertMarker(marker)
            cloudSync.upsertCloudMarker(
                localCapture = savedEntity,
                marker = marker.copy(id = markerId),
                winningTimeMs = winTime,
                athleteCount = crossingSnapshots.size
            )
        }
        insertedId
    }

    suspend fun updateCaptureDetails(
        capture: RaceCaptureEntity,
        eventName: String,
        windSpeed: String,
        notes: String
    ) {
        val updated = capture.copy(
            eventName = eventName,
            windSpeed = windSpeed,
            notes = notes
        )
        dao.updateCapture(updated)
        val current = dao.getCaptureWithMarkers(capture.id)
        val winTime = current?.markers?.minByOrNull { it.timeOffsetMs }?.timeOffsetMs
        val count = current?.markers?.size ?: 0
        cloudSync.updateCloudRaceMetadata(updated, winTime, count)
    }

    suspend fun deleteCapture(capture: RaceCaptureEntity) = withContext(Dispatchers.IO) {
        dao.deleteCaptureById(capture.id)
        runCatching { File(capture.imageFilePath).delete() }
        cloudSync.deleteCloudRace(cloudSync.raceDocIdFor(capture))
    }

    suspend fun deleteCloudOnlyRace(raceDocId: String): Result<Unit> =
        cloudSync.deleteCloudRace(raceDocId)

    suspend fun addMarker(
        captureId: Long,
        laneNumber: Int,
        athleteName: String,
        timeOffsetMs: Double,
        columnIndex: Int,
        colorArgb: Long,
        notes: String = ""
    ): Long {
        val marker = AthleteMarkerEntity(
            captureId = captureId,
            laneNumber = laneNumber,
            athleteName = athleteName,
            timeOffsetMs = timeOffsetMs,
            columnIndex = columnIndex,
            colorArgb = colorArgb,
            notes = notes
        )
        val markerId = dao.insertMarker(marker)
        val raceWithMarkers = dao.getCaptureWithMarkers(captureId)
        if (raceWithMarkers != null) {
            val savedMarker = marker.copy(id = markerId)
            val winTime = raceWithMarkers.markers.minByOrNull { it.timeOffsetMs }?.timeOffsetMs
            cloudSync.upsertCloudMarker(
                localCapture = raceWithMarkers.capture,
                marker = savedMarker,
                winningTimeMs = winTime,
                athleteCount = raceWithMarkers.markers.size
            )
        }
        return markerId
    }

    suspend fun updateMarker(marker: AthleteMarkerEntity) {
        dao.updateMarker(marker)
        val raceWithMarkers = dao.getCaptureWithMarkers(marker.captureId)
        if (raceWithMarkers != null) {
            val winTime = raceWithMarkers.markers.minByOrNull { it.timeOffsetMs }?.timeOffsetMs
            cloudSync.upsertCloudMarker(
                localCapture = raceWithMarkers.capture,
                marker = marker,
                winningTimeMs = winTime,
                athleteCount = raceWithMarkers.markers.size
            )
        }
    }

    suspend fun deleteMarker(markerId: Long) {
        // Find parent captureId before deleting so we can sync cloud deletion
        val all = dao.getCaptureWithMarkersByMarkerId(markerId)
        dao.deleteMarkerById(markerId)
        if (all != null) {
            val updated = dao.getCaptureWithMarkers(all.capture.id)
            val winTime = updated?.markers?.minByOrNull { it.timeOffsetMs }?.timeOffsetMs
            val count = updated?.markers?.size ?: 0
            cloudSync.deleteCloudMarker(all.capture, markerId, winTime, count)
        }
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
