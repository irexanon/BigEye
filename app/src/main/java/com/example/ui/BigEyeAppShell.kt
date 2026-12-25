package com.example.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.PredictiveBackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import kotlinx.coroutines.CancellationException
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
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
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Spacer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.BarChart
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.Inventory2
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.DisposableEffect
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import com.example.R
import com.example.root.RootStatus
import com.example.ui.common.BigEyeMotion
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
import com.example.ui.navigation.TopLevelRoute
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
import com.example.ui.viewmodel.AppDetailViewModel
import com.example.ui.viewmodel.AppsViewModel
import com.example.ui.viewmodel.BigEyeViewModelFactory
import com.example.ui.viewmodel.FlowDetailViewModel
import com.example.ui.viewmodel.InspectorViewModel
import com.example.ui.viewmodel.LiveViewModel
import com.example.ui.viewmodel.OverviewViewModel
import com.example.ui.viewmodel.RulesAndSetupViewModel
import com.example.ui.viewmodel.ShellViewModel

private data class TopLevelDestination(
    val route: TopLevelRoute,
    @StringRes val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String,
)

// Four short top-level tabs: Usage, Live, Captures, Apps
private val TOP_LEVEL_DESTINATIONS = listOf(
    TopLevelDestination(OverviewRoute, R.string.nav_usage, Icons.Filled.BarChart, Icons.Outlined.BarChart, "nav_usage"),
    TopLevelDestination(ActivityRoute, R.string.nav_live, Icons.Filled.GraphicEq, Icons.Outlined.GraphicEq, "nav_live"),
    TopLevelDestination(InspectorRoute, R.string.nav_captures, Icons.Filled.Inventory2, Icons.Outlined.Inventory2, "nav_captures"),
    TopLevelDestination(AppsRoute, R.string.nav_apps, Icons.Filled.Apps, Icons.Outlined.Apps, "nav_apps"),
)

