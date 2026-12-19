package com.example.data.db

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.example.data.model.Channel
import com.example.data.model.EpgProgram
import com.example.data.model.Provider
import com.example.data.model.RecordingItem

@Entity(tableName = "providers")
data class ProviderEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val m3uUrl: String,
    val xmltvUrl: String,
    val isEnabled: Boolean,
    val lastUpdatedMs: Long,
    val channelCount: Int
) {
    fun toDomain() = Provider(
        id = id,
        name = name,
        m3uUrl = m3uUrl,
        xmltvUrl = xmltvUrl,
        isEnabled = isEnabled,
        lastUpdatedMs = lastUpdatedMs,
        channelCount = channelCount
    )
}

@Entity(
    tableName = "channels",
    indices = [
        Index("providerId"),
        Index("tvgId"),
        Index("isRadio"),
        Index("channelNumber")
    ]
)
data class ChannelEntity(
    @PrimaryKey val id: String,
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
    val licenseType: String,
    val licenseKey: String,
    val userAgent: String,
    val referer: String,
    val extraHeadersJson: String,
    val isFavorite: Boolean,
    val preferredDecoder: String?,
    val hasExplicitChNumber: Boolean = false
) {
    fun toDomain() = Channel(
        id = id,
        providerId = providerId,
        channelNumber = channelNumber,
        channelNumberRaw = channelNumberRaw,
        name = name,
        streamUrl = streamUrl,
        logoUrl = logoUrl,
        onlineFallbackLogoUrl = onlineFallbackLogoUrl,
        groupTitle = groupTitle,
        tvgId = tvgId,
        tvgName = tvgName,
        isRadio = isRadio,
        licenseType = licenseType,
        licenseKey = licenseKey,
        userAgent = userAgent,
        referer = referer,
        extraHeadersJson = extraHeadersJson,
        isFavorite = isFavorite,
        preferredDecoder = preferredDecoder,
        hasExplicitChNumber = hasExplicitChNumber
    )

    companion object {
        fun fromDomain(c: Channel) = ChannelEntity(
            id = c.id,
            providerId = c.providerId,
            channelNumber = c.channelNumber,
            channelNumberRaw = c.channelNumberRaw,
            name = c.name,
            streamUrl = c.streamUrl,
            logoUrl = c.logoUrl,
            onlineFallbackLogoUrl = c.onlineFallbackLogoUrl,
            groupTitle = c.groupTitle,
            tvgId = c.tvgId,
            tvgName = c.tvgName,
            isRadio = c.isRadio,
            licenseType = c.licenseType,
            licenseKey = c.licenseKey,
            userAgent = c.userAgent,
            referer = c.referer,
            extraHeadersJson = c.extraHeadersJson,
            isFavorite = c.isFavorite,
            preferredDecoder = c.preferredDecoder,
            hasExplicitChNumber = c.hasExplicitChNumber
        )
    }
}

@Entity(
    tableName = "epg_programs",
    indices = [
        Index("channelTvgId"),
        Index("startTimeMs"),
        Index("endTimeMs")
    ]
)
data class EpgProgramEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val channelTvgId: String,
    val channelNameHint: String,
    val title: String,
    val subTitle: String = "",
    val episodeNum: String = "",
    val iconUrl: String = "",
    val description: String,
    val category: String,
    val startTimeMs: Long,
    val endTimeMs: Long,
    val ageRating: Int?,
    val ratingLabel: String
) {
    fun toDomain() = EpgProgram(
        id = id,
        channelTvgId = channelTvgId,
        channelNameHint = channelNameHint,
        title = title,
        subTitle = subTitle,
        episodeNum = episodeNum,
        iconUrl = iconUrl,
        description = description,
        category = category,
        startTimeMs = startTimeMs,
        endTimeMs = endTimeMs,
        ageRating = ageRating,
        ratingLabel = ratingLabel
    )

    companion object {
        fun fromDomain(p: EpgProgram) = EpgProgramEntity(
            id = p.id,
            channelTvgId = p.channelTvgId,
            channelNameHint = p.channelNameHint,
            title = p.title,
            subTitle = p.subTitle,
            episodeNum = p.episodeNum,
            iconUrl = p.iconUrl,
            description = p.description,
            category = p.category,
            startTimeMs = p.startTimeMs,
            endTimeMs = p.endTimeMs,
            ageRating = p.ageRating,
            ratingLabel = p.ratingLabel
        )
    }
}

@Entity(tableName = "recordings")
data class RecordingEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val channelName: String,
    val programTitle: String,
    val isRadio: Boolean,
    val filePathOrUri: String,
    val isExternalSaf: Boolean,
    val startedAtMs: Long,
    val durationMs: Long,
    val fileSizeBytes: Long,
    val mimeType: String
) {
    fun toDomain() = RecordingItem(
        id = id,
        channelName = channelName,
        programTitle = programTitle,
        isRadio = isRadio,
        filePathOrUri = filePathOrUri,
        isExternalSaf = isExternalSaf,
        startedAtMs = startedAtMs,
        durationMs = durationMs,
        fileSizeBytes = fileSizeBytes,
        mimeType = mimeType
    )
}
