package com.osbin.butaca.cast

import android.content.Context
import android.util.Log
import com.osbin.butaca.util.IframeStreamExtractor
import okhttp3.Request
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Proxy HTTP/1.1 local sin dependencias externas para reenviar streams extraídos (.m3u8, .mp4, .mpd, .vtt)
 * al receptor Google Cast (CC1AD845) inyectando cabeceras (Referer, Origin, User-Agent, Cookie)
 * y añadiendo cabeceras CORS + reescritura completa de manifiestos HLS.
 */
object CastLocalProxy {
    private const val TAG = "CastLocalProxy"
    private val sessions = ConcurrentHashMap<String, Map<String, String>>()
    private val knownPlaceholderUrls = ConcurrentHashMap.newKeySet<String>()
    private val segmentSkipCache = ConcurrentHashMap<String, Long>()
    private val running = AtomicBoolean(false)

    @Volatile
    var lastFailureReason: CastFailureReason? = null
        private set

    @Volatile
    var lastFailureCode: Int = 0
        private set

    @Volatile
    private var serverSocket: ServerSocket? = null

    @Volatile
    private var executor: ExecutorService? = null

    @Volatile
    var listeningPort: Int = 0
        private set

    fun start(): Int {
        if (running.get() && serverSocket?.isClosed == false && listeningPort > 0) {
            return listeningPort
        }
        synchronized(this) {
            if (running.get() && serverSocket?.isClosed == false && listeningPort > 0) {
                return listeningPort
            }
            val ss = ServerSocket(0, 64, InetAddress.getByName("0.0.0.0"))
            listeningPort = ss.localPort
            serverSocket = ss
            val pool = Executors.newCachedThreadPool()
            executor = pool
            running.set(true)
            pool.execute {
                while (running.get() && !ss.isClosed) {
                    try {
                        val client = ss.accept()
                        pool.execute { handleClient(client) }
                    } catch (_: Exception) {
                        if (!running.get() || ss.isClosed) break
                    }
                }
            }
            runCatching { Log.d(TAG, "Proxy iniciado en puerto $listeningPort") }
            return listeningPort
        }
    }

    fun stop() {
        running.set(false)
        synchronized(this) {
            runCatching { serverSocket?.close() }
            serverSocket = null
            listeningPort = 0
            runCatching { executor?.shutdownNow() }
            executor = null
            sessions.clear()
            knownPlaceholderUrls.clear()
            segmentSkipCache.clear()
            lastFailureReason = null
            lastFailureCode = 0
        }
    }

    fun registerSession(headers: Map<String, String>): String {
        val sid = UUID.randomUUID().toString().replace("-", "").take(12)
        sessions[sid] = headers.toMap()
        if (sessions.size > 24) {
            val oldest = sessions.keys.firstOrNull { it != sid }
            if (oldest != null) sessions.remove(oldest)
        }
        return sid
    }

    fun buildProxyUrl(localIp: String, port: Int, sid: String, targetUrl: String): String {
        val encoded = URLEncoder.encode(targetUrl, "UTF-8")
        return "http://$localIp:$port/proxy?sid=$sid&url=$encoded"
    }

    fun localWifiIpAddress(@Suppress("UNUSED_PARAMETER") context: Context? = null): String? {
        return runCatching {
            val candidates = mutableListOf<Pair<Int, String>>()
            val ifaces = NetworkInterface.getNetworkInterfaces() ?: return@runCatching null
            while (ifaces.hasMoreElements()) {
                val iface = ifaces.nextElement()
                if (!iface.isUp || iface.isLoopback) continue
                val name = iface.name.orEmpty().lowercase()
                val priority = when {
                    name.startsWith("wlan") -> 0
                    name.startsWith("eth") -> 1
                    name.startsWith("ap") -> 2
                    else -> 3
                }
                val addrs = iface.inetAddresses
                while (addrs.hasMoreElements()) {
                    val addr = addrs.nextElement()
                    if (addr is Inet4Address && !addr.isLoopbackAddress && addr.isSiteLocalAddress) {
                        candidates += priority to (addr.hostAddress ?: continue)
                    }
                }
            }
            candidates.minByOrNull { it.first }?.second
        }.getOrNull()
    }

