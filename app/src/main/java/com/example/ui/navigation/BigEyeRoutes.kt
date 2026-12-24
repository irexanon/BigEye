package com.example.ui.navigation

import kotlinx.serialization.Serializable

sealed interface BigEyeRoute

sealed interface TopLevelRoute : BigEyeRoute

@Serializable
data object OverviewRoute : TopLevelRoute

@Serializable
data object AppsRoute : TopLevelRoute

@Serializable
data class AppDetailRoute(val uid: Int) : BigEyeRoute

@Serializable
data object ActivityRoute : TopLevelRoute

@Serializable
data object InspectorRoute : TopLevelRoute

@Serializable
data class FlowDetailRoute(val flowId: Long) : BigEyeRoute

@Serializable
data object RulesRoute : BigEyeRoute

@Serializable
data object SetupRoute : BigEyeRoute

@Serializable
data object SettingsRoute : BigEyeRoute
