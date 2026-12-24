package com.example.capture

import com.example.data.local.ConnectionEventEntity
import com.example.data.local.TrafficFlowEntity
import com.example.ui.common.parseHeadersList
import java.io.ByteArrayOutputStream
import java.io.OutputStream
import java.net.Inet6Address
import java.net.InetAddress
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * RFC-compliant PCAPNG writer producing valid Section Header Block (SHB),
 * Interface Description Block (IDB), and Enhanced Packet Blocks (EPB) readable by Wireshark.
 */
object PcapngWriter {

    private const val BLOCK_SHB = 0x0A0D0D0A
    private const val BLOCK_IDB = 0x00000001
    private const val BLOCK_EPB = 0x00000006
    private const val BYTE_ORDER_MAGIC = 0x1A2B3C4D
    private const val LINKTYPE_ETHERNET = 1

    private val localIp4 = byteArrayOf(10, 0, 2, 15)
    private val localIp6 = byteArrayOf(
        0xfd.toByte(), 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00,
        0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x01,
    )

    fun write(
        out: OutputStream,
        flows: List<TrafficFlowEntity>,
        connections: List<ConnectionEventEntity> = emptyList(),
    ) {
        writeSectionHeaderBlock(out)
        writeInterfaceDescriptionBlock(out)

        var seqCounter = 1000

        for (flow in flows.sortedBy { it.timestamp }) {
            val remoteBytes = parseIpLiteralOrFallback(flow.remoteIp.ifBlank { flow.host })
            val isV6 = remoteBytes.size == 16
            val clientPort = 40000 + ((flow.id.toInt() and 0x3FFF))
            val serverPort = flow.port.coerceIn(1, 65535)

            // Request packet (client -> server)
            val reqHeaders = parseHeadersList(flow.requestHeadersJson)
            val reqRaw = buildString {
                append("${flow.method} ${flow.path.ifBlank { "/" }} HTTP/1.1\r\n")
                append("Host: ${flow.host}\r\n")
                reqHeaders.forEach { (k, v) ->
                    if (!k.equals("Host", true)) append("$k: $v\r\n")
                }
                append("\r\n")
                append(flow.requestBody.take(16_384))
            }.toByteArray(Charsets.UTF_8)

            val reqFrame = if (isV6) {
                buildEthernetIpv6TcpFrame(
                    srcIp = localIp6,
                    dstIp = remoteBytes,
                    srcPort = clientPort,
                    dstPort = serverPort,
                    seq = seqCounter,
                    ack = 1,
                    payload = reqRaw,
                )
            } else {
                buildEthernetIpv4TcpFrame(
                    srcIp = localIp4,
                    dstIp = remoteBytes,
                    srcPort = clientPort,
                    dstPort = serverPort,
                    seq = seqCounter,
                    ack = 1,
                    payload = reqRaw,
                )
            }
            seqCounter += reqRaw.size.coerceAtLeast(1)
            writeEnhancedPacketBlock(out, flow.timestamp * 1000L, reqFrame)

            // Response packet (server -> client)
            if (flow.statusCode > 0 || flow.responseBody.isNotBlank()) {
                val resHeaders = parseHeadersList(flow.responseHeadersJson)
                val resRaw = buildString {
                    append("HTTP/1.1 ${flow.statusCode.coerceAtLeast(200)} OK\r\n")
                    resHeaders.forEach { (k, v) -> append("$k: $v\r\n") }
                    append("\r\n")
                    append(flow.responseBody.take(16_384))
                }.toByteArray(Charsets.UTF_8)

                val resFrame = if (isV6) {
                    buildEthernetIpv6TcpFrame(
                        srcIp = remoteBytes,
                        dstIp = localIp6,
                        srcPort = serverPort,
                        dstPort = clientPort,
                        seq = 1,
                        ack = seqCounter,
                        payload = resRaw,
                    )
                } else {
                    buildEthernetIpv4TcpFrame(
                        srcIp = remoteBytes,
                        dstIp = localIp4,
                        srcPort = serverPort,
                        dstPort = clientPort,
                        seq = 1,
                        ack = seqCounter,
                        payload = resRaw,
                    )
                }
                val resTsMicros = (flow.timestamp + flow.durationMs.coerceAtLeast(1L)) * 1000L
                writeEnhancedPacketBlock(out, resTsMicros, resFrame)
            }
        }

        for (conn in connections.sortedBy { it.timestamp }) {
            val remoteBytes = parseIpLiteralOrFallback(conn.remoteIp.ifBlank { conn.domain })
            val isV6 = remoteBytes.size == 16
            val payload = "${conn.protocol} ${conn.domain} blocked=${conn.blocked} ${conn.blockReason}".toByteArray(Charsets.UTF_8)
            val srcPort = 51000 + ((conn.id.toInt() and 0x1FFF))
            val dstPort = conn.remotePort.coerceIn(1, 65535)
            val isUdp = conn.protocol.equals("UDP", true) || conn.protocol.equals("DNS", true)
            val frame = when {
                isV6 && isUdp -> buildEthernetIpv6UdpFrame(localIp6, remoteBytes, srcPort, dstPort, payload)
                isV6 -> buildEthernetIpv6TcpFrame(localIp6, remoteBytes, srcPort, dstPort, seqCounter++, 0, payload)
                isUdp -> buildEthernetIpv4UdpFrame(localIp4, remoteBytes, srcPort, dstPort, payload)
                else -> buildEthernetIpv4TcpFrame(localIp4, remoteBytes, srcPort, dstPort, seqCounter++, 0, payload)
            }
            writeEnhancedPacketBlock(out, conn.timestamp * 1000L, frame)
        }
        out.flush()
    }

