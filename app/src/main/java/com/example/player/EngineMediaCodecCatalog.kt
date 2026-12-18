package com.example.player

import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.mediacodec.MediaCodecInfo
import com.example.data.model.DecoderAccelerationMode
import com.example.data.model.DecoderEngine
import com.example.data.model.HardwareCodecQualityMode

data class EngineMediaCodecSpec(
    val number: Int,
    val name: String,
    val mimeType: String,
    val isVideo: Boolean,
    val isSoftware: Boolean
) {
    val formattedEntry: String
        get() = "$number. $name - $mimeType"
}

data class EngineCodecStatusItem(
    val spec: EngineMediaCodecSpec,
    val isPresentOnDevice: Boolean,
    val isEnabledInSettings: Boolean = true
)

data class EngineCodecCatalogSnapshot(
    val audioCodecs: List<EngineCodecStatusItem>,
    val videoCodecs: List<EngineCodecStatusItem>,
    val extraDeviceDecoders: List<String>
) {
    val totalEngineCount: Int get() = audioCodecs.size + videoCodecs.size
    val activeDeviceMatchesCount: Int
        get() = audioCodecs.count { it.isPresentOnDevice } + videoCodecs.count { it.isPresentOnDevice }
    val enabledEngineCount: Int
        get() = audioCodecs.count { it.isEnabledInSettings } + videoCodecs.count { it.isEnabledInSettings }
}

/**
 * Registry resmi daftar Audio & Video MediaCodec yang terintegrasi ke dalam
 * Engine Playback Media3/ExoPlayer serta ditampilkan pada menu Daftar Media Codec
 * di Pengaturan Lanjutan.
 */
object EngineMediaCodecCatalog {

    val AUDIO_CODECS: List<EngineMediaCodecSpec> = listOf(
        EngineMediaCodecSpec(1, "OMX.ffmpeg.atrial.decoder", "audio/ffmpeg", isVideo = false, isSoftware = true),
        EngineMediaCodecSpec(2, "OMX.google.raw.decoder", "audio/raw", isVideo = false, isSoftware = true),
        EngineMediaCodecSpec(3, "c2.android.aac.decoder", "audio/mp4a-latm", isVideo = false, isSoftware = true),
        EngineMediaCodecSpec(4, "OMX.google.aac.decoder", "audio/mp4a-latm", isVideo = false, isSoftware = true),
        EngineMediaCodecSpec(5, "c2.android.amrnb.decoder", "audio/3gpp", isVideo = false, isSoftware = true),
        EngineMediaCodecSpec(6, "OMX.google.amrnb.decoder", "audio/3gpp", isVideo = false, isSoftware = true),
        EngineMediaCodecSpec(7, "c2.android.amrwb.decoder", "audio/amr-wb", isVideo = false, isSoftware = true),
        EngineMediaCodecSpec(8, "OMX.google.amrwb.decoder", "audio/amr-wb", isVideo = false, isSoftware = true),
        EngineMediaCodecSpec(9, "c2.android.flac.decoder", "audio/flac", isVideo = false, isSoftware = true),
        EngineMediaCodecSpec(10, "OMX.google.flac.decoder", "audio/flac", isVideo = false, isSoftware = true),
        EngineMediaCodecSpec(11, "c2.android.g711.alaw.decoder", "audio/g711-alaw", isVideo = false, isSoftware = true),
        EngineMediaCodecSpec(12, "OMX.google.g711.alaw.decoder", "audio/g711-alaw", isVideo = false, isSoftware = true),
        EngineMediaCodecSpec(13, "c2.android.g711.mlaw.decoder", "audio/g711-mlaw", isVideo = false, isSoftware = true),
        EngineMediaCodecSpec(14, "OMX.google.g711.mlaw.decoder", "audio/g711-mlaw", isVideo = false, isSoftware = true),
        EngineMediaCodecSpec(15, "c2.android.mp3.decoder", "audio/mpeg", isVideo = false, isSoftware = true),
        EngineMediaCodecSpec(16, "OMX.google.mp3.decoder", "audio/mpeg", isVideo = false, isSoftware = true),
        EngineMediaCodecSpec(17, "c2.android.opus.decoder", "audio/opus", isVideo = false, isSoftware = true),
        EngineMediaCodecSpec(18, "OMX.google.opus.decoder", "audio/opus", isVideo = false, isSoftware = true),
        EngineMediaCodecSpec(19, "c2.android.raw.decoder", "audio/raw", isVideo = false, isSoftware = true),
        EngineMediaCodecSpec(20, "c2.android.vorbis.decoder", "audio/vorbis", isVideo = false, isSoftware = true),
        EngineMediaCodecSpec(21, "OMX.google.vorbis.decoder", "audio/vorbis", isVideo = false, isSoftware = true),
        EngineMediaCodecSpec(22, "OMX.google.gsm.decoder", "audio/gsm", isVideo = false, isSoftware = true)
    )

