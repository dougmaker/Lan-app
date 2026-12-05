package com.example

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FolderSpecial
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Hub
import androidx.compose.material.icons.outlined.FolderSpecial
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Hub
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.windowsizeclass.ExperimentalMaterial3WindowSizeClassApi
import androidx.compose.material3.windowsizeclass.WindowWidthSizeClass
import androidx.compose.material3.windowsizeclass.calculateWindowSizeClass
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import com.example.project.GameProject
import com.example.ui.components.BridgeDocsBottomSheet
import com.example.ui.components.TrustExecutionDialog
import com.example.ui.navigation.GameArenaRoute
import com.example.ui.navigation.HomeRoute
import com.example.ui.navigation.NetworkingRoute
import com.example.ui.navigation.ProjectsRoute
import com.example.ui.screens.GameArenaScreen
import com.example.ui.screens.HomeScreen
import com.example.ui.screens.NetworkingScreen
import com.example.ui.screens.ProjectsScreen
import com.example.ui.theme.LanDiscoveredTheme
import com.example.ui.viewmodel.LanDiscoveredViewModel
import com.example.webview.GameSessionConfig
import com.example.webview.SessionMode

class MainActivity : ComponentActivity() {
    @OptIn(ExperimentalMaterial3WindowSizeClassApi::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val windowSizeClass = calculateWindowSizeClass(this)
            LanDiscoveredTheme(darkTheme = true) {
                LanDiscoveredRoot(widthSizeClass = windowSizeClass.widthSizeClass)
            }
        }
    }
}

private data class TopNavItem(
    val label: String,
    val route: Any,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String
)

