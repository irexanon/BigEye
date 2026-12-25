package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.paging.LoadState
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.paging.compose.itemKey
import com.example.R
import com.example.data.local.ConnectionEventEntity
import com.example.ui.common.AppIconAvatar
import com.example.ui.common.BigEyeLoadingIndicator
import com.example.ui.common.BigEyeTopSearchHeader
import com.example.ui.common.InlineEmptyMessage
import com.example.ui.common.SegmentedGap
import com.example.ui.common.SegmentedListItem
import com.example.ui.common.SmallBadge
import com.example.ui.common.TouchPointMenuBox
import com.example.ui.common.formatBytes
import com.example.ui.common.formatTimestamp
import com.example.ui.common.rememberAnimationsEnabled
import com.example.ui.common.sharedElementIfAvailable
import com.example.ui.theme.MonoCodeStyle
import com.example.ui.theme.RowStatStyle
import com.example.ui.viewmodel.ConnectionFilterChip
import com.example.ui.viewmodel.LiveViewModel

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun ActivityScreen(
    viewModel: LiveViewModel,
    onToggleRootEngine: () -> Unit,
    onOpenAppDetail: (Int) -> Unit,
    onOpenSettings: () -> Unit,
    sharedTransitionScope: SharedTransitionScope? = null,
    animatedVisibilityScope: AnimatedVisibilityScope? = null,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val lazyPagingItems = viewModel.pagedConnections.collectAsLazyPagingItems()

    val searchQuery = state.searchQuery
    val selectedChip = state.selectedChip
    val livePaused = state.livePaused
    val frozenConnections = state.frozenConnections
    val blockedKeys = state.blockedKeys
    val daemonRunning = state.daemonRunning

    val filterOptions = listOf(
        ConnectionFilterChip.ALL to stringResource(R.string.conn_chip_all),
        ConnectionFilterChip.UPLOADS to stringResource(R.string.conn_chip_uploads),
        ConnectionFilterChip.UNENCRYPTED to stringResource(R.string.conn_chip_unencrypted),
        ConnectionFilterChip.BLOCKED to stringResource(R.string.conn_chip_blocked),
        ConnectionFilterChip.DNS to stringResource(R.string.conn_chip_dns),
    )

    val displayCount = if (livePaused) frozenConnections.size else lazyPagingItems.itemCount
    val isLoading = !livePaused &&
        lazyPagingItems.itemCount == 0 &&
        lazyPagingItems.loadState.refresh is LoadState.Loading
    val isEmpty = if (livePaused) {
        frozenConnections.isEmpty()
    } else {
        lazyPagingItems.itemCount == 0 && lazyPagingItems.loadState.refresh !is LoadState.Loading
    }

    Box(modifier = Modifier.fillMaxSize()) {
        Column(modifier = Modifier.fillMaxSize()) {
            BigEyeTopSearchHeader(
                query = searchQuery,
                onQueryChange = viewModel::setSearchQuery,
                placeholder = stringResource(R.string.timeline_search_hint),
                testTag = "live_search_bar",
                onOpenSettings = onOpenSettings,
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 720.dp)
                    .align(Alignment.CenterHorizontally)
                    .padding(horizontal = 16.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    val animEnabled = rememberAnimationsEnabled()
                    val dotScale = if (daemonRunning && !livePaused && animEnabled) {
                        val pulse = rememberInfiniteTransition(label = "liveStatusPulse")
                        pulse.animateFloat(
                            initialValue = 0.85f,
                            targetValue = 1.25f,
                            animationSpec = infiniteRepeatable(
                                animation = tween(durationMillis = 900),
                                repeatMode = RepeatMode.Reverse,
                            ),
                            label = "liveDotScale",
                        ).value
                    } else {
                        1f
                    }
                    Surface(
                        shape = CircleShape,
                        color = when {
                            livePaused -> MaterialTheme.colorScheme.tertiary
                            daemonRunning -> MaterialTheme.colorScheme.primary
                            else -> MaterialTheme.colorScheme.outline
                        },
                        modifier = Modifier
                            .size(9.dp)
                            .graphicsLayer {
                                scaleX = dotScale
                                scaleY = dotScale
                            },
                    ) {}
                    Text(
                        text = if (livePaused) {
                            stringResource(R.string.live_status_paused)
                        } else if (daemonRunning) {
                            stringResource(R.string.live_status_streaming)
                        } else {
                            stringResource(R.string.status_not_capturing)
                        },
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .semantics { liveRegion = LiveRegionMode.Polite }
                            .testTag("live_status_label"),
                    )
                    Text(
                        text = "· $displayCount",
                        style = RowStatStyle,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                if (daemonRunning || !isEmpty || livePaused) {
                    FilledTonalButton(
                        onClick = { viewModel.toggleLiveFeedPaused() },
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                        colors = if (livePaused) {
                            ButtonDefaults.filledTonalButtonColors(
                                containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                                contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                            )
                        } else {
                            ButtonDefaults.filledTonalButtonColors(
                                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                                contentColor = MaterialTheme.colorScheme.onSurface,
                            )
                        },
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("live_pause_resume_fab"),
                    ) {
                        Icon(
                            imageVector = if (livePaused) Icons.Outlined.PlayArrow else Icons.Outlined.Pause,
                            contentDescription = if (livePaused) {
                                stringResource(R.string.cd_resume_live)
                            } else {
                                stringResource(R.string.cd_pause_live)
                            },
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = if (livePaused) stringResource(R.string.action_resume)
                            else stringResource(R.string.action_pause),
                            style = MaterialTheme.typography.labelLarge,
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                }
            }

            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 720.dp)
                    .align(Alignment.CenterHorizontally),
            ) {
                items(filterOptions, key = { it.first.name }) { (chip, label) ->
                    FilterChip(
                        selected = selectedChip == chip,
                        onClick = { viewModel.setConnectionFilterChip(chip) },
                        label = { Text(label) },
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("live_filter_${chip.name.lowercase()}"),
                    )
                }
            }

            if (isLoading) {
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
                            text = stringResource(R.string.loading_live_title),
                            style = MaterialTheme.typography.titleMedium,
                        )
                    }
                }
            } else if (isEmpty) {
                InlineEmptyMessage(
                    title = stringResource(R.string.empty_connections_title),
                    body = stringResource(R.string.empty_connections_body),
                    icon = Icons.Outlined.GraphicEq,
                    actionLabel = if (!daemonRunning) stringResource(R.string.action_start_engine) else null,
                    onAction = if (!daemonRunning) onToggleRootEngine else null,
                    modifier = Modifier.align(Alignment.CenterHorizontally),
                )
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(SegmentedGap),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    if (livePaused) {
                        itemsIndexed(frozenConnections, key = { _, c -> c.id }) { idx, conn ->
                            ConnectionEventRow(
                                idx = idx,
                                count = frozenConnections.size,
                                conn = conn,
                                blockedKeys = blockedKeys,
                                onOpenAppDetail = onOpenAppDetail,
                                onToggleDomainBlock = viewModel::toggleDomainBlock,
                                onToggleAppBlock = viewModel::toggleAppNetworkBlock,
                                sharedTransitionScope = sharedTransitionScope,
                                animatedVisibilityScope = animatedVisibilityScope,
                                modifier = Modifier.widthIn(max = 720.dp),
                            )
                        }
                    } else {
                        items(
                            count = lazyPagingItems.itemCount,
                            key = lazyPagingItems.itemKey { it.id },
                        ) { idx ->
                            val conn = lazyPagingItems[idx]
                            if (conn != null) {
                                ConnectionEventRow(
                                    idx = idx,
                                    count = lazyPagingItems.itemCount,
                                    conn = conn,
                                    blockedKeys = blockedKeys,
                                    onOpenAppDetail = onOpenAppDetail,
                                    onToggleDomainBlock = viewModel::toggleDomainBlock,
                                    onToggleAppBlock = viewModel::toggleAppNetworkBlock,
                                    sharedTransitionScope = sharedTransitionScope,
                                    animatedVisibilityScope = animatedVisibilityScope,
                                    modifier = Modifier.widthIn(max = 720.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
private fun ConnectionEventRow(
    idx: Int,
    count: Int,
    conn: ConnectionEventEntity,
    blockedKeys: Set<String>,
    onOpenAppDetail: (Int) -> Unit,
    onToggleDomainBlock: (Int, String) -> Unit,
    onToggleAppBlock: (Int, String) -> Unit,
    sharedTransitionScope: SharedTransitionScope?,
    animatedVisibilityScope: AnimatedVisibilityScope?,
    modifier: Modifier = Modifier,
) {
    val targetDomain = conn.domain.trim()
    val isDomainBlocked = targetDomain.isNotBlank() &&
        "${conn.uid}:${targetDomain.lowercase()}" in blockedKeys

    val domainActionLabel = if (isDomainBlocked) stringResource(R.string.action_unblock_domain)
    else stringResource(R.string.action_block_domain)
    val blockAppLabel = stringResource(R.string.action_block_app)
    val rowA11yActions = buildList {
        if (targetDomain.isNotBlank()) {
            add(
                CustomAccessibilityAction(domainActionLabel) {
                    onToggleDomainBlock(conn.uid, targetDomain)
                    true
                }
            )
        }
        add(
            CustomAccessibilityAction(blockAppLabel) {
                onToggleAppBlock(conn.uid, conn.packageName)
                true
            }
        )
    }

    TouchPointMenuBox(
        onClick = { onOpenAppDetail(conn.uid) },
        accessibilityActions = rowA11yActions,
        menuContent = { dismiss ->
            if (targetDomain.isNotBlank()) {
                DropdownMenuItem(
                    text = { Text(domainActionLabel) },
                    leadingIcon = {
                        Icon(
                            if (isDomainBlocked) Icons.Outlined.CheckCircle else Icons.Outlined.Block,
                            contentDescription = null,
                        )
                    },
                    onClick = {
                        onToggleDomainBlock(conn.uid, targetDomain)
                        dismiss()
                    },
                )
            }
            DropdownMenuItem(
                text = { Text(blockAppLabel) },
                leadingIcon = { Icon(Icons.Outlined.Block, contentDescription = null) },
                onClick = {
                    onToggleAppBlock(conn.uid, conn.packageName)
                    dismiss()
                },
            )
        },
        modifier = modifier,
    ) {
        SegmentedListItem(
            index = idx,
            count = count,
            leadingContent = {
                AppIconAvatar(
                    packageName = conn.packageName,
                    appName = conn.appName,
                    size = 38.dp,
                    modifier = Modifier.sharedElementIfAvailable(
                        key = "app_icon_${conn.uid}",
                        sharedTransitionScope = sharedTransitionScope,
                        animatedVisibilityScope = animatedVisibilityScope,
                    ),
                )
            },
            headline = {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = targetDomain.ifBlank { conn.remoteIp },
                        style = MonoCodeStyle,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (conn.countryCode.isNotBlank()) {
                        SmallBadge(
                            text = conn.countryCode,
                            containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                            contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (conn.blocked) {
                        SmallBadge(
                            text = stringResource(R.string.badge_blocked),
                            containerColor = MaterialTheme.colorScheme.errorContainer,
                            contentColor = MaterialTheme.colorScheme.onErrorContainer,
                        )
                    } else if (!conn.isEncrypted && !conn.protocol.equals("DNS", true)) {
                        SmallBadge(
                            text = stringResource(R.string.badge_unencrypted),
                            containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                            contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                        )
                    }
                }
            },
            supportingContent = {
                val reasonPart = if (conn.blockReason.isNotBlank()) " • ${conn.blockReason}" else ""
                val bytesPart = if (conn.bytesSent + conn.bytesReceived > 0L) {
                    " • ↑${formatBytes(conn.bytesSent)} ↓${formatBytes(conn.bytesReceived)}"
                } else ""
                Text(
                    text = "${conn.appName} • ${conn.protocol} :${conn.remotePort} • ${formatTimestamp(conn.timestamp)}$bytesPart$reasonPart",
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            },
            trailingContent = {
                if (targetDomain.isNotBlank()) {
                    IconButton(
                        onClick = { onToggleDomainBlock(conn.uid, targetDomain) },
                        modifier = Modifier.testTag("live_block_${conn.id}"),
                    ) {
                        Icon(
                            imageVector = if (isDomainBlocked) Icons.Outlined.CheckCircle else Icons.Outlined.Block,
                            contentDescription = if (isDomainBlocked) {
                                stringResource(R.string.action_unblock_domain)
                            } else {
                                stringResource(R.string.action_block_domain)
                            },
                            tint = if (isDomainBlocked) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            },
        )
    }
}
