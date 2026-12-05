package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.project.GameProject
import com.example.runtime.LogLevel
import com.example.runtime.ServerLogEntry
import com.example.runtime.ServerState
import com.example.ui.theme.AmberContainer
import com.example.ui.theme.AmberSignal
import com.example.ui.theme.CoralContainer
import com.example.ui.theme.CoralError
import com.example.ui.theme.CyanContainer
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.EmeraldContainer
import com.example.ui.theme.EmeraldMint
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.SlateBorder
import com.example.ui.theme.SlateCard

@Composable
fun ServerStatusPill(
    state: ServerState,
    modifier: Modifier = Modifier
) {
    val (bg, fg, label) = when (state) {
        ServerState.RUNNING -> Triple(EmeraldContainer, EmeraldMint, "RUNNING")
        ServerState.STARTING -> Triple(CyanContainer, ElectricCyan, "STARTING")
        ServerState.STOPPING -> Triple(AmberContainer, AmberSignal, "STOPPING")
        ServerState.FAILED -> Triple(CoralContainer, CoralError, "FAILED")
        ServerState.STOPPED -> Triple(SlateCard, MaterialTheme.colorScheme.onSurfaceVariant, "STOPPED")
    }
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(999.dp),
        color = bg,
        border = BorderStroke(1.dp, fg.copy(alpha = 0.45f))
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(fg)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = fg,
                fontWeight = FontWeight.Bold
            )
        }
    }
}

@Composable
fun ServerConsoleCard(
    logs: List<ServerLogEntry>,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = Color(0xFF050A14),
        border = BorderStroke(1.dp, SlateBorder)
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(
                    imageVector = Icons.Filled.Terminal,
                    contentDescription = "Server console",
                    tint = ElectricCyan,
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    text = "SERVER RUNTIME CONSOLE",
                    style = MaterialTheme.typography.labelMedium,
                    color = ElectricCyan
                )
            }
            Spacer(modifier = Modifier.height(8.dp))
            if (logs.isEmpty()) {
                Text(
                    text = "No server output yet. Start hosting a project to inspect runtime logs.",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(150.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    logs.takeLast(40).forEach { entry ->
                        val color = when (entry.level) {
                            LogLevel.INFO -> Color(0xFFCBD5E1)
                            LogLevel.WARN -> AmberSignal
                            LogLevel.ERROR -> CoralError
                        }
                        Text(
                            text = "[${entry.level.name}] ${entry.message}",
                            fontFamily = JetBrainsMonoFontFamily,
                            style = MaterialTheme.typography.labelSmall,
                            color = color
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun TrustExecutionDialog(
    project: GameProject,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Icon(
                imageVector = Icons.Filled.Security,
                contentDescription = "Security confirmation",
                tint = AmberSignal,
                modifier = Modifier.size(32.dp)
            )
        },
        title = {
            Text(
                text = "Execute Imported Server Code?",
                style = MaterialTheme.typography.titleLarge
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "You are about to run '${project.manifest.serverJs}' from '${project.manifest.name}' inside the embedded QuickJS server runtime on your device.",
                    style = MaterialTheme.typography.bodyMedium
                )
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = AmberContainer.copy(alpha = 0.6f),
                    border = BorderStroke(1.dp, AmberSignal.copy(alpha = 0.4f))
                ) {
                    Text(
                        text = "Safety sandbox: File I/O is restricted to this project's folder, and no Android system or personal files are exposed. Only run code from sources you trust.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(10.dp)
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onConfirm,
                modifier = Modifier.testTag("confirm_trust_run_button")
            ) {
                Text("Allow & Start Hosting")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BridgeDocsBottomSheet(
    onDismiss: () -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Filled.Code,
                    contentDescription = "AndroidLAN Bridge API",
                    tint = ElectricCyan
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "AndroidLAN Bridge & Runtime Docs",
                    style = MaterialTheme.typography.headlineSmall
                )
            }
            Text(
                text = "Imported HTML games keep their own multiplayer client code and request LAN connection details from window.AndroidLAN:",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Surface(
                shape = MaterialTheme.shapes.medium,
                color = Color(0xFF050A14),
                border = BorderStroke(1.dp, SlateBorder)
            ) {
                Text(
                    text = """
                        // 1. Read connection details in index.html
                        const info = JSON.parse(AndroidLAN.getConnectionInfo());
                        // -> { mode: "host"|"client", isHost, host, port, wsUrl, httpUrl }

                        const host = JSON.parse(AndroidLAN.getHostInfo());
                        const proj = JSON.parse(AndroidLAN.getCurrentProject());

                        // 2. Connect your game's WebSocket client
                        const ws = new WebSocket(info.wsUrl);
                    """.trimIndent(),
                    fontFamily = JetBrainsMonoFontFamily,
                    style = MaterialTheme.typography.labelMedium,
                    color = ElectricCyan,
                    modifier = Modifier.padding(12.dp)
                )
            }

            Text(
                text = "Supported server.js Runtime Modules",
                style = MaterialTheme.typography.titleMedium
            )
            Text(
                text = "Built-in: http, ws (WebSocket.Server), express (static & routes), fs (sandboxed to project dir), path, url, events, querystring, buffer, crypto, util, setTimeout/setInterval, and local ./relative modules.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            OutlinedButton(
                onClick = onDismiss,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Close Documentation")
            }
        }
    }
}

@Composable
fun CompatibilityBadge(isCompatible: Boolean) {
    val color = if (isCompatible) EmeraldMint else CoralError
    val bg = if (isCompatible) EmeraldContainer else CoralContainer
    val icon = if (isCompatible) Icons.Filled.CheckCircle else Icons.Filled.Error
    val label = if (isCompatible) "Compatible" else "Needs Attention"

    Surface(
        shape = RoundedCornerShape(999.dp),
        color = bg
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = color,
                modifier = Modifier.size(14.dp)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = color,
                fontWeight = FontWeight.SemiBold
            )
        }
    }
}
