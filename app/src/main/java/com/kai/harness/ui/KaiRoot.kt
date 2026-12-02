package com.kai.harness.ui

import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Forum
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.TaskAlt
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.kai.harness.i18n.Lang
import com.kai.harness.i18n.LocalLang

private data class Tab(val route: String, val labelKey: String, val icon: ImageVector)

private val tabs = listOf(
    Tab("chat", "tab.chat", Icons.Filled.Forum),
    Tab("automations", "tab.automations", Icons.Filled.TaskAlt),
    Tab("autoreply", "tab.autoreply", Icons.Filled.AutoAwesome),
    Tab("settings", "tab.settings", Icons.Filled.Settings)
)

@Composable
fun KaiRoot(viewModel: HarnessViewModel = viewModel()) {
    val context = LocalContext.current
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val lang = Lang.get(settings.language)

    // Coming back from the system notification-access screen must refresh the
    // state here, and the first grant turns auto-reply on so nothing is ignored.
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        PermissionStatus.refresh(context)
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                PermissionStatus.refresh(context)
                if (PermissionStatus.state.value.notificationAccess) viewModel.primeAutoReply()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    CompositionLocalProvider(LocalLang provides lang) {
        if (!settings.onboarded) {
            PermissionsScreen(
                isOnboarding = true,
                onDone = {
                    viewModel.setOnboarded(true)
                    viewModel.setKillSwitch(false)
                    runCatching { com.kai.harness.service.HarnessForegroundService.start(context) }
                }
            )
            return@CompositionLocalProvider
        }

        val navController = rememberNavController()
        val backStack by navController.currentBackStackEntryAsState()
        val currentRoute = backStack?.destination?.route

        Scaffold(
            bottomBar = {
                NavigationBar {
                    tabs.forEach { tab ->
                        NavigationBarItem(
                            selected = currentRoute == tab.route,
                            onClick = {
                                if (currentRoute != tab.route) {
                                    navController.navigate(tab.route) {
                                        popUpTo("chat") { saveState = true }
                                        launchSingleTop = true
                                        restoreState = true
                                    }
                                }
                            },
                            icon = { Icon(tab.icon, contentDescription = lang[tab.labelKey]) },
                            label = { Text(lang[tab.labelKey]) }
                        )
                    }
                }
            }
        ) { padding ->
            NavHost(
                navController = navController,
                startDestination = "chat",
                modifier = Modifier.padding(padding)
            ) {
                composable("chat") {
                    ChatScreen(
                        viewModel = viewModel,
                        onOpenPermissions = { navController.navigate("permissions") }
                    )
                }
                composable("automations") { AutomationsScreen(viewModel) }
                composable("autoreply") { AutoReplyScreen(viewModel) }
                composable("settings") {
                    SettingsScreen(
                        viewModel = viewModel,
                        onOpenLogs = { navController.navigate("logs") },
                        onOpenPermissions = { navController.navigate("permissions") }
                    )
                }
                composable("logs") { LogsScreen(viewModel) }
                composable("permissions") {
                    PermissionsScreen(isOnboarding = false, onDone = { navController.popBackStack() })
                }
            }
        }
    }
}