    private fun handleClient(socket: Socket) {
        socket.use { sock ->
            runCatching { sock.soTimeout = 60_000 }
            val input = BufferedInputStream(sock.getInputStream())
            val output = BufferedOutputStream(sock.getOutputStream())

            val requestLine = readLine(input) ?: return
            val parts = requestLine.split(' ')
            if (parts.size < 2) {
                writeSimpleResponse(output, 400, "Bad Request", "text/plain", "Bad Request".toByteArray())
                return
            }
            val method = parts[0].uppercase()
            val rawTarget = parts[1]
            val reqHeaders = mutableMapOf<String, String>()
            while (true) {
                val line = readLine(input) ?: break
                if (line.isEmpty()) break
                val colon = line.indexOf(':')
                if (colon > 0) {
                    reqHeaders[line.substring(0, colon).trim().lowercase()] =
                        line.substring(colon + 1).trim()
                }
            }

            if (method == "OPTIONS") {
                writeCorsPreflight(output)
                return
            }

            val path = rawTarget.substringBefore('?')
            if (path != "/proxy") {
                writeSimpleResponse(output, 404, "Not Found", "text/plain", "Not Found".toByteArray())
                return
            }

            val query = rawTarget.substringAfter('?', "")
            val params = parseQuery(query)
            val targetUrl = params["url"]
            val sid = params["sid"].orEmpty()

            if (targetUrl.isNullOrBlank() || (!targetUrl.startsWith("http://", true) && !targetUrl.startsWith("https://", true))) {
                writeSimpleResponse(output, 400, "Bad Request", "text/plain", "Missing url".toByteArray())
                return
            }

            val sessionHeaders = sessions[sid].orEmpty()
            runCatching {
                Log.d(
                    TAG,
                    "$method ${CastDiagnostics.redactUrl(targetUrl).take(140)} (headers=[${CastDiagnostics.redactHeaders(sessionHeaders)}])",
                )
            }
            val reqBuilder = Request.Builder().url(targetUrl)
            if (method == "HEAD") reqBuilder.head() else reqBuilder.get()

            var hasUa = false
            sessionHeaders.forEach { (k, v) ->
                if (v.isNotBlank() && !k.equals("Range", true) && !k.equals("Host", true)) {
                    reqBuilder.header(k, v)
                    if (k.equals("User-Agent", true)) hasUa = true
                }
            }
            if (!hasUa) {
                reqBuilder.header("User-Agent", IframeStreamExtractor.userAgentFor(targetUrl))
            }
            val reqRange = reqHeaders["range"]?.takeIf { it.isNotBlank() }
            val cachedSkip = segmentSkipCache[targetUrl] ?: 0L
            val upstreamRange = if (reqRange != null && cachedSkip > 0L) {
                shiftByteRangeHeader(reqRange, cachedSkip) ?: reqRange
            } else {
                reqRange
            }
            if (upstreamRange != null) {
                reqBuilder.header("Range", upstreamRange)
            }

            val hostHeader = reqHeaders["host"]?.takeIf { it.isNotBlank() }
                ?: "127.0.0.1:$listeningPort"
            val proxyPrefix = "http://$hostHeader/proxy?sid=${URLEncoder.encode(sid, "UTF-8")}&url="

            try {
                IframeStreamExtractor.playerOkHttpClient.newCall(reqBuilder.build()).execute().use { resp ->
                    var activeResp = resp
                    if (method == "HEAD" && (resp.code == 405 || resp.code == 501)) {
                        resp.close()
                        val fallbackReq = Request.Builder().url(targetUrl).get()
                        sessionHeaders.forEach { (k, v) ->
                            if (v.isNotBlank() && !k.equals("Range", true) && !k.equals("Host", true)) {
                                fallbackReq.header(k, v)
                            }
                        }
                        if (!hasUa) fallbackReq.header("User-Agent", IframeStreamExtractor.userAgentFor(targetUrl))
                        fallbackReq.header("Range", "bytes=0-0")
                        activeResp = IframeStreamExtractor.playerOkHttpClient.newCall(fallbackReq.build()).execute()
                    }
                    activeResp.use { finalResp ->
                    val code = finalResp.code
                    val body = finalResp.body
                    if (code !in 200..299 || body == null) {
                        lastFailureCode = code
                        lastFailureReason = CastDiagnostics.classifyHttpFailure(code, sessionHeaders)
                        runCatching { Log.w(TAG, "Upstream HTTP $code (${lastFailureReason}) para ${CastDiagnostics.redactUrl(targetUrl).take(140)}") }
                        writeSimpleResponse(output, if (code in 400..599) code else 502, "Upstream Error", "text/plain", "Upstream HTTP $code".toByteArray())
                        return
                    }

                    val finalUrl = finalResp.request.url.toString()
                    val ct = (finalResp.header("Content-Type") ?: "").lowercase()
                    val cleanPath = finalUrl.substringBefore('?').substringBefore('#').lowercase()
                    val isKnownManifestPath = cleanPath.endsWith(".m3u8") ||
                        cleanPath.endsWith(".m3u") ||
                        cleanPath.endsWith("/master.txt") ||
                        cleanPath.endsWith("/playlist.txt") ||
                        cleanPath.endsWith("/index.txt")
                    val isM3u8Header = isKnownManifestPath || ct.contains("mpegurl")

                    val contentLength = finalResp.header("Content-Length")?.toLongOrNull() ?: body.contentLength()
                    val source = body.source()
                    val isDisguisedM3u8 = if (!isM3u8Header &&
                        method != "HEAD" &&
                        !ct.startsWith("video/") &&
                        !ct.startsWith("audio/") &&
                        (contentLength < 0L || contentLength <= 2_000_000L)
                    ) {
                        val peek = source.peek()
                        peek.request(16)
                        val head = peek.buffer.clone().readUtf8(minOf(16L, peek.buffer.size))
                        head.trimStart('\uFEFF', ' ', '\t', '\r', '\n').startsWith("#EXTM3U")
                    } else {
                        false
                    }

                    if ((isM3u8Header || isDisguisedM3u8) && method != "HEAD") {
                        runCatching { Log.d(TAG, "Sirviendo HLS (header=$isM3u8Header, peek=$isDisguisedM3u8, ct=$ct) -> ${CastDiagnostics.redactUrl(finalUrl).take(120)}") }
                        val m3u8Text = source.readUtf8()
                        probeHeadPlaceholders(m3u8Text, finalUrl, sessionHeaders)
                        val rewritten = rewriteM3u8(m3u8Text, finalUrl, proxyPrefix, knownPlaceholderUrls)
                        val bytes = rewritten.toByteArray(Charsets.UTF_8)
                        writeHeaders(
                            output = output,
                            statusCode = 200,
                            statusText = "OK",
                            contentType = "application/vnd.apple.mpegurl",
                            contentLength = bytes.size.toLong(),
                            extraHeaders = mapOf("Cache-Control" to "no-cache"),
                        )
                        output.write(bytes)
                        output.flush()
                        return
                    }

                    if ((cleanPath.endsWith(".srt") || ct.contains("subrip")) && method != "HEAD") {
                        val srtText = source.readUtf8()
                        val vttBytes = srtToVtt(srtText).toByteArray(Charsets.UTF_8)
                        writeHeaders(
                            output = output,
                            statusCode = 200,
                            statusText = "OK",
                            contentType = "text/vtt; charset=utf-8",
                            contentLength = vttBytes.size.toLong(),
                            extraHeaders = mapOf("Cache-Control" to "no-cache"),
                        )
                        output.write(vttBytes)
                        output.flush()
                        return
                    }

                    var headHex = ""
                    var skipBytes = 0L
                    var placeholderBody: ByteArray? = null
                    val mayBeDisguised = ct.startsWith("image/") || ct.contains("octet-stream") || ct.isBlank() || ct.startsWith("text/") ||
                        cleanPath.endsWith(".image") || cleanPath.endsWith(".png")
                    val resolvedCt = if (isKnownManifestPath || ct.contains("mpegurl")) {
                        "application/vnd.apple.mpegurl"
                    } else if (cleanPath.endsWith(".vtt") || ct.contains("vtt")) {
                        "text/vtt; charset=utf-8"
                    } else {
                        val sniffed = if (method == "HEAD" && mayBeDisguised) {
                            val knownSkip = segmentSkipCache[targetUrl] ?: segmentSkipCache[finalUrl]
                            if (knownSkip != null) {
                                skipBytes = knownSkip
                            } else {
                                val detected = peekFakePngOffsetRemote(finalUrl, sessionHeaders)
                                if (detected > 0L) {
                                    skipBytes = detected
                                    segmentSkipCache[targetUrl] = detected
                                    segmentSkipCache[finalUrl] = detected
                                }
                            }
                            if (contentLength in 1L..1024L && (ct.startsWith("image/") || cleanPath.endsWith(".image") || cleanPath.endsWith(".png"))) {
                                knownPlaceholderUrls.add(targetUrl)
                                knownPlaceholderUrls.add(finalUrl)
                                placeholderBody = tsNullPacket()
                            }
                            sniffSegmentContentType(ByteArray(0), cleanPath, ct)
                        } else if (method != "HEAD" && mayBeDisguised) {
                            if (upstreamRange == null || reqRange == null) {
                                val peek = source.peek()
                                peek.request(2048)
                                val peekSize = minOf(2048L, peek.buffer.size)
                                val peekBytes = peek.buffer.clone().readByteArray(peekSize)
                                headHex = peekBytes.take(8).joinToString(" ") { "%02x".format(it) }
                                val tsOffset = findFakePngTsOffset(peekBytes)
                                if (tsOffset > 0) {
                                    skipBytes = tsOffset.toLong()
                                    segmentSkipCache[targetUrl] = skipBytes
                                    segmentSkipCache[finalUrl] = skipBytes
                                } else if (tsOffset == 0 && isPurePngPlaceholder(peekBytes, contentLength)) {
                                    knownPlaceholderUrls.add(targetUrl)
                                    knownPlaceholderUrls.add(finalUrl)
                                    placeholderBody = tsNullPacket()
                                }
                                sniffSegmentContentType(peekBytes, cleanPath, ct)
                            } else {
                                // Range ya desplazado con cachedSkip; no volver a saltar dentro de este chunk
                                sniffSegmentContentType(ByteArray(0), cleanPath, ct)
                            }
                        } else {
                            sniffSegmentContentType(ByteArray(0), cleanPath, ct)
                        }
                        sniffed ?: finalResp.header("Content-Type")!!
                    }

                    val adjustedLength = placeholderBody?.size?.toLong()
                        ?: if (upstreamRange == null && contentLength > skipBytes) contentLength - skipBytes else contentLength
                    runCatching { Log.d(TAG, "Sirviendo segmento HTTP $code (origCt=$ct -> $resolvedCt, len=$adjustedLength, skip=$skipBytes, placeholder=${placeholderBody != null}, hex=[$headHex]) -> ${CastDiagnostics.redactUrl(finalUrl).take(100)}") }

                    val rawContentRange = finalResp.header("Content-Range")
                    val contentRange = if (rawContentRange != null && cachedSkip > 0L && upstreamRange != null) {
                        shiftContentRangeHeader(rawContentRange, cachedSkip) ?: rawContentRange
                    } else {
                        rawContentRange
                    }
                    val extra = buildMap<String, String> {
                        if (!contentRange.isNullOrBlank() && placeholderBody == null) put("Content-Range", contentRange)
                        put("Accept-Ranges", finalResp.header("Accept-Ranges") ?: "bytes")
                        put("Cache-Control", "no-cache")
                    }

                    writeHeaders(
                        output = output,
                        statusCode = if (placeholderBody != null) 200 else code,
                        statusText = if (code == 206 && placeholderBody == null) "Partial Content" else "OK",
                        contentType = resolvedCt,
                        contentLength = adjustedLength,
                        extraHeaders = extra,
                    )

                    if (method != "HEAD") {
                        if (placeholderBody != null) {
                            output.write(placeholderBody)
                            output.flush()
                        } else {
                            if (skipBytes > 0) source.skip(skipBytes)
                            source.inputStream().use { stream ->
                                val buf = ByteArray(16 * 1024)
                                while (true) {
                                    val n = stream.read(buf)
                                    if (n <= 0) break
                                    output.write(buf, 0, n)
                                }
                                output.flush()
                            }
                        }
                    } else {
                        output.flush()
                    }
                    }
                }
            } catch (e: Exception) {
                lastFailureReason = CastFailureReason.CONNECTIVITY
                runCatching { Log.d(TAG, "Error proxy para ${CastDiagnostics.redactUrl(targetUrl)}: ${e.message}") }
                runCatching {
                    writeSimpleResponse(output, 502, "Bad Gateway", "text/plain", (e.message ?: "Proxy error").toByteArray())
                }
            }
        }
    }

