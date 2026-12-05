package com.example.network

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.coroutines.resume

data class DiscoveredLobby(
    val serviceName: String,
    val projectName: String,
    val projectId: String,
    val protocol: String,
    val isDiagnostic: Boolean,
    val hostAddress: String?,
    val port: Int,
    val isResolved: Boolean,
    val discoveredAtMs: Long = System.currentTimeMillis()
)

sealed interface DiscoveryState {
    data object Idle : DiscoveryState
    data object Discovering : DiscoveryState
    data class Error(val message: String) : DiscoveryState
}

sealed interface RegistrationState {
    data object Unregistered : RegistrationState
    data object Registering : RegistrationState
    data class Registered(val serviceName: String, val port: Int) : RegistrationState
    data class Error(val message: String) : RegistrationState
}

/**
 * Native Android Network Service Discovery (NSD) manager for LAN Discovered.
 * Uses service type `_landiscovering._tcp.` and manages MulticastLock + serialized service resolution.
 */
class LanNsdManager(private val context: Context) {

    companion object {
        const val SERVICE_TYPE = "_landiscovering._tcp."
    }

    private val nsdManager: NsdManager? by lazy {
        runCatching { context.getSystemService(Context.NSD_SERVICE) as? NsdManager }.getOrNull()
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val resolveMutex = Mutex()

    private val _discoveryState = MutableStateFlow<DiscoveryState>(DiscoveryState.Idle)
    val discoveryState: StateFlow<DiscoveryState> = _discoveryState.asStateFlow()

    private val _discoveredLobbies = MutableStateFlow<List<DiscoveredLobby>>(emptyList())
    val discoveredLobbies: StateFlow<List<DiscoveredLobby>> = _discoveredLobbies.asStateFlow()

    private val _gameRegistrationState = MutableStateFlow<RegistrationState>(RegistrationState.Unregistered)
    val gameRegistrationState: StateFlow<RegistrationState> = _gameRegistrationState.asStateFlow()

    private val _diagRegistrationState = MutableStateFlow<RegistrationState>(RegistrationState.Unregistered)
    val diagRegistrationState: StateFlow<RegistrationState> = _diagRegistrationState.asStateFlow()

    private var discoveryListener: NsdManager.DiscoveryListener? = null
    private var gameRegistrationListener: NsdManager.RegistrationListener? = null
    private var diagRegistrationListener: NsdManager.RegistrationListener? = null
    private var discoveryMulticastLock: WifiManager.MulticastLock? = null
    private var hostMulticastLock: WifiManager.MulticastLock? = null

    private var activeGameServiceName: String? = null
    private var activeDiagServiceName: String? = null

    fun registerGameLobby(
        projectId: String,
        projectName: String,
        port: Int,
        protocol: String = "ws"
    ) {
        unregisterGameLobby()
        val mgr = nsdManager
        if (mgr == null) {
            _gameRegistrationState.value = RegistrationState.Error("NsdManager unavailable on this device.")
            return
        }
        if (port <= 0) {
            _gameRegistrationState.value = RegistrationState.Error("Cannot register NSD service with invalid port $port.")
            return
        }

        hostMulticastLock = NetworkUtils.acquireMulticastLock(context, "LanDiscoveredHostLock")
        _gameRegistrationState.value = RegistrationState.Registering

        val rawName = "${projectName.take(24)} (${NetworkUtils.safeDeviceLabel()})"
        val serviceInfo = NsdServiceInfo().apply {
            serviceName = rawName
            serviceType = SERVICE_TYPE
            setPort(port)
            setAttribute("projectId", projectId.take(64))
            setAttribute("projectName", projectName.take(64))
            setAttribute("protocol", protocol.take(16))
            setAttribute("kind", "game")
        }

        val listener = object : NsdManager.RegistrationListener {
            override fun onServiceRegistered(info: NsdServiceInfo) {
                activeGameServiceName = info.serviceName
                _gameRegistrationState.value = RegistrationState.Registered(info.serviceName, port)
            }

            override fun onRegistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {
                _gameRegistrationState.value = RegistrationState.Error("NSD registration failed (code $errorCode).")
            }

            override fun onServiceUnregistered(serviceInfo: NsdServiceInfo) {
                activeGameServiceName = null
                _gameRegistrationState.value = RegistrationState.Unregistered
            }

            override fun onUnregistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {
                activeGameServiceName = null
                _gameRegistrationState.value = RegistrationState.Unregistered
            }
        }
        gameRegistrationListener = listener
        runCatching {
            mgr.registerService(serviceInfo, NsdManager.PROTOCOL_DNS_SD, listener)
        }.onFailure { err ->
            _gameRegistrationState.value = RegistrationState.Error("NSD register error: ${err.message}")
        }
    }

    fun unregisterGameLobby() {
        val mgr = nsdManager
        val listener = gameRegistrationListener
        gameRegistrationListener = null
        activeGameServiceName = null
        if (mgr != null && listener != null) {
            runCatching { mgr.unregisterService(listener) }
        }
        runCatching { hostMulticastLock?.release() }
        hostMulticastLock = null
        _gameRegistrationState.value = RegistrationState.Unregistered
    }

    fun registerDiagnosticLobby(port: Int) {
        unregisterDiagnosticLobby()
        val mgr = nsdManager ?: run {
            _diagRegistrationState.value = RegistrationState.Error("NsdManager unavailable.")
            return
        }
        if (port <= 0) return

        _diagRegistrationState.value = RegistrationState.Registering
        val serviceInfo = NsdServiceInfo().apply {
            serviceName = "LAN-Test-${NetworkUtils.safeDeviceLabel()}"
            serviceType = SERVICE_TYPE
            setPort(port)
            setAttribute("projectId", "__diagnostic__")
            setAttribute("projectName", "Offline Visibility Probe")
            setAttribute("protocol", "ws")
            setAttribute("kind", "diagnostic")
        }

        val listener = object : NsdManager.RegistrationListener {
            override fun onServiceRegistered(info: NsdServiceInfo) {
                activeDiagServiceName = info.serviceName
                _diagRegistrationState.value = RegistrationState.Registered(info.serviceName, port)
            }

            override fun onRegistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {
                _diagRegistrationState.value = RegistrationState.Error("Diagnostic NSD failed (code $errorCode).")
            }

            override fun onServiceUnregistered(serviceInfo: NsdServiceInfo) {
                activeDiagServiceName = null
                _diagRegistrationState.value = RegistrationState.Unregistered
            }

            override fun onUnregistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {
                activeDiagServiceName = null
                _diagRegistrationState.value = RegistrationState.Unregistered
            }
        }
        diagRegistrationListener = listener
        runCatching {
            mgr.registerService(serviceInfo, NsdManager.PROTOCOL_DNS_SD, listener)
        }.onFailure { err ->
            _diagRegistrationState.value = RegistrationState.Error("Diagnostic register error: ${err.message}")
        }
    }

    fun unregisterDiagnosticLobby() {
        val mgr = nsdManager
        val listener = diagRegistrationListener
        diagRegistrationListener = null
        activeDiagServiceName = null
        if (mgr != null && listener != null) {
            runCatching { mgr.unregisterService(listener) }
        }
        _diagRegistrationState.value = RegistrationState.Unregistered
    }

    fun startDiscovery() {
        stopDiscovery()
        val mgr = nsdManager
        if (mgr == null) {
            _discoveryState.value = DiscoveryState.Error("Network Service Discovery is not supported on this device.")
            return
        }

        discoveryMulticastLock = NetworkUtils.acquireMulticastLock(context, "LanDiscoveredBrowseLock")
        _discoveredLobbies.value = emptyList()
        _discoveryState.value = DiscoveryState.Discovering

        val listener = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(regType: String) {
                _discoveryState.value = DiscoveryState.Discovering
            }

            override fun onServiceFound(serviceInfo: NsdServiceInfo) {
                if (serviceInfo.serviceType != SERVICE_TYPE && !serviceInfo.serviceType.contains("_landiscovering")) {
                    return
                }
                val isSelfDiag = activeDiagServiceName != null && serviceInfo.serviceName == activeDiagServiceName
                val isSelfGame = activeGameServiceName != null && serviceInfo.serviceName == activeGameServiceName

                // Add placeholder immediately, then resolve to obtain actual host & port
                upsertLobby(
                    DiscoveredLobby(
                        serviceName = serviceInfo.serviceName,
                        projectName = if (isSelfDiag) "Offline Visibility Probe (This Phone)" else serviceInfo.serviceName,
                        projectId = "",
                        protocol = "ws",
                        isDiagnostic = isSelfDiag || serviceInfo.serviceName.startsWith("LAN-Test-"),
                        hostAddress = null,
                        port = 0,
                        isResolved = false
                    )
                )

                scope.launch {
                    val resolved = resolveServiceQueued(mgr, serviceInfo)
                    if (resolved != null) {
                        val attrs = resolved.attributes
                        val projId = attrs["projectId"]?.let { String(it, Charsets.UTF_8) } ?: ""
                        val projName = attrs["projectName"]?.let { String(it, Charsets.UTF_8) }
                            ?.ifBlank { resolved.serviceName } ?: resolved.serviceName
                        val proto = attrs["protocol"]?.let { String(it, Charsets.UTF_8) } ?: "ws"
                        val kind = attrs["kind"]?.let { String(it, Charsets.UTF_8) } ?: "game"
                        val hostIp = resolved.host?.hostAddress
                        val port = resolved.port

                        val displayProjName = when {
                            isSelfGame || isSelfDiag -> "$projName (This Device)"
                            else -> projName
                        }
                        upsertLobby(
                            DiscoveredLobby(
                                serviceName = resolved.serviceName,
                                projectName = displayProjName,
                                projectId = projId,
                                protocol = proto,
                                isDiagnostic = kind == "diagnostic" || resolved.serviceName.startsWith("LAN-Test-"),
                                hostAddress = hostIp,
                                port = port,
                                isResolved = hostIp != null && port > 0
                            )
                        )
                    }
                }
            }

            override fun onServiceLost(serviceInfo: NsdServiceInfo) {
                _discoveredLobbies.value = _discoveredLobbies.value.filterNot {
                    it.serviceName == serviceInfo.serviceName
                }
            }

            override fun onDiscoveryStopped(serviceType: String) {
                if (_discoveryState.value is DiscoveryState.Discovering) {
                    _discoveryState.value = DiscoveryState.Idle
                }
            }

            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {
                _discoveryState.value = DiscoveryState.Error("Failed to start NSD discovery (error $errorCode). Ensure Wi-Fi or Hotspot is active.")
            }

            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {
                _discoveryState.value = DiscoveryState.Idle
            }
        }

        discoveryListener = listener
        runCatching {
            mgr.discoverServices(SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, listener)
        }.onFailure { err ->
            _discoveryState.value = DiscoveryState.Error("NSD discovery failed: ${err.message}")
        }
    }

