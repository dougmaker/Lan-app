package com.example

import android.app.Application
import com.example.network.LanNsdManager
import com.example.network.NetworkUtils
import com.example.network.OfflineVisibilityDiagnostic
import com.example.project.GameProject
import com.example.project.ProjectRepository
import com.example.runtime.JsServerHostManager
import com.example.service.LanHostService

class LanDiscoveredApp : Application() {

    lateinit var projectRepository: ProjectRepository
        private set

    lateinit var serverHostManager: JsServerHostManager
        private set

    lateinit var nsdManager: LanNsdManager
        private set

    lateinit var visibilityDiagnostic: OfflineVisibilityDiagnostic
        private set

    override fun onCreate() {
        super.onCreate()
        projectRepository = ProjectRepository(this)
        serverHostManager = JsServerHostManager()
        nsdManager = LanNsdManager(this)
        visibilityDiagnostic = OfflineVisibilityDiagnostic(nsdManager)
    }

    fun startHostingProject(project: GameProject, onStarted: (Int) -> Unit = {}, onError: (String) -> Unit = {}) {
        val net = NetworkUtils.getLocalNetworkSummary()
        serverHostManager.startProjectServer(
            project = project,
            hostAddress = net.primaryIpv4,
            onServerStarted = { actualPort ->
                nsdManager.registerGameLobby(
                    projectId = project.manifest.id,
                    projectName = project.manifest.name,
                    port = actualPort,
                    protocol = project.manifest.protocol
                )
                runCatching {
                    LanHostService.startHostingNotification(
                        this,
                        project.manifest.name,
                        net.primaryIpv4,
                        actualPort
                    )
                }
                onStarted(actualPort)
            },
            onServerStopped = {
                nsdManager.unregisterGameLobby()
            },
            onServerFailed = { msg ->
                nsdManager.unregisterGameLobby()
                onError(msg)
            }
        )
    }

    fun stopAllHosting() {
        nsdManager.unregisterGameLobby()
        serverHostManager.stopServer()
        runCatching { LanHostService.stopHostingService(this) }
    }
}