    internal fun rewriteM3u8(
        content: String,
        baseUrl: String,
        proxyPrefix: String,
        skipUrls: Set<String> = emptySet(),
    ): String {
        val baseUri = runCatching { URI(baseUrl) }.getOrNull()
        val uriAttrRegex = Regex("""URI="([^"]+)"""")
        val rawLines = content.split('\n')
        runCatching {
            val preview = rawLines.take(35).joinToString(" | ") { it.trimEnd('\r').trim() }
            Log.d(TAG, "M3U8 preview (${rawLines.size} lines): $preview")
        }
        val sb = StringBuilder(content.length + 256)
        val pendingSegmentTags = mutableListOf<String>()
        var needDiscontinuity = false
        var lastWasDiscontinuity = false

        for (rawLine in rawLines) {
            val line = rawLine.trimEnd('\r').trim()
            if (line.isEmpty()) continue

            if (line.startsWith("#")) {
                val rewrittenTag = uriAttrRegex.replace(line) { match ->
                    val rawUri = match.groupValues[1]
                    val abs = resolveUri(baseUri, rawUri)
                    val proxied = proxyPrefix + URLEncoder.encode(abs, "UTF-8")
                    "URI=\"$proxied\""
                }
                if (line.startsWith("#EXTINF:", ignoreCase = true) ||
                    line.startsWith("#EXT-X-BYTERANGE:", ignoreCase = true)
                ) {
                    pendingSegmentTags.add(rewrittenTag)
                } else {
                    if (line.equals("#EXT-X-DISCONTINUITY", ignoreCase = true)) {
                        lastWasDiscontinuity = true
                        needDiscontinuity = false
                    }
                    sb.append(rewrittenTag).append('\n')
                }
            } else {
                val abs = resolveUri(baseUri, line)
                if (abs in skipUrls) {
                    pendingSegmentTags.clear()
                    needDiscontinuity = true
                } else {
                    if (needDiscontinuity && !lastWasDiscontinuity) {
                        sb.append("#EXT-X-DISCONTINUITY\n")
                    }
                    needDiscontinuity = false
                    lastWasDiscontinuity = false
                    pendingSegmentTags.forEach { sb.append(it).append('\n') }
                    pendingSegmentTags.clear()
                    sb.append(proxyPrefix).append(URLEncoder.encode(abs, "UTF-8")).append('\n')
                }
            }
        }
        return sb.toString()
    }

    private fun probeHeadPlaceholders(
        m3u8Text: String,
        baseUrl: String,
        sessionHeaders: Map<String, String>,
    ) {
        if (!m3u8Text.contains("#EXTINF:", ignoreCase = true)) return
        val baseUri = runCatching { URI(baseUrl) }.getOrNull()
        val candidates = m3u8Text.lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.startsWith("#") }
            .map { resolveUri(baseUri, it) }
            .filter { u ->
                val lower = u.substringBefore('?').lowercase()
                (lower.endsWith(".image") || lower.endsWith(".png") || u.contains("tiktokcdn", true)) &&
                    !knownPlaceholderUrls.contains(u)
            }
            .take(10)
            .toList()
        if (candidates.isEmpty()) return

        val pool = executor ?: return
        val latch = java.util.concurrent.CountDownLatch(candidates.size)
        for (segUrl in candidates) {
            pool.execute {
                try {
                    val rb = Request.Builder().url(segUrl).head()
                    sessionHeaders.forEach { (k, v) ->
                        if (v.isNotBlank() && !k.equals("Range", true) && !k.equals("Host", true)) {
                            rb.header(k, v)
                        }
                    }
                    IframeStreamExtractor.playerOkHttpClient.newCall(rb.build()).execute().use { resp ->
                        val len = resp.header("Content-Length")?.toLongOrNull() ?: -1L
                        if (resp.isSuccessful && len in 1L..1024L) {
                            knownPlaceholderUrls.add(segUrl)
                            knownPlaceholderUrls.add(resp.request.url.toString())
                        }
                    }
                } catch (_: Exception) {
                } finally {
                    latch.countDown()
                }
            }
        }
        runCatching { latch.await(1_800L, java.util.concurrent.TimeUnit.MILLISECONDS) }
    }

