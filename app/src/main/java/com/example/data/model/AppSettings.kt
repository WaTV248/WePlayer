package com.example.data.model

data class AppSettings(
    val visualStyle: VisualStylePreset = VisualStylePreset.MARBLE_GOLD,
    val orientationMode: AppOrientationMode = AppOrientationMode.AUTO,
    val showWhiteLogoBox: Boolean = true,
    val enableOnlineLogoFallback: Boolean = true,
    val channelSortMode: ChannelSortMode = ChannelSortMode.CHANNEL_NUMBER,
    val showChannelNumbers: Boolean = true,
    val defaultDecoder: DecoderEngine = DecoderEngine.EXOPLAYER,
    val defaultAspectRatio: AspectRatioMode = AspectRatioMode.FIT,
    val defaultAudioChannelMode: AudioChannelMode = AudioChannelMode.STEREO,
    val preferAudioDescription: Boolean = false,
    val showTechBadgesInOsd: Boolean = true,
    val osdTimeoutSeconds: Int = 6,
    val recordingStorageMode: RecordingStorageMode = RecordingStorageMode.INTERNAL,
    val externalSafTreeUri: String = "",
    val epgTimeOffsetHours: Int = 0,
    val epgAutoRefreshHours: Int = 12,
    val parentalLockEnabled: Boolean = false,
    val parentalPin: String = "0000",
    val parentalMinAgeRating: Int = 17
)
