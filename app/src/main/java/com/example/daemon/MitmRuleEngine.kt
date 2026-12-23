package com.example.daemon

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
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
    val headers: LinkedHashMap<String, String>,
    var body: String,
    var isRewritten: Boolean = false,
    var blocked: Boolean = false,
)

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
                        msg.headers["Host"] = msg.host
                        msg.isRewritten = true
                    }
                }
                "REWRITE_REQ_HEADER" -> {
                    if (rule.matchKey.isNotBlank()) {
                        if (rule.targetValue.isEmpty()) {
                            msg.headers.remove(rule.matchKey)
                        } else {
                            msg.headers[rule.matchKey] = rule.targetValue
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
                    msg.isRewritten = true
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
                    msg.headers.putAll(editedHeaders)
                }
                msg.body = resolution.body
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
                            msg.headers.remove(rule.matchKey)
                        } else {
                            msg.headers[rule.matchKey] = rule.targetValue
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
                    msg.isRewritten = true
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
                    msg.headers.putAll(editedHeaders)
                }
                msg.body = resolution.body
                msg.isRewritten = true
            }
        }
        return true
    }

    fun encodeHeaders(headers: Map<String, String>): String {
        val map = headers.mapValues { JsonPrimitive(it.value) }
        return json.encodeToString(JsonObject(map))
    }

    fun decodeHeaders(rawJson: String): LinkedHashMap<String, String> {
        val out = LinkedHashMap<String, String>()
        runCatching {
            val obj = json.parseToJsonElement(rawJson).jsonObject
            for ((k, v) in obj) {
                out[k] = (v as? JsonPrimitive)?.content ?: v.toString()
            }
        }
        return out
    }

    private fun matchesRule(rule: DaemonRule, host: String, path: String): Boolean {
        val hostOk = wildcardMatch(rule.hostPattern.ifBlank { "*" }, host)
        val pathOk = wildcardMatch(rule.pathPattern.ifBlank { "*" }, path)
        return hostOk && pathOk
    }

    private fun wildcardMatch(pattern: String, value: String): Boolean {
        if (pattern == "*") return true
        val escaped = Regex.escape(pattern).replace("\\*", ".*")
        return Regex("^$escaped$", RegexOption.IGNORE_CASE).containsMatchIn(value)
    }
}