    private fun peekFakePngOffsetRemote(url: String, sessionHeaders: Map<String, String>): Long = runCatching {
        val rb = Request.Builder().url(url).get().header("Range", "bytes=0-2047")
        sessionHeaders.forEach { (k, v) ->
            if (v.isNotBlank() && !k.equals("Range", true) && !k.equals("Host", true)) {
                rb.header(k, v)
            }
        }
        IframeStreamExtractor.playerOkHttpClient.newCall(rb.build()).execute().use { resp ->
            if (!resp.isSuccessful) return@use 0L
            val bytes = resp.body?.bytes() ?: return@use 0L
            findFakePngTsOffset(bytes).toLong()
        }
    }.getOrDefault(0L)

    internal fun shiftByteRangeHeader(rangeHeader: String, offset: Long): String? {
        if (offset <= 0L) return rangeHeader
        val m = Regex("""bytes=(\d+)-(\d*)""", RegexOption.IGNORE_CASE).matchEntire(rangeHeader.trim())
            ?: return null
        val start = m.groupValues[1].toLongOrNull() ?: return null
        val endStr = m.groupValues[2]
        val end = if (endStr.isNotEmpty()) endStr.toLongOrNull() else null
        return if (end != null) "bytes=${start + offset}-${end + offset}" else "bytes=${start + offset}-"
    }

