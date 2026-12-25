package com.example.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.PrivacyTip
import androidx.compose.material.icons.outlined.Replay
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.AssistChip
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.capture.ExportFormat
import com.example.data.local.TrafficFlowEntity
import com.example.privacy.PiiDetector
import com.example.ui.common.AlertContainerShape
import com.example.ui.common.BigEyeFlexibleTopBar
import com.example.ui.common.BigEyeLoadingIndicator
import com.example.ui.common.BigEyeMotion
import com.example.ui.common.BigEyeSearchBar
import com.example.ui.common.ConnectedButtonGroup
import com.example.ui.common.ExpressiveShapeKind
import com.example.ui.common.InlineEmptyMessage
import com.example.ui.common.SectionHeader
import com.example.ui.common.SegmentedGap
import com.example.ui.common.SegmentedListItem
import com.example.ui.common.SensitiveExportWarningDialog
import com.example.ui.common.ShapedIcon
import com.example.ui.common.SmallBadge
import com.example.ui.common.SplitExportButton
import com.example.ui.common.buildCurlCommand
import com.example.ui.common.formatBytes
import com.example.ui.common.formatDateTime
import com.example.ui.common.parseHeadersList
import com.example.ui.common.prettyPrintBody
import com.example.ui.common.toHexDump
import com.example.ui.theme.MonoCodeStyle
import com.example.ui.theme.TabularStatStyle
import com.example.ui.viewmodel.FlowDetailViewModel
import com.example.ui.viewmodel.ReplayResultState

private enum class FlowBodyTab {
    SUMMARY,
    REQUEST,
    RESPONSE,
}

private enum class BodyRenderMode {
    PRETTY,
    RAW,
    HEX,
}

private sealed interface FlowLoadState {
    data object Loading : FlowLoadState
    data object NotFound : FlowLoadState
    data class Loaded(val flow: TrafficFlowEntity) : FlowLoadState
}