    fun toByteArray(
        flows: List<TrafficFlowEntity>,
        connections: List<ConnectionEventEntity> = emptyList(),
    ): ByteArray {
        val baos = ByteArrayOutputStream()
        write(baos, flows, connections)
        return baos.toByteArray()
    }

    private fun writeSectionHeaderBlock(out: OutputStream) {
        val totalLen = 28
        val buf = ByteBuffer.allocate(totalLen).order(ByteOrder.LITTLE_ENDIAN)
        buf.putInt(BLOCK_SHB)
        buf.putInt(totalLen)
        buf.putInt(BYTE_ORDER_MAGIC)
        buf.putShort(1) // major
        buf.putShort(0) // minor
        buf.putLong(-1L) // unspecified section length
        buf.putInt(totalLen)
        out.write(buf.array())
    }

    private fun writeInterfaceDescriptionBlock(out: OutputStream) {
        val totalLen = 20
        val buf = ByteBuffer.allocate(totalLen).order(ByteOrder.LITTLE_ENDIAN)
        buf.putInt(BLOCK_IDB)
        buf.putInt(totalLen)
        buf.putShort(LINKTYPE_ETHERNET.toShort())
        buf.putShort(0)
        buf.putInt(65535) // snaplen
        buf.putInt(totalLen)
        out.write(buf.array())
    }

    private fun writeEnhancedPacketBlock(out: OutputStream, timestampMicros: Long, packetData: ByteArray) {
        val capLen = packetData.size
        val paddedLen = (capLen + 3) and 3.inv()
        val totalLen = 32 + paddedLen
        val buf = ByteBuffer.allocate(totalLen).order(ByteOrder.LITTLE_ENDIAN)
        buf.putInt(BLOCK_EPB)
        buf.putInt(totalLen)
        buf.putInt(0) // interface_id
        buf.putInt((timestampMicros ushr 32).toInt())
        buf.putInt((timestampMicros and 0xFFFFFFFFL).toInt())
        buf.putInt(capLen)
        buf.putInt(capLen)
        buf.put(packetData)
        repeat(paddedLen - capLen) { buf.put(0) }
        buf.putInt(totalLen)
        out.write(buf.array())
    }

