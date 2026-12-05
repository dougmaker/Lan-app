package com.example.project

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.io.FileOutputStream
import java.util.UUID

class ProjectRepository(
    private val context: Context,
    private val projectsRoot: File = File(context.filesDir, "projects")
) {
    companion object {
        const val MANIFEST_FILENAME = ".landiscovered_project.json"
        private val json = Json {
            prettyPrint = true
            ignoreUnknownKeys = true
            encodeDefaults = true
        }
    }

    private val _projects = MutableStateFlow<List<GameProject>>(emptyList())
    val projects: StateFlow<List<GameProject>> = _projects.asStateFlow()

    init {
        if (!projectsRoot.exists()) {
            projectsRoot.mkdirs()
        }
        SampleGameSeeder.seedIfNeeded(projectsRoot, this)
        refreshProjectsSync()
    }

    suspend fun refreshProjects() = withContext(Dispatchers.IO) {
        refreshProjectsSync()
    }

    fun refreshProjectsSync() {
        if (!projectsRoot.exists()) projectsRoot.mkdirs()
        val loaded = projectsRoot.listFiles()
            ?.filter { it.isDirectory && !it.name.contains("_staging_") }
            ?.mapNotNull { dir -> loadProjectFromDir(dir) }
            ?.sortedByDescending { it.manifest.updatedAtEpochMs }
            ?: emptyList()
        _projects.value = loaded
    }

    fun getProject(projectId: String): GameProject? {
        val dir = File(projectsRoot, sanitizeId(projectId))
        if (!dir.exists() || !dir.isDirectory) return null
        return loadProjectFromDir(dir)
    }

    suspend fun createProjectFromFiles(
        projectName: String,
        htmlUri: Uri?,
        serverJsUri: Uri?,
        extraAssetUris: List<Uri> = emptyList()
    ): Result<GameProject> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanName = projectName.trim().ifBlank { "Untitled Game" }
            val id = generateUniqueId(cleanName)
            val dir = File(projectsRoot, id)
            dir.mkdirs()

            if (htmlUri != null) {
                copyUriToFile(htmlUri, File(dir, "index.html"))
            }
            if (serverJsUri != null) {
                copyUriToFile(serverJsUri, File(dir, "server.js"))
            }
            extraAssetUris.forEach { assetUri ->
                val filename = resolveDisplayName(assetUri) ?: "asset_${System.currentTimeMillis()}"
                val safeTarget = ProjectValidator.resolveSafeChild(dir, filename)
                    ?: throw SecurityException("Unsafe filename: $filename")
                copyUriToFile(assetUri, safeTarget)
            }

            val now = System.currentTimeMillis()
            val manifest = ProjectManifest(
                id = id,
                name = cleanName,
                entryHtml = "index.html",
                serverJs = "server.js",
                hasPackageJson = File(dir, "package.json").exists(),
                createdAtEpochMs = now,
                updatedAtEpochMs = now
            )
            writeManifest(dir, manifest)
            refreshProjectsSync()
            loadProjectFromDir(dir) ?: error("Failed to load created project")
        }
    }

    suspend fun createProjectFromRawContents(
        projectName: String,
        htmlContent: String?,
        serverJsContent: String?,
        packageJsonContent: String? = null
    ): Result<GameProject> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanName = projectName.trim().ifBlank { "Untitled Game" }
            val id = generateUniqueId(cleanName)
            val dir = File(projectsRoot, id)
            dir.mkdirs()

            if (htmlContent != null) {
                File(dir, "index.html").writeText(htmlContent, Charsets.UTF_8)
            }
            if (serverJsContent != null) {
                File(dir, "server.js").writeText(serverJsContent, Charsets.UTF_8)
            }
            if (packageJsonContent != null) {
                File(dir, "package.json").writeText(packageJsonContent, Charsets.UTF_8)
            }

            val now = System.currentTimeMillis()
            val manifest = ProjectManifest(
                id = id,
                name = cleanName,
                entryHtml = "index.html",
                serverJs = "server.js",
                hasPackageJson = File(dir, "package.json").exists(),
                createdAtEpochMs = now,
                updatedAtEpochMs = now
            )
            writeManifest(dir, manifest)
            refreshProjectsSync()
            loadProjectFromDir(dir) ?: error("Failed to load created project")
        }
    }

    suspend fun importProjectFromZip(
        zipUri: Uri,
        projectNameOverride: String? = null
    ): Result<GameProject> = withContext(Dispatchers.IO) {
        runCatching {
            val fallbackName = resolveDisplayName(zipUri)?.substringBeforeLast(".") ?: "Imported ZIP Game"
            val cleanName = projectNameOverride?.trim()?.ifBlank { fallbackName } ?: fallbackName
            val id = generateUniqueId(cleanName)
            val dir = File(projectsRoot, id)

            try {
                context.contentResolver.openInputStream(zipUri)?.use { stream ->
                    ZipImportHelper.extractZipSafely(stream, dir)
                } ?: error("Unable to open ZIP file stream.")
            } catch (e: Exception) {
                dir.deleteRecursively()
                throw e
            }

            // Detect entry HTML if index.html is named differently (e.g., single *.html file at root)
            val entryHtml = detectEntryHtml(dir)
            val serverJs = detectServerJs(dir)
            val now = System.currentTimeMillis()
            val manifest = ProjectManifest(
                id = id,
                name = cleanName,
                entryHtml = entryHtml,
                serverJs = serverJs,
                hasPackageJson = File(dir, "package.json").exists(),
                createdAtEpochMs = now,
                updatedAtEpochMs = now
            )
            writeManifest(dir, manifest)
            refreshProjectsSync()
            loadProjectFromDir(dir) ?: error("Failed to load imported ZIP project")
        }
    }

    suspend fun attachHtmlFile(projectId: String, htmlUri: Uri): Result<GameProject> = withContext(Dispatchers.IO) {
        runCatching {
            val dir = File(projectsRoot, sanitizeId(projectId))
            require(dir.exists()) { "Project does not exist." }
            val existing = readManifest(dir) ?: error("Manifest missing.")
            val targetName = existing.entryHtml.ifBlank { "index.html" }
            copyUriToFile(htmlUri, File(dir, targetName))
            writeManifest(dir, existing.copy(updatedAtEpochMs = System.currentTimeMillis()))
            refreshProjectsSync()
            loadProjectFromDir(dir) ?: error("Failed to reload project")
        }
    }

    suspend fun attachServerJsFile(projectId: String, serverJsUri: Uri): Result<GameProject> = withContext(Dispatchers.IO) {
        runCatching {
            val dir = File(projectsRoot, sanitizeId(projectId))
            require(dir.exists()) { "Project does not exist." }
            val existing = readManifest(dir) ?: error("Manifest missing.")
            val targetName = existing.serverJs.ifBlank { "server.js" }
            copyUriToFile(serverJsUri, File(dir, targetName))
            // Reset trust hash whenever server code is replaced!
            writeManifest(
                dir,
                existing.copy(
                    updatedAtEpochMs = System.currentTimeMillis(),
                    trustedCodeHash = null
                )
            )
            refreshProjectsSync()
            loadProjectFromDir(dir) ?: error("Failed to reload project")
        }
    }

    suspend fun renameProject(projectId: String, newName: String): Result<GameProject> = withContext(Dispatchers.IO) {
        runCatching {
            val trimmed = newName.trim()
            require(trimmed.isNotEmpty()) { "Project name cannot be empty." }
            val dir = File(projectsRoot, sanitizeId(projectId))
            require(dir.exists()) { "Project not found." }
            val manifest = readManifest(dir) ?: error("Project manifest not found.")
            writeManifest(
                dir,
                manifest.copy(
                    name = trimmed,
                    updatedAtEpochMs = System.currentTimeMillis()
                )
            )
            refreshProjectsSync()
            loadProjectFromDir(dir) ?: error("Failed to reload renamed project")
        }
    }

    suspend fun deleteProject(projectId: String): Boolean = withContext(Dispatchers.IO) {
        val dir = File(projectsRoot, sanitizeId(projectId))
        if (!dir.exists()) return@withContext false
        val deleted = dir.deleteRecursively()
        refreshProjectsSync()
        deleted
    }

    suspend fun restoreSampleProject(): GameProject = withContext(Dispatchers.IO) {
        val sampleDir = File(projectsRoot, SampleGameSeeder.SAMPLE_PROJECT_ID)
        sampleDir.deleteRecursively()
        SampleGameSeeder.seedIfNeeded(projectsRoot, this@ProjectRepository)
        refreshProjectsSync()
        getProject(SampleGameSeeder.SAMPLE_PROJECT_ID) ?: error("Failed to restore sample project")
    }

    suspend fun markProjectTrusted(projectId: String): Result<GameProject> = withContext(Dispatchers.IO) {
        runCatching {
            val dir = File(projectsRoot, sanitizeId(projectId))
            val manifest = readManifest(dir) ?: error("Project manifest missing.")
            val serverFile = ProjectValidator.resolveSafeChild(dir, manifest.serverJs)
                ?: error("Invalid server.js path.")
            val hash = ProjectValidator.computeFileSha256(serverFile)
                ?: error("Cannot compute hash for missing ${manifest.serverJs}.")
            writeManifest(
                dir,
                manifest.copy(
                    trustedCodeHash = hash,
                    updatedAtEpochMs = System.currentTimeMillis()
                )
            )
            refreshProjectsSync()
            loadProjectFromDir(dir) ?: error("Failed to load trusted project")
        }
    }

    fun writeManifest(projectDir: File, manifest: ProjectManifest) {
        File(projectDir, MANIFEST_FILENAME).writeText(json.encodeToString(manifest), Charsets.UTF_8)
    }

    private fun readManifest(projectDir: File): ProjectManifest? {
        val file = File(projectDir, MANIFEST_FILENAME)
        if (!file.exists()) return null
        return runCatching {
            json.decodeFromString<ProjectManifest>(file.readText(Charsets.UTF_8))
        }.getOrNull()
    }

    private fun loadProjectFromDir(dir: File): GameProject? {
        val manifest = readManifest(dir) ?: ProjectManifest(
            id = dir.name,
            name = dir.name,
            entryHtml = detectEntryHtml(dir),
            serverJs = detectServerJs(dir),
            hasPackageJson = File(dir, "package.json").exists(),
            createdAtEpochMs = dir.lastModified(),
            updatedAtEpochMs = dir.lastModified()
        )
        val files = dir.walkTopDown().filter { it.isFile && it.name != MANIFEST_FILENAME }.toList()
        val totalBytes = files.sumOf { it.length() }
        val validation = ProjectValidator.validateProjectDirectory(
            projectDir = dir,
            entryHtml = manifest.entryHtml,
            serverJs = manifest.serverJs
        )
        val serverFile = ProjectValidator.resolveSafeChild(dir, manifest.serverJs)
        val serverHash = if (serverFile != null) ProjectValidator.computeFileSha256(serverFile) else null
        return GameProject(
            manifest = manifest,
            directoryPath = dir.absolutePath,
            fileCount = files.size,
            totalSizeBytes = totalBytes,
            validation = validation,
            currentServerHash = serverHash
        )
    }

    private fun detectEntryHtml(dir: File): String {
        if (File(dir, "index.html").exists()) return "index.html"
        val firstHtml = dir.listFiles()?.firstOrNull { it.isFile && it.extension.equals("html", ignoreCase = true) }
        return firstHtml?.name ?: "index.html"
    }

    private fun detectServerJs(dir: File): String {
        if (File(dir, "server.js").exists()) return "server.js"
        val pkg = File(dir, "package.json")
        if (pkg.exists()) {
            runCatching {
                val main = org.json.JSONObject(pkg.readText()).optString("main")
                if (main.isNotBlank() && File(dir, main).exists()) return main
            }
        }
        return "server.js"
    }

    private fun copyUriToFile(uri: Uri, target: File) {
        target.parentFile?.mkdirs()
        context.contentResolver.openInputStream(uri)?.use { input ->
            FileOutputStream(target).use { output ->
                input.copyTo(output)
            }
        } ?: error("Could not read selected file ($uri)")
    }

    private fun resolveDisplayName(uri: Uri): String? {
        if (uri.scheme == "file") return File(uri.path ?: "").name
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0) return cursor.getString(idx)
            }
        }
        return uri.lastPathSegment?.substringAfterLast('/')
    }

    private fun generateUniqueId(name: String): String {
        val slug = name.lowercase()
            .replace(Regex("[^a-z0-9]+"), "_")
            .trim('_')
            .take(28)
            .ifBlank { "game" }
        val suffix = UUID.randomUUID().toString().take(6)
        return "${slug}_$suffix"
    }

    private fun sanitizeId(raw: String): String = raw.replace(Regex("[^a-zA-Z0-9_-]"), "")
}
