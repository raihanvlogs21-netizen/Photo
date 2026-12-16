package com.example.ui.sync

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Bluetooth
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Campaign
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.data.model.StarterSoundType
import com.example.data.model.SyncRole
import com.example.data.model.SyncTransport
import com.example.ui.theme.AmberTrigger
import com.example.ui.theme.CarbonBlack
import com.example.ui.theme.ElectricVolt
import com.example.ui.theme.FinishCrimson
import com.example.ui.theme.TelemetryCyan
import com.example.ui.theme.TrackSlate
import com.example.ui.theme.TrackSurface
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SyncScreen(
    viewModel: SyncViewModel,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val conn = state.connection

    val requiredSyncPermissions = remember {
        buildList {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                add(Manifest.permission.NEARBY_WIFI_DEVICES)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                add(Manifest.permission.BLUETOOTH_SCAN)
                add(Manifest.permission.BLUETOOTH_CONNECT)
                add(Manifest.permission.BLUETOOTH_ADVERTISE)
            } else {
                add(Manifest.permission.ACCESS_FINE_LOCATION)
            }
        }.toTypedArray()
    }

    var hasAudioPerm by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    var hasSyncPerms by remember {
        mutableStateOf(
            requiredSyncPermissions.all {
                ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
            }
        )
    }

    val syncPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        hasSyncPerms = results.values.all { it }
    }

    val audioPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasAudioPerm = granted
        if (granted) viewModel.toggleStartLineAudioGun(true)
    }

    var manualHost by remember { mutableStateOf("") }
    var manualPort by remember { mutableStateOf("") }

    Scaffold(
        containerColor = CarbonBlack,
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = TrackSlate),
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("sync_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.cd_navigate_back)
                        )
                    }
                },
                title = {
                    Column {
                        Text("Multi-Device Sync", style = MaterialTheme.typography.titleLarge)
                        Text(
                            text = conn.statusMessage,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (conn.connectedPeerName != null) TelemetryCyan else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            )
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (!hasSyncPerms) {
                item {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = TrackSurface),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Column(modifier = Modifier.padding(14.dp)) {
                            Text(
                                text = "Nearby Wi-Fi & Bluetooth Permissions",
                                style = MaterialTheme.typography.titleMedium
                            )
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = stringResource(R.string.permission_sync_rationale),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(Modifier.height(10.dp))
                            Button(
                                onClick = { syncPermissionLauncher.launch(requiredSyncPermissions) },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = TelemetryCyan,
                                    contentColor = CarbonBlack
                                ),
                                modifier = Modifier.testTag("grant_sync_permissions_button")
                            ) {
                                Text("Grant Nearby Permissions")
                            }
                        }
                    }
                }
            }

            // Role Selector
            item {
                Text(
                    text = "DEVICE ROLE",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    SyncRole.entries.forEach { role ->
                        val selected = conn.role == role
                        val icon = if (role == SyncRole.FINISH_CAMERA) Icons.Default.PhotoCamera else Icons.Default.Bolt
                        Surface(
                            onClick = { viewModel.selectRole(role) },
                            shape = RoundedCornerShape(12.dp),
                            color = if (selected) FinishCrimson.copy(alpha = 0.2f) else TrackSurface,
                            modifier = Modifier
                                .weight(1f)
                                .border(
                                    width = if (selected) 1.5.dp else 0.dp,
                                    color = if (selected) FinishCrimson else Color.Transparent,
                                    shape = RoundedCornerShape(12.dp)
                                )
                                .testTag("sync_role_${role.name.lowercase()}")
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Icon(
                                    imageVector = icon,
                                    contentDescription = null,
                                    tint = if (selected) FinishCrimson else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    text = role.label,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    }
                }
            }

            // Transport Selector
            item {
                Text(
                    text = "TRANSPORT",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    SyncTransport.entries.forEach { transport ->
                        val selected = conn.transport == transport
                        val icon = if (transport == SyncTransport.WIFI_NSD) Icons.Default.Wifi else Icons.Default.Bluetooth
                        Surface(
                            onClick = { viewModel.selectTransport(transport) },
                            shape = RoundedCornerShape(12.dp),
                            color = if (selected) TelemetryCyan.copy(alpha = 0.16f) else TrackSurface,
                            modifier = Modifier
                                .weight(1f)
                                .border(
                                    width = if (selected) 1.5.dp else 0.dp,
                                    color = if (selected) TelemetryCyan else Color.Transparent,
                                    shape = RoundedCornerShape(12.dp)
                                )
                                .testTag("sync_transport_${transport.name.lowercase()}")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.Center
                            ) {
                                Icon(
                                    imageVector = icon,
                                    contentDescription = null,
                                    tint = if (selected) TelemetryCyan else MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = transport.label,
                                    style = MaterialTheme.typography.labelMedium
                                )
                            }
                        }
                    }
                }
            }

            // Connection Status Card
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = TrackSurface),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = Icons.Default.Link,
                                    contentDescription = null,
                                    tint = if (conn.connectedPeerName != null) ElectricVolt else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = conn.connectedPeerName ?: "Not Connected",
                                    style = MaterialTheme.typography.titleMedium
                                )
                            }
                            conn.rttMs?.let { rtt ->
                                Text(
                                    text = String.format(Locale.US, "RTT %.1f ms", rtt),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = ElectricVolt
                                )
                            }
                        }

                        conn.errorMessage?.let { err ->
                            Text(
                                text = err,
                                style = MaterialTheme.typography.bodyMedium,
                                color = FinishCrimson
                            )
                        }

                        if (conn.connectedPeerName != null) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                FilledTonalButton(onClick = { viewModel.recalibrateClock() }) {
                                    Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Calibrate Clock")
                                }
                                FilledTonalButton(onClick = { viewModel.disconnect() }) {
                                    Text("Disconnect")
                                }
                            }
                        }
                    }
                }
            }

            // Role-Specific Controls
            if (conn.role == SyncRole.FINISH_CAMERA) {
                item {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = TrackSurface),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(
                                text = "Finish Line Receiver",
                                style = MaterialTheme.typography.titleMedium
                            )
                            Text(
                                text = "Host a listener here so the Start Line phone can transmit start-clock triggers directly into the slit-scan camera.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )

                            if (conn.isServerActive && conn.transport == SyncTransport.WIFI_NSD) {
                                Surface(
                                    color = CarbonBlack,
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        text = "Direct Endpoint: ${conn.localIpAddress ?: "Unknown"}:${conn.localPort}",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = TelemetryCyan,
                                        modifier = Modifier.padding(12.dp)
                                    )
                                }
                            }

                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                Button(
                                    onClick = {
                                        if (conn.isServerActive) viewModel.disconnect() else viewModel.startFinishHost()
                                    },
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = if (conn.isServerActive) FinishCrimson else ElectricVolt,
                                        contentColor = if (conn.isServerActive) Color.White else CarbonBlack
                                    ),
                                    modifier = Modifier.testTag("host_finish_sync_button")
                                ) {
                                    Text(if (conn.isServerActive) "Stop Listener" else "Start Finish Listener")
                                }
                            }
                        }
                    }
                }
            } else {
                // START_TRIGGER role
                item {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = TrackSurface),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = if (conn.transport == SyncTransport.WIFI_NSD) {
                                        "Nearby Finish Cameras (Wi-Fi)"
                                    } else {
                                        "Paired Bluetooth Phones"
                                    },
                                    style = MaterialTheme.typography.titleMedium
                                )
                                FilledTonalButton(
                                    onClick = { viewModel.startDiscovery() },
                                    modifier = Modifier.testTag("scan_peers_button")
                                ) {
                                    Text(if (conn.isDiscovering) "Scanning..." else "Scan")
                                }
                            }

                            if (conn.transport == SyncTransport.WIFI_NSD) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    OutlinedTextField(
                                        value = manualHost,
                                        onValueChange = { manualHost = it },
                                        label = { Text("IP Address") },
                                        singleLine = true,
                                        modifier = Modifier.weight(1.4f)
                                    )
                                    OutlinedTextField(
                                        value = manualPort,
                                        onValueChange = { manualPort = it },
                                        label = { Text("Port") },
                                        singleLine = true,
                                        modifier = Modifier.weight(0.8f)
                                    )
                                    Button(
                                        onClick = {
                                            val p = manualPort.toIntOrNull() ?: return@Button
                                            if (manualHost.isNotBlank()) {
                                                viewModel.connectWifi(manualHost, p)
                                            }
                                        },
                                        enabled = manualHost.isNotBlank() && manualPort.toIntOrNull() != null
                                    ) {
                                        Text("Join")
                                    }
                                }
                            }
                        }
                    }
                }

                val peers = if (conn.transport == SyncTransport.WIFI_NSD) {
                    conn.discoveredWifiPeers
                } else {
                    conn.pairedBluetoothPeers
                }

                items(peers, key = { it.id }) { peer ->
                    Surface(
                        onClick = {
                            if (peer.transport == SyncTransport.WIFI_NSD && peer.host != null) {
                                viewModel.connectWifi(peer.host, peer.port, peer.name)
                            } else {
                                viewModel.connectBluetooth(peer)
                            }
                        },
                        color = TrackSurface,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column {
                                Text(peer.name, style = MaterialTheme.typography.titleMedium)
                                Text(
                                    text = peer.host?.let { "$it:${peer.port}" } ?: (peer.bluetoothAddress ?: ""),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Text("CONNECT", style = MaterialTheme.typography.labelMedium, color = TelemetryCyan)
                        }
                    }
                }

                // Start-Line Speaker & Remote Trigger Pad
                item {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = TrackSurface),
                        shape = RoundedCornerShape(16.dp)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(
                                        imageVector = if (state.starterSpeakerEnabled) {
                                            Icons.AutoMirrored.Filled.VolumeUp
                                        } else {
                                            Icons.AutoMirrored.Filled.VolumeOff
                                        },
                                        contentDescription = null,
                                        tint = if (state.starterSpeakerEnabled) ElectricVolt else MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Column {
                                        Text(
                                            text = "Start-Line Starter Speaker",
                                            style = MaterialTheme.typography.titleMedium
                                        )
                                        Text(
                                            text = if (state.starterSpeakerEnabled) {
                                                "Plays loud starter gun over speaker & Bluetooth"
                                            } else {
                                                "Speaker muted (silent trigger only)"
                                            },
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                                Switch(
                                    checked = state.starterSpeakerEnabled,
                                    onCheckedChange = { viewModel.toggleStarterSpeaker() },
                                    colors = SwitchDefaults.colors(
                                        checkedThumbColor = CarbonBlack,
                                        checkedTrackColor = ElectricVolt
                                    ),
                                    modifier = Modifier
                                        .minimumInteractiveComponentSize()
                                        .testTag("starter_speaker_switch")
                                )
                            }

                            // Sound profile chips
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                StarterSoundType.entries.forEach { sound ->
                                    val selected = state.starterSoundType == sound
                                    FilterChip(
                                        selected = selected,
                                        onClick = { viewModel.selectStarterSound(sound) },
                                        enabled = state.starterSpeakerEnabled,
                                        label = {
                                            Text(
                                                text = sound.shortLabel,
                                                style = MaterialTheme.typography.labelMedium,
                                                maxLines = 1
                                            )
                                        },
                                        colors = FilterChipDefaults.filterChipColors(
                                            selectedContainerColor = TelemetryCyan.copy(alpha = 0.22f),
                                            selectedLabelColor = TelemetryCyan
                                        ),
                                        modifier = Modifier
                                            .weight(1f)
                                            .minimumInteractiveComponentSize()
                                            .testTag("starter_sound_${sound.name.lowercase()}")
                                    )
                                }
                            }

                            // Speaker volume + Test Sound button
                            var sliderVolume by remember(state.starterSpeakerVolume) {
                                mutableFloatStateOf(state.starterSpeakerVolume)
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "Speaker Level ${(sliderVolume * 100).toInt()}%",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Slider(
                                        value = sliderVolume,
                                        onValueChange = { sliderVolume = it },
                                        onValueChangeFinished = { viewModel.setStarterSpeakerVolume(sliderVolume) },
                                        valueRange = 0.1f..1.0f,
                                        enabled = state.starterSpeakerEnabled,
                                        colors = SliderDefaults.colors(
                                            thumbColor = ElectricVolt,
                                            activeTrackColor = ElectricVolt
                                        ),
                                        modifier = Modifier.testTag("starter_speaker_volume_slider")
                                    )
                                }
                                FilledTonalButton(
                                    onClick = {
                                        viewModel.setStarterSpeakerVolume(sliderVolume)
                                        viewModel.testStarterSpeaker()
                                    },
                                    enabled = state.starterSpeakerEnabled,
                                    modifier = Modifier
                                        .minimumInteractiveComponentSize()
                                        .testTag("test_starter_speaker_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Campaign,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text("Test")
                                }
                            }

                            // Cadence live indicator banner
                            state.cadencePhase?.let { phase ->
                                Surface(
                                    color = if (phase.startsWith("BANG")) {
                                        FinishCrimson.copy(alpha = 0.24f)
                                    } else {
                                        AmberTrigger.copy(alpha = 0.20f)
                                    },
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        text = phase,
                                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                        color = if (phase.startsWith("BANG")) FinishCrimson else AmberTrigger,
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
                                    )
                                }
                            }

                            // Fire Starter Gun Now
                            Button(
                                onClick = { viewModel.sendManualStartTrigger() },
                                enabled = state.starterSpeakerEnabled || conn.connectedPeerName != null,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = FinishCrimson,
                                    contentColor = Color.White
                                ),
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(64.dp)
                                    .testTag("fire_remote_start_button")
                            ) {
                                Icon(Icons.Default.Bolt, contentDescription = null)
                                Spacer(Modifier.width(8.dp))
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Text(
                                        text = if (state.starterSpeakerEnabled) {
                                            "FIRE STARTER GUN"
                                        } else {
                                            "FIRE START TRIGGER"
                                        },
                                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                                    )
                                    Text(
                                        text = when {
                                            conn.connectedPeerName != null && state.starterSpeakerEnabled ->
                                                "Loudspeaker + Sync to ${conn.connectedPeerName}"
                                            conn.connectedPeerName != null ->
                                                "Sync to ${conn.connectedPeerName}"
                                            else ->
                                                "Loudspeaker solo mode (no Finish phone paired)"
                                        },
                                        style = MaterialTheme.typography.labelSmall,
                                        color = Color.White.copy(alpha = 0.85f)
                                    )
                                }
                            }

                            // Automated Marks -> Set -> Fire Cadence
                            OutlinedButton(
                                onClick = { viewModel.startMarksSetFireSequence() },
                                enabled = state.starterSpeakerEnabled || conn.connectedPeerName != null,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .minimumInteractiveComponentSize()
                                    .testTag("marks_set_fire_button")
                            ) {
                                Icon(
                                    imageVector = if (state.isCadenceRunning) Icons.Default.Stop else Icons.Default.PlayArrow,
                                    contentDescription = null,
                                    tint = if (state.isCadenceRunning) FinishCrimson else ElectricVolt
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = if (state.isCadenceRunning) {
                                        "CANCEL START CADENCE"
                                    } else {
                                        "AUTO CADENCE: MARKS • SET • FIRE"
                                    },
                                    color = if (state.isCadenceRunning) FinishCrimson else ElectricVolt,
                                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold)
                                )
                            }

                            HorizontalDivider(color = CarbonBlack)

                            // Optional Audio Gun Relay on Start Phone (external physical gun)
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.GraphicEq,
                                        contentDescription = null,
                                        tint = AmberTrigger,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        text = if (state.audioMeter.isArmed) "Start Gun Mic Armed" else "Relay External Gun Audio",
                                        style = MaterialTheme.typography.labelMedium
                                    )
                                }
                                FilledTonalButton(
                                    onClick = {
                                        if (!hasAudioPerm) {
                                            audioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                        } else {
                                            viewModel.toggleStartLineAudioGun(true)
                                        }
                                    },
                                    enabled = conn.connectedPeerName != null || !hasAudioPerm,
                                    modifier = Modifier
                                        .minimumInteractiveComponentSize()
                                        .testTag("arm_start_line_mic_button")
                                ) {
                                    Icon(Icons.Default.Mic, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(if (state.audioMeter.isArmed) "Disarm" else "Arm Mic")
                                }
                            }

                            if (state.audioMeter.isListening) {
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
                                            .fillMaxWidth(state.audioMeter.peakNormalized.coerceIn(0f, 1f))
                                            .background(AmberTrigger)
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
