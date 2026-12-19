package com.example.data.model

data class Channel(
    val id: String,
    val providerId: Long,
    val channelNumber: Int,
    val channelNumberRaw: String,
    val name: String,
    val streamUrl: String,
    val logoUrl: String,
    val onlineFallbackLogoUrl: String,
    val groupTitle: String,
    val tvgId: String,
    val tvgName: String,
    val isRadio: Boolean,
    val licenseType: String = "",
    val licenseKey: String = "",
    val userAgent: String = "",
    val referer: String = "",
    val extraHeadersJson: String = "",
    val isFavorite: Boolean = false,
    val preferredDecoder: String? = null,
    val hasExplicitChNumber: Boolean = false
) {
    val displayNumberLabel: String
        get() = if (channelNumberRaw.isNotBlank()) "CH $channelNumberRaw" else "CH $channelNumber"
}
