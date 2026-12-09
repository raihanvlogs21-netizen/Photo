package com.example.ui.archive

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.CaptureRepository
import com.example.data.local.RaceCaptureEntity
import com.example.data.local.RaceCaptureWithMarkers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class ArchiveViewModel(
    private val captureRepository: CaptureRepository
) : ViewModel() {

    val captures: StateFlow<List<RaceCaptureWithMarkers>> =
        captureRepository.observeAllCaptures()
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5000),
                initialValue = emptyList()
            )

    fun deleteCapture(capture: RaceCaptureEntity) {
        viewModelScope.launch {
            captureRepository.deleteCapture(capture)
        }
    }

    class Factory(
        private val captureRepository: CaptureRepository
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return ArchiveViewModel(captureRepository) as T
        }
    }
}
