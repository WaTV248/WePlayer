package com.example.player

import androidx.media3.common.MimeTypes
import com.example.data.model.Channel
import com.example.data.parser.M3uParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URI
import java.net.URLDecoder
import java.nio.charset.StandardCharsets

data class ResolvedStream(
    val resolvedUrl: String,
    val originalUrl: String,
    val mimeType: String?,
    val protocolLabel: String,
    val headers: Map<String, String>
)

data class FastPathHint(
    val mimeType: String?,
    val protocolLabel: String
)

enum class HttpTransportMode {
    OKHTTP_DEFAULT,
    DEFAULT_HTTP_URL_CONNECTION,
    OKHTTP_HTTP_1_1
}

data class HttpRetryPlan(
    val nextAttempt: Int,
    val transportMode: HttpTransportMode,
    val resolved: ResolvedStream,
    val forceNoCookies: Boolean
)

object HttpRetryStrategy {
    val RETRYABLE_HTTP_CODES = setOf(400, 401, 403, 406)
    val TERMINAL_CLIENT_HTTP_CODES = setOf(401, 403, 404, 410, 451)
    const val MAX_RETRY_ATTEMPTS = 4
    const val VLC_UA = "VLC/3.0.20 LibVLC/3.0.20"
    const val LAVF_UA = "Lavf/60.16.100"
    const val DALVIK_UA = "Dalvik/2.1.0 (Linux; U; Android 13)"

    fun isFastFailLoadPolicyHttpCode(responseCode: Int): Boolean {
        return responseCode in TERMINAL_CLIENT_HTTP_CODES || responseCode == 400 || responseCode == 406
    }

    fun shouldAutoReconnectOnError(
        isLiveStream: Boolean,
        httpCode: Int?,
        hasReachedReadyThisLoad: Boolean,
        activeAutoReconnectCount: Int,
        maxAutoReconnect: Int
    ): Boolean {
        if (!isLiveStream || activeAutoReconnectCount >= maxAutoReconnect) return false
        if (httpCode != null && httpCode in TERMINAL_CLIENT_HTTP_CODES) {
            return hasReachedReadyThisLoad && activeAutoReconnectCount == 0
        }
        return true
    }