    private fun buildEthernetIpv4TcpFrame(
        srcIp: ByteArray,
        dstIp: ByteArray,
        srcPort: Int,
        dstPort: Int,
        seq: Int,
        ack: Int,
        payload: ByteArray,
    ): ByteArray {
        val clippedPayload = if (payload.size > 60_000) payload.copyOf(60_000) else payload
        val ipHeaderLen = 20
        val tcpHeaderLen = 20
        val ipTotalLen = ipHeaderLen + tcpHeaderLen + clippedPayload.size
        val frame = ByteArray(14 + ipTotalLen)
        val buf = ByteBuffer.wrap(frame).order(ByteOrder.BIG_ENDIAN)

        // Ethernet II header (14 bytes)
        buf.put(byteArrayOf(0x02, 0x00, 0x00, 0x00, 0x00, 0x02)) // dst mac
        buf.put(byteArrayOf(0x02, 0x00, 0x00, 0x00, 0x00, 0x01)) // src mac
        buf.putShort(0x0800) // IPv4

        // IPv4 header (20 bytes)
        val ipStart = buf.position()
        buf.put(0x45.toByte()) // version 4, IHL 5
        buf.put(0x00.toByte())
        buf.putShort(ipTotalLen.toShort())
        buf.putShort(0x1234)
        buf.putShort(0x4000) // DF
        buf.put(64.toByte()) // TTL
        buf.put(6.toByte()) // TCP
        buf.putShort(0) // checksum placeholder
        buf.put(srcIp)
        buf.put(dstIp)
        val ipChecksum = ipv4HeaderChecksum(frame, ipStart, ipHeaderLen)
        buf.putShort(ipStart + 10, ipChecksum.toShort())

        // TCP header (20 bytes)
        buf.putShort(srcPort.toShort())
        buf.putShort(dstPort.toShort())
        buf.putInt(seq)
        buf.putInt(ack)
        buf.put(0x50.toByte()) // data offset = 5 (20 bytes)
        buf.put(0x18.toByte()) // PSH + ACK
        buf.putShort(65535.toShort())
        buf.putShort(0)
        buf.putShort(0)

        buf.put(clippedPayload)
        return frame
    }

    private fun buildEthernetIpv6TcpFrame(
        srcIp: ByteArray,
        dstIp: ByteArray,
        srcPort: Int,
        dstPort: Int,
        seq: Int,
        ack: Int,
        payload: ByteArray,
    ): ByteArray {
        val clippedPayload = if (payload.size > 60_000) payload.copyOf(60_000) else payload
        val payloadLen = 20 + clippedPayload.size
        val frame = ByteArray(14 + 40 + payloadLen)
        val buf = ByteBuffer.wrap(frame).order(ByteOrder.BIG_ENDIAN)

        buf.put(byteArrayOf(0x02, 0x00, 0x00, 0x00, 0x00, 0x02))
        buf.put(byteArrayOf(0x02, 0x00, 0x00, 0x00, 0x00, 0x01))
        buf.putShort(0x86DD.toShort()) // IPv6

        buf.putInt(0x60000000) // Version 6, Traffic class 0, Flow label 0
        buf.putShort(payloadLen.toShort())
        buf.put(6.toByte()) // Next Header: TCP
        buf.put(64.toByte()) // Hop Limit
        buf.put(srcIp)
        buf.put(dstIp)

        buf.putShort(srcPort.toShort())
        buf.putShort(dstPort.toShort())
        buf.putInt(seq)
        buf.putInt(ack)
        buf.put(0x50.toByte())
        buf.put(0x18.toByte())
        buf.putShort(65535.toShort())
        buf.putShort(0)
        buf.putShort(0)
        buf.put(clippedPayload)
        return frame
    }

