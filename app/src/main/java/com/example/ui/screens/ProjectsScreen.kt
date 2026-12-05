package com.example.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DriveFileRenameOutline
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.FolderZip
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.SportsEsports
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.project.GameProject
import com.example.project.ValidationSeverity
import com.example.runtime.HostServerStatus
import com.example.ui.components.CompatibilityBadge
import com.example.ui.theme.AmberSignal
import com.example.ui.theme.CoralError
import com.example.ui.theme.CyanContainer
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.EmeraldMint
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.SlateBorder
import com.example.ui.theme.SlateCard

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
fun ProjectsScreen(
    projects: List<GameProject>,
    hostStatus: HostServerStatus,
    onCreateFromFiles: (name: String, htmlUri: Uri?, serverJsUri: Uri?, extraUris: List<Uri>) -> Unit,
    onImportZip: (zipUri: Uri, nameOverride: String?) -> Unit,
    onAttachHtml: (projectId: String, uri: Uri) -> Unit,
    onAttachServerJs: (projectId: String, uri: Uri) -> Unit,
    onRenameProject: (projectId: String, newName: String) -> Unit,
    onDeleteProject: (projectId: String) -> Unit,
    onHostProject: (GameProject) -> Unit,
    onOpenOfflinePreview: (GameProject) -> Unit,
    onRestoreSample: () -> Unit,
    modifier: Modifier = Modifier
) {
    var showCreateDialog by remember { mutableStateOf(false) }
    var inspectedProject by remember { mutableStateOf<GameProject?>(null) }
    var renameTarget by remember { mutableStateOf<GameProject?>(null) }
    var deleteTarget by remember { mutableStateOf<GameProject?>(null) }
    var pendingAttachTargetId by remember { mutableStateOf<String?>(null) }

    // Create-from-files temporary state
    var newProjectName by remember { mutableStateOf("") }
    var pickedHtmlUri by remember { mutableStateOf<Uri?>(null) }
    var pickedServerUri by remember { mutableStateOf<Uri?>(null) }
    var pickedExtraUris by remember { mutableStateOf<List<Uri>>(emptyList()) }

    val zipPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            onImportZip(uri, null)
        }
    }

    val quickHtmlPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            val targetId = pendingAttachTargetId
            if (targetId != null) {
                onAttachHtml(targetId, uri)
                pendingAttachTargetId = null
            } else {
                pickedHtmlUri = uri
                showCreateDialog = true
            }
        }
    }

    val dialogHtmlLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) pickedHtmlUri = uri
    }

    val dialogServerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) pickedServerUri = uri
    }

    val dialogAssetsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isNotEmpty()) pickedExtraUris = uris
    }

    val attachServerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        val id = pendingAttachTargetId
        pendingAttachTargetId = null
        if (uri != null && id != null) {
            onAttachServerJs(id, uri)
        }
    }

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        LazyColumn(
            modifier = Modifier
                .widthIn(max = 840.dp)
                .fillMaxSize()
                .padding(horizontal = 20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item {
                Spacer(modifier = Modifier.height(12.dp))
                Text(
                    text = "Game Projects",
                    style = MaterialTheme.typography.headlineMedium
                )
                Text(
                    text = "Import HTML games + server.js files or full ZIP bundles into isolated workspaces.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(12.dp))

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Button(
                        onClick = {
                            newProjectName = ""
                            pickedHtmlUri = null
                            pickedServerUri = null
                            pickedExtraUris = emptyList()
                            showCreateDialog = true
                        },
                        modifier = Modifier.testTag("create_project_button")
                    ) {
                        Icon(Icons.Filled.Add, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text("Create Project")
                    }

                    OutlinedButton(
                        onClick = {
                            pendingAttachTargetId = null
                            newProjectName = "Imported HTML Game"
                            pickedServerUri = null
                            pickedExtraUris = emptyList()
                            quickHtmlPickerLauncher.launch(arrayOf("text/html", "text/*"))
                        },
                        modifier = Modifier.testTag("import_html_button")
                    ) {
                        Icon(Icons.Filled.UploadFile, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text("Import HTML")
                    }

                    OutlinedButton(
                        onClick = {
                            zipPickerLauncher.launch(arrayOf("application/zip", "application/x-zip-compressed", "*/*"))
                        },
                        modifier = Modifier.testTag("import_zip_button")
                    ) {
                        Icon(Icons.Filled.FolderZip, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text("Import ZIP")
                    }
                }
            }

            if (projects.isEmpty()) {
                item {
                    Surface(
                        shape = MaterialTheme.shapes.large,
                        color = SlateCard,
                        border = BorderStroke(1.dp, SlateBorder),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.SportsEsports,
                                contentDescription = null,
                                tint = ElectricCyan,
                                modifier = Modifier.size(44.dp)
                            )
                            Text("No Game Projects Yet", style = MaterialTheme.typography.titleLarge)
                            Text(
                                text = "Create a project from HTML + server.js files, import a ZIP archive, or restore the built-in Neon Pong LAN example.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            OutlinedButton(onClick = onRestoreSample) {
                                Icon(Icons.Filled.Restore, contentDescription = null)
                                Spacer(Modifier.width(6.dp))
                                Text("Restore Neon Pong LAN")
                            }
                        }
                    }
                }
            } else {
                items(projects, key = { it.manifest.id }) { project ->
                    val isHosted = hostStatus.isRunning && hostStatus.projectId == project.manifest.id
                    ProjectItemCard(
                        project = project,
                        isCurrentlyHosted = isHosted,
                        onHost = { onHostProject(project) },
                        onOpen = { onOpenOfflinePreview(project) },
                        onInspect = { inspectedProject = project },
                        onRename = { renameTarget = project },
                        onDelete = { deleteTarget = project }
                    )
                }
            }

            item {
                Spacer(modifier = Modifier.height(24.dp))
            }
        }
    }

    // Method A: Create Project from individual HTML + server.js (+ optional assets)
    if (showCreateDialog) {
        AlertDialog(
            onDismissRequest = { showCreateDialog = false },
            title = { Text("Create Project (Individual Files)") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = newProjectName,
                        onValueChange = { newProjectName = it },
                        label = { Text("Project Name") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("create_project_name_input")
                    )

                    OutlinedButton(
                        onClick = { dialogHtmlLauncher.launch(arrayOf("text/html", "text/*")) },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Filled.UploadFile, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text(if (pickedHtmlUri != null) "HTML Selected (Change)" else "1. Select index.html")
                    }

                    OutlinedButton(
                        onClick = { dialogServerLauncher.launch(arrayOf("application/javascript", "text/javascript", "text/*")) },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Filled.AttachFile, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text(if (pickedServerUri != null) "server.js Selected (Change)" else "2. Select server.js")
                    }

                    OutlinedButton(
                        onClick = { dialogAssetsLauncher.launch(arrayOf("*/*")) },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            if (pickedExtraUris.isEmpty()) "3. Optional Extra Assets (0)"
                            else "Extra Assets Selected (${pickedExtraUris.size})"
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onCreateFromFiles(newProjectName, pickedHtmlUri, pickedServerUri, pickedExtraUris)
                        showCreateDialog = false
                    },
                    enabled = newProjectName.isNotBlank() || pickedHtmlUri != null || pickedServerUri != null,
                    modifier = Modifier.testTag("confirm_create_project_button")
                ) {
                    Text("Create")
                }
            },
            dismissButton = {
                TextButton(onClick = { showCreateDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }

    // Rename dialog
    renameTarget?.let { target ->
        var editedName by remember(target.manifest.id) { mutableStateOf(target.manifest.name) }
        AlertDialog(
            onDismissRequest = { renameTarget = null },
            title = { Text("Rename Project") },
            text = {
                OutlinedTextField(
                    value = editedName,
                    onValueChange = { editedName = it },
                    label = { Text("New Project Name") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("rename_project_input")
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        onRenameProject(target.manifest.id, editedName)
                        renameTarget = null
                    },
                    enabled = editedName.isNotBlank(),
                    modifier = Modifier.testTag("confirm_rename_button")
                ) {
                    Text("Rename")
                }
            },
            dismissButton = {
                TextButton(onClick = { renameTarget = null }) {
                    Text("Cancel")
                }
            }
        )
    }

    // Delete confirmation dialog
    deleteTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            icon = { Icon(Icons.Filled.Delete, contentDescription = null, tint = CoralError) },
            title = { Text("Delete '${target.manifest.name}'?") },
            text = {
                Text("This permanently deletes only '${target.manifest.name}' and its files (${target.fileCount} files). Other projects are untouched.")
            },
            confirmButton = {
                Button(
                    onClick = {
                        onDeleteProject(target.manifest.id)
                        deleteTarget = null
                    },
                    modifier = Modifier.testTag("confirm_delete_button")
                ) {
                    Text("Delete")
                }
            },
            dismissButton = {
                TextButton(onClick = { deleteTarget = null }) {
                    Text("Cancel")
                }
            }
        )
    }

    // Project inspection & file attachment sheet
    inspectedProject?.let { proj ->
        val latest = projects.firstOrNull { it.manifest.id == proj.manifest.id } ?: proj
        ModalBottomSheet(
            onDismissRequest = { inspectedProject = null },
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(latest.manifest.name, style = MaterialTheme.typography.headlineSmall)
                    CompatibilityBadge(latest.validation.isCompatible)
                }

                Text(
                    text = "Files: ${latest.fileCount} • Entry: ${latest.manifest.entryHtml} • Server: ${latest.manifest.serverJs}",
                    fontFamily = JetBrainsMonoFontFamily,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = {
                            pendingAttachTargetId = latest.manifest.id
                            quickHtmlPickerLauncher.launch(arrayOf("text/html", "text/*"))
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Attach HTML")
                    }
                    OutlinedButton(
                        onClick = {
                            pendingAttachTargetId = latest.manifest.id
                            attachServerLauncher.launch(arrayOf("application/javascript", "text/javascript", "text/*"))
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Attach server.js")
                    }
                }

                Text("Validation Report", style = MaterialTheme.typography.titleMedium)
                latest.validation.issues.forEach { issue ->
                    val (icon, tint) = when (issue.severity) {
                        ValidationSeverity.INFO -> Icons.Filled.CheckCircle to EmeraldMint
                        ValidationSeverity.WARNING -> Icons.Filled.Warning to AmberSignal
                        ValidationSeverity.ERROR -> Icons.Filled.Error to CoralError
                    }
                    Surface(
                        shape = MaterialTheme.shapes.small,
                        color = SlateCard,
                        border = BorderStroke(1.dp, tint.copy(alpha = 0.4f))
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(10.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.Top
                        ) {
                            Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(18.dp))
                            Column {
                                Text(issue.title, style = MaterialTheme.typography.labelLarge, color = tint)
                                Text(
                                    issue.detail,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ProjectItemCard(
    project: GameProject,
    isCurrentlyHosted: Boolean,
    onHost: () -> Unit,
    onOpen: () -> Unit,
    onInspect: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit
) {
    val initials = project.manifest.name
        .split(" ")
        .filter { it.isNotBlank() }
        .take(2)
        .joinToString("") { it.first().uppercase() }
        .ifBlank { "GM" }

    ElevatedCard(
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.elevatedCardColors(containerColor = SlateCard),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("project_card_${project.manifest.id}")
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(
                            Brush.linearGradient(
                                listOf(CyanContainer, SlateBorder)
                            )
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = initials,
                        style = MaterialTheme.typography.titleLarge,
                        color = ElectricCyan,
                        fontWeight = FontWeight.Bold
                    )
                }

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = project.manifest.name,
                        style = MaterialTheme.typography.titleLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${project.fileCount} files • ${(project.totalSizeBytes / 1024).coerceAtLeast(1)} KB" +
                            if (project.manifest.isBundledExample) " • Built-in Example" else "",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                CompatibilityBadge(project.validation.isCompatible)
            }

            if (project.manifest.description.isNotBlank()) {
                Text(
                    text = project.manifest.description,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }

            if (!project.validation.isCompatible) {
                val firstErr = project.validation.issues.firstOrNull { it.severity == ValidationSeverity.ERROR }
                if (firstErr != null) {
                    Surface(
                        shape = MaterialTheme.shapes.small,
                        color = CoralError.copy(alpha = 0.12f)
                    ) {
                        Text(
                            text = "${firstErr.title}: ${firstErr.detail}",
                            style = MaterialTheme.typography.bodyMedium,
                            color = CoralError,
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Button(
                    onClick = onHost,
                    enabled = project.validation.isCompatible,
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(if (isCurrentlyHosted) "Open Host" else "Start Hosting")
                }

                OutlinedButton(
                    onClick = onOpen,
                    enabled = project.validation.hasHtmlEntry,
                    modifier = Modifier.weight(0.85f)
                ) {
                    Text("Open")
                }

                IconButton(onClick = onInspect) {
                    Icon(Icons.Filled.Info, contentDescription = "Project details and validation")
                }
                IconButton(onClick = onRename) {
                    Icon(Icons.Filled.DriveFileRenameOutline, contentDescription = "Rename project")
                }
                IconButton(onClick = onDelete) {
                    Icon(Icons.Filled.Delete, contentDescription = "Delete project", tint = CoralError)
                }
            }
        }
    }
}
