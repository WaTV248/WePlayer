package com.example.data.parser

import com.example.data.model.BlindSearchCandidate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

enum class BlindSearchMode(val label: String) {
    PLAYLIST_HOST("Playlist & Host"),
    HLS_ID_SWEEP("Sweep ID Saluran HLS"),
    UDP_PROXY("UDP Proxy")
}

class BlindSearchEngine(
    baseClient: OkHttpClient
) {
    private val probeClient = baseClient.newBuilder()
        .connectTimeout(2500, TimeUnit.MILLISECONDS)
        .readTimeout(3000, TimeUnit.MILLISECONDS)
        .followRedirects(true)
        .build()

    suspend fun scanHostOrRange(
        mode: BlindSearchMode = BlindSearchMode.PLAYLIST_HOST,
        hostOrBaseInput: String,
        portsInput: String,
        scanSubnet: Boolean,
        sweepTemplate: String = "",
        sweepStartId: Int = 1,
        sweepEndId: Int = 50,
        udpMulticastPrefix: String = "239.0.0",
        udpPort: Int = 5000,
        onProgress: (scanned: Int, total: Int, status: String) -> Unit
    ): List<BlindSearchCandidate> = coroutineScope {
        val raw = hostOrBaseInput.trim().removeSuffix("/")
        val targetEntries = linkedMapOf<String, String>() // url -> custom label hint

        when (mode) {
            BlindSearchMode.PLAYLIST_HOST -> {
                if (raw.isBlank()) return@coroutineScope emptyList()
                val ports = portsInput.split(",")
                    .mapNotNull { it.trim().toIntOrNull() }
                    .ifEmpty { listOf(80, 8080, 8000) }

                val playlistPaths = listOf(
                    "/playlist.m3u",
                    "/playlist.m3u8",
                    "/live.m3u",
                    "/tv.m3u",
                    "/channels.m3u",
                    "/iptv.m3u",
                    "/get.php",
                    "/live.php",
                    "/stream.php",
                    "/index.m3u8",
                    "/manifest.mpd"
                )

                if (raw.startsWith("http://", true) || raw.startsWith("https://", true)) {
                    targetEntries[raw] = raw.substringAfter("://")
                    val base = raw.substringBeforeLast("/").ifBlank { raw }
                    playlistPaths.forEach { targetEntries["$base$it"] = "$base$it".substringAfter("://") }
                    val rootHost = Regex("""^(https?://[^/]+)""").find(raw)?.groupValues?.get(1)
                    if (rootHost != null) {
                        playlistPaths.forEach { targetEntries["$rootHost$it"] = "$rootHost$it".substringAfter("://") }
                    }
                } else if (scanSubnet && Regex("""^\d+\.\d+\.\d+(\.\d+)?$""").matches(raw)) {
                    val prefix = raw.split(".").take(3).joinToString(".")
                    for (hostOctet in listOf(1, 2, 10, 50, 100, 101, 150, 200, 254) + (3..40)) {
                        for (port in ports.take(2)) {
                            val u1 = "http://$prefix.$hostOctet:$port/playlist.m3u"
                            val u2 = "http://$prefix.$hostOctet:$port/channels.m3u"
                            targetEntries[u1] = u1.substringAfter("://")
                            targetEntries[u2] = u2.substringAfter("://")
                        }
                    }
                } else {
                    for (port in ports) {
                        val hostPort = if (port == 80) "http://$raw" else "http://$raw:$port"
                        playlistPaths.forEach { path ->
                            val u = "$hostPort$path"
                            targetEntries[u] = u.substringAfter("://")
                        }
                    }
                }
            }

            BlindSearchMode.HLS_ID_SWEEP -> {
                val templateRaw = sweepTemplate.trim().ifBlank { raw }
                if (templateRaw.isBlank()) return@coroutineScope emptyList()
                val normalizedBase = if (templateRaw.startsWith("http://", true) || templateRaw.startsWith("https://", true)) {
                    templateRaw
                } else {
                    "http://$templateRaw"
                }
                val start = sweepStartId.coerceAtLeast(0)
                val end = sweepEndId.coerceIn(start, start + 250)
                for (id in start..end) {
                    val url = when {
                        normalizedBase.contains("{id}", ignoreCase = true) ->
                            normalizedBase.replace("{id}", id.toString(), ignoreCase = true)
                        normalizedBase.endsWith("/") -> "${normalizedBase}${id}.m3u8"
                        normalizedBase.endsWith(".m3u8", true) -> normalizedBase
                        else -> "$normalizedBase/$id.m3u8"
                    }
                    targetEntries[url] = "HLS Saluran #$id"
                }
            }

            BlindSearchMode.UDP_PROXY -> {
                if (raw.isBlank()) return@coroutineScope emptyList()
                val ports = portsInput.split(",")
                    .mapNotNull { it.trim().toIntOrNull() }
                    .ifEmpty { listOf(4022, 8080, 8000) }
                val baseHost = raw.removePrefix("http://").removePrefix("https://").substringBefore("/")
                val cleanPrefix = udpMulticastPrefix.trim().trimEnd('.')
                    .ifBlank { "239.0.0" }
                val cleanUdpPort = udpPort.coerceIn(1, 65535)
                val startOctet = sweepStartId.coerceIn(1, 254)
                val endOctet = sweepEndId.coerceIn(startOctet, (startOctet + 120).coerceAtMost(254))

                val proxyBases = if (baseHost.contains(":")) {
                    listOf("http://$baseHost")
                } else {
                    ports.map { p -> if (p == 80) "http://$baseHost" else "http://$baseHost:$p" }
                }

                for (proxyBase in proxyBases) {
                    targetEntries["$proxyBase/status"] = "UDP Proxy Status ($proxyBase)"
                    for (octet in startOctet..endOctet) {
                        val udpAddr = "$cleanPrefix.$octet:$cleanUdpPort"
                        targetEntries["$proxyBase/udp/$udpAddr"] = "UDP $udpAddr"
                        targetEntries["$proxyBase/rtp/$udpAddr"] = "RTP $udpAddr"
                    }
                }
            }
        }

        val candidatesList = targetEntries.entries.toList()
        val total = candidatesList.size
        var scanned = 0
        val semaphore = Semaphore(12)
        val found = mutableListOf<BlindSearchCandidate>()

        val results = candidatesList.map { (url, labelHint) ->
            async(Dispatchers.IO) {
                semaphore.withPermit {
                    val candidate = probeSingleUrl(url, labelHint, mode)
                    scanned++
                    onProgress(scanned, total, url)
                    candidate
                }
            }
        }.awaitAll()

        results.filterNotNull().forEach { found.add(it) }
        found
    }

    private fun probeSingleUrl(
        url: String,
        labelHint: String,
        mode: BlindSearchMode
    ): BlindSearchCandidate? {
        return try {
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", "WePlayer-IPTV/1.0")
                .get()
                .build()
            probeClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return null
                val contentType = resp.header("Content-Type").orEmpty().lowercase()
                val peek = resp.body?.source()?.let { source ->
                    source.request(2048)
                    source.buffer.clone().readUtf8(minOf(source.buffer.size, 2048L))
                }.orEmpty()

                val isUdpxyStatus = mode == BlindSearchMode.UDP_PROXY &&
                    url.endsWith("/status") &&
                    (peek.contains("udpxy", true) || peek.contains("Multicast", true))
                if (isUdpxyStatus) {
                    return BlindSearchCandidate(
                        url = resp.request.url.toString(),
                        label = labelHint,
                        streamType = "Server UDP Proxy (udpxy)",
                        statusCode = resp.code,
                        channelCountHint = 1
                    )
                }

                val isM3u = peek.contains("#EXTM3U", ignoreCase = true) ||
                    peek.contains("#EXTINF", ignoreCase = true) ||
                    contentType.contains("mpegurl")
                val isDash = peek.contains("<MPD", ignoreCase = true) || contentType.contains("dash+xml")
                val isStream = contentType.startsWith("video/") ||
                    contentType.startsWith("audio/") ||
                    contentType.contains("octet-stream") ||
                    contentType.contains("mp2t") ||
                    (mode == BlindSearchMode.UDP_PROXY && resp.code == 200)

                if (!isM3u && !isDash && !isStream) return null

                val channelCountHint = if (isM3u) {
                    Regex("#EXTINF:", RegexOption.IGNORE_CASE).findAll(peek).count().coerceAtLeast(1)
                } else 1

                val typeLabel = when {
                    mode == BlindSearchMode.UDP_PROXY -> "UDP Proxy Stream"
                    isM3u && peek.contains("#EXTINF", true) -> "Playlist M3U"
                    isM3u -> "HLS Stream (M3U8)"
                    isDash -> "DASH MPD"
                    else -> "Live Stream ($contentType)"
                }

                BlindSearchCandidate(
                    url = resp.request.url.toString(),
                    label = labelHint.ifBlank { url.substringAfter("://") },
                    streamType = typeLabel,
                    statusCode = resp.code,
                    channelCountHint = channelCountHint
                )
            }
        } catch (_: Exception) {
            null
        }
    }
}
