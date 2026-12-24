package com.example.root

import com.example.data.local.AppInspectionPolicyEntity
import com.example.data.local.DomainRuleEntity

object IptablesController {

    fun buildApplyScript(
        appUid: Int,
        proxyPort: Int,
        dnsPort: Int,
        globalCaptureAll: Boolean,
        interceptDnsForAll: Boolean,
        policies: List<AppInspectionPolicyEntity>,
        domainRules: List<DomainRuleEntity> = emptyList(),
    ): String {
        val sb = StringBuilder()
        sb.appendLine(buildTeardownScript())

        // 1. IPv4 + IPv6 NAT chains (DNS relay + per-app opt-in HTTPS redirection)
        val hasInspectedApps = globalCaptureAll || policies.any { it.inspectHttps && !it.blockNetwork }
        val uidsWithDomainBlocks = domainRules.filter { it.blockTraffic }.map { it.uid }.distinct()
        val needsDns = interceptDnsForAll || hasInspectedApps || uidsWithDomainBlocks.isNotEmpty()

        // IPv4 NAT
        sb.appendLine("iptables -t nat -N BIGEYE_NAT 2>/dev/null || iptables -t nat -F BIGEYE_NAT")
        sb.appendLine("iptables -t nat -I OUTPUT 1 -j BIGEYE_NAT")
        sb.appendLine("iptables -t nat -A BIGEYE_NAT -m owner --uid-owner 0 -j RETURN")
        if (appUid > 0) {
            sb.appendLine("iptables -t nat -A BIGEYE_NAT -m owner --uid-owner $appUid -j RETURN")
        }
        sb.appendLine("iptables -t nat -A BIGEYE_NAT -d 127.0.0.0/8 -j RETURN")
        sb.appendLine("iptables -t nat -A BIGEYE_NAT -d 224.0.0.0/4 -j RETURN")

        if (needsDns) {
            if (interceptDnsForAll || globalCaptureAll) {
                sb.appendLine("iptables -t nat -A BIGEYE_NAT -m owner --uid-owner 10000-99999 -p udp --dport 53 -j REDIRECT --to-ports $dnsPort")
            } else {
                val dnsUids = (policies.filter { it.inspectHttps && !it.blockNetwork }.map { it.uid } + uidsWithDomainBlocks).distinct()
                for (uid in dnsUids) {
                    sb.appendLine("iptables -t nat -A BIGEYE_NAT -m owner --uid-owner $uid -p udp --dport 53 -j REDIRECT --to-ports $dnsPort")
                }
            }
        }

        if (globalCaptureAll) {
            sb.appendLine("iptables -t nat -A BIGEYE_NAT -m owner --uid-owner 10000-99999 -p tcp --dport 80 -j REDIRECT --to-ports $proxyPort")
            sb.appendLine("iptables -t nat -A BIGEYE_NAT -m owner --uid-owner 10000-99999 -p tcp --dport 443 -j REDIRECT --to-ports $proxyPort")
        } else {
            for (policy in policies) {
                if (policy.inspectHttps && !policy.blockNetwork) {
                    sb.appendLine("iptables -t nat -A BIGEYE_NAT -m owner --uid-owner ${policy.uid} -p tcp --dport 80 -j REDIRECT --to-ports $proxyPort")
                    sb.appendLine("iptables -t nat -A BIGEYE_NAT -m owner --uid-owner ${policy.uid} -p tcp --dport 443 -j REDIRECT --to-ports $proxyPort")
                }
            }
        }

        // IPv6 NAT (if kernel supports ip6table_nat, silently skip on older kernels)
        sb.appendLine("ip6tables -t nat -N BIGEYE_NAT6 2>/dev/null || ip6tables -t nat -F BIGEYE_NAT6 2>/dev/null || true")
        sb.appendLine("ip6tables -t nat -I OUTPUT 1 -j BIGEYE_NAT6 2>/dev/null || true")
        sb.appendLine("ip6tables -t nat -A BIGEYE_NAT6 -m owner --uid-owner 0 -j RETURN 2>/dev/null || true")
        if (appUid > 0) {
            sb.appendLine("ip6tables -t nat -A BIGEYE_NAT6 -m owner --uid-owner $appUid -j RETURN 2>/dev/null || true")
        }
        sb.appendLine("ip6tables -t nat -A BIGEYE_NAT6 -d ::1/128 -j RETURN 2>/dev/null || true")
        if (globalCaptureAll) {
            sb.appendLine("ip6tables -t nat -A BIGEYE_NAT6 -m owner --uid-owner 10000-99999 -p tcp --dport 80 -j REDIRECT --to-ports $proxyPort 2>/dev/null || true")
            sb.appendLine("ip6tables -t nat -A BIGEYE_NAT6 -m owner --uid-owner 10000-99999 -p tcp --dport 443 -j REDIRECT --to-ports $proxyPort 2>/dev/null || true")
        } else {
            for (policy in policies) {
                if (policy.inspectHttps && !policy.blockNetwork) {
                    sb.appendLine("ip6tables -t nat -A BIGEYE_NAT6 -m owner --uid-owner ${policy.uid} -p tcp --dport 80 -j REDIRECT --to-ports $proxyPort 2>/dev/null || true")
                    sb.appendLine("ip6tables -t nat -A BIGEYE_NAT6 -m owner --uid-owner ${policy.uid} -p tcp --dport 443 -j REDIRECT --to-ports $proxyPort 2>/dev/null || true")
                }
            }
        }

        // 2. Dual-stack FILTER firewall chains (IPv4 + IPv6): per-UID block, per-domain IP block, QUIC drop
        sb.appendLine("iptables -t filter -N BIGEYE_FILTER 2>/dev/null || iptables -t filter -F BIGEYE_FILTER")
        sb.appendLine("iptables -t filter -I OUTPUT 1 -j BIGEYE_FILTER")
        sb.appendLine("iptables -t filter -A BIGEYE_FILTER -m owner --uid-owner 0 -j RETURN")
        if (appUid > 0) {
            sb.appendLine("iptables -t filter -A BIGEYE_FILTER -m owner --uid-owner $appUid -j RETURN")
        }

        sb.appendLine("ip6tables -t filter -N BIGEYE_FILTER6 2>/dev/null || ip6tables -t filter -F BIGEYE_FILTER6")
        sb.appendLine("ip6tables -t filter -I OUTPUT 1 -j BIGEYE_FILTER6")
        sb.appendLine("ip6tables -t filter -A BIGEYE_FILTER6 -m owner --uid-owner 0 -j RETURN")
        if (appUid > 0) {
            sb.appendLine("ip6tables -t filter -A BIGEYE_FILTER6 -m owner --uid-owner $appUid -j RETURN")
        }

        for (policy in policies) {
            if (policy.blockNetwork) {
                sb.appendLine("iptables -t filter -A BIGEYE_FILTER -m owner --uid-owner ${policy.uid} -j REJECT --reject-with icmp-net-prohibited 2>/dev/null || iptables -t filter -A BIGEYE_FILTER -m owner --uid-owner ${policy.uid} -j DROP")
                sb.appendLine("ip6tables -t filter -A BIGEYE_FILTER6 -m owner --uid-owner ${policy.uid} -j DROP")
            } else if ((policy.inspectHttps || globalCaptureAll) && policy.dropQuic) {
                sb.appendLine("iptables -t filter -A BIGEYE_FILTER -m owner --uid-owner ${policy.uid} -p udp --dport 443 -j DROP")
                sb.appendLine("ip6tables -t filter -A BIGEYE_FILTER6 -m owner --uid-owner ${policy.uid} -p udp --dport 443 -j DROP")
            }
        }
        if (globalCaptureAll) {
            sb.appendLine("iptables -t filter -A BIGEYE_FILTER -m owner --uid-owner 10000-99999 -p udp --dport 443 -j DROP")
            sb.appendLine("ip6tables -t filter -A BIGEYE_FILTER6 -m owner --uid-owner 10000-99999 -p udp --dport 443 -j DROP")
        }

        // Per-UID + per-domain resolved IP blocks (IPv4 & IPv6)
        for (rule in domainRules) {
            if (!rule.blockTraffic) continue
            val ips = rule.resolvedIpsCsv.split(',').map { it.trim() }.filter { it.isNotBlank() }
            for (ip in ips) {
                if (!isValidLiteralIp(ip)) continue
                if (ip.contains(':')) {
                    sb.appendLine("ip6tables -t filter -A BIGEYE_FILTER6 -m owner --uid-owner ${rule.uid} -d $ip -j DROP")
                } else {
                    sb.appendLine("iptables -t filter -A BIGEYE_FILTER -m owner --uid-owner ${rule.uid} -d $ip -j DROP")
                }
            }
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

            while ip6tables -t nat -D OUTPUT -j BIGEYE_NAT6 2>/dev/null; do :; done
            ip6tables -t nat -F BIGEYE_NAT6 2>/dev/null || true
            ip6tables -t nat -X BIGEYE_NAT6 2>/dev/null || true
            while ip6tables -t filter -D OUTPUT -j BIGEYE_FILTER6 2>/dev/null; do :; done
            ip6tables -t filter -F BIGEYE_FILTER6 2>/dev/null || true
            ip6tables -t filter -X BIGEYE_FILTER6 2>/dev/null || true
        """.trimIndent()
    }

    fun buildDiagnosticsScript(): String {
        return """
            echo "=== IPv4 NAT (BIGEYE_NAT) ==="
            iptables -t nat -L BIGEYE_NAT -n -v 2>&1 || echo "BIGEYE_NAT inactive"
            echo ""
            echo "=== IPv4 FILTER (BIGEYE_FILTER) ==="
            iptables -t filter -L BIGEYE_FILTER -n -v 2>&1 || echo "BIGEYE_FILTER inactive"
            echo ""
            echo "=== IPv6 FILTER (BIGEYE_FILTER6) ==="
            ip6tables -t filter -L BIGEYE_FILTER6 -n -v 2>&1 || echo "BIGEYE_FILTER6 inactive"
        """.trimIndent()
    }

    private fun isValidLiteralIp(ip: String): Boolean {
        return ip.matches(Regex("""^[0-9a-fA-F.:]+$"""))
    }
}
