package com.example.ui.archive

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.data.model.formatRaceTime
import com.example.ui.theme.CarbonBlack
import com.example.ui.theme.ElectricVolt
import com.example.ui.theme.FinishCrimson
import com.example.ui.theme.TelemetryCyan
import com.example.ui.theme.TrackSlate
import com.example.ui.theme.TrackSurface
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ArchiveScreen(
    viewModel: ArchiveViewModel,
    onBack: () -> Unit,
    onOpenCapture: (Long) -> Unit
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(state.statusMessage) {
        val msg = state.statusMessage
        if (msg != null) {
            snackbarHostState.showSnackbar(msg)
            viewModel.clearStatus()
        }
    }

    val localCaptures = state.localCaptures
    val localSyncKeys = remember(localCaptures) {
        localCaptures.map { "race_${it.capture.createdAtMillis}_${it.capture.id}" }.toSet()
    }
    val cloudOnlyRaces = remember(state.cloudState, localSyncKeys) {
        when (val cs = state.cloudState) {
            is CloudRacesUiState.Success -> cs.races.filterNot { it.id in localSyncKeys }
            else -> emptyList()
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
                            .testTag("archive_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.cd_navigate_back)
                        )
                    }
                },
                title = {
                    Column {
                        Text("Saved Photo Finishes", style = MaterialTheme.typography.titleLarge)
                        val cloudTotal = (state.cloudState as? CloudRacesUiState.Success)?.races?.size ?: 0
                        Text(
                            text = "${localCaptures.size} on device • $cloudTotal cloud synced",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            )
        }
    ) { innerPadding ->
        if (localCaptures.isEmpty() && cloudOnlyRaces.isEmpty() && state.cloudState !is CloudRacesUiState.Error) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Icon(
                    imageVector = Icons.Default.Timer,
                    contentDescription = null,
                    tint = FinishCrimson,
                    modifier = Modifier.size(56.dp)
                )
                Spacer(Modifier.height(14.dp))
                Text(
                    text = "No Photo Finishes Yet",
                    style = MaterialTheme.typography.headlineMedium
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "Record a slit-scan race strip from the Capture Studio to inspect splits, tag lanes, and sync results to your cloud ledger.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(20.dp))
                Button(
                    onClick = onBack,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = ElectricVolt,
                        contentColor = CarbonBlack
                    )
                ) {
                    Icon(Icons.Default.PhotoCamera, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text("Back to Camera")
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
                contentPadding = PaddingValues(14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (state.cloudState is CloudRacesUiState.Error) {
                    val err = (state.cloudState as CloudRacesUiState.Error).message
                    item {
                        Surface(
                            color = FinishCrimson.copy(alpha = 0.16f),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Default.CloudOff, contentDescription = null, tint = FinishCrimson)
                                Spacer(Modifier.width(10.dp))
                                Text(
                                    text = "Cloud Sync: $err",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    }
                }

                items(localCaptures, key = { "local_${it.capture.id}" }) { race ->
                    val cap = race.capture
                    val synced = (state.cloudState as? CloudRacesUiState.Success)
                        ?.races
                        ?.any { it.id == "race_${cap.createdAtMillis}_${cap.id}" } == true

                    val thumbBitmap by produceState<Bitmap?>(initialValue = null, cap.imageFilePath) {
                        value = withContext(Dispatchers.IO) {
                            val file = File(cap.imageFilePath)
                            if (!file.exists()) return@withContext null
                            val opts = BitmapFactory.Options().apply { inSampleSize = 2 }
                            BitmapFactory.decodeFile(file.absolutePath, opts)
                        }
                    }
                    val winningTime = race.markers.minByOrNull { it.timeOffsetMs }?.timeOffsetMs
                    val dateStr = SimpleDateFormat("MMM d, HH:mm", Locale.US)
                        .format(Date(cap.createdAtMillis))

                    Card(
                        onClick = { onOpenCapture(cap.id) },
                        colors = CardDefaults.cardColors(containerColor = TrackSurface),
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("archive_card_${cap.id}")
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = cap.eventName,
                                        style = MaterialTheme.typography.titleMedium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = String.format(
                                            Locale.US,
                                            "%s  •  %.1f FPS  •  %s",
                                            dateStr,
                                            cap.actualFps,
                                            cap.triggerMode
                                        ),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }

                                if (synced) {
                                    Icon(
                                        imageVector = Icons.Default.CloudDone,
                                        contentDescription = "Synced to cloud",
                                        tint = TelemetryCyan,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(Modifier.width(6.dp))
                                }

                                IconButton(
                                    onClick = { viewModel.deleteCapture(cap) },
                                    modifier = Modifier
                                        .minimumInteractiveComponentSize()
                                        .testTag("delete_capture_${cap.id}")
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.DeleteOutline,
                                        contentDescription = stringResource(R.string.cd_delete_capture),
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }

                            Spacer(Modifier.height(8.dp))

                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(78.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(Color(0xFF07090D))
                            ) {
                                thumbBitmap?.let { bmp ->
                                    Image(
                                        bitmap = bmp.asImageBitmap(),
                                        contentDescription = stringResource(R.string.cd_slit_strip),
                                        contentScale = ContentScale.FillBounds,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                }
                            }

                            Spacer(Modifier.height(8.dp))

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = CarbonBlack
                                ) {
                                    Text(
                                        text = "${race.markers.size} Athletes Tagged",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = TelemetryCyan,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                    )
                                }

                                Text(
                                    text = winningTime?.let { "WIN ${formatRaceTime(it)}" }
                                        ?: "SPAN ${formatRaceTime(cap.totalDurationMs)}",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = ElectricVolt
                                )
                            }
                        }
                    }
                }

                if (cloudOnlyRaces.isNotEmpty()) {
                    item {
                        Text(
                            text = "CLOUD LEDGER (OTHER DEVICES)",
                            style = MaterialTheme.typography.labelSmall,
                            color = TelemetryCyan,
                            modifier = Modifier.padding(top = 6.dp)
                        )
                    }

                    items(cloudOnlyRaces, key = { "cloud_${it.id}" }) { cloudRace ->
                        val dateStr = SimpleDateFormat("MMM d, HH:mm", Locale.US)
                            .format(Date(cloudRace.recordedAtMillis))
                        Card(
                            colors = CardDefaults.cardColors(containerColor = TrackSurface),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = cloudRace.eventName,
                                        style = MaterialTheme.typography.titleMedium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = String.format(
                                            Locale.US,
                                            "%s • %.1f FPS • %d athletes",
                                            dateStr,
                                            cloudRace.actualFps,
                                            cloudRace.athleteCount ?: 0
                                        ),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Column(horizontalAlignment = Alignment.End) {
                                    Text(
                                        text = cloudRace.winningTimeMs?.let { "WIN ${formatRaceTime(it)}" }
                                            ?: "SPAN ${formatRaceTime(cloudRace.totalDurationMs)}",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = ElectricVolt
                                    )
                                    Text(
                                        text = "CLOUD",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = TelemetryCyan
                                    )
                                }
                                IconButton(
                                    onClick = { viewModel.deleteCloudRace(cloudRace.id) },
                                    modifier = Modifier.minimumInteractiveComponentSize()
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.DeleteOutline,
                                        contentDescription = stringResource(R.string.cd_delete_capture),
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
