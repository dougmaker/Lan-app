package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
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
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.FolderSpecial
import androidx.compose.material.icons.filled.Hub
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Router
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.network.DiscoveredLobby
import com.example.network.LocalNetworkSummary
import com.example.network.RegistrationState
import com.example.project.GameProject
import com.example.runtime.HostServerStatus
import com.example.ui.components.ServerStatusPill
import com.example.ui.theme.CyanContainer
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.EmeraldContainer
import com.example.ui.theme.EmeraldMint
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.MidnightAbyss
import com.example.ui.theme.SlateBorder
import com.example.ui.theme.SlateCard

@Composable
fun HomeScreen(
    projects: List<GameProject>,
    hostStatus: HostServerStatus,
    networkSummary: LocalNetworkSummary,
    registrationState: RegistrationState,
    discoveredLobbies: List<DiscoveredLobby>,
    onOpenProjects: () -> Unit,
    onOpenNetworking: () -> Unit,
    onRefreshNetwork: () -> Unit,
    onQuickHostSample: (GameProject) -> Unit,
    onOpenHostedArena: (GameProject) -> Unit,
    onStopHosting: () -> Unit,
    onOpenDocs: () -> Unit,
    modifier: Modifier = Modifier
) {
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
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            // Hero Banner Card
            Card(
                shape = MaterialTheme.shapes.extraLarge,
                border = BorderStroke(1.dp, SlateBorder),
                colors = CardDefaults.cardColors(containerColor = SlateCard),
                modifier = Modifier.fillMaxWidth()
            ) {
                Box(modifier = Modifier.fillMaxWidth().height(190.dp)) {
                    Image(
                        painter = painterResource(id = R.drawable.img_hero_network),
                        contentDescription = "Local multiplayer network mesh artwork",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(
                                Brush.verticalGradient(
                                    colors = listOf(
                                        MidnightAbyss.copy(alpha = 0.25f),
                                        MidnightAbyss.copy(alpha = 0.92f)
                                    )
                                )
                            )
                    )
                    Column(
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Surface(
                                shape = RoundedCornerShape(999.dp),
                                color = CyanContainer
                            ) {
                                Text(
                                    text = "OFFLINE LAN HOST",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = ElectricCyan,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                )
                            }
                            ServerStatusPill(state = hostStatus.state)
                        }
                        Text(
                            text = "LAN Discovered",
                            style = MaterialTheme.typography.displaySmall,
                            color = MaterialTheme.colorScheme.onBackground
                        )
                        Text(
                            text = "Host HTML games and local JavaScript multiplayer servers straight from your phone.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            // Primary Navigation Action Cards
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Button(
                    onClick = onOpenProjects,
                    modifier = Modifier
                        .weight(1f)
                        .height(58.dp)
                        .testTag("home_projects_button"),
                    shape = MaterialTheme.shapes.medium
                ) {
                    Icon(
                        imageVector = Icons.Filled.FolderSpecial,
                        contentDescription = "Open Projects"
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Projects (${projects.size})")
                }

                Button(
                    onClick = onOpenNetworking,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.secondary,
                        contentColor = MaterialTheme.colorScheme.onSecondary
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .height(58.dp)
                        .testTag("home_multiplayer_button"),
                    shape = MaterialTheme.shapes.medium
                ) {
                    Icon(
                        imageVector = Icons.Filled.Hub,
                        contentDescription = "Open Multiplayer"
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Multiplayer")
                }
            }

            // Live Network & Hosting Telemetry Card
            ElevatedCard(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.large,
                colors = CardDefaults.elevatedCardColors(containerColor = SlateCard)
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
                            Icon(
                                imageVector = Icons.Filled.Router,
                                contentDescription = "Local network status",
                                tint = ElectricCyan
                            )
                            Text(
                                text = "Local Network Status",
                                style = MaterialTheme.typography.titleLarge
                            )
                        }
                        IconButton(
                            onClick = onRefreshNetwork,
                            modifier = Modifier.testTag("refresh_network_button")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Refresh,
                                contentDescription = "Refresh network address"
                            )
                        }
                    }

                    TelemetryRow(
                        label = "Device LAN IP",
                        value = networkSummary.primaryIpv4?.let {
                            "$it (${networkSummary.interfaceName ?: "lan"})"
                        } ?: "No Wi-Fi or Hotspot IPv4 detected"
                    )
                    TelemetryRow(
                        label = "NSD Service",
                        value = when (registrationState) {
                            is RegistrationState.Registered -> "Advertising ${registrationState.serviceName} :${registrationState.port}"
                            RegistrationState.Registering -> "Registering _landiscovering._tcp. ..."
                            is RegistrationState.Error -> registrationState.message
                            RegistrationState.Unregistered -> "Idle (_landiscovering._tcp.)"
                        }
                    )
                    TelemetryRow(
                        label = "Nearby Lobbies",
                        value = "${discoveredLobbies.size} discovered"
                    )

                    if (hostStatus.isRunning) {
                        val hostedProj = projects.firstOrNull { it.manifest.id == hostStatus.projectId }
                        Surface(
                            shape = MaterialTheme.shapes.medium,
                            color = EmeraldContainer.copy(alpha = 0.7f),
                            border = BorderStroke(1.dp, EmeraldMint.copy(alpha = 0.5f))
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Text(
                                    text = "Active Host: ${hostStatus.projectName}",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = EmeraldMint
                                )
                                Text(
                                    text = "Listening at ${hostStatus.hostAddress ?: "0.0.0.0"}:${hostStatus.port} • ${hostStatus.connectedPlayers} player(s)",
                                    fontFamily = JetBrainsMonoFontFamily,
                                    style = MaterialTheme.typography.labelMedium
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    if (hostedProj != null) {
                                        Button(
                                            onClick = { onOpenHostedArena(hostedProj) },
                                            modifier = Modifier.weight(1f)
                                        ) {
                                            Icon(Icons.Filled.PlayArrow, contentDescription = null)
                                            Spacer(Modifier.width(6.dp))
                                            Text("Open Game")
                                        }
                                    }
                                    OutlinedButton(
                                        onClick = onStopHosting,
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Icon(Icons.Filled.Stop, contentDescription = null)
                                        Spacer(Modifier.width(6.dp))
                                        Text("Stop Hosting")
                                    }
                                }
                            }
                        }
                    } else {
                        val readyProject = projects.firstOrNull { it.validation.isCompatible }
                        if (readyProject != null) {
                            OutlinedButton(
                                onClick = { onQuickHostSample(readyProject) },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                                    .testTag("home_quick_host_button")
                            ) {
                                Icon(Icons.Filled.PlayArrow, contentDescription = null)
                                Spacer(Modifier.width(8.dp))
                                Text("Quick Host '${readyProject.manifest.name}'")
                                Spacer(Modifier.weight(1f))
                                Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = null)
                            }
                        }
                    }
                }
            }

            // Developer Bridge Documentation Card
            Surface(
                shape = MaterialTheme.shapes.large,
                color = SlateCard,
                border = BorderStroke(1.dp, SlateBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Code,
                            contentDescription = "AndroidLAN Bridge",
                            tint = ElectricCyan,
                            modifier = Modifier.size(28.dp)
                        )
                        Column {
                            Text(
                                text = "AndroidLAN Bridge API",
                                style = MaterialTheme.typography.titleMedium
                            )
                            Text(
                                text = "Connect HTML games to discovered hosts via window.AndroidLAN",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    OutlinedButton(
                        onClick = onOpenDocs,
                        modifier = Modifier.testTag("open_bridge_docs_button")
                    ) {
                        Text("Docs")
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}

@Composable
private fun TelemetryRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = value,
            fontFamily = JetBrainsMonoFontFamily,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}