    internal fun srtToVtt(srt: String): String {
        val normalized = srt.replace("\r\n", "\n").replace('\r', '\n').trimStart('\uFEFF')
        val timecodeRegex = Regex("""(\d{2}:\d{2}:\d{2}),(\d{3})""")
        return buildString(normalized.length + 16) {
            append("WEBVTT\n\n")
            for (line in normalized.split('\n')) {
                append(timecodeRegex.replace(line, "$1.$2")).append('\n')
            }
        }
    }

    internal fun shiftContentRangeHeader(contentRange: String, offset: Long): String? {
        if (offset <= 0L) return contentRange
        val m = Regex("""bytes\s+(\d+)-(\d+)/(\d+|\*)""", RegexOption.IGNORE_CASE).matchEntire(contentRange.trim())
            ?: return null
        val start = (m.groupValues[1].toLongOrNull() ?: return null) - offset
        val end = (m.groupValues[2].toLongOrNull() ?: return null) - offset
        if (start < 0L || end < start) return null
        val totalRaw = m.groupValues[3]
        val total = totalRaw.toLongOrNull()?.let { (it - offset).coerceAtLeast(end + 1).toString() } ?: totalRaw
        return "bytes $start-$end/$total"
    }

    internal fun isPurePngPlaceholder(peekBytes: ByteArray, contentLength: Long): Boolean {
        val isPng = peekBytes.size >= 8 &&
            peekBytes[0] == 0x89.toByte() &&
            peekBytes[1] == 0x50.toByte() &&
            peekBytes[2] == 0x4E.toByte() &&
            peekBytes[3] == 0x47.toByte()
        if (!isPng) return false
        val len = if (contentLength > 0) contentLength else peekBytes.size.toLong()
        return len in 1L..512L
    }