@Composable
fun LanDiscoveredRoot(
    widthSizeClass: WindowWidthSizeClass,
    vm: LanDiscoveredViewModel = viewModel()
) {
    val context = LocalContext.current
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentDestination = backStackEntry?.destination

    val projects by vm.projects.collectAsStateWithLifecycle()
    val hostStatus by vm.hostStatus.collectAsStateWithLifecycle()
    val networkSummary by vm.networkSummary.collectAsStateWithLifecycle()
    val registrationState by vm.gameRegistrationState.collectAsStateWithLifecycle()
    val discoveryState by vm.discoveryState.collectAsStateWithLifecycle()
    val discoveredLobbies by vm.discoveredLobbies.collectAsStateWithLifecycle()
    val diagHostState by vm.diagHostState.collectAsStateWithLifecycle()
    val diagReport by vm.diagReport.collectAsStateWithLifecycle()
    val selectedProjectId by vm.selectedProjectId.collectAsStateWithLifecycle()
    val uiBanner by vm.uiBannerMessage.collectAsStateWithLifecycle()
    val pendingTrust by vm.pendingTrustProject.collectAsStateWithLifecycle()

    var showDocsSheet by remember { mutableStateOf(false) }
    var pendingHostAfterNotifPerm by remember { mutableStateOf<GameProject?>(null) }
    val snackbarHostState = remember { SnackbarHostState() }

    val notifPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { _ ->
        pendingHostAfterNotifPerm?.let { proj ->
            pendingHostAfterNotifPerm = null
            vm.requestStartHosting(proj)
        }
    }

    fun startHostingWithPermissionCheck(project: GameProject) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                pendingHostAfterNotifPerm = project
                notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                return
            }
        }
        vm.requestStartHosting(project)
    }

    fun openArena(session: GameSessionConfig) {
        navController.navigate(
            GameArenaRoute(
                projectId = session.projectId,
                projectName = session.projectName,
                mode = session.mode.wireName,
                hostAddress = session.hostAddress,
                port = session.port,
                protocol = session.protocol,
                loadUrl = session.loadUrl
            )
        )
    }

    LaunchedEffect(uiBanner) {
        val msg = uiBanner ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
        vm.clearBanner()
    }

    val isArenaActive = currentDestination?.hasRoute<GameArenaRoute>() == true
    val useNavRail = widthSizeClass != WindowWidthSizeClass.Compact && !isArenaActive

    val navItems = listOf(
        TopNavItem("Home", HomeRoute, Icons.Filled.Home, Icons.Outlined.Home, "nav_home"),
        TopNavItem("Projects", ProjectsRoute, Icons.Filled.FolderSpecial, Icons.Outlined.FolderSpecial, "nav_projects"),
        TopNavItem("Multiplayer", NetworkingRoute, Icons.Filled.Hub, Icons.Outlined.Hub, "nav_network")
    )

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = if (isArenaActive) WindowInsets(0, 0, 0, 0) else WindowInsets.navigationBars,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        bottomBar = {
            if (!isArenaActive && !useNavRail) {
                NavigationBar(
                    containerColor = MaterialTheme.colorScheme.surface,
                    windowInsets = WindowInsets.navigationBars
                ) {
                    navItems.forEach { item ->
                        val selected = when (item.route) {
                            HomeRoute -> currentDestination?.hasRoute<HomeRoute>() == true
                            ProjectsRoute -> currentDestination?.hasRoute<ProjectsRoute>() == true
                            NetworkingRoute -> currentDestination?.hasRoute<NetworkingRoute>() == true
                            else -> false
                        }
                        NavigationBarItem(
                            selected = selected,
                            onClick = {
                                navController.navigate(item.route) {
                                    popUpTo<HomeRoute> { saveState = true }
                                    launchSingleTop = true
                                    restoreState = true
                                }
                            },
                            icon = {
                                Icon(
                                    imageVector = if (selected) item.selectedIcon else item.unselectedIcon,
                                    contentDescription = item.label
                                )
                            },
                            label = { Text(item.label) },
                            modifier = Modifier.testTag(item.testTag)
                        )
                    }
                }
            }
        }
    ) { innerPadding ->
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            if (useNavRail) {
                NavigationRail(containerColor = MaterialTheme.colorScheme.surface) {
                    navItems.forEach { item ->
                        val selected = when (item.route) {
                            HomeRoute -> currentDestination?.hasRoute<HomeRoute>() == true
                            ProjectsRoute -> currentDestination?.hasRoute<ProjectsRoute>() == true
                            NetworkingRoute -> currentDestination?.hasRoute<NetworkingRoute>() == true
                            else -> false
                        }
                        NavigationRailItem(
                            selected = selected,
                            onClick = {
                                navController.navigate(item.route) {
                                    popUpTo<HomeRoute> { saveState = true }
                                    launchSingleTop = true
                                    restoreState = true
                                }
                            },
                            icon = {
                                Icon(
                                    imageVector = if (selected) item.selectedIcon else item.unselectedIcon,
                                    contentDescription = item.label
                                )
                            },
                            label = { Text(item.label) },
                            modifier = Modifier.testTag(item.testTag)
                        )
                    }
                }
            }

            Box(modifier = Modifier.weight(1f).fillMaxSize()) {
                NavHost(
                    navController = navController,
                    startDestination = HomeRoute
                ) {
                    composable<HomeRoute> {
                        HomeScreen(
                            projects = projects,
                            hostStatus = hostStatus,
                            networkSummary = networkSummary,
                            registrationState = registrationState,
                            discoveredLobbies = discoveredLobbies,
                            onOpenProjects = {
                                navController.navigate(ProjectsRoute) {
                                    popUpTo<HomeRoute> { saveState = true }
                                    launchSingleTop = true
                                    restoreState = true
                                }
                            },
                            onOpenNetworking = {
                                navController.navigate(NetworkingRoute) {
                                    popUpTo<HomeRoute> { saveState = true }
                                    launchSingleTop = true
                                    restoreState = true
                                }
                            },
                            onRefreshNetwork = { vm.refreshNetworkInfo() },
                            onQuickHostSample = { proj -> startHostingWithPermissionCheck(proj) },
                            onOpenHostedArena = { proj -> vm.buildHostArenaSession(proj)?.let(::openArena) },
                            onStopHosting = { vm.stopHosting() },
                            onOpenDocs = { showDocsSheet = true }
                        )
                    }

                    composable<ProjectsRoute> {
                        ProjectsScreen(
                            projects = projects,
                            hostStatus = hostStatus,
                            onCreateFromFiles = { name, htmlUri, serverUri, extra ->
                                vm.createProjectFromIndividualFiles(name, htmlUri, serverUri, extra)
                            },
                            onImportZip = { zipUri, override ->
                                vm.importZipProject(zipUri, override)
                            },
                            onAttachHtml = { id, uri -> vm.attachHtmlToProject(id, uri) },
                            onAttachServerJs = { id, uri -> vm.attachServerJsToProject(id, uri) },
                            onRenameProject = { id, name -> vm.renameProject(id, name) },
                            onDeleteProject = { id -> vm.deleteProject(id) },
                            onHostProject = { proj ->
                                if (hostStatus.isRunning && hostStatus.projectId == proj.manifest.id) {
                                    vm.buildHostArenaSession(proj)?.let(::openArena)
                                } else {
                                    startHostingWithPermissionCheck(proj)
                                }
                            },
                            onOpenOfflinePreview = { proj ->
                                openArena(vm.buildOfflinePreviewSession(proj))
                            },
                            onRestoreSample = { vm.restoreExampleProject() }
                        )
                    }

                    composable<NetworkingRoute> {
                        NetworkingScreen(
                            projects = projects,
                            selectedProjectId = selectedProjectId,
                            hostStatus = hostStatus,
                            networkSummary = networkSummary,
                            registrationState = registrationState,
                            discoveryState = discoveryState,
                            discoveredLobbies = discoveredLobbies,
                            diagHostState = diagHostState,
                            diagReport = diagReport,
                            onSelectProject = { vm.selectProject(it) },
                            onStartHosting = { proj -> startHostingWithPermissionCheck(proj) },
                            onStopHosting = { vm.stopHosting() },
                            onOpenHostedArena = { proj -> vm.buildHostArenaSession(proj)?.let(::openArena) },
                            onDiscoverLobbies = { vm.startDiscovery() },
                            onStopDiscovery = { vm.stopDiscovery() },
                            onJoinLobby = { lobby ->
                                vm.joinDiscoveredLobby(lobby)
                                    .onSuccess(::openArena)
                            },
                            onToggleDiagHost = { vm.toggleDiagnosticHostLobby() },
                            onProbeLobby = { lobby -> vm.runDiagnosticProbe(lobby) },
                            onRunLocalSelfProbe = { vm.runLocalSelfDiagnosticProbe() }
                        )
                    }

                    composable<GameArenaRoute> { entry ->
                        val route = entry.toRoute<GameArenaRoute>()
                        val mode = SessionMode.entries.firstOrNull { it.wireName == route.mode } ?: SessionMode.OFFLINE
                        val session = GameSessionConfig(
                            mode = mode,
                            projectId = route.projectId,
                            projectName = route.projectName,
                            entryHtmlPath = null,
                            hostAddress = route.hostAddress,
                            port = route.port,
                            protocol = route.protocol,
                            loadUrl = route.loadUrl
                        )
                        GameArenaScreen(
                            session = session,
                            hostStatus = hostStatus,
                            onBack = { navController.popBackStack() },
                            onStopHosting = { vm.stopHosting() }
                        )
                    }
                }
            }
        }
    }

    pendingTrust?.let { proj ->
        TrustExecutionDialog(
            project = proj,
            onConfirm = { vm.confirmTrustAndHost() },
            onDismiss = { vm.dismissTrustDialog() }
        )
    }

    if (showDocsSheet) {
        BridgeDocsBottomSheet(onDismiss = { showDocsSheet = false })
    }
}
