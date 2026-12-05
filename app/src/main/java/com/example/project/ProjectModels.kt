package com.example.project

import kotlinx.serialization.Serializable

@Serializable
data class ProjectManifest(
    val id: String,
    val name: String,
    val entryHtml: String = "index.html",
    val serverJs: String = "server.js",
    val hasPackageJson: Boolean = false,
    val protocol: String = "ws",
    val preferredPort: Int = 0,
    val description: String = "",
    val createdAtEpochMs: Long = 0L,
    val updatedAtEpochMs: Long = 0L,
    val trustedCodeHash: String? = null,
    val isBundledExample: Boolean = false
)

enum class ValidationSeverity {
    INFO,
    WARNING,
    ERROR
}

data class ValidationIssue(
    val severity: ValidationSeverity,
    val title: String,
    val detail: String
)

data class ProjectValidationResult(
    val isCompatible: Boolean,
    val hasHtmlEntry: Boolean,
    val hasServerJs: Boolean,
    val detectedModules: List<String>,
    val unsupportedModules: List<String>,
    val missingAssets: List<String>,
    val syntaxWarnings: List<String>,
    val issues: List<ValidationIssue>
)

data class GameProject(
    val manifest: ProjectManifest,
    val directoryPath: String,
    val fileCount: Int,
    val totalSizeBytes: Long,
    val validation: ProjectValidationResult,
    val currentServerHash: String?
) {
    val isTrusted: Boolean
        get() = manifest.trustedCodeHash != null && manifest.trustedCodeHash == currentServerHash
}
