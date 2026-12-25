package com.example.root

import com.example.daemon.BigEyeRootDaemon
import com.example.daemon.DaemonProtocolVersion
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
        pcapEnabled: Boolean = false,
    ): String {
        val sb = StringBuilder()
        sb.appendLine(buildTeardownScript())

        val hasInspectedApps = globalCaptureAll || policies.any { it.inspectHttps && !it.blockNetwork }
        val uidsWithDomainBlocks = domainRules.filter { it.blockTraffic }.map { it.uid }.distinct()
        val needsDns = interceptDnsForAll || hasInspectedApps || uidsWithDomainBlocks.isNotEmpty()
        val dnsUids = (policies.filter { it.inspectHttps && !it.blockNetwork }.map { it.uid } + uidsWithDomainBlocks).distinct()

        // 1. IPv4 NAT chain (DNS relay + per-app opt-in HTTP/HTTPS redirection)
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

        // 2. IPv6 NAT chain (dual-stack DNS + HTTP/HTTPS redirect, gracefully ignored if kernel lacks ip6table_nat)
        sb.appendLine("ip6tables -t nat -N BIGEYE_NAT6 2>/dev/null || ip6tables -t nat -F BIGEYE_NAT6 2>/dev/null || true")
        sb.appendLine("ip6tables -t nat -I OUTPUT 1 -j BIGEYE_NAT6 2>/dev/null || true")
        sb.appendLine("ip6tables -t nat -A BIGEYE_NAT6 -m owner --uid-owner 0 -j RETURN 2>/dev/null || true")
        if (appUid > 0) {
            sb.appendLine("ip6tables -t nat -A BIGEYE_NAT6 -m owner --uid-owner $appUid -j RETURN 2>/dev/null || true")
        }
        sb.appendLine("ip6tables -t nat -A BIGEYE_NAT6 -d ::1/128 -j RETURN 2>/dev/null || true")

        if (needsDns) {
            if (interceptDnsForAll || globalCaptureAll) {
                sb.appendLine("ip6tables -t nat -A BIGEYE_NAT6 -m owner --uid-owner 10000-99999 -p udp --dport 53 -j REDIRECT --to-ports $dnsPort 2>/dev/null || true")
            } else {
                for (uid in dnsUids) {
                    sb.appendLine("ip6tables -t nat -A BIGEYE_NAT6 -m owner --uid-owner $uid -p udp --dport 53 -j REDIRECT --to-ports $dnsPort 2>/dev/null || true")
                }
            }
        }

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

        // 3. Dual-stack FILTER firewall chains (per-UID block + QUIC fallback drop for inspected apps).
        // Domain blocking is intentionally enforced at DNS NXDOMAIN + TLS SNI + HTTP Host layers
        // rather than blocking shared CDN IP addresses in iptables.
        sb.appendLine(buildFilterOnlyScript(appUid, globalCaptureAll, policies))

        if (pcapEnabled) {
            sb.appendLine(buildNflogScript(appUid, globalCaptureAll, policies))
        }

        return sb.toString()
    }

    fun buildNflogScript(
        appUid: Int,
        globalCaptureAll: Boolean,
        policies: List<AppInspectionPolicyEntity>,
        nflogGroup: Int = 100,
    ): String {
        val sb = StringBuilder()
        sb.appendLine("iptables -t filter -N BIGEYE_NFLOG 2>/dev/null || iptables -t filter -F BIGEYE_NFLOG")
        sb.appendLine("iptables -t filter -I OUTPUT 1 -j BIGEYE_NFLOG 2>/dev/null || true")
        sb.appendLine("iptables -t filter -A BIGEYE_NFLOG -m owner --uid-owner 0 -j RETURN 2>/dev/null || true")
        if (appUid > 0) {
            sb.appendLine("iptables -t filter -A BIGEYE_NFLOG -m owner --uid-owner $appUid -j RETURN 2>/dev/null || true")
        }

        sb.appendLine("ip6tables -t filter -N BIGEYE_NFLOG6 2>/dev/null || ip6tables -t filter -F BIGEYE_NFLOG6")
        sb.appendLine("ip6tables -t filter -I OUTPUT 1 -j BIGEYE_NFLOG6 2>/dev/null || true")
        sb.appendLine("ip6tables -t filter -A BIGEYE_NFLOG6 -m owner --uid-owner 0 -j RETURN 2>/dev/null || true")
        if (appUid > 0) {
            sb.appendLine("ip6tables -t filter -A BIGEYE_NFLOG6 -m owner --uid-owner $appUid -j RETURN 2>/dev/null || true")
        }

        val targetUids = policies.filter { it.inspectHttps && !it.blockNetwork }.map { it.uid }.distinct()
        if (globalCaptureAll || targetUids.isEmpty()) {
            sb.appendLine("iptables -t filter -A BIGEYE_NFLOG -m owner --uid-owner 10000-99999 -j NFLOG --nflog-group $nflogGroup 2>/dev/null || true")
            sb.appendLine("ip6tables -t filter -A BIGEYE_NFLOG6 -m owner --uid-owner 10000-99999 -j NFLOG --nflog-group $nflogGroup 2>/dev/null || true")
        } else {
            for (uid in targetUids) {
                sb.appendLine("iptables -t filter -A BIGEYE_NFLOG -m owner --uid-owner $uid -j NFLOG --nflog-group $nflogGroup 2>/dev/null || true")
                sb.appendLine("ip6tables -t filter -A BIGEYE_NFLOG6 -m owner --uid-owner $uid -j NFLOG --nflog-group $nflogGroup 2>/dev/null || true")
            }
        }
        return sb.toString()
    }

    fun buildFilterOnlyScript(
        appUid: Int,
        globalCaptureAll: Boolean,
        policies: List<AppInspectionPolicyEntity>,
    ): String {
        val sb = StringBuilder()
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
        return sb.toString()
    }

    /**
     * Safe boot script: launches the root daemon FIRST and only applies NAT REDIRECT rules
     * once the daemon is verified alive. If the daemon fails to start, NAT redirects are NEVER
     * applied so the device cannot lose internet connectivity after a reboot.
     */
    fun buildSafeBootScript(
        packageName: String,
        appUid: Int,
        proxyPort: Int,
        dnsPort: Int,
        caCertPath: String,
        caKeyPath: String,
        globalCaptureAll: Boolean,
        interceptDnsForAll: Boolean,
        policies: List<AppInspectionPolicyEntity>,
        domainRules: List<DomainRuleEntity>,
        browserCaCertPath: String = "",
        browserCaKeyPath: String = "",
    ): String {
        require(Regex("^[a-zA-Z0-9._]+$").matches(packageName)) {
            "Invalid package name: $packageName"
        }
        val daemonClass = BigEyeRootDaemon::class.java.name
        val socketName = DaemonProtocolVersion.UNIX_SOCKET_NAME
        val safeProxyPort = proxyPort.coerceIn(1, 65535)
        val safeDnsPort = dnsPort.coerceIn(1, 65535)
        val proxyPortHex = String.format("%04X", safeProxyPort)
        val quotedPkg = SystemCaManager.shellSingleQuote(packageName)
        val quotedCert = SystemCaManager.shellSingleQuote(caCertPath)
        val quotedKey = SystemCaManager.shellSingleQuote(caKeyPath)
        val browserCaArgs = if (browserCaCertPath.isNotBlank() && browserCaKeyPath.isNotBlank()) {
            val quotedBrowserCert = SystemCaManager.shellSingleQuote(browserCaCertPath)
            val quotedBrowserKey = SystemCaManager.shellSingleQuote(browserCaKeyPath)
            "        --browser-ca-cert-file=$quotedBrowserCert \\\n        --browser-ca-key-file=$quotedBrowserKey \\\n"
        } else {
            ""
        }
        val applyFull = buildApplyScript(
            appUid = appUid,
            proxyPort = safeProxyPort,
            dnsPort = safeDnsPort,
            globalCaptureAll = globalCaptureAll,
            interceptDnsForAll = interceptDnsForAll,
            policies = policies,
            domainRules = domainRules,
        )
        val filterOnly = buildFilterOnlyScript(appUid, globalCaptureAll = false, policies = policies)
        val teardown = buildTeardownScript()

        return """
#!/system/bin/sh
sleep 15
APK_PATH=${'$'}(pm path $quotedPkg 2>/dev/null | head -n 1 | cut -d: -f2)
if [ -n "${'$'}APK_PATH" ] && [ -f "${'$'}APK_PATH" ]; then
    CLASSPATH="${'$'}APK_PATH" nohup /system/bin/app_process /system/bin $daemonClass \
        --socket-name=$socketName \
        --client-uid=$appUid \
        --proxy-port=$safeProxyPort \
        --dns-port=$safeDnsPort \
        --ca-cert-file=$quotedCert \
        --ca-key-file=$quotedKey \
$browserCaArgs        >/dev/null 2>&1 &
    DAEMON_PID=${'$'}!
    READY=0
    for i in 1 2 3 4 5 6 7 8 9 10 11 12 13 14 15 16 17 18 19 20; do
        sleep 1
        if ! kill -0 "${'$'}DAEMON_PID" 2>/dev/null; then
            break
        fi
        SOCK_OK=0
        PORT_OK=0
        if grep -q "@$socketName" /proc/net/unix 2>/dev/null; then
            SOCK_OK=1
        fi
        if grep -qi ":${proxyPortHex} " /proc/net/tcp /proc/net/tcp6 2>/dev/null; then
            PORT_OK=1
        fi
        if [ "${'$'}SOCK_OK" = "1" ] && [ "${'$'}PORT_OK" = "1" ]; then
            READY=1
            break
        fi
    done
    if [ "${'$'}READY" = "1" ]; then
$applyFull
        (
            while kill -0 "${'$'}DAEMON_PID" 2>/dev/null; do
                sleep 3
            done
$teardown
        ) >/dev/null 2>&1 &
        exit 0
    fi
    kill "${'$'}DAEMON_PID" 2>/dev/null || true
fi
# Fallback: daemon not running — NEVER apply NAT redirects; only apply per-app filter blocks
$teardown
$filterOnly
        """.trimIndent()
    }

    /**
     * Background watchdog that monitors the daemon PID and immediately tears down NAT/FILTER chains
     * if the daemon dies unexpectedly, guaranteeing the phone never loses internet.
     */
    fun buildWatchdogScript(daemonPid: Int): String {
        val teardown = buildTeardownScript()
        return """
            (
                while kill -0 $daemonPid 2>/dev/null; do
                    sleep 2
                done
                $teardown
            ) >/dev/null 2>&1 &
        """.trimIndent()
    }

    fun buildTeardownScript(): String {
        return """
            while iptables -t nat -D OUTPUT -j BIGEYE_NAT 2>/dev/null; do :; done
            iptables -t nat -F BIGEYE_NAT 2>/dev/null || true
            iptables -t nat -X BIGEYE_NAT 2>/dev/null || true
            while iptables -t filter -D OUTPUT -j BIGEYE_FILTER 2>/dev/null; do :; done
            iptables -t filter -F BIGEYE_FILTER 2>/dev/null || true
            iptables -t filter -X BIGEYE_FILTER 2>/dev/null || true

            while iptables -t filter -D OUTPUT -j BIGEYE_NFLOG 2>/dev/null; do :; done
            iptables -t filter -F BIGEYE_NFLOG 2>/dev/null || true
            iptables -t filter -X BIGEYE_NFLOG 2>/dev/null || true

            while ip6tables -t nat -D OUTPUT -j BIGEYE_NAT6 2>/dev/null; do :; done
            ip6tables -t nat -F BIGEYE_NAT6 2>/dev/null || true
            ip6tables -t nat -X BIGEYE_NAT6 2>/dev/null || true
            while ip6tables -t filter -D OUTPUT -j BIGEYE_FILTER6 2>/dev/null; do :; done
            ip6tables -t filter -F BIGEYE_FILTER6 2>/dev/null || true
            ip6tables -t filter -X BIGEYE_FILTER6 2>/dev/null || true
            while ip6tables -t filter -D OUTPUT -j BIGEYE_NFLOG6 2>/dev/null; do :; done
            ip6tables -t filter -F BIGEYE_NFLOG6 2>/dev/null || true
            ip6tables -t filter -X BIGEYE_NFLOG6 2>/dev/null || true
        """.trimIndent()
    }

    /**
     * One-tap Panic Restore script: removes every BigEye iptables/ip6tables rule,
     * kills any running daemon, unmounts BigEye CA bind mounts, and deletes boot scripts.
     */
    fun buildPanicRestoreScript(caHashName: String, browserCaHashName: String? = null): String {
        return """
            ${buildTeardownScript()}
            pkill -f com.example.daemon.BigEyeRootDaemon 2>/dev/null || true
            rm -f /data/adb/service.d/bigeye_firewall.sh 2>/dev/null || true
            rm -f /data/adb/service.d/bigeye_ca.sh 2>/dev/null || true
            rm -rf /data/adb/bigeye 2>/dev/null || true
            ${SystemCaManager.buildUninstallScript(caHashName, browserCaHashName)}
        """.trimIndent()
    }

    fun buildDiagnosticsScript(): String {
        return """
            echo "=== IPv4 NAT (BIGEYE_NAT) ==="
            iptables -t nat -L BIGEYE_NAT -n -v 2>&1 || echo "BIGEYE_NAT inactive"
            echo ""
            echo "=== IPv6 NAT (BIGEYE_NAT6) ==="
            ip6tables -t nat -L BIGEYE_NAT6 -n -v 2>&1 || echo "BIGEYE_NAT6 inactive"
            echo ""
            echo "=== IPv4 FILTER (BIGEYE_FILTER) ==="
            iptables -t filter -L BIGEYE_FILTER -n -v 2>&1 || echo "BIGEYE_FILTER inactive"
            echo ""
            echo "=== IPv6 FILTER (BIGEYE_FILTER6) ==="
            ip6tables -t filter -L BIGEYE_FILTER6 -n -v 2>&1 || echo "BIGEYE_FILTER6 inactive"
            echo ""
            echo "=== NFLOG PCAP CHAINS ==="
            iptables -t filter -L BIGEYE_NFLOG -n -v 2>&1 || echo "BIGEYE_NFLOG inactive"
            ip6tables -t filter -L BIGEYE_NFLOG6 -n -v 2>&1 || echo "BIGEYE_NFLOG6 inactive"
        """.trimIndent()
    }
}
