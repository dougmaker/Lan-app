package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.runtime.HostServerStatus
import com.example.runtime.LogLevel
import com.example.runtime.ServerLogEntry
import com.example.ui.components.ServerConsoleCard
import com.example.ui.theme.CoralError
import com.example.ui.theme.CyanContainer
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.EmeraldContainer
import com.example.ui.theme.EmeraldMint
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.SlateBorder
import com.example.ui.theme.SlateSurface
import com.example.webview.GameArenaWebView
import com.example.webview.GameSessionConfig
import com.example.webview.SessionMode

@Composable
fun GameArenaScreen(
    session: GameSessionConfig,
    hostStatus: HostServerStatus,
    onBack: () -> Unit,
    onStopHosting: () -> Unit,
    modifier: Modifier = Modifier
) {
    var reloadTrigger by remember { mutableIntStateOf(0) }
    var showConsole by remember { mutableStateOf(false) }
    var pageError by remember { mutableStateOf<String?>(null) }
    val clientLogs = remember { mutableStateListOf<ServerLogEntry>() }

    BackHandler(onBack = onBack)

    Column(
        modifier = modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.safeDrawing)
    ) {
        // Sleek Game Arena HUD bar
        Surface(
            color = SlateSurface,
            border = BorderStroke(1.dp, SlateBorder),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier.testTag("arena_back_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "Leave Game Arena"
                    )
                }

                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        val (badgeBg, badgeFg, badgeLabel) = when (session.mode) {
                            SessionMode.HOST -> Triple(EmeraldContainer, EmeraldMint, "HOST")
                            SessionMode.CLIENT -> Triple(CyanContainer, ElectricCyan, "JOINED")
                            SessionMode.OFFLINE -> Triple(MaterialTheme.colorScheme.surfaceVariant, MaterialTheme.colorScheme.onSurfaceVariant, "PREVIEW")
                        }
                        Surface(shape = RoundedCornerShape(6.dp), color = badgeBg) {
                            Text(
                                text = badgeLabel,
                                fontFamily = JetBrainsMonoFontFamily,
                                style = MaterialTheme.typography.labelSmall,
                                color = badgeFg,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                        Text(
                            text = session.projectName,
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Text(
                        text = if (session.port > 0) {
                            "${session.hostAddress}:${session.port}" +
                                if (session.mode == SessionMode.HOST) " • ${hostStatus.connectedPlayers} player(s)" else ""
                        } else {
                            "Offline local preview"
                        },
                        fontFamily = JetBrainsMonoFontFamily,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                IconButton(onClick = { showConsole = !showConsole }) {
                    Icon(
                        imageVector = Icons.Filled.Terminal,
                        contentDescription = "Toggle runtime console",
                        tint = if (showConsole) ElectricCyan else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                IconButton(onClick = {
                    pageError = null
                    reloadTrigger++
                }) {
                    Icon(Icons.Filled.Refresh, contentDescription = "Reload game")
                }

                if (session.mode == SessionMode.HOST && hostStatus.isRunning) {
                    TextButton(onClick = {
                        onStopHosting()
                        onBack()
                    }) {
                        Icon(Icons.Filled.Stop, contentDescription = null, tint = CoralError, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Stop", color = CoralError)
                    }
                }
            }
        }

        if (pageError != null) {
            Surface(
                color = CoralError.copy(alpha = 0.16f),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = "Game load warning: $pageError",
                    style = MaterialTheme.typography.bodyMedium,
                    color = CoralError,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                )
            }
        }

        AnimatedVisibility(visible = showConsole) {
            val combinedLogs = (hostStatus.logs + clientLogs).sortedBy { it.timestampMs }
            ServerConsoleCard(
                logs = combinedLogs,
                modifier = Modifier.padding(10.dp)
            )
        }

        GameArenaWebView(
            session = session,
            reloadTrigger = reloadTrigger,
            onPageError = { pageError = it },
            onConsoleLog = { msg ->
                clientLogs += ServerLogEntry(System.currentTimeMillis(), LogLevel.INFO, msg)
                if (clientLogs.size > 60) clientLogs.removeAt(0)
            },
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
        )
    }
}
