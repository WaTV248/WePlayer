package com.example.data.model

data class VideoTrackInfo(
    val groupIndex: Int,
    val trackIndex: Int,
    val width: Int,
    val height: Int,
    val bitrateBps: Int,
    val frameRate: Float,
    val codec: String,
    val isSelected: Boolean,
    val isSupported: Boolean
) {
    val label: String
        get() {
            val res = if (width > 0 && height > 0) "${width} × ${height}" else "Video"
            val br = if (bitrateBps > 0) "${(bitrateBps + 500) / 1000} kbps" else "Adaptive"
            val fpsText = if (frameRate > 0f) {
                val f = com.example.player.StreamMediaMetadataExtractor.formatFpsShort(frameRate)
                if (f.isNotEmpty()) " • ${f}fps" else ""
            } else ""
            return "$res, $br$fpsText"
        }
}

data class AudioTrackInfo(
    val groupIndex: Int,
    val trackIndex: Int,
    val label: String,
    val language: String,
    val codec: String,
    val channels: Int,
    val sampleRate: Int,
    val bitrateBps: Int,
    val isAudioDescription: Boolean,
    val isSelected: Boolean
) {
    val displayLabel: String
        get() {
            val br = if (bitrateBps > 0) " • ${bitrateBps / 1000} kbps" else ""
            return "$label ($codec$br)"
        }
}

data class SubtitleTrackInfo(
    val groupIndex: Int,
    val trackIndex: Int,
    val label: String,
    val language: String,
    val mimeType: String,
    val standardTag: String,
    val isTeletext: Boolean,
    val isSelected: Boolean
)

