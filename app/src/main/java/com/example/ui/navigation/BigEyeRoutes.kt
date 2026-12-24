package com.example.ui.navigation

import kotlinx.serialization.Serializable

@Serializable
data object OverviewRoute

@Serializable
data object AppsRoute

@Serializable
data class AppDetailRoute(val uid: Int)

@Serializable
data object ActivityRoute

@Serializable
data object InspectorRoute

@Serializable
data class FlowDetailRoute(val flowId: Long)

@Serializable
data object RulesRoute

@Serializable
data object SetupRoute

@Serializable
data object SettingsRoute
