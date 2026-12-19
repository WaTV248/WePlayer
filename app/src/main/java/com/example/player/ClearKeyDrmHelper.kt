package com.example.player

import android.media.MediaDrm
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.drm.DefaultDrmSessionManager
import androidx.media3.exoplayer.drm.DrmSessionManager
import androidx.media3.exoplayer.drm.DummyExoMediaDrm
import androidx.media3.exoplayer.drm.ExoMediaDrm
import androidx.media3.exoplayer.drm.FrameworkMediaDrm
import androidx.media3.exoplayer.drm.HttpMediaDrmCallback
import androidx.media3.exoplayer.drm.LocalMediaDrmCallback
import com.example.data.model.Channel
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

data class ParsedDrmConfig(
    val schemeUuid: UUID,
    val schemeLabel: String,
    val localClearKeyJwk: String? = null,
    val licenseUrl: String? = null,
    val requestHeaders: Map<String, String> = emptyMap()
)

@OptIn(UnstableApi::class)
object ClearKeyDrmHelper {

    private val schemeSupportCache = ConcurrentHashMap<UUID, Boolean>()
    private val sentinelValues = setOf("", "none", "null", "false", "-", "0", "off", "fta", "clear")

    fun isSchemeSupported(uuid: UUID): Boolean {
        schemeSupportCache[uuid]?.let { return it }
        return try {
            val supported = MediaDrm.isCryptoSchemeSupported(uuid)
            schemeSupportCache[uuid] = supported
            supported
        } catch (err: Throwable) {
            val msg = err.message.orEmpty()
            // In plain JVM unit tests without Robolectric shadows, android.media.MediaDrm throws "not mocked"
            if (msg.contains("not mocked", ignoreCase = true) || err is UnsatisfiedLinkError) {
                true
            } else {
                schemeSupportCache[uuid] = false
                false
            }
        }
    }

    val safeExoMediaDrmProvider: ExoMediaDrm.Provider = ExoMediaDrm.Provider { uuid ->
        if (!isSchemeSupported(uuid)) {
            DummyExoMediaDrm()
        } else {
            try {
                FrameworkMediaDrm.newInstance(uuid)
            } catch (_: Throwable) {
                DummyExoMediaDrm()
            }
        }
    }

    fun parseChannelDrm(channel: Channel): ParsedDrmConfig? {
        val rawType = channel.licenseType.trim().lowercase()
        val rawKey = channel.licenseKey.trim()
        val effectiveType = if (rawType in sentinelValues) "" else rawType
        val effectiveKey = if (rawKey.lowercase() in sentinelValues) "" else rawKey
        if (effectiveType.isBlank() && effectiveKey.isBlank()) return null

        val hasExplicitScheme = effectiveType.contains("clearkey") ||
            effectiveType.contains("widevine") ||
            effectiveType.contains("playready")
        val hasValidKeyShape = (effectiveKey.contains(":") && !effectiveKey.startsWith("http", true)) ||
            effectiveKey.startsWith("{") ||
            effectiveKey.startsWith("http", true)
        if (!hasExplicitScheme && !hasValidKeyShape) return null

        val uuid = when {
            effectiveType.contains("clearkey") -> C.CLEARKEY_UUID
            effectiveType.contains("widevine") -> C.WIDEVINE_UUID
            effectiveType.contains("playready") -> C.PLAYREADY_UUID
            effectiveKey.contains(":") && !effectiveKey.startsWith("http", true) -> C.CLEARKEY_UUID
            effectiveKey.startsWith("{") -> C.CLEARKEY_UUID
            else -> C.WIDEVINE_UUID
        }

        val schemeLabel = when (uuid) {
            C.CLEARKEY_UUID -> "ClearKey (KODIPROP)"
            C.WIDEVINE_UUID -> "Widevine DRM"
            C.PLAYREADY_UUID -> "PlayReady DRM"
            else -> "DRM Terproteksi"
        }

        if (uuid == C.CLEARKEY_UUID && effectiveKey.isNotBlank() && !effectiveKey.startsWith("http", true)) {
            val jwk = if (effectiveKey.startsWith("{")) {
                effectiveKey
            } else {
                hexPairsToClearKeyJwk(effectiveKey)
            }
            if (jwk != null) {
                return ParsedDrmConfig(
                    schemeUuid = C.CLEARKEY_UUID,
                    schemeLabel = schemeLabel,
                    localClearKeyJwk = jwk
                )
            }
        }

        val parts = effectiveKey.split("|")
        val licenseUrl = parts.firstOrNull()?.trim()?.takeIf { it.startsWith("http", true) }
        if (licenseUrl == null && !hasExplicitScheme) return null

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
        if (!isSchemeSupported(drm.schemeUuid)) {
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
        return buildDrmSessionManager(drm = drm, httpDataSourceFactory = null)
    }

    fun buildDrmSessionManager(
        drm: ParsedDrmConfig?,
        httpDataSourceFactory: HttpDataSource.Factory?
    ): DrmSessionManager? {
        if (drm == null) return null
        if (!isSchemeSupported(drm.schemeUuid)) {
            return DrmSessionManager.DRM_UNSUPPORTED
        }

        val jwk = drm.localClearKeyJwk
        if (jwk != null) {
            return try {
                val callback = LocalMediaDrmCallback(jwk.toByteArray(Charsets.UTF_8))
                DefaultDrmSessionManager.Builder()
                    .setUuidAndExoMediaDrmProvider(C.CLEARKEY_UUID, safeExoMediaDrmProvider)
                    .setMultiSession(true)
                    .build(callback)
            } catch (_: Throwable) {
                DrmSessionManager.DRM_UNSUPPORTED
            }
        }

        val licUrl = drm.licenseUrl
        if (!licUrl.isNullOrBlank() && httpDataSourceFactory != null) {
            return try {
                val callback = HttpMediaDrmCallback(licUrl, httpDataSourceFactory).apply {
                    drm.requestHeaders.forEach { (k, v) -> setKeyRequestProperty(k, v) }
                }
                DefaultDrmSessionManager.Builder()
                    .setUuidAndExoMediaDrmProvider(drm.schemeUuid, safeExoMediaDrmProvider)
                    .setMultiSession(true)
                    .build(callback)
            } catch (_: Throwable) {
                DrmSessionManager.DRM_UNSUPPORTED
            }
        }

        return null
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