    private fun buildEthernetIpv4UdpFrame(
        srcIp: ByteArray,
        dstIp: ByteArray,
        srcPort: Int,
        dstPort: Int,
        payload: ByteArray,
    ): ByteArray {
        val clippedPayload = if (payload.size > 60_000) payload.copyOf(60_000) else payload
        val ipHeaderLen = 20
        val udpLen = 8 + clippedPayload.size
        val ipTotalLen = ipHeaderLen + udpLen
        val frame = ByteArray(14 + ipTotalLen)
        val buf = ByteBuffer.wrap(frame).order(ByteOrder.BIG_ENDIAN)

        buf.put(byteArrayOf(0x02, 0x00, 0x00, 0x00, 0x00, 0x02))
        buf.put(byteArrayOf(0x02, 0x00, 0x00, 0x00, 0x00, 0x01))
        buf.putShort(0x0800)

        val ipStart = buf.position()
        buf.put(0x45.toByte())
        buf.put(0x00.toByte())
        buf.putShort(ipTotalLen.toShort())
        buf.putShort(0x1235)
        buf.putShort(0x4000)
        buf.put(64.toByte())
        buf.put(17.toByte()) // UDP
        buf.putShort(0)
        buf.put(srcIp)
        buf.put(dstIp)
        val ipChecksum = ipv4HeaderChecksum(frame, ipStart, ipHeaderLen)
        buf.putShort(ipStart + 10, ipChecksum.toShort())

        buf.putShort(srcPort.toShort())
        buf.putShort(dstPort.toShort())
        buf.putShort(udpLen.toShort())
        buf.putShort(0)
        buf.put(clippedPayload)
        return frame
    }

    private fun buildEthernetIpv6UdpFrame(
        srcIp: ByteArray,
        dstIp: ByteArray,
        srcPort: Int,
        dstPort: Int,
        payload: ByteArray,
    ): ByteArray {
        val clippedPayload = if (payload.size > 60_000) payload.copyOf(60_000) else payload
        val udpLen = 8 + clippedPayload.size
        val frame = ByteArray(14 + 40 + udpLen)
        val buf = ByteBuffer.wrap(frame).order(ByteOrder.BIG_ENDIAN)

        buf.put(byteArrayOf(0x02, 0x00, 0x00, 0x00, 0x00, 0x02))
        buf.put(byteArrayOf(0x02, 0x00, 0x00, 0x00, 0x00, 0x01))
        buf.putShort(0x86DD.toShort())

        buf.putInt(0x60000000)
        buf.putShort(udpLen.toShort())
        buf.put(17.toByte()) // Next Header: UDP
        buf.put(64.toByte())
        buf.put(srcIp)
        buf.put(dstIp)

        buf.putShort(srcPort.toShort())
        buf.putShort(dstPort.toShort())
        buf.putShort(udpLen.toShort())
        buf.putShort(0)
        buf.put(clippedPayload)
        return frame
    }

    private fun ipv4HeaderChecksum(buf: ByteArray, offset: Int, len: Int): Int {
        var sum = 0
        var i = offset
        while (i < offset + len) {
            val word = ((buf[i].toInt() and 0xFF) shl 8) or (buf[i + 1].toInt() and 0xFF)
            sum += word
            if ((sum and 0xFFFF0000.toInt()) != 0) {
                sum = (sum and 0xFFFF) + (sum ushr 16)
            }
            i += 2
        }
        return sum.inv() and 0xFFFF
    }

    private fun parseIpLiteralOrFallback(hostOrIp: String): ByteArray {
        val cleaned = hostOrIp.trim().removePrefix("[").removeSuffix("]")
        val parts = cleaned.split('.')
        if (parts.size == 4 && parts.all { it.toIntOrNull() in 0..255 }) {
            return ByteArray(4) { parts[it].toInt().toByte() }
        }
        if (cleaned.contains(':')) {
            val v6 = runCatching { InetAddress.getByName(cleaned) as? Inet6Address }.getOrNull()
            if (v6 != null) return v6.address
        }
        // Deterministic RFC 5737 documentation IP derived from hostname hash (no DNS network call)
        val h = hostOrIp.hashCode()
        return byteArrayOf(198.toByte(), 51, 100, ((h and 0xFE) or 1).toByte())
    }
}