    fun stopDiscovery() {
        val mgr = nsdManager
        val listener = discoveryListener
        discoveryListener = null
        if (mgr != null && listener != null) {
            runCatching { mgr.stopServiceDiscovery(listener) }
        }
        runCatching { discoveryMulticastLock?.release() }
        discoveryMulticastLock = null
        if (_discoveryState.value is DiscoveryState.Discovering) {
            _discoveryState.value = DiscoveryState.Idle
        }
    }

    private suspend fun resolveServiceQueued(mgr: NsdManager, serviceInfo: NsdServiceInfo): NsdServiceInfo? {
        return resolveMutex.withLock {
            suspendCancellableCoroutine { cont ->
                @Suppress("DEPRECATION")
                mgr.resolveService(serviceInfo, object : NsdManager.ResolveListener {
                    override fun onResolveFailed(info: NsdServiceInfo, errorCode: Int) {
                        if (cont.isActive) cont.resume(null)
                    }

                    override fun onServiceResolved(info: NsdServiceInfo) {
                        if (cont.isActive) cont.resume(info)
                    }
                })
            }
        }
    }

    private fun upsertLobby(lobby: DiscoveredLobby) {
        val current = _discoveredLobbies.value.toMutableList()
        val idx = current.indexOfFirst { it.serviceName == lobby.serviceName }
        if (idx >= 0) current[idx] = lobby else current.add(0, lobby)
        _discoveredLobbies.value = current
    }
}
