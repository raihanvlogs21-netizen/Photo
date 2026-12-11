package com.example.ui.capture

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.graphics.SurfaceTexture
import android.view.Surface
import android.view.TextureView
import android.view.WindowManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.CenterFocusStrong
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FiberManualRecord
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.data.model.CrossingPhotoRecord
import com.example.data.model.FpsTarget
import com.example.data.model.TriggerMode
import com.example.data.model.formatRaceTime
import com.example.export.CrossingPhotoExporter
import com.example.ui.theme.AmberTrigger
import com.example.ui.theme.CarbonBlack
import com.example.ui.theme.ElectricVolt
import com.example.ui.theme.FinishCrimson
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.TelemetryCyan
import com.example.ui.theme.TrackSurface
import com.example.ui.theme.TrackSurfaceHigh
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun CaptureScreen(
    viewModel: CaptureViewModel,
    onOpenReview: (Long) -> Unit,
    onOpenArchive: () -> Unit,
    onOpenSync: () -> Unit,
    onSignOut: () -> Unit
) {
    val context = LocalContext.current
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val liveStripBitmap by viewModel.liveStripPreview.collectAsStateWithLifecycle()

    var hasCameraPerm by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    var hasAudioPerm by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    var showEditTitleDialog by remember { mutableStateOf(false) }
    var selectedCrossing by remember { mutableStateOf<CrossingPhotoRecord?>(null) }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasCameraPerm = granted
        viewModel.onPermissionsUpdated(hasCameraPerm, hasAudioPerm)
    }

    val audioPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasAudioPerm = granted
        viewModel.onPermissionsUpdated(hasCameraPerm, hasAudioPerm)
    }

    LaunchedEffect(hasCameraPerm, hasAudioPerm) {
        viewModel.onPermissionsUpdated(hasCameraPerm, hasAudioPerm)
    }

    LaunchedEffect(state.navigateToCaptureId) {
        val id = state.navigateToCaptureId
        if (id != null) {
            viewModel.consumeNavigation()
            onOpenReview(id)
        }
    }

    Scaffold(
        containerColor = CarbonBlack,
        contentWindowInsets = WindowInsets.safeDrawing
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            // Top Telemetry Header
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(10.dp))
                        .clickable(enabled = !state.liveStats.isRecording) {
                            showEditTitleDialog = true
                        }
                        .padding(vertical = 4.dp, horizontal = 4.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(10.dp, 26.dp)
                            .clip(RoundedCornerShape(3.dp))
                            .background(FinishCrimson)
                    )
                    Spacer(Modifier.width(10.dp))
                    Column {
                        Text(
                            text = "SPLITLINE",
                            style = MaterialTheme.typography.labelSmall,
                            color = ElectricVolt
                        )
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = state.eventTitleDraft,
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onBackground,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Spacer(Modifier.width(4.dp))
                            Icon(
                                imageVector = Icons.Default.Edit,
                                contentDescription = "Edit event name",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(14.dp)
                            )
                        }
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val syncConnected = state.syncState.connectedPeerName != null
                    Surface(
                        onClick = onOpenSync,
                        shape = RoundedCornerShape(12.dp),
                        color = if (syncConnected) TelemetryCyan.copy(alpha = 0.16f) else TrackSurface,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("open_sync_button")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Default.Sync,
                                contentDescription = stringResource(R.string.cd_sync_hub),
                                tint = if (syncConnected) TelemetryCyan else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = if (syncConnected) "SYNCED" else "SYNC",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (syncConnected) TelemetryCyan else MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }

                    IconButton(
                        onClick = onOpenArchive,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .clip(RoundedCornerShape(12.dp))
                            .background(TrackSurface)
                            .testTag("open_archive_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.History,
                            contentDescription = stringResource(R.string.cd_saved_races),
                            tint = MaterialTheme.colorScheme.onSurface
                        )
                    }

                    IconButton(
                        onClick = onSignOut,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .clip(RoundedCornerShape(12.dp))
                            .background(TrackSurface)
                            .testTag("sign_out_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.Logout,
                            contentDescription = "Sign out",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            // Viewfinder Box
            BoxWithConstraints(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .background(Color(0xFF07090D))
                    .border(
                        width = if (state.liveStats.isObjectOnLine) 2.5.dp else 1.dp,
                        color = when {
                            state.liveStats.isObjectOnLine -> ElectricVolt
                            state.liveStats.isRecording -> FinishCrimson
                            state.liveStats.isLineWatchArmed -> TelemetryCyan
                            else -> MaterialTheme.colorScheme.outlineVariant
                        },
                        shape = RoundedCornerShape(18.dp)
                    )
            ) {
                if (hasCameraPerm) {
                    CameraSlitPreviewSurface(
                        previewWidth = state.cameraCapabilities.previewWidth,
                        previewHeight = state.cameraCapabilities.previewHeight,
                        sensorOrientation = state.cameraCapabilities.sensorOrientation,
                        onSurfaceReady = { tex, rot ->
                            viewModel.onSurfaceTextureAvailable(tex, rot)
                        },
                        onRotationChanged = { rot ->
                            viewModel.updateDisplayRotation(rot)
                        }
                    )
                } else {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.PhotoCamera,
                            contentDescription = null,
                            tint = FinishCrimson,
                            modifier = Modifier.size(48.dp)
                        )
                        Spacer(Modifier.height(14.dp))
                        Text(
                            text = "Finish-Line Camera Access",
                            style = MaterialTheme.typography.titleLarge,
                            color = MaterialTheme.colorScheme.onBackground
                        )
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = stringResource(R.string.permission_camera_rationale),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(18.dp))
                        Button(
                            onClick = { cameraPermissionLauncher.launch(Manifest.permission.CAMERA) },
                            colors = ButtonDefaults.buttonColors(containerColor = FinishCrimson),
                            modifier = Modifier.testTag("grant_camera_button")
                        ) {
                            Text("Enable Camera")
                        }
                    }
                }

                // Vertical Crimson Slit Guide Overlay
                val cdGuide = stringResource(R.string.cd_camera_preview)
                val objectOnLine = state.liveStats.isObjectOnLine
                Canvas(
                    modifier = Modifier
                        .fillMaxSize()
                        .semantics { contentDescription = cdGuide }
                ) {
                    val centerX = size.width / 2f
                    // Subtle slit aperture band (brightens on object touch)
                    drawLine(
                        color = if (objectOnLine) ElectricVolt.copy(alpha = 0.42f) else FinishCrimson.copy(alpha = 0.25f),
                        start = Offset(centerX, 0f),
                        end = Offset(centerX, size.height),
                        strokeWidth = if (objectOnLine) 22f else 14f
                    )
                    // Razor finish-line laser hairline
                    drawLine(
                        color = if (objectOnLine) ElectricVolt else FinishCrimson,
                        start = Offset(centerX, 0f),
                        end = Offset(centerX, size.height),
                        strokeWidth = if (objectOnLine) 4.5f else 3f
                    )
                    // Top & Bottom calibration ticks
                    drawLine(
                        color = ElectricVolt,
                        start = Offset(centerX - 18f, 24f),
                        end = Offset(centerX + 18f, 24f),
                        strokeWidth = 3f
                    )
                    drawLine(
                        color = ElectricVolt,
                        start = Offset(centerX - 18f, size.height - 24f),
                        end = Offset(centerX + 18f, size.height - 24f),
                        strokeWidth = 3f
                    )
                }

                // Top-Left Live Telemetry Readout Pill
                Row(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(12.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(CarbonBlack.copy(alpha = 0.78f))
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(9.dp)
                            .clip(CircleShape)
                            .background(
                                when {
                                    state.liveStats.isObjectOnLine -> ElectricVolt
                                    state.liveStats.isRecording -> FinishCrimson
                                    state.liveStats.isLineWatchArmed -> TelemetryCyan
                                    state.isAudioArmed -> AmberTrigger
                                    else -> ElectricVolt
                                }
                            )
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = when {
                            state.liveStats.isRecording -> formatRaceTime(state.liveStats.elapsedMs)
                            state.liveStats.isLineWatchArmed && state.liveStats.isLineCalibrating -> "CALIBRATING..."
                            state.liveStats.isLineWatchArmed -> "WATCH • ${formatRaceTime(state.liveStats.elapsedMs)}"
                            state.isAudioArmed -> "ARMED • GUN"
                            else -> "READY"
                        },
                        style = MaterialTheme.typography.labelLarge,
                        color = when {
                            state.liveStats.isObjectOnLine -> ElectricVolt
                            state.liveStats.isRecording -> FinishCrimson
                            state.liveStats.isLineWatchArmed -> TelemetryCyan
                            else -> MaterialTheme.colorScheme.onBackground
                        }
                    )
                    Spacer(Modifier.width(10.dp))
                    val fpsMeasured = state.liveStats.measuredFps
                    val fpsLabel = if (fpsMeasured > 5.0) {
                        String.format(Locale.US, "%.1f FPS", fpsMeasured)
                    } else {
                        state.preferences.preferredFps.label
                    }
                    Text(
                        text = "$fpsLabel • ${state.preferences.slitWidthPx}px",
                        style = MaterialTheme.typography.labelSmall,
                        color = TelemetryCyan
                    )
                }

                // Status / Sensor error banner
                val banner = state.liveStats.errorMessage ?: state.statusBanner
                if (!banner.isNullOrBlank()) {
                    Surface(
                        color = TrackSurfaceHigh.copy(alpha = 0.92f),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(12.dp)
                            .widthIn(max = 220.dp)
                            .clickable { viewModel.clearStatusBanner() }
                    ) {
                        Text(
                            text = banner,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                // Giant Countdown Overlay
                state.countdownRemainingSec?.let { sec ->
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(CarbonBlack.copy(alpha = 0.65f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                text = sec.toString(),
                                style = MaterialTheme.typography.displayLarge.copy(fontSize = 112.sp),
                                color = ElectricVolt
                            )
                            Spacer(Modifier.height(8.dp))
                            Text(
                                text = "TAP STOP TO CANCEL",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                // Bottom Overlay: Captured Crossing Photos & Live Slit-Scan Strip
                Column(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    androidx.compose.animation.AnimatedVisibility(
                        visible = state.capturedCrossings.isNotEmpty()
                    ) {
                        CrossingSnapshotsRibbon(
                            crossings = state.capturedCrossings,
                            onSelectCrossing = { selectedCrossing = it },
                            onClear = { viewModel.clearCrossings() }
                        )
                    }

                    androidx.compose.animation.AnimatedVisibility(
                        visible = state.liveStats.isRecording && liveStripBitmap != null
                    ) {
                        liveStripBitmap?.let { bmp ->
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(CarbonBlack.copy(alpha = 0.88f))
                                    .border(1.dp, FinishCrimson.copy(alpha = 0.6f), RoundedCornerShape(12.dp))
                                    .padding(6.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = "LIVE SLIT-SCAN STRIP",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = ElectricVolt
                                    )
                                    Text(
                                        text = "${state.liveStats.columnCount} cols",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Spacer(Modifier.height(4.dp))
                                Image(
                                    bitmap = bmp.asImageBitmap(),
                                    contentDescription = stringResource(R.string.cd_slit_strip),
                                    contentScale = ContentScale.FillBounds,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(72.dp)
                                        .clip(RoundedCornerShape(6.dp))
                                )
                            }
                        }
                    }
                }
            }

            // Bottom Precision Control Deck
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(CarbonBlack, Color(0xFF10151F))
                        )
                    )
                    .navigationBarsPadding()
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // Row 1: FPS Target & Slit Width
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    FpsTarget.entries.forEach { target ->
                        val selected = state.preferences.preferredFps == target
                        val hwSupported = when (target) {
                            FpsTarget.FPS_60 -> true
                            FpsTarget.FPS_120 -> state.cameraCapabilities.supports120Fps
                            FpsTarget.FPS_240 -> state.cameraCapabilities.supports240Fps
                        }
                        Surface(
                            onClick = {
                                if (!state.liveStats.isRecording) viewModel.selectFps(target)
                            },
                            shape = RoundedCornerShape(10.dp),
                            color = if (selected) FinishCrimson else TrackSurface,
                            modifier = Modifier.testTag("fps_${target.fps}_chip")
                        ) {
                            Column(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Text(
                                    text = target.label,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (selected) Color.White else MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = if (hwSupported) target.precisionLabel else "SENSOR MAX ${state.cameraCapabilities.maxSupportedFps}",
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                                    color = if (selected) Color.White.copy(alpha = 0.85f) else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }

                    Spacer(Modifier.width(4.dp))

                    listOf(1, 2, 4).forEach { slitPx ->
                        val selected = state.preferences.slitWidthPx == slitPx
                        Surface(
                            onClick = {
                                if (!state.liveStats.isRecording) viewModel.selectSlitWidth(slitPx)
                            },
                            shape = RoundedCornerShape(10.dp),
                            color = if (selected) TrackSurfaceHigh else TrackSurface,
                            modifier = Modifier
                                .border(
                                    width = if (selected) 1.dp else 0.dp,
                                    color = if (selected) ElectricVolt else Color.Transparent,
                                    shape = RoundedCornerShape(10.dp)
                                )
                                .testTag("slit_${slitPx}px_chip")
                        ) {
                            Text(
                                text = "${slitPx}px Slit",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (selected) ElectricVolt else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 11.dp)
                            )
                        }
                    }

                    val autoPhotoOn = state.preferences.autoLinePhotoOnRecord
                    Surface(
                        onClick = { viewModel.toggleAutoLinePhotoOnRecord() },
                        shape = RoundedCornerShape(10.dp),
                        color = if (autoPhotoOn) TelemetryCyan.copy(alpha = 0.16f) else TrackSurface,
                        modifier = Modifier
                            .border(
                                width = if (autoPhotoOn) 1.dp else 0.dp,
                                color = if (autoPhotoOn) TelemetryCyan else Color.Transparent,
                                shape = RoundedCornerShape(10.dp)
                            )
                            .testTag("auto_line_photo_toggle")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Default.PhotoCamera,
                                contentDescription = null,
                                tint = if (autoPhotoOn) TelemetryCyan else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(14.dp)
                            )
                            Spacer(Modifier.width(5.dp))
                            Text(
                                text = if (autoPhotoOn) "AUTO PHOTO ON" else "AUTO PHOTO OFF",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (autoPhotoOn) TelemetryCyan else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                // Row 2: Trigger Mode Selector
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    TriggerMode.entries.forEach { mode ->
                        val selected = state.preferences.triggerMode == mode
                        val icon = when (mode) {
                            TriggerMode.MANUAL -> Icons.Default.TouchApp
                            TriggerMode.LINE_WATCH -> Icons.Default.CenterFocusStrong
                            TriggerMode.COUNTDOWN -> Icons.Default.Timer
                            TriggerMode.AUDIO_GUN -> Icons.Default.Mic
                            TriggerMode.REMOTE_SYNC -> Icons.Default.Sync
                        }
                        Surface(
                            onClick = {
                                if (!state.liveStats.isRecording) viewModel.selectTriggerMode(mode)
                            },
                            shape = RoundedCornerShape(10.dp),
                            color = if (selected) ElectricVolt.copy(alpha = 0.16f) else TrackSurface,
                            modifier = Modifier
                                .border(
                                    width = if (selected) 1.dp else 0.dp,
                                    color = if (selected) ElectricVolt else Color.Transparent,
                                    shape = RoundedCornerShape(10.dp)
                                )
                                .testTag("trigger_mode_${mode.name.lowercase()}")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 11.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = icon,
                                    contentDescription = null,
                                    tint = if (selected) ElectricVolt else MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = mode.shortLabel,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (selected) ElectricVolt else MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    }
                }

                // Contextual Trigger Controls (Auto Line / Delay / Audio Gun / Sync)
                when (state.preferences.triggerMode) {
                    TriggerMode.LINE_WATCH -> {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(TrackSurface)
                                .padding(horizontal = 12.dp, vertical = 8.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(
                                        imageVector = Icons.Default.CenterFocusStrong,
                                        contentDescription = null,
                                        tint = TelemetryCyan,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        text = String.format(
                                            Locale.US,
                                            "LINE SENSITIVITY %.0f%%",
                                            state.preferences.lineSensitivity * 100f
                                        ),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                }
                                Text(
                                    text = when {
                                        !state.liveStats.isLineWatchArmed -> "IDLE"
                                        state.liveStats.isLineCalibrating -> "CALIBRATING"
                                        state.liveStats.isObjectOnLine -> "CROSSED!"
                                        else -> "WATCHING"
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = when {
                                        state.liveStats.isObjectOnLine -> ElectricVolt
                                        state.liveStats.isLineWatchArmed -> TelemetryCyan
                                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                                    }
                                )
                            }
                            Spacer(Modifier.height(6.dp))
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(8.dp)
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(CarbonBlack)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxHeight()
                                        .fillMaxWidth(state.liveStats.lineActivity.coerceIn(0f, 1f))
                                        .background(
                                            if (state.liveStats.isObjectOnLine) ElectricVolt else TelemetryCyan
                                        )
                                )
                            }
                            Slider(
                                value = state.preferences.lineSensitivity,
                                onValueChange = { viewModel.setLineSensitivity(it) },
                                valueRange = 0.20f..0.95f,
                                colors = SliderDefaults.colors(
                                    thumbColor = TelemetryCyan,
                                    activeTrackColor = TelemetryCyan
                                ),
                                modifier = Modifier.height(28.dp)
                            )
                        }
                    }

                    TriggerMode.COUNTDOWN -> {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = "SOLO DELAY:",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            listOf(3, 5, 10).forEach { sec ->
                                val selected = state.preferences.countdownDelaySec == sec
                                Surface(
                                    onClick = { viewModel.setCountdownDelaySec(sec) },
                                    shape = RoundedCornerShape(8.dp),
                                    color = if (selected) AmberTrigger else TrackSurface
                                ) {
                                    Text(
                                        text = "${sec}s",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = if (selected) CarbonBlack else MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                                    )
                                }
                            }
                        }
                    }

                    TriggerMode.AUDIO_GUN -> {
                        if (!hasAudioPerm) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(TrackSurface)
                                    .padding(10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = stringResource(R.string.permission_audio_rationale),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.weight(1f)
                                )
                                Spacer(Modifier.width(10.dp))
                                Button(
                                    onClick = { audioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO) },
                                    colors = ButtonDefaults.buttonColors(containerColor = AmberTrigger, contentColor = CarbonBlack),
                                    modifier = Modifier.testTag("grant_audio_button")
                                ) {
                                    Text("Allow Mic")
                                }
                            }
                        } else {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(TrackSurface)
                                    .padding(horizontal = 12.dp, vertical = 8.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Icon(
                                            imageVector = Icons.Default.GraphicEq,
                                            contentDescription = null,
                                            tint = AmberTrigger,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Spacer(Modifier.width(6.dp))
                                        Text(
                                            text = String.format(
                                                Locale.US,
                                                "MIC %.0f dB  •  GATE %.0f%%",
                                                state.audioMeter.decibels,
                                                state.preferences.audioThreshold * 100f
                                            ),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                    }
                                    Text(
                                        text = if (state.isAudioArmed) "LISTENING" else "IDLE",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (state.isAudioArmed) AmberTrigger else MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Spacer(Modifier.height(6.dp))
                                // Live Peak Bar + Threshold Marker
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(10.dp)
                                        .clip(RoundedCornerShape(5.dp))
                                        .background(CarbonBlack)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxHeight()
                                            .fillMaxWidth(state.audioMeter.peakNormalized.coerceIn(0f, 1f))
                                            .background(
                                                if (state.audioMeter.peakNormalized >= state.preferences.audioThreshold) {
                                                    FinishCrimson
                                                } else {
                                                    ElectricVolt
                                                }
                                            )
                                    )
                                }
                                Slider(
                                    value = state.preferences.audioThreshold,
                                    onValueChange = { viewModel.setAudioThreshold(it) },
                                    valueRange = 0.15f..0.90f,
                                    colors = SliderDefaults.colors(
                                        thumbColor = AmberTrigger,
                                        activeTrackColor = AmberTrigger
                                    ),
                                    modifier = Modifier.height(28.dp)
                                )
                            }
                        }
                    }

                    TriggerMode.REMOTE_SYNC -> {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(TrackSurface)
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = state.syncState.connectedPeerName?.let { "Linked: $it" }
                                        ?: "No Start-Line phone linked",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (state.syncState.connectedPeerName != null) TelemetryCyan else MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = state.syncState.statusMessage,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            TextButton(onClick = onOpenSync) {
                                Text("Configure", color = TelemetryCyan)
                            }
                        }
                    }

                    TriggerMode.MANUAL -> Unit
                }

                // Primary Capture Button Row
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceEvenly
                ) {
                    if (state.liveStats.isRecording || state.liveStats.isLineWatchArmed) {
                        FilledTonalButton(
                            onClick = { viewModel.markT0Manual() },
                            shape = RoundedCornerShape(14.dp),
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
                            modifier = Modifier.testTag("mark_t0_button")
                        ) {
                            Text(
                                text = if (state.liveStats.isLineWatchArmed && !state.liveStats.isRecording) "ZERO" else "MARK T0",
                                style = MaterialTheme.typography.labelMedium
                            )
                        }
                    } else {
                        Spacer(Modifier.width(96.dp))
                    }

                    // Main Shutter / Arm / Stop Button
                    val buttonBg = when {
                        state.liveStats.isRecording -> FinishCrimson
                        state.liveStats.isLineWatchArmed -> FinishCrimson
                        state.countdownRemainingSec != null -> AmberTrigger
                        state.isAudioArmed -> AmberTrigger
                        state.preferences.triggerMode == TriggerMode.LINE_WATCH -> TelemetryCyan
                        else -> ElectricVolt
                    }
                    val buttonFg = if (state.liveStats.isRecording || state.liveStats.isLineWatchArmed) Color.White else CarbonBlack
                    val buttonText = when {
                        state.isSaving -> "SAVING..."
                        state.liveStats.isRecording -> "STOP & INSPECT"
                        state.liveStats.isLineWatchArmed -> "STOP WATCH"
                        state.countdownRemainingSec != null -> "CANCEL"
                        state.preferences.triggerMode == TriggerMode.LINE_WATCH -> "WATCH LINE"
                        state.preferences.triggerMode == TriggerMode.AUDIO_GUN && !state.isAudioArmed -> "ARM GUN"
                        state.preferences.triggerMode == TriggerMode.AUDIO_GUN && state.isAudioArmed -> "DISARM"
                        state.preferences.triggerMode == TriggerMode.COUNTDOWN -> "START ${state.preferences.countdownDelaySec}s"
                        else -> "RECORD"
                    }

                    Button(
                        onClick = { viewModel.onPrimaryActionPressed() },
                        enabled = hasCameraPerm && !state.isSaving,
                        shape = RoundedCornerShape(28.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = buttonBg,
                            contentColor = buttonFg
                        ),
                        contentPadding = PaddingValues(horizontal = 26.dp, vertical = 16.dp),
                        modifier = Modifier
                            .height(58.dp)
                            .testTag("primary_capture_button")
                    ) {
                        if (state.isSaving) {
                            CircularProgressIndicator(
                                color = buttonFg,
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(20.dp)
                            )
                        } else {
                            Icon(
                                imageVector = if (state.liveStats.isRecording || state.liveStats.isLineWatchArmed) {
                                    Icons.Default.Stop
                                } else {
                                    Icons.Default.FiberManualRecord
                                },
                                contentDescription = null,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = buttonText,
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold)
                        )
                    }

                    Spacer(Modifier.width(96.dp))
                }
            }
        }
    }

    if (showEditTitleDialog) {
        var draft by remember(state.eventTitleDraft) { mutableStateOf(state.eventTitleDraft) }
        AlertDialog(
            onDismissRequest = { showEditTitleDialog = false },
            title = { Text("Event / Heat Name") },
            text = {
                OutlinedTextField(
                    value = draft,
                    onValueChange = { draft = it },
                    singleLine = true,
                    label = { Text("Event Name") }
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.setEventTitleDraft(draft.ifBlank { "Sprint Heat" })
                        showEditTitleDialog = false
                    }
                ) {
                    Text("Save")
                }
            },
            dismissButton = {
                TextButton(onClick = { showEditTitleDialog = false }) {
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
                CrossingPhotoExporter.buildShareIntent(
                    context = context,
                    filePath = crossing.photoFilePath,
                    title = "${state.eventTitleDraft} • ${crossing.label} (${formatRaceTime(crossing.timeMs)})"
                )?.let { intent ->
                    context.startActivity(android.content.Intent.createChooser(intent, "Share Crossing Photo").addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
                }
            }
        )
    }
}

