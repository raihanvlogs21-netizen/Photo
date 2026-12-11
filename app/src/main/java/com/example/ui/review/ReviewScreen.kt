package com.example.ui.review

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AddLocationAlt
import androidx.compose.material.icons.filled.Air
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.SaveAlt
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.ZoomIn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.data.local.AthleteMarkerEntity
import com.example.data.model.CrossingPhotoRecord
import com.example.data.model.formatDeltaTime
import com.example.data.model.formatRaceTime
import com.example.export.CrossingPhotoExporter
import com.example.ui.capture.CrossingPhotoPreviewDialog
import com.example.ui.theme.CarbonBlack
import com.example.ui.theme.ElectricVolt
import com.example.ui.theme.FinishCrimson
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.LaneColors
import com.example.ui.theme.TelemetryCyan
import com.example.ui.theme.TrackSlate
import com.example.ui.theme.TrackSurface
import com.example.ui.theme.TrackSurfaceHigh
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReviewScreen(
    viewModel: ReviewViewModel,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }

    var showTagDialog by remember { mutableStateOf(false) }
    var showEditRaceDialog by remember { mutableStateOf(false) }
    var selectedCrossing by remember { mutableStateOf<CrossingPhotoRecord?>(null) }

    var zoomFactor by remember { mutableFloatStateOf(1f) }
    var panOffsetNorm by remember { mutableFloatStateOf(0f) } // normalized [0..1 - 1/zoom]

    LaunchedEffect(state.toastMessage) {
        val msg = state.toastMessage
        if (msg != null) {
            snackbarHostState.showSnackbar(msg)
            viewModel.clearToast()
        }
    }

    Scaffold(
        containerColor = CarbonBlack,
        contentWindowInsets = WindowInsets.safeDrawing,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = TrackSlate),
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("review_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.cd_navigate_back)
                        )
                    }
                },
                title = {
                    val cap = state.race?.capture
                    Column(
                        modifier = Modifier
                            .clickable(enabled = cap != null) { showEditRaceDialog = true }
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = cap?.eventName ?: "Photo Finish",
                                style = MaterialTheme.typography.titleMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Spacer(Modifier.width(4.dp))
                            Icon(
                                imageVector = Icons.Default.Edit,
                                contentDescription = "Edit event details",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(14.dp)
                            )
                        }
                        if (cap != null) {
                            Text(
                                text = String.format(
                                    Locale.US,
                                    "%.1f FPS • Wind %s • %s",
                                    cap.actualFps,
                                    cap.windSpeed.ifBlank { "N/A" },
                                    cap.triggerMode
                                ),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                },
                actions = {
                    IconButton(
                        onClick = { viewModel.exportVerificationImage(context, shareAfter = false) },
                        enabled = !state.isExporting && state.stripBitmap != null,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("export_image_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.SaveAlt,
                            contentDescription = stringResource(R.string.cd_export_strip),
                            tint = ElectricVolt
                        )
                    }
                    IconButton(
                        onClick = { viewModel.exportVerificationImage(context, shareAfter = true) },
                        enabled = !state.isExporting && state.stripBitmap != null,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("share_image_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Share,
                            contentDescription = stringResource(R.string.cd_share_strip),
                            tint = TelemetryCyan
                        )
                    }
                }
            )
        }
    ) { innerPadding ->
        if (state.isLoading) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator(color = FinishCrimson)
            }
            return@Scaffold
        }

        val race = state.race
        val stripBitmap = state.stripBitmap
        if (race == null || stripBitmap == null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
                contentAlignment = Alignment.Center
            ) {
                Text("Capture strip could not be loaded.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            return@Scaffold
        }

        val sortedMarkers = remember(race.markers) {
            race.markers.sortedBy { it.timeOffsetMs }
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            // Zoom Preset Strip Bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(TrackSlate)
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Default.ZoomIn,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(16.dp)
                    )
                    listOf(1f, 2f, 4f, 8f).forEach { z ->
                        val active = kotlin.math.abs(zoomFactor - z) < 0.25f
                        Surface(
                            onClick = {
                                val cursorNorm = if (state.totalColumns > 1) {
                                    state.cursorColumnIndex.toFloat() / (state.totalColumns - 1).toFloat()
                                } else 0.5f
                                zoomFactor = z
                                val span = 1f / z
                                panOffsetNorm = (cursorNorm - span / 2f).coerceIn(0f, (1f - span).coerceAtLeast(0f))
                            },
                            shape = RoundedCornerShape(8.dp),
                            color = if (active) FinishCrimson else TrackSurface
                        ) {
                            Text(
                                text = "${z.toInt()}x",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (active) Color.White else MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                            )
                        }
                    }
                }

                Text(
                    text = "DRAG HAIRLINE TO SCRUB",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            // Interactive Photo-Finish Strip Canvas + Vertical Crimson Hairline
            SlitStripScrubberCanvas(
                stripBitmap = stripBitmap,
                totalColumns = state.totalColumns,
                totalDurationMs = race.capture.totalDurationMs,
                cursorColumnIndex = state.cursorColumnIndex,
                markers = sortedMarkers,
                zoomFactor = zoomFactor,
                panOffsetNorm = panOffsetNorm,
                onPanZoom = { newZoom, newPan ->
                    zoomFactor = newZoom
                    panOffsetNorm = newPan
                },
                onCursorColumnChanged = { col ->
                    viewModel.setCursorColumn(col)
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(250.dp)
            )

            // Precision Timestamp Readout & Frame Stepper
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(TrackSlate)
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(
                            text = "CURSOR TIMESTAMP",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = formatRaceTime(state.cursorTimeMs),
                            style = MaterialTheme.typography.displayMedium.copy(
                                fontFamily = JetBrainsMonoFamily,
                                fontSize = 32.sp
                            ),
                            color = FinishCrimson,
                            modifier = Modifier.testTag("cursor_time_readout")
                        )
                    }

                    Button(
                        onClick = { showTagDialog = true },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = ElectricVolt,
                            contentColor = CarbonBlack
                        ),
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("tag_athlete_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.AddLocationAlt,
                            contentDescription = stringResource(R.string.cd_tag_athlete),
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text("Tag Athlete", style = MaterialTheme.typography.labelLarge)
                    }
                }

                // Frame Stepper Controls
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FilledTonalButton(
                            onClick = { viewModel.stepCursor(-5) },
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                            modifier = Modifier.minimumInteractiveComponentSize()
                        ) {
                            Text("-5F", style = MaterialTheme.typography.labelMedium)
                        }
                        FilledTonalButton(
                            onClick = { viewModel.stepCursor(-1) },
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("step_prev_frame_button")
                        ) {
                            Icon(
                                Icons.Default.ChevronLeft,
                                contentDescription = stringResource(R.string.cd_step_prev_frame),
                                modifier = Modifier.size(18.dp)
                            )
                            Text("1F", style = MaterialTheme.typography.labelMedium)
                        }
                    }

                    Text(
                        text = "COL ${state.cursorColumnIndex + 1}/${state.totalColumns}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FilledTonalButton(
                            onClick = { viewModel.stepCursor(1) },
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("step_next_frame_button")
                        ) {
                            Text("1F", style = MaterialTheme.typography.labelMedium)
                            Icon(
                                Icons.Default.ChevronRight,
                                contentDescription = stringResource(R.string.cd_step_next_frame),
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        FilledTonalButton(
                            onClick = { viewModel.stepCursor(5) },
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                            modifier = Modifier.minimumInteractiveComponentSize()
                        ) {
                            Text("+5F", style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
            }

            // Tagged Athletes Leaderboard & Splits
            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentPadding = PaddingValues(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (sortedMarkers.isEmpty()) {
                    item {
                        Card(
                            colors = CardDefaults.cardColors(containerColor = TrackSurface),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(16.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Flag,
                                    contentDescription = null,
                                    tint = ElectricVolt,
                                    modifier = Modifier.size(28.dp)
                                )
                                Spacer(Modifier.width(12.dp))
                                Column {
                                    Text(
                                        text = "No Athletes Tagged Yet",
                                        style = MaterialTheme.typography.titleMedium
                                    )
                                    Text(
                                        text = "Drag the red hairline across a runner's torso and tap Tag Athlete to log official finish times and splits.",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                } else {
                    val leaderTime = sortedMarkers.first().timeOffsetMs
                    itemsIndexed(sortedMarkers, key = { _, item -> item.id }) { rank, marker ->
                        val laneColor = Color(marker.colorArgb.toInt())
                        val deltaStr = if (rank == 0) "WIN" else formatDeltaTime(marker.timeOffsetMs - leaderTime)
                        Surface(
                            onClick = { viewModel.jumpToMarker(marker) },
                            color = TrackSurface,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .border(
                                    width = if (marker.columnIndex == state.cursorColumnIndex) 1.dp else 0.dp,
                                    color = if (marker.columnIndex == state.cursorColumnIndex) laneColor else Color.Transparent,
                                    shape = RoundedCornerShape(12.dp)
                                )
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "#${rank + 1}",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = if (rank == 0) ElectricVolt else MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.width(30.dp)
                                )
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(laneColor)
                                        .padding(horizontal = 8.dp, vertical = 4.dp)
                                ) {
                                    Text(
                                        text = "L${marker.laneNumber}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = CarbonBlack,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                                Spacer(Modifier.width(10.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = marker.athleteName,
                                        style = MaterialTheme.typography.titleMedium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    if (marker.notes.isNotBlank()) {
                                        Text(
                                            text = marker.notes,
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                                Column(horizontalAlignment = Alignment.End) {
                                    Text(
                                        text = formatRaceTime(marker.timeOffsetMs),
                                        style = MaterialTheme.typography.labelLarge.copy(fontFamily = JetBrainsMonoFamily),
                                        color = MaterialTheme.colorScheme.onBackground
                                    )
                                    Text(
                                        text = deltaStr,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (rank == 0) ElectricVolt else TelemetryCyan
                                    )
                                }
                                val linkedPhoto = remember(state.metadata.crossingSnapshots, marker.columnIndex, marker.timeOffsetMs) {
                                    state.metadata.crossingSnapshots.firstOrNull {
                                        it.columnIndex == marker.columnIndex ||
                                            kotlin.math.abs(it.timeMs - marker.timeOffsetMs) < 5.0
                                    }
                                }
                                if (linkedPhoto != null) {
                                    IconButton(
                                        onClick = { selectedCrossing = linkedPhoto },
                                        modifier = Modifier.minimumInteractiveComponentSize()
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.PhotoCamera,
                                            contentDescription = stringResource(R.string.cd_crossing_photo),
                                            tint = TelemetryCyan,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                                IconButton(
                                    onClick = { viewModel.deleteMarker(marker.id) },
                                    modifier = Modifier.minimumInteractiveComponentSize()
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Close,
                                        contentDescription = "Remove athlete marker",
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    }
                }

                if (race.capture.notes.isNotBlank() || race.capture.windSpeed.isNotBlank()) {
                    item {
                        Surface(
                            color = TrackSurfaceHigh.copy(alpha = 0.6f),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Air,
                                    contentDescription = null,
                                    tint = TelemetryCyan,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = "Wind: ${race.capture.windSpeed.ifBlank { "N/A" }}   •   ${race.capture.notes.ifBlank { "Tap header to add event notes" }}",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showTagDialog) {
        TagAthleteDialog(
            cursorTimeMs = state.cursorTimeMs,
            suggestedLane = (state.race?.markers?.size ?: 0) % 8 + 1,
            onDismiss = { showTagDialog = false },
            onConfirm = { lane, name, notes ->
                viewModel.addAthleteMarker(lane, name, notes)
                showTagDialog = false
            }
        )
    }

    if (showEditRaceDialog && state.race != null) {
        val cap = state.race!!.capture
        var eventDraft by remember(cap.id) { mutableStateOf(cap.eventName) }
        var windDraft by remember(cap.id) { mutableStateOf(cap.windSpeed) }
        var notesDraft by remember(cap.id) { mutableStateOf(cap.notes) }

        AlertDialog(
            onDismissRequest = { showEditRaceDialog = false },
            title = { Text("Event & Wind Notes") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = eventDraft,
                        onValueChange = { eventDraft = it },
                        label = { Text("Event Name") },
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = windDraft,
                        onValueChange = { windDraft = it },
                        label = { Text("Wind Reading (e.g. +1.2 m/s)") },
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = notesDraft,
                        onValueChange = { notesDraft = it },
                        label = { Text("Meet / Track Notes") },
                        maxLines = 3
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.updateRaceMetadata(eventDraft, windDraft, notesDraft)
                        showEditRaceDialog = false
                    }
                ) {
                    Text("Save")
                }
            },
            dismissButton = {
                TextButton(onClick = { showEditRaceDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }

    selectedCrossing?.let { crossing ->
        CrossingPhotoPreviewDialog(
            crossing = crossing,
            onDismiss = { selectedCrossing = null },
            onShare = {
                val eventTitle = state.race?.capture?.eventName ?: "Photo Finish"
                CrossingPhotoExporter.buildShareIntent(
                    context = context,
                    filePath = crossing.photoFilePath,
                    title = "$eventTitle • ${crossing.label} (${formatRaceTime(crossing.timeMs)})"
                )?.let { intent ->
                    context.startActivity(
                        android.content.Intent.createChooser(intent, "Share Crossing Photo")
                            .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                    )
                }
            }
        )
    }
}

@Composable
private fun SlitStripScrubberCanvas(
    stripBitmap: android.graphics.Bitmap,
    totalColumns: Int,
    totalDurationMs: Double,
    cursorColumnIndex: Int,
    markers: List<AthleteMarkerEntity>,
    zoomFactor: Float,
    panOffsetNorm: Float,
    onPanZoom: (Float, Float) -> Unit,
    onCursorColumnChanged: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val imageBitmap = remember(stripBitmap) { stripBitmap.asImageBitmap() }
    val textMeasurer: TextMeasurer = rememberTextMeasurer()
    val cdStrip = stringResource(R.string.cd_slit_strip)

    BoxWithConstraints(
        modifier = modifier
            .background(Color(0xFF07090D))
            .semantics { contentDescription = cdStrip }
    ) {
        val visibleSpanNorm = (1f / zoomFactor).coerceIn(0.05f, 1f)
        val clampedPan = panOffsetNorm.coerceIn(0f, (1f - visibleSpanNorm).coerceAtLeast(0f))

        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(totalColumns, zoomFactor, clampedPan) {
                    detectTapGestures { offset ->
                        val normInView = (offset.x / size.width.toFloat()).coerceIn(0f, 1f)
                        val globalNorm = (clampedPan + normInView * visibleSpanNorm).coerceIn(0f, 1f)
                        val col = (globalNorm * (totalColumns - 1).coerceAtLeast(1)).toInt()
                        onCursorColumnChanged(col)
                    }
                }
                .pointerInput(totalColumns, zoomFactor, clampedPan) {
                    detectDragGestures { change, dragAmount ->
                        change.consume()
                        val normInView = (change.position.x / size.width.toFloat()).coerceIn(0f, 1f)
                        val globalNorm = (clampedPan + normInView * visibleSpanNorm).coerceIn(0f, 1f)
                        val col = (globalNorm * (totalColumns - 1).coerceAtLeast(1)).toInt()
                        onCursorColumnChanged(col)
                    }
                }
                .pointerInput(zoomFactor, clampedPan) {
                    detectTransformGestures { _, pan, zoom, _ ->
                        if (zoom != 1f) {
                            val newZoom = (zoomFactor * zoom).coerceIn(1f, 10f)
                            val newSpan = 1f / newZoom
                            val panShift = -pan.x / size.width.toFloat() * newSpan
                            val newPan = (clampedPan + panShift).coerceIn(0f, (1f - newSpan).coerceAtLeast(0f))
                            onPanZoom(newZoom, newPan)
                        } else if (zoomFactor > 1.05f && kotlin.math.abs(pan.x) > 4f) {
                            // Two-finger pan when zoomed
                            val panShift = -pan.x / size.width.toFloat() * visibleSpanNorm
                            val newPan = (clampedPan + panShift).coerceIn(0f, (1f - visibleSpanNorm).coerceAtLeast(0f))
                            onPanZoom(zoomFactor, newPan)
                        }
                    }
                }
        ) {
            val rulerHeight = 28.dp.toPx()
            val stripTop = rulerHeight
            val stripHeight = (size.height - rulerHeight).coerceAtLeast(1f)

            // Draw zoomed slice of slit-scan strip bitmap
            val srcX = (clampedPan * imageBitmap.width).toInt().coerceIn(0, (imageBitmap.width - 1).coerceAtLeast(0))
            val srcW = (visibleSpanNorm * imageBitmap.width).toInt().coerceIn(1, (imageBitmap.width - srcX).coerceAtLeast(1))
            drawImage(
                image = imageBitmap,
                srcOffset = IntOffset(srcX, 0),
                srcSize = IntSize(srcW, imageBitmap.height),
                dstOffset = IntOffset(0, stripTop.toInt()),
                dstSize = IntSize(size.width.toInt(), stripHeight.toInt())
            )

            // Ruler Background
            drawRect(
                color = TrackSlate.copy(alpha = 0.92f),
                topLeft = Offset.Zero,
                size = androidx.compose.ui.geometry.Size(size.width, rulerHeight)
            )

            // Time ruler ticks
            val tickCount = 5
            for (i in 0..tickCount) {
                val fracInView = i.toFloat() / tickCount.toFloat()
                val x = fracInView * size.width
                val globalNorm = clampedPan + fracInView * visibleSpanNorm
                val tMs = globalNorm * totalDurationMs
                drawLine(
                    color = Color.White.copy(alpha = 0.2f),
                    start = Offset(x, stripTop),
                    end = Offset(x, size.height),
                    strokeWidth = 1f
                )
                drawLine(
                    color = Color.White.copy(alpha = 0.55f),
                    start = Offset(x, rulerHeight - 8.dp.toPx()),
                    end = Offset(x, rulerHeight),
                    strokeWidth = 1.5f
                )
                if (i < tickCount) {
                    val labelLayout = textMeasurer.measure(
                        text = formatRaceTime(tMs),
                        style = TextStyle(
                            color = Color(0xFFD5DFEE),
                            fontSize = 10.sp,
                            fontFamily = JetBrainsMonoFamily
                        )
                    )
                    drawText(
                        textLayoutResult = labelLayout,
                        topLeft = Offset(x + 4.dp.toPx(), 4.dp.toPx())
                    )
                }
            }

            // Tagged Athlete Markers
            markers.forEach { marker ->
                val markerNorm = if (totalColumns > 1) {
                    marker.columnIndex.toFloat() / (totalColumns - 1).toFloat()
                } else 0f
                val viewFrac = (markerNorm - clampedPan) / visibleSpanNorm
                if (viewFrac in -0.02f..1.02f) {
                    val x = viewFrac * size.width
                    val mColor = Color(marker.colorArgb.toInt())
                    drawLine(
                        color = mColor,
                        start = Offset(x, stripTop),
                        end = Offset(x, size.height),
                        strokeWidth = 2.5.dp.toPx()
                    )
                    drawCircle(
                        color = mColor,
                        radius = 5.dp.toPx(),
                        center = Offset(x, stripTop + 8.dp.toPx())
                    )
                }
            }

            // Active Interactive Vertical Red Hairline Cursor
            val cursorNorm = if (totalColumns > 1) {
                cursorColumnIndex.toFloat() / (totalColumns - 1).toFloat()
            } else 0f
            val cursorViewFrac = (cursorNorm - clampedPan) / visibleSpanNorm
            if (cursorViewFrac in -0.05f..1.05f) {
                val cx = (cursorViewFrac * size.width).coerceIn(0f, size.width)
                drawLine(
                    color = FinishCrimson.copy(alpha = 0.25f),
                    start = Offset(cx, stripTop),
                    end = Offset(cx, size.height),
                    strokeWidth = 10.dp.toPx()
                )
                drawLine(
                    color = FinishCrimson,
                    start = Offset(cx, 0f),
                    end = Offset(cx, size.height),
                    strokeWidth = 2.dp.toPx()
                )
                // Scrubber diamond handle at top
                drawCircle(
                    color = FinishCrimson,
                    radius = 7.dp.toPx(),
                    center = Offset(cx, rulerHeight)
                )
                drawCircle(
                    color = Color.White,
                    radius = 7.dp.toPx(),
                    center = Offset(cx, rulerHeight),
                    style = Stroke(width = 1.5.dp.toPx())
                )
            }
        }
    }
}

@Composable
private fun TagAthleteDialog(
    cursorTimeMs: Double,
    suggestedLane: Int,
    onDismiss: () -> Unit,
    onConfirm: (lane: Int, name: String, notes: String) -> Unit
) {
    var selectedLane by remember { mutableIntStateOf(suggestedLane.coerceIn(1, 8)) }
    var nameDraft by remember { mutableStateOf("") }
    var notesDraft by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Column {
                Text("Tag Athlete Finish")
                Text(
                    text = "Cursor at ${formatRaceTime(cursorTimeMs)}",
                    style = MaterialTheme.typography.labelMedium,
                    color = FinishCrimson
                )
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Lane", style = MaterialTheme.typography.labelMedium)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    (1..8).forEach { lane ->
                        val laneColor = LaneColors[lane - 1]
                        val selected = selectedLane == lane
                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .clip(CircleShape)
                                .background(if (selected) laneColor else TrackSurfaceHigh)
                                .border(
                                    width = if (selected) 2.dp else 1.dp,
                                    color = laneColor,
                                    shape = CircleShape
                                )
                                .clickable { selectedLane = lane },
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = lane.toString(),
                                style = MaterialTheme.typography.labelMedium,
                                color = if (selected) CarbonBlack else Color.White,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }

                OutlinedTextField(
                    value = nameDraft,
                    onValueChange = { nameDraft = it },
                    label = { Text("Athlete Name / Bib") },
                    placeholder = { Text("Runner L$selectedLane") },
                    singleLine = true
                )

                OutlinedTextField(
                    value = notesDraft,
                    onValueChange = { notesDraft = it },
                    label = { Text("Split / Torso Note (Optional)") },
                    singleLine = true
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(selectedLane, nameDraft, notesDraft) },
                colors = ButtonDefaults.buttonColors(
                    containerColor = ElectricVolt,
                    contentColor = CarbonBlack
                )
            ) {
                Text("Save Marker")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}