    internal fun tsNullPacket(): ByteArray = ByteArray(188 * 3) { idx ->
        when (idx % 188) {
            0 -> 0x47
            1 -> 0x1F
            2 -> 0xFF.toByte()
            3 -> 0x10
            else -> 0xFF.toByte()
        }
    }

    internal fun findFakePngTsOffset(bytes: ByteArray): Int {
        val isPng = bytes.size >= 8 &&
            bytes[0] == 0x89.toByte() &&
            bytes[1] == 0x50.toByte() &&
            bytes[2] == 0x4E.toByte() &&
            bytes[3] == 0x47.toByte()
        if (!isPng) return 0
        for (i in 8 until bytes.size - 188) {
            if (bytes[i] == 0x47.toByte() && bytes[i + 188] == 0x47.toByte()) {
                return i
            }
        }
        return 0
    }

    internal fun sniffSegmentContentType(headBytes: ByteArray, cleanPath: String, origCt: String): String? {
        if (headBytes.isNotEmpty() && headBytes[0] == 0x47.toByte()) {
            return "video/mp2t"
        }
        if (headBytes.size >= 8) {
            val box = String(headBytes, 4, 4, Charsets.US_ASCII)
            if (box == "ftyp" || box == "moof" || box == "styp" || box == "sidx") {
                return "video/mp4"
            }
        }
        if (origCt.startsWith("image/") ||
            cleanPath.endsWith(".image") ||
            cleanPath.endsWith(".png") ||
            cleanPath.endsWith(".jpg") ||
            cleanPath.endsWith(".jpeg") ||
            cleanPath.endsWith(".webp") ||
            cleanPath.endsWith(".ts")
        ) {
            return "video/mp2t"
        }
        if (origCt.isNotBlank() && !origCt.contains("octet-stream")) {
            return null
        }
        return when {
            cleanPath.endsWith(".m4s") -> "video/iso.segment"
            cleanPath.endsWith(".mpd") -> "application/dash+xml"
            cleanPath.endsWith(".webm") -> "video/webm"
            else -> "video/mp4"
        }
    }

