package com.example.ui.viewmodel

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.LanDiscoveredApp
import com.example.network.DiagnosticHostState
import com.example.network.DiscoveredLobby
import com.example.network.DiscoveryState
import com.example.network.LocalNetworkSummary
import com.example.network.NetworkUtils
import com.example.network.RegistrationState
import com.example.network.VisibilityTestReport
import com.example.project.GameProject
import com.example.runtime.HostServerStatus
import com.example.webview.GameSessionConfig
import com.example.webview.SessionMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

class LanDiscoveredViewModel(application: Application) : AndroidViewModel(application) {

    private val app = application as LanDiscoveredApp
    private val projectRepo = app.projectRepository
    private val serverManager = app.serverHostManager
    private val nsdManager = app.nsdManager
    private val diagnostic = app.visibilityDiagnostic

    val projects: StateFlow<List<GameProject>> = projectRepo.projects
    val hostStatus: StateFlow<HostServerStatus> = serverManager.status
    val discoveryState: StateFlow<DiscoveryState> = nsdManager.discoveryState
    val discoveredLobbies: StateFlow<List<DiscoveredLobby>> = nsdManager.discoveredLobbies
    val gameRegistrationState: StateFlow<RegistrationState> = nsdManager.gameRegistrationState
    val diagHostState: StateFlow<DiagnosticHostState> = diagnostic.hostState
    val diagReport: StateFlow<VisibilityTestReport> = diagnostic.report

    private val _networkSummary = MutableStateFlow(NetworkUtils.getLocalNetworkSummary())
    val networkSummary: StateFlow<LocalNetworkSummary> = _networkSummary.asStateFlow()

    private val _selectedProjectId = MutableStateFlow<String?>(null)
    val selectedProjectId: StateFlow<String?> = _selectedProjectId.asStateFlow()

    private val _uiBannerMessage = MutableStateFlow<String?>(null)
    val uiBannerMessage: StateFlow<String?> = _uiBannerMessage.asStateFlow()

    private val _pendingTrustProject = MutableStateFlow<GameProject?>(null)
    val pendingTrustProject: StateFlow<GameProject?> = _pendingTrustProject.asStateFlow()

    private val _activeSession = MutableStateFlow<GameSessionConfig?>(null)
    val activeSession: StateFlow<GameSessionConfig?> = _activeSession.asStateFlow()

    init {
        if (projects.value.isNotEmpty()) {
            _selectedProjectId.value = projects.value.first().manifest.id
        }
    }

    fun refreshNetworkInfo() {
        viewModelScope.launch(Dispatchers.IO) {
            val summary = NetworkUtils.getLocalNetworkSummary()
            _networkSummary.value = summary
            serverManager.updateHostAddress(summary.primaryIpv4)
        }
    }

    fun selectProject(projectId: String) {
        _selectedProjectId.value = projectId
    }

    fun clearBanner() {
        _uiBannerMessage.value = null
    }

    fun createProjectFromIndividualFiles(
        name: String,
        htmlUri: Uri?,
        serverJsUri: Uri?,
        extraUris: List<Uri>
    ) {
        viewModelScope.launch {
            val res = projectRepo.createProjectFromFiles(name, htmlUri, serverJsUri, extraUris)
            res.onSuccess { proj ->
                _selectedProjectId.value = proj.manifest.id
                _uiBannerMessage.value = if (proj.validation.isCompatible) {
                    "Created project '${proj.manifest.name}' and verified compatibility."
                } else {
                    "Created '${proj.manifest.name}' with missing files/warnings. Inspect validation details."
                }
            }.onFailure { err ->
                _uiBannerMessage.value = "Project creation failed: ${err.message}"
            }
        }
    }

    fun importZipProject(zipUri: Uri, nameOverride: String?) {
        viewModelScope.launch {
            val res = projectRepo.importProjectFromZip(zipUri, nameOverride)
            res.onSuccess { proj ->
                _selectedProjectId.value = proj.manifest.id
                _uiBannerMessage.value = if (proj.validation.isCompatible) {
                    "Imported '${proj.manifest.name}' (${proj.fileCount} files)."
                } else {
                    "Imported '${proj.manifest.name}', but validation found issues."
                }
            }.onFailure { err ->
                _uiBannerMessage.value = "ZIP import blocked/failed: ${err.message}"
            }
        }
    }

