package com.nabil.nexagnet.ui.navigation

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Chat
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.filled.Security
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.nabil.nexagnet.ui.NexAgentViewModel
import com.nabil.nexagnet.ui.components.NexTopBar
import com.nabil.nexagnet.ui.components.glassBar
import com.nabil.nexagnet.ui.components.PendingConfirmationDialog
import com.nabil.nexagnet.ui.screens.AboutScreen
import com.nabil.nexagnet.ui.screens.AgentDashboardScreen
import com.nabil.nexagnet.ui.screens.AiChatScreen
import com.nabil.nexagnet.ui.screens.AutomationHistoryScreen
import com.nabil.nexagnet.ui.screens.GeminiConfigScreen
import com.nabil.nexagnet.ui.screens.GeneralSettingsScreen
import com.nabil.nexagnet.ui.screens.HomeDashboardScreen
import com.nabil.nexagnet.ui.screens.LocalAiSettingsScreen
import com.nabil.nexagnet.ui.screens.MemoryManagerScreen
import com.nabil.nexagnet.ui.screens.PermissionsDashboardScreen
import com.nabil.nexagnet.ui.screens.RunningTasksScreen
import com.nabil.nexagnet.ui.screens.SecurityCenterScreen
import com.nabil.nexagnet.ui.screens.AutoReplyScreen
import com.nabil.nexagnet.ui.screens.MacrosScreen
import com.nabil.nexagnet.ui.screens.SettingsHubScreen
import com.nabil.nexagnet.ui.screens.SetupWizardScreen
import com.nabil.nexagnet.ui.screens.SkillsManagerScreen
import com.nabil.nexagnet.ui.screens.SplashScreen
import com.nabil.nexagnet.ui.screens.VoiceAssistantScreen
import com.nabil.nexagnet.ui.screens.WakeWordSettingsScreen
import com.nabil.nexagnet.ui.theme.CyberCyan
import com.nabil.nexagnet.ui.theme.DeepSpaceSurface
import com.nabil.nexagnet.ui.theme.ObsidianBlack
import com.nabil.nexagnet.ui.theme.TextSecondary

object NexRoute {
    const val SPLASH = "splash"
    const val WIZARD = "setup_wizard"
    const val DASHBOARD = "home_dashboard"
    const val AI_CHAT = "ai_chat"
    const val VOICE_ASSISTANT = "voice_assistant"
    const val WAKE_WORD = "wake_word_settings"
    const val AGENTS = "agent_dashboard"
    const val SKILLS = "skills_manager"
    const val HISTORY = "automation_history"
    const val RUNNING_TASKS = "running_tasks"
    const val GEMINI_CONFIG = "gemini_config"
    const val LOCAL_AI = "local_ai_settings"
    const val PERMISSIONS = "permissions_dashboard"
    const val SECURITY = "security_center"
    const val MEMORY = "memory_manager"
    const val SETTINGS = "settings_hub"
    const val GENERAL = "general_settings"
    const val AUTO_REPLY = "auto_reply"
    const val MACROS = "routines"
    const val ABOUT = "about_nexagent"
}

private data class TopLevelTab(
    val route: String,
    val label: String,
    val icon: ImageVector
)

private val topLevelTabs = listOf(
    TopLevelTab(NexRoute.DASHBOARD, "Home", Icons.Filled.Home),
    TopLevelTab(NexRoute.AI_CHAT, "Chat", Icons.Filled.Chat),
    TopLevelTab(NexRoute.SETTINGS, "Settings", Icons.Filled.Settings)
)