@Composable
private fun CrossingSnapshotsRibbon(
    crossings: List<CrossingPhotoRecord>,
    onSelectCrossing: (CrossingPhotoRecord) -> Unit,
    onClear: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(CarbonBlack.copy(alpha = 0.88f))
            .border(1.dp, TelemetryCyan.copy(alpha = 0.55f), RoundedCornerShape(12.dp))
            .padding(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "LINE CROSSING PHOTOS (${crossings.size})",
                style = MaterialTheme.typography.labelSmall,
                color = TelemetryCyan
            )
            Text(
                text = "Clear",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .clickable(onClick = onClear)
                    .padding(horizontal = 6.dp, vertical = 2.dp)
            )
        }
        Spacer(Modifier.height(6.dp))
        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(crossings.reversed(), key = { "${it.index}_${it.wallClockMillis}" }) { item ->
                val thumbBitmap by produceState<Bitmap?>(initialValue = null, item.photoFilePath) {
                    value = withContext(Dispatchers.IO) {
                        runCatching {
                            val opts = BitmapFactory.Options().apply { inSampleSize = 4 }
                            BitmapFactory.decodeFile(item.photoFilePath, opts)
                        }.getOrNull()
                    }
                }
                Surface(
                    onClick = { onSelectCrossing(item) },
                    shape = RoundedCornerShape(10.dp),
                    color = TrackSurfaceHigh,
                    modifier = Modifier
                        .width(124.dp)
                        .border(1.dp, ElectricVolt.copy(alpha = 0.45f), RoundedCornerShape(10.dp))
                ) {
                    Column(modifier = Modifier.padding(5.dp)) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(64.dp)
                                .clip(RoundedCornerShape(6.dp))
                                .background(CarbonBlack),
                            contentAlignment = Alignment.Center
                        ) {
                            val bmp = thumbBitmap
                            if (bmp != null) {
                                Image(
                                    bitmap = bmp.asImageBitmap(),
                                    contentDescription = stringResource(R.string.cd_crossing_photo),
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize()
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Default.PhotoCamera,
                                    contentDescription = null,
                                    tint = TelemetryCyan,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = item.label.ifBlank { "#${item.index}" },
                            style = MaterialTheme.typography.labelSmall,
                            color = ElectricVolt,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = formatRaceTime(item.timeMs),
                            style = MaterialTheme.typography.labelMedium.copy(fontFamily = JetBrainsMonoFamily),
                            color = Color.White,
                            maxLines = 1
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun CrossingPhotoPreviewDialog(
    crossing: CrossingPhotoRecord,
    onDismiss: () -> Unit,
    onShare: () -> Unit
) {
    val fullBitmap by produceState<Bitmap?>(initialValue = null, crossing.photoFilePath) {
        value = withContext(Dispatchers.IO) {
            runCatching { BitmapFactory.decodeFile(crossing.photoFilePath) }.getOrNull()
        }
    }
    val wallClockFormatted = remember(crossing.wallClockMillis) {
        SimpleDateFormat("HH:mm:ss.SSS", Locale.US).format(Date(crossing.wallClockMillis))
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = TrackSurface,
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = crossing.label.ifBlank { "Crossing #${crossing.index}" },
                        style = MaterialTheme.typography.titleMedium,
                        color = ElectricVolt
                    )
                    Text(
                        text = "${formatRaceTime(crossing.timeMs)}  •  $wallClockFormatted",
                        style = MaterialTheme.typography.labelMedium.copy(fontFamily = JetBrainsMonoFamily),
                        color = TelemetryCyan
                    )
                }
                IconButton(onClick = onDismiss) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = "Close photo preview"
                    )
                }
            }
        },
        text = {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(280.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(CarbonBlack),
                contentAlignment = Alignment.Center
            ) {
                val bmp = fullBitmap
                if (bmp != null) {
                    Image(
                        bitmap = bmp.asImageBitmap(),
                        contentDescription = stringResource(R.string.cd_crossing_photo),
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    CircularProgressIndicator(color = TelemetryCyan)
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onShare,
                colors = ButtonDefaults.buttonColors(containerColor = TelemetryCyan, contentColor = CarbonBlack)
            ) {
                Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Share Photo")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Close")
            }
        }
    )
}

