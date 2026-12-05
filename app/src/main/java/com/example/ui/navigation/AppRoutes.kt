package com.example.ui.navigation

import kotlinx.serialization.Serializable

@Serializable
object HomeRoute

@Serializable
object ProjectsRoute

@Serializable
object NetworkingRoute

@Serializable
data class GameArenaRoute(
    val projectId: String,
    val projectName: String,
    val mode: String,
    val hostAddress: String,
    val port: Int,
    val protocol: String,
    val loadUrl: String
)
