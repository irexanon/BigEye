package com.example.ui.screens

import android.content.Intent
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Clear
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.Http
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.ui.common.AppIconAvatar
import com.example.ui.common.BigEyeFlexibleTopBar
import com.example.ui.common.InlineEmptyMessage
import com.example.ui.common.SegmentedGap
import com.example.ui.common.SegmentedListItem
import com.example.ui.common.SegmentedSwitchRow
import com.example.ui.common.SmallBadge
import com.example.ui.common.animatedRow
import com.example.ui.common.buildHarJson
import com.example.ui.common.formatBytes
import com.example.ui.common.formatTimestamp
import com.example.ui.theme.MonoCodeStyle
import com.example.ui.viewmodel.BigEyeViewModel
import com.example.ui.viewmodel.FlowFilterChip

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CaptureScreen(
    viewModel: BigEyeViewModel,
    onOpenFlow: (Long) -> Unit,
    onOpenSetup: () -> Unit,
) {
    val flows by viewModel.filteredFlows.collectAsStateWithLifecycle()
    val searchQuery by viewModel.flowSearchQuery.collectAsStateWithLifecycle()
    val activeChip by viewModel.flowFilterChip.collectAsStateWithLifecycle()
    val prefs by viewModel.preferences.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()

    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        topBar = {
            BigEyeFlexibleTopBar(
                title = { Text(stringResource(R.string.capture_title)) },
                subtitle = "${flows.size} flows captured",
                actions = {
                    if (flows.isNotEmpty()) {
                        IconButton(
                            onClick = {
                                val har = buildHarJson(flows.take(100))
                                val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                    type = "application/json"
                                    putExtra(Intent.EXTRA_SUBJECT, "BigEye Capture HAR")
                                    putExtra(Intent.EXTRA_TEXT, har)
                                }
                                context.startActivity(Intent.createChooser(shareIntent, "Export HAR"))
                            },
                            modifier = Modifier.testTag("export_har_button"),
                        ) {
                            Icon(Icons.Outlined.Share, contentDescription = stringResource(R.string.action_export_har))
                        }
                        IconButton(
                            onClick = { viewModel.clearCapturedData() },
                            modifier = Modifier.testTag("clear_flows_button"),
                        ) {
                            Icon(Icons.Outlined.DeleteSweep, contentDescription = stringResource(R.string.clear_flows_confirm))
                        }
                    }
                },
                scrollBehavior = scrollBehavior,
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            TextField(
                value = searchQuery,
                onValueChange = viewModel::setFlowSearchQuery,
                placeholder = { Text(stringResource(R.string.capture_search_hint)) },
                leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
                trailingIcon = {
                    if (searchQuery.isNotEmpty()) {
                        IconButton(onClick = { viewModel.setFlowSearchQuery("") }) {
                            Icon(Icons.Outlined.Clear, contentDescription = stringResource(R.string.cd_clear))
                        }
                    }
                },
                singleLine = true,
                shape = CircleShape,
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                    unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                    focusedIndicatorColor = Color.Transparent,
                    unfocusedIndicatorColor = Color.Transparent,
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 720.dp)
                    .padding(horizontal = 16.dp)
                    .testTag("capture_search_input"),
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 720.dp)
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FlowFilterChip.entries.forEach { chip ->
                    val labelRes = when (chip) {
                        FlowFilterChip.ALL -> R.string.chip_all
                        FlowFilterChip.HTTPS -> R.string.chip_https
                        FlowFilterChip.WEBSOCKET -> R.string.chip_ws
                        FlowFilterChip.ERRORS -> R.string.chip_errors
                        FlowFilterChip.PINNING -> R.string.chip_pinned
                        FlowFilterChip.REWRITTEN -> R.string.chip_rewritten
                    }
                    FilterChip(
                        selected = activeChip == chip,
                        onClick = { viewModel.setFlowFilterChip(chip) },
                        label = { Text(stringResource(labelRes)) },
                        modifier = Modifier.testTag("flow_chip_${chip.name.lowercase()}"),
                    )
                }
            }

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 2.dp, bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(SegmentedGap),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                item(key = "global_capture") {
                    SegmentedSwitchRow(
                        title = stringResource(R.string.global_capture_label),
                        summary = stringResource(R.string.global_capture_summary),
                        checked = prefs.globalCaptureAll,
                        onCheckedChange = viewModel::toggleGlobalCaptureAll,
                        leadingContent = { Icon(Icons.Outlined.Public, contentDescription = null) },
                        index = 0,
                        count = 1,
                        modifier = Modifier
                            .widthIn(max = 720.dp)
                            .padding(bottom = 10.dp)
                            .testTag("global_capture_switch"),
                    )
                }

                if (flows.isEmpty()) {
                    item(key = "empty_capture") {
                        InlineEmptyMessage(
                            title = stringResource(R.string.empty_capture_title),
                            body = stringResource(R.string.empty_capture_body),
                            icon = Icons.Outlined.Http,
                            actionLabel = stringResource(R.string.action_open_setup),
                            onAction = onOpenSetup,
                            modifier = Modifier.widthIn(max = 720.dp),
                        )
                    }
                } else {
                    itemsIndexed(flows, key = { _, f -> f.id }) { index, flow ->
                        val statusColor = when {
                            flow.isPinnedError || flow.statusCode >= 500 -> MaterialTheme.colorScheme.error
                            flow.statusCode >= 400 -> MaterialTheme.colorScheme.tertiary
                            else -> MaterialTheme.colorScheme.secondary
                        }
                        SegmentedListItem(
                            index = index,
                            count = flows.size,
                            onClick = { onOpenFlow(flow.id) },
                            headline = {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    SmallBadge(
                                        text = flow.method,
                                        containerColor = MaterialTheme.colorScheme.primaryContainer,
                                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                    )
                                    Text(
                                        text = flow.host,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f, fill = false),
                                    )
                                    if (flow.isRewritten) {
                                        SmallBadge(
                                            text = "RW",
                                            containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                                            contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                                        )
                                    }
                                }
                            },
                            leadingContent = {
                                AppIconAvatar(
                                    packageName = flow.packageName,
                                    appName = flow.appName,
                                    size = 38.dp,
                                )
                            },
                            supportingContent = {
                                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(
                                        text = flow.path,
                                        style = MonoCodeStyle,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = "${flow.appName} • ${flow.protocol} • ${formatTimestamp(flow.timestamp)}",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            },
                            trailingContent = {
                                Column(horizontalAlignment = Alignment.End) {
                                    Text(
                                        text = if (flow.isPinnedError) "PIN ERR" else flow.statusCode.toString(),
                                        style = MonoCodeStyle,
                                        fontWeight = FontWeight.Bold,
                                        color = statusColor,
                                    )
                                    Text(
                                        text = "${flow.durationMs}ms",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    Text(
                                        text = formatBytes(flow.bytesSent + flow.bytesReceived),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            },
                            modifier = Modifier
                                .widthIn(max = 720.dp)
                                .animatedRow(this)
                                .testTag("flow_item_${flow.id}"),
                        )
                    }
                }
            }
        }
    }
}
