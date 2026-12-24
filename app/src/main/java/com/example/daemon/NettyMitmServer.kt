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
import io.netty.handler.codec.http.FullHttpRequest
import io.netty.handler.codec.http.HttpHeaderNames
import io.netty.handler.codec.http.HttpObjectAggregator
import io.netty.handler.codec.http.HttpResponseStatus
import io.netty.handler.codec.http.HttpServerCodec
import io.netty.handler.codec.http.HttpVersion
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
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class NettyMitmServer(
    private val port: Int,
    @Volatile private var certManager: DynamicCertManager,
    private val ruleEngine: MitmRuleEngine,
    private val dnsRelay: DnsRelayServer,
    private val onFlowCaptured: (DaemonEvent.FlowCaptured) -> Unit,
    private val onConnectionObserved: (DaemonEvent.ConnectionObserved) -> Unit = {},
) {
    private val bossGroup = NioEventLoopGroup(1)
    private val workerGroup = NioEventLoopGroup(4)
    private var serverChannel: Channel? = null
    val activeConnections = AtomicInteger(0)

    @Volatile
    private var blockedDomains: List<DaemonDomainBlock> = emptyList()

    private val upstreamClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
        .writeTimeout(45, TimeUnit.SECONDS)
        .followRedirects(false)
        .followSslRedirects(false)
        .retryOnConnectionFailure(true)
        .build()

    fun updateCertManager(manager: DynamicCertManager) {
        certManager = manager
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
                            uid = uid,
                            origHost = origDest?.first,
                            origPort = origDest?.second ?: 443,
                        ),
                    )
                }
            })

        serverChannel = bootstrap.bind("127.0.0.1", port).sync().channel()
    }

    fun stop() {
        runCatching { serverChannel?.close()?.syncUninterruptibly() }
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
        private val uid: Int,
        private val origHost: String?,
        private val origPort: Int,
    ) : ByteToMessageDecoder() {
        override fun decode(ctx: ChannelHandlerContext, input: ByteBuf, out: MutableList<Any>) {
            if (input.readableBytes() < 3) return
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
                            )
                        )
                        throw IllegalStateException("Domain $targetHost blocked by BigEye rule")
                    }
                    val (leafKey, leafChain) = certManager.getOrCreateLeaf(targetHost)
                    SslContextBuilder.forServer(leafKey, *leafChain)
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
                }
                pipeline.addLast("sni", SniHandler(sniMapping))
                pipeline.addLast("tlsObserver", TlsHandshakeObserver(uid, { resolvedSniHost ?: origHost }, origPort))
                pipeline.addLast("alpn", AlpnDispatchHandler(uid, { resolvedSniHost ?: origHost }, origPort))
            } else {
                val resolvedHost = origHost?.let { dnsRelay.resolveHostForIp(it) ?: it } ?: ""
                pipeline.addLast("httpCodec", HttpServerCodec())
                pipeline.addLast("aggregator", HttpObjectAggregator(8 * 1024 * 1024))
                pipeline.addLast("mitm", MitmHttpHandler(uid, "http", { resolvedHost }, origPort, "HTTP/1.1"))
            }
            pipeline.remove(this)
        }
    }

    private inner class TlsHandshakeObserver(
        private val uid: Int,
        private val hostProvider: () -> String?,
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
                        requestHeadersJson = "{}",
                        requestBody = "",
                        responseHeadersJson = "{}",
                        responseBody = if (blockedByRule) "Blocked by per-app domain firewall" else "TLS Handshake Error (Possible SSL Pinning): $causeMsg",
                        contentType = "text/plain",
                        bytesSent = 0L,
                        bytesReceived = 0L,
                        durationMs = 0L,
                        tlsStatus = if (blockedByRule) "BLOCKED" else "PINNING_ERROR",
                        isPinnedError = !blockedByRule,
                        isRewritten = blockedByRule,
                        isWebSocket = false,
                        timestamp = System.currentTimeMillis(),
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
                            ch.pipeline().addLast(HttpObjectAggregator(8 * 1024 * 1024))
                            ch.pipeline().addLast(MitmHttpHandler(uid, "https", resolvedHostProvider, origPort, "HTTP/2"))
                        }
                    }),
                )
            } else {
                ctx.pipeline().addLast("httpCodec", HttpServerCodec())
                ctx.pipeline().addLast("aggregator", HttpObjectAggregator(8 * 1024 * 1024))
                ctx.pipeline().addLast("mitm", MitmHttpHandler(uid, "https", resolvedHostProvider, origPort, "HTTPS"))
            }
        }
    }

    private inner class MitmHttpHandler(
        private val uid: Int,
        private val scheme: String,
        private val fallbackHostProvider: () -> String,
        private val origPort: Int,
        private val protocolLabel: String,
    ) : SimpleChannelInboundHandler<FullHttpRequest>() {

        override fun channelRead0(ctx: ChannelHandlerContext, req: FullHttpRequest) {
            val startTime = System.currentTimeMillis()
            val reqHeaders = LinkedHashMap<String, String>()
            for (entry in req.headers().entries()) {
                reqHeaders[entry.key] = entry.value
            }

            val fallbackHost = fallbackHostProvider()
            val hostHeader = reqHeaders["Host"] ?: reqHeaders[":authority"] ?: fallbackHost
            val hostOnly = hostHeader.substringBefore(':').ifBlank { fallbackHost }.ifBlank { "unknown" }
            val port = hostHeader.substringAfter(':', "").toIntOrNull()
                ?: if (origPort > 0) origPort else if (scheme == "https") 443 else 80
            val reqBodyBytes = ByteArray(req.content().readableBytes())
            req.content().getBytes(req.content().readerIndex(), reqBodyBytes)
            val reqBodyStr = safeDecodeText(reqBodyBytes, reqHeaders["Content-Type"])

            if (isDomainBlocked(uid, hostOnly)) {
                sendSimpleResponse(ctx, HttpResponseStatus.FORBIDDEN, "Blocked by BigEye Domain Firewall")
                onConnectionObserved(
                    DaemonEvent.ConnectionObserved(
                        uid = uid,
                        domain = hostOnly,
                        remoteIp = "",
                        remotePort = port,
                        protocol = protocolLabel,
                        blocked = true,
                        timestamp = startTime,
                    )
                )
                return
            }

            val isWsUpgrade = reqHeaders["Upgrade"]?.equals("websocket", ignoreCase = true) == true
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
            Thread({
                val allowReq = ruleEngine.applyRequestRules(uid, mutableReq)
                if (!allowReq || mutableReq.blocked) {
                    sendSimpleResponse(ctx, HttpResponseStatus.FORBIDDEN, "Blocked by BigEye Rule")
                    emitFlow(
                        startTime = startTime,
                        reqMsg = mutableReq,
                        resCode = 403,
                        resHeaders = mapOf("X-BigEye-Status" to "Blocked"),
                        resBody = "Blocked by BigEye Rule",
                        bytesSent = reqBodyBytes.size.toLong(),
                        bytesRecv = 22L,
                        isRewritten = true,
                        isWs = false,
                    )
                    return@Thread
                }

                val upstreamResult = executeUpstream(mutableReq, reqBodyBytes)
                if (upstreamResult.isFailure) {
                    val errMsg = upstreamResult.exceptionOrNull()?.message ?: "Upstream connection error"
                    sendSimpleResponse(ctx, HttpResponseStatus.BAD_GATEWAY, "BigEye Upstream Error: $errMsg")
                    emitFlow(
                        startTime = startTime,
                        reqMsg = mutableReq,
                        resCode = 502,
                        resHeaders = mapOf("X-BigEye-Error" to errMsg),
                        resBody = errMsg,
                        bytesSent = reqBodyBytes.size.toLong(),
                        bytesRecv = errMsg.length.toLong(),
                        isRewritten = mutableReq.isRewritten,
                        isWs = false,
                    )
                    return@Thread
                }

                val (resCode, resHeadersMap, resBytes) = upstreamResult.getOrThrow()
                val resContentType = resHeadersMap.entries.firstOrNull { it.key.equals("Content-Type", true) }?.value ?: ""
                val mutableRes = MutableHttpMessage(
                    method = reqMethod,
                    scheme = mutableReq.scheme,
                    host = mutableReq.host,
                    port = mutableReq.port,
                    path = mutableReq.path,
                    statusCode = resCode,
                    headers = resHeadersMap,
                    body = safeDecodeText(resBytes, resContentType),
                    isRewritten = mutableReq.isRewritten,
                )

                val allowRes = ruleEngine.applyResponseRules(uid, mutableRes)
                if (!allowRes || mutableRes.blocked) {
                    sendSimpleResponse(ctx, HttpResponseStatus.BAD_GATEWAY, "Response dropped by BigEye Breakpoint")
                    return@Thread
                }

                val outBytes = if (mutableRes.isRewritten) {
                    mutableRes.body.toByteArray(Charsets.UTF_8)
                } else {
                    resBytes
                }

                val nettyResp = DefaultFullHttpResponse(
                    HttpVersion.HTTP_1_1,
                    HttpResponseStatus.valueOf(mutableRes.statusCode),
                    Unpooled.wrappedBuffer(outBytes),
                )
                for ((k, v) in mutableRes.headers) {
                    if (!k.equals("Transfer-Encoding", true) && !k.equals("Content-Length", true) && !k.startsWith(":")) {
                        nettyResp.headers().set(k, v)
                    }
                }
                nettyResp.headers().set(HttpHeaderNames.CONTENT_LENGTH, outBytes.size)
                ctx.writeAndFlush(nettyResp)

                emitFlow(
                    startTime = startTime,
                    reqMsg = mutableReq,
                    resCode = mutableRes.statusCode,
                    resHeaders = mutableRes.headers,
                    resBody = mutableRes.body,
                    bytesSent = reqBodyBytes.size.toLong() + 128L,
                    bytesRecv = outBytes.size.toLong() + 128L,
                    isRewritten = mutableRes.isRewritten,
                    isWs = false,
                )
            }, "BigEye-Relay").start()
        }

        private fun handleWebSocketUpgrade(
            ctx: ChannelHandlerContext,
            req: FullHttpRequest,
            host: String,
            port: Int,
            reqHeaders: Map<String, String>,
        ) {
            val wsScheme = if (scheme == "https") "wss" else "ws"
            val urlPort = if ((wsScheme == "wss" && port == 443) || (wsScheme == "ws" && port == 80)) "" else ":$port"
            val wsUrl = "$wsScheme://$host$urlPort${req.uri()}"

            val reqBuilder = Request.Builder().url(wsUrl)
            for ((k, v) in reqHeaders) {
                val lower = k.lowercase()
                if (lower in setOf("upgrade", "connection", "sec-websocket-key", "sec-websocket-version", "sec-websocket-extensions", "host", "content-length") || k.startsWith(":")) {
                    continue
                }
                reqBuilder.addHeader(k, v)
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
                                responseHeadersJson = "{}",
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
                                requestHeadersJson = "{}",
                                requestBody = "",
                                responseHeadersJson = "{}",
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
                                    requestHeadersJson = "{}",
                                    requestBody = txt,
                                    responseHeadersJson = "{}",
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

        private fun executeUpstream(
            msg: MutableHttpMessage,
            originalReqBytes: ByteArray,
        ): Result<Triple<Int, LinkedHashMap<String, String>, ByteArray>> {
            return runCatching {
                val urlPort = if ((msg.scheme == "https" && msg.port == 443) || (msg.scheme == "http" && msg.port == 80)) {
                    ""
                } else {
                    ":${msg.port}"
                }
                val cleanPath = if (msg.path.startsWith("http://") || msg.path.startsWith("https://")) {
                    val idx = msg.path.indexOf('/', msg.path.indexOf("://") + 3)
                    if (idx >= 0) msg.path.substring(idx) else "/"
                } else if (msg.path.startsWith("/")) {
                    msg.path
                } else {
                    "/${msg.path}"
                }
                val fullUrl = "${msg.scheme}://${msg.host}$urlPort$cleanPath"

                val bodyBytes = if (msg.isRewritten) msg.body.toByteArray(Charsets.UTF_8) else originalReqBytes
                val contentType = msg.headers.entries.firstOrNull { it.key.equals("Content-Type", true) }?.value
                val requiresBody = msg.method.uppercase() in setOf("POST", "PUT", "PATCH", "DELETE")
                val okBody = when {
                    bodyBytes.isNotEmpty() -> bodyBytes.toRequestBody(contentType?.toMediaTypeOrNull())
                    requiresBody -> ByteArray(0).toRequestBody(contentType?.toMediaTypeOrNull())
                    else -> null
                }

                val builder = Request.Builder().url(fullUrl).method(msg.method, okBody)
                for ((k, v) in msg.headers) {
                    if (k.startsWith(":") || k.equals("Content-Length", true) || k.equals("Host", true)) continue
                    builder.addHeader(k, v)
                }

                upstreamClient.newCall(builder.build()).execute().use { resp ->
                    val resHeaders = LinkedHashMap<String, String>()
                    for (i in 0 until resp.headers.size) {
                        resHeaders[resp.headers.name(i)] = resp.headers.value(i)
                    }
                    val bytes = resp.body?.bytes() ?: ByteArray(0)
                    Triple(resp.code, resHeaders, bytes)
                }
            }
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
            resHeaders: Map<String, String>,
            resBody: String,
            bytesSent: Long,
            bytesRecv: Long,
            isRewritten: Boolean,
            isWs: Boolean,
        ) {
            val contentType = resHeaders.entries.firstOrNull { it.key.equals("Content-Type", true) }?.value ?: ""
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
                    requestBody = reqMsg.body.take(65_536),
                    responseHeadersJson = ruleEngine.encodeHeaders(resHeaders),
                    responseBody = resBody.take(131_072),
                    contentType = contentType,
                    bytesSent = bytesSent,
                    bytesReceived = bytesRecv,
                    durationMs = (System.currentTimeMillis() - startTime).coerceAtLeast(1L),
                    tlsStatus = if (scheme == "https") "DECRYPTED" else "PLAIN",
                    isPinnedError = false,
                    isRewritten = isRewritten,
                    isWebSocket = isWs,
                    timestamp = startTime,
                )
            )
        }

        private fun safeDecodeText(bytes: ByteArray, contentType: String?): String {
            if (bytes.isEmpty()) return ""
            val ct = contentType?.lowercase() ?: ""
            val looksBinary = ct.contains("image/") || ct.contains("video/") || ct.contains("audio/") ||
                ct.contains("octet-stream") || ct.contains("protobuf")
            if (looksBinary) {
                val preview = bytes.take(64).joinToString(" ") { String.format("%02X", it) }
                return "[Binary ${bytes.size} bytes] $preview"
            }
            return String(bytes, Charsets.UTF_8)
        }

        override fun exceptionCaught(ctx: ChannelHandlerContext, cause: Throwable) {
            ctx.close()
        }
    }
}
