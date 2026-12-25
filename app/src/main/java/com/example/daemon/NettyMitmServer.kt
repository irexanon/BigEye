package com.example.daemon

import io.netty.bootstrap.ServerBootstrap
import io.netty.buffer.ByteBuf
import io.netty.buffer.Unpooled
import io.netty.channel.Channel
import io.netty.channel.ChannelFutureListener
import io.netty.channel.ChannelHandlerContext
import io.netty.channel.ChannelInboundHandlerAdapter
import io.netty.channel.ChannelInitializer
import io.netty.channel.ChannelOption
import io.netty.channel.SimpleChannelInboundHandler
import io.netty.channel.nio.NioEventLoopGroup
import io.netty.channel.socket.SocketChannel
import io.netty.channel.socket.nio.NioServerSocketChannel
import io.netty.handler.codec.ByteToMessageDecoder
import io.netty.handler.codec.http.DefaultFullHttpResponse
import io.netty.handler.codec.http.DefaultHttpContent
import io.netty.handler.codec.http.DefaultHttpResponse
import io.netty.handler.codec.http.FullHttpRequest
import io.netty.handler.codec.http.HttpHeaderNames
import io.netty.handler.codec.http.HttpHeaderValues
import io.netty.handler.codec.http.HttpObjectAggregator
import io.netty.handler.codec.http.HttpResponseStatus
import io.netty.handler.codec.http.HttpServerCodec
import io.netty.handler.codec.http.HttpVersion
import io.netty.handler.codec.http.LastHttpContent
import io.netty.handler.codec.http.websocketx.BinaryWebSocketFrame
import io.netty.handler.codec.http.websocketx.CloseWebSocketFrame
import io.netty.handler.codec.http.websocketx.TextWebSocketFrame
import io.netty.handler.codec.http.websocketx.WebSocketFrame
import io.netty.handler.codec.http.websocketx.WebSocketServerProtocolHandler
import io.netty.handler.codec.http2.Http2FrameCodecBuilder
import io.netty.handler.codec.http2.Http2MultiplexHandler
import io.netty.handler.codec.http2.Http2StreamFrameToHttpObjectCodec
import io.netty.handler.ssl.ApplicationProtocolConfig
import io.netty.handler.ssl.ApplicationProtocolNames
import io.netty.handler.ssl.ApplicationProtocolNegotiationHandler
import io.netty.handler.ssl.SniHandler
import io.netty.handler.ssl.SslContext
import io.netty.handler.ssl.SslContextBuilder
import io.netty.handler.ssl.SslHandshakeCompletionEvent
import io.netty.handler.ssl.SslProvider
import io.netty.util.Mapping
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString.Companion.toByteString
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.Collections
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.ThreadFactory
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.zip.GZIPInputStream
import java.util.zip.Inflater
import java.util.zip.InflaterInputStream

