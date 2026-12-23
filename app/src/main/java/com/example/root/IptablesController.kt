package com.example.root

import com.example.data.local.AppInspectionPolicyEntity

object IptablesController {

    fun buildApplyScript(
        appUid: Int,
        proxyPort: Int,
        dnsPort: Int,
        globalCaptureAll: Boolean,
        policies: List<AppInspectionPolicyEntity>,
    ): String {
        val sb = StringBuilder()
        // Reset existing BigEye chains cleanly
        sb.appendLine(buildTeardownScript())

        // Create NAT chain
        sb.appendLine("iptables -t nat -N BIGEYE_NAT 2>/dev/null || iptables -t nat -F BIGEYE_NAT")
        sb.appendLine("iptables -t nat -I OUTPUT 1 -j BIGEYE_NAT")

        // Loop prevention: exclude root daemon (uid 0) and BigEye app itself
        sb.appendLine("iptables -t nat -A BIGEYE_NAT -m owner --uid-owner 0 -j RETURN")
        if (appUid > 0) {
            sb.appendLine("iptables -t nat -A BIGEYE_NAT -m owner --uid-owner $appUid -j RETURN")
        }
        sb.appendLine("iptables -t nat -A BIGEYE_NAT -d 127.0.0.0/8 -j RETURN")
        sb.appendLine("iptables -t nat -A BIGEYE_NAT -d 224.0.0.0/4 -j RETURN")

        // Transparent DNS relay for domain attribution
        sb.appendLine("iptables -t nat -A BIGEYE_NAT -p udp --dport 53 -j REDIRECT --to-ports $dnsPort")

        if (globalCaptureAll) {
            sb.appendLine("iptables -t nat -A BIGEYE_NAT -m owner --uid-owner 10000-99999 -p tcp -j REDIRECT --to-ports $proxyPort")
        } else {
            for (policy in policies) {
                if (policy.inspectHttps && !policy.blockNetwork) {
                    sb.appendLine(
                        "iptables -t nat -A BIGEYE_NAT -m owner --uid-owner ${policy.uid} -p tcp -j REDIRECT --to-ports $proxyPort"
                    )
                }
            }
        }

        // Create FILTER chain for firewall blocking & QUIC UDP/443 drop
        sb.appendLine("iptables -t filter -N BIGEYE_FILTER 2>/dev/null || iptables -t filter -F BIGEYE_FILTER")
        sb.appendLine("iptables -t filter -I OUTPUT 1 -j BIGEYE_FILTER")
        sb.appendLine("iptables -t filter -A BIGEYE_FILTER -m owner --uid-owner 0 -j RETURN")
        if (appUid > 0) {
            sb.appendLine("iptables -t filter -A BIGEYE_FILTER -m owner --uid-owner $appUid -j RETURN")
        }

        for (policy in policies) {
            if (policy.blockNetwork) {
                sb.appendLine("iptables -t filter -A BIGEYE_FILTER -m owner --uid-owner ${policy.uid} -j DROP")
            } else if ((policy.inspectHttps || globalCaptureAll) && policy.dropQuic) {
                sb.appendLine(
                    "iptables -t filter -A BIGEYE_FILTER -m owner --uid-owner ${policy.uid} -p udp --dport 443 -j DROP"
                )
            }
        }
        if (globalCaptureAll) {
            sb.appendLine("iptables -t filter -A BIGEYE_FILTER -m owner --uid-owner 10000-99999 -p udp --dport 443 -j DROP")
        }

        return sb.toString()
    }

    fun buildTeardownScript(): String {
        return """
            while iptables -t nat -D OUTPUT -j BIGEYE_NAT 2>/dev/null; do :; done
            iptables -t nat -F BIGEYE_NAT 2>/dev/null || true
            iptables -t nat -X BIGEYE_NAT 2>/dev/null || true
            while iptables -t filter -D OUTPUT -j BIGEYE_FILTER 2>/dev/null; do :; done
            iptables -t filter -F BIGEYE_FILTER 2>/dev/null || true
            iptables -t filter -X BIGEYE_FILTER 2>/dev/null || true
        """.trimIndent()
    }

    fun buildDiagnosticsScript(): String {
        return """
            echo "=== NAT (BIGEYE_NAT) ==="
            iptables -t nat -L BIGEYE_NAT -n -v 2>&1 || echo "BIGEYE_NAT not active"
            echo ""
            echo "=== FILTER (BIGEYE_FILTER) ==="
            iptables -t filter -L BIGEYE_FILTER -n -v 2>&1 || echo "BIGEYE_FILTER not active"
        """.trimIndent()
    }
}