@Composable
private fun CameraSlitPreviewSurface(
    previewWidth: Int,
    previewHeight: Int,
    sensorOrientation: Int,
    onSurfaceReady: (SurfaceTexture, Int) -> Unit,
    onRotationChanged: (Int) -> Unit
) {
    val context = LocalContext.current
    var textureViewRef by remember { mutableStateOf<TextureView?>(null) }

    LaunchedEffect(previewWidth, previewHeight, sensorOrientation, textureViewRef) {
        val tv = textureViewRef ?: return@LaunchedEffect
        if (tv.width > 0 && tv.height > 0) {
            val wm = context.getSystemService(WindowManager::class.java)
            @Suppress("DEPRECATION")
            val rotation = wm?.defaultDisplay?.rotation ?: Surface.ROTATION_0
            val rotDeg = rotationToDegrees(rotation)
            onRotationChanged(rotDeg)
            configureTextureTransform(tv, previewWidth, previewHeight, rotDeg)
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            textureViewRef = null
        }
    }

    AndroidView(
        factory = { ctx ->
            TextureView(ctx).apply {
                textureViewRef = this
                surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                    override fun onSurfaceTextureAvailable(
                        surface: SurfaceTexture,
                        width: Int,
                        height: Int
                    ) {
                        val wm = ctx.getSystemService(WindowManager::class.java)
                        @Suppress("DEPRECATION")
                        val rotation = wm?.defaultDisplay?.rotation ?: Surface.ROTATION_0
                        val rotDeg = rotationToDegrees(rotation)
                        configureTextureTransform(this@apply, previewWidth, previewHeight, rotDeg)
                        onSurfaceReady(surface, rotDeg)
                    }

                    override fun onSurfaceTextureSizeChanged(
                        surface: SurfaceTexture,
                        width: Int,
                        height: Int
                    ) {
                        val wm = ctx.getSystemService(WindowManager::class.java)
                        @Suppress("DEPRECATION")
                        val rotation = wm?.defaultDisplay?.rotation ?: Surface.ROTATION_0
                        val rotDeg = rotationToDegrees(rotation)
                        onRotationChanged(rotDeg)
                        configureTextureTransform(this@apply, previewWidth, previewHeight, rotDeg)
                    }

                    override fun onSurfaceTextureDestroyed(surface: SurfaceTexture): Boolean = true
                    override fun onSurfaceTextureUpdated(surface: SurfaceTexture) {}
                }
            }
        },
        modifier = Modifier.fillMaxSize()
    )
}