@OptIn(ExperimentalLayoutApi::class, ExperimentalSharedTransitionApi::class)
@Composable
fun BigEyeAppShell(
    shellViewModel: ShellViewModel,
    viewModelFactory: BigEyeViewModelFactory,
    requestNotificationPermissionOnLaunch: Boolean = true,
) {
    val shellState by shellViewModel.uiState.collectAsStateWithLifecycle()
    val prefs = shellState.preferences

    if (!prefs.onboardingCompleted) {
        FirstLaunchGuideScreen(viewModel = shellViewModel)
        return
    }

    val overviewViewModel: OverviewViewModel = viewModel(factory = viewModelFactory)
    val appsViewModel: AppsViewModel = viewModel(factory = viewModelFactory)
    val appDetailViewModel: AppDetailViewModel = viewModel(factory = viewModelFactory)
    val liveViewModel: LiveViewModel = viewModel(factory = viewModelFactory)
    val inspectorViewModel: InspectorViewModel = viewModel(factory = viewModelFactory)
    val flowDetailViewModel: FlowDetailViewModel = viewModel(factory = viewModelFactory)
    val rulesViewModel: RulesAndSetupViewModel = viewModel(factory = viewModelFactory)

    val context = LocalContext.current
    val notifDeniedMsg = stringResource(R.string.notification_permission_denied_notice)
    var promptedNotifPermission by rememberSaveable { mutableStateOf(false) }
    val notifLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (!granted) {
            shellViewModel.postBanner(notifDeniedMsg)
        }
    }

    LaunchedEffect(requestNotificationPermissionOnLaunch) {
        if (requestNotificationPermissionOnLaunch &&
            !promptedNotifPermission &&
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
        ) {
            val status = ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS)
            promptedNotifPermission = true
            if (status != PackageManager.PERMISSION_GRANTED) {
                notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                shellViewModel.onAppResumed()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentDest = backStackEntry?.destination
    val snackbarHostState = remember { SnackbarHostState() }
    val undoLabel = stringResource(R.string.action_undo)

    var selectedPaneAppUid by rememberSaveable { mutableStateOf<Int?>(null) }
    var selectedPaneTimelineUid by rememberSaveable { mutableStateOf<Int?>(null) }
    var selectedPaneFlowId by rememberSaveable { mutableStateOf<Long?>(null) }

    LaunchedEffect(shellState.statusBanner) {
        val msg = shellState.statusBanner
        if (!msg.isNullOrBlank()) {
            snackbarHostState.showSnackbar(msg)
            shellViewModel.clearBanner()
        }
    }

    LaunchedEffect(shellState.undoDomainEvent) {
        val evt = shellState.undoDomainEvent
        if (evt != null) {
            val result = snackbarHostState.showSnackbar(
                message = evt.message,
                actionLabel = undoLabel,
                duration = SnackbarDuration.Short,
            )
            if (result == SnackbarResult.ActionPerformed) {
                shellViewModel.restoreDomainRule(evt.rule)
            } else {
                shellViewModel.clearUndoDomainEvent()
            }
        }
    }

    val isTopLevel = currentDest == null ||
        currentDest.hasRoute<OverviewRoute>() ||
        currentDest.hasRoute<AppsRoute>() ||
        currentDest.hasRoute<ActivityRoute>() ||
        currentDest.hasRoute<InspectorRoute>()

    val needsAttention = shellState.rootStatus == RootStatus.DENIED ||
        shellState.activeAlerts.isNotEmpty()

    fun navigateTopLevel(destRoute: TopLevelRoute) {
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
        val useWideRail = maxWidth >= 1200.dp
        val useTwoPane = maxWidth >= 840.dp && maxHeight >= 480.dp

        Scaffold(
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
            containerColor = MaterialTheme.colorScheme.background,
            snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
            bottomBar = {
                if (!useRail && isTopLevel) {
                    NavigationBar(
                        containerColor = MaterialTheme.colorScheme.surfaceContainer,
                        tonalElevation = 0.dp,
                    ) {
                        TOP_LEVEL_DESTINATIONS.forEach { dest ->
                            val selected = currentDest?.hasRoute(dest.route::class) == true
                            val showDot = needsAttention && dest.route == OverviewRoute && !selected
                            val iconScale by animateFloatAsState(
                                targetValue = if (selected) 1.1f else 1f,
                                animationSpec = BigEyeMotion.spatialSpec(),
                                label = "navIconScale_${dest.testTag}",
                            )
                            NavigationBarItem(
                                selected = selected,
                                onClick = { navigateTopLevel(dest.route) },
                                icon = {
                                    BadgedBox(badge = { if (showDot) Badge() }) {
                                        Icon(
                                            imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                            contentDescription = stringResource(dest.labelRes),
                                            modifier = Modifier.graphicsLayer {
                                                scaleX = iconScale
                                                scaleY = iconScale
                                            },
                                        )
                                    }
                                },
                                label = {
                                    Text(
                                        text = stringResource(dest.labelRes),
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = if (selected) androidx.compose.ui.text.font.FontWeight.SemiBold else androidx.compose.ui.text.font.FontWeight.Medium,
                                        maxLines = 1,
                                    )
                                },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                    selectedTextColor = MaterialTheme.colorScheme.onSurface,
                                    unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                    unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                    indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                                ),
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
                        header = if (useWideRail) {
                            {
                                Icon(
                                    imageVector = Icons.Outlined.Shield,
                                    contentDescription = stringResource(R.string.app_name),
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.padding(top = 12.dp, bottom = 16.dp),
                                )
                            }
                        } else null,
                        modifier = Modifier
                            .statusBarsPadding()
                            .then(if (useWideRail) Modifier.width(104.dp) else Modifier),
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
                                label = { Text(stringResource(dest.labelRes), maxLines = 1) },
                                alwaysShowLabel = useWideRail || selected,
                                modifier = Modifier.testTag(dest.testTag),
                            )
                        }
                    }
                }

                Box(modifier = Modifier.fillMaxSize()) {
                    SharedTransitionLayout {
                        val sharedScope = this@SharedTransitionLayout
                        NavHost(
                            navController = navController,
                            startDestination = OverviewRoute,
                            enterTransition = {
                                val targetTop = targetState.destination.hasRoute<OverviewRoute>() ||
                                    targetState.destination.hasRoute<AppsRoute>() ||
                                    targetState.destination.hasRoute<ActivityRoute>() ||
                                    targetState.destination.hasRoute<InspectorRoute>()
                                if (targetTop) {
                                    fadeIn(BigEyeMotion.fastEffectsSpec()) + scaleIn(
                                        initialScale = 0.96f,
                                        animationSpec = BigEyeMotion.fastSpatialSpec(),
                                    )
                                } else {
                                    slideInHorizontally(BigEyeMotion.spatialSpec<IntOffset>()) { it / 4 } +
                                        fadeIn(BigEyeMotion.effectsSpec())
                                }
                            },
                            exitTransition = {
                                val targetTop = targetState.destination.hasRoute<OverviewRoute>() ||
                                    targetState.destination.hasRoute<AppsRoute>() ||
                                    targetState.destination.hasRoute<ActivityRoute>() ||
                                    targetState.destination.hasRoute<InspectorRoute>()
                                val sourceTop = initialState.destination.hasRoute<OverviewRoute>() ||
                                    initialState.destination.hasRoute<AppsRoute>() ||
                                    initialState.destination.hasRoute<ActivityRoute>() ||
                                    initialState.destination.hasRoute<InspectorRoute>()
                                if (targetTop && sourceTop) {
                                    fadeOut(BigEyeMotion.fastEffectsSpec()) + scaleOut(
                                        targetScale = 0.97f,
                                        animationSpec = BigEyeMotion.fastSpatialSpec(),
                                    )
                                } else {
                                    slideOutHorizontally(BigEyeMotion.spatialSpec<IntOffset>()) { -it / 6 } +
                                        fadeOut(BigEyeMotion.fastEffectsSpec())
                                }
                            },
                            popEnterTransition = {
                                slideInHorizontally(BigEyeMotion.spatialSpec<IntOffset>()) { -it / 6 } +
                                    fadeIn(BigEyeMotion.effectsSpec())
                            },
                            popExitTransition = {
                                slideOutHorizontally(BigEyeMotion.spatialSpec<IntOffset>()) { it / 3 } +
                                    fadeOut(BigEyeMotion.fastEffectsSpec())
                            },
                        ) {
                            composable<OverviewRoute> {
                                OverviewScreen(
                                    viewModel = overviewViewModel,
                                    onToggleRootEngine = shellViewModel::toggleRootEngine,
                                    onDismissAlert = shellViewModel::dismissAlert,
                                    onDismissAllAlerts = shellViewModel::dismissAllAlerts,
                                    onOpenAppDetail = { uid -> navController.navigate(AppDetailRoute(uid)) },
                                    onOpenAppsTab = { navigateTopLevel(AppsRoute) },
                                    onOpenTimeline = { chip ->
                                        liveViewModel.setConnectionFilterChip(chip)
                                        navigateTopLevel(ActivityRoute)
                                    },
                                    onOpenInspector = { navigateTopLevel(InspectorRoute) },
                                    onOpenRules = { navController.navigate(RulesRoute) },
                                    onOpenSetup = { navController.navigate(SetupRoute) },
                                    onOpenSettings = { navController.navigate(SettingsRoute) },
                                    sharedTransitionScope = sharedScope,
                                    animatedVisibilityScope = this@composable,
                                )
                            }
                            composable<AppsRoute> {
                                if (useTwoPane) {
                                    PredictiveBackHandler(enabled = selectedPaneAppUid != null) { progress ->
                                        try {
                                            progress.collect { }
                                            selectedPaneAppUid = null
                                        } catch (_: CancellationException) {
                                            // Back gesture cancelled — keep selection open
                                        }
                                    }
                                    Row(modifier = Modifier.fillMaxSize()) {
                                        Box(modifier = Modifier.weight(0.44f).fillMaxHeight()) {
                                            AppsScreen(
                                                viewModel = appsViewModel,
                                                onOpenAppDetail = { uid -> selectedPaneAppUid = uid },
                                                onOpenSettings = { navController.navigate(SettingsRoute) },
                                                onOpenSetup = { navController.navigate(SetupRoute) },
                                            )
                                        }
                                        Spacer(
                                            modifier = Modifier
                                                .width(1.dp)
                                                .fillMaxHeight()
                                                .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                                        )
                                        Box(modifier = Modifier.weight(0.56f).fillMaxHeight()) {
                                            val uid = selectedPaneAppUid
                                            if (uid != null) {
                                                AppDetailScreen(
                                                    uid = uid,
                                                    viewModel = appDetailViewModel,
                                                    onBack = { selectedPaneAppUid = null },
                                                    onOpenFlow = { flowId -> navController.navigate(FlowDetailRoute(flowId)) },
                                                    onOpenSetup = { navController.navigate(SetupRoute) },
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
                                        viewModel = appsViewModel,
                                        onOpenAppDetail = { uid -> navController.navigate(AppDetailRoute(uid)) },
                                        onOpenSettings = { navController.navigate(SettingsRoute) },
                                        onOpenSetup = { navController.navigate(SetupRoute) },
                                        sharedTransitionScope = sharedScope,
                                        animatedVisibilityScope = this@composable,
                                    )
                                }
                            }
                            composable<AppDetailRoute> { entry ->
                                val route = entry.toRoute<AppDetailRoute>()
                                AppDetailScreen(
                                    uid = route.uid,
                                    viewModel = appDetailViewModel,
                                    onBack = { navController.popBackStack() },
                                    onOpenFlow = { flowId -> navController.navigate(FlowDetailRoute(flowId)) },
                                    onOpenSetup = { navController.navigate(SetupRoute) },
                                    sharedTransitionScope = sharedScope,
                                    animatedVisibilityScope = this@composable,
                                )
                            }
                            composable<ActivityRoute> {
                                if (useTwoPane) {
                                    PredictiveBackHandler(enabled = selectedPaneTimelineUid != null) { progress ->
                                        try {
                                            progress.collect { }
                                            selectedPaneTimelineUid = null
                                        } catch (_: CancellationException) {
                                            // Back gesture cancelled — keep selection open
                                        }
                                    }
                                    Row(modifier = Modifier.fillMaxSize()) {
                                        Box(modifier = Modifier.weight(0.46f).fillMaxHeight()) {
                                            ActivityScreen(
                                                viewModel = liveViewModel,
                                                onToggleRootEngine = shellViewModel::toggleRootEngine,
                                                onOpenAppDetail = { uid -> selectedPaneTimelineUid = uid },
                                                onOpenSettings = { navController.navigate(SettingsRoute) },
                                            )
                                        }
                                        Spacer(
                                            modifier = Modifier
                                                .width(1.dp)
                                                .fillMaxHeight()
                                                .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                                        )
                                        Box(modifier = Modifier.weight(0.54f).fillMaxHeight()) {
                                            val uid = selectedPaneTimelineUid
                                            if (uid != null) {
                                                AppDetailScreen(
                                                    uid = uid,
                                                    viewModel = appDetailViewModel,
                                                    onBack = { selectedPaneTimelineUid = null },
                                                    onOpenFlow = { flowId -> navController.navigate(FlowDetailRoute(flowId)) },
                                                    onOpenSetup = { navController.navigate(SetupRoute) },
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
                                        viewModel = liveViewModel,
                                        onToggleRootEngine = shellViewModel::toggleRootEngine,
                                        onOpenAppDetail = { uid -> navController.navigate(AppDetailRoute(uid)) },
                                        onOpenSettings = { navController.navigate(SettingsRoute) },
                                        sharedTransitionScope = sharedScope,
                                        animatedVisibilityScope = this@composable,
                                    )
                                }
                            }
                            composable<InspectorRoute> {
                                if (useTwoPane) {
                                    PredictiveBackHandler(enabled = selectedPaneFlowId != null) { progress ->
                                        try {
                                            progress.collect { }
                                            selectedPaneFlowId = null
                                        } catch (_: CancellationException) {
                                            // Back gesture cancelled — keep selection open
                                        }
                                    }
                                    Row(modifier = Modifier.fillMaxSize()) {
                                        Box(modifier = Modifier.weight(0.48f).fillMaxHeight()) {
                                            InspectorScreen(
                                                viewModel = inspectorViewModel,
                                                onToggleRootEngine = shellViewModel::toggleRootEngine,
                                                onOpenFlow = { flowId -> selectedPaneFlowId = flowId },
                                                onOpenAppDetail = { uid -> navController.navigate(AppDetailRoute(uid)) },
                                                onOpenAppsTab = { navigateTopLevel(AppsRoute) },
                                                onOpenSettings = { navController.navigate(SettingsRoute) },
                                                onOpenRules = { navController.navigate(RulesRoute) },
                                                onOpenFullDiagnostics = { navController.navigate(SetupRoute) },
                                            )
                                        }
                                        Spacer(
                                            modifier = Modifier
                                                .width(1.dp)
                                                .fillMaxHeight()
                                                .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                                        )
                                        Box(modifier = Modifier.weight(0.52f).fillMaxHeight()) {
                                            val fid = selectedPaneFlowId
                                            if (fid != null) {
                                                FlowDetailScreen(
                                                    flowId = fid,
                                                    viewModel = flowDetailViewModel,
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
                                        viewModel = inspectorViewModel,
                                        onToggleRootEngine = shellViewModel::toggleRootEngine,
                                        onOpenFlow = { flowId -> navController.navigate(FlowDetailRoute(flowId)) },
                                        onOpenAppDetail = { uid -> navController.navigate(AppDetailRoute(uid)) },
                                        onOpenAppsTab = { navigateTopLevel(AppsRoute) },
                                        onOpenSettings = { navController.navigate(SettingsRoute) },
                                        onOpenRules = { navController.navigate(RulesRoute) },
                                        onOpenFullDiagnostics = { navController.navigate(SetupRoute) },
                                    )
                                }
                            }
                            composable<FlowDetailRoute> { entry ->
                                val route = entry.toRoute<FlowDetailRoute>()
                                FlowDetailScreen(
                                    flowId = route.flowId,
                                    viewModel = flowDetailViewModel,
                                    onBack = { navController.popBackStack() },
                                )
                            }
                            composable<RulesRoute> {
                                RulesAndSetupScreen(
                                    viewModel = rulesViewModel,
                                    onOpenSetup = { navController.navigate(SetupRoute) },
                                    onBack = { navController.popBackStack() },
                                )
                            }
                            composable<SetupRoute> {
                                SetupScreen(
                                    viewModel = rulesViewModel,
                                    onToggleRootEngine = shellViewModel::toggleRootEngine,
                                    onRestoreNetworkPanic = shellViewModel::restoreNetworkPanic,
                                    onBack = { navController.popBackStack() },
                                )
                            }
                            composable<SettingsRoute> {
                                SettingsScreen(
                                    viewModel = rulesViewModel,
                                    onRestoreNetworkPanic = shellViewModel::restoreNetworkPanic,
                                    onBack = { navController.popBackStack() },
                                    onOpenSetup = { navController.navigate(SetupRoute) },
                                    onOpenRules = { navController.navigate(RulesRoute) },
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    shellState.activeBreakpoint?.let { bp ->
        BreakpointInterceptSheet(
            breakpoint = bp,
            onContinue = { method, path, statusCode, headersJson, body ->
                shellViewModel.resolveBreakpoint(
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
                shellViewModel.resolveBreakpoint(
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
