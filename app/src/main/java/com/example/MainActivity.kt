package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.automirrored.outlined.Chat
import androidx.compose.material.icons.filled.AccountTree
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.DeveloperBoard
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Hub
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.outlined.AccountTree
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.DeveloperBoard
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Hub
import androidx.compose.material.icons.outlined.Menu
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.NavigationDrawerItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.core.configureAppCheck
import com.example.ui.screens.AgentsScreen
import com.example.ui.screens.ChatWorkspaceScreen
import com.example.ui.screens.HardwareProfilerScreen
import com.example.ui.screens.HomeDashboardScreen
import com.example.ui.screens.ModelHubScreen
import com.example.ui.screens.ServerBridgeScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.StudioScreen
import com.example.ui.theme.MindSparqTheme
import com.example.viewmodel.AgentServerViewModel
import com.example.viewmodel.MindSparqViewModel
import com.example.viewmodel.ModelHubViewModel
import kotlinx.coroutines.launch

enum class MindSparqDestination(
    val route: String,
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val showInCompactBar: Boolean,
) {
    HOME("home", "Home", Icons.Filled.Home, Icons.Outlined.Home, true),
    CHAT("chat", "Chat", Icons.AutoMirrored.Filled.Chat, Icons.AutoMirrored.Outlined.Chat, true),
    MODELS("models", "Models", Icons.Filled.Hub, Icons.Outlined.Hub, true),
    HARDWARE("hardware", "Hardware", Icons.Filled.DeveloperBoard, Icons.Outlined.DeveloperBoard, false),
    STUDIO("studio", "Studio", Icons.Filled.AutoAwesome, Icons.Outlined.AutoAwesome, false),
    AGENTS("agents", "Agents", Icons.Filled.AccountTree, Icons.Outlined.AccountTree, true),
    SERVER("server", "Server", Icons.Filled.Dns, Icons.Outlined.Dns, true),
    SETTINGS("settings", "Settings", Icons.Filled.Settings, Icons.Outlined.Settings, false),
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // STEP 1: Configure Firebase App Check with launch intent before any UI or ViewModel creation.
        configureAppCheck(this, intent)

        enableEdgeToEdge()
        setContent {
            MindSparqAppShell()
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun MindSparqAppShell(
    mainViewModel: MindSparqViewModel = viewModel(),
    modelHubViewModel: ModelHubViewModel = viewModel(),
    agentServerViewModel: AgentServerViewModel = viewModel(),
) {
    val settings by mainViewModel.settings.collectAsStateWithLifecycle()
    val hardware by mainViewModel.hardwareProfile.collectAsStateWithLifecycle()
    val serverSnapshot by mainViewModel.serverSnapshot.collectAsStateWithLifecycle()

    var currentDest by rememberSaveable { mutableStateOf(MindSparqDestination.HOME) }
    var preferredModelHubTab by rememberSaveable { mutableIntStateOf(0) }
    val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    val isImeVisible = WindowInsets.isImeVisible

    BackHandler(enabled = currentDest != MindSparqDestination.HOME) {
        currentDest = MindSparqDestination.HOME
    }

    MindSparqTheme(themeMode = settings.themeMode) {
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val useNavigationRail = maxWidth >= 680.dp

            val contentBody: @Composable (Modifier) -> Unit = { modifier ->
                Box(modifier = modifier.fillMaxSize()) {
                    when (currentDest) {
                        MindSparqDestination.HOME -> HomeDashboardScreen(
                            viewModel = mainViewModel,
                            onNavigateToChat = { currentDest = MindSparqDestination.CHAT },
                            onNavigateToModels = {
                                preferredModelHubTab = 0
                                currentDest = MindSparqDestination.MODELS
                            },
                            onNavigateToDeviceModels = {
                                preferredModelHubTab = 0
                                currentDest = MindSparqDestination.MODELS
                            },
                            onNavigateToHardware = { currentDest = MindSparqDestination.HARDWARE },
                            onNavigateToAgents = { currentDest = MindSparqDestination.AGENTS },
                            onNavigateToServer = { currentDest = MindSparqDestination.SERVER },
                            onNavigateToStudio = { currentDest = MindSparqDestination.STUDIO },
                            onOpenConversation = { id ->
                                mainViewModel.selectConversation(id)
                                currentDest = MindSparqDestination.CHAT
                            }
                        )
                        MindSparqDestination.CHAT -> ChatWorkspaceScreen(viewModel = mainViewModel)
                        MindSparqDestination.MODELS -> ModelHubScreen(
                            viewModel = modelHubViewModel,
                            resourceProfile = settings.resourceProfile,
                            initialTab = preferredModelHubTab,
                            onUseModelInChat = { providerId, modelId ->
                                mainViewModel.selectProviderAndModel(providerId, modelId)
                                currentDest = MindSparqDestination.CHAT
                            }
                        )
                        MindSparqDestination.HARDWARE -> HardwareProfilerScreen(
                            mainViewModel = mainViewModel,
                            agentServerViewModel = agentServerViewModel,
                            onOpenGgufManager = {
                                preferredModelHubTab = 0
                                currentDest = MindSparqDestination.MODELS
                            }
                        )
                        MindSparqDestination.STUDIO -> StudioScreen(viewModel = mainViewModel)
                        MindSparqDestination.AGENTS -> AgentsScreen(viewModel = agentServerViewModel)
                        MindSparqDestination.SERVER -> ServerBridgeScreen(
                            viewModel = agentServerViewModel,
                            settings = settings,
                            hardware = hardware,
                        )
                        MindSparqDestination.SETTINGS -> SettingsScreen(
                            mainViewModel = mainViewModel,
                            agentServerViewModel = agentServerViewModel,
                        )
                    }
                }
            }

            if (useNavigationRail) {
                Row(modifier = Modifier.fillMaxSize()) {
                    NavigationRail(
                        containerColor = MaterialTheme.colorScheme.surface,
                    ) {
                        Spacer(modifier = Modifier.height(12.dp))
                        MindSparqDestination.entries.forEach { dest ->
                            val selected = currentDest == dest
                            NavigationRailItem(
                                selected = selected,
                                onClick = { currentDest = dest },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                        contentDescription = dest.label,
                                    )
                                },
                                label = { Text(dest.label) },
                                modifier = Modifier.testTag("rail_${dest.route}"),
                            )
                        }
                    }
                    Scaffold(
                        modifier = Modifier.weight(1f),
                        contentWindowInsets = WindowInsets.systemBars,
                        topBar = {
                            TopAppBar(
                                title = {
                                    Text(
                                        text = if (currentDest == MindSparqDestination.HOME) "MindSparQ AI" else currentDest.label,
                                        style = MaterialTheme.typography.titleLarge,
                                    )
                                },
                                colors = TopAppBarDefaults.topAppBarColors(
                                    containerColor = MaterialTheme.colorScheme.background,
                                ),
                            )
                        }
                    ) { innerPadding ->
                        contentBody(
                            Modifier
                                .padding(innerPadding)
                                .consumeWindowInsets(innerPadding)
                                .imePadding()
                        )
                    }
                }
            } else {
                ModalNavigationDrawer(
                    drawerState = drawerState,
                    drawerContent = {
                        ModalDrawerSheet(
                            drawerContainerColor = MaterialTheme.colorScheme.surface,
                            modifier = Modifier.width(288.dp),
                        ) {
                            Column(modifier = Modifier.padding(20.dp)) {
                                Text(
                                    text = "MindSparQ AI",
                                    style = MaterialTheme.typography.headlineSmall,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                                Text(
                                    text = if (serverSnapshot.isRunning) {
                                        "Local Server Online :${serverSnapshot.port}"
                                    } else {
                                        "Universal AI · Colibri Engine"
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            HorizontalDivider()
                            Spacer(modifier = Modifier.height(8.dp))
                            MindSparqDestination.entries.forEach { dest ->
                                val selected = currentDest == dest
                                NavigationDrawerItem(
                                    label = { Text(dest.label) },
                                    selected = selected,
                                    onClick = {
                                        currentDest = dest
                                        scope.launch { drawerState.close() }
                                    },
                                    icon = {
                                        Icon(
                                            imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                            contentDescription = dest.label,
                                        )
                                    },
                                    modifier = Modifier
                                        .padding(NavigationDrawerItemDefaults.ItemPadding)
                                        .testTag("drawer_${dest.route}"),
                                )
                            }
                        }
                    }
                ) {
                    Scaffold(
                        modifier = Modifier.fillMaxSize(),
                        contentWindowInsets = WindowInsets.systemBars,
                        topBar = {
                            TopAppBar(
                                title = {
                                    Text(
                                        text = if (currentDest == MindSparqDestination.HOME) "MindSparQ AI" else currentDest.label,
                                        style = MaterialTheme.typography.titleLarge,
                                    )
                                },
                                navigationIcon = {
                                    IconButton(
                                        onClick = { scope.launch { drawerState.open() } },
                                        modifier = Modifier.testTag("nav_drawer_btn"),
                                    ) {
                                        Icon(Icons.Outlined.Menu, contentDescription = "Open navigation menu")
                                    }
                                },
                                actions = {
                                    IconButton(
                                        onClick = { currentDest = MindSparqDestination.HARDWARE },
                                        modifier = Modifier.testTag("topbar_hardware_btn"),
                                    ) {
                                        Icon(
                                            imageVector = if (currentDest == MindSparqDestination.HARDWARE) Icons.Filled.DeveloperBoard else Icons.Outlined.DeveloperBoard,
                                            contentDescription = "Hardware Profiler",
                                            tint = if (currentDest == MindSparqDestination.HARDWARE) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                        )
                                    }
                                    IconButton(
                                        onClick = { currentDest = MindSparqDestination.STUDIO },
                                        modifier = Modifier.testTag("topbar_studio_btn"),
                                    ) {
                                        Icon(
                                            imageVector = if (currentDest == MindSparqDestination.STUDIO) Icons.Filled.AutoAwesome else Icons.Outlined.AutoAwesome,
                                            contentDescription = "Multimodal Studio",
                                            tint = if (currentDest == MindSparqDestination.STUDIO) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                        )
                                    }
                                    IconButton(
                                        onClick = { currentDest = MindSparqDestination.SETTINGS },
                                        modifier = Modifier.testTag("topbar_settings_btn"),
                                    ) {
                                        Icon(
                                            imageVector = if (currentDest == MindSparqDestination.SETTINGS) Icons.Filled.Settings else Icons.Outlined.Settings,
                                            contentDescription = "Settings and Benchmarks",
                                            tint = if (currentDest == MindSparqDestination.SETTINGS) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                        )
                                    }
                                },
                                colors = TopAppBarDefaults.topAppBarColors(
                                    containerColor = MaterialTheme.colorScheme.background,
                                ),
                            )
                        },
                        bottomBar = {
                            // Hide bottom navigation bar cleanly while the soft keyboard is active
                            // so the full viewport above the keyboard belongs to the active input & content.
                            if (!isImeVisible) {
                                NavigationBar(
                                    containerColor = MaterialTheme.colorScheme.surface,
                                ) {
                                    MindSparqDestination.entries
                                        .filter { it.showInCompactBar }
                                        .forEach { dest ->
                                            val selected = currentDest == dest
                                            NavigationBarItem(
                                                selected = selected,
                                                onClick = { currentDest = dest },
                                                icon = {
                                                    Icon(
                                                        imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                                        contentDescription = dest.label,
                                                    )
                                                },
                                                label = { Text(dest.label) },
                                                modifier = Modifier.testTag("nav_${dest.route}"),
                                            )
                                        }
                                }
                            }
                        }
                    ) { innerPadding ->
                        contentBody(
                            Modifier
                                .padding(innerPadding)
                                .consumeWindowInsets(innerPadding)
                                .imePadding()
                        )
                    }
                }
            }
        }
    }
}