    fun attachHtmlToProject(projectId: String, htmlUri: Uri) {
        viewModelScope.launch {
            projectRepo.attachHtmlFile(projectId, htmlUri)
                .onSuccess { _uiBannerMessage.value = "Updated HTML entry for '${it.manifest.name}'." }
                .onFailure { _uiBannerMessage.value = "Failed to update HTML: ${it.message}" }
        }
    }

    fun attachServerJsToProject(projectId: String, serverJsUri: Uri) {
        viewModelScope.launch {
            projectRepo.attachServerJsFile(projectId, serverJsUri)
                .onSuccess { _uiBannerMessage.value = "Attached ${it.manifest.serverJs} to '${it.manifest.name}'." }
                .onFailure { _uiBannerMessage.value = "Failed to attach server.js: ${it.message}" }
        }
    }

    fun renameProject(projectId: String, newName: String) {
        viewModelScope.launch {
            projectRepo.renameProject(projectId, newName)
                .onSuccess { _uiBannerMessage.value = "Renamed project to '${it.manifest.name}'." }
                .onFailure { _uiBannerMessage.value = "Rename failed: ${it.message}" }
        }
    }

    fun deleteProject(projectId: String) {
        viewModelScope.launch {
            if (hostStatus.value.projectId == projectId && hostStatus.value.isRunning) {
                app.stopAllHosting()
            }
            val deleted = projectRepo.deleteProject(projectId)
            if (deleted) {
                if (_selectedProjectId.value == projectId) {
                    _selectedProjectId.value = projectRepo.projects.value.firstOrNull()?.manifest?.id
                }
                _uiBannerMessage.value = "Project deleted."
            }
        }
    }

    fun restoreExampleProject() {
        viewModelScope.launch {
            val sample = projectRepo.restoreSampleProject()
            _selectedProjectId.value = sample.manifest.id
            _uiBannerMessage.value = "Restored '${sample.manifest.name}' example game."
        }
    }

    fun requestStartHosting(project: GameProject, onReadyToOpenArena: ((GameSessionConfig) -> Unit)? = null) {
        if (!project.validation.isCompatible) {
            val reason = project.validation.issues.firstOrNull()?.detail ?: "Project failed validation."
            _uiBannerMessage.value = "Cannot host '${project.manifest.name}': $reason"
            return
        }
        if (!project.isTrusted) {
            _pendingTrustProject.value = project
            return
        }
        launchTrustedHosting(project, onReadyToOpenArena)
    }

    fun confirmTrustAndHost() {
        val proj = _pendingTrustProject.value ?: return
        _pendingTrustProject.value = null
        viewModelScope.launch {
            val trusted = projectRepo.markProjectTrusted(proj.manifest.id).getOrNull() ?: proj
            launchTrustedHosting(trusted, null)
        }
    }

    fun dismissTrustDialog() {
        _pendingTrustProject.value = null
    }

    private fun launchTrustedHosting(
        project: GameProject,
        onReadyToOpenArena: ((GameSessionConfig) -> Unit)?
    ) {
        refreshNetworkInfo()
        app.startHostingProject(
            project = project,
            onStarted = { port ->
                val ip = NetworkUtils.getLocalNetworkSummary().primaryIpv4 ?: "127.0.0.1"
                val htmlFile = File(project.directoryPath, project.manifest.entryHtml)
                val loadUrl = if (htmlFile.exists()) {
                    "http://127.0.0.1:$port/"
                } else {
                    "http://127.0.0.1:$port/"
                }
                val session = GameSessionConfig(
                    mode = SessionMode.HOST,
                    projectId = project.manifest.id,
                    projectName = project.manifest.name,
                    entryHtmlPath = htmlFile.absolutePath,
                    hostAddress = ip,
                    port = port,
                    protocol = project.manifest.protocol,
                    loadUrl = loadUrl
                )
                _activeSession.value = session
                onReadyToOpenArena?.invoke(session)
            },
            onError = { msg ->
                _uiBannerMessage.value = "Hosting failed: $msg"
            }
        )
    }

    fun stopHosting() {
        app.stopAllHosting()
        _uiBannerMessage.value = "Server stopped and NSD lobby unregistered."
    }

