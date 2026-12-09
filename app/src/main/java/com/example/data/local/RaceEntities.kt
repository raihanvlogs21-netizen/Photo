package com.example.data.local

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "race_captures")
data class RaceCaptureEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val eventName: String,
    val createdAtMillis: Long,
    val targetFps: Int,
    val actualFps: Double,
    val triggerMode: String,
    val countdownDelaySec: Int,
    val totalDurationMs: Double,
    val columnCount: Int,
    val stripHeight: Int,
    val slitWidthPx: Int,
    val windSpeed: String,
    val notes: String,
    val imageFilePath: String,
    val timingMetadataJson: String
)

@Entity(
    tableName = "athlete_markers",
    foreignKeys = [
        ForeignKey(
            entity = RaceCaptureEntity::class,
            parentColumns = ["id"],
            childColumns = ["captureId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index(value = ["captureId"])]
)
data class AthleteMarkerEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val captureId: Long,
    val laneNumber: Int,
    val athleteName: String,
    val timeOffsetMs: Double,
    val columnIndex: Int,
    val colorArgb: Long,
    val notes: String = ""
)
