package com.example.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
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
import com.example.R
import com.example.daemon.DaemonEvent
import com.example.data.local.TrafficFlowEntity
import com.example.ui.common.encodeHeadersList
import com.example.ui.common.parseHeadersList
import com.example.ui.common.prettyPrintBody
import com.example.ui.theme.MonoCodeStyle
import com.example.ui.viewmodel.ReplayResultState

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RequestComposerSheet(
    initialFlow: TrafficFlowEntity,
    replayState: ReplayResultState,
    onSendReplay: (method: String, url: String, headersText: String, body: String) -> Unit,
    onDismiss: () -> Unit,
) {
    val portPart = if ((initialFlow.scheme == "https" && initialFlow.port == 443) ||
        (initialFlow.scheme == "http" && initialFlow.port == 80)
    ) "" else ":${initialFlow.port}"
    val initialUrl = "${initialFlow.scheme}://${initialFlow.host}$portPart${initialFlow.path}"
    val initialHeaders = remember(initialFlow.requestHeadersJson) {
        parseHeadersList(initialFlow.requestHeadersJson)
            .filter { !it.first.startsWith(":") && !it.first.equals("Content-Length", true) }
            .joinToString("\n") { "${it.first}: ${it.second}" }
    }

    var method by remember { mutableStateOf(initialFlow.method) }
    var url by remember { mutableStateOf(initialUrl) }
    var headersText by remember { mutableStateOf(initialHeaders) }
    var body by remember { mutableStateOf(initialFlow.requestBody) }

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
                    label = { Text(stringResource(R.string.composer_field_method)) },
                    singleLine = true,
                    modifier = Modifier.weight(0.32f),
                )
                OutlinedTextField(
                    value = url,
                    onValueChange = { url = it },
                    label = { Text(stringResource(R.string.composer_field_url)) },
                    singleLine = true,
                    modifier = Modifier.weight(0.68f),
                )
            }

            OutlinedTextField(
                value = headersText,
                onValueChange = { headersText = it },
                label = { Text(stringResource(R.string.composer_field_headers)) },
                minLines = 3,
                maxLines = 6,
                textStyle = MonoCodeStyle,
                modifier = Modifier.fillMaxWidth(),
            )

            OutlinedTextField(
                value = body,
                onValueChange = { body = it },
                label = { Text(stringResource(R.string.composer_field_body)) },
                minLines = 3,
                maxLines = 6,
                textStyle = MonoCodeStyle,
                modifier = Modifier.fillMaxWidth(),
            )

            Button(
                onClick = { onSendReplay(method, url, headersText, body) },
                enabled = !replayState.isLoading,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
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
                                color = MaterialTheme.colorScheme.primary,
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
        parseHeadersList(breakpoint.headersJson).joinToString("\n") { "${it.first}: ${it.second}" }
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
                        label = { Text(stringResource(R.string.composer_field_method)) },
                        singleLine = true,
                        modifier = Modifier.weight(0.32f),
                    )
                    OutlinedTextField(
                        value = path,
                        onValueChange = { path = it },
                        label = { Text(stringResource(R.string.breakpoint_field_path)) },
                        singleLine = true,
                        modifier = Modifier.weight(0.68f),
                    )
                }
            } else {
                OutlinedTextField(
                    value = statusText,
                    onValueChange = { statusText = it },
                    label = { Text(stringResource(R.string.breakpoint_field_status)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            OutlinedTextField(
                value = headersText,
                onValueChange = { headersText = it },
                label = { Text(stringResource(R.string.breakpoint_field_headers)) },
                minLines = 3,
                maxLines = 5,
                textStyle = MonoCodeStyle,
                modifier = Modifier.fillMaxWidth(),
            )

            OutlinedTextField(
                value = body,
                onValueChange = { body = it },
                label = { Text(stringResource(R.string.breakpoint_field_body)) },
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
                        .heightIn(min = 48.dp)
                        .testTag("breakpoint_drop_button"),
                ) {
                    Text(stringResource(R.string.breakpoint_drop))
                }
                Button(
                    onClick = {
                        // Preserve multi-value headers (e.g., multiple Set-Cookie entries)
                        val pairs = headersText.lines().mapNotNull { line ->
                            val idx = line.indexOf(':')
                            if (idx > 0) line.substring(0, idx).trim() to line.substring(idx + 1).trim()
                            else null
                        }
                        onContinue(
                            method,
                            path,
                            statusText.toIntOrNull() ?: 200,
                            encodeHeadersList(pairs),
                            body,
                        )
                    },
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("breakpoint_continue_button"),
                ) {
                    Text(stringResource(R.string.breakpoint_continue))
                }
            }
        }
    }
}
