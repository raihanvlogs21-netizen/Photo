package com.example.data.remote

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp

@Keep
@IgnoreExtraProperties
data class UserProfile(
    @DocumentId val id: String = "",
    val userId: String = "",
    val displayName: String = "",
    val email: String? = null,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class CloudRace(
    @DocumentId val id: String = "",
    val userId: String = "",
    val localCaptureId: Long = 0L,
    val eventName: String = "",
    val recordedAtMillis: Long = 0L,
    val targetFps: Int = 120,
    val actualFps: Double = 120.0,
    val triggerMode: String = "MANUAL",
    val totalDurationMs: Double = 0.0,
    val columnCount: Int = 0,
    val windSpeed: String? = null,
    val notes: String? = null,
    val winningTimeMs: Double? = null,
    val athleteCount: Int? = null,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class CloudAthleteMarker(
    @DocumentId val id: String = "",
    val userId: String = "",
    val raceId: String = "",
    val laneNumber: Int = 1,
    val athleteName: String = "",
    val timeOffsetMs: Double = 0.0,
    val columnIndex: Int = 0,
    val colorArgb: Long = 0L,
    val notes: String? = null,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)
