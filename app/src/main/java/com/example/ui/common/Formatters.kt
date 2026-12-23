package com.example.ui.common

import com.example.data.local.TrafficFlowEntity
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val prettyJson = Json {
    prettyPrint = true
    ignoreUnknownKeys = true
}

fun formatBytes(bytes: Long): String {
    if (bytes <= 0L) return "0 B"
    val units = arrayOf("B", "KB", "MB", "GB", "TB")
    var value = bytes.toDouble()
    var idx = 0
    while (value >= 1024.0 && idx < units.lastIndex) {
        value /= 1024.0
        idx++
    }
    return if (idx == 0) {
        "${bytes} B"
    } else {
        String.format(Locale.US, "%.1f %s", value, units[idx])
    }
}

fun formatTimestamp(ms: Long): String {
    if (ms <= 0L) return "—"
    return SimpleDateFormat("HH:mm:ss.SSS", Locale.getDefault()).format(Date(ms))
}

fun formatRelativeTime(ms: Long): String {
    if (ms <= 0L) return "Never"
    val diff = (System.currentTimeMillis() - ms).coerceAtLeast(0L)
    return when {
        diff < 60_000L -> "${diff / 1000L}s ago"
        diff < 3_600_000L -> "${diff / 60_000L}m ago"
        diff < 86_400_000L -> "${diff / 3_600_000L}h ago"
        else -> "${diff / 86_400_000L}d ago"
    }
}

fun parseHeadersMap(headersJson: String): Map<String, String> {
    if (headersJson.isBlank()) return emptyMap()
    return runCatching {
        val obj = Json.parseToJsonElement(headersJson) as? JsonObject ?: return emptyMap()
        obj.mapValues { (_, v) -> (v as? JsonPrimitive)?.content ?: v.toString() }
    }.getOrDefault(emptyMap())
}

fun encodeHeadersMap(headers: Map<String, String>): String {
    return buildJsonObject {
        for ((k, v) in headers) {
            put(k, v)
        }
    }.toString()
}

fun prettyPrintBody(body: String): String {
    val trimmed = body.trim()
    if (trimmed.isEmpty()) return "(empty body)"
    if (trimmed.startsWith("{") || trimmed.startsWith("[")) {
        runCatching {
            val elem: JsonElement = prettyJson.parseToJsonElement(trimmed)
            return prettyJson.encodeToString(JsonElement.serializer(), elem)
        }
    }
    return body
}

fun toHexDump(text: String): String {
    if (text.isEmpty()) return "(empty)"
    val bytes = text.toByteArray(Charsets.UTF_8).take(4096)
    val sb = StringBuilder()
    var offset = 0
    while (offset < bytes.size) {
        val end = minOf(offset + 16, bytes.size)
        sb.append(String.format(Locale.US, "%04X  ", offset))
        for (i in offset until end) {
            sb.append(String.format(Locale.US, "%02X ", bytes[i].toInt() and 0xFF))
        }
        for (i in end until offset + 16) {
            sb.append("   ")
        }
        sb.append(" ")
        for (i in offset until end) {
            val c = bytes[i].toInt() and 0xFF
            sb.append(if (c in 32..126) c.toChar() else '.')
        }
        sb.append('\n')
        offset += 16
    }
    return sb.toString().trimEnd()
}

fun buildCurlCommand(flow: TrafficFlowEntity): String {
    val portPart = if ((flow.scheme == "https" && flow.port == 443) || (flow.scheme == "http" && flow.port == 80)) {
        ""
    } else {
        ":${flow.port}"
    }
    val url = "${flow.scheme}://${flow.host}$portPart${flow.path}"
    val sb = StringBuilder("curl -X ${flow.method} '${url.replace("'", "'\\''")}'")
    val headers = parseHeadersMap(flow.requestHeadersJson)
    for ((k, v) in headers) {
        if (k.startsWith(":") || k.equals("Content-Length", true)) continue
        sb.append(" \\\n  -H '${k.replace("'", "'\\''")}: ${v.replace("'", "'\\''")}'")
    }
    if (flow.requestBody.isNotBlank() && !flow.requestBody.startsWith("[Binary")) {
        sb.append(" \\\n  --data-raw '${flow.requestBody.replace("'", "'\\''")}'")
    }
    return sb.toString()
}

fun buildHarJson(flows: List<TrafficFlowEntity>): String {
    val entries = JsonArray(
        flows.map { f ->
            val portPart = if ((f.scheme == "https" && f.port == 443) || (f.scheme == "http" && f.port == 80)) "" else ":${f.port}"
            val reqHeaders = JsonArray(
                parseHeadersMap(f.requestHeadersJson).map { (k, v) ->
                    buildJsonObject {
                        put("name", k)
                        put("value", v)
                    }
                }
            )
            val resHeaders = JsonArray(
                parseHeadersMap(f.responseHeadersJson).map { (k, v) ->
                    buildJsonObject {
                        put("name", k)
                        put("value", v)
                    }
                }
            )
            buildJsonObject {
                put("startedDateTime", SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US).format(Date(f.timestamp)))
                put("time", f.durationMs)
                put(
                    "request",
                    buildJsonObject {
                        put("method", f.method)
                        put("url", "${f.scheme}://${f.host}$portPart${f.path}")
                        put("httpVersion", f.protocol)
                        put("headers", reqHeaders)
                        put("bodySize", f.bytesSent)
                        if (f.requestBody.isNotBlank()) {
                            put(
                                "postData",
                                buildJsonObject {
                                    put("mimeType", "text/plain")
                                    put("text", f.requestBody)
                                }
                            )
                        }
                    }
                )
                put(
                    "response",
                    buildJsonObject {
                        put("status", f.statusCode)
                        put("statusText", if (f.statusCode in 200..299) "OK" else "HTTP ${f.statusCode}")
                        put("httpVersion", f.protocol)
                        put("headers", resHeaders)
                        put("bodySize", f.bytesReceived)
                        put(
                            "content",
                            buildJsonObject {
                                put("size", f.bytesReceived)
                                put("mimeType", f.contentType.ifBlank { "text/plain" })
                                put("text", f.responseBody)
                            }
                        )
                    }
                )
            }
        }
    )
    val root = buildJsonObject {
        put(
            "log",
            buildJsonObject {
                put("version", "1.2")
                put(
                    "creator",
                    buildJsonObject {
                        put("name", "BigEye")
                        put("version", "1.0")
                    }
                )
                put("entries", entries)
            }
        )
    }
    return prettyJson.encodeToString(JsonObject.serializer(), root)
}
