package com.example.data.parser

import com.example.data.model.Channel
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStream
import java.io.InputStreamReader
import java.security.MessageDigest

data class M3uParseResult(
    val channels: List<Channel>,
    val nestedPlaylistUrls: List<String>,
    val epgUrls: List<String>
)

object M3uParser {

    private val attrRegex = Regex("""([a-zA-Z0-9_-]+)\s*=\s*"([^"]*)"""")

    fun parse(
        inputStream: InputStream,
        providerId: Long,
        startingIndex: Int = 1
    ): M3uParseResult {
        val channels = mutableListOf<Channel>()
        val nestedPlaylists = mutableListOf<String>()
        val epgUrls = linkedSetOf<String>()

        BufferedReader(InputStreamReader(inputStream, Charsets.UTF_8)).use { reader ->
            var pendingExtInfLine: String? = null
            var pendingGroup: String? = null
            var pendingLicenseType = ""
            var pendingLicenseKey = ""
            var pendingUserAgent = ""
            var pendingReferer = ""
            var autoNumber = startingIndex

            var rawLine: String?
            while (reader.readLine().also { rawLine = it } != null) {
                val line = rawLine?.trim().orEmpty()
                if (line.isEmpty()) continue

                when {
                    line.startsWith("#EXTM3U", ignoreCase = true) -> {
                        val attrs = parseAttributes(line)
                        val rawTvgUrls = listOfNotNull(
                            attrs["x-tvg-url"],
                            attrs["url-tvg"],
                            attrs["tvg-url"]
                        )
                        rawTvgUrls.forEach { combined ->
                            combined.split(",", ";")
                                .map { it.trim() }
                                .filter { it.startsWith("http://") || it.startsWith("https://") }
                                .forEach { epgUrls.add(it) }
                        }
                    }

                    line.startsWith("#EXTINF:", ignoreCase = true) -> {
                        pendingExtInfLine = line
                    }

                    line.startsWith("#EXTGRP:", ignoreCase = true) -> {
                        pendingGroup = line.substringAfter(":").trim()
                    }

                    line.startsWith("#KODIPROP:", ignoreCase = true) -> {
                        val prop = line.substringAfter("#KODIPROP:", "").trim()
                        val key = prop.substringBefore("=").trim()
                        val value = prop.substringAfter("=", "").trim()
                        when {
                            key.equals("inputstream.adaptive.license_type", ignoreCase = true) -> {
                                pendingLicenseType = value
                            }
                            key.equals("inputstream.adaptive.license_key", ignoreCase = true) -> {
                                pendingLicenseKey = value
                            }
                        }
                    }

                    line.startsWith("#EXTVLCOPT:", ignoreCase = true) -> {
                        val opt = line.substringAfter("#EXTVLCOPT:", "").trim()
                        when {
                            opt.startsWith("http-user-agent=", ignoreCase = true) -> {
                                pendingUserAgent = opt.substringAfter("=")
                            }
                            opt.startsWith("http-referrer=", ignoreCase = true) -> {
                                pendingReferer = opt.substringAfter("=")
                            }
                        }
                    }

                    line.startsWith("#") -> {
                        // Ignore other directives
                    }

                    else -> {
                        // Stream URL or nested playlist URL
                        val (cleanUrl, pipeHeaders) = splitPipeHeaders(line)
                        val attrs = pendingExtInfLine?.let { parseAttributes(it) }.orEmpty()
                        val displayName = pendingExtInfLine
                            ?.let { extractDisplayName(it) }
                            ?.ifBlank { attrs["tvg-name"].orEmpty() }
                            ?.ifBlank { cleanUrl.substringAfterLast("/").substringBefore("?") }
                            ?: cleanUrl.substringAfterLast("/")

                        val typeAttr = attrs["type"].orEmpty()
                        val isNestedPlaylist = typeAttr.equals("playlist", ignoreCase = true) ||
                            (pendingExtInfLine == null && (cleanUrl.endsWith(".m3u", true) || cleanUrl.endsWith(".m3u8", true)))

                        if (isNestedPlaylist && typeAttr.equals("playlist", ignoreCase = true)) {
                            nestedPlaylists.add(cleanUrl)
                        } else if (cleanUrl.isNotBlank()) {
                            val chNoRaw = attrs["tvg-chno"].orEmpty().trim()
                            val parsedChNo = chNoRaw.toIntOrNull() ?: autoNumber
                            if (chNoRaw.isBlank()) autoNumber++ else autoNumber = maxOf(autoNumber + 1, parsedChNo + 1)

                            val groupTitle = attrs["group-title"].orEmpty()
                                .ifBlank { pendingGroup.orEmpty() }
                                .ifBlank { "Umum" }

                            val isRadio = attrs["radio"].equals("true", ignoreCase = true) ||
                                groupTitle.contains("radio", ignoreCase = true) ||
                                cleanUrl.endsWith(".aac", ignoreCase = true) ||
                                cleanUrl.endsWith(".mp3", ignoreCase = true) ||
                                cleanUrl.endsWith(".ogg", ignoreCase = true) ||
                                cleanUrl.endsWith(".pls", ignoreCase = true)

                            val logoUrl = attrs["tvg-logo"].orEmpty().trim()
                            val tvgId = attrs["tvg-id"].orEmpty().trim()
                            val tvgName = attrs["tvg-name"].orEmpty().trim().ifBlank { displayName }

                            val ua = pendingUserAgent.ifBlank { pipeHeaders["User-Agent"] ?: pipeHeaders["user-agent"] ?: "" }
                            val ref = pendingReferer.ifBlank { pipeHeaders["Referer"] ?: pipeHeaders["referer"] ?: "" }
                            val extraJson = if (pipeHeaders.isNotEmpty()) JSONObject(pipeHeaders as Map<*, *>).toString() else ""

                            channels.add(
                                Channel(
                                    id = hashId(providerId, cleanUrl, displayName, parsedChNo),
                                    providerId = providerId,
                                    channelNumber = parsedChNo,
                                    channelNumberRaw = chNoRaw.ifBlank { parsedChNo.toString() },
                                    name = displayName.trim(),
                                    streamUrl = cleanUrl,
                                    logoUrl = logoUrl,
                                    onlineFallbackLogoUrl = buildOnlineLogoUrl(displayName, tvgId),
                                    groupTitle = groupTitle,
                                    tvgId = tvgId,
                                    tvgName = tvgName,
                                    isRadio = isRadio,
                                    licenseType = pendingLicenseType,
                                    licenseKey = pendingLicenseKey,
                                    userAgent = ua,
                                    referer = ref,
                                    extraHeadersJson = extraJson
                                )
                            )
                        }

                        // Reset per-item pending state
                        pendingExtInfLine = null
                        pendingGroup = null
                        pendingLicenseType = ""
                        pendingLicenseKey = ""
                        pendingUserAgent = ""
                        pendingReferer = ""
                    }
                }
            }
        }

        return M3uParseResult(
            channels = channels,
            nestedPlaylistUrls = nestedPlaylists,
            epgUrls = epgUrls.toList()
        )
    }

    private fun parseAttributes(line: String): Map<String, String> {
        val map = mutableMapOf<String, String>()
        attrRegex.findAll(line).forEach { match ->
            map[match.groupValues[1].lowercase()] = match.groupValues[2]
        }
        return map
    }

    private fun extractDisplayName(extInfLine: String): String {
        var inQuotes = false
        var lastComma = -1
        for (i in extInfLine.indices) {
            val c = extInfLine[i]
            if (c == '"') inQuotes = !inQuotes
            else if (c == ',' && !inQuotes) lastComma = i
        }
        return if (lastComma >= 0 && lastComma + 1 < extInfLine.length) {
            extInfLine.substring(lastComma + 1).trim()
        } else ""
    }

    private fun splitPipeHeaders(rawUrl: String): Pair<String, Map<String, String>> {
        val pipeIdx = rawUrl.indexOf('|')
        if (pipeIdx < 0) return rawUrl to emptyMap()
        val urlPart = rawUrl.substring(0, pipeIdx).trim()
        val headerPart = rawUrl.substring(pipeIdx + 1).trim()
        val headers = mutableMapOf<String, String>()
        headerPart.split("&").forEach { pair ->
            val eq = pair.indexOf('=')
            if (eq > 0) {
                val k = pair.substring(0, eq).trim()
                val v = pair.substring(eq + 1).trim()
                headers[k] = v
            }
        }
        return urlPart to headers
    }

    fun buildOnlineLogoUrl(channelName: String, tvgId: String): String {
        val cleaned = (tvgId.substringBefore("@").ifBlank { channelName })
            .lowercase()
            .replace(Regex("""\b(hd|fhd|uhd|4k|sd|fast|tv|ch)\b"""), "")
            .replace(Regex("""[^a-z0-9]+"""), "-")
            .trim('-')
        if (cleaned.isBlank()) return ""
        return "https://raw.githubusercontent.com/tv-logo/tv-logos/main/countries/indonesia/$cleaned.png"
    }

    private fun hashId(providerId: Long, url: String, name: String, chNo: Int): String {
        val md = MessageDigest.getInstance("SHA-256")
        val digest = md.digest("$providerId|$url|$name|$chNo".toByteArray())
        return digest.take(12).joinToString("") { "%02x".format(it) }
    }
}
