package com.example.player

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.drm.DefaultDrmSessionManager
import androidx.media3.exoplayer.drm.DrmSessionManager
import androidx.media3.exoplayer.drm.FrameworkMediaDrm
import androidx.media3.exoplayer.drm.LocalMediaDrmCallback
import com.example.data.model.Channel
import java.util.UUID

data class ParsedDrmConfig(
    val schemeUuid: UUID,
    val schemeLabel: String,
    val localClearKeyJwk: String? = null,
    val licenseUrl: String? = null,
    val requestHeaders: Map<String, String> = emptyMap()
)

@OptIn(UnstableApi::class)
object ClearKeyDrmHelper {

    fun parseChannelDrm(channel: Channel): ParsedDrmConfig? {
        val rawType = channel.licenseType.trim().lowercase()
        val rawKey = channel.licenseKey.trim()
        if (rawType.isBlank() && rawKey.isBlank()) return null

        val uuid = when {
            rawType.contains("clearkey") -> C.CLEARKEY_UUID
            rawType.contains("widevine") -> C.WIDEVINE_UUID
            rawType.contains("playready") -> C.PLAYREADY_UUID
            rawKey.contains(":") && !rawKey.startsWith("http", true) -> C.CLEARKEY_UUID
            rawKey.startsWith("{") -> C.CLEARKEY_UUID
            else -> C.WIDEVINE_UUID
        }

        val schemeLabel = when (uuid) {
            C.CLEARKEY_UUID -> "ClearKey (KODIPROP)"
            C.WIDEVINE_UUID -> "Widevine DRM"
            C.PLAYREADY_UUID -> "PlayReady DRM"
            else -> "DRM Terproteksi"
        }

        if (uuid == C.CLEARKEY_UUID && rawKey.isNotBlank() && !rawKey.startsWith("http", true)) {
            val jwk = if (rawKey.startsWith("{")) {
                rawKey
            } else {
                hexPairsToClearKeyJwk(rawKey)
            }
            if (jwk != null) {
                return ParsedDrmConfig(
                    schemeUuid = C.CLEARKEY_UUID,
                    schemeLabel = schemeLabel,
                    localClearKeyJwk = jwk
                )
            }
        }

        val parts = rawKey.split("|")
        val licenseUrl = parts.firstOrNull()?.trim()?.takeIf { it.startsWith("http", true) }
        val headers = mutableMapOf<String, String>()
        if (parts.size > 1) {
            parts.drop(1).joinToString("&").split("&").forEach { kv ->
                val idx = kv.indexOf('=')
                if (idx > 0) {
                    headers[kv.substring(0, idx).trim()] = kv.substring(idx + 1).trim()
                }
            }
        }

        return ParsedDrmConfig(
            schemeUuid = uuid,
            schemeLabel = schemeLabel,
            licenseUrl = licenseUrl,
            requestHeaders = headers
        )
    }

    fun applyToMediaItemBuilder(
        builder: MediaItem.Builder,
        drm: ParsedDrmConfig?
    ): MediaItem.Builder {
        if (drm == null) return builder
        if (drm.localClearKeyJwk != null) {
            return builder
        }
        val drmBuilder = MediaItem.DrmConfiguration.Builder(drm.schemeUuid)
            .setMultiSession(true)
        if (!drm.licenseUrl.isNullOrBlank()) {
            drmBuilder.setLicenseUri(drm.licenseUrl)
        }
        if (drm.requestHeaders.isNotEmpty()) {
            drmBuilder.setLicenseRequestHeaders(drm.requestHeaders)
        }
        return builder.setDrmConfiguration(drmBuilder.build())
    }

    fun buildLocalClearKeyManager(drm: ParsedDrmConfig?): DrmSessionManager? {
        val jwk = drm?.localClearKeyJwk ?: return null
        return try {
            val callback = LocalMediaDrmCallback(jwk.toByteArray(Charsets.UTF_8))
            DefaultDrmSessionManager.Builder()
                .setUuidAndExoMediaDrmProvider(C.CLEARKEY_UUID, FrameworkMediaDrm.DEFAULT_PROVIDER)
                .setMultiSession(true)
                .build(callback)
        } catch (_: Exception) {
            null
        }
    }

    private fun hexPairsToClearKeyJwk(raw: String): String? {
        val pairs = raw.split(",", ";", "\n")
            .map { it.trim() }
            .filter { it.contains(":") }
        if (pairs.isEmpty()) return null

        val keyObjects = mutableListOf<String>()
        pairs.forEach { pair ->
            val kidRaw = pair.substringBefore(":").trim()
            val keyRaw = pair.substringAfter(":").trim()
            val kidB64 = normalizeToBase64Url(kidRaw) ?: return@forEach
            val keyB64 = normalizeToBase64Url(keyRaw) ?: return@forEach
            keyObjects.add("""{"kty":"oct","kid":"$kidB64","k":"$keyB64"}""")
        }
        if (keyObjects.isEmpty()) return null
        return """{"keys":[${keyObjects.joinToString(",")}],"type":"temporary"}"""
    }

    private fun normalizeToBase64Url(input: String): String? {
        val clean = input.replace("-", "")
        return if (clean.length == 32 && clean.all { it.isDigit() || it in 'a'..'f' || it in 'A'..'F' }) {
            val bytes = ByteArray(16) { idx ->
                clean.substring(idx * 2, idx * 2 + 2).toInt(16).toByte()
            }
            encodeBase64UrlNoPad(bytes)
        } else {
            input.replace("+", "-").replace("/", "_").trimEnd('=')
        }
    }

    private fun encodeBase64UrlNoPad(data: ByteArray): String {
        val alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_"
        val sb = StringBuilder((data.size * 4 + 2) / 3)
        var i = 0
        while (i < data.size) {
            val b0 = data[i].toInt() and 0xFF
            val hasB1 = i + 1 < data.size
            val hasB2 = i + 2 < data.size
            val b1 = if (hasB1) data[i + 1].toInt() and 0xFF else 0
            val b2 = if (hasB2) data[i + 2].toInt() and 0xFF else 0

            sb.append(alphabet[b0 ushr 2])
            sb.append(alphabet[((b0 and 0x03) shl 4) or (b1 ushr 4)])
            if (hasB1) sb.append(alphabet[((b1 and 0x0F) shl 2) or (b2 ushr 6)])
            if (hasB2) sb.append(alphabet[b2 and 0x3F])
            i += 3
        }
        return sb.toString()
    }
}
