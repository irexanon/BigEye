package com.example.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.daemon.DaemonEvent
import com.example.data.local.TrafficFlowEntity
import com.example.ui.common.encodeHeadersMap
import com.example.ui.common.parseHeadersMap
import com.example.ui.common.prettyPrintBody
import com.example.ui.theme.MonoCodeStyle
import com.example.ui.viewmodel.BigEyeViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RequestComposerSheet(
    initialFlow: TrafficFlowEntity,
    viewModel: BigEyeViewModel,
    onDismiss: () -> Unit,
) {
    val portPart = if ((initialFlow.scheme == "https" && initialFlow.port == 443) ||
        (initialFlow.scheme == "http" && initialFlow.port == 80)
    ) "" else ":${initialFlow.port}"
    val initialUrl = "${initialFlow.scheme}://${initialFlow.host}$portPart${initialFlow.path}"
    val initialHeaders = remember(initialFlow.requestHeadersJson) {
        parseHeadersMap(initialFlow.requestHeadersJson)
            .filterKeys { !it.startsWith(":") && !it.equals("Content-Length", true) }
            .entries
            .joinToString("\n") { "${it.key}: ${it.value}" }
    }

    var method by remember { mutableStateOf(initialFlow.method) }
    var url by remember { mutableStateOf(initialUrl) }
    var headersText by remember { mutableStateOf(initialHeaders) }
    var body by remember { mutableStateOf(initialFlow.requestBody) }

    val replayState by viewModel.replayResult.collectAsStateWithLifecycle()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = stringResource(R.string.composer_title),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedTextField(
                    value = method,
                    onValueChange = { method = it },
                    label = { Text("Method") },
                    singleLine = true,
                    modifier = Modifier.weight(0.32f),
                )
                OutlinedTextField(
                    value = url,
                    onValueChange = { url = it },
                    label = { Text("URL") },
                    singleLine = true,
                    modifier = Modifier.weight(0.68f),
                )
            }

            OutlinedTextField(
                value = headersText,
                onValueChange = { headersText = it },
                label = { Text("Headers (Key: Value per line)") },
                minLines = 3,
                maxLines = 6,
                textStyle = MonoCodeStyle,
                modifier = Modifier.fillMaxWidth(),
            )

            OutlinedTextField(
                value = body,
                onValueChange = { body = it },
                label = { Text("Request Body") },
                minLines = 3,
                maxLines = 6,
                textStyle = MonoCodeStyle,
                modifier = Modifier.fillMaxWidth(),
            )

            Button(
                onClick = { viewModel.replayRequest(method, url, headersText, body) },
                enabled = !replayState.isLoading,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("composer_send_button"),
            ) {
                Text(
                    if (replayState.isLoading) stringResource(R.string.composer_sending)
                    else stringResource(R.string.composer_send)
                )
            }

            if (replayState.statusCode != null || replayState.error != null) {
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                    ),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.composer_response_label),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                        if (replayState.error != null) {
                            Text(
                                text = replayState.error.orEmpty(),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.error,
                            )
                        } else {
                            Text(
                                text = "HTTP ${replayState.statusCode} • ${replayState.durationMs}ms",
                                style = MonoCodeStyle,
                                color = MaterialTheme.colorScheme.secondary,
                                fontWeight = FontWeight.Bold,
                            )
                            Text(
                                text = replayState.headersText,
                                style = MonoCodeStyle,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                text = prettyPrintBody(replayState.bodyText),
                                style = MonoCodeStyle,
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BreakpointInterceptSheet(
    breakpoint: DaemonEvent.BreakpointPaused,
    onContinue: (method: String, path: String, statusCode: Int, headersJson: String, body: String) -> Unit,
    onDrop: () -> Unit,
) {
    val isRequest = breakpoint.phase == "REQUEST"
    val initialHeaders = remember(breakpoint.interceptId) {
        parseHeadersMap(breakpoint.headersJson).entries.joinToString("\n") { "${it.key}: ${it.value}" }
    }
    var method by remember(breakpoint.interceptId) { mutableStateOf(breakpoint.method) }
    var path by remember(breakpoint.interceptId) { mutableStateOf(breakpoint.path) }
    var statusText by remember(breakpoint.interceptId) { mutableStateOf(breakpoint.statusCode.toString()) }
    var headersText by remember(breakpoint.interceptId) { mutableStateOf(initialHeaders) }
    var body by remember(breakpoint.interceptId) { mutableStateOf(breakpoint.body) }

    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDrop,
        sheetState = sheetState,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = stringResource(R.string.breakpoint_title),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = if (isRequest) stringResource(R.string.breakpoint_phase_req)
                else stringResource(R.string.breakpoint_phase_res),
                style = MonoCodeStyle,
                color = MaterialTheme.colorScheme.tertiary,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = "${breakpoint.scheme}://${breakpoint.host}:${breakpoint.port}",
                style = MonoCodeStyle,
            )

            if (isRequest) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedTextField(
                        value = method,
                        onValueChange = { method = it },
                        label = { Text("Method") },
                        singleLine = true,
                        modifier = Modifier.weight(0.32f),
                    )
                    OutlinedTextField(
                        value = path,
                        onValueChange = { path = it },
                        label = { Text("Path") },
                        singleLine = true,
                        modifier = Modifier.weight(0.68f),
                    )
                }
            } else {
                OutlinedTextField(
                    value = statusText,
                    onValueChange = { statusText = it },
                    label = { Text("Status Code") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            OutlinedTextField(
                value = headersText,
                onValueChange = { headersText = it },
                label = { Text("Headers") },
                minLines = 3,
                maxLines = 5,
                textStyle = MonoCodeStyle,
                modifier = Modifier.fillMaxWidth(),
            )

            OutlinedTextField(
                value = body,
                onValueChange = { body = it },
                label = { Text("Body") },
                minLines = 3,
                maxLines = 6,
                textStyle = MonoCodeStyle,
                modifier = Modifier.fillMaxWidth(),
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedButton(
                    onClick = onDrop,
                    colors = ButtonDefaults.outlinedButtonColors(
                        contentColor = MaterialTheme.colorScheme.error,
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("breakpoint_drop_button"),
                ) {
                    Text(stringResource(R.string.breakpoint_drop))
                }
                Button(
                    onClick = {
                        val map = LinkedHashMap<String, String>()
                        for (line in headersText.lines()) {
                            val idx = line.indexOf(':')
                            if (idx > 0) {
                                map[line.substring(0, idx).trim()] = line.substring(idx + 1).trim()
                            }
                        }
                        onContinue(
                            method,
                            path,
                            statusText.toIntOrNull() ?: 200,
                            encodeHeadersMap(map),
                            body,
                        )
                    },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("breakpoint_continue_button"),
                ) {
                    Text(stringResource(R.string.breakpoint_continue))
                }
            }
        }
    }
}
