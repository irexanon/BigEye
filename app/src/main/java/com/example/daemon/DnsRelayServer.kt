package com.example.daemon

import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

class DnsRelayServer(
    private val port: Int,
    private val upstreamDns: String = "8.8.8.8",
    private val onDnsObserved: (uid: Int, domain: String, resolvedIps: List<String>) -> Unit,
) {
    private val running = AtomicBoolean(false)
    private var socket: DatagramSocket? = null
    private val ipToDomain = ConcurrentHashMap<String, String>()

    fun resolveHostForIp(ip: String): String? = ipToDomain[ip]

    fun start() {
        if (!running.compareAndSet(false, true)) return
        Thread({
            runCatching {
                val srv = DatagramSocket(port, InetAddress.getByName("127.0.0.1"))
                socket = srv
                val buf = ByteArray(4096)
                while (running.get() && !srv.isClosed) {
                    val pkt = DatagramPacket(buf, buf.size)
                    srv.receive(pkt)
                    val queryData = pkt.data.copyOfRange(0, pkt.length)
                    val clientAddress = pkt.address
                    val clientPort = pkt.port
                    Thread({
                        handleQuery(srv, queryData, clientAddress, clientPort)
                    }, "BigEye-DnsWorker").start()
                }
            }
        }, "BigEye-DnsServer").start()
    }

    fun stop() {
        running.set(false)
        runCatching { socket?.close() }
        socket = null
    }

    private fun handleQuery(
        srv: DatagramSocket,
        query: ByteArray,
        clientAddr: InetAddress,
        clientPort: Int,
    ) {
        val domain = parseQueryName(query)
        val callerUid = ProcNetLookup.findUidForLocalPort(clientPort, isUdp = true)

        val response = forwardUdp(query) ?: return
        val out = DatagramPacket(response, response.size, clientAddr, clientPort)
        runCatching { srv.send(out) }

        if (domain.isNotBlank()) {
            val ips = parseAnswerIps(response)
            for (ip in ips) {
                ipToDomain[ip] = domain
            }
            if (callerUid >= 0) {
                onDnsObserved(callerUid, domain, ips)
            }
        }
    }

    private fun forwardUdp(query: ByteArray): ByteArray? {
        return runCatching {
            DatagramSocket().use { upstream ->
                upstream.soTimeout = 3000
                val addr = InetAddress.getByName(upstreamDns)
                upstream.send(DatagramPacket(query, query.size, addr, 53))
                val respBuf = ByteArray(4096)
                val respPkt = DatagramPacket(respBuf, respBuf.size)
                upstream.receive(respPkt)
                respPkt.data.copyOfRange(0, respPkt.length)
            }
        }.getOrNull()
    }

    private fun parseQueryName(packet: ByteArray): String {
        if (packet.size < 13) return ""
        val sb = StringBuilder()
        var idx = 12
        while (idx < packet.size) {
            val len = packet[idx].toInt() and 0xFF
            if (len == 0) break
            if ((len and 0xC0) == 0xC0) break
            idx++
            if (idx + len > packet.size) break
            if (sb.isNotEmpty()) sb.append('.')
            sb.append(String(packet, idx, len, Charsets.US_ASCII))
            idx += len
        }
        return sb.toString().lowercase()
    }

    private fun parseAnswerIps(packet: ByteArray): List<String> {
        if (packet.size < 12) return emptyList()
        val qdCount = ((packet[4].toInt() and 0xFF) shl 8) or (packet[5].toInt() and 0xFF)
        val anCount = ((packet[6].toInt() and 0xFF) shl 8) or (packet[7].toInt() and 0xFF)
        var idx = 12
        repeat(qdCount) {
            idx = skipName(packet, idx) + 4
            if (idx > packet.size) return emptyList()
        }
        val result = mutableListOf<String>()
        repeat(anCount) {
            if (idx >= packet.size) return result
            idx = skipName(packet, idx)
            if (idx + 10 > packet.size) return result
            val type = ((packet[idx].toInt() and 0xFF) shl 8) or (packet[idx + 1].toInt() and 0xFF)
            val rdLen = ((packet[idx + 8].toInt() and 0xFF) shl 8) or (packet[idx + 9].toInt() and 0xFF)
            idx += 10
            if (idx + rdLen > packet.size) return result
            if ((type == 1 && rdLen == 4) || (type == 28 && rdLen == 16)) {
                runCatching {
                    val addr = InetAddress.getByAddress(packet.copyOfRange(idx, idx + rdLen))
                    addr.hostAddress?.let { result.add(it) }
                }
            }
            idx += rdLen
        }
        return result
    }

    private fun skipName(packet: ByteArray, start: Int): Int {
        var idx = start
        while (idx < packet.size) {
            val len = packet[idx].toInt() and 0xFF
            if (len == 0) return idx + 1
            if ((len and 0xC0) == 0xC0) return idx + 2
            idx += len + 1
        }
        return idx
    }
}
