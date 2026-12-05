package com.example.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.example.LanDiscoveredApp
import com.example.MainActivity
import com.example.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Foreground service keeping the embedded JS server and NSD lobby alive
 * while the user navigates or plays inside the game arena.
 */
class LanHostService : Service() {

    companion object {
        const val CHANNEL_ID = "lan_host_server_channel"
        const val NOTIFICATION_ID = 1042
        const val ACTION_START_HOST = "com.example.action.START_HOST"
        const val ACTION_STOP_HOST = "com.example.action.STOP_HOST"
        const val EXTRA_PROJECT_NAME = "project_name"
        const val EXTRA_HOST_ADDRESS = "host_address"
        const val EXTRA_PORT = "port"

        fun startHostingNotification(context: Context, projectName: String, hostAddress: String?, port: Int) {
            val intent = Intent(context, LanHostService::class.java).apply {
                action = ACTION_START_HOST
                putExtra(EXTRA_PROJECT_NAME, projectName)
                putExtra(EXTRA_HOST_ADDRESS, hostAddress ?: "0.0.0.0")
                putExtra(EXTRA_PORT, port)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun stopHostingService(context: Context) {
            val intent = Intent(context, LanHostService::class.java).apply {
                action = ACTION_STOP_HOST
            }
            runCatching { context.startService(intent) }
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    override fun onCreate() {
        super.onCreate()
        ensureChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP_HOST -> {
                val app = application as? LanDiscoveredApp
                app?.stopAllHosting()
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_START_HOST, null -> {
                val projectName = intent?.getStringExtra(EXTRA_PROJECT_NAME) ?: "LAN Game"
                val hostAddr = intent?.getStringExtra(EXTRA_HOST_ADDRESS) ?: "0.0.0.0"
                val port = intent?.getIntExtra(EXTRA_PORT, 0) ?: 0
                val notification = buildNotification(projectName, hostAddr, port, 0)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    startForeground(
                        NOTIFICATION_ID,
                        notification,
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
                    )
                } else {
                    startForeground(NOTIFICATION_ID, notification)
                }
                observeServerUpdates()
            }
        }
        return START_NOT_STICKY
    }

    private fun observeServerUpdates() {
        val app = application as? LanDiscoveredApp ?: return
        scope.launch {
            app.serverHostManager.status.collect { status ->
                if (!status.isRunning && status.state != com.example.runtime.ServerState.STARTING) {
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                } else if (status.isRunning) {
                    val mgr = getSystemService(NotificationManager::class.java)
                    mgr?.notify(
                        NOTIFICATION_ID,
                        buildNotification(
                            status.projectName ?: "LAN Game",
                            status.hostAddress ?: "0.0.0.0",
                            status.port,
                            status.connectedPlayers
                        )
                    )
                }
            }
        }
    }

    private fun buildNotification(
        projectName: String,
        hostAddress: String,
        port: Int,
        players: Int
    ): Notification {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val openPending = PendingIntent.getActivity(
            this,
            0,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val stopIntent = Intent(this, LanHostService::class.java).apply {
            action = ACTION_STOP_HOST
        }
        val stopPending = PendingIntent.getService(
            this,
            1,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val content = if (port > 0) {
            "$hostAddress:$port • $players player(s) connected"
        } else {
            "Starting local multiplayer server..."
        }

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("Hosting: $projectName")
            .setContentText(content)
            .setOngoing(true)
            .setContentIntent(openPending)
            .addAction(0, getString(R.string.btn_stop_hosting), stopPending)
            .build()
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val mgr = getSystemService(NotificationManager::class.java)
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.host_service_channel_name),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = getString(R.string.host_service_channel_desc)
            }
            mgr?.createNotificationChannel(channel)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }
}
