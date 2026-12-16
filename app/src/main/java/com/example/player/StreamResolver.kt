package com.example.player

import androidx.media3.common.MimeTypes
import com.example.data.model.Channel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject

data class ResolvedStream(
    val resolvedUrl: String,
    val mimeType: String?,
    val protocolLabel: String,
    val headers: Map<String, String>
)

object StreamResolver {

    suspend fun resolve(channel: Channel, client: OkHttpClient): ResolvedStream = withContext(Dispatchers.IO) {
        val headers = buildHeaders(channel)
        val rawUrl = channel.streamUrl.trim()
        val lower = rawUrl.lowercase()

        // Fast-path obvious extensions
        when {
            lower.contains(".mpd") -> return@withContext ResolvedStream(
                resolvedUrl = rawUrl,
                mimeType = MimeTypes.APPLICATION_MPD,
                protocolLabel = "DASH (MPD)",
                headers = headers
            )
            lower.contains(".m3u8") -> return@withContext ResolvedStream(
                resolvedUrl = rawUrl,
                mimeType = MimeTypes.APPLICATION_M3U8,
                protocolLabel = "HLS (M3U8)",
                headers = headers
            )
            lower.startsWith("rtsp://") -> return@withContext ResolvedStream(
                resolvedUrl = rawUrl,
                mimeType = MimeTypes.APPLICATION_RTSP,
                protocolLabel = "RTSP",
                headers = headers
            )
            lower.contains(".ism") -> return@withContext ResolvedStream(
                resolvedUrl = rawUrl,
                mimeType = MimeTypes.APPLICATION_SS,
                protocolLabel = "SmoothStreaming",
                headers = headers
            )
        }

        // Probe .php or extensionless IPTV streams to follow redirects and detect container/manifest
        val isPhpOrAmbiguous = lower.contains(".php") ||
            !lower.substringBefore("?").substringAfterLast("/").contains(".")
        if (!isPhpOrAmbiguous) {
            return@withContext ResolvedStream(
                resolvedUrl = rawUrl,
                mimeType = guessProgressiveMime(lower),
                protocolLabel = guessProtocol(lower),
                headers = headers
            )
        }

        runCatching {
            val reqBuilder = Request.Builder().url(rawUrl)
            headers.forEach { (k, v) -> reqBuilder.header(k, v) }
            if (!headers.containsKey("User-Agent")) {
                reqBuilder.header("User-Agent", "WePlayer-IPTV/1.0")
            }
            client.newCall(reqBuilder.get().build()).execute().use { resp ->
                val finalUrl = resp.request.url.toString()
                val contentType = resp.header("Content-Type").orEmpty().lowercase()
                val source = resp.body?.source()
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

                ResolvedStream(
                    resolvedUrl = finalUrl,
                    mimeType = detectedMime,
                    protocolLabel = protocol,
                    headers = headers
                )
            }
        }.getOrElse {
            ResolvedStream(
                resolvedUrl = rawUrl,
                mimeType = null,
                protocolLabel = if (lower.contains(".php")) "PHP Stream" else "HTTP Stream",
                headers = headers
            )
        }
    }

    fun buildHeaders(channel: Channel): Map<String, String> {
        val map = mutableMapOf<String, String>()
        if (channel.extraHeadersJson.isNotBlank()) {
            runCatching {
                val obj = JSONObject(channel.extraHeadersJson)
                obj.keys().forEach { key ->
                    map[key] = obj.optString(key)
                }
            }
        }
        if (channel.userAgent.isNotBlank()) map["User-Agent"] = channel.userAgent
        if (channel.referer.isNotBlank()) map["Referer"] = channel.referer
        return map
    }

    private fun guessProgressiveMime(lower: String): String? = when {
        lower.endsWith(".ts") -> MimeTypes.VIDEO_MP2T
        lower.endsWith(".mp4") -> MimeTypes.VIDEO_MP4
        lower.endsWith(".mp3") -> MimeTypes.AUDIO_MPEG
        lower.endsWith(".aac") -> MimeTypes.AUDIO_AAC
        else -> null
    }

    private fun guessProtocol(lower: String): String = when {
        lower.startsWith("rtmp://") -> "RTMP"
        lower.startsWith("udp://") || lower.startsWith("rtp://") -> "UDP/RTP"
        lower.endsWith(".ts") -> "MPEG-TS"
        lower.endsWith(".aac") || lower.endsWith(".mp3") -> "Audio HTTP"
        else -> "HTTP Progressive"
    }
}