    val VIDEO_CODECS: List<EngineMediaCodecSpec> = listOf(
        EngineMediaCodecSpec(1, "OMX.ffmpeg.vtrial.decoder", "video/ffmpeg", isVideo = true, isSoftware = true),
        EngineMediaCodecSpec(2, "OMX.qcom.video.decoder.avc", "video/avc", isVideo = true, isSoftware = false),
        EngineMediaCodecSpec(3, "OMX.qti.video.decoder.h263sw", "video/3gpp", isVideo = true, isSoftware = true),
        EngineMediaCodecSpec(4, "OMX.qcom.video.decoder.hevc", "video/hevc", isVideo = true, isSoftware = false),
        EngineMediaCodecSpec(5, "OMX.qcom.video.decoder.mpeg2", "video/mpeg2", isVideo = true, isSoftware = false),
        EngineMediaCodecSpec(6, "OMX.qti.video.decoder.mpeg4sw", "video/mp4v-es", isVideo = true, isSoftware = true),
        EngineMediaCodecSpec(7, "OMX.qti.video.decoder.vc1sw", "video/x-ms-wmv", isVideo = true, isSoftware = true),
        EngineMediaCodecSpec(8, "OMX.qcom.video.decoder.vp8", "video/x-vnd.on2.vp8", isVideo = true, isSoftware = false),
        EngineMediaCodecSpec(9, "OMX.qcom.video.decoder.vp9", "video/x-vnd.on2.vp9", isVideo = true, isSoftware = false),
        EngineMediaCodecSpec(10, "c2.android.av1-dav1d.decoder", "video/av01", isVideo = true, isSoftware = true),
        EngineMediaCodecSpec(11, "c2.android.avc.decoder", "video/avc", isVideo = true, isSoftware = true),
        EngineMediaCodecSpec(12, "OMX.google.h264.decoder", "video/avc", isVideo = true, isSoftware = true),
        EngineMediaCodecSpec(13, "c2.android.h263.decoder", "video/3gpp", isVideo = true, isSoftware = true),
        EngineMediaCodecSpec(14, "OMX.google.h263.decoder", "video/3gpp", isVideo = true, isSoftware = true),
        EngineMediaCodecSpec(15, "c2.android.hevc.decoder", "video/hevc", isVideo = true, isSoftware = true),
        EngineMediaCodecSpec(16, "OMX.google.hevc.decoder", "video/hevc", isVideo = true, isSoftware = true),
        EngineMediaCodecSpec(17, "c2.android.mpeg4.decoder", "video/mp4v-es", isVideo = true, isSoftware = true),
        EngineMediaCodecSpec(18, "OMX.google.mpeg4.decoder", "video/mp4v-es", isVideo = true, isSoftware = true),
        EngineMediaCodecSpec(19, "c2.android.vp8.decoder", "video/x-vnd.on2.vp8", isVideo = true, isSoftware = true),
        EngineMediaCodecSpec(20, "OMX.google.vp8.decoder", "video/x-vnd.on2.vp8", isVideo = true, isSoftware = true),
        EngineMediaCodecSpec(21, "c2.android.vp9.decoder", "video/x-vnd.on2.vp9", isVideo = true, isSoftware = true),
        EngineMediaCodecSpec(22, "OMX.google.vp9.decoder", "video/x-vnd.on2.vp9", isVideo = true, isSoftware = true),
        EngineMediaCodecSpec(23, "c2.android.av1.decoder", "video/av01", isVideo = true, isSoftware = true)
    )

    private val audioByName: Map<String, EngineMediaCodecSpec> = AUDIO_CODECS.associateBy { it.name.lowercase() }
    private val videoByName: Map<String, EngineMediaCodecSpec> = VIDEO_CODECS.associateBy { it.name.lowercase() }
    private val allEngineNamesLower: Set<String> = audioByName.keys + videoByName.keys

    fun findSpec(codecName: String): EngineMediaCodecSpec? {
        val key = codecName.lowercase()
        return videoByName[key] ?: audioByName[key]
    }

    fun isAmlogicCodecName(name: String): Boolean {
        val lower = name.lowercase()
        return lower.contains(".amlogic.") || lower.startsWith("omx.amlogic") || lower.startsWith("c2.amlogic")
    }

