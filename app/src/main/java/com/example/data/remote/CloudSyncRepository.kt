package com.example.data.remote

import android.content.Context
import com.example.R
import com.example.data.local.AthleteMarkerEntity
import com.example.data.local.RaceCaptureEntity
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await

class CloudSyncRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth
) {
    constructor(context: Context) : this(
        FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        )
    )

    private fun requireUserId(): String {
        val uid = auth.currentUser?.uid
        check(!uid.isNullOrBlank()) { "User must be signed in with Google before accessing Firestore." }
        return uid
    }

    fun raceDocIdFor(localCapture: RaceCaptureEntity): String =
        "race_${localCapture.createdAtMillis}_${localCapture.id}"

    fun markerDocIdFor(markerId: Long): String = "marker_$markerId"

    suspend fun ensureUserProfile(displayName: String, email: String?): Result<Unit> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}"
        return try {
            val uid = requireUserId()
            val safeName = displayName.trim().ifBlank { "SplitLine Official" }.take(80)
            val safeEmail = email?.trim()?.takeIf { it.isNotEmpty() }?.take(160)
            val docRef = db.collection("users").document(uid)
            docPath = docRef.path

            val snap = docRef.get().await()
            if (snap.exists()) {
                val updates = mutableMapOf<String, Any>(
                    "displayName" to safeName,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                if (safeEmail != null) {
                    updates["email"] = safeEmail
                }
                docRef.update(updates).await()
            } else {
                val payload = mutableMapOf<String, Any>(
                    "userId" to uid,
                    "displayName" to safeName,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                if (safeEmail != null) {
                    payload["email"] = safeEmail
                }
                docRef.set(payload).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, docPath)
            Result.failure(e)
        }
    }

    fun observeCloudRaces(userId: String): Flow<List<CloudRace>> = flow {
        if (userId.isBlank() || auth.currentUser?.uid != userId) {
            emit(emptyList())
            return@flow
        }
        val path = "users/$userId/races"
        emitAll(
            db.collection("users")
                .document(userId)
                .collection("races")
                .orderBy("recordedAtMillis", Query.Direction.DESCENDING)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        CloudRace::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == userId) {
                        handleFirestoreError(exceptionToLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    suspend fun createCloudRace(
        localCapture: RaceCaptureEntity,
        winningTimeMs: Double? = null,
        athleteCount: Int = 0
    ): Result<String> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/races"
        return try {
            val uid = requireUserId()
            val raceId = raceDocIdFor(localCapture)
            val docRef = db.collection("users").document(uid).collection("races").document(raceId)
            docPath = docRef.path

            val safeEvent = localCapture.eventName.trim().ifBlank { "Photo Finish" }.take(100)
            val safeTrigger = localCapture.triggerMode.trim().ifBlank { "MANUAL" }.take(32)
            val safeWind = localCapture.windSpeed.trim().take(32)
            val safeNotes = localCapture.notes.trim().take(500)
            val safeCols = localCapture.columnCount.coerceIn(0, 20000)
            val safeTargetFps = localCapture.targetFps.coerceIn(15, 480)
            val safeActualFps = localCapture.actualFps.coerceIn(1.0, 480.0)
            val safeDuration = localCapture.totalDurationMs.coerceAtLeast(0.0)
            val safeAthleteCount = athleteCount.coerceIn(0, 64)

            val payload = mutableMapOf<String, Any>(
                "userId" to uid,
                "localCaptureId" to localCapture.id.coerceAtLeast(0L),
                "eventName" to safeEvent,
                "recordedAtMillis" to localCapture.createdAtMillis.coerceAtLeast(1L),
                "targetFps" to safeTargetFps,
                "actualFps" to safeActualFps,
                "triggerMode" to safeTrigger,
                "totalDurationMs" to safeDuration,
                "columnCount" to safeCols,
                "windSpeed" to safeWind,
                "notes" to safeNotes,
                "athleteCount" to safeAthleteCount,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            if (winningTimeMs != null && winningTimeMs >= 0.0) {
                payload["winningTimeMs"] = winningTimeMs
            }

            docRef.set(payload).await()
            Result.success(raceId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun updateCloudRaceMetadata(
        localCapture: RaceCaptureEntity,
        winningTimeMs: Double?,
        athleteCount: Int
    ): Result<Unit> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/races"
        return try {
            val uid = requireUserId()
            val raceId = raceDocIdFor(localCapture)
            val docRef = db.collection("users").document(uid).collection("races").document(raceId)
            docPath = docRef.path

            val snap = docRef.get().await()
            if (!snap.exists()) {
                createCloudRace(localCapture, winningTimeMs, athleteCount).map { }
            } else {
                val updates = mutableMapOf<String, Any>(
                    "eventName" to localCapture.eventName.trim().ifBlank { "Photo Finish" }.take(100),
                    "windSpeed" to localCapture.windSpeed.trim().take(32),
                    "notes" to localCapture.notes.trim().take(500),
                    "athleteCount" to athleteCount.coerceIn(0, 64),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                if (winningTimeMs != null && winningTimeMs >= 0.0) {
                    updates["winningTimeMs"] = winningTimeMs
                }
                docRef.update(updates).await()
                Result.success(Unit)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun upsertCloudMarker(
        localCapture: RaceCaptureEntity,
        marker: AthleteMarkerEntity,
        winningTimeMs: Double?,
        athleteCount: Int
    ): Result<Unit> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/races"
        return try {
            val uid = requireUserId()
            val raceId = raceDocIdFor(localCapture)
            val raceRef = db.collection("users").document(uid).collection("races").document(raceId)
            if (!raceRef.get().await().exists()) {
                createCloudRace(localCapture, winningTimeMs, athleteCount).getOrThrow()
            }

            val markerId = markerDocIdFor(marker.id)
            val markerRef = raceRef.collection("markers").document(markerId)
            docPath = markerRef.path

            val safeLane = marker.laneNumber.coerceIn(1, 16)
            val safeName = marker.athleteName.trim().ifBlank { "Runner L$safeLane" }.take(80)
            val safeTime = marker.timeOffsetMs.coerceAtLeast(0.0)
            val safeCol = marker.columnIndex.coerceIn(0, 20000)
            val safeNotes = marker.notes.trim().take(200)

            val snap = markerRef.get().await()
            if (!snap.exists()) {
                val payload = mapOf<String, Any>(
                    "userId" to uid,
                    "raceId" to raceId,
                    "laneNumber" to safeLane,
                    "athleteName" to safeName,
                    "timeOffsetMs" to safeTime,
                    "columnIndex" to safeCol,
                    "colorArgb" to marker.colorArgb,
                    "notes" to safeNotes,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                markerRef.set(payload).await()
            } else {
                val updates = mapOf<String, Any>(
                    "laneNumber" to safeLane,
                    "athleteName" to safeName,
                    "timeOffsetMs" to safeTime,
                    "columnIndex" to safeCol,
                    "colorArgb" to marker.colorArgb,
                    "notes" to safeNotes,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                markerRef.update(updates).await()
            }
            updateCloudRaceMetadata(localCapture, winningTimeMs, athleteCount)
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, docPath)
            Result.failure(e)
        }
    }

    suspend fun deleteCloudMarker(
        localCapture: RaceCaptureEntity,
        markerId: Long,
        winningTimeMs: Double?,
        athleteCount: Int
    ): Result<Unit> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/races"
        return try {
            val uid = requireUserId()
            val raceId = raceDocIdFor(localCapture)
            val markerRef = db.collection("users").document(uid)
                .collection("races").document(raceId)
                .collection("markers").document(markerDocIdFor(markerId))
            docPath = markerRef.path
            markerRef.delete().await()
            updateCloudRaceMetadata(localCapture, winningTimeMs, athleteCount)
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, docPath)
            Result.failure(e)
        }
    }

    suspend fun deleteCloudRace(raceDocId: String): Result<Unit> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/races/$raceDocId"
        return try {
            val uid = requireUserId()
            require(raceDocId.isNotBlank()) { "Race ID must not be blank" }
            val raceRef = db.collection("users").document(uid).collection("races").document(raceDocId)
            docPath = raceRef.path
            // Delete markers subcollection first
            val markers = raceRef.collection("markers").get().await()
            for (doc in markers.documents) {
                doc.reference.delete().await()
            }
            raceRef.delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, docPath)
            Result.failure(e)
        }
    }
}
