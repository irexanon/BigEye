package com.example.ui.common

import java.util.Locale

/**
 * Formats raw network hosts, IP addresses, and transport protocols into clean,
 * plain-language labels for everyday readability while keeping raw domains intact.
 */
object HostDisplayFormatter {

    fun isIpAddress(host: String): Boolean {
        val trimmed = host.trim()
        if (trimmed.isEmpty()) return true
        if (trimmed.contains(':')) return true
        val parts = trimmed.split('.')
        if (parts.size == 4 && parts.all { p -> p.isNotEmpty() && p.length <= 3 && p.all { it.isDigit() } }) {
            return true
        }
        return false
    }

    /**
     * Maps opaque reverse-DNS / CDN pool hostnames to a short, human-readable service name.
     * Returns null for normal user-meaningful domains (e.g. aistudio.google.com, api.github.com).
     */
    fun friendlyServiceLabel(host: String): String? {
        val lower = host.trim().lowercase(Locale.ROOT).trimEnd('.')
        if (lower.isEmpty() || isIpAddress(lower)) return null

        return when {
            lower.endsWith(".1e100.net") ||
                lower == "1e100.net" ||
                lower.endsWith(".bc.googleusercontent.com") -> "Google"
            lower.endsWith(".gvt1.com") ||
                lower.endsWith(".gvt2.com") ||
                lower.endsWith(".googlevideo.com") ||
                lower.endsWith(".ggpht.com") -> "Google Media"
            lower.endsWith(".cloudfront.net") ||
                lower.endsWith(".compute.amazonaws.com") ||
                lower.endsWith(".amazonaws.com") -> "AWS"
            lower.endsWith(".akamaiedge.net") ||
                lower.endsWith(".akadns.net") ||
                lower.endsWith(".akamaitechnologies.com") ||
                lower.endsWith(".edgekey.net") ||
                lower.endsWith(".edgesuite.net") -> "Akamai"
            lower.endsWith(".fastly.net") ||
                lower.endsWith(".fastlylb.net") -> "Fastly"
            lower.endsWith(".cloudflare-dns.com") ||
                lower.endsWith(".cloudflareinsights.com") ||
                lower.endsWith(".cloudflare.net") -> "Cloudflare"
            lower.endsWith(".fbcdn.net") ||
                lower.endsWith(".fbsbx.com") -> "Meta"
            lower.endsWith(".tiktokcdn.com") ||
                lower.endsWith(".tiktokv.com") ||
                lower.endsWith(".byteoversea.com") ||
                lower.endsWith(".ibytedtos.com") -> "TikTok"
            lower.endsWith(".azureedge.net") ||
                lower.endsWith(".trafficmanager.net") ||
                lower.endsWith(".msedge.net") -> "Microsoft"
            else -> null
        }
    }

    /**
     * Returns the cleanest display label for a host in Live/Connection rows.
     */
    fun formatReadableHost(domain: String, remoteIp: String = ""): String {
        val cleanDomain = domain.trim()
        if (cleanDomain.isBlank()) return remoteIp.trim()
        return friendlyServiceLabel(cleanDomain) ?: cleanDomain
    }

    /**
     * Returns a clean subtitle host for Usage -> Top Apps rows.
     * Hides raw IP addresses so the Top Apps list stays calm and readable.
     */
    fun formatOverviewSubtitleHost(domain: String): String? {
        val clean = domain.trim()
        if (clean.isBlank() || isIpAddress(clean)) return null
        return friendlyServiceLabel(clean) ?: clean
    }

    /**
     * Converts raw protocol + port into plain everyday network labels.
     */
    fun formatProtocolLabel(protocol: String, port: Int, isEncrypted: Boolean = false): String {
        val proto = protocol.trim().uppercase(Locale.ROOT)
        return when {
            proto == "DNS" || port == 53 -> "DNS"
            port == 853 -> "DoT"
            port == 3478 || port == 19302 -> "STUN"
            proto == "TCP" && port == 443 -> "HTTPS"
            proto == "TCP" && port == 80 -> "HTTP"
            proto == "UDP" && port == 443 -> "QUIC"
            proto.startsWith("HTTP/2") || proto == "H2" -> if (isEncrypted) "HTTPS" else "HTTP/2"
            proto.startsWith("HTTP/1") -> if (isEncrypted) "HTTPS" else "HTTP"
            proto == "HTTPS" || proto == "HTTP" || proto == "QUIC" || proto == "STUN" -> proto
            port > 0 && proto.isNotEmpty() -> "$proto :$port"
            proto.isNotEmpty() -> proto
            isEncrypted -> "HTTPS"
            else -> "NET"
        }
    }

    /**
     * Filters out raw IPs, reverse-DNS pools, and common CDN/cloud edge hostnames
     * from generating noisy "new server" alerts while preserving normal domains.
     */
    fun isNoisyInfrastructureHost(host: String): Boolean {
        val lower = host.trim().lowercase(Locale.ROOT).trimEnd('.')
        if (lower.isEmpty() || isIpAddress(lower)) return true
        if (friendlyServiceLabel(lower) != null) return true
        if (lower.endsWith(".in-addr.arpa") || lower.endsWith(".ip6.arpa") || lower.endsWith(".local")) {
            return true
        }
        val noisySuffixes = listOf(
            ".googleapis.com",
            ".gstatic.com",
            ".googleusercontent.com",
            ".google.com",
            ".cloudflare.com",
            ".apple-dns.net",
            ".cdninstagram.com",
            ".whatsapp.net",
        )
        if (noisySuffixes.any { lower.endsWith(it) }) return true

        // Regional CDN/edge node hostnames like "lcmcta-am-i..." or "sin11s04-in-f14..."
        val firstLabel = lower.substringBefore('.')
        val hyphenParts = firstLabel.split('-')
        if (hyphenParts.size >= 3) {
            return true
        }
        return false
    }
}
