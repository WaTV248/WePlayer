package com.example.data.model

data class RemoteButtonMapping(
    val keyCode: Int,
    val keyLabel: String,
    val action: RemoteAction
)

fun defaultRemoteMappings(): Map<String, RemoteButtonMapping> =
    RemoteButtonSlot.entries.associate { slot ->
        val rawLabel = runCatching {
            android.view.KeyEvent.keyCodeToString(slot.defaultKeyCode)
        }.getOrNull().orEmpty().ifBlank { "KEYCODE_${slot.defaultKeyCode}" }
        slot.id to RemoteButtonMapping(
            keyCode = slot.defaultKeyCode,
            keyLabel = rawLabel.removePrefix("KEYCODE_"),
            action = slot.defaultAction
        )
    }

data class AppSettings(
    val visualStyle: VisualStylePreset = VisualStylePreset.MARBLE_GOLD,
    val orientationMode: AppOrientationMode = AppOrientationMode.AUTO,
    val showWhiteLogoBox: Boolean = true,
    val enableOnlineLogoFallback: Boolean = true,
    val channelSortMode: ChannelSortMode = ChannelSortMode.CHANNEL_NUMBER,
    val showChannelNumbers: Boolean = true,
    val defaultDecoder: DecoderEngine = DecoderEngine.EXOPLAYER,
    val useDeviceBuiltInHardware: Boolean = true,
    val decoderAccelerationMode: DecoderAccelerationMode = DecoderAccelerationMode.AUTO,
    val hardwareCodecQualityMode: HardwareCodecQualityMode = HardwareCodecQualityMode.AUTO,
    val amlogicCodecEnabled: Boolean = false,
    val streamBufferSizeMode: StreamBufferSizeMode = StreamBufferSizeMode.DEFAULT,
    val deinterlaceMode: DeinterlaceMode = DeinterlaceMode.AUTO,
    val disabledEngineCodecs: Set<String> = emptySet(),
    val defaultAspectRatio: AspectRatioMode = AspectRatioMode.FIT,
    val defaultAudioChannelMode: AudioChannelMode = AudioChannelMode.STEREO,
    val preferAudioDescription: Boolean = false,
    val showTechBadgesInOsd: Boolean = true,
    val showDebugOverlay: Boolean = false,
    val osdTimeoutSeconds: Int = 6,
    val recordingStorageMode: RecordingStorageMode = RecordingStorageMode.INTERNAL,
    val internalSafTreeUri: String = "",
    val externalSafTreeUri: String = "",
    val playlistAutoRefreshMinutes: Int = 0,
    val epgTimeOffsetHours: Int = 0,
    val epgAutoRefreshHours: Int = 12,
    val parentalLockEnabled: Boolean = false,
    val parentalPin: String = "0000",
    val parentalMinAgeRating: Int = 17,
    val allowInvalidSsl: Boolean = false,
    val mediaSessionEnabled: Boolean = true,
    val remoteMappings: Map<String, RemoteButtonMapping> = defaultRemoteMappings()
)