    fun isSoftwareCodecName(name: String): Boolean {
        findSpec(name)?.let { return it.isSoftware }
        val lower = name.lowercase()
        return lower.startsWith("c2.android.") ||
            lower.startsWith("omx.google.") ||
            lower.startsWith("omx.ffmpeg.") ||
            lower.contains("sw")
    }

    fun isHardwareCodecName(name: String): Boolean {
        findSpec(name)?.let { return !it.isSoftware }
        if (isSoftwareCodecName(name)) return false
        val lower = name.lowercase()
        return isAmlogicCodecName(lower) || lower.startsWith("c2.") || lower.startsWith("omx.")
    }

    fun buildSnapshot(
        deviceDecoderNames: Set<String>,
        disabledCodecNames: Set<String> = emptySet()
    ): EngineCodecCatalogSnapshot {
        val lowerDeviceSet = deviceDecoderNames.map { it.lowercase() }.toSet()
        val lowerDisabledSet = disabledCodecNames.map { it.lowercase() }.toSet()
        val audioItems = AUDIO_CODECS.map { spec ->
            val key = spec.name.lowercase()
            EngineCodecStatusItem(
                spec = spec,
                isPresentOnDevice = key in lowerDeviceSet,
                isEnabledInSettings = key !in lowerDisabledSet
            )
        }
        val videoItems = VIDEO_CODECS.map { spec ->
            val key = spec.name.lowercase()
            EngineCodecStatusItem(
                spec = spec,
                isPresentOnDevice = key in lowerDeviceSet,
                isEnabledInSettings = key !in lowerDisabledSet
            )
        }
        val extras = deviceDecoderNames
            .filter { it.lowercase() !in allEngineNamesLower }
            .sorted()
        return EngineCodecCatalogSnapshot(
            audioCodecs = audioItems,
            videoCodecs = videoItems,
            extraDeviceDecoders = extras
        )
    }

    /**
     * Mengurutkan daftar MediaCodecInfo (baik audio maupun video) sesuai Engine Playback,
     * mode akselerasi HW/HW+/SW, kualitas codec hardware, serta aktivasi AmLogic
     * tanpa menambahkan entry fiktif yang tidak ada di sistem Android.
     */
    @UnstableApi
    fun rankDecoderInfos(
        mimeType: String,
        availableInfos: List<MediaCodecInfo>,
        decoder: DecoderEngine,
        accelMode: DecoderAccelerationMode,
        qualityMode: HardwareCodecQualityMode = HardwareCodecQualityMode.AUTO,
        amlogicEnabled: Boolean = false,
        disabledCodecNames: Set<String> = emptySet(),
        quarantinedCodecNames: Set<String> = emptySet(),
        preferBuiltInHardware: Boolean = true
    ): List<MediaCodecInfo> {
        if (availableInfos.isEmpty()) return availableInfos
        return rankCodecItems(
            mimeType = mimeType,
            items = availableInfos,
            nameOf = { it.name },
            isHardwareFlag = { it.hardwareAccelerated },
            isSoftwareFlag = { it.softwareOnly },
            decoder = decoder,
            accelMode = accelMode,
            qualityMode = qualityMode,
            amlogicEnabled = amlogicEnabled,
            disabledCodecNames = disabledCodecNames,
            quarantinedCodecNames = quarantinedCodecNames,
            preferBuiltInHardware = preferBuiltInHardware
        )
    }

