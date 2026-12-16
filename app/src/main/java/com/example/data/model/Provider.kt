package com.example.data.model

data class Provider(
    val id: Long = 0,
    val name: String,
    val m3uUrl: String,
    val xmltvUrl: String = "",
    val isEnabled: Boolean = true,
    val lastUpdatedMs: Long = 0L,
    val channelCount: Int = 0
)

data class RecordingItem(
    val id: Long = 0,
    val channelName: String,
    val programTitle: String,
    val isRadio: Boolean,
    val filePathOrUri: String,
    val isExternalSaf: Boolean,
    val startedAtMs: Long,
    val durationMs: Long,
    val fileSizeBytes: Long,
    val mimeType: String
)

data class BlindSearchCandidate(
    val url: String,
    val label: String,
    val streamType: String,
    val statusCode: Int,
    val channelCountHint: Int = 0,
    val isSelected: Boolean = true
)
