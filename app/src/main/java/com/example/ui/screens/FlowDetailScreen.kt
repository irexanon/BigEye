package com.example.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Replay
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.data.local.TrafficFlowEntity
import com.example.ui.common.BigEyeFlexibleTopBar
import com.example.ui.common.SectionHeader
import com.example.ui.common.SegmentedGap
import com.example.ui.common.SegmentedListItem
import com.example.ui.common.buildCurlCommand
import com.example.ui.common.buildHarJson
import com.example.ui.common.formatBytes
import com.example.ui.common.formatTimestamp
import com.example.ui.common.parseHeadersMap
import com.example.ui.common.prettyPrintBody
import com.example.ui.common.toHexDump
import com.example.ui.theme.MonoCodeStyle
import com.example.ui.viewmodel.BigEyeViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FlowDetailScreen(
    flowId: Long,
    viewModel: BigEyeViewModel,
    onBack: () -> Unit,
) {
    val flowState by viewModel.observeFlowById(flowId).collectAsStateWithLifecycle(initialValue = null)
    val context = LocalContext.current
    var selectedTab by remember { mutableIntStateOf(0) }
    var showComposer by remember { mutableStateOf(false) }
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()

    val flow = flowState

    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        topBar = {
            BigEyeFlexibleTopBar(
                title = {
                    Text(
                        text = flow?.let { "${it.method} ${it.host}" } ?: stringResource(R.string.flow_detail_title),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                subtitle = flow?.let { "${it.appName} • ${it.protocol} • ${it.statusCode}" },
                compact = true,
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("flow_detail_back")) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                            contentDescription = stringResource(R.string.cd_back),
                        )
                    }
                },
                actions = {
                    if (flow != null) {
                        IconButton(
                            onClick = { showComposer = true },
                            modifier = Modifier.testTag("repeat_flow_button"),
                        ) {
                            Icon(Icons.Outlined.Replay, contentDescription = stringResource(R.string.action_repeat))
                        }
                        IconButton(
                            onClick = {
                                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                cm.setPrimaryClip(ClipData.newPlainText("cURL", buildCurlCommand(flow)))
                            },
                            modifier = Modifier.testTag("copy_curl_button"),
                        ) {
                            Icon(Icons.Outlined.ContentCopy, contentDescription = stringResource(R.string.action_copy_curl))
                        }
                        IconButton(
                            onClick = {
                                val har = buildHarJson(listOf(flow))
                                val intent = Intent(Intent.ACTION_SEND).apply {
                                    type = "application/json"
                                    putExtra(Intent.EXTRA_TEXT, har)
                                }
                                context.startActivity(Intent.createChooser(intent, "Share HAR"))
                            },
                            modifier = Modifier.testTag("share_har_button"),
                        ) {
                            Icon(Icons.Outlined.Share, contentDescription = stringResource(R.string.action_export_har))
                        }
                    }
                },
                scrollBehavior = scrollBehavior,
            )
        },
    ) { padding ->
        if (flow == null) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .padding(24.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(text = "Flow #$flowId unavailable", style = MaterialTheme.typography.titleMedium)
            }
            return@Scaffold
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            val tabs = listOf(
                stringResource(R.string.tab_overview),
                stringResource(R.string.tab_request),
                stringResource(R.string.tab_response),
                stringResource(R.string.tab_timing),
            )
            PrimaryTabRow(
                selectedTabIndex = selectedTab,
                containerColor = MaterialTheme.colorScheme.surfaceContainer,
            ) {
                tabs.forEachIndexed { idx, title ->
                    Tab(
                        selected = selectedTab == idx,
                        onClick = { selectedTab = idx },
                        text = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    )
                }
            }

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(SegmentedGap),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                if (flow.isPinnedError) {
                    item(key = "pin_alert") {
                        Card(
                            modifier = Modifier
                                .fillMaxWidth()
                                .widthIn(max = 720.dp)
                                .padding(bottom = 10.dp),
                            shape = MaterialTheme.shapes.large,
                            colors = CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.errorContainer,
                                contentColor = MaterialTheme.colorScheme.onErrorContainer,
                            ),
                        ) {
                            Row(
                                modifier = Modifier.padding(16.dp),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Icon(Icons.Outlined.WarningAmber, contentDescription = null)
                                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text(
                                        text = stringResource(R.string.pinning_warning_title),
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold,
                                    )
                                    Text(
                                        text = stringResource(R.string.pinning_warning_body),
                                        style = MaterialTheme.typography.bodyMedium,
                                    )
                                }
                            }
                        }
                    }
                }

                when (selectedTab) {
                    0 -> item(key = "overview") { FlowOverviewTab(flow = flow) }
                    1 -> item(key = "req") { HttpMessageViewer(headersJson = flow.requestHeadersJson, body = flow.requestBody) }
                    2 -> item(key = "res") { HttpMessageViewer(headersJson = flow.responseHeadersJson, body = flow.responseBody) }
                    3 -> item(key = "timing") { FlowTimingTab(flow = flow) }
                }
            }
        }
    }

    if (showComposer && flow != null) {
        RequestComposerSheet(
            initialFlow = flow,
            viewModel = viewModel,
            onDismiss = {
                viewModel.resetReplayResult()
                showComposer = false
            },
        )
    }
}