    fun nextPlanForHttpError(
        httpCode: Int?,
        currentRetryAttempt: Int,
        channel: Channel,
        resolved: ResolvedStream
    ): HttpRetryPlan? {
        if (httpCode == null || httpCode !in RETRYABLE_HTTP_CODES) return null
        if (currentRetryAttempt >= MAX_RETRY_ATTEMPTS) return null

        val nextAttempt = currentRetryAttempt + 1
        val canonicalBase = StreamResolver.buildHeaders(channel, resolved.originalUrl)
        val hasExplicitUa = channel.userAgent.isNotBlank()
        val hasExplicitOrigin = StreamResolver.hasExplicitOriginHeader(channel)

        fun headersWith(
            userAgent: String,
            includeCookies: Boolean,
            keepSynthesizedOrigin: Boolean = true
        ): Map<String, String> {
            val out = LinkedHashMap<String, String>()
            canonicalBase.forEach { (k, v) ->
                when {
                    k.equals("User-Agent", ignoreCase = true) -> Unit
                    !includeCookies && k.equals("Cookie", ignoreCase = true) -> Unit
                    !keepSynthesizedOrigin && !hasExplicitOrigin && k.equals("Origin", ignoreCase = true) -> Unit
                    else -> out[k] = v
                }
            }
            out["User-Agent"] = userAgent
            if (!out.containsKey("Accept")) {
                out["Accept"] = "*/*"
            }
            return out
        }

        val isAmbiguousPhp = resolved.originalUrl.contains(".php", ignoreCase = true)

        return if (hasExplicitUa) {
            when (nextAttempt) {
                1 -> HttpRetryPlan(
                    nextAttempt = 1,
                    transportMode = HttpTransportMode.DEFAULT_HTTP_URL_CONNECTION,
                    resolved = resolved.copy(
                        resolvedUrl = resolved.originalUrl,
                        headers = headersWith(channel.userAgent, includeCookies = true)
                    ),
                    forceNoCookies = false
                )
                2 -> HttpRetryPlan(
                    nextAttempt = 2,
                    transportMode = HttpTransportMode.OKHTTP_HTTP_1_1,
                    resolved = resolved.copy(
                        resolvedUrl = resolved.originalUrl,
                        headers = headersWith(channel.userAgent, includeCookies = false)
                    ),
                    forceNoCookies = true
                )
                3 -> HttpRetryPlan(
                    nextAttempt = 3,
                    transportMode = HttpTransportMode.DEFAULT_HTTP_URL_CONNECTION,
                    resolved = resolved.copy(
                        resolvedUrl = resolved.originalUrl,
                        headers = headersWith(VLC_UA, includeCookies = false)
                    ),
                    forceNoCookies = true
                )
                else -> HttpRetryPlan(
                    nextAttempt = 4,
                    transportMode = HttpTransportMode.DEFAULT_HTTP_URL_CONNECTION,
                    resolved = resolved.copy(
                        resolvedUrl = resolved.originalUrl,
                        mimeType = if (isAmbiguousPhp) null else resolved.mimeType,
                        headers = headersWith(LAVF_UA, includeCookies = false, keepSynthesizedOrigin = false)
                    ),
                    forceNoCookies = true
                )
            }
        } else {
            when (nextAttempt) {
                1 -> HttpRetryPlan(
                    nextAttempt = 1,
                    transportMode = HttpTransportMode.DEFAULT_HTTP_URL_CONNECTION,
                    resolved = resolved.copy(
                        resolvedUrl = resolved.originalUrl,
                        headers = headersWith(StreamResolver.DEFAULT_BROWSER_UA, includeCookies = true)
                    ),
                    forceNoCookies = false
                )
                2 -> HttpRetryPlan(
                    nextAttempt = 2,
                    transportMode = HttpTransportMode.DEFAULT_HTTP_URL_CONNECTION,
                    resolved = resolved.copy(
                        resolvedUrl = resolved.originalUrl,
                        headers = headersWith(VLC_UA, includeCookies = true)
                    ),
                    forceNoCookies = false
                )
                3 -> HttpRetryPlan(
                    nextAttempt = 3,
                    transportMode = HttpTransportMode.OKHTTP_HTTP_1_1,
                    resolved = resolved.copy(
                        resolvedUrl = resolved.originalUrl,
                        headers = headersWith(LAVF_UA, includeCookies = false)
                    ),
                    forceNoCookies = true
                )
                else -> HttpRetryPlan(
                    nextAttempt = 4,
                    transportMode = HttpTransportMode.DEFAULT_HTTP_URL_CONNECTION,
                    resolved = resolved.copy(
                        resolvedUrl = resolved.originalUrl,
                        mimeType = if (isAmbiguousPhp) null else resolved.mimeType,
                        headers = headersWith(DALVIK_UA, includeCookies = false, keepSynthesizedOrigin = false)
                    ),
                    forceNoCookies = true
                )
            }
        }
    }
}

object StreamResolver {

    const val DEFAULT_BROWSER_UA =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36"

