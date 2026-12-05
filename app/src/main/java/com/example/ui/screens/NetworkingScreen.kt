package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.HourglassEmpty
import androidx.compose.material.icons.filled.NetworkCheck
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Radar
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Sensors
import androidx.compose.material.icons.filled.SportsEsports
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.network.DiagnosticHostState
import com.example.network.DiagnosticStageStatus
import com.example.network.DiscoveredLobby
import com.example.network.DiscoveryState
import com.example.network.LocalNetworkSummary
import com.example.network.RegistrationState
import com.example.network.VisibilityTestReport
import com.example.project.GameProject
import com.example.runtime.HostServerStatus
import com.example.ui.components.ServerConsoleCard
import com.example.ui.components.ServerStatusPill
import com.example.ui.theme.AmberSignal
import com.example.ui.theme.CoralError
import com.example.ui.theme.CyanContainer
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.EmeraldContainer
import com.example.ui.theme.EmeraldMint
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.SlateBorder
import com.example.ui.theme.SlateCard

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NetworkingScreen(
    projects: List<GameProject>,
    selectedProjectId: String?,
    hostStatus: HostServerStatus,
    networkSummary: LocalNetworkSummary,
    registrationState: RegistrationState,
    discoveryState: DiscoveryState,
    discoveredLobbies: List<DiscoveredLobby>,
    diagHostState: DiagnosticHostState,
    diagReport: VisibilityTestReport,
    onSelectProject: (String) -> Unit,
    onStartHosting: (GameProject) -> Unit,
    onStopHosting: () -> Unit,
    onOpenHostedArena: (GameProject) -> Unit,
    onDiscoverLobbies: () -> Unit,
    onStopDiscovery: () -> Unit,
    onJoinLobby: (DiscoveredLobby) -> Unit,
    onToggleDiagHost: () -> Unit,
    onProbeLobby: (DiscoveredLobby) -> Unit,
    onRunLocalSelfProbe: () -> Unit,
    modifier: Modifier = Modifier
) {
    val selectedProject = projects.firstOrNull { it.manifest.id == selectedProjectId }
        ?: projects.firstOrNull()
    var dropdownExpanded by remember { mutableStateOf(false) }

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 840.dp)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Text(
                text = "Multiplayer & Discovery",
                style = MaterialTheme.typography.headlineMedium
            )

            // 1. Host Game Server Section
            ElevatedCard(
                shape = MaterialTheme.shapes.large,
                colors = CardDefaults.elevatedCardColors(containerColor = SlateCard),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Host Local Multiplayer", style = MaterialTheme.typography.titleLarge)
                        ServerStatusPill(hostStatus.state)
                    }

                    if (projects.isNotEmpty() && selectedProject != null) {
                        ExposedDropdownMenuBox(
                            expanded = dropdownExpanded,
                            onExpandedChange = { if (!hostStatus.isRunning) dropdownExpanded = it }
                        ) {
                            OutlinedTextField(
                                value = selectedProject.manifest.name,
                                onValueChange = {},
                                readOnly = true,
                                enabled = !hostStatus.isRunning,
                                label = { Text("Selected Game Project") },
                                trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = dropdownExpanded) },
                                modifier = Modifier
                                    .menuAnchor(MenuAnchorType.PrimaryNotEditable)
                                    .fillMaxWidth()
                            )
                            ExposedDropdownMenu(
                                expanded = dropdownExpanded,
                                onDismissRequest = { dropdownExpanded = false }
                            ) {
                                projects.forEach { proj ->
                                    DropdownMenuItem(
                                        text = { Text(proj.manifest.name) },
                                        onClick = {
                                            onSelectProject(proj.manifest.id)
                                            dropdownExpanded = false
                                        }
                                    )
                                }
                            }
                        }
                    }

                    if (hostStatus.isRunning) {
                        Surface(
                            shape = MaterialTheme.shapes.medium,
                            color = EmeraldContainer.copy(alpha = 0.55f),
                            border = BorderStroke(1.dp, EmeraldMint.copy(alpha = 0.4f))
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    text = "IP: ${hostStatus.hostAddress ?: networkSummary.primaryIpv4 ?: "0.0.0.0"}   Port: ${hostStatus.port}",
                                    fontFamily = JetBrainsMonoFontFamily,
                                    style = MaterialTheme.typography.labelLarge,
                                    color = EmeraldMint
                                )
                                Text(
                                    text = "Players: ${hostStatus.connectedPlayers} • NSD: ${
                                        when (registrationState) {
                                            is RegistrationState.Registered -> "Registered (${registrationState.serviceName})"
                                            is RegistrationState.Error -> registrationState.message
                                            else -> "Registering..."
                                        }
                                    }",
                                    style = MaterialTheme.typography.bodyMedium
                                )
                            }
                        }
                    } else if (!hostStatus.errorMessage.isNullOrBlank()) {
                        Surface(
                            shape = MaterialTheme.shapes.small,
                            color = CoralError.copy(alpha = 0.14f)
                        ) {
                            Text(
                                text = "Server Error: ${hostStatus.errorMessage}",
                                style = MaterialTheme.typography.bodyMedium,
                                color = CoralError,
                                modifier = Modifier.padding(10.dp)
                            )
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (hostStatus.isRunning) {
                            val activeProj = projects.firstOrNull { it.manifest.id == hostStatus.projectId }
                            if (activeProj != null) {
                                Button(
                                    onClick = { onOpenHostedArena(activeProj) },
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(Icons.Filled.PlayArrow, contentDescription = null)
                                    Spacer(Modifier.width(6.dp))
                                    Text("Play as Host")
                                }
                            }
                            Button(
                                onClick = onStopHosting,
                                colors = ButtonDefaults.buttonColors(containerColor = CoralError),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("stop_hosting_button")
                            ) {
                                Icon(Icons.Filled.Stop, contentDescription = null)
                                Spacer(Modifier.width(6.dp))
                                Text("Stop Hosting")
                            }
                        } else {
                            Button(
                                onClick = { selectedProject?.let(onStartHosting) },
                                enabled = selectedProject != null && selectedProject.validation.isCompatible && !hostStatus.isBusy,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(52.dp)
                                    .testTag("start_hosting_button")
                            ) {
                                Icon(Icons.Filled.PlayArrow, contentDescription = null)
                                Spacer(Modifier.width(8.dp))
                                Text("Start Hosting")
                            }
                        }
                    }

                    ServerConsoleCard(logs = hostStatus.logs)
                }
            }

            // 2. Discover Lobbies Section (NSD)
            ElevatedCard(
                shape = MaterialTheme.shapes.large,
                colors = CardDefaults.elevatedCardColors(containerColor = SlateCard),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Filled.Radar, contentDescription = null, tint = ElectricCyan)
                            Text("LAN Lobby Discovery", style = MaterialTheme.typography.titleLarge)
                        }
                        if (discoveryState is DiscoveryState.Discovering) {
                            IconButton(onClick = onDiscoverLobbies) {
                                Icon(Icons.Filled.Refresh, contentDescription = "Refresh lobby scan")
                            }
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(
                            onClick = onDiscoverLobbies,
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("discover_lobbies_button")
                        ) {
                            Icon(Icons.Filled.Sensors, contentDescription = null)
                            Spacer(Modifier.width(6.dp))
                            Text(if (discoveryState is DiscoveryState.Discovering) "Refresh Lobbies" else "Discover Lobbies")
                        }
                        if (discoveryState is DiscoveryState.Discovering) {
                            OutlinedButton(
                                onClick = onStopDiscovery,
                                modifier = Modifier.height(48.dp)
                            ) {
                                Text("Stop Scan")
                            }
                        }
                    }

                    when (discoveryState) {
                        is DiscoveryState.Error -> {
                            Text(
                                text = discoveryState.message,
                                style = MaterialTheme.typography.bodyMedium,
                                color = CoralError
                            )
                        }
                        DiscoveryState.Discovering -> {
                            Text(
                                text = "Scanning Wi-Fi / Hotspot for _landiscovering._tcp. hosts...",
                                style = MaterialTheme.typography.bodyMedium,
                                color = ElectricCyan
                            )
                        }
                        DiscoveryState.Idle -> {
                            Text(
                                text = "Tap Discover Lobbies to scan your local network without internet.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    val gameLobbies = discoveredLobbies.filterNot { it.isDiagnostic }
                    if (gameLobbies.isEmpty()) {
                        Surface(
                            shape = MaterialTheme.shapes.medium,
                            color = MaterialTheme.colorScheme.surface,
                            border = BorderStroke(1.dp, SlateBorder),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = if (discoveryState is DiscoveryState.Discovering) {
                                    "No game hosts found yet. Make sure both phones are on the same Wi-Fi or Hotspot and the host pressed Start Hosting."
                                } else {
                                    "No active game lobbies listed."
                                },
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(14.dp)
                            )
                        }
                    } else {
                        gameLobbies.forEach { lobby ->
                            Surface(
                                shape = MaterialTheme.shapes.medium,
                                color = MaterialTheme.colorScheme.surface,
                                border = BorderStroke(1.dp, SlateBorder),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(14.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Column(
                                        modifier = Modifier.weight(1f),
                                        verticalArrangement = Arrangement.spacedBy(3.dp)
                                    ) {
                                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                            Icon(Icons.Filled.SportsEsports, contentDescription = null, tint = EmeraldMint, modifier = Modifier.size(18.dp))
                                            Text(lobby.projectName, style = MaterialTheme.typography.titleMedium)
                                        }
                                        Text(
                                            text = if (lobby.isResolved) {
                                                "${lobby.hostAddress}:${lobby.port} (${lobby.protocol.uppercase()})"
                                            } else {
                                                "Resolving host address & port..."
                                            },
                                            fontFamily = JetBrainsMonoFontFamily,
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Button(
                                        onClick = { onJoinLobby(lobby) },
                                        enabled = lobby.isResolved,
                                        modifier = Modifier.testTag("join_lobby_${lobby.serviceName}")
                                    ) {
                                        Text("Join")
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // 3. Dedicated Offline Network Visibility Diagnostic Card (Section 10)
            ElevatedCard(
                shape = MaterialTheme.shapes.large,
                colors = CardDefaults.elevatedCardColors(containerColor = SlateCard),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(Icons.Filled.NetworkCheck, contentDescription = null, tint = AmberSignal)
                        Text("Test Offline Network Visibility", style = MaterialTheme.typography.titleLarge)
                    }
                    Text(
                        text = "Verifies NSD discovery, service resolution, TCP connectivity, and a real PING/PONG WebSocket handshake without internet.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = onToggleDiagHost,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (diagHostState.isHostingTestLobby) CoralError else ElectricCyan,
                                contentColor = MaterialTheme.colorScheme.onPrimary
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("test_offline_visibility_button")
                        ) {
                            Text(if (diagHostState.isHostingTestLobby) "Stop Test Lobby" else "Test Offline Network Visibility")
                        }

                        OutlinedButton(
                            onClick = onRunLocalSelfProbe,
                            modifier = Modifier.testTag("run_local_ping_pong_button")
                        ) {
                            Text("Self PING")
                        }
                    }

                    Surface(
                        shape = MaterialTheme.shapes.small,
                        color = CyanContainer.copy(alpha = 0.35f)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = diagHostState.lastEvent,
                                fontFamily = JetBrainsMonoFontFamily,
                                style = MaterialTheme.typography.labelMedium,
                                color = ElectricCyan
                            )
                            if (diagHostState.isHostingTestLobby) {
                                Text(
                                    text = "PINGs answered: ${diagHostState.receivedPingsCount} • Port: ${diagHostState.port}",
                                    style = MaterialTheme.typography.labelSmall
                                )
                            }
                        }
                    }

                    // Show any discovered diagnostic test lobbies from peer devices
                    val diagLobbies = discoveredLobbies.filter { it.isDiagnostic }
                    if (diagLobbies.isNotEmpty()) {
                        Text("Discovered Test Lobbies", style = MaterialTheme.typography.titleMedium)
                        diagLobbies.forEach { diagLobby ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(diagLobby.projectName, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                                    Text(
                                        text = if (diagLobby.isResolved) "${diagLobby.hostAddress}:${diagLobby.port}" else "Resolving...",
                                        fontFamily = JetBrainsMonoFontFamily,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Button(
                                    onClick = { onProbeLobby(diagLobby) },
                                    enabled = diagLobby.isResolved
                                ) {
                                    Text("PING Test")
                                }
                            }
                        }
                    }

                    // 4-stage Diagnostic Breakdown
                    Surface(
                        shape = MaterialTheme.shapes.medium,
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, SlateBorder),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = if (diagReport.targetLabel.isNotBlank()) "Result: ${diagReport.targetLabel}" else "Handshake Stage Breakdown",
                                style = MaterialTheme.typography.titleMedium
                            )
                            DiagnosticStageRow("1. NSD Discovery", diagReport.discoveryStatus)
                            DiagnosticStageRow("2. Service Resolution", diagReport.resolutionStatus)
                            DiagnosticStageRow("3. TCP Socket Connect", diagReport.tcpStatus)
                            DiagnosticStageRow(
                                "4. PING/PONG Handshake" + (diagReport.latencyMs?.let { " (${it}ms)" } ?: ""),
                                diagReport.handshakeStatus
                            )
                            Text(
                                text = diagReport.summaryMessage,
                                style = MaterialTheme.typography.bodyMedium,
                                color = if (diagReport.isCompleteSuccess) EmeraldMint else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(24.dp))
        }
    }
}

@Composable
private fun DiagnosticStageRow(label: String, status: DiagnosticStageStatus) {
    val (icon, color, badgeText) = when (status) {
        DiagnosticStageStatus.PASSED -> Triple(Icons.Filled.CheckCircle, EmeraldMint, "PASS")
        DiagnosticStageStatus.FAILED -> Triple(Icons.Filled.Error, CoralError, "FAIL")
        DiagnosticStageStatus.RUNNING -> Triple(Icons.Filled.HourglassEmpty, ElectricCyan, "RUNNING")
        DiagnosticStageStatus.PENDING -> Triple(Icons.Filled.HourglassEmpty, MaterialTheme.colorScheme.onSurfaceVariant, "PENDING")
    }
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(icon, contentDescription = badgeText, tint = color, modifier = Modifier.size(18.dp))
            Text(label, style = MaterialTheme.typography.bodyMedium)
        }
        Surface(
            shape = RoundedCornerShape(999.dp),
            color = color.copy(alpha = 0.16f)
        ) {
            Text(
                text = badgeText,
                fontFamily = JetBrainsMonoFontFamily,
                style = MaterialTheme.typography.labelSmall,
                color = color,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
            )
        }
    }
}
