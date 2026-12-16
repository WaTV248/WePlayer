package com.example.data.parser

import com.example.data.model.Channel
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStream
import java.io.InputStreamReader
import java.net.URI
import java.security.MessageDigest

data class NestedPlaylistRef(
    val url: String,
    val title: String = "",
    val groupTitle: String = "",
    val userAgent: String = "",
    val referer: String = ""
)

data class M3uParseResult(
    val channels: List<Channel>,
    val nestedPlaylists: List<NestedPlaylistRef>,
    val epgUrls: List<String>
) {
    val nestedPlaylistUrls: List<String>
        get() = nestedPlaylists.map { it.url }
}

object M3uParser {

    // Supports double-quoted ("..."), single-quoted ('...'), and unquoted (val) attributes
    private val attrRegex = Regex("""([a-zA-Z0-9_-]+)\s*=\s*(?:"([^"]*)"|'([^']*)'|([^\s,]+))""")

    fun parse(
        inputStream: InputStream,
        providerId: Long,
        startingIndex: Int = 1,
        baseUrl: String? = null,
        defaultGroupTitle: String = ""
    ): M3uParseResult {
        val channels = mutableListOf<Channel>()
        val nestedPlaylists = mutableListOf<NestedPlaylistRef>()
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
                val line = rawLine?.trim()?.trimStart('\uFEFF').orEmpty()
                if (line.isEmpty()) continue

                when {
                    line.startsWith("#EXTM3U", ignoreCase = true) -> {
                        val attrs = parseAttributes(line)
                        collectEpgAttributes(attrs, baseUrl, epgUrls)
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
                        val (rawStreamUrl, pipeHeaders) = splitPipeHeaders(line)
                        val cleanUrl = resolveUrlIfPossible(rawStreamUrl, baseUrl)
                        val attrs = pendingExtInfLine?.let { parseAttributes(it) }.orEmpty()
                        collectEpgAttributes(attrs, baseUrl, epgUrls)

                        val displayName = pendingExtInfLine
                            ?.let { extractDisplayName(it) }
                            ?.ifBlank { attrs["tvg-name"].orEmpty() }
                            ?.ifBlank { cleanUrl.substringAfterLast("/").substringBefore("?") }
                            ?: cleanUrl.substringAfterLast("/").substringBefore("?")

                        val typeAttr = attrs["type"].orEmpty().trim()
                        val pathWithoutQuery = cleanUrl.substringBefore('?')
                        val isExplicitPlaylist = typeAttr.equals("playlist", ignoreCase = true)
                        val isBareM3uRef = pendingExtInfLine == null &&
                            pathWithoutQuery.endsWith(".m3u", ignoreCase = true)

                        if ((isExplicitPlaylist || isBareM3uRef) && cleanUrl.isNotBlank()) {
                            val ua = pendingUserAgent.ifBlank {
                                pipeHeaders["User-Agent"] ?: pipeHeaders["user-agent"] ?: ""
                            }
                            val ref = pendingReferer.ifBlank {
                                pipeHeaders["Referer"] ?: pipeHeaders["referer"] ?: ""
                            }
                            val nestedGroup = attrs["group-title"].orEmpty()
                                .ifBlank { pendingGroup.orEmpty() }
                                .ifBlank { displayName.trim() }
                            nestedPlaylists.add(
                                NestedPlaylistRef(
                                    url = cleanUrl,
                                    title = displayName.trim(),
                                    groupTitle = nestedGroup,
                                    userAgent = ua,
                                    referer = ref
                                )
                            )
                        } else if (cleanUrl.isNotBlank()) {
                            val chNoRaw = attrs["ch-number"].orEmpty().trim()
                            val parsedChNo = chNoRaw.toIntOrNull() ?: autoNumber
                            if (chNoRaw.isBlank()) autoNumber++ else autoNumber = maxOf(autoNumber + 1, parsedChNo + 1)

                            val groupTitle = attrs["group-title"].orEmpty()
                                .ifBlank { pendingGroup.orEmpty() }
                                .ifBlank { defaultGroupTitle }
                                .ifBlank { "Umum" }

                            val isRadio = attrs["radio"].equals("true", ignoreCase = true) ||
                                groupTitle.contains("radio", ignoreCase = true) ||
                                pathWithoutQuery.endsWith(".aac", ignoreCase = true) ||
                                pathWithoutQuery.endsWith(".mp3", ignoreCase = true) ||
                                pathWithoutQuery.endsWith(".ogg", ignoreCase = true) ||
                                pathWithoutQuery.endsWith(".pls", ignoreCase = true)

                            val logoUrl = attrs["tvg-logo"].orEmpty().trim()
                            val tvgId = attrs["tvg-id"].orEmpty().trim()
                            val tvgName = attrs["tvg-name"].orEmpty().trim().ifBlank { displayName.trim() }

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
            nestedPlaylists = nestedPlaylists,
            epgUrls = epgUrls.toList()
        )
    }

    private fun collectEpgAttributes(
        attrs: Map<String, String>,
        baseUrl: String?,
        epgUrls: MutableSet<String>
    ) {
        val rawTvgUrls = listOfNotNull(
            attrs["url-tvg"],
            attrs["x-tvg-url"],
            attrs["tvg-url"]
        )
        rawTvgUrls.forEach { combined ->
            combined.split(",", ";")
                .map { it.trim().trim('"', '\'') }
                .filter { it.isNotBlank() }
                .map { resolveUrlIfPossible(it, baseUrl) }
                .filter { it.startsWith("http://", ignoreCase = true) || it.startsWith("https://", ignoreCase = true) }
                .forEach { epgUrls.add(it) }
        }
    }

    private fun resolveUrlIfPossible(candidate: String, baseUrl: String?): String {
        val clean = candidate.trim()
        if (clean.isBlank()) return ""
        if (clean.contains("://")) return clean
        if (baseUrl.isNullOrBlank() || (!baseUrl.startsWith("http://", true) && !baseUrl.startsWith("https://", true))) {
            return clean
        }
        return runCatching { URI(baseUrl).resolve(clean).toString() }.getOrDefault(clean)
    }

    private fun parseAttributes(line: String): Map<String, String> {
        val map = mutableMapOf<String, String>()
        attrRegex.findAll(line).forEach { match ->
            val value = match.groupValues[2]
                .ifEmpty { match.groupValues[3] }
                .ifEmpty { match.groupValues[4] }
            map[match.groupValues[1].lowercase()] = value
        }
        return map
    }

    private fun extractDisplayName(extInfLine: String): String {
        var inDouble = false
        var inSingle = false
        var lastComma = -1
        for (i in extInfLine.indices) {
            val c = extInfLine[i]
            when {
                c == '"' && !inSingle -> inDouble = !inDouble
                c == '\'' && !inDouble -> inSingle = !inSingle
                c == ',' && !inDouble && !inSingle -> lastComma = i
            }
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