    private fun resolveUri(baseUri: URI?, raw: String): String {
        if (raw.startsWith("http://", true) || raw.startsWith("https://", true)) return raw
        return if (baseUri != null) {
            runCatching { baseUri.resolve(raw).toString() }.getOrDefault(raw)
        } else {
            raw
        }
    }

    private fun parseQuery(query: String): Map<String, String> {
        if (query.isBlank()) return emptyMap()
        val map = mutableMapOf<String, String>()
        for (pair in query.split('&')) {
            val eq = pair.indexOf('=')
            if (eq > 0) {
                val k = runCatching { URLDecoder.decode(pair.substring(0, eq), "UTF-8") }.getOrDefault(pair.substring(0, eq))
                val v = runCatching { URLDecoder.decode(pair.substring(eq + 1), "UTF-8") }.getOrDefault(pair.substring(eq + 1))
                map[k] = v
            }
        }
        return map
    }

    private fun readLine(input: InputStream): String? {
        val out = ByteArrayOutputStream()
        var prev = -1
        while (true) {
            val b = input.read()
            if (b == -1) {
                return if (out.size() == 0) null else out.toString(Charsets.UTF_8.name())
            }
            if (b == '\n'.code) {
                val bytes = out.toByteArray()
                val len = if (prev == '\r'.code && bytes.isNotEmpty()) bytes.size - 1 else bytes.size
                return String(bytes, 0, len, Charsets.UTF_8)
            }
            out.write(b)
            prev = b
        }
    }

    private fun writeCorsPreflight(output: OutputStream) {
        val headers = buildString {
            append("HTTP/1.1 200 OK\r\n")
            append("Access-Control-Allow-Origin: *\r\n")
            append("Access-Control-Allow-Methods: GET, HEAD, OPTIONS\r\n")
            append("Access-Control-Allow-Headers: *\r\n")
            append("Access-Control-Max-Age: 86400\r\n")
            append("Content-Length: 0\r\n")
            append("Connection: close\r\n\r\n")
        }
        output.write(headers.toByteArray(Charsets.US_ASCII))
        output.flush()
    }

    private fun writeSimpleResponse(output: OutputStream, code: Int, reason: String, ct: String, body: ByteArray) {
        writeHeaders(output, code, reason, ct, body.size.toLong(), emptyMap())
        output.write(body)
        output.flush()
    }

    private fun writeHeaders(
        output: OutputStream,
        statusCode: Int,
        statusText: String,
        contentType: String,
        contentLength: Long,
        extraHeaders: Map<String, String>,
    ) {
        val sb = StringBuilder()
        sb.append("HTTP/1.1 ").append(statusCode).append(' ').append(statusText).append("\r\n")
        sb.append("Content-Type: ").append(contentType).append("\r\n")
        if (contentLength >= 0) {
            sb.append("Content-Length: ").append(contentLength).append("\r\n")
        }
        sb.append("Access-Control-Allow-Origin: *\r\n")
        sb.append("Access-Control-Allow-Methods: GET, HEAD, OPTIONS\r\n")
        sb.append("Access-Control-Allow-Headers: *\r\n")
        sb.append("Access-Control-Expose-Headers: Content-Length, Content-Range\r\n")
        extraHeaders.forEach { (k, v) ->
            sb.append(k).append(": ").append(v).append("\r\n")
        }
        sb.append("Connection: close\r\n\r\n")
        output.write(sb.toString().toByteArray(Charsets.US_ASCII))
    }
}