    /**
     * Classifies well-known IPTV streaming server endpoints (TVHeadend, Astra Control Panel,
     * HDHomeRun, KonomiTV, and raw MPEG-TS/UDP proxy URLs) without opening an extra probe
     * HTTP request that could lock tuners or burn single-use encoder sessions.
     */
    fun classifyFastPath(rawUrl: String): FastPathHint? {
        val lower = rawUrl.trim().lowercase()
        val pathOnly = lower.substringBefore("?").substringBefore("#")
        val queryOnly = lower.substringAfter("?", "")

        return when {
            lower.contains(".mpd") -> FastPathHint(MimeTypes.APPLICATION_MPD, "DASH (MPD)")
            lower.contains(".m3u8") -> {
                val label = when {
                    pathOnly.contains("/play/") -> "Astra HLS (M3U8)"
                    pathOnly.contains("/api/streams/live/") -> "KonomiTV HLS (M3U8)"
                    else -> "HLS (M3U8)"
                }
                FastPathHint(MimeTypes.APPLICATION_M3U8, label)
            }
            lower.startsWith("rtsp://") -> FastPathHint(MimeTypes.APPLICATION_RTSP, "RTSP")
            lower.contains(".ism") -> FastPathHint(MimeTypes.APPLICATION_SS, "SmoothStreaming")

            // TVHeadend continuous MPEG-TS endpoints
            pathOnly.contains("/stream/channelid/") ||
                pathOnly.contains("/stream/channel/") ||
                pathOnly.contains("/stream/mux/") ||
                pathOnly.contains("/play/ticket/stream/") ||
                pathOnly.contains("/play/stream/") -> FastPathHint(
                mimeType = MimeTypes.VIDEO_MP2T,
                protocolLabel = "TVHeadend (MPEG-TS)"
            )

            // HDHomeRun endpoints (e.g. http://<ip>:5004/auto/v2.1, /tuner0/v...)
            pathOnly.contains("/auto/v") ||
                Regex("""/tuner\d+/v\d+""").containsMatchIn(pathOnly) ||
                pathOnly.contains(":5004/auto/") -> FastPathHint(
                mimeType = MimeTypes.VIDEO_MP2T,
                protocolLabel = "HDHomeRun (MPEG-TS)"
            )

            // KonomiTV live stream endpoints (e.g. /api/streams/live/<id>/mpegts)
            pathOnly.contains("/api/streams/live/") -> FastPathHint(
                mimeType = if (pathOnly.endsWith("/playlist") || pathOnly.contains("/ll-hls/")) {
                    MimeTypes.APPLICATION_M3U8
                } else {
                    MimeTypes.VIDEO_MP2T
                },
                protocolLabel = "KonomiTV (MPEG-TS)"
            )

            // Astra Control Panel extensionless live endpoint (/play/<id>)
            Regex("""/play/[^/?#]+/?$""").containsMatchIn(pathOnly) -> FastPathHint(
                mimeType = MimeTypes.VIDEO_MP2T,
                protocolLabel = "Astra Stream (MPEG-TS)"
            )

            // UDP / RTP proxy or explicit MPEG-TS streams
            lower.startsWith("udp://") ||
                lower.startsWith("rtp://") ||
                pathOnly.contains("/udp/") ||
                pathOnly.contains("/rtp/") ||
                pathOnly.contains("/mpegts") ||
                pathOnly.endsWith(".ts") ||
                pathOnly.endsWith(".m2ts") ||
                pathOnly.endsWith(".mts") ||
                pathOnly.endsWith(".mpegts") ||
                pathOnly.endsWith(".trp") ||
                queryOnly.contains("output=mpegts") ||
                queryOnly.contains("output=ts") ||
                queryOnly.contains("type=mpegts") ||
                queryOnly.contains("type=ts") ||
                queryOnly.contains("format=mpegts") ||
                queryOnly.contains("format=ts") -> FastPathHint(
                mimeType = MimeTypes.VIDEO_MP2T,
                protocolLabel = "MPEG-TS"
            )

            else -> null
        }
    }

