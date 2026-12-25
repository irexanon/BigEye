package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Sort
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.LockOpen
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.data.prefs.FeatureGuideId
import com.example.ui.common.AppIconAvatar
import com.example.ui.common.BigEyeLoadingIndicator
import com.example.ui.common.BigEyeTopSearchHeader
import com.example.ui.common.FeatureGuideSheet
import com.example.ui.common.InlineEmptyMessage
import com.example.ui.common.SegmentedGap
import com.example.ui.common.SegmentedListItem
import com.example.ui.common.SmallBadge
import com.example.ui.common.TouchPointMenuBox
import com.example.ui.common.formatBytes
import com.example.ui.common.sharedElementIfAvailable
import com.example.ui.theme.RowStatStyle
import com.example.ui.viewmodel.AppFilterMode
import com.example.ui.viewmodel.AppSortMode
import com.example.ui.viewmodel.AppsViewModel

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun AppsScreen(
    viewModel: AppsViewModel,
    onOpenAppDetail: (Int) -> Unit,
    onOpenSettings: () -> Unit,
    onOpenSetup: () -> Unit = {},
    sharedTransitionScope: SharedTransitionScope? = null,
    animatedVisibilityScope: AnimatedVisibilityScope? = null,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val searchQuery = state.searchQuery
    val filterMode = state.filterMode
    val sortMode = state.sortMode
    val rows = state.rows

    var sortMenuOpen by remember { mutableStateOf(false) }
    var pendingDeepTarget by remember { mutableStateOf<Pair<Int, String>?>(null) }

    Column(modifier = Modifier.fillMaxSize()) {
        BigEyeTopSearchHeader(
            query = searchQuery,
            onQueryChange = viewModel::setSearchQuery,
            placeholder = stringResource(R.string.apps_search_hint),
            testTag = "apps_search_bar",
            onOpenSettings = onOpenSettings,
            extraActions = {
                Box {
                    androidx.compose.material3.Surface(
                        shape = androidx.compose.foundation.shape.CircleShape,
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    ) {
                        IconButton(
                            onClick = { sortMenuOpen = true },
                            modifier = Modifier.testTag("apps_sort_button"),
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Outlined.Sort,
                                contentDescription = stringResource(R.string.sort_sent),
                                tint = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                    }
                    DropdownMenu(
                        expanded = sortMenuOpen,
                        onDismissRequest = { sortMenuOpen = false },
                    ) {
                        listOf(
                            AppSortMode.SENT_BYTES to R.string.sort_sent,
                            AppSortMode.TOTAL_BYTES to R.string.sort_total_bytes,
                            AppSortMode.BACKGROUND_BYTES to R.string.sort_background,
                            AppSortMode.RECENT to R.string.sort_recent,
                            AppSortMode.NAME to R.string.sort_name,
                        ).forEach { (mode, resId) ->
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        text = stringResource(resId),
                                        fontWeight = if (sortMode == mode) FontWeight.Bold else FontWeight.Normal,
                                    )
                                },
                                onClick = {
                                    viewModel.setSortMode(mode)
                                    sortMenuOpen = false
                                },
                            )
                        }
                    }
                }
            },
        )

        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 720.dp)
                .align(Alignment.CenterHorizontally),
        ) {
            val filters = listOf(
                AppFilterMode.ALL to R.string.filter_all,
                AppFilterMode.ACTIVE to R.string.filter_active,
                AppFilterMode.INSPECTED to R.string.filter_inspected,
                AppFilterMode.BLOCKED to R.string.filter_blocked,
                AppFilterMode.SYSTEM to R.string.filter_system,
            )
            items(filters, key = { it.first.name }) { (mode, labelRes) ->
                FilterChip(
                    selected = filterMode == mode,
                    onClick = { viewModel.setFilterMode(mode) },
                    label = { Text(stringResource(labelRes)) },
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("apps_filter_${mode.name.lowercase()}"),
                )
            }
        }

        if (state.isLoading) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(32.dp),
                contentAlignment = Alignment.Center,
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    BigEyeLoadingIndicator()
                    Text(
                        text = stringResource(R.string.loading_apps_title),
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(
                        text = stringResource(R.string.loading_apps_body),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        } else if (rows.isEmpty()) {
            val (emptyTitle, emptyBody) = when {
                searchQuery.isNotBlank() ->
                    stringResource(R.string.empty_apps_search_title) to stringResource(R.string.empty_apps_search_body)
                filterMode == AppFilterMode.ACTIVE ->
                    stringResource(R.string.empty_apps_active_title) to stringResource(R.string.empty_apps_active_body)
                filterMode == AppFilterMode.INSPECTED ->
                    stringResource(R.string.empty_apps_inspected_title) to stringResource(R.string.empty_apps_inspected_body)
                filterMode == AppFilterMode.BLOCKED ->
                    stringResource(R.string.empty_apps_blocked_title) to stringResource(R.string.empty_apps_blocked_body)
                else ->
                    stringResource(R.string.apps_title) to stringResource(R.string.apps_select_detail_body)
            }
            InlineEmptyMessage(
                title = emptyTitle,
                body = emptyBody,
                icon = Icons.Outlined.Apps,
                modifier = Modifier.align(Alignment.CenterHorizontally),
            )
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(SegmentedGap),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                itemsIndexed(rows, key = { _, r -> "${r.info.uid}_${r.info.packageName}" }) { idx, row ->
                    val isBlocked = row.policy?.blockNetwork == true
                    val isDeep = row.policy?.inspectHttps == true
                    var rowMenuOpen by remember(row.info.uid, row.info.packageName) { mutableStateOf(false) }
                    val blockLabel = if (isBlocked) stringResource(R.string.action_unblock_app)
                    else stringResource(R.string.action_block_app)
                    val deepLabel = if (isDeep) stringResource(R.string.action_stop_deep)
                    else stringResource(R.string.action_deep_capture)
                    val onToggleBlockAction = {
                        viewModel.toggleAppNetworkBlock(row.info.uid, row.info.packageName)
                    }
                    val onToggleDeepAction = {
                        if (!isDeep && !state.hasSeenGuide(FeatureGuideId.DEEP_CAPTURE)) {
                            pendingDeepTarget = row.info.uid to row.info.packageName
                        } else {
                            viewModel.toggleAppHttpsInspect(row.info.uid, row.info.packageName)
                        }
                    }

                    TouchPointMenuBox(
                        onClick = { onOpenAppDetail(row.info.uid) },
                        accessibilityActions = listOf(
                            CustomAccessibilityAction(blockLabel) {
                                onToggleBlockAction()
                                true
                            },
                            CustomAccessibilityAction(deepLabel) {
                                onToggleDeepAction()
                                true
                            },
                        ),
                        menuContent = { dismiss ->
                            DropdownMenuItem(
                                text = { Text(blockLabel) },
                                leadingIcon = { Icon(Icons.Outlined.Block, contentDescription = null) },
                                onClick = {
                                    onToggleBlockAction()
                                    dismiss()
                                },
                            )
                            DropdownMenuItem(
                                text = { Text(deepLabel) },
                                leadingIcon = { Icon(Icons.Outlined.LockOpen, contentDescription = null) },
                                onClick = {
                                    dismiss()
                                    onToggleDeepAction()
                                },
                            )
                        },
                        modifier = Modifier.widthIn(max = 720.dp),
                    ) {
                        SegmentedListItem(
                            index = idx,
                            count = rows.size,
                            leadingContent = {
                                AppIconAvatar(
                                    packageName = row.info.packageName,
                                    appName = row.info.appName,
                                    size = 40.dp,
                                )
                            },
                            headline = {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Text(
                                        text = row.info.appName,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f, fill = false),
                                    )
                                    if (isBlocked) {
                                        SmallBadge(
                                            text = stringResource(R.string.badge_blocked),
                                            containerColor = MaterialTheme.colorScheme.errorContainer,
                                            contentColor = MaterialTheme.colorScheme.onErrorContainer,
                                        )
                                    }
                                    if (isDeep) {
                                        SmallBadge(
                                            text = stringResource(R.string.badge_mitm),
                                            containerColor = MaterialTheme.colorScheme.primaryContainer,
                                            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                        )
                                    }
                                }
                            },
                            supportingContent = {
                                val subtitle = when {
                                    row.backgroundBytes > 0L ->
                                        "${stringResource(R.string.label_bg_short, formatBytes(row.backgroundBytes))} • ${row.info.packageName}"
                                    row.sentBytes == 0L && row.recvBytes == 0L && !isBlocked && !isDeep ->
                                        stringResource(R.string.apps_no_activity_yet)
                                    else -> row.info.packageName
                                }
                                Text(
                                    text = subtitle,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            },
                            trailingContent = {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(0.dp),
                                ) {
                                    if (row.sentBytes == 0L && row.recvBytes == 0L) {
                                        Text(
                                            text = "—",
                                            style = RowStatStyle,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
                                            modifier = Modifier.padding(end = 4.dp),
                                        )
                                    } else {
                                        Column(
                                            horizontalAlignment = Alignment.End,
                                            modifier = Modifier.padding(end = 4.dp),
                                        ) {
                                            Text(
                                                text = "↑ ${formatBytes(row.sentBytes)}",
                                                style = RowStatStyle,
                                                color = MaterialTheme.colorScheme.tertiary,
                                                fontWeight = FontWeight.SemiBold,
                                            )
                                            Text(
                                                text = "↓ ${formatBytes(row.recvBytes)}",
                                                style = RowStatStyle,
                                                color = MaterialTheme.colorScheme.primary,
                                            )
                                        }
                                    }
                                    IconButton(
                                        onClick = onToggleBlockAction,
                                        modifier = Modifier.testTag("apps_item_block_${row.info.uid}"),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Outlined.Block,
                                            contentDescription = blockLabel,
                                            tint = if (isBlocked) {
                                                MaterialTheme.colorScheme.error
                                            } else {
                                                MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f)
                                            },
                                        )
                                    }
                                    Box {
                                        IconButton(
                                            onClick = { rowMenuOpen = true },
                                            modifier = Modifier.testTag("apps_item_menu_${row.info.uid}"),
                                        ) {
                                            Icon(
                                                imageVector = Icons.Outlined.MoreVert,
                                                contentDescription = stringResource(R.string.cd_more_actions),
                                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                        if (rowMenuOpen) {
                                            DropdownMenu(
                                                expanded = true,
                                                onDismissRequest = { rowMenuOpen = false },
                                            ) {
                                                DropdownMenuItem(
                                                    text = { Text(blockLabel) },
                                                    leadingIcon = { Icon(Icons.Outlined.Block, contentDescription = null) },
                                                    onClick = {
                                                        rowMenuOpen = false
                                                        onToggleBlockAction()
                                                    },
                                                )
                                                DropdownMenuItem(
                                                    text = { Text(deepLabel) },
                                                    leadingIcon = { Icon(Icons.Outlined.LockOpen, contentDescription = null) },
                                                    onClick = {
                                                        rowMenuOpen = false
                                                        onToggleDeepAction()
                                                    },
                                                )
                                            }
                                        }
                                    }
                                }
                            },
                            modifier = Modifier.testTag("apps_item_${row.info.uid}"),
                        )
                    }
                }
            }
        }
    }

    pendingDeepTarget?.let { (targetUid, targetPkg) ->
        FeatureGuideSheet(
            guideId = FeatureGuideId.DEEP_CAPTURE,
            statusNote = if (state.isCaTrusted) {
                stringResource(R.string.guide_deep_ca_ready_note)
            } else {
                stringResource(R.string.guide_deep_ca_missing_note)
            },
            isWarningNote = !state.isCaTrusted,
            secondaryActionLabel = if (!state.isCaTrusted) stringResource(R.string.guide_open_setup_now) else null,
            onSecondaryAction = if (!state.isCaTrusted) {
                {
                    pendingDeepTarget = null
                    viewModel.markGuideSeen(FeatureGuideId.DEEP_CAPTURE)
                    onOpenSetup()
                }
            } else null,
            onConfirm = {
                pendingDeepTarget = null
                viewModel.markGuideSeen(FeatureGuideId.DEEP_CAPTURE)
                viewModel.toggleAppHttpsInspect(targetUid, targetPkg)
            },
            onDismiss = { pendingDeepTarget = null },
        )
    }
}
