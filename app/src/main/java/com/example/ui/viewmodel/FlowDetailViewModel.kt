package com.example.ui.viewmodel

import android.content.Context
import android.os.Process
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.BigEyeContainer
import com.example.R
import com.example.capture.ExportFormat
import com.example.capture.ExportManager
import com.example.data.local.TrafficFlowEntity
import com.example.ui.common.encodeHeadersList
import com.example.util.runSuspendCatching
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

class FlowDetailViewModel(private val container: BigEyeContainer) : ViewModel() {

    private val dao = container.dao
    private val bodyFileStore = container.bodyFileStore
    private val rootShell = container.rootShell

    private val _replayResult = MutableStateFlow(ReplayResultState())
    val replayResult: StateFlow<ReplayResultState> = _replayResult.asStateFlow()

    fun observeFlow(flowId: Long): Flow<TrafficFlowEntity?> = dao.observeFlowById(flowId)

    suspend fun loadFullBody(inlineBody: String, fileRef: String): String = withContext(Dispatchers.IO) {
        bodyFileStore.readFullBody(inlineBody, fileRef)
    }

    fun resetReplayResult() {
        _replayResult.value = ReplayResultState()
    }

    fun replayRequest(
        method: String,
        url: String,
        headersText: String,
        body: String,
    ) {
        viewModelScope.launch {
            _replayResult.value = ReplayResultState(isLoading = true)
            val start = System.currentTimeMillis()
            val result = withContext(Dispatchers.IO) {
                runSuspendCatching {
                    val headerPairs = headersText.lines().mapNotNull { line ->
                        val idx = line.indexOf(':')
                        if (idx <= 0) null
                        else line.substring(0, idx).trim() to line.substring(idx + 1).trim()
                    }.filter { it.first.isNotEmpty() }
                    val ct = headerPairs.firstOrNull { it.first.equals("Content-Type", true) }?.second
                    val requiresBody = method.uppercase() in setOf("POST", "PUT", "PATCH", "DELETE")
                    val reqBody = when {
                        body.isNotEmpty() -> body.toRequestBody(ct?.toMediaTypeOrNull())
                        requiresBody -> ByteArray(0).toRequestBody(ct?.toMediaTypeOrNull())
                        else -> null
                    }
                    val builder = Request.Builder().url(url.trim()).method(method.uppercase(), reqBody)
                    for ((k, v) in headerPairs) {
                        if (!k.equals("Content-Length", true) && !k.equals("Host", true)) {
                            builder.addHeader(k, v)
                        }
                    }
                    container.replayClient.newCall(builder.build()).execute().use { resp ->
                        val resHeadersSb = StringBuilder()
                        val resHeaderList = mutableListOf<Pair<String, String>>()
                        for (i in 0 until resp.headers.size) {
                            val name = resp.headers.name(i)
                            val value = resp.headers.value(i)
                            resHeadersSb.append("$name: $value\n")
                            resHeaderList.add(name to value)
                        }
                        val respBody = resp.body?.string().orEmpty()
                        val parsedUri = resp.request.url
                        val elapsed = (System.currentTimeMillis() - start).coerceAtLeast(1L)
                        val storedReq = bodyFileStore.storeIfLarge(body)
                        val storedRes = bodyFileStore.storeIfLarge(respBody)
                        val screenOn = rootShell.isScreenInteractive()
                        dao.recordFlowWithAggregates(
                            TrafficFlowEntity(
                                uid = Process.myUid(),
                                packageName = container.application.packageName,
                                appName = "BigEye Replay",
                                protocol = if (parsedUri.isHttps) "HTTPS" else "HTTP",
                                method = method.uppercase(),
                                scheme = parsedUri.scheme,
                                host = parsedUri.host,
                                remoteIp = parsedUri.host,
                                port = parsedUri.port,
                                path = parsedUri.encodedPath + (parsedUri.encodedQuery?.let { "?$it" } ?: ""),
                                statusCode = resp.code,
                                requestHeadersJson = encodeHeadersList(headerPairs),
                                requestBody = storedReq.inlinePreview,
                                responseHeadersJson = encodeHeadersList(resHeaderList),
                                responseBody = storedRes.inlinePreview,
                                contentType = resHeaderList.firstOrNull { it.first.equals("Content-Type", true) }?.second ?: "",
                                bytesSent = body.length.toLong(),
                                bytesReceived = respBody.length.toLong(),
                                durationMs = elapsed,
                                tlsStatus = if (parsedUri.isHttps) "DECRYPTED" else "PLAIN",
                                isPinnedError = false,
                                isRewritten = false,
                                isWebSocket = false,
                                timestamp = start,
                                isEncrypted = parsedUri.isHttps,
                                screenOn = screenOn,
                                isForeground = true,
                                requestBodyFile = storedReq.fileRef,
                                responseBodyFile = storedRes.fileRef,
                            ),
                            isSystem = false,
                        )
                        ReplayResultState(
                            isLoading = false,
                            statusCode = resp.code,
                            durationMs = elapsed,
                            headersText = resHeadersSb.toString().trim(),
                            bodyText = respBody,
                        )
                    }
                }
            }
            _replayResult.value = result.getOrElse { err ->
                ReplayResultState(
                    isLoading = false,
                    error = err.message ?: container.getString(R.string.banner_replay_failed),
                )
            }
        }
    }

    fun exportCaptures(context: Context, format: ExportFormat, singleFlow: TrafficFlowEntity) {
        viewModelScope.launch {
            val fileResult = withContext(Dispatchers.IO) {
                runSuspendCatching {
                    val hydrated = singleFlow.copy(
                        requestBody = bodyFileStore.readFullBody(singleFlow.requestBody, singleFlow.requestBodyFile),
                        responseBody = bodyFileStore.readFullBody(singleFlow.responseBody, singleFlow.responseBodyFile),
                    )
                    ExportManager.writeExportFile(context, format, listOf(hydrated), emptyList(), null)
                }
            }
            fileResult.onSuccess { file ->
                ExportManager.shareFile(context, file, format.mimeType, "Export ${format.label}")
            }.onFailure { err ->
                container.postBanner(
                    R.string.banner_export_failed,
                    err.message ?: container.getString(R.string.banner_unknown_error),
                )
            }
        }
    }
}