class NettyMitmServer(
    private val port: Int,
    @Volatile private var certManager: DynamicCertManager,
    private val ruleEngine: MitmRuleEngine,
    private val dnsRelay: DnsRelayServer,
    private val onFlowCaptured: (DaemonEvent.FlowCaptured) -> Unit,
    private val onConnectionObserved: (DaemonEvent.ConnectionObserved) -> Unit = {},
    @Volatile private var browserCertManager: DynamicCertManager? = null,
) {
    private val bossGroup = NioEventLoopGroup(1)
    private val workerGroup = NioEventLoopGroup(4)
    private var serverChannelV4: Channel? = null
    private var serverChannelV6: Channel? = null
    val activeConnections = AtomicInteger(0)

    @Volatile
    var ipv6Bound: Boolean = false
        private set

    @Volatile
    private var blockedDomains: List<DaemonDomainBlock> = emptyList()

    @Volatile
    private var browserUids: Set<Int> = emptySet()

    private val relayThreadCounter = AtomicInteger(1)
    private val relayExecutor = ThreadPoolExecutor(
        4,
        48,
        60L,
        TimeUnit.SECONDS,
        ArrayBlockingQueue(512),
        ThreadFactory { r -> Thread(r, "BigEye-Relay-${relayThreadCounter.getAndIncrement()}").apply { isDaemon = true } },
        ThreadPoolExecutor.AbortPolicy(),
    )

    private val sslContextCacheLock = Any()
    private val sslContextCache = Collections.synchronizedMap(
        object : LinkedHashMap<String, SslContext>(128, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, SslContext>?): Boolean {
                return size > 256
            }
        }
    )

    // Disable automatic transparent gzip so we preserve original wire bytes & Content-Encoding unless rewritten
    private val upstreamClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(45, TimeUnit.SECONDS)
        .followRedirects(false)
        .followSslRedirects(false)
        .retryOnConnectionFailure(true)
        .build()

    fun updateCertManager(manager: DynamicCertManager) {
        certManager = manager
        synchronized(sslContextCacheLock) {
            sslContextCache.clear()
        }
    }

    fun updateBrowserCertManager(manager: DynamicCertManager?) {
        browserCertManager = manager
        synchronized(sslContextCacheLock) {
            sslContextCache.clear()
        }
    }

    fun updateBrowserUids(uids: Set<Int>) {
        browserUids = uids
    }

    fun updateBlockedDomains(rules: List<DaemonDomainBlock>) {
        blockedDomains = rules
    }

    fun start() {
        val bootstrap = ServerBootstrap()
            .group(bossGroup, workerGroup)
            .channel(NioServerSocketChannel::class.java)
            .childOption(ChannelOption.TCP_NODELAY, true)
            .childOption(ChannelOption.SO_KEEPALIVE, true)
            .childHandler(object : ChannelInitializer<SocketChannel>() {
                override fun initChannel(ch: SocketChannel) {
                    activeConnections.incrementAndGet()
                    ch.closeFuture().addListener { activeConnections.decrementAndGet() }

                    val remotePort = ch.remoteAddress()?.port ?: -1
                    val uid = if (remotePort > 0) ProcNetLookup.findUidForLocalPort(remotePort, isUdp = false) else -1
                    val origDest = if (remotePort > 0) ProcNetLookup.findOriginalDestination(remotePort) else null

                    ch.pipeline().addLast(
                        "detect",
                        ProtocolDetectDecoder(
                            initialUid = uid,
                            remotePort = remotePort,
                            origHost = origDest?.first,
                            origPort = origDest?.second ?: 443,
                        ),
                    )
                }
            })

        serverChannelV4 = bootstrap.bind("127.0.0.1", port).sync().channel()
        // Bind IPv6 loopback as well so ip6tables NAT redirects work seamlessly on dual-stack networks
        runCatching {
            serverChannelV6 = bootstrap.bind("::1", port).sync().channel()
            ipv6Bound = true
        }.onFailure {
            ipv6Bound = false
        }
    }

    fun stop() {
        ipv6Bound = false
        runCatching { serverChannelV4?.close()?.syncUninterruptibly() }
        runCatching { serverChannelV6?.close()?.syncUninterruptibly() }
        runCatching { relayExecutor.shutdownNow() }
        runCatching { upstreamClient.dispatcher.cancelAll() }
        runCatching { upstreamClient.dispatcher.executorService.shutdownNow() }
        runCatching { upstreamClient.connectionPool.evictAll() }
        synchronized(sslContextCacheLock) { sslContextCache.clear() }
        runCatching { bossGroup.shutdownGracefully() }
        runCatching { workerGroup.shutdownGracefully() }
    }

    private fun isDomainBlocked(uid: Int, host: String): Boolean {
        val clean = host.lowercase().trimEnd('.')
        return blockedDomains.any { rule ->
            if (rule.uid != uid) return@any false
            val target = rule.domain.lowercase().trimEnd('.')
            clean == target || (rule.includeSubdomains && clean.endsWith(".$target"))
        }
    }

    private inner class ProtocolDetectDecoder(
        private val initialUid: Int,
        private val remotePort: Int,
        private val origHost: String?,
        private val origPort: Int,
    ) : ByteToMessageDecoder() {
        override fun decode(ctx: ChannelHandlerContext, input: ByteBuf, out: MutableList<Any>) {
            if (input.readableBytes() < 3) return
            val uid = if (initialUid >= 0) {
                initialUid
            } else if (remotePort > 0) {
                ProcNetLookup.findUidForLocalPort(remotePort, isUdp = false)
            } else {
                -1
            }
            val b0 = input.getByte(input.readerIndex()).toInt() and 0xFF
            val b1 = input.getByte(input.readerIndex() + 1).toInt() and 0xFF
            val isTlsClientHello = (b0 == 0x16 && b1 == 0x03)

            val pipeline = ctx.pipeline()
            if (isTlsClientHello) {
                var resolvedSniHost: String? = null
                val sniMapping = Mapping<String, SslContext> { sniHost ->
                    val targetHost = sniHost?.takeIf { it.isNotBlank() }
                        ?: origHost?.let { dnsRelay.resolveHostForIp(it) ?: it }
                        ?: "unknown.host"
                    resolvedSniHost = targetHost
                    if (isDomainBlocked(uid, targetHost)) {
                        onConnectionObserved(
                            DaemonEvent.ConnectionObserved(
                                uid = uid,
                                domain = targetHost,
                                remoteIp = origHost ?: "",
                                remotePort = origPort,
                                protocol = "HTTPS",
                                blocked = true,
                                timestamp = System.currentTimeMillis(),
                                blockReason = "Blocked via SNI",
                                isEncrypted = true,
                            )
                        )
                        throw IllegalStateException("Domain $targetHost blocked by BigEye rule (SNI)")
                    }
                    getOrBuildSslContext(uid, targetHost)
                }
                pipeline.addLast("sni", SniHandler(sniMapping))
                pipeline.addLast("tlsObserver", TlsHandshakeObserver(uid, { resolvedSniHost ?: origHost }, origHost ?: "", origPort))
                pipeline.addLast("alpn", AlpnDispatchHandler(uid, { resolvedSniHost ?: origHost }, origHost ?: "", origPort))
            } else {
                val resolvedHost = origHost?.let { dnsRelay.resolveHostForIp(it) ?: it } ?: ""
                pipeline.addLast("httpCodec", HttpServerCodec())
                pipeline.addLast("aggregator", HttpObjectAggregator(MAX_AGGREGATED_REQUEST_BYTES))
                pipeline.addLast("mitm", MitmHttpHandler(uid, "http", { resolvedHost }, origHost ?: "", origPort, "HTTP/1.1"))
            }
            pipeline.remove(this)
        }
    }

    internal fun shouldUseBrowserCa(uid: Int): Boolean = browserCertManager != null && uid in browserUids

    private fun getOrBuildSslContext(uid: Int, targetHost: String): SslContext {
        val cleanHost = DynamicCertManager.sanitizeHostForCert(targetHost)
        val activeBrowserCa = browserCertManager
        val useBrowserCa = shouldUseBrowserCa(uid)
        val cacheKey = if (useBrowserCa) "usr:$cleanHost" else "sys:$cleanHost"
        sslContextCache[cacheKey]?.let { return it }
        synchronized(sslContextCacheLock) {
            sslContextCache[cacheKey]?.let { return it }
            val activeManager = if (useBrowserCa && activeBrowserCa != null) activeBrowserCa else certManager
            val (leafKey, leafChain) = activeManager.getOrCreateLeaf(cleanHost)
            val built = SslContextBuilder.forServer(leafKey, *leafChain)
                .sslProvider(SslProvider.JDK)
                .applicationProtocolConfig(
                    ApplicationProtocolConfig(
                        ApplicationProtocolConfig.Protocol.ALPN,
                        ApplicationProtocolConfig.SelectorFailureBehavior.NO_ADVERTISE,
                        ApplicationProtocolConfig.SelectedListenerFailureBehavior.ACCEPT,
                        ApplicationProtocolNames.HTTP_2,
                        ApplicationProtocolNames.HTTP_1_1,
                    )
                )
                .build()
            sslContextCache[cacheKey] = built
            return built
        }
    }

    private inner class TlsHandshakeObserver(
        private val uid: Int,
        private val hostProvider: () -> String?,
        private val remoteIp: String,
        private val origPort: Int,
    ) : ChannelInboundHandlerAdapter() {
        override fun userEventTriggered(ctx: ChannelHandlerContext, evt: Any) {
            if (evt is SslHandshakeCompletionEvent && !evt.isSuccess) {
                val rawHost = hostProvider()
                val host = rawHost?.let { dnsRelay.resolveHostForIp(it) ?: it } ?: "unknown"
                val causeMsg = evt.cause()?.message ?: "TLS handshake failed"
                val blockedByRule = causeMsg.contains("blocked by BigEye", ignoreCase = true)
                onFlowCaptured(
                    DaemonEvent.FlowCaptured(
                        uid = uid,
                        protocol = "HTTPS",
                        method = if (blockedByRule) "BLOCKED" else "TLS",
                        scheme = "https",
                        host = host,
                        port = origPort,
                        path = "/",
                        statusCode = if (blockedByRule) 403 else 0,
                        requestHeadersJson = "[]",
                        requestBody = "",
                        responseHeadersJson = "[]",
                        responseBody = if (blockedByRule) "Blocked by per-app domain firewall (SNI)" else "TLS Handshake Error (Possible Certificate Pinning): $causeMsg",
                        contentType = "text/plain",
                        bytesSent = 0L,
                        bytesReceived = 0L,
                        durationMs = 0L,
                        tlsStatus = if (blockedByRule) "BLOCKED" else "PINNING_ERROR",
                        isPinnedError = !blockedByRule,
                        isRewritten = blockedByRule,
                        isWebSocket = false,
                        timestamp = System.currentTimeMillis(),
                        isEncrypted = true,
                        remoteIp = remoteIp,
                    )
                )
                ctx.close()
                return
            }
            super.userEventTriggered(ctx, evt)
        }
    }

    private inner class AlpnDispatchHandler(
        private val uid: Int,
        private val hostProvider: () -> String?,
        private val remoteIp: String,
        private val origPort: Int,
    ) : ApplicationProtocolNegotiationHandler(ApplicationProtocolNames.HTTP_1_1) {
        override fun configurePipeline(ctx: ChannelHandlerContext, protocol: String) {
            val resolvedHostProvider = {
                val h = hostProvider()
                h?.let { dnsRelay.resolveHostForIp(it) ?: it } ?: ""
            }
            if (protocol == ApplicationProtocolNames.HTTP_2) {
                ctx.pipeline().addLast("h2Codec", Http2FrameCodecBuilder.forServer().build())
                ctx.pipeline().addLast(
                    "h2Mux",
                    Http2MultiplexHandler(object : ChannelInitializer<Channel>() {
                        override fun initChannel(ch: Channel) {
                            ch.pipeline().addLast(Http2StreamFrameToHttpObjectCodec(true))
                            ch.pipeline().addLast(HttpObjectAggregator(MAX_AGGREGATED_REQUEST_BYTES))
                            ch.pipeline().addLast(MitmHttpHandler(uid, "https", resolvedHostProvider, remoteIp, origPort, "HTTP/2"))
                        }
                    }),
                )
            } else {
                ctx.pipeline().addLast("httpCodec", HttpServerCodec())
                ctx.pipeline().addLast("aggregator", HttpObjectAggregator(MAX_AGGREGATED_REQUEST_BYTES))
                ctx.pipeline().addLast("mitm", MitmHttpHandler(uid, "https", resolvedHostProvider, remoteIp, origPort, "HTTPS"))
            }
        }
    }

    private inner class MitmHttpHandler(
        private val uid: Int,
        private val scheme: String,
        private val fallbackHostProvider: () -> String,
        private val remoteIp: String,
        private val origPort: Int,
        private val protocolLabel: String,
    ) : SimpleChannelInboundHandler<FullHttpRequest>() {

        override fun channelRead0(ctx: ChannelHandlerContext, req: FullHttpRequest) {
            val startTime = System.currentTimeMillis()
            val reqHeaders = mutableListOf<HttpHeaderEntry>()
            for (entry in req.headers().entries()) {
                reqHeaders.add(HttpHeaderEntry(entry.key, entry.value))
            }

            val fallbackHost = fallbackHostProvider()
            val hostHeader = reqHeaders.firstOrNull { it.name.equals("Host", true) }?.value
                ?: reqHeaders.firstOrNull { it.name == ":authority" }?.value
                ?: fallbackHost
            val hostOnly = hostHeader.substringBefore(':').ifBlank { fallbackHost }.ifBlank { "unknown" }
            val port = hostHeader.substringAfter(':', "").toIntOrNull()
                ?: if (origPort > 0) origPort else if (scheme == "https") 443 else 80
            val reqBodyBytes = ByteArray(req.content().readableBytes())
            req.content().getBytes(req.content().readerIndex(), reqBodyBytes)

            val reqContentType = reqHeaders.firstOrNull { it.name.equals("Content-Type", true) }?.value
            val reqContentEncoding = reqHeaders.firstOrNull { it.name.equals("Content-Encoding", true) }?.value
            val reqDecodedBytes = decompressIfNeeded(reqBodyBytes, reqContentEncoding)
            val reqBodyStr = safeDecodeText(reqDecodedBytes, reqContentType)

            if (isDomainBlocked(uid, hostOnly)) {
                sendSimpleResponse(ctx, HttpResponseStatus.FORBIDDEN, "Blocked by BigEye Domain Firewall")
                onConnectionObserved(
                    DaemonEvent.ConnectionObserved(
                        uid = uid,
                        domain = hostOnly,
                        remoteIp = remoteIp,
                        remotePort = port,
                        protocol = protocolLabel,
                        blocked = true,
                        timestamp = startTime,
                        blockReason = "Blocked via HTTP Host",
                        isEncrypted = scheme == "https",
                    )
                )
                return
            }

            val isWsUpgrade = reqHeaders.any {
                it.name.equals("Upgrade", ignoreCase = true) && it.value.equals("websocket", ignoreCase = true)
            }
            if (isWsUpgrade) {
                handleWebSocketUpgrade(ctx, req, hostOnly, port, reqHeaders)
                return
            }

            val mutableReq = MutableHttpMessage(
                method = req.method().name(),
                scheme = scheme,
                host = hostOnly,
                port = port,
                path = req.uri(),
                statusCode = 0,
                headers = reqHeaders,
                body = reqBodyStr,
            )

            val reqMethod = req.method().name()
            try {
                relayExecutor.execute {
                    val allowReq = ruleEngine.applyRequestRules(uid, mutableReq)
                    if (!allowReq || mutableReq.blocked) {
                        sendSimpleResponse(ctx, HttpResponseStatus.FORBIDDEN, "Blocked by BigEye Rule")
                        emitFlow(
                            startTime = startTime,
                            reqMsg = mutableReq,
                            resCode = 403,
                            resHeaders = listOf(HttpHeaderEntry("X-BigEye-Status", "Blocked")),
                            resBody = "Blocked by BigEye Rule",
                            bytesSent = reqBodyBytes.size.toLong(),
                            bytesRecv = 22L,
                            isRewritten = true,
                            isWs = false,
                        )
                        return@execute
                    }

                    executeAndForwardUpstream(ctx, startTime, reqMethod, mutableReq, reqBodyBytes)
                }
            } catch (_: RejectedExecutionException) {
                sendSimpleResponse(ctx, HttpResponseStatus.SERVICE_UNAVAILABLE, "BigEye Proxy Busy")
            }
        }

        private fun executeAndForwardUpstream(
            ctx: ChannelHandlerContext,
            startTime: Long,
            reqMethod: String,
            mutableReq: MutableHttpMessage,
            originalReqBytes: ByteArray,
        ) {
            val urlPort = if ((mutableReq.scheme == "https" && mutableReq.port == 443) ||
                (mutableReq.scheme == "http" && mutableReq.port == 80)
            ) {
                ""
            } else {
                ":${mutableReq.port}"
            }
            val cleanPath = if (mutableReq.path.startsWith("http://") || mutableReq.path.startsWith("https://")) {
                val idx = mutableReq.path.indexOf('/', mutableReq.path.indexOf("://") + 3)
                if (idx >= 0) mutableReq.path.substring(idx) else "/"
            } else if (mutableReq.path.startsWith("/")) {
                mutableReq.path
            } else {
                "/${mutableReq.path}"
            }
            val fullUrl = "${mutableReq.scheme}://${mutableReq.host}$urlPort$cleanPath"

            val bodyBytes = if (mutableReq.bodyRewritten) mutableReq.body.toByteArray(Charsets.UTF_8) else originalReqBytes
            val contentType = mutableReq.firstHeader("Content-Type")
            val requiresBody = mutableReq.method.uppercase() in setOf("POST", "PUT", "PATCH", "DELETE")
            val okBody = when {
                bodyBytes.isNotEmpty() -> bodyBytes.toRequestBody(contentType?.toMediaTypeOrNull())
                requiresBody -> ByteArray(0).toRequestBody(contentType?.toMediaTypeOrNull())
                else -> null
            }

            val builder = Request.Builder().url(fullUrl).method(mutableReq.method, okBody)
            var hasAcceptEncoding = false
            for (h in mutableReq.headers) {
                if (h.name.startsWith(":") || h.name.equals("Content-Length", true) || h.name.equals("Host", true)) continue
                if (h.name.equals("Accept-Encoding", true)) hasAcceptEncoding = true
                // Keep exact wire encoding unless body was rewritten
                if (mutableReq.bodyRewritten && h.name.equals("Content-Encoding", true)) continue
                builder.addHeader(h.name, h.value)
            }
            if (!hasAcceptEncoding) {
                // Prevent OkHttp from silently injecting Accept-Encoding: gzip and mutating wire headers
                builder.header("Accept-Encoding", "identity")
            }

            runCatching {
                upstreamClient.newCall(builder.build()).execute().use { resp ->
                    val resHeaders = extractMultiHeaders(resp.headers)
                    val resContentType = resHeaders.firstOrNull { it.name.equals("Content-Type", true) }?.value ?: ""
                    val resContentEncoding = resHeaders.firstOrNull { it.name.equals("Content-Encoding", true) }?.value
                    val contentLen = resp.header("Content-Length")?.toLongOrNull() ?: -1L
                    val isSse = resContentType.contains("text/event-stream", ignoreCase = true)
                    val isLargeStream = contentLen > STREAMING_THRESHOLD_BYTES || (isSse)

                    if (isLargeStream) {
                        streamResponseToClient(
                            ctx = ctx,
                            startTime = startTime,
                            mutableReq = mutableReq,
                            originalReqBytes = originalReqBytes,
                            resp = resp,
                            resHeaders = resHeaders,
                            resContentType = resContentType,
                            resContentEncoding = resContentEncoding,
                        )
                        return@use
                    }

                    // Buffered path with streaming fallback if an unknown-length chunked response exceeds threshold
                    val rawBodyStream = resp.body?.byteStream()
                    val buffer = ByteArrayOutputStream()
                    val chunk = ByteArray(16 * 1024)
                    var exceeded = false
                    var streamedBytes = 0L
                    var mutableStreamRes: MutableHttpMessage? = null

                    if (rawBodyStream != null) {
                        while (true) {
                            val read = rawBodyStream.read(chunk)
                            if (read <= 0) break
                            if (!exceeded && buffer.size() + read <= STREAMING_THRESHOLD_BYTES) {
                                buffer.write(chunk, 0, read)
                            } else {
                                if (!exceeded) {
                                    exceeded = true
                                    val candidateRes = MutableHttpMessage(
                                        method = reqMethod,
                                        scheme = mutableReq.scheme,
                                        host = mutableReq.host,
                                        port = mutableReq.port,
                                        path = mutableReq.path,
                                        statusCode = resp.code,
                                        headers = resHeaders,
                                        body = "",
                                        isRewritten = mutableReq.isRewritten,
                                    )
                                    val allowRes = ruleEngine.applyResponseRules(uid, candidateRes)
                                    if (!allowRes || candidateRes.blocked) {
                                        sendSimpleResponse(ctx, HttpResponseStatus.BAD_GATEWAY, "Response dropped by BigEye Breakpoint")
                                        return@use
                                    }
                                    mutableStreamRes = candidateRes
                                    writeStreamingHeaders(ctx, candidateRes.statusCode, candidateRes.headers)
                                    val initial = buffer.toByteArray()
                                    if (initial.isNotEmpty()) {
                                        ctx.writeAndFlush(DefaultHttpContent(Unpooled.copiedBuffer(initial)))
                                        streamedBytes += initial.size
                                    }
                                }
                                ctx.writeAndFlush(DefaultHttpContent(Unpooled.copiedBuffer(chunk, 0, read)))
                                streamedBytes += read
                            }
                        }
                    }

                    if (exceeded) {
                        ctx.writeAndFlush(LastHttpContent.EMPTY_LAST_CONTENT)
                        val effectiveRes = mutableStreamRes
                        val preview = safeDecodeText(
                            decompressIfNeeded(buffer.toByteArray().take(65_536).toByteArray(), resContentEncoding),
                            resContentType,
                        )
                        emitFlow(
                            startTime = startTime,
                            reqMsg = mutableReq,
                            resCode = effectiveRes?.statusCode ?: resp.code,
                            resHeaders = effectiveRes?.headers ?: resHeaders,
                            resBody = "[Streamed ${streamedBytes} bytes]\n$preview",
                            bytesSent = bodyBytes.size.toLong() + 128L,
                            bytesRecv = streamedBytes + 128L,
                            isRewritten = effectiveRes?.isRewritten ?: mutableReq.isRewritten,
                            isWs = false,
                        )
                        return@use
                    }

                    val wireBytes = buffer.toByteArray()
                    val displayBytes = decompressIfNeeded(wireBytes, resContentEncoding)
                    val mutableRes = MutableHttpMessage(
                        method = reqMethod,
                        scheme = mutableReq.scheme,
                        host = mutableReq.host,
                        port = mutableReq.port,
                        path = mutableReq.path,
                        statusCode = resp.code,
                        headers = resHeaders,
                        body = safeDecodeText(displayBytes, resContentType),
                        isRewritten = mutableReq.isRewritten,
                    )

                    val allowRes = ruleEngine.applyResponseRules(uid, mutableRes)
                    if (!allowRes || mutableRes.blocked) {
                        sendSimpleResponse(ctx, HttpResponseStatus.BAD_GATEWAY, "Response dropped by BigEye Breakpoint")
                        return@use
                    }

                    val outBytes = if (mutableRes.bodyRewritten) {
                        // Body was rewritten to UTF-8 text: ensure Content-Encoding is removed so client won't fail to inflate
                        mutableRes.removeHeader("Content-Encoding")
                        mutableRes.body.toByteArray(Charsets.UTF_8)
                    } else {
                        // Preserve exact wire bytes (compressed or binary) intact
                        wireBytes
                    }

                    val nettyResp = DefaultFullHttpResponse(
                        HttpVersion.HTTP_1_1,
                        HttpResponseStatus.valueOf(mutableRes.statusCode),
                        Unpooled.wrappedBuffer(outBytes),
                    )
                    for (h in sanitizeResponseHeaders(mutableRes.headers, isHttp2 = protocolLabel == "HTTP/2", streaming = false)) {
                        // Use .add() instead of .set() to preserve repeated headers like Set-Cookie!
                        nettyResp.headers().add(h.name, h.value)
                    }
                    nettyResp.headers().set(HttpHeaderNames.CONTENT_LENGTH, outBytes.size)
                    ctx.writeAndFlush(nettyResp)

                    emitFlow(
                        startTime = startTime,
                        reqMsg = mutableReq,
                        resCode = mutableRes.statusCode,
                        resHeaders = mutableRes.headers,
                        resBody = mutableRes.body,
                        bytesSent = bodyBytes.size.toLong() + 128L,
                        bytesRecv = outBytes.size.toLong() + 128L,
                        isRewritten = mutableRes.isRewritten,
                        isWs = false,
                    )
                }
            }.onFailure { err ->
                val errMsg = err.message ?: "Upstream connection error"
                sendSimpleResponse(ctx, HttpResponseStatus.BAD_GATEWAY, "BigEye Upstream Error: $errMsg")
                emitFlow(
                    startTime = startTime,
                    reqMsg = mutableReq,
                    resCode = 502,
                    resHeaders = listOf(HttpHeaderEntry("X-BigEye-Error", errMsg)),
                    resBody = errMsg,
                    bytesSent = bodyBytes.size.toLong(),
                    bytesRecv = errMsg.length.toLong(),
                    isRewritten = mutableReq.isRewritten,
                    isWs = false,
                )
            }
        }

        private fun writeStreamingHeaders(
            ctx: ChannelHandlerContext,
            statusCode: Int,
            resHeaders: List<HttpHeaderEntry>,
        ) {
            val isHttp2 = protocolLabel == "HTTP/2"
            val head = DefaultHttpResponse(HttpVersion.HTTP_1_1, HttpResponseStatus.valueOf(statusCode))
            for (h in sanitizeResponseHeaders(resHeaders, isHttp2 = isHttp2, streaming = true)) {
                head.headers().add(h.name, h.value)
            }
            if (!isHttp2) {
                head.headers().set(HttpHeaderNames.TRANSFER_ENCODING, HttpHeaderValues.CHUNKED)
            }
            ctx.writeAndFlush(head)
        }

        private fun streamResponseToClient(
            ctx: ChannelHandlerContext,
            startTime: Long,
            mutableReq: MutableHttpMessage,
            originalReqBytes: ByteArray,
            resp: Response,
            resHeaders: List<HttpHeaderEntry>,
            resContentType: String,
            resContentEncoding: String?,
        ) {
            val mutableRes = MutableHttpMessage(
                method = mutableReq.method,
                scheme = mutableReq.scheme,
                host = mutableReq.host,
                port = mutableReq.port,
                path = mutableReq.path,
                statusCode = resp.code,
                headers = resHeaders.toMutableList(),
                body = "",
                isRewritten = mutableReq.isRewritten,
            )
            val allowRes = ruleEngine.applyResponseRules(uid, mutableRes)
            if (!allowRes || mutableRes.blocked) {
                sendSimpleResponse(ctx, HttpResponseStatus.BAD_GATEWAY, "Response dropped by BigEye Breakpoint")
                return
            }

            writeStreamingHeaders(ctx, mutableRes.statusCode, mutableRes.headers)
            val previewBuf = ByteArrayOutputStream()
            var totalBytes = 0L
            val chunk = ByteArray(8 * 1024)
            resp.body?.byteStream()?.use { stream ->
                while (ctx.channel().isActive) {
                    val read = stream.read(chunk)
                    if (read <= 0) break
                    totalBytes += read
                    if (previewBuf.size() < 65_536) {
                        val toKeep = minOf(read, 65_536 - previewBuf.size())
                        previewBuf.write(chunk, 0, toKeep)
                    }
                    ctx.writeAndFlush(DefaultHttpContent(Unpooled.copiedBuffer(chunk, 0, read)))
                }
            }
            ctx.writeAndFlush(LastHttpContent.EMPTY_LAST_CONTENT)

            val previewDecoded = decompressIfNeeded(previewBuf.toByteArray(), resContentEncoding)
            val previewText = safeDecodeText(previewDecoded, resContentType)
            emitFlow(
                startTime = startTime,
                reqMsg = mutableReq,
                resCode = mutableRes.statusCode,
                resHeaders = mutableRes.headers,
                resBody = "[Streaming response • $totalBytes bytes]\n$previewText",
                bytesSent = originalReqBytes.size.toLong() + 128L,
                bytesRecv = totalBytes + 128L,
                isRewritten = mutableRes.isRewritten,
                isWs = false,
            )
        }

        private fun handleWebSocketUpgrade(
            ctx: ChannelHandlerContext,
            req: FullHttpRequest,
            host: String,
            port: Int,
            reqHeaders: List<HttpHeaderEntry>,
        ) {
            val wsScheme = if (scheme == "https") "wss" else "ws"
            val urlPort = if ((wsScheme == "wss" && port == 443) || (wsScheme == "ws" && port == 80)) "" else ":$port"
            val wsUrl = "$wsScheme://$host$urlPort${req.uri()}"

            val reqBuilder = Request.Builder().url(wsUrl)
            for (h in reqHeaders) {
                val lower = h.name.lowercase()
                if (lower in setOf("upgrade", "connection", "sec-websocket-key", "sec-websocket-version", "sec-websocket-extensions", "host", "content-length") || h.name.startsWith(":")) {
                    continue
                }
                reqBuilder.addHeader(h.name, h.value)
            }

            val upstreamWsRef = java.util.concurrent.atomic.AtomicReference<WebSocket?>(null)
            upstreamWsRef.set(
                upstreamClient.newWebSocket(
                    reqBuilder.build(),
                    object : WebSocketListener() {
                        override fun onOpen(webSocket: WebSocket, response: Response) {
                            onFlowCaptured(
                                DaemonEvent.FlowCaptured(
                                    uid = uid,
                                    protocol = wsScheme.uppercase(),
                                    method = "GET",
                                    scheme = wsScheme,
                                    host = host,
                                    port = port,
                                    path = req.uri(),
                                    statusCode = response.code,
                                    requestHeadersJson = ruleEngine.encodeHeaders(reqHeaders),
                                    requestBody = "WebSocket connected ($wsUrl)",
                                    responseHeadersJson = ruleEngine.encodeHeaders(extractMultiHeaders(response.headers)),
                                    responseBody = "",
                                    contentType = "websocket",
                                    bytesSent = 0L,
                                    bytesReceived = 0L,
                                    durationMs = 0L,
                                    tlsStatus = if (scheme == "https") "DECRYPTED" else "PLAIN",
                                    isPinnedError = false,
                                    isRewritten = false,
                                    isWebSocket = true,
                                    timestamp = System.currentTimeMillis(),
                                    isEncrypted = scheme == "https",
                                    remoteIp = remoteIp,
                                )
                            )
                        }

                        override fun onMessage(webSocket: WebSocket, text: String) {
                            ctx.channel().writeAndFlush(TextWebSocketFrame(text))
                            onFlowCaptured(
                                DaemonEvent.FlowCaptured(
                                    uid = uid,
                                    protocol = wsScheme.uppercase(),
                                    method = "RECV",
                                    scheme = wsScheme,
                                    host = host,
                                    port = port,
                                    path = req.uri(),
                                    statusCode = 101,
                                    requestHeadersJson = "[]",
                                    requestBody = "",
                                    responseHeadersJson = "[]",
                                    responseBody = text,
                                    contentType = "text/plain",
                                    bytesSent = 0L,
                                    bytesReceived = text.length.toLong(),
                                    durationMs = 0L,
                                    tlsStatus = if (scheme == "https") "DECRYPTED" else "PLAIN",
                                    isPinnedError = false,
                                    isRewritten = false,
                                    isWebSocket = true,
                                    timestamp = System.currentTimeMillis(),
                                    isEncrypted = scheme == "https",
                                    remoteIp = remoteIp,
                                )
                            )
                        }

                        override fun onMessage(webSocket: WebSocket, bytes: okio.ByteString) {
                            ctx.channel().writeAndFlush(BinaryWebSocketFrame(Unpooled.wrappedBuffer(bytes.toByteArray())))
                        }

                        override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                            ctx.channel().writeAndFlush(CloseWebSocketFrame(code, reason))
                                .addListener(ChannelFutureListener.CLOSE)
                        }

                        override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                            ctx.close()
                        }
                    },
                )
            )

            val p = ctx.pipeline()
            p.replace(this, "wsProto", WebSocketServerProtocolHandler(req.uri(), null, true))
            p.addLast("wsRelay", object : SimpleChannelInboundHandler<WebSocketFrame>() {
                override fun channelRead0(wCtx: ChannelHandlerContext, frame: WebSocketFrame) {
                    when (frame) {
                        is TextWebSocketFrame -> {
                            val txt = frame.text()
                            upstreamWsRef.get()?.send(txt)
                            onFlowCaptured(
                                DaemonEvent.FlowCaptured(
                                    uid = uid,
                                    protocol = wsScheme.uppercase(),
                                    method = "SEND",
                                    scheme = wsScheme,
                                    host = host,
                                    port = port,
                                    path = req.uri(),
                                    statusCode = 101,
                                    requestHeadersJson = "[]",
                                    requestBody = txt,
                                    responseHeadersJson = "[]",
                                    responseBody = "",
                                    contentType = "text/plain",
                                    bytesSent = txt.length.toLong(),
                                    bytesReceived = 0L,
                                    durationMs = 0L,
                                    tlsStatus = if (scheme == "https") "DECRYPTED" else "PLAIN",
                                    isPinnedError = false,
                                    isRewritten = false,
                                    isWebSocket = true,
                                    timestamp = System.currentTimeMillis(),
                                    isEncrypted = scheme == "https",
                                    remoteIp = remoteIp,
                                )
                            )
                        }
                        is BinaryWebSocketFrame -> {
                            val buf = ByteArray(frame.content().readableBytes())
                            frame.content().getBytes(frame.content().readerIndex(), buf)
                            upstreamWsRef.get()?.send(buf.toByteString())
                        }
                        is CloseWebSocketFrame -> {
                            upstreamWsRef.get()?.close(frame.statusCode(), frame.reasonText())
                        }
                    }
                }

                override fun channelInactive(wCtx: ChannelHandlerContext) {
                    upstreamWsRef.get()?.close(1000, "Client closed")
                    super.channelInactive(wCtx)
                }
            })
            ctx.fireChannelRead(req.retain())
        }

        private fun sendSimpleResponse(ctx: ChannelHandlerContext, status: HttpResponseStatus, body: String) {
            val bytes = body.toByteArray(Charsets.UTF_8)
            val resp = DefaultFullHttpResponse(HttpVersion.HTTP_1_1, status, Unpooled.wrappedBuffer(bytes))
            resp.headers().set(HttpHeaderNames.CONTENT_TYPE, "text/plain; charset=utf-8")
            resp.headers().set(HttpHeaderNames.CONTENT_LENGTH, bytes.size)
            ctx.writeAndFlush(resp).addListener(ChannelFutureListener.CLOSE)
        }

        private fun emitFlow(
            startTime: Long,
            reqMsg: MutableHttpMessage,
            resCode: Int,
            resHeaders: List<HttpHeaderEntry>,
            resBody: String,
            bytesSent: Long,
            bytesRecv: Long,
            isRewritten: Boolean,
            isWs: Boolean,
        ) {
            val contentType = resHeaders.firstOrNull { it.name.equals("Content-Type", true) }?.value ?: ""
            onFlowCaptured(
                DaemonEvent.FlowCaptured(
                    uid = uid,
                    protocol = protocolLabel,
                    method = reqMsg.method,
                    scheme = reqMsg.scheme,
                    host = reqMsg.host,
                    port = reqMsg.port,
                    path = reqMsg.path,
                    statusCode = resCode,
                    requestHeadersJson = ruleEngine.encodeHeaders(reqMsg.headers),
                    requestBody = reqMsg.body.take(MAX_FLOW_BODY_CAPTURE_CHARS),
                    responseHeadersJson = ruleEngine.encodeHeaders(resHeaders),
                    responseBody = resBody.take(MAX_FLOW_BODY_CAPTURE_CHARS),
                    contentType = contentType,
                    bytesSent = bytesSent,
                    bytesReceived = bytesRecv,
                    durationMs = (System.currentTimeMillis() - startTime).coerceAtLeast(1L),
                    tlsStatus = if (scheme == "https") "DECRYPTED" else "PLAIN",
                    isPinnedError = false,
                    isRewritten = isRewritten,
                    isWebSocket = isWs,
                    timestamp = startTime,
                    isEncrypted = scheme == "https",
                    remoteIp = remoteIp,
                )
            )
        }

        override fun exceptionCaught(ctx: ChannelHandlerContext, cause: Throwable) {
            ctx.close()
        }
    }

    companion object {
        private const val MAX_AGGREGATED_REQUEST_BYTES = 4 * 1024 * 1024
        private const val STREAMING_THRESHOLD_BYTES = 2 * 1024 * 1024
        private const val MAX_FLOW_BODY_CAPTURE_CHARS = 262_144

        private val H2_FORBIDDEN_CONNECTION_HEADERS = setOf(
            "connection",
            "keep-alive",
            "proxy-connection",
            "transfer-encoding",
            "upgrade",
        )

        fun sanitizeResponseHeaders(
            headers: List<HttpHeaderEntry>,
            isHttp2: Boolean,
            streaming: Boolean,
        ): List<HttpHeaderEntry> {
            return headers.filter { h ->
                val lower = h.name.lowercase()
                if (h.name.startsWith(":")) return@filter false
                if (lower == "transfer-encoding" || lower == "content-length") return@filter false
                if (isHttp2 && lower in H2_FORBIDDEN_CONNECTION_HEADERS) return@filter false
                true
            }
        }

        fun extractMultiHeaders(headers: okhttp3.Headers): MutableList<HttpHeaderEntry> {
            val list = ArrayList<HttpHeaderEntry>(headers.size)
            for (i in 0 until headers.size) {
                list.add(HttpHeaderEntry(headers.name(i), headers.value(i)))
            }
            return list
        }

        fun decompressIfNeeded(bytes: ByteArray, contentEncoding: String?): ByteArray {
            if (bytes.isEmpty() || contentEncoding.isNullOrBlank()) return bytes
            val enc = contentEncoding.lowercase().trim()
            return when {
                enc.contains("gzip") -> runCatching {
                    GZIPInputStream(ByteArrayInputStream(bytes)).use { it.readBytes() }
                }.getOrDefault(bytes)
                enc.contains("deflate") -> runCatching {
                    InflaterInputStream(ByteArrayInputStream(bytes)).use { it.readBytes() }
                }.recoverCatching {
                    // Fallback to raw nowrap deflate (RFC 1951)
                    InflaterInputStream(ByteArrayInputStream(bytes), Inflater(true)).use { it.readBytes() }
                }.getOrDefault(bytes)
                else -> bytes
            }
        }

        fun safeDecodeText(bytes: ByteArray, contentType: String?): String {
            if (bytes.isEmpty()) return ""
            val ct = contentType?.lowercase() ?: ""
            val looksBinary = ct.contains("image/") || ct.contains("video/") || ct.contains("audio/") ||
                ct.contains("octet-stream") || ct.contains("protobuf") || ct.contains("font/")
            if (looksBinary) {
                val preview = bytes.take(64).joinToString(" ") { String.format("%02X", it) }
                return "[Binary ${bytes.size} bytes] $preview"
            }
            return String(bytes, Charsets.UTF_8)
        }
    }
}
