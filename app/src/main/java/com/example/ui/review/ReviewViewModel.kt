package com.example.ui.review

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.ui.graphics.toArgb
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.CaptureRepository
import com.example.data.local.AthleteMarkerEntity
import com.example.data.local.RaceCaptureWithMarkers
import com.example.data.model.CaptureTimingMetadata
import com.example.export.ExportResult
import com.example.export.StripExporter
import com.example.ui.theme.LaneColors
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class ReviewUiState(
    val isLoading: Boolean = true,
    val race: RaceCaptureWithMarkers? = null,
    val stripBitmap: Bitmap? = null,
    val metadata: CaptureTimingMetadata = CaptureTimingMetadata(),
    val cursorColumnIndex: Int = 0,
    val totalColumns: Int = 1,
    val cursorTimeMs: Double = 0.0,
    val isExporting: Boolean = false,
    val exportResult: ExportResult? = null,
    val toastMessage: String? = null
)

class ReviewViewModel(
    private val captureId: Long,
    private val captureRepository: CaptureRepository
) : ViewModel() {

    private val _uiState = MutableStateFlow(ReviewUiState())
    val uiState: StateFlow<ReviewUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            captureRepository.observeCapture(captureId).collect { race ->
                if (race == null) {
                    _uiState.value = _uiState.value.copy(isLoading = false, race = null)
                    return@collect
                }
                val metadata = captureRepository.parseTimingMetadata(race.capture.timingMetadataJson)
                val existingBitmap = _uiState.value.stripBitmap
                    ?: captureRepository.loadStripBitmap(race.capture.imageFilePath)

                val totalCols = when {
                    metadata.columnTimesMs.isNotEmpty() -> metadata.columnTimesMs.size
                    existingBitmap != null -> (existingBitmap.width / race.capture.slitWidthPx.coerceAtLeast(1)).coerceAtLeast(1)
                    else -> race.capture.columnCount.coerceAtLeast(1)
                }

                val currentCursor = _uiState.value.cursorColumnIndex.coerceIn(0, (totalCols - 1).coerceAtLeast(0))
                val initialCursor = if (_uiState.value.isLoading && race.markers.isNotEmpty()) {
                    race.markers.minByOrNull { it.timeOffsetMs }?.columnIndex?.coerceIn(0, totalCols - 1) ?: currentCursor
                } else {
                    currentCursor
                }

                _uiState.value = _uiState.value.copy(
                    isLoading = false,
                    race = race,
                    stripBitmap = existingBitmap,
                    metadata = metadata,
                    totalColumns = totalCols,
                    cursorColumnIndex = initialCursor,
                    cursorTimeMs = timeForColumn(initialCursor, metadata, race.capture.totalDurationMs, totalCols)
                )
            }
        }
    }

    fun setCursorColumn(columnIndex: Int) {
        val state = _uiState.value
        val clamped = columnIndex.coerceIn(0, (state.totalColumns - 1).coerceAtLeast(0))
        val duration = state.race?.capture?.totalDurationMs ?: 0.0
        _uiState.value = state.copy(
            cursorColumnIndex = clamped,
            cursorTimeMs = timeForColumn(clamped, state.metadata, duration, state.totalColumns)
        )
    }

    fun stepCursor(deltaColumns: Int) {
        setCursorColumn(_uiState.value.cursorColumnIndex + deltaColumns)
    }

    fun jumpToMarker(marker: AthleteMarkerEntity) {
        setCursorColumn(marker.columnIndex)
    }

    fun addAthleteMarker(laneNumber: Int, athleteName: String, notes: String) {
        val state = _uiState.value
        val race = state.race ?: return
        val color = LaneColors[(laneNumber - 1).coerceIn(0, LaneColors.lastIndex)].toArgb().toLong() and 0xFFFFFFFFL
        viewModelScope.launch {
            captureRepository.addMarker(
                captureId = race.capture.id,
                laneNumber = laneNumber,
                athleteName = athleteName.trim().ifBlank { "Runner L$laneNumber" },
                timeOffsetMs = state.cursorTimeMs,
                columnIndex = state.cursorColumnIndex,
                colorArgb = color,
                notes = notes.trim()
            )
            _uiState.value = _uiState.value.copy(
                toastMessage = "Tagged Lane $laneNumber at ${com.example.data.model.formatRaceTime(state.cursorTimeMs)}"
            )
        }
    }

    fun deleteMarker(markerId: Long) {
        viewModelScope.launch {
            captureRepository.deleteMarker(markerId)
        }
    }

    fun updateRaceMetadata(eventName: String, windSpeed: String, notes: String) {
        val race = _uiState.value.race ?: return
        viewModelScope.launch {
            captureRepository.updateCaptureDetails(
                capture = race.capture,
                eventName = eventName.trim().ifBlank { race.capture.eventName },
                windSpeed = windSpeed.trim(),
                notes = notes.trim()
            )
            _uiState.value = _uiState.value.copy(toastMessage = "Event details updated")
        }
    }

    fun exportVerificationImage(context: Context, shareAfter: Boolean = false) {
        val state = _uiState.value
        val race = state.race ?: return
        val rawBmp = state.stripBitmap ?: return
        if (state.isExporting) return

        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isExporting = true)
            try {
                val rendered = StripExporter.renderVerificationBitmap(rawBmp, race, state.metadata)
                val result = StripExporter.exportAndPrepareShare(
                    context = context,
                    renderedBitmap = rendered,
                    eventName = race.capture.eventName
                )
                _uiState.value = _uiState.value.copy(
                    isExporting = false,
                    exportResult = if (shareAfter) result else null,
                    toastMessage = if (result.galleryUri != null) {
                        "Saved to Pictures/SplitLine/${result.fileName}"
                    } else {
                        "Prepared ${result.fileName}"
                    }
                )
                if (shareAfter) {
                    val shareIntent = StripExporter.buildShareIntent(result.shareUri, race.capture.eventName)
                    val chooser = android.content.Intent.createChooser(shareIntent, "Share Photo Finish")
                        .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                    context.startActivity(chooser)
                }
            } catch (e: Exception) {
                _uiState.value = _uiState.value.copy(
                    isExporting = false,
                    toastMessage = "Export failed: ${e.message ?: "Error"}"
                )
            }
        }
    }

    fun clearToast() {
        _uiState.value = _uiState.value.copy(toastMessage = null)
    }

    private fun timeForColumn(
        columnIndex: Int,
        metadata: CaptureTimingMetadata,
        totalDurationMs: Double,
        totalCols: Int
    ): Double {
        if (metadata.columnTimesMs.isNotEmpty()) {
            val idx = columnIndex.coerceIn(0, metadata.columnTimesMs.lastIndex)
            return metadata.columnTimesMs[idx]
        }
        if (totalCols <= 1) return 0.0
        return (columnIndex.toDouble() / (totalCols - 1).toDouble()) * totalDurationMs
    }

    class Factory(
        private val captureId: Long,
        private val captureRepository: CaptureRepository
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return ReviewViewModel(captureId, captureRepository) as T
        }
    }
}
