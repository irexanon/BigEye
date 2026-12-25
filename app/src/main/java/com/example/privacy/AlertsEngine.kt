package com.example.privacy

import com.example.data.local.BigEyeDao
import com.example.data.local.SecurityAlertEntity
import com.example.data.local.TrafficFlowEntity
import com.example.ui.common.formatBytes
import java.util.concurrent.ConcurrentHashMap

object AlertTypes {
    const val SCREEN_OFF_UPLOAD = "SCREEN_OFF_UPLOAD"
    const val NEW_DESTINATION = "NEW_DESTINATION"
    const val UNENCRYPTED_UPLOAD = "UNENCRYPTED_UPLOAD"
    const val PII_DETECTED = "PII_DETECTED"
}

/**
 * Generates plain-language, on-device security & privacy alerts:
 * - Large upload while screen is off
 * - App contacting a new destination for the first time
 * - Unencrypted HTTP upload
 * - Possible personal data detected in request
 */
class AlertsEngine(private val dao: BigEyeDao) {

    private val screenOffAccumulator = ConcurrentHashMap<Int, Long>()
    private val lastAlertAt = ConcurrentHashMap<String, Long>()

    suspend fun evaluateStatsDelta(
        uid: Int,
        appName: String,
        bytesSentDelta: Long,
        screenOn: Boolean,
        timestamp: Long,
    ) {
        if (screenOn || bytesSentDelta <= 0L) {
            if (screenOn) screenOffAccumulator.remove(uid)
            return
        }
        val total = screenOffAccumulator.merge(uid, bytesSentDelta, Long::plus) ?: bytesSentDelta
        if (total >= SCREEN_OFF_UPLOAD_THRESHOLD_BYTES) {
            val throttleKey = "${AlertTypes.SCREEN_OFF_UPLOAD}:$uid"
            if (shouldEmit(throttleKey, timestamp, 30 * 60_000L)) {
                dao.insertAlert(
                    SecurityAlertEntity(
                        uid = uid,
                        appName = appName,
                        alertType = AlertTypes.SCREEN_OFF_UPLOAD,
                        title = "$appName sent ${formatBytes(total)} while screen was off",
                        detail = "Background upload happened while the screen was locked.",
                        domain = "",
                        bytesCount = total,
                        timestamp = timestamp,
                    )
                )
            }
        }
    }

    suspend fun evaluateNewDestination(
        uid: Int,
        appName: String,
        domain: String,
        existingDomainCount: Int,
        isFirstSeenForDomain: Boolean,
        timestamp: Long,
    ) {
        if (!isFirstSeenForDomain || existingDomainCount < 3 || domain.isBlank()) return
        if (isRawIpAddress(domain)) return
        if (OfflineCountryLookup.lookupCode(domain) == "LAN") return
        val perAppKey = "${AlertTypes.NEW_DESTINATION}:app:$uid"
        if (!shouldEmit(perAppKey, timestamp, 6 * 60 * 60_000L)) return
        val throttleKey = "${AlertTypes.NEW_DESTINATION}:$uid:$domain"
        if (shouldEmit(throttleKey, timestamp, 24 * 60 * 60_000L)) {
            dao.insertAlert(
                SecurityAlertEntity(
                    uid = uid,
                    appName = appName,
                    alertType = AlertTypes.NEW_DESTINATION,
                    title = "$appName contacted a new server",
                    detail = "First time connecting to $domain.",
                    domain = domain,
                    bytesCount = 0L,
                    timestamp = timestamp,
                )
            )
        }
    }

    internal fun isRawIpAddress(host: String): Boolean {
        val trimmed = host.trim()
        if (trimmed.isEmpty()) return true
        if (trimmed.contains(':')) return true // IPv6 or host:port
        val parts = trimmed.split('.')
        if (parts.size == 4 && parts.all { p -> p.isNotEmpty() && p.length <= 3 && p.all { it.isDigit() } }) {
            return true
        }
        return false
    }

    suspend fun evaluateFlow(flow: TrafficFlowEntity, piiMatches: List<PiiMatch>) {
        if (!flow.isEncrypted && flow.bytesSent >= UNENCRYPTED_UPLOAD_THRESHOLD_BYTES && flow.method != "BLOCKED") {
            val throttleKey = "${AlertTypes.UNENCRYPTED_UPLOAD}:${flow.uid}:${flow.host}"
            if (shouldEmit(throttleKey, flow.timestamp, 15 * 60_000L)) {
                dao.insertAlert(
                    SecurityAlertEntity(
                        uid = flow.uid,
                        appName = flow.appName,
                        alertType = AlertTypes.UNENCRYPTED_UPLOAD,
                        title = "${flow.appName} sent unencrypted data",
                        detail = "${formatBytes(flow.bytesSent)} sent over plain HTTP to ${flow.host}.",
                        domain = flow.host,
                        bytesCount = flow.bytesSent,
                        timestamp = flow.timestamp,
                    )
                )
            }
        }

        if (piiMatches.isNotEmpty()) {
            val labels = piiMatches.map { it.label }.distinct().joinToString(", ")
            val throttleKey = "${AlertTypes.PII_DETECTED}:${flow.uid}:${flow.host}:${labels}"
            if (shouldEmit(throttleKey, flow.timestamp, 15 * 60_000L)) {
                dao.insertAlert(
                    SecurityAlertEntity(
                        uid = flow.uid,
                        appName = flow.appName,
                        alertType = AlertTypes.PII_DETECTED,
                        title = "$labels sent by ${flow.appName}",
                        detail = "Detected in request to ${flow.host}${flow.path.take(40)}.",
                        domain = flow.host,
                        bytesCount = flow.bytesSent,
                        timestamp = flow.timestamp,
                    )
                )
            }
        }
    }

    private fun shouldEmit(key: String, now: Long, cooldownMs: Long): Boolean {
        val prev = lastAlertAt[key] ?: 0L
        if (now - prev < cooldownMs) return false
        lastAlertAt[key] = now
        return true
    }

    companion object {
        const val SCREEN_OFF_UPLOAD_THRESHOLD_BYTES = 512L * 1024L // 512 KB
        const val UNENCRYPTED_UPLOAD_THRESHOLD_BYTES = 1024L // 1 KB
    }
}
