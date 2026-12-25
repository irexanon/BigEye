package com.example.daemon

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import java.util.UUID
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

data class MutableHttpMessage(
    var method: String,
    var scheme: String,
    var host: String,
    var port: Int,
    var path: String,
    var statusCode: Int,
    val headers: MutableList<HttpHeaderEntry>,
    var body: String,
    var isRewritten: Boolean = false,
    var bodyRewritten: Boolean = false,
    var blocked: Boolean = false,
) {
    fun firstHeader(name: String): String? =
        headers.firstOrNull { it.name.equals(name, ignoreCase = true) }?.value

    fun setHeader(name: String, value: String) {
        headers.removeAll { it.name.equals(name, ignoreCase = true) }
        headers.add(HttpHeaderEntry(name, value))
    }

    fun removeHeader(name: String) {
        headers.removeAll { it.name.equals(name, ignoreCase = true) }
    }
}

class MitmRuleEngine(
    private val json: Json,
    private val emitBreakpoint: (DaemonEvent.BreakpointPaused) -> Unit,
) {
    @Volatile
    private var rules: List<DaemonRule> = emptyList()

    private val pendingBreakpoints = ConcurrentHashMap<String, CompletableFuture<DaemonCommand.ResolveBreakpoint>>()

    fun updateRules(newRules: List<DaemonRule>) {
        rules = newRules
    }

    fun resolveBreakpoint(cmd: DaemonCommand.ResolveBreakpoint) {
        pendingBreakpoints.remove(cmd.interceptId)?.complete(cmd)
    }

    fun applyRequestRules(uid: Int, msg: MutableHttpMessage): Boolean {
        var shouldPause = false
        for (rule in rules) {
            if (!matchesRule(rule, msg.host, msg.path)) continue
            when (rule.actionType) {
                "BLOCK_DOMAIN" -> {
                    msg.blocked = true
                    msg.isRewritten = true
                    return false
                }
                "MIRROR_HOST" -> {
                    if (rule.targetValue.isNotBlank()) {
                        msg.host = rule.targetValue.trim()
                        msg.setHeader("Host", msg.host)
                        msg.isRewritten = true
                    }
                }
                "REWRITE_REQ_HEADER" -> {
                    if (rule.matchKey.isNotBlank()) {
                        if (rule.targetValue.isEmpty()) {
                            msg.removeHeader(rule.matchKey)
                        } else {
                            msg.setHeader(rule.matchKey, rule.targetValue)
                        }
                        msg.isRewritten = true
                    }
                }
                "REPLACE_REQ_BODY" -> {
                    msg.body = if (rule.matchKey.isBlank()) {
                        rule.targetValue
                    } else {
                        msg.body.replace(rule.matchKey, rule.targetValue)
                    }
                    msg.removeHeader("Content-Encoding")
                    msg.isRewritten = true
                    msg.bodyRewritten = true
                }
                "BREAKPOINT" -> {
                    if (rule.matchKey.isBlank() || rule.matchKey.equals("REQUEST", ignoreCase = true) ||
                        rule.matchKey.equals("BOTH", ignoreCase = true)
                    ) {
                        shouldPause = true
                    }
                }
            }
        }

        if (shouldPause) {
            val id = UUID.randomUUID().toString()
            val future = CompletableFuture<DaemonCommand.ResolveBreakpoint>()
            pendingBreakpoints[id] = future
            emitBreakpoint(
                DaemonEvent.BreakpointPaused(
                    interceptId = id,
                    phase = "REQUEST",
                    uid = uid,
                    method = msg.method,
                    scheme = msg.scheme,
                    host = msg.host,
                    port = msg.port,
                    path = msg.path,
                    statusCode = 0,
                    headersJson = encodeHeaders(msg.headers),
                    body = msg.body,
                )
            )
            val resolution = runCatching { future.get(60, TimeUnit.SECONDS) }.getOrNull()
            pendingBreakpoints.remove(id)
            if (resolution != null) {
                if (resolution.drop) {
                    msg.blocked = true
                    return false
                }
                if (resolution.method.isNotBlank()) msg.method = resolution.method
                if (resolution.path.isNotBlank()) msg.path = resolution.path
                val editedHeaders = decodeHeaders(resolution.headersJson)
                if (editedHeaders.isNotEmpty()) {
                    msg.headers.clear()
                    msg.headers.addAll(editedHeaders)
                }
                if (resolution.body != msg.body) {
                    msg.body = resolution.body
                    msg.removeHeader("Content-Encoding")
                    msg.bodyRewritten = true
                }
                msg.isRewritten = true
            }
        }
        return true
    }

    fun applyResponseRules(uid: Int, msg: MutableHttpMessage): Boolean {
        var shouldPause = false
        for (rule in rules) {
            if (!matchesRule(rule, msg.host, msg.path)) continue
            when (rule.actionType) {
                "REWRITE_RES_HEADER" -> {
                    if (rule.matchKey.isNotBlank()) {
                        if (rule.targetValue.isEmpty()) {
                            msg.removeHeader(rule.matchKey)
                        } else {
                            msg.setHeader(rule.matchKey, rule.targetValue)
                        }
                        msg.isRewritten = true
                    }
                }
                "REPLACE_RES_BODY" -> {
                    msg.body = if (rule.matchKey.isBlank()) {
                        rule.targetValue
                    } else {
                        msg.body.replace(rule.matchKey, rule.targetValue)
                    }
                    // Strip stale Content-Encoding so clients decode our rewritten UTF-8 bytes cleanly
                    msg.removeHeader("Content-Encoding")
                    msg.isRewritten = true
                    msg.bodyRewritten = true
                }
                "BREAKPOINT" -> {
                    if (rule.matchKey.equals("RESPONSE", ignoreCase = true) ||
                        rule.matchKey.equals("BOTH", ignoreCase = true)
                    ) {
                        shouldPause = true
                    }
                }
            }
        }

        if (shouldPause) {
            val id = UUID.randomUUID().toString()
            val future = CompletableFuture<DaemonCommand.ResolveBreakpoint>()
            pendingBreakpoints[id] = future
            emitBreakpoint(
                DaemonEvent.BreakpointPaused(
                    interceptId = id,
                    phase = "RESPONSE",
                    uid = uid,
                    method = msg.method,
                    scheme = msg.scheme,
                    host = msg.host,
                    port = msg.port,
                    path = msg.path,
                    statusCode = msg.statusCode,
                    headersJson = encodeHeaders(msg.headers),
                    body = msg.body,
                )
            )
            val resolution = runCatching { future.get(60, TimeUnit.SECONDS) }.getOrNull()
            pendingBreakpoints.remove(id)
            if (resolution != null) {
                if (resolution.drop) {
                    msg.blocked = true
                    return false
                }
                if (resolution.statusCode in 100..599) msg.statusCode = resolution.statusCode
                val editedHeaders = decodeHeaders(resolution.headersJson)
                if (editedHeaders.isNotEmpty()) {
                    msg.headers.clear()
                    msg.headers.addAll(editedHeaders)
                }
                if (resolution.body != msg.body) {
                    msg.body = resolution.body
                    msg.removeHeader("Content-Encoding")
                    msg.bodyRewritten = true
                }
                msg.isRewritten = true
            }
        }
        return true
    }

    fun encodeHeaders(headers: List<HttpHeaderEntry>): String {
        val array = JsonArray(
            headers.map { entry ->
                buildJsonObject {
                    put("name", entry.name)
                    put("value", entry.value)
                }
            }
        )
        return json.encodeToString(JsonArray.serializer(), array)
    }

    fun decodeHeaders(rawJson: String): MutableList<HttpHeaderEntry> {
        val out = mutableListOf<HttpHeaderEntry>()
        if (rawJson.isBlank()) return out
        runCatching {
            val elem = json.parseToJsonElement(rawJson)
            when (elem) {
                is JsonArray -> {
                    for (item in elem) {
                        val obj = item.jsonObject
                        val name = (obj["name"] as? JsonPrimitive)?.content ?: continue
                        val value = (obj["value"] as? JsonPrimitive)?.content ?: ""
                        out.add(HttpHeaderEntry(name, value))
                    }
                }
                is JsonObject -> {
                    for ((k, v) in elem) {
                        out.add(HttpHeaderEntry(k, (v as? JsonPrimitive)?.content ?: v.toString()))
                    }
                }
                else -> Unit
            }
        }
        return out
    }

    private fun matchesRule(rule: DaemonRule, host: String, path: String): Boolean {
        val hostOk = wildcardMatch(rule.hostPattern.ifBlank { "*" }, host)
        val pathOk = wildcardMatch(rule.pathPattern.ifBlank { "*" }, path)
        return hostOk && pathOk
    }

    internal fun wildcardMatch(pattern: String, value: String): Boolean {
        if (pattern == "*") return true
        var p = 0
        var v = 0
        var starIdx = -1
        var matchIdx = 0
        val pLen = pattern.length
        val vLen = value.length
        while (v < vLen) {
            if (p < pLen && pattern[p] == '*') {
                starIdx = p
                matchIdx = v
                p++
            } else if (p < pLen && pattern[p].equals(value[v], ignoreCase = true)) {
                p++
                v++
            } else if (starIdx != -1) {
                p = starIdx + 1
                matchIdx++
                v = matchIdx
            } else {
                return false
            }
        }
        while (p < pLen && pattern[p] == '*') {
            p++
        }
        return p == pLen
    }
}
