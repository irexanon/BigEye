package com.example.ui

import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Http
import androidx.compose.material.icons.filled.SpaceDashboard
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Http
import androidx.compose.material.icons.outlined.SpaceDashboard
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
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
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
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
import com.example.root.RootStatus
import com.example.ui.common.InlineEmptyMessage
import com.example.ui.navigation.ActivityRoute
import com.example.ui.navigation.AppDetailRoute
import com.example.ui.navigation.AppsRoute
import com.example.ui.navigation.FlowDetailRoute
import com.example.ui.navigation.InspectorRoute
import com.example.ui.navigation.OverviewRoute
import com.example.ui.navigation.RulesRoute
import com.example.ui.navigation.SettingsRoute
import com.example.ui.navigation.SetupRoute
import com.example.ui.screens.ActivityScreen
import com.example.ui.screens.AppDetailScreen
import com.example.ui.screens.AppsScreen
import com.example.ui.screens.BreakpointInterceptSheet
import com.example.ui.screens.FirstLaunchGuideScreen
import com.example.ui.screens.FlowDetailScreen
import com.example.ui.screens.InspectorScreen
import com.example.ui.screens.OverviewScreen
import com.example.ui.screens.RulesAndSetupScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.SetupScreen
import com.example.ui.viewmodel.BigEyeViewModel
import com.example.ui.viewmodel.ConnectionFilterChip

private data class TopLevelDestination(
    val route: Any,
    @StringRes val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String,
)

