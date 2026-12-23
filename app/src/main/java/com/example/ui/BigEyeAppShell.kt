package com.example.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.SwapVert
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.Visibility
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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import com.example.R
import com.example.ui.navigation.AppDetailRoute
import com.example.ui.navigation.AppsRoute
import com.example.ui.navigation.CaptureRoute
import com.example.ui.navigation.FlowDetailRoute
import com.example.ui.navigation.OverviewRoute
import com.example.ui.navigation.RulesRoute
import com.example.ui.navigation.SettingsRoute
import com.example.ui.navigation.SetupRoute
import com.example.ui.screens.AppDetailScreen
import com.example.ui.screens.AppsScreen
import com.example.ui.screens.BreakpointInterceptSheet
import com.example.ui.screens.CaptureScreen
import com.example.ui.screens.FlowDetailScreen
import com.example.ui.screens.OverviewScreen
import com.example.ui.screens.RulesAndSetupScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.SetupScreen
import com.example.ui.viewmodel.BigEyeViewModel

private data class TopLevelDestination(
    val route: Any,
    @StringRes val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String,
)

private val TOP_LEVEL_DESTINATIONS = listOf(
    TopLevelDestination(OverviewRoute, R.string.nav_overview, Icons.Filled.Visibility, Icons.Outlined.Visibility, "nav_overview"),
    TopLevelDestination(AppsRoute, R.string.nav_apps, Icons.Filled.Apps, Icons.Outlined.Apps, "nav_apps"),
    TopLevelDestination(CaptureRoute, R.string.nav_capture, Icons.Filled.SwapVert, Icons.Outlined.SwapVert, "nav_capture"),
    TopLevelDestination(RulesRoute, R.string.nav_rules, Icons.Filled.Tune, Icons.Outlined.Tune, "nav_rules"),
)

@Composable
fun BigEyeAppShell(viewModel: BigEyeViewModel) {
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentDest = backStackEntry?.destination
    val snackbarHostState = remember { SnackbarHostState() }

    val statusBanner by viewModel.statusBanner.collectAsStateWithLifecycle()
    val activeBreakpoint by viewModel.activeBreakpoint.collectAsStateWithLifecycle()

    LaunchedEffect(statusBanner) {
        val msg = statusBanner
        if (!msg.isNullOrBlank()) {
            snackbarHostState.showSnackbar(msg)
            viewModel.clearBanner()
        }
    }

    val isTopLevel = currentDest == null ||
        currentDest.hasRoute<OverviewRoute>() ||
        currentDest.hasRoute<AppsRoute>() ||
        currentDest.hasRoute<CaptureRoute>() ||
        currentDest.hasRoute<RulesRoute>()

    fun navigateTopLevel(destRoute: Any) {
        navController.navigate(destRoute) {
            popUpTo(navController.graph.findStartDestination().id) {
                saveState = true
            }
            launchSingleTop = true
            restoreState = true
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useRail = maxWidth >= 600.dp

        Scaffold(
            contentWindowInsets = WindowInsets.safeDrawing,
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
            bottomBar = {
                if (!useRail && isTopLevel) {
                    NavigationBar {
                        TOP_LEVEL_DESTINATIONS.forEach { dest ->
                            val selected = currentDest?.hasRoute(dest.route::class) == true
                            NavigationBarItem(
                                selected = selected,
                                onClick = { navigateTopLevel(dest.route) },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                        contentDescription = stringResource(dest.labelRes),
                                    )
                                },
                                label = { Text(stringResource(dest.labelRes)) },
                                modifier = Modifier.testTag(dest.testTag),
                            )
                        }
                    }
                }
            },
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
            ) {
                if (useRail && isTopLevel) {
                    NavigationRail(
                        containerColor = MaterialTheme.colorScheme.surfaceContainer,
                    ) {
                        TOP_LEVEL_DESTINATIONS.forEach { dest ->
                            val selected = currentDest?.hasRoute(dest.route::class) == true
                            NavigationRailItem(
                                selected = selected,
                                onClick = { navigateTopLevel(dest.route) },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                        contentDescription = stringResource(dest.labelRes),
                                    )
                                },
                                label = { Text(stringResource(dest.labelRes)) },
                                modifier = Modifier.testTag(dest.testTag),
                            )
                        }
                    }
                }

                Box(modifier = Modifier.fillMaxSize()) {
                    NavHost(
                        navController = navController,
                        startDestination = OverviewRoute,
                    ) {
                        composable<OverviewRoute> {
                            OverviewScreen(
                                viewModel = viewModel,
                                onOpenAppDetail = { uid -> navController.navigate(AppDetailRoute(uid)) },
                                onOpenSettings = { navController.navigate(SettingsRoute) },
                                onOpenSetup = { navController.navigate(SetupRoute) },
                                onOpenCapture = { navigateTopLevel(CaptureRoute) },
                                onOpenRules = { navigateTopLevel(RulesRoute) },
                            )
                        }
                        composable<AppsRoute> {
                            AppsScreen(
                                viewModel = viewModel,
                                onOpenAppDetail = { uid -> navController.navigate(AppDetailRoute(uid)) },
                            )
                        }
                        composable<AppDetailRoute> { entry ->
                            val route = entry.toRoute<AppDetailRoute>()
                            AppDetailScreen(
                                uid = route.uid,
                                viewModel = viewModel,
                                onBack = { navController.popBackStack() },
                                onOpenFlow = { flowId -> navController.navigate(FlowDetailRoute(flowId)) },
                            )
                        }
                        composable<CaptureRoute> {
                            CaptureScreen(
                                viewModel = viewModel,
                                onOpenFlow = { flowId -> navController.navigate(FlowDetailRoute(flowId)) },
                                onOpenSetup = { navController.navigate(SetupRoute) },
                            )
                        }
                        composable<FlowDetailRoute> { entry ->
                            val route = entry.toRoute<FlowDetailRoute>()
                            FlowDetailScreen(
                                flowId = route.flowId,
                                viewModel = viewModel,
                                onBack = { navController.popBackStack() },
                            )
                        }
                        composable<RulesRoute> {
                            RulesAndSetupScreen(
                                viewModel = viewModel,
                                onOpenSetup = { navController.navigate(SetupRoute) },
                            )
                        }
                        composable<SetupRoute> {
                            SetupScreen(
                                viewModel = viewModel,
                                onBack = { navController.popBackStack() },
                            )
                        }
                        composable<SettingsRoute> {
                            SettingsScreen(
                                viewModel = viewModel,
                                onBack = { navController.popBackStack() },
                                onOpenSetup = { navController.navigate(SetupRoute) },
                            )
                        }
                    }
                }
            }
        }
    }

    activeBreakpoint?.let { bp ->
        BreakpointInterceptSheet(
            breakpoint = bp,
            onContinue = { method, path, statusCode, headersJson, body ->
                viewModel.resolveBreakpoint(
                    interceptId = bp.interceptId,
                    drop = false,
                    method = method,
                    path = path,
                    statusCode = statusCode,
                    headersJson = headersJson,
                    body = body,
                )
            },
            onDrop = {
                viewModel.resolveBreakpoint(
                    interceptId = bp.interceptId,
                    drop = true,
                    method = bp.method,
                    path = bp.path,
                    statusCode = bp.statusCode,
                    headersJson = bp.headersJson,
                    body = bp.body,
                )
            },
        )
    }
}