private fun rotationToDegrees(rotation: Int): Int = when (rotation) {
    Surface.ROTATION_90 -> 90
    Surface.ROTATION_180 -> 180
    Surface.ROTATION_270 -> 270
    else -> 0
}

private fun configureTextureTransform(
    textureView: TextureView,
    bufferWidth: Int,
    bufferHeight: Int,
    displayRotationDeg: Int
) {
    val viewW = textureView.width.toFloat()
    val viewH = textureView.height.toFloat()
    if (viewW <= 0f || viewH <= 0f || bufferWidth <= 0 || bufferHeight <= 0) return

    val matrix = Matrix()
    val centerX = viewW / 2f
    val centerY = viewH / 2f

    val isPortraitDisplay = displayRotationDeg == 0 || displayRotationDeg == 180
    val contentW = if (isPortraitDisplay) bufferHeight.toFloat() else bufferWidth.toFloat()
    val contentH = if (isPortraitDisplay) bufferWidth.toFloat() else bufferHeight.toFloat()

    val scale = maxOf(viewW / contentW, viewH / contentH)
    val scaleX = (contentW * scale) / viewW
    val scaleY = (contentH * scale) / viewH

    if (displayRotationDeg == 90 || displayRotationDeg == 270) {
        val rot = (displayRotationDeg - 90).toFloat()
        matrix.postScale(viewH / viewW, viewW / viewH, centerX, centerY)
        matrix.postRotate(-rot, centerX, centerY)
    } else if (displayRotationDeg == 180) {
        matrix.postRotate(180f, centerX, centerY)
    }
    matrix.postScale(scaleX, scaleY, centerX, centerY)
    textureView.setTransform(matrix)
}
