package com.example.runtime

enum class ServerState {
    STOPPED,
    STARTING,
    RUNNING,
    STOPPING,
    FAILED
}

enum class LogLevel {
    INFO,
    WARN,
    ERROR
}

data class ServerLogEntry(
    val timestampMs: Long,
    val level: LogLevel,
    val message: String
)

data class HostServerStatus(
    val state: ServerState = ServerState.STOPPED,
    val projectId: String? = null,
    val projectName: String? = null,
    val hostAddress: String? = null,
    val port: Int = 0,
    val connectedPlayers: Int = 0,
    val errorMessage: String? = null,
    val logs: List<ServerLogEntry> = emptyList()
) {
    val isRunning: Boolean get() = state == ServerState.RUNNING
    val isBusy: Boolean get() = state == ServerState.STARTING || state == ServerState.STOPPING
}
