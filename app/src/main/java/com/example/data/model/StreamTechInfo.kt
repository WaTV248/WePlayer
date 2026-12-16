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
            val br = if (bitrateBps > 0) String.format("%.2f Mbps", bitrateBps / 1_000_000f) else "Adaptive"
            val fpsText = if (frameRate > 0f) " • ${frameRate.toInt()}fps" else ""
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
    val resolvedUrl: String = ""
) {
    val resolutionBadge: String
        get() = when {
            height >= 2160 -> "4K"
            height > 0 -> "${height}p"
            else -> "LIVE"
        }

    val fpsBadge: String
        get() = if (frameRate > 0f) "${frameRate.toInt()}" else ""

    val effectiveAudioBitrateBps: Int
        get() = when {
            audioBitrateBps > 0 -> audioBitrateBps
            measuredStreamBitrateBps > 0 && width == 0 && (audioChannels > 0 || audioSampleRate > 0) -> measuredStreamBitrateBps
            measuredStreamBitrateBps > 0 && (audioChannels > 0 || audioSampleRate > 0) ->
                (measuredStreamBitrateBps * 0.08).toInt().coerceIn(64_000, 192_000)
            else -> 0
        }

    val effectiveVideoBitrateBps: Int
        get() = when {
            videoBitrateBps > 0 -> videoBitrateBps
            measuredStreamBitrateBps > 0 && (width > 0 || height > 0) -> {
                (measuredStreamBitrateBps - effectiveAudioBitrateBps).coerceAtLeast(0)
            }
            else -> 0
        }

    val videoBitrateBadge: String
        get() = formatBitrateNumeric(effectiveVideoBitrateBps)

    val audioBitrateBadge: String
        get() = formatBitrateNumeric(effectiveAudioBitrateBps)

    private fun formatBitrateNumeric(bps: Int): String {
        return when {
            bps >= 1_000_000 -> String.format("%.2f Mbps", bps / 1_000_000f)
            bps > 0 -> "${bps / 1000} kbps"
            else -> "0 kbps"
        }
    }
}
