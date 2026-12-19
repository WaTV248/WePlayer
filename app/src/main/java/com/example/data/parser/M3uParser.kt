package com.example.data.parser

import com.example.data.model.Channel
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
    val referer: String = "",
    val origin: String = ""
)

data class M3uParseResult(
    val channels: List<Channel>,
    val nestedPlaylists: List<NestedPlaylistRef>,
    val epgUrls: List<String>,
    val billedMessages: List<String> = emptyList()
) {
    val nestedPlaylistUrls: List<String>
        get() = nestedPlaylists.map { it.url }

    val billedMessage: String
        get() = billedMessages.joinToString("   •   ")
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
        val billedMessages = linkedSetOf<String>()
        val seenChannelIds = HashSet<String>()

        BufferedReader(InputStreamReader(inputStream, Charsets.UTF_8)).use { reader ->
            var playlistDefaultUserAgent = ""
            var playlistDefaultReferer = ""
            var playlistDefaultOrigin = ""
            var playlistDefaultGroup = ""
            var pendingExtInfLine: String? = null
            var pendingGroup: String? = null
            var pendingLicenseType = ""
            var pendingLicenseKey = ""
            var pendingUserAgent = ""
            var pendingReferer = ""
            var pendingOrigin = ""
            val pendingExtraHeaders = linkedMapOf<String, String>()
            var autoNumber = startingIndex

            var rawLine: String?
            while (reader.readLine().also { rawLine = it } != null) {
                val line = rawLine?.trim()?.trimStart('\uFEFF').orEmpty()
                if (line.isEmpty()) continue

                when {
                    line.startsWith("#EXTM3U", ignoreCase = true) -> {
                        val attrs = parseAttributes(line)
                        collectEpgAttributes(attrs, baseUrl, epgUrls)
                        collectBilledMessage(attrs["billed-msg"], billedMessages)
                        val globalUa = extractAttrUserAgent(attrs)
                        if (globalUa.isNotBlank()) playlistDefaultUserAgent = globalUa
                        val globalRef = extractAttrReferer(attrs)
                        if (globalRef.isNotBlank()) playlistDefaultReferer = globalRef
                        val globalOrigin = extractAttrOrigin(attrs)
                        if (globalOrigin.isNotBlank()) playlistDefaultOrigin = globalOrigin
                        val globalGroup = attrs["group-title"].orEmpty().trim()
                        if (globalGroup.isNotBlank()) playlistDefaultGroup = globalGroup
                    }

                    line.startsWith("#BILLED-MSG:", ignoreCase = true) ||
                        line.startsWith("#EXT-BILLED-MSG:", ignoreCase = true) ||
                        line.startsWith("#EXT-X-BILLED-MSG:", ignoreCase = true) -> {
                        val msg = line.substringAfter(":", "").trim().trim('"', '\'')
                        collectBilledMessage(msg, billedMessages)
                    }

                    line.startsWith("#URL-TVG:", ignoreCase = true) -> {
                        val rawUrl = line.substringAfter(":", "").trim().trim('"', '\'')
                        collectEpgUrlString(rawUrl, baseUrl, epgUrls)
                    }

                    line.startsWith("#EXTINF:", ignoreCase = true) -> {
                        if (pendingExtInfLine != null) {
                            pendingGroup = null
                            pendingLicenseType = ""
                            pendingLicenseKey = ""
                            pendingUserAgent = ""
                            pendingReferer = ""
                            pendingOrigin = ""
                            pendingExtraHeaders.clear()
                        }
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
                        if (opt.contains("=")) {
                            val optKey = opt.substringBefore("=").trim().lowercase()
                            val optVal = opt.substringAfter("=", "").trim().trim('"', '\'')
                            if (optVal.isNotBlank()) {
                                when (optKey) {
                                    "http-user-agent", "user-agent" -> {
                                        pendingUserAgent = optVal
                                    }
                                    "http-referrer", "http-referer", "referer", "referrer" -> {
                                        pendingReferer = optVal
                                    }
                                    "http-origin", "origin" -> {
                                        pendingOrigin = optVal
                                    }
                                }
                            }
                        }
                    }

                    line.startsWith("#EXTHTTP:", ignoreCase = true) -> {
                        val rawJson = line.substringAfter("#EXTHTTP:", "").trim()
                        parseFlatJsonHeaders(rawJson).forEach { (key, valStr) ->
                            when {
                                key.equals("User-Agent", ignoreCase = true) -> pendingUserAgent = valStr
                                key.equals("Referer", ignoreCase = true) ||
                                    key.equals("Referrer", ignoreCase = true) -> pendingReferer = valStr
                                key.equals("Origin", ignoreCase = true) ||
                                    key.equals("http-origin", ignoreCase = true) -> pendingOrigin = valStr
                                else -> pendingExtraHeaders[key] = valStr
                            }
                        }
                    }

                    line.startsWith("#") -> {
                        // Ignore other directives
                    }

                    else -> {
                        val currentExtInf = pendingExtInfLine
                        if (currentExtInf == null) {
                            // Ignore any plain text / bare lines not connected to an #EXTINF directive
                            pendingGroup = null
                            pendingLicenseType = ""
                            pendingLicenseKey = ""
                            pendingUserAgent = ""
                            pendingReferer = ""
                            pendingOrigin = ""
                            pendingExtraHeaders.clear()
                            continue
                        }

                        // Stream URL or nested playlist URL linked to #EXTINF
                        val (rawStreamUrl, pipeHeaders) = splitPipeHeaders(line)
                        val cleanUrl = resolveUrlIfPossible(rawStreamUrl, baseUrl)
                        if (isLikelyStreamOrPlaylistTarget(cleanUrl)) {
                            val attrs = parseExtInfAttributes(currentExtInf)
                            collectEpgAttributes(attrs, baseUrl, epgUrls)
                            collectBilledMessage(attrs["billed-msg"], billedMessages)

                            val displayName = extractDisplayName(currentExtInf)
                                .ifBlank { attrs["tvg-name"].orEmpty() }
                                .ifBlank { cleanUrl.substringAfterLast("/").substringBefore("?") }

                            val pipeUa = findHeaderIgnoreCase(pipeHeaders, "User-Agent", "http-user-agent")
                            val pipeRef = findHeaderIgnoreCase(pipeHeaders, "Referer", "Referrer", "http-referrer", "http-referer")
                            val pipeOrigin = findHeaderIgnoreCase(pipeHeaders, "Origin", "http-origin")
                            val resolvedUa = pipeUa
                                .ifBlank { pendingUserAgent }
                                .ifBlank { extractAttrUserAgent(attrs) }
                                .ifBlank { playlistDefaultUserAgent }
                            val resolvedRef = pipeRef
                                .ifBlank { pendingReferer }
                                .ifBlank { extractAttrReferer(attrs) }
                                .ifBlank { playlistDefaultReferer }
                            val resolvedOrigin = pipeOrigin
                                .ifBlank { pendingOrigin }
                                .ifBlank { extractAttrOrigin(attrs) }
                                .ifBlank { playlistDefaultOrigin }

                            val typeAttr = attrs["type"].orEmpty().trim()
                            val isExplicitPlaylist = typeAttr.equals("playlist", ignoreCase = true) ||
                                typeAttr.equals("m3u", ignoreCase = true)

                            if (isExplicitPlaylist && cleanUrl.isNotBlank()) {
                                val nestedGroup = attrs["group-title"].orEmpty()
                                    .ifBlank { pendingGroup.orEmpty() }
                                    .ifBlank { playlistDefaultGroup }
                                    .ifBlank { displayName.trim() }
                                nestedPlaylists.add(
                                    NestedPlaylistRef(
                                        url = cleanUrl,
                                        title = displayName.trim(),
                                        groupTitle = nestedGroup,
                                        userAgent = resolvedUa,
                                        referer = resolvedRef,
                                        origin = resolvedOrigin
                                    )
                                )
                            } else if (cleanUrl.isNotBlank()) {
                                val chNoRaw = attrs["ch-number"].orEmpty().trim()
                                val explicitChNo = parseExplicitChNumber(chNoRaw)
                                val parsedChNo = explicitChNo ?: autoNumber
                                if (explicitChNo == null) {
                                    autoNumber++
                                } else {
                                    autoNumber = maxOf(autoNumber, parsedChNo + 1)
                                }

                                val groupTitle = attrs["group-title"].orEmpty()
                                    .ifBlank { pendingGroup.orEmpty() }
                                    .ifBlank { playlistDefaultGroup }
                                    .ifBlank { defaultGroupTitle }
                                    .ifBlank { "Umum" }

                                val isRadio = isRadioChannel(
                                    attrs = attrs,
                                    displayName = displayName,
                                    groupTitle = groupTitle,
                                    streamUrl = cleanUrl
                                )

                                val logoUrl = attrs["tvg-logo"].orEmpty().trim()
                                val tvgId = attrs["tvg-id"].orEmpty().trim()
                                val tvgName = attrs["tvg-name"].orEmpty().trim().ifBlank { displayName.trim() }

                                val combinedHeaders = LinkedHashMap<String, String>()
                                combinedHeaders.putAll(pendingExtraHeaders)
                                combinedHeaders.putAll(pipeHeaders)
                                if (resolvedOrigin.isNotBlank()) {
                                    val existingOriginKeys = combinedHeaders.keys.filter {
                                        it.equals("Origin", ignoreCase = true) || it.equals("http-origin", ignoreCase = true)
                                    }
                                    existingOriginKeys.forEach { combinedHeaders.remove(it) }
                                    combinedHeaders["Origin"] = resolvedOrigin
                                }
                                val extraJson = if (combinedHeaders.isNotEmpty()) {
                                    encodeFlatJsonHeaders(combinedHeaders)
                                } else ""

                                val baseId = hashId(providerId, cleanUrl, displayName, parsedChNo)
                                var uniqueId = baseId
                                var dupIndex = 2
                                while (!seenChannelIds.add(uniqueId)) {
                                    uniqueId = "${baseId}_$dupIndex"
                                    dupIndex++
                                }

                                channels.add(
                                    Channel(
                                        id = uniqueId,
                                        providerId = providerId,
                                        channelNumber = parsedChNo,
                                        channelNumberRaw = if (explicitChNo != null) chNoRaw else parsedChNo.toString(),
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
                                        userAgent = resolvedUa,
                                        referer = resolvedRef,
                                        extraHeadersJson = extraJson,
                                        hasExplicitChNumber = explicitChNo != null
                                    )
                                )
                            }
                        }

                        // Reset per-item pending state
                        pendingExtInfLine = null
                        pendingGroup = null
                        pendingLicenseType = ""
                        pendingLicenseKey = ""
                        pendingUserAgent = ""
                        pendingReferer = ""
                        pendingOrigin = ""
                        pendingExtraHeaders.clear()
                    }
                }
            }
        }

        val resolvedChannels = resolveUnnumberedChannelCollisions(channels, startingIndex)

        return M3uParseResult(
            channels = resolvedChannels,
            nestedPlaylists = nestedPlaylists,
            epgUrls = epgUrls.toList(),
            billedMessages = billedMessages.toList()
        )
    }

    private fun isLikelyStreamOrPlaylistTarget(cleanUrl: String): Boolean {
        if (cleanUrl.isBlank()) return false
        if (cleanUrl.contains("://")) return true
        return !cleanUrl.contains(' ') && (cleanUrl.contains('/') || cleanUrl.contains('.'))
    }

    private fun resolveUnnumberedChannelCollisions(
        channels: List<Channel>,
        startingIndex: Int
    ): List<Channel> {
        if (channels.none { !it.hasExplicitChNumber }) return channels
        val usedNumbers = channels
            .filter { it.hasExplicitChNumber }
            .map { it.channelNumber }
            .toHashSet()
        return channels.map { ch ->
            if (ch.hasExplicitChNumber) {
                ch
            } else {
                var candidate = maxOf(startingIndex, ch.channelNumber)
                while (!usedNumbers.add(candidate)) {
                    candidate++
                }
                if (candidate == ch.channelNumber) {
                    ch
                } else {
                    ch.copy(
                        channelNumber = candidate,
                        channelNumberRaw = candidate.toString()
                    )
                }
            }
        }
    }

    private fun extractAttrUserAgent(attrs: Map<String, String>): String {
        return (attrs["user-agent"]
            ?: attrs["http-user-agent"]
            ?: attrs["tvg-user-agent"]
            ?: attrs["ua"])
            .orEmpty()
            .trim()
    }

    private fun extractAttrReferer(attrs: Map<String, String>): String {
        return (attrs["referer"]
            ?: attrs["referrer"]
            ?: attrs["http-referer"]
            ?: attrs["http-referrer"])
            .orEmpty()
            .trim()
    }

    private fun extractAttrOrigin(attrs: Map<String, String>): String {
        return (attrs["origin"]
            ?: attrs["http-origin"])
            .orEmpty()
            .trim()
    }

    private fun findHeaderIgnoreCase(headers: Map<String, String>, vararg keys: String): String {
        for (target in keys) {
            val match = headers.entries.firstOrNull { it.key.equals(target, ignoreCase = true) }
            if (match != null && match.value.isNotBlank()) return match.value
        }
        return ""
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
            collectEpgUrlString(combined, baseUrl, epgUrls)
        }
    }

    private fun collectEpgUrlString(
        combined: String,
        baseUrl: String?,
        epgUrls: MutableSet<String>
    ) {
        combined.split(",", ";")
            .map { it.trim().trim('"', '\'') }
            .filter { it.isNotBlank() }
            .map { resolveUrlIfPossible(it, baseUrl) }
            .filter { it.startsWith("http://", ignoreCase = true) || it.startsWith("https://", ignoreCase = true) }
            .forEach { epgUrls.add(it) }
    }

    private fun collectBilledMessage(
        rawMessage: String?,
        outMessages: MutableSet<String>
    ) {
        val normalized = rawMessage
            .orEmpty()
            .replace("\\n", " ")
            .replace(Regex("""\s+"""), " ")
            .trim()
        if (normalized.isNotBlank()) {
            outMessages.add(normalized)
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

    private fun parseExplicitChNumber(raw: String): Int? {
        if (raw.isBlank()) return null
        raw.toIntOrNull()?.let { num ->
            if (num >= 0) return num
        }
        val cleaned = raw.removePrefix("CH").removePrefix("ch").trim()
        cleaned.toIntOrNull()?.let { num ->
            if (num >= 0) return num
        }
        val leadingDigits = Regex("""^(\d+)""").find(cleaned)?.groupValues?.getOrNull(1)
        return leadingDigits?.toIntOrNull()?.takeIf { it >= 0 }
    }

    private fun parseExtInfAttributes(extInfLine: String): Map<String, String> {
        val commaIdx = findDisplayNameCommaIndex(extInfLine)
        val headerPart = if (commaIdx >= 0) extInfLine.substring(0, commaIdx) else extInfLine
        return parseAttributes(headerPart)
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

    private fun findDisplayNameCommaIndex(extInfLine: String): Int {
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
        return lastComma
    }

    private fun extractDisplayName(extInfLine: String): String {
        val lastComma = findDisplayNameCommaIndex(extInfLine)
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

    private val radioWordRegex = Regex("""\b(radio|webradio|siaran radio)\b""", RegexOption.IGNORE_CASE)
    private val fmStationRegex = Regex("""\b\d{2,3}([.,]\d+)?\s*fm\b|\bfm\s*\d{2,3}([.,]\d+)?\b""", RegexOption.IGNORE_CASE)
    private val audioStreamExtRegex = Regex("""\.(aac|aacp|mp3|ogg|oga|opus|m4a|flac|wav|pls|m3u)(\?|$)""", RegexOption.IGNORE_CASE)

    fun isRadioChannel(
        attrs: Map<String, String>,
        displayName: String,
        groupTitle: String,
        streamUrl: String
    ): Boolean {
        val typeAttr = attrs["type"].orEmpty().trim()
        val tvgTypeAttr = attrs["tvg-type"].orEmpty().trim()
        val mediaTypeAttr = attrs["media-type"].orEmpty().trim()
        val radioAttr = attrs["radio"].orEmpty().trim()
        if (typeAttr.equals("tv", ignoreCase = true) ||
            typeAttr.equals("live", ignoreCase = true) ||
            typeAttr.equals("video", ignoreCase = true)
        ) {
            return false
        }
        val explicitRadio = typeAttr.equals("radio", ignoreCase = true) ||
            tvgTypeAttr.equals("radio", ignoreCase = true) ||
            mediaTypeAttr.equals("radio", ignoreCase = true) ||
            radioAttr.equals("true", ignoreCase = true) ||
            radioAttr == "1" ||
            radioAttr.equals("yes", ignoreCase = true)
        if (explicitRadio) return true
        return isLikelyRadioHeuristic(displayName, groupTitle, streamUrl)
    }

    fun isLikelyRadioHeuristic(
        displayName: String,
        groupTitle: String,
        streamUrl: String
    ): Boolean {
        val pathOnly = streamUrl.substringBefore('?')
        if (groupTitle.contains("radio", ignoreCase = true) ||
            groupTitle.contains("webradio", ignoreCase = true) ||
            groupTitle.equals("FM", ignoreCase = true)
        ) {
            return true
        }
        if (audioStreamExtRegex.containsMatchIn(pathOnly) && !pathOnly.endsWith(".m3u", ignoreCase = true)) {
            return true
        }
        val lowerUrl = streamUrl.lowercase()
        if (lowerUrl.contains("icecast") || lowerUrl.contains("shoutcast") || lowerUrl.contains("/radio/")) {
            return true
        }
        val hasTvKeyword = Regex("""\btv\b|\btelevision\b""", RegexOption.IGNORE_CASE).containsMatchIn(displayName)
        if (!hasTvKeyword && (radioWordRegex.containsMatchIn(displayName) || fmStationRegex.containsMatchIn(displayName))) {
            return true
        }
        return false
    }

    private val flatJsonPairRegex = Regex(""""((?:\\.|[^"\\])*)"\s*:\s*"((?:\\.|[^"\\])*)"""")

    fun parseFlatJsonHeaders(rawJson: String): Map<String, String> {
        if (rawJson.isBlank()) return emptyMap()
        val result = LinkedHashMap<String, String>()
        flatJsonPairRegex.findAll(rawJson).forEach { match ->
            val key = unescapeJsonString(match.groupValues[1]).trim()
            val value = unescapeJsonString(match.groupValues[2]).trim()
            if (key.isNotBlank() && value.isNotBlank()) {
                result[key] = value
            }
        }
        return result
    }

    fun encodeFlatJsonHeaders(headers: Map<String, String>): String {
        if (headers.isEmpty()) return ""
        return headers.entries.joinToString(prefix = "{", postfix = "}", separator = ",") { (k, v) ->
            "\"${escapeJsonString(k)}\":\"${escapeJsonString(v)}\""
        }
    }

    private fun escapeJsonString(input: String): String {
        val sb = StringBuilder(input.length + 4)
        for (ch in input) {
            when (ch) {
                '\\' -> sb.append("\\\\")
                '"' -> sb.append("\\\"")
                '\n' -> sb.append("\\n")
                '\r' -> sb.append("\\r")
                '\t' -> sb.append("\\t")
                else -> sb.append(ch)
            }
        }
        return sb.toString()
    }

    private fun unescapeJsonString(input: String): String {
        if (!input.contains('\\')) return input
        val sb = StringBuilder(input.length)
        var i = 0
        while (i < input.length) {
            val ch = input[i]
            if (ch == '\\' && i + 1 < input.length) {
                val next = input[i + 1]
                when (next) {
                    '"' -> sb.append('"')
                    '\\' -> sb.append('\\')
                    '/' -> sb.append('/')
                    'n' -> sb.append('\n')
                    'r' -> sb.append('\r')
                    't' -> sb.append('\t')
                    else -> sb.append(next)
                }
                i += 2
            } else {
                sb.append(ch)
                i++
            }
        }
        return sb.toString()
    }
}