    suspend fun resolve(channel: Channel, client: OkHttpClient): ResolvedStream = withContext(Dispatchers.IO) {
        val rawUrl = sanitizeStreamUrl(channel.streamUrl)
        val headers = buildHeaders(channel, rawUrl)
        val lower = rawUrl.lowercase()

        // Fast-path known protocols, extensions, and IPTV servers without double-opening tuners
        classifyFastPath(rawUrl)?.let { hint ->
            return@withContext ResolvedStream(
                resolvedUrl = rawUrl,
                originalUrl = rawUrl,
                mimeType = hint.mimeType,
                protocolLabel = hint.protocolLabel,
                headers = headers
            )
        }

        // Probe .php or extensionless HTTP IPTV streams to detect redirects & manifest/container type
        val isPhpOrAmbiguous = (lower.startsWith("http://") || lower.startsWith("https://")) &&
            (lower.contains(".php") || !lower.substringBefore("?").substringAfterLast("/").contains("."))
        if (!isPhpOrAmbiguous) {
            return@withContext ResolvedStream(
                resolvedUrl = rawUrl,
                originalUrl = rawUrl,
                mimeType = guessProgressiveMime(lower),
                protocolLabel = guessProtocol(lower),
                headers = headers
            )
        }

        runCatching {
            fun executeProbe(probeClient: OkHttpClient): okhttp3.Response {
                val reqBuilder = Request.Builder().url(rawUrl)
                headers.forEach { (k, v) -> reqBuilder.header(k, v) }
                return probeClient.newCall(reqBuilder.get().build()).execute()
            }

            var resp = executeProbe(client)
            if (!resp.isSuccessful && resp.code in HttpRetryStrategy.RETRYABLE_HTTP_CODES) {
                resp.close()
                resp = executeProbe(HttpNetworkHelper.buildHttp11Client(client))
            }

            resp.use { finalResp ->
                if (!finalResp.isSuccessful) {
                    return@runCatching ResolvedStream(
                        resolvedUrl = rawUrl,
                        originalUrl = rawUrl,
                        mimeType = null,
                        protocolLabel = if (lower.contains(".php")) "PHP Stream" else "HTTP Stream",
                        headers = headers
                    )
                }
                val finalUrl = sanitizeStreamUrl(finalResp.request.url.toString())
                val contentType = finalResp.header("Content-Type").orEmpty().lowercase()
                val source = finalResp.body?.source()
                val peekBytes = if (source != null) {
                    source.request(1024)
                    val len = minOf(source.buffer.size, 1024L).toInt()
                    source.buffer.clone().readByteArray(len.toLong())
                } else ByteArray(0)
                val peekText = peekBytes.toString(Charsets.UTF_8)

                val detectedMime = when {
                    finalUrl.contains(".mpd", true) || contentType.contains("dash+xml") || peekText.contains("<MPD", true) ->
                        MimeTypes.APPLICATION_MPD
                    finalUrl.contains(".m3u8", true) || contentType.contains("mpegurl") || peekText.contains("#EXTM3U", true) ->
                        MimeTypes.APPLICATION_M3U8
                    contentType.contains("mp2t") || (peekBytes.isNotEmpty() && peekBytes[0] == 0x47.toByte()) ->
                        MimeTypes.VIDEO_MP2T
                    contentType.contains("audio/aac") || finalUrl.endsWith(".aac", true) ->
                        MimeTypes.AUDIO_AAC
                    contentType.contains("audio/mpeg") || finalUrl.endsWith(".mp3", true) ->
                        MimeTypes.AUDIO_MPEG
                    contentType.contains("video/mp4") ->
                        MimeTypes.VIDEO_MP4
                    else -> null
                }

                val protocol = when (detectedMime) {
                    MimeTypes.APPLICATION_MPD -> "PHP -> DASH (MPD)"
                    MimeTypes.APPLICATION_M3U8 -> "PHP -> HLS (M3U8)"
                    MimeTypes.VIDEO_MP2T -> "PHP -> MPEG-TS"
                    MimeTypes.AUDIO_AAC, MimeTypes.AUDIO_MPEG -> "PHP -> Audio Stream"
                    else -> if (lower.contains(".php")) "PHP Stream" else "HTTP Stream"
                }

                // Keep finalUrl for manifest playlists (HLS/DASH), or rawUrl for direct continuous TS/PHP streams
                // to avoid burning single-use session tokens on continuous pipes.
                val targetUrl = if (detectedMime == MimeTypes.APPLICATION_M3U8 || detectedMime == MimeTypes.APPLICATION_MPD) {
                    finalUrl
                } else {
                    rawUrl
                }

                ResolvedStream(
                    resolvedUrl = targetUrl,
                    originalUrl = rawUrl,
                    mimeType = detectedMime,
                    protocolLabel = protocol,
                    headers = headers
                )
            }
        }.getOrElse {
            ResolvedStream(
                resolvedUrl = rawUrl,
                originalUrl = rawUrl,
                mimeType = null,
                protocolLabel = if (lower.contains(".php")) "PHP Stream" else "HTTP Stream",
                headers = headers
            )
        }
    }

    fun sanitizeStreamUrl(raw: String): String {
        return raw.trim()
            .replace("\r", "")
            .replace("\n", "")
            .replace(" ", "%20")
    }

    fun extractUserInfoFromUrl(url: String): String? {
        val afterScheme = url.substringAfter("://", "")
        if (afterScheme.isEmpty()) return null
        val authority = afterScheme.substringBefore("/").substringBefore("?").substringBefore("#")
        if (!authority.contains("@")) return null
        return authority.substringBeforeLast("@").takeIf { it.contains(":") }
    }