    fun startDiscovery() {
        refreshNetworkInfo()
        nsdManager.startDiscovery()
    }

    fun stopDiscovery() {
        nsdManager.stopDiscovery()
    }

    fun buildHostArenaSession(project: GameProject): GameSessionConfig? {
        val status = hostStatus.value
        if (!status.isRunning || status.port <= 0) return null
        val ip = status.hostAddress ?: networkSummary.value.primaryIpv4 ?: "127.0.0.1"
        val htmlFile = File(project.directoryPath, project.manifest.entryHtml)
        val session = GameSessionConfig(
            mode = SessionMode.HOST,
            projectId = project.manifest.id,
            projectName = project.manifest.name,
            entryHtmlPath = htmlFile.absolutePath,
            hostAddress = ip,
            port = status.port,
            protocol = project.manifest.protocol,
            loadUrl = "http://127.0.0.1:${status.port}/"
        )
        _activeSession.value = session
        return session
    }

    fun buildOfflinePreviewSession(project: GameProject): GameSessionConfig {
        val htmlFile = File(project.directoryPath, project.manifest.entryHtml)
        val session = GameSessionConfig(
            mode = SessionMode.OFFLINE,
            projectId = project.manifest.id,
            projectName = project.manifest.name,
            entryHtmlPath = htmlFile.absolutePath,
            hostAddress = "127.0.0.1",
            port = 0,
            protocol = project.manifest.protocol,
            loadUrl = "file://${htmlFile.absolutePath}"
        )
        _activeSession.value = session
        return session
    }

    fun joinDiscoveredLobby(lobby: DiscoveredLobby): Result<GameSessionConfig> {
        if (!lobby.isResolved || lobby.hostAddress.isNullOrBlank() || lobby.port <= 0) {
            return Result.failure(IllegalStateException("Lobby '${lobby.projectName}' has not resolved an address and port yet."))
        }
        val localMatch = projects.value.firstOrNull {
            it.manifest.id == lobby.projectId || it.manifest.name.equals(lobby.projectName.removeSuffix(" (This Device)"), ignoreCase = true)
        }
        val loadUrl = if (localMatch != null) {
            val localHtml = File(localMatch.directoryPath, localMatch.manifest.entryHtml)
            if (localHtml.exists()) "file://${localHtml.absolutePath}" else "http://${lobby.hostAddress}:${lobby.port}/"
        } else {
            "http://${lobby.hostAddress}:${lobby.port}/"
        }
        val session = GameSessionConfig(
            mode = SessionMode.CLIENT,
            projectId = localMatch?.manifest?.id ?: lobby.projectId.ifBlank { lobby.serviceName },
            projectName = lobby.projectName,
            entryHtmlPath = localMatch?.let { File(it.directoryPath, it.manifest.entryHtml).absolutePath },
            hostAddress = lobby.hostAddress,
            port = lobby.port,
            protocol = lobby.protocol,
            loadUrl = loadUrl
        )
        _activeSession.value = session
        return Result.success(session)
    }

    fun toggleDiagnosticHostLobby() {
        if (diagHostState.value.isHostingTestLobby) {
            diagnostic.stopTemporaryTestLobby()
        } else {
            refreshNetworkInfo()
            diagnostic.startTemporaryTestLobby()
        }
    }

    fun runDiagnosticProbe(lobby: DiscoveredLobby) {
        diagnostic.runConnectionTest(lobby)
    }

    fun runLocalSelfDiagnosticProbe() {
        val state = diagHostState.value
        if (!state.isHostingTestLobby || state.port <= 0) {
            diagnostic.startTemporaryTestLobby()
        }
        viewModelScope.launch {
            val current = diagHostState.value
            val targetIp = current.hostIp ?: withContext(Dispatchers.IO) {
                NetworkUtils.getLocalNetworkSummary().primaryIpv4
            } ?: "127.0.0.1"
            diagnostic.runConnectionTestSync(
                DiscoveredLobby(
                    serviceName = "LAN-Test-Local",
                    projectName = "Local Host Loopback Probe",
                    projectId = "__diagnostic__",
                    protocol = "ws",
                    isDiagnostic = true,
                    hostAddress = targetIp,
                    port = current.port,
                    isResolved = current.port > 0
                )
            )
        }
    }
}