private val TOP_LEVEL_DESTINATIONS = listOf(
    TopLevelDestination(OverviewRoute, R.string.nav_overview, Icons.Filled.SpaceDashboard, Icons.Outlined.SpaceDashboard, "nav_overview"),
    TopLevelDestination(AppsRoute, R.string.nav_apps, Icons.Filled.Apps, Icons.Outlined.Apps, "nav_apps"),
    TopLevelDestination(ActivityRoute, R.string.nav_activity, Icons.Filled.History, Icons.Outlined.History, "nav_activity"),
    TopLevelDestination(InspectorRoute, R.string.nav_inspector, Icons.Filled.Http, Icons.Outlined.Http, "nav_inspector"),
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BigEyeAppShell(viewModel: BigEyeViewModel) {
    val prefs by viewModel.preferences.collectAsStateWithLifecycle()
    val statusBanner by viewModel.statusBanner.collectAsStateWithLifecycle()
    val activeBreakpoint by viewModel.activeBreakpoint.collectAsStateWithLifecycle()
    val rootStatus by viewModel.rootStatus.collectAsStateWithLifecycle()
    val daemonState by viewModel.daemonState.collectAsStateWithLifecycle()

    if (!prefs.onboardingCompleted) {
        FirstLaunchGuideScreen(viewModel = viewModel)
        return
    }

    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentDest = backStackEntry?.destination
    val snackbarHostState = remember { SnackbarHostState() }

    var selectedPaneAppUid by rememberSaveable { mutableStateOf<Int?>(null) }
    var selectedPaneTimelineUid by rememberSaveable { mutableStateOf<Int?>(null) }
    var selectedPaneFlowId by rememberSaveable { mutableStateOf<Long?>(null) }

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
        currentDest.hasRoute<ActivityRoute>() ||
        currentDest.hasRoute<InspectorRoute>()

    val needsAttention = rootStatus == RootStatus.DENIED || (rootStatus == RootStatus.GRANTED && !daemonState.running)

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
        val useTwoPane = maxWidth >= 840.dp && maxHeight >= 480.dp

        Scaffold(
            // Do not apply top statusBar insets here; each screen handles its own top header insets cleanly once.
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
            bottomBar = {
                if (!useRail && isTopLevel) {
                    NavigationBar {
                        TOP_LEVEL_DESTINATIONS.forEach { dest ->
                            val selected = currentDest?.hasRoute(dest.route::class) == true
                            val showDot = needsAttention && dest.route == OverviewRoute && !selected
                            NavigationBarItem(
                                selected = selected,
                                onClick = { navigateTopLevel(dest.route) },
                                icon = {
                                    BadgedBox(badge = { if (showDot) Badge() }) {
                                        Icon(
                                            imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                            contentDescription = stringResource(dest.labelRes),
                                        )
                                    }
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
                    .padding(bottom = innerPadding.calculateBottomPadding())
                    .consumeWindowInsets(innerPadding),
            ) {
                if (useRail && isTopLevel) {
                    NavigationRail(
                        containerColor = MaterialTheme.colorScheme.surfaceContainer,
                        modifier = Modifier.statusBarsPadding(),
                    ) {
                        TOP_LEVEL_DESTINATIONS.forEach { dest ->
                            val selected = currentDest?.hasRoute(dest.route::class) == true
                            val showDot = needsAttention && dest.route == OverviewRoute && !selected
                            NavigationRailItem(
                                selected = selected,
                                onClick = { navigateTopLevel(dest.route) },
                                icon = {
                                    BadgedBox(badge = { if (showDot) Badge() }) {
                                        Icon(
                                            imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                            contentDescription = stringResource(dest.labelRes),
                                        )
                                    }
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
                                onOpenAppsTab = { navigateTopLevel(AppsRoute) },
                                onOpenTimeline = { chip ->
                                    viewModel.setConnectionFilterChip(chip)
                                    navigateTopLevel(ActivityRoute)
                                },
                                onOpenInspector = { navigateTopLevel(InspectorRoute) },
                                onOpenSettings = { navController.navigate(SettingsRoute) },
                            )
                        }
                        composable<AppsRoute> {
                            if (useTwoPane) {
                                BackHandler(enabled = selectedPaneAppUid != null) {
                                    selectedPaneAppUid = null
                                }
                                Row(modifier = Modifier.fillMaxSize()) {
                                    Box(modifier = Modifier.weight(0.44f).fillMaxHeight()) {
                                        AppsScreen(
                                            viewModel = viewModel,
                                            onOpenAppDetail = { uid -> selectedPaneAppUid = uid },
                                            onOpenSettings = { navController.navigate(SettingsRoute) },
                                        )
                                    }
                                    VerticalDivider(modifier = Modifier.width(1.dp).fillMaxHeight())
                                    Box(modifier = Modifier.weight(0.56f).fillMaxHeight()) {
                                        val uid = selectedPaneAppUid
                                        if (uid != null) {
                                            AppDetailScreen(
                                                uid = uid,
                                                viewModel = viewModel,
                                                onBack = { selectedPaneAppUid = null },
                                                onOpenFlow = { flowId -> navController.navigate(FlowDetailRoute(flowId)) },
                                            )
                                        } else {
                                            InlineEmptyMessage(
                                                title = stringResource(R.string.apps_select_detail_title),
                                                body = stringResource(R.string.apps_select_detail_body),
                                            )
                                        }
                                    }
                                }
                            } else {
                                AppsScreen(
                                    viewModel = viewModel,
                                    onOpenAppDetail = { uid -> navController.navigate(AppDetailRoute(uid)) },
                                    onOpenSettings = { navController.navigate(SettingsRoute) },
                                )
                            }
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
                        composable<ActivityRoute> {
                            if (useTwoPane) {
                                BackHandler(enabled = selectedPaneTimelineUid != null) {
                                    selectedPaneTimelineUid = null
                                }
                                Row(modifier = Modifier.fillMaxSize()) {
                                    Box(modifier = Modifier.weight(0.46f).fillMaxHeight()) {
                                        ActivityScreen(
                                            viewModel = viewModel,
                                            onOpenAppDetail = { uid -> selectedPaneTimelineUid = uid },
                                            onOpenSettings = { navController.navigate(SettingsRoute) },
                                        )
                                    }
                                    VerticalDivider(modifier = Modifier.width(1.dp).fillMaxHeight())
                                    Box(modifier = Modifier.weight(0.54f).fillMaxHeight()) {
                                        val uid = selectedPaneTimelineUid
                                        if (uid != null) {
                                            AppDetailScreen(
                                                uid = uid,
                                                viewModel = viewModel,
                                                onBack = { selectedPaneTimelineUid = null },
                                                onOpenFlow = { flowId -> navController.navigate(FlowDetailRoute(flowId)) },
                                            )
                                        } else {
                                            InlineEmptyMessage(
                                                title = stringResource(R.string.apps_select_detail_title),
                                                body = stringResource(R.string.apps_select_detail_body),
                                            )
                                        }
                                    }
                                }
                            } else {
                                ActivityScreen(
                                    viewModel = viewModel,
                                    onOpenAppDetail = { uid -> navController.navigate(AppDetailRoute(uid)) },
                                    onOpenSettings = { navController.navigate(SettingsRoute) },
                                )
                            }
                        }
                        composable<InspectorRoute> {
                            if (useTwoPane) {
                                BackHandler(enabled = selectedPaneFlowId != null) {
                                    selectedPaneFlowId = null
                                }
                                Row(modifier = Modifier.fillMaxSize()) {
                                    Box(modifier = Modifier.weight(0.48f).fillMaxHeight()) {
                                        InspectorScreen(
                                            viewModel = viewModel,
                                            onOpenFlow = { flowId -> selectedPaneFlowId = flowId },
                                            onOpenAppDetail = { uid -> navController.navigate(AppDetailRoute(uid)) },
                                            onOpenSettings = { navController.navigate(SettingsRoute) },
                                            onOpenFullDiagnostics = { navController.navigate(SetupRoute) },
                                        )
                                    }
                                    VerticalDivider(modifier = Modifier.width(1.dp).fillMaxHeight())
                                    Box(modifier = Modifier.weight(0.52f).fillMaxHeight()) {
                                        val fid = selectedPaneFlowId
                                        if (fid != null) {
                                            FlowDetailScreen(
                                                flowId = fid,
                                                viewModel = viewModel,
                                                onBack = { selectedPaneFlowId = null },
                                            )
                                        } else {
                                            InlineEmptyMessage(
                                                title = stringResource(R.string.activity_select_detail_title),
                                                body = stringResource(R.string.activity_select_detail_body),
                                            )
                                        }
                                    }
                                }
                            } else {
                                InspectorScreen(
                                    viewModel = viewModel,
                                    onOpenFlow = { flowId -> navController.navigate(FlowDetailRoute(flowId)) },
                                    onOpenAppDetail = { uid -> navController.navigate(AppDetailRoute(uid)) },
                                    onOpenSettings = { navController.navigate(SettingsRoute) },
                                    onOpenFullDiagnostics = { navController.navigate(SetupRoute) },
                                )
                            }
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
                                onBack = { navController.popBackStack() },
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