data class StreamTechInfo(
    val activeDecoder: DecoderEngine = DecoderEngine.EXOPLAYER,
    val useDeviceBuiltInHardware: Boolean = true,
    val accelerationMode: DecoderAccelerationMode = DecoderAccelerationMode.AUTO,
    val hardwareQualityMode: HardwareCodecQualityMode = HardwareCodecQualityMode.AUTO,
    val amlogicCodecEnabled: Boolean = false,
    val streamBufferSizeMode: StreamBufferSizeMode = StreamBufferSizeMode.DEFAULT,
    val deinterlaceMode: DeinterlaceMode = DeinterlaceMode.AUTO,
    val videoDecoderName: String = "-",
    val isHardwareVideoDecoder: Boolean? = null,
    val activeUserAgent: String = "",
    val activeOrigin: String = "",
    val activeReferer: String = "",
    val protocol: String = "-",
    val containerOrMime: String = "-",
    val videoCodec: String = "-",
    val width: Int = 0,
    val height: Int = 0,
    val frameRate: Float = 0f,
    val videoBitrateBps: Int = 0,
    val audioCodec: String = "-",
    val audioBitrateBps: Int = 0,
    val measuredStreamBitrateBps: Int = 0,
    val audioSampleRate: Int = 0,
    val audioChannels: Int = 0,
    val audioChannelMode: AudioChannelMode = AudioChannelMode.STEREO,
    val hasAudioDescription: Boolean = false,
    val subtitleStandards: List<String> = emptyList(),
    val hasTeletext: Boolean = false,
    val drmScheme: String = "Bebas Enkripsi (FTA)",
    val droppedFrames: Int = 0,
    val bufferedMs: Long = 0L,
    val bufferStateLabel: String = "Siap",
    val decoderFallbackReason: String = "",
    val resolvedUrl: String = "",

    // 19 Video technical fields (Spec #8)
    val videoPid: String = "-",
    val videoFormatVersion: String = "-",
    val videoProfile: String = "-",
    val videoLevel: String = "-",
    val videoFormatSettings: String = "-",
    val videoCodecId: String = "-",
    val videoBitrateMode: String = "-",
    val displayAspectRatio: String = "-",
    val colorSpace: String = "-",
    val chromaSubsampling: String = "-",
    val bitDepth: String = "-",
    val scanType: String = "-",
    val scanOrder: String = "-",
    val colorPrimaries: String = "-",
    val transferCharacteristics: String = "-",
    val matrixCoefficients: String = "-",

    // 13 Audio technical fields (Spec #9)
    val audioPid: String = "-",
    val audioFormatInfo: String = "-",
    val audioFormatVersion: String = "-",
    val audioMuxingMode: String = "-",
    val audioCodecId: String = "-",
    val audioBitrateMode: String = "-",
    val audioChannelLayout: String = "-",
    val audioFrameRate: String = "-",
    val audioCompressionMode: String = "-",
    val audioDelayRelativeToVideo: String = "-"
) {
    val resolutionBadge: String
        get() = when {
            height >= 2160 || width >= 3840 -> "4K"
            height > 0 -> "${height}p"
            else -> "LIVE"
        }

    val isInterlacedStream: Boolean
        get() = scanType.contains("Interlaced", ignoreCase = true) ||
            scanOrder.contains("Field", ignoreCase = true) ||
            videoFormatSettings.contains("MBAFF", ignoreCase = true) ||
            videoFormatSettings.contains("PAFF", ignoreCase = true)

    val decoderAccelBadge: String
        get() = when (isHardwareVideoDecoder) {
            true -> if (accelerationMode == DecoderAccelerationMode.HARDWARE_PLUS) "HW+" else "HW"
            false -> "SW"
            null -> accelerationMode.shortLabel
        }

    val deinterlaceStatusLabel: String
        get() = when (deinterlaceMode) {
            DeinterlaceMode.ON -> "Aktif (SurfaceView HWC)"
            DeinterlaceMode.OFF -> "Nonaktif (TextureView)"
            DeinterlaceMode.AUTO -> if (isInterlacedStream) {
                "Otomatis Aktif (Interlaced terdeteksi)"
            } else {
                "Otomatis (Siap via SurfaceView HWC)"
            }
        }

    val fpsBadge: String
        get() = com.example.player.StreamMediaMetadataExtractor.formatFpsShort(frameRate)

    val effectiveAudioBitrateBps: Int
        get() = audioBitrateBps.coerceAtLeast(0)

    val effectiveVideoBitrateBps: Int
        get() = videoBitrateBps.coerceAtLeast(0)

    val videoBitrateBadge: String
        get() = formatBitrateNumeric(effectiveVideoBitrateBps)

    val audioBitrateBadge: String
        get() = formatBitrateNumeric(effectiveAudioBitrateBps)

    val widthHeightFormatted: String
        get() = if (width > 0 && height > 0) "$width × $height piksel" else "-"

    val frameRateFormatted: String
        get() = if (frameRate > 0f) {
            val short = com.example.player.StreamMediaMetadataExtractor.formatFpsShort(frameRate)
            if (short.contains('.')) "$short fps" else String.format(java.util.Locale.US, "%.2f fps", frameRate)
        } else "-"

    val sampleRateFormatted: String
        get() = if (audioSampleRate > 0) String.format("%.1f kHz (%d Hz)", audioSampleRate / 1000f, audioSampleRate) else "-"

    val audioChannelsFormatted: String
        get() = if (audioChannels > 0) "$audioChannels channel (${audioChannelMode.shortLabel})" else "-"

    val videoFormatShortBadge: String
        get() {
            val mime = videoCodec.lowercase()
            val cid = videoCodecId.lowercase()
            val ver = videoFormatVersion.lowercase()
            return when {
                mime.contains("hevc") || mime.contains("h265") || cid.contains("hvc") || cid.contains("hev") -> "HEVC"
                mime.contains("avc") || mime.contains("h264") || cid.contains("avc") || cid == "27" -> "H.264"
                mime.contains("av01") || mime.contains("av1") -> "AV1"
                mime.contains("vp9") -> "VP9"
                mime.contains("vp8") -> "VP8"
                mime.contains("mpeg2") || ver.contains("version 2") || cid == "2" -> "MPEG-2"
                mime.contains("mp4v") -> "MPEG-4"
                else -> videoCodec.substringAfter("/").uppercase().ifBlank { "VIDEO" }
            }
        }

    val audioFormatShortBadge: String
        get() {
            val mime = audioCodec.lowercase()
            val info = audioFormatInfo.lowercase()
            val cid = audioCodecId.lowercase()
            return when {
                mime.contains("eac3-joc") || info.contains("atmos") -> "Dolby Atmos"
                mime.contains("ac4") -> "Dolby AC-4"
                mime.contains("eac3") || mime.contains("ec-3") || info.contains("e-ac-3") -> "E-AC-3"
                mime.contains("ac3") || info.contains("ac-3") || cid == "129" -> "AC-3"
                mime.contains("mpeg-l2") || info.contains("layer ii") || info.contains("mp2") -> "MP2"
                mime.contains("mpeg") && !mime.contains("mp4a") -> "MP3"
                info.contains("he-aac") || cid.contains("mp4a.40.5") || cid.contains("mp4a.40.29") -> "HE-AAC"
                info.contains("aac-lc") || mime.contains("mp4a") || mime.contains("aac") -> "AAC-LC"
                mime.contains("vorbis") -> "OGG Vorbis"
                mime.contains("opus") -> "Opus"
                mime.contains("flac") -> "FLAC"
                else -> audioCodec.substringAfter("/").uppercase().ifBlank { "AUDIO" }
            }
        }

    private fun formatBitrateNumeric(bps: Int): String {
        return when {
            bps >= 1000 -> "${(bps + 500) / 1000} kbps"
            bps > 0 -> "1 kbps"
            else -> "0 kbps"
        }
    }
}