@Composable
fun FlowDetailScreen(
    flowId: Long,
    viewModel: FlowDetailViewModel,
    onBack: () -> Unit,
) {
    val flowState by remember(flowId, viewModel) {
        viewModel.observeFlow(flowId).map { entity ->
            if (entity == null) FlowLoadState.NotFound else FlowLoadState.Loaded(entity)
        }
    }.collectAsStateWithLifecycle(initialValue = FlowLoadState.Loading)
    val replayState by viewModel.replayResult.collectAsStateWithLifecycle()
    val context = LocalContext.current

    val flow = when (val loaded = flowState) {
        FlowLoadState.Loading -> {
            FlowDetailLoadingState(onBack = onBack)
            return
        }
        FlowLoadState.NotFound -> {
            FlowDetailEmptyState(onBack = onBack)
            return
        }
        is FlowLoadState.Loaded -> loaded.flow
    }

    val fullRequestBody by produceState(
        initialValue = flow.requestBody,
        flow.id,
        flow.requestBody,
        flow.requestBodyFile,
    ) {
        value = if (flow.requestBodyFile.isBlank()) {
            flow.requestBody
        } else {
            viewModel.loadFullBody(flow.requestBody, flow.requestBodyFile)
        }
    }

    val fullResponseBody by produceState(
        initialValue = flow.responseBody,
        flow.id,
        flow.responseBody,
        flow.responseBodyFile,
    ) {
        value = if (flow.responseBodyFile.isBlank()) {
            flow.responseBody
        } else {
            viewModel.loadFullBody(flow.responseBody, flow.responseBodyFile)
        }
    }

    FlowDetailContent(
        flow = flow,
        fullRequestBody = fullRequestBody,
        fullResponseBody = fullResponseBody,
        replayResult = replayState,
        onResetReplay = viewModel::resetReplayResult,
        onSendReplay = viewModel::replayRequest,
        onExport = { fmt -> viewModel.exportCaptures(context, fmt, flow) },
        onBack = onBack,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FlowDetailLoadingState(onBack: () -> Unit) {
    Scaffold(
        topBar = {
            BigEyeFlexibleTopBar(
                title = { Text(stringResource(R.string.flow_detail_title)) },
                compact = true,
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("flow_detail_back")) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = stringResource(R.string.cd_back))
                    }
                },
            )
        },
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                BigEyeLoadingIndicator()
                Text(
                    text = stringResource(R.string.loading_flow_title),
                    style = MaterialTheme.typography.titleMedium,
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FlowDetailEmptyState(onBack: () -> Unit) {
    Scaffold(
        topBar = {
            BigEyeFlexibleTopBar(
                title = { Text(stringResource(R.string.flow_detail_title)) },
                compact = true,
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("flow_detail_back")) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = stringResource(R.string.cd_back))
                    }
                },
            )
        },
    ) { padding ->
        InlineEmptyMessage(
            title = stringResource(R.string.activity_select_detail_title),
            body = stringResource(R.string.activity_select_detail_body),
            modifier = Modifier.padding(padding),
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun FlowDetailContent(
    flow: TrafficFlowEntity,
    fullRequestBody: String,
    fullResponseBody: String,
    replayResult: ReplayResultState,
    onResetReplay: () -> Unit,
    onSendReplay: (method: String, url: String, headersText: String, body: String) -> Unit,
    onExport: (ExportFormat) -> Unit,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()

    var selectedTab by remember { mutableStateOf(FlowBodyTab.SUMMARY) }
    var renderMode by remember { mutableStateOf(BodyRenderMode.PRETTY) }
    var bodySearch by remember { mutableStateOf("") }
    var showComposer by remember { mutableStateOf(false) }
    var pendingExportFormat by remember { mutableStateOf<ExportFormat?>(null) }
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val copiedMsg = stringResource(R.string.flow_copied_curl)
    val curlClipboardLabel = stringResource(R.string.clipboard_label_curl)
    var curlCopied by remember { mutableStateOf(false) }

    LaunchedEffect(curlCopied) {
        if (curlCopied) {
            delay(2000L)
            curlCopied = false
        }
    }

    val copyCurlAction: () -> Unit = {
        val curl = buildCurlCommand(flow.copy(requestBody = fullRequestBody))
        val cm = context.getSystemService(ClipboardManager::class.java)
        cm?.setPrimaryClip(ClipData.newPlainText(curlClipboardLabel, curl))
        curlCopied = true
        scope.launch {
            snackbarHostState.currentSnackbarData?.dismiss()
            snackbarHostState.showSnackbar(copiedMsg)
        }
    }

    val requestHeaders = remember(flow.requestHeadersJson) { parseHeadersList(flow.requestHeadersJson) }
    val responseHeaders = remember(flow.responseHeadersJson) { parseHeadersList(flow.responseHeadersJson) }
    val piiCategories = remember(flow.piiTagsCsv) { PiiDetector.parseCategoriesCsv(flow.piiTagsCsv) }

    val portSuffix = if ((flow.scheme == "https" && flow.port == 443) || (flow.scheme == "http" && flow.port == 80)) {
        ""
    } else {
        ":${flow.port}"
    }
    val fullUrl = "${flow.scheme}://${flow.host}$portSuffix${flow.path}"

    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        topBar = {
            BigEyeFlexibleTopBar(
                title = { Text(flow.appName, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                subtitle = "${flow.method} ${flow.host}",
                compact = true,
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("flow_detail_back")) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = stringResource(R.string.cd_back))
                    }
                },
                actions = {
                    IconButton(
                        onClick = copyCurlAction,
                        modifier = Modifier.testTag("flow_copy_curl_button"),
                    ) {
                        Icon(Icons.Outlined.ContentCopy, contentDescription = stringResource(R.string.action_copy_curl))
                    }
                    IconButton(
                        onClick = {
                            onResetReplay()
                            showComposer = true
                        },
                        modifier = Modifier.testTag("flow_replay_button"),
                    ) {
                        Icon(Icons.Outlined.Replay, contentDescription = stringResource(R.string.action_repeat))
                    }
                },
                scrollBehavior = scrollBehavior,
            )
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 36.dp),
            verticalArrangement = Arrangement.spacedBy(SegmentedGap),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            item(key = "flow_hero") {
                Surface(
                    shape = MaterialTheme.shapes.extraLarge,
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 720.dp)
                        .padding(bottom = 8.dp),
                ) {
                    Column(
                        modifier = Modifier.padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = stringResource(R.string.flow_hero_sent, formatBytes(flow.bytesSent)),
                                style = MaterialTheme.typography.displayMedium,
                                color = MaterialTheme.colorScheme.tertiary,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("flow_hero_headline"),
                            )
                            SmallBadge(
                                text = if (flow.isPinnedError) "PIN" else flow.statusCode.toString(),
                                containerColor = if (flow.isPinnedError || flow.statusCode >= 400) {
                                    MaterialTheme.colorScheme.errorContainer
                                } else {
                                    MaterialTheme.colorScheme.primaryContainer
                                },
                                contentColor = if (flow.isPinnedError || flow.statusCode >= 400) {
                                    MaterialTheme.colorScheme.onErrorContainer
                                } else {
                                    MaterialTheme.colorScheme.onPrimaryContainer
                                },
                            )
                        }

                        SelectionContainer {
                            Text(
                                text = "${flow.method} $fullUrl",
                                style = MonoCodeStyle,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "↓ ${formatBytes(flow.bytesReceived)} • ${flow.durationMs} ms",
                                style = TabularStatStyle,
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.SemiBold,
                            )
                            SplitExportButton(
                                onSelectFormat = { pendingExportFormat = it },
                                testTag = "flow_export_button",
                            )
                        }
                    }
                }
            }

            if (flow.isPinnedError) {
                item(key = "pinning_banner") {
                    Surface(
                        shape = AlertContainerShape,
                        color = MaterialTheme.colorScheme.errorContainer,
                        contentColor = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier
                            .fillMaxWidth()
                            .widthIn(max = 720.dp)
                            .padding(bottom = 8.dp),
                    ) {
                        Row(
                            modifier = Modifier.padding(16.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.Top,
                        ) {
                            ShapedIcon(
                                icon = Icons.Outlined.WarningAmber,
                                shapeKind = ExpressiveShapeKind.COOKIE_9,
                                containerColor = MaterialTheme.colorScheme.error,
                                contentColor = MaterialTheme.colorScheme.onError,
                            )
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(
                                    text = stringResource(R.string.flow_pinning_alert_title),
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                )
                                Text(
                                    text = stringResource(R.string.flow_pinning_alert_body),
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                        }
                    }
                }
            }

            if (piiCategories.isNotEmpty()) {
                item(key = "pii_alert") {
                    Surface(
                        shape = AlertContainerShape,
                        color = MaterialTheme.colorScheme.tertiaryContainer,
                        contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                        modifier = Modifier
                            .fillMaxWidth()
                            .widthIn(max = 720.dp)
                            .padding(bottom = 8.dp)
                            .testTag("flow_pii_alert_card"),
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                ShapedIcon(
                                    icon = Icons.Outlined.PrivacyTip,
                                    shapeKind = ExpressiveShapeKind.COOKIE_9,
                                    containerColor = MaterialTheme.colorScheme.tertiary,
                                    contentColor = MaterialTheme.colorScheme.onTertiary,
                                )
                                Text(
                                    text = stringResource(R.string.flow_section_pii),
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                )
                            }
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                piiCategories.forEach { cat ->
                                    AssistChip(
                                        onClick = { selectedTab = FlowBodyTab.REQUEST },
                                        label = { Text(cat.label) },
                                    )
                                }
                            }
                        }
                    }
                }
            }

            item(key = "flow_tabs") {
                ConnectedButtonGroup(
                    options = listOf(
                        FlowBodyTab.SUMMARY to stringResource(R.string.tab_overview),
                        FlowBodyTab.REQUEST to stringResource(R.string.tab_request),
                        FlowBodyTab.RESPONSE to stringResource(R.string.tab_response),
                    ),
                    selected = selectedTab,
                    onSelect = { selectedTab = it },
                    testTagPrefix = "flow_tab",
                    modifier = Modifier
                        .widthIn(max = 720.dp)
                        .padding(vertical = 4.dp),
                )
            }

            when (selectedTab) {
                FlowBodyTab.SUMMARY -> {
                    item(key = "meta_group") {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .widthIn(max = 720.dp),
                            verticalArrangement = Arrangement.spacedBy(SegmentedGap),
                        ) {
                            SegmentedListItem(
                                index = 0,
                                count = 3,
                                headline = { Text(stringResource(R.string.flow_section_when)) },
                                supportingContent = {
                                    val screenLabel = stringResource(
                                        if (flow.screenOn) R.string.flow_screen_on else R.string.flow_screen_off
                                    )
                                    val fgLabel = stringResource(
                                        if (flow.isForeground) R.string.flow_foreground else R.string.flow_background
                                    )
                                    Text("${formatDateTime(flow.timestamp)} • $screenLabel • $fgLabel")
                                },
                            )
                            SegmentedListItem(
                                index = 1,
                                count = 3,
                                headline = { Text(stringResource(R.string.flow_section_connection)) },
                                supportingContent = {
                                    val enc = if (flow.isEncrypted) {
                                        stringResource(R.string.flow_encrypted_status, flow.tlsStatus)
                                    } else {
                                        stringResource(R.string.flow_unencrypted_status)
                                    }
                                    Text(stringResource(R.string.flow_connection_summary, flow.protocol, enc, flow.networkType))
                                },
                            )
                            SegmentedListItem(
                                index = 2,
                                count = 3,
                                headline = { Text(stringResource(R.string.flow_section_reply)) },
                                supportingContent = {
                                    val ct = flow.contentType.ifBlank { stringResource(R.string.flow_unknown_content_type) }
                                    Text(stringResource(R.string.flow_reply_summary, flow.statusCode, flow.durationMs, ct))
                                },
                            )
                        }
                    }
                }

                FlowBodyTab.REQUEST, FlowBodyTab.RESPONSE -> {
                    val isReq = selectedTab == FlowBodyTab.REQUEST
                    val headers = if (isReq) requestHeaders else responseHeaders
                    val rawBody = if (isReq) fullRequestBody else fullResponseBody

                    item(key = "body_controls") {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .widthIn(max = 720.dp)
                                .padding(vertical = 4.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            BigEyeSearchBar(
                                query = bodySearch,
                                onQueryChange = { bodySearch = it },
                                placeholder = stringResource(R.string.flow_body_search_hint),
                                testTag = "flow_body_search",
                            )
                            ConnectedButtonGroup(
                                options = listOf(
                                    BodyRenderMode.PRETTY to stringResource(R.string.view_pretty),
                                    BodyRenderMode.RAW to stringResource(R.string.view_raw),
                                    BodyRenderMode.HEX to stringResource(R.string.view_hex),
                                ),
                                selected = renderMode,
                                onSelect = { renderMode = it },
                                testTagPrefix = "body_mode",
                            )
                        }
                    }

                    item(key = "headers_section") {
                        SectionHeader(
                            title = stringResource(R.string.flow_section_headers),
                            trailing = "${headers.size}",
                            modifier = Modifier.widthIn(max = 720.dp),
                        )
                    }

                    item(key = "headers_card") {
                        val headerText = remember(headers) {
                            headers.joinToString("\n") { "${it.first}: ${it.second}" }
                        }
                        val highlightedHeaders = highlightPiiAndSearch(
                            text = headerText.ifBlank { stringResource(R.string.flow_headers_none) },
                            search = bodySearch,
                            piiHighlightBg = MaterialTheme.colorScheme.tertiaryContainer,
                            piiHighlightFg = MaterialTheme.colorScheme.onTertiaryContainer,
                            searchHighlightBg = MaterialTheme.colorScheme.primaryContainer,
                            searchHighlightFg = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                        Surface(
                            shape = MaterialTheme.shapes.large,
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            modifier = Modifier
                                .fillMaxWidth()
                                .widthIn(max = 720.dp)
                                .animateContentSize(BigEyeMotion.spatialSpec()),
                        ) {
                            SelectionContainer {
                                Text(
                                    text = highlightedHeaders,
                                    style = MonoCodeStyle,
                                    modifier = Modifier.padding(14.dp),
                                )
                            }
                        }
                    }

                    item(key = "payload_section") {
                        SectionHeader(
                            title = stringResource(R.string.flow_section_body),
                            trailing = formatBytes(rawBody.length.toLong()),
                            modifier = Modifier
                                .widthIn(max = 720.dp)
                                .padding(top = 6.dp),
                        )
                    }

                    item(key = "payload_card") {
                        val rendered = remember(rawBody, renderMode) {
                            when (renderMode) {
                                BodyRenderMode.PRETTY -> prettyPrintBody(rawBody)
                                BodyRenderMode.RAW -> rawBody
                                BodyRenderMode.HEX -> toHexDump(rawBody)
                            }
                        }
                        val highlightedBody = highlightPiiAndSearch(
                            text = rendered.ifBlank { stringResource(R.string.flow_body_empty) },
                            search = bodySearch,
                            piiHighlightBg = MaterialTheme.colorScheme.tertiaryContainer,
                            piiHighlightFg = MaterialTheme.colorScheme.onTertiaryContainer,
                            searchHighlightBg = MaterialTheme.colorScheme.primaryContainer,
                            searchHighlightFg = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                        Surface(
                            shape = MaterialTheme.shapes.large,
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            modifier = Modifier
                                .fillMaxWidth()
                                .widthIn(max = 720.dp)
                                .animateContentSize(BigEyeMotion.spatialSpec())
                                .testTag("flow_payload_box"),
                        ) {
                            SelectionContainer {
                                Text(
                                    text = highlightedBody,
                                    style = MonoCodeStyle,
                                    modifier = Modifier.padding(14.dp),
                                )
                            }
                        }
                    }
                }
            }

            item(key = "quick_actions") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 720.dp)
                        .padding(top = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    FilledTonalButton(
                        onClick = copyCurlAction,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("flow_quick_copy_curl_button"),
                    ) {
                        Icon(Icons.Outlined.ContentCopy, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            if (curlCopied) stringResource(R.string.flow_copied_curl)
                            else stringResource(R.string.action_copy_curl)
                        )
                    }
                    FilledTonalButton(
                        onClick = {
                            onResetReplay()
                            showComposer = true
                        },
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp),
                    ) {
                        Icon(Icons.Outlined.Replay, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.action_repeat))
                    }
                }
            }
        }
    }

    if (showComposer) {
        RequestComposerSheet(
            initialFlow = flow.copy(requestBody = fullRequestBody),
            replayState = replayResult,
            onSendReplay = onSendReplay,
            onDismiss = { showComposer = false },
        )
    }

    pendingExportFormat?.let { fmt ->
        SensitiveExportWarningDialog(
            format = fmt,
            onConfirm = {
                pendingExportFormat = null
                onExport(fmt)
            },
            onDismiss = { pendingExportFormat = null },
        )
    }
}