@Composable
fun NexAgentRootNavigation(viewModel: NexAgentViewModel) {
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route ?: NexRoute.SPLASH

    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val emergencyHalted by viewModel.emergencyHalted.collectAsStateWithLifecycle()
    val pendingConfirmation by viewModel.pendingConfirmation.collectAsStateWithLifecycle()

    val showChrome = currentRoute != NexRoute.SPLASH && currentRoute != NexRoute.WIZARD
    val isTopLevel = topLevelTabs.any { it.route == currentRoute }
    // Every screen that is not Home/Chat lives under the Settings tab.
    fun tabSelected(tabRoute: String): Boolean = when (tabRoute) {
        NexRoute.SETTINGS -> showChrome && currentRoute != NexRoute.DASHBOARD && currentRoute != NexRoute.AI_CHAT
        else -> currentRoute == tabRoute
    }

    val screenTitle = when (currentRoute) {
        NexRoute.DASHBOARD -> "NexAgent"
        NexRoute.AI_CHAT -> "Chat"
        NexRoute.SETTINGS -> "Settings"
        NexRoute.VOICE_ASSISTANT -> "Voice"
        NexRoute.WAKE_WORD -> "Wake word"
        NexRoute.AGENTS -> "Agents"
        NexRoute.SKILLS -> "Skills"
        NexRoute.HISTORY -> "History"
        NexRoute.RUNNING_TASKS -> "Running tasks"
        NexRoute.GEMINI_CONFIG -> "Gemini key"
        NexRoute.LOCAL_AI -> "Offline mode"
        NexRoute.PERMISSIONS -> "Permissions"
        NexRoute.SECURITY -> "Security"
        NexRoute.MEMORY -> "Memory"
        NexRoute.GENERAL -> "General"
        NexRoute.AUTO_REPLY -> "Auto reply"
        NexRoute.MACROS -> "Routines"
        NexRoute.ABOUT -> "About"
        else -> "NexAgent"
    }

    pendingConfirmation?.let { pending ->
        PendingConfirmationDialog(
            confirmation = pending,
            onApprove = { viewModel.respondToPendingConfirmation(true) },
            onDeny = { viewModel.respondToPendingConfirmation(false) }
        )
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useNavRail = maxWidth >= 600.dp

        Scaffold(
            containerColor = androidx.compose.ui.graphics.Color.Transparent,
            topBar = {
                if (showChrome) {
                    NexTopBar(
                        title = screenTitle,
                        subtitle = null,
                        canNavigateBack = !isTopLevel,
                        onBack = { navController.popBackStack() },
                        onEmergencyStop = {
                            if (emergencyHalted) viewModel.resetEmergencyStop()
                            else viewModel.triggerEmergencyStop()
                        },
                        emergencyHalted = emergencyHalted,
                        showStop = currentRoute == NexRoute.DASHBOARD || currentRoute == NexRoute.AI_CHAT
                    )
                }
            },
            bottomBar = {
                if (showChrome && !useNavRail) {
                    NavigationBar(
                        containerColor = androidx.compose.ui.graphics.Color.Transparent,
                        tonalElevation = 0.dp,
                        modifier = Modifier.glassBar(edgeOnTop = true)
                    ) {
                        topLevelTabs.forEach { tab ->
                            val selected = tabSelected(tab.route)
                            NavigationBarItem(
                                selected = selected,
                                onClick = {
                                    if (!selected || currentRoute != tab.route) {
                                        navController.navigate(tab.route) {
                                            popUpTo(NexRoute.DASHBOARD)
                                            launchSingleTop = true
                                        }
                                    }
                                },
                                icon = { Icon(tab.icon, contentDescription = tab.label) },
                                label = { Text(tab.label) },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = CyberCyan,
                                    selectedTextColor = CyberCyan,
                                    unselectedIconColor = TextSecondary,
                                    unselectedTextColor = TextSecondary,
                                    indicatorColor = CyberCyan.copy(alpha = 0.18f)
                                )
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
                if (showChrome && useNavRail) {
                    NavigationRail(containerColor = androidx.compose.ui.graphics.Color.Transparent) {
                        topLevelTabs.forEach { tab ->
                            val selected = tabSelected(tab.route)
                            NavigationRailItem(
                                selected = selected,
                                onClick = {
                                    if (!selected || currentRoute != tab.route) {
                                        navController.navigate(tab.route) {
                                            popUpTo(NexRoute.DASHBOARD)
                                            launchSingleTop = true
                                        }
                                    }
                                },
                                icon = { Icon(tab.icon, contentDescription = tab.label) },
                                label = { Text(tab.label) }
                            )
                        }
                    }
                }

                Box(modifier = Modifier.weight(1f)) {
                    NavHost(
                        navController = navController,
                        startDestination = NexRoute.SPLASH
                    ) {
                        composable(NexRoute.SPLASH) {
                            SplashScreen(
                                setupCompleted = settings.setupCompleted,
                                onNavigateNext = { goToWizard ->
                                    val target = if (goToWizard) NexRoute.WIZARD else NexRoute.DASHBOARD
                                    navController.navigate(target) {
                                        popUpTo(NexRoute.SPLASH) { inclusive = true }
                                    }
                                }
                            )
                        }
                        composable(NexRoute.WIZARD) {
                            SetupWizardScreen(
                                viewModel = viewModel,
                                onFinishWizard = {
                                    navController.navigate(NexRoute.DASHBOARD) {
                                        popUpTo(NexRoute.WIZARD) { inclusive = true }
                                    }
                                }
                            )
                        }
                        composable(NexRoute.DASHBOARD) {
                            HomeDashboardScreen(
                                viewModel = viewModel,
                                onNavigate = { route -> navController.navigate(route) }
                            )
                        }
                        composable(NexRoute.AI_CHAT) { AiChatScreen(viewModel) }
                        composable(NexRoute.VOICE_ASSISTANT) { VoiceAssistantScreen(viewModel) }
                        composable(NexRoute.AUTO_REPLY) { AutoReplyScreen(viewModel) }
                        composable(NexRoute.MACROS) { MacrosScreen(viewModel) }
                        composable(NexRoute.WAKE_WORD) { WakeWordSettingsScreen(viewModel) }
                        composable(NexRoute.AGENTS) { AgentDashboardScreen(viewModel) }
                        composable(NexRoute.SKILLS) { SkillsManagerScreen(viewModel) }
                        composable(NexRoute.HISTORY) { AutomationHistoryScreen(viewModel) }
                        composable(NexRoute.RUNNING_TASKS) { RunningTasksScreen(viewModel) }
                        composable(NexRoute.GEMINI_CONFIG) { GeminiConfigScreen(viewModel) }
                        composable(NexRoute.LOCAL_AI) { LocalAiSettingsScreen(viewModel) }
                        composable(NexRoute.PERMISSIONS) { PermissionsDashboardScreen(viewModel) }
                        composable(NexRoute.SECURITY) { SecurityCenterScreen(viewModel) }
                        composable(NexRoute.MEMORY) { MemoryManagerScreen(viewModel) }
                        composable(NexRoute.SETTINGS) {
                            SettingsHubScreen(viewModel = viewModel, onNavigate = { route -> navController.navigate(route) })
                        }
                        composable(NexRoute.GENERAL) {
                            GeneralSettingsScreen(
                                viewModel = viewModel,
                                onLaunchSetupWizard = {
                                    navController.navigate(NexRoute.WIZARD)
                                }
                            )
                        }
                        composable(NexRoute.ABOUT) { AboutScreen() }
                    }
                }
            }
        }
    }
}