    fun <T> rankCodecItems(
        mimeType: String,
        items: List<T>,
        nameOf: (T) -> String,
        isHardwareFlag: (T) -> Boolean,
        isSoftwareFlag: (T) -> Boolean,
        decoder: DecoderEngine,
        accelMode: DecoderAccelerationMode,
        qualityMode: HardwareCodecQualityMode = HardwareCodecQualityMode.AUTO,
        amlogicEnabled: Boolean = false,
        disabledCodecNames: Set<String> = emptySet(),
        quarantinedCodecNames: Set<String> = emptySet(),
        preferBuiltInHardware: Boolean = true
    ): List<T> {
        if (items.isEmpty()) return items
        val lowerDisabled = disabledCodecNames.map { it.lowercase() }.toSet()
        val lowerQuarantined = quarantinedCodecNames.map { it.lowercase() }.toSet()
        val enabledItems = if (lowerDisabled.isEmpty()) {
            items
        } else {
            items.filter { nameOf(it).lowercase() !in lowerDisabled }
        }
        val activePool = if (lowerQuarantined.isEmpty()) {
            enabledItems
        } else {
            val nonQuarantined = enabledItems.filter { nameOf(it).lowercase() !in lowerQuarantined }
            // Jika seluruh codec terkarantina, pertahankan software decoder agar pemutaran tetap aman
            nonQuarantined.ifEmpty {
                enabledItems.filter { isSoftwareFlag(it) || isSoftwareCodecName(nameOf(it)) }
                    .ifEmpty { enabledItems }
            }
        }
        if (activePool.size <= 1) return activePool

        val isAudio = mimeType.startsWith("audio/", ignoreCase = true)
        val effectiveAccel = if (preferBuiltInHardware && accelMode == DecoderAccelerationMode.AUTO) {
            DecoderAccelerationMode.HARDWARE_PLUS
        } else {
            accelMode
        }

        // Pada mode SOFTWARE (termasuk fallback otomatis), utamakan decoder lunak terlebih dahulu
        val prioritizedPool = if (effectiveAccel == DecoderAccelerationMode.SOFTWARE) {
            val swOnly = activePool.filter { item ->
                isSoftwareFlag(item) || isSoftwareCodecName(nameOf(item))
            }
            if (swOnly.isNotEmpty()) swOnly + activePool.filterNot { it in swOnly } else activePool
        } else {
            activePool
        }

        return prioritizedPool.sortedBy { item ->
            scoreCandidate(
                name = nameOf(item),
                isAudio = isAudio,
                isHwFlag = isHardwareFlag(item),
                isSwFlag = isSoftwareFlag(item),
                decoder = decoder,
                accelMode = effectiveAccel,
                qualityMode = qualityMode,
                amlogicEnabled = amlogicEnabled
            )
        }
    }

    private fun scoreCandidate(
        name: String,
        isAudio: Boolean,
        isHwFlag: Boolean,
        isSwFlag: Boolean,
        decoder: DecoderEngine,
        accelMode: DecoderAccelerationMode,
        qualityMode: HardwareCodecQualityMode,
        amlogicEnabled: Boolean
    ): Int {
        val lower = name.lowercase()
        val spec = if (isAudio) audioByName[lower] else videoByName[lower]
        val catalogRank = spec?.number ?: 100
        val isRegistered = spec != null
        val isFfmpeg = lower.startsWith("omx.ffmpeg.")
        val isOmx = lower.startsWith("omx.")
        val isC2Vendor = lower.startsWith("c2.") && !lower.startsWith("c2.android.")
        val isAmlogic = isAmlogicCodecName(lower)
        val isGoldfishOrTest = lower.contains("goldfish")
        val isSw = isSwFlag || (spec?.isSoftware ?: isSoftwareCodecName(name))
        val isHw = !isSw && (isHwFlag || isHardwareCodecName(name))

        val tier = when {
            decoder == DecoderEngine.FFMPEG -> when {
                isFfmpeg -> 0
                isSw && isRegistered -> 1
                isSw -> 2
                isRegistered -> 3
                else -> 4
            }
            decoder == DecoderEngine.OPENMAX -> when {
                accelMode != DecoderAccelerationMode.SOFTWARE && amlogicEnabled && isAmlogic -> 0
                accelMode == DecoderAccelerationMode.SOFTWARE && isOmx && isSw -> 0
                accelMode != DecoderAccelerationMode.SOFTWARE && isOmx && isHw -> 1
                isOmx && isRegistered -> 2
                isOmx -> 3
                isRegistered -> 4
                else -> 5
            }
            accelMode == DecoderAccelerationMode.SOFTWARE -> when {
                isSw && isRegistered -> 0
                isSw -> 1
                isRegistered -> 2
                else -> 3
            }
            else -> {
                // AUTO / HARDWARE / HARDWARE_PLUS:
                // Utamakan Codec2 vendor HW (lebih stabil dari legacy OMX) & AmLogic (bila aktif), lalu fallback SW di akhir daftar.
                when {
                    amlogicEnabled && isAmlogic && isHw -> 0
                    isHw && isC2Vendor && !isGoldfishOrTest -> 1
                    isHw && isRegistered -> 2
                    isHw -> 3
                    isSw && isRegistered -> 4
                    isSw -> 5
                    else -> 6
                }
            }
        }
        val amlogicBias = if (amlogicEnabled && isAmlogic) -50 else 0
        val c2ModernBias = if (isC2Vendor && isHw && !isGoldfishOrTest) -120 else 0
        val legacyOmxPenalty = if (decoder != DecoderEngine.OPENMAX && isOmx && isHw && !isAmlogic) 40 else 0
        return (tier * 1000) + catalogRank + amlogicBias + c2ModernBias + legacyOmxPenalty
    }
}