    fun buildHeaders(channel: Channel, sanitizedUrl: String = channel.streamUrl): Map<String, String> {
        val rawMap = LinkedHashMap<String, String>()
        if (channel.extraHeadersJson.isNotBlank()) {
            M3uParser.parseFlatJsonHeaders(channel.extraHeadersJson).forEach { (key, value) ->
                putCanonicalHeader(rawMap, key, value)
            }
        }
        if (channel.userAgent.isNotBlank()) putCanonicalHeader(rawMap, "User-Agent", channel.userAgent)
        if (channel.referer.isNotBlank()) putCanonicalHeader(rawMap, "Referer", channel.referer)

        if (!rawMap.containsKey("User-Agent")) {
            rawMap["User-Agent"] = DEFAULT_BROWSER_UA
        }
        if (!rawMap.containsKey("Accept")) {
            rawMap["Accept"] = "*/*"
        }
        if (!rawMap.containsKey("Authorization")) {
            extractUserInfoFromUrl(sanitizedUrl)?.let { rawUserInfo ->
                val user = decodeSafeHeaderValue(rawUserInfo.substringBefore(":"))
                val pass = decodeSafeHeaderValue(rawUserInfo.substringAfter(":"))
                if (user.isNotBlank()) {
                    rawMap["Authorization"] = "Basic ${HttpNetworkHelper.encodeBase64Utf8("$user:$pass")}"
                }
            }
        }
        val ref = rawMap["Referer"]
        if (!ref.isNullOrBlank() && !rawMap.containsKey("Origin")) {
            runCatching {
                val parsed = URI.create(ref)
                if (!parsed.scheme.isNullOrBlank() && !parsed.rawAuthority.isNullOrBlank()) {
                    rawMap["Origin"] = "${parsed.scheme}://${parsed.rawAuthority}"
                }
            }
        }
        return rawMap
    }

    fun hasExplicitOriginHeader(channel: Channel): Boolean {
        if (channel.extraHeadersJson.isBlank()) return false
        return M3uParser.parseFlatJsonHeaders(channel.extraHeadersJson).keys.any {
            it.equals("Origin", ignoreCase = true) || it.equals("http-origin", ignoreCase = true)
        }
    }

    private fun putCanonicalHeader(map: MutableMap<String, String>, rawKey: String, rawValue: String) {
        val cleanKey = rawKey.trim()
        val cleanVal = decodeSafeHeaderValue(rawValue)
        if (cleanKey.isBlank() || cleanVal.isBlank()) return
        val canonicalKey = when (cleanKey.lowercase()) {
            "user-agent", "http-user-agent" -> "User-Agent"
            "referer", "referrer", "http-referrer", "http-referer" -> "Referer"
            "origin", "http-origin" -> "Origin"
            "cookie" -> "Cookie"
            "authorization" -> "Authorization"
            "accept" -> "Accept"
            "host" -> return
            else -> cleanKey
        }
        val existingKey = map.keys.firstOrNull { it.equals(canonicalKey, ignoreCase = true) }
        if (existingKey != null && existingKey != canonicalKey) {
            map.remove(existingKey)
        }
        map[canonicalKey] = cleanVal
    }

    private fun decodeSafeHeaderValue(value: String): String {
        var cleaned = value.replace("\r", "").replace("\n", "").trim()
        if (cleaned.length >= 2 &&
            ((cleaned.startsWith("\"") && cleaned.endsWith("\"")) ||
                (cleaned.startsWith("'") && cleaned.endsWith("'")))
        ) {
            cleaned = cleaned.substring(1, cleaned.length - 1).trim()
        }
        if (cleaned.contains("%")) {
            runCatching {
                val decoded = URLDecoder.decode(cleaned.replace("+", "%2B"), StandardCharsets.UTF_8.name())
                if (decoded.isNotBlank() && !decoded.contains('\r') && !decoded.contains('\n')) {
                    cleaned = decoded
                }
            }
        }
        return cleaned
    }

    private fun guessProgressiveMime(lower: String): String? = when {
        lower.endsWith(".ts") || lower.endsWith(".m2ts") || lower.endsWith(".mts") -> MimeTypes.VIDEO_MP2T
        lower.endsWith(".mp4") -> MimeTypes.VIDEO_MP4
        lower.endsWith(".mp3") -> MimeTypes.AUDIO_MPEG
        lower.endsWith(".aac") -> MimeTypes.AUDIO_AAC
        else -> null
    }

    private fun guessProtocol(lower: String): String = when {
        lower.startsWith("rtmp://") -> "RTMP"
        lower.startsWith("udp://") || lower.startsWith("rtp://") -> "UDP/RTP"
        lower.endsWith(".ts") || lower.endsWith(".m2ts") -> "MPEG-TS"
        lower.endsWith(".aac") || lower.endsWith(".mp3") -> "Audio HTTP"
        else -> "HTTP Progressive"
    }
}
