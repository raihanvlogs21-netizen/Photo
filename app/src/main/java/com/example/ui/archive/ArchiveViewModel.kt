package com.example.ui.archive

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.CaptureRepository
import com.example.data.local.RaceCaptureEntity
import com.example.data.local.RaceCaptureWithMarkers
import com.example.data.remote.CloudRace
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

sealed interface CloudRacesUiState {
    data object Loading : CloudRacesUiState
    data class Success(val races: List<CloudRace>) : CloudRacesUiState
    data class Error(val message: String) : CloudRacesUiState
}

data class ArchiveUiState(
    val localCaptures: List<RaceCaptureWithMarkers> = emptyList(),
    val cloudState: CloudRacesUiState = CloudRacesUiState.Loading,
    val statusMessage: String? = null
)

class ArchiveViewModel(
    private val captureRepository: CaptureRepository,
    private val currentUserId: String
) : ViewModel() {

    private val statusMessage = MutableStateFlow<String?>(null)

    private val cloudRacesState: StateFlow<CloudRacesUiState> = captureRepository
        .observeCloudRaces(currentUserId)
        .map<List<CloudRace>, CloudRacesUiState> { CloudRacesUiState.Success(it) }
        .catch { error ->
            val firestoreError = generateSequence(error) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            if (firestoreError == null && error is CancellationException) throw error
            val rootError = firestoreError ?: error
            Log.w("ArchiveVM", "Error observing cloud races", rootError)
            emit(CloudRacesUiState.Error(rootError.message ?: "Failed to load cloud races"))
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000L),
            initialValue = CloudRacesUiState.Loading
        )

    val uiState: StateFlow<ArchiveUiState> = combine(
        captureRepository.observeAllCaptures(),
        cloudRacesState,
        statusMessage
    ) { local, cloud, msg ->
        ArchiveUiState(
            localCaptures = local,
            cloudState = cloud,
            statusMessage = msg
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000L),
        initialValue = ArchiveUiState()
    )

    fun deleteCapture(capture: RaceCaptureEntity) {
        viewModelScope.launch {
            captureRepository.deleteCapture(capture)
        }
    }

    fun deleteCloudRace(raceDocId: String) {
        viewModelScope.launch {
            captureRepository.deleteCloudOnlyRace(raceDocId)
                .onFailure { err ->
                    statusMessage.value = err.localizedMessage ?: "Failed to delete cloud race"
                }
        }
    }

    fun clearStatus() {
        statusMessage.value = null
    }

    class Factory(
        private val captureRepository: CaptureRepository,
        private val currentUserId: String
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return ArchiveViewModel(captureRepository, currentUserId) as T
        }
    }
}