@Composable
private fun highlightPiiAndSearch(
    text: String,
    search: String,
    piiHighlightBg: Color,
    piiHighlightFg: Color,
    searchHighlightBg: Color,
    searchHighlightFg: Color,
): AnnotatedString {
    val piiMatches = remember(text) { PiiDetector.scan(text) }
    val q = search.trim()
    return remember(text, piiMatches, q, piiHighlightBg, searchHighlightBg) {
        buildAnnotatedString {
            append(text)
            for (m in piiMatches) {
                val start = m.startIndex.coerceIn(0, text.length)
                val end = m.endIndex.coerceIn(start, text.length)
                if (end > start) {
                    addStyle(
                        SpanStyle(
                            background = piiHighlightBg,
                            color = piiHighlightFg,
                            fontWeight = FontWeight.Bold,
                        ),
                        start = start,
                        end = end,
                    )
                }
            }
            if (q.isNotEmpty()) {
                var idx = text.indexOf(q, ignoreCase = true)
                var count = 0
                while (idx >= 0 && count < 64) {
                    val end = (idx + q.length).coerceAtMost(text.length)
                    addStyle(
                        SpanStyle(
                            background = searchHighlightBg,
                            color = searchHighlightFg,
                            fontWeight = FontWeight.Bold,
                        ),
                        start = idx,
                        end = end,
                    )
                    idx = text.indexOf(q, startIndex = end, ignoreCase = true)
                    count++
                }
            }
        }
    }
}