@Composable
private fun FlowOverviewTab(flow: TrafficFlowEntity) {
    val rows = listOf(
        "URL" to "${flow.scheme}://${flow.host}:${flow.port}${flow.path}",
        "Application" to "${flow.appName} (${flow.packageName})",
        "UID" to flow.uid.toString(),
        "Method / Status" to "${flow.method} -> ${flow.statusCode}",
        "Protocol / TLS" to "${flow.protocol} (${flow.tlsStatus})",
        "Content-Type" to flow.contentType.ifBlank { "—" },
        "Traffic Size" to "↑ ${formatBytes(flow.bytesSent)} • ↓ ${formatBytes(flow.bytesReceived)}",
        "Timestamp" to formatTimestamp(flow.timestamp),
    )
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .widthIn(max = 720.dp),
        verticalArrangement = Arrangement.spacedBy(SegmentedGap),
    ) {
        rows.forEachIndexed { idx, (label, value) ->
            SegmentedListItem(
                index = idx,
                count = rows.size,
                headline = { Text(label, style = MaterialTheme.typography.labelLarge) },
                supportingContent = { Text(value, style = MonoCodeStyle) },
            )
        }
    }
}

@Composable
private fun HttpMessageViewer(
    headersJson: String,
    body: String,
) {
    var bodyMode by remember { mutableIntStateOf(0) }
    val headers = remember(headersJson) { parseHeadersMap(headersJson).entries.toList() }
    val displayBody = remember(body, bodyMode) {
        when (bodyMode) {
            0 -> prettyPrintBody(body)
            1 -> body.ifEmpty { "(empty body)" }
            else -> toHexDump(body)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .widthIn(max = 720.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        SectionHeader(title = "Headers (${headers.size})")

        if (headers.isEmpty()) {
            SegmentedListItem(
                index = 0,
                count = 1,
                headline = { Text("(no headers)", style = MonoCodeStyle) },
            )
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(SegmentedGap)) {
                headers.forEachIndexed { idx, entry ->
                    SegmentedListItem(
                        index = idx,
                        count = headers.size,
                        headline = { Text(entry.key, style = MaterialTheme.typography.labelLarge) },
                        supportingContent = { Text(entry.value, style = MonoCodeStyle) },
                    )
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "Payload",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary,
            )
            val modes = listOf(
                stringResource(R.string.view_pretty),
                stringResource(R.string.view_raw),
                stringResource(R.string.view_hex),
            )
            SingleChoiceSegmentedButtonRow {
                modes.forEachIndexed { idx, label ->
                    SegmentedButton(
                        selected = bodyMode == idx,
                        onClick = { bodyMode = idx },
                        shape = SegmentedButtonDefaults.itemShape(index = idx, count = modes.size),
                    ) {
                        Text(label, maxLines = 1)
                    }
                }
            }
        }

        Surface(
            shape = MaterialTheme.shapes.large,
            color = MaterialTheme.colorScheme.surfaceContainerLowest,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(
                text = displayBody,
                style = MonoCodeStyle,
                modifier = Modifier.padding(16.dp),
            )
        }
    }
}

@Composable
private fun FlowTimingTab(flow: TrafficFlowEntity) {
    val rows = listOf(
        "Total Round-Trip" to "${flow.durationMs} ms",
        "Captured At" to formatTimestamp(flow.timestamp),
        "Uploaded Bytes" to formatBytes(flow.bytesSent),
        "Downloaded Bytes" to formatBytes(flow.bytesReceived),
        "Rewritten by Rule" to if (flow.isRewritten) "Yes" else "No",
    )
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .widthIn(max = 720.dp),
        verticalArrangement = Arrangement.spacedBy(SegmentedGap),
    ) {
        rows.forEachIndexed { idx, (label, value) ->
            SegmentedListItem(
                index = idx,
                count = rows.size,
                headline = { Text(label, style = MaterialTheme.typography.labelLarge) },
                supportingContent = { Text(value, style = MonoCodeStyle) },
            )
        }
    }
}
