package com.example.data.local

import androidx.room.Dao
import androidx.room.Embedded
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Relation
import androidx.room.Transaction
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

data class RaceCaptureWithMarkers(
    @Embedded val capture: RaceCaptureEntity,
    @Relation(
        parentColumn = "id",
        entityColumn = "captureId"
    )
    val markers: List<AthleteMarkerEntity>
)

@Dao
interface RaceCaptureDao {
    @Transaction
    @Query("SELECT * FROM race_captures ORDER BY createdAtMillis DESC")
    fun observeAllCapturesWithMarkers(): Flow<List<RaceCaptureWithMarkers>>

    @Transaction
    @Query("SELECT * FROM race_captures WHERE id = :captureId")
    fun observeCaptureWithMarkers(captureId: Long): Flow<RaceCaptureWithMarkers?>

    @Transaction
    @Query("SELECT * FROM race_captures WHERE id = :captureId")
    suspend fun getCaptureWithMarkers(captureId: Long): RaceCaptureWithMarkers?

    @Transaction
    @Query("SELECT * FROM race_captures WHERE id = (SELECT captureId FROM athlete_markers WHERE id = :markerId LIMIT 1)")
    suspend fun getCaptureWithMarkersByMarkerId(markerId: Long): RaceCaptureWithMarkers?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertCapture(capture: RaceCaptureEntity): Long

    @Update
    suspend fun updateCapture(capture: RaceCaptureEntity)

    @Query("DELETE FROM race_captures WHERE id = :captureId")
    suspend fun deleteCaptureById(captureId: Long)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertMarker(marker: AthleteMarkerEntity): Long

    @Update
    suspend fun updateMarker(marker: AthleteMarkerEntity)

    @Query("DELETE FROM athlete_markers WHERE id = :markerId")
    suspend fun deleteMarkerById(markerId: Long)
}
