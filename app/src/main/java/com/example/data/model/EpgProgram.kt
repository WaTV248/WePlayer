package com.example.data.model

data class EpgProgram(
    val id: Long = 0,
    val channelTvgId: String,
    val channelNameHint: String = "",
    val title: String,
    val subTitle: String = "",
    val episodeNum: String = "",
    val iconUrl: String = "",
    val description: String,
    val category: String,
    val startTimeMs: Long,
    val endTimeMs: Long,
    val ageRating: Int? = null,
    val ratingLabel: String = ""
) {
    fun progressFraction(nowMs: Long): Float {
        val total = (endTimeMs - startTimeMs).coerceAtLeast(1L)
        return ((nowMs - startTimeMs).toFloat() / total.toFloat()).coerceIn(0f, 1f)
    }

    fun isAiringAt(nowMs: Long): Boolean = nowMs in startTimeMs..endTimeMs

    fun remainingMinutesLabel(nowMs: Long): String {
        val remMins = ((endTimeMs - nowMs) / 60_000L).coerceAtLeast(0L)
        return "$remMins menit tersisa"
    }

    val durationMinutesLabel: String
        get() {
            val mins = ((endTimeMs - startTimeMs) / 60_000L).coerceAtLeast(1L)
            return if (mins >= 60 && mins % 60 == 0L) {
                "${mins / 60}j"
            } else if (mins >= 60) {
                "${mins / 60}j ${mins % 60}m"
            } else {
                "${mins}m"
            }
        }

    /**
     * Compact episode/subtitle line shown under program titles in Channel List & EPG List
     * (e.g. "episode 26.5 — Sydney T..." or subtitle/desc fallback).
     */
    val episodeListLine: String
        get() {
            val ep = formatEpisodeDot(episodeNum)
            return when {
                ep.isNotBlank() && subTitle.isNotBlank() -> "$ep — $subTitle"
                ep.isNotBlank() -> ep
                subTitle.isNotBlank() -> subTitle
                else -> description.trim()
            }
        }

    /**
     * Rich Season/Episode line shown inside EPG detail card (e.g. "S2026 E243 — Wednesday 16 December 2026").
     */
    val seasonEpisodeDetailLine: String
        get() {
            val se = formatSeasonEpisode(episodeNum)
            return when {
                se.isNotBlank() && subTitle.isNotBlank() -> "$se — $subTitle"
                se.isNotBlank() -> se
                subTitle.isNotBlank() -> subTitle
                else -> ""
            }
        }

    companion object {
        fun formatEpisodeDot(raw: String): String {
            val trimmed = raw.trim()
            if (trimmed.isBlank()) return ""
            val nsMatch = Regex("""^(\d*)\.(\d*)(?:\..*)?$""").find(trimmed)
            if (nsMatch != null && !trimmed.startsWith("S", ignoreCase = true)) {
                val season = nsMatch.groupValues[1].toIntOrNull()?.plus(1)
                val ep = nsMatch.groupValues[2].toIntOrNull()?.plus(1)
                return when {
                    season != null && ep != null -> "episode $season.$ep"
                    ep != null -> "episode $ep"
                    else -> trimmed
                }
            }
            return if (trimmed.startsWith("episode", ignoreCase = true) ||
                trimmed.startsWith("S", ignoreCase = true)
            ) {
                trimmed
            } else {
                "episode $trimmed"
            }
        }

        fun formatSeasonEpisode(raw: String): String {
            val trimmed = raw.trim()
            if (trimmed.isBlank()) return ""
            val nsMatch = Regex("""^(\d*)\.(\d*)(?:\..*)?$""").find(trimmed)
            if (nsMatch != null && !trimmed.startsWith("S", ignoreCase = true)) {
                val season = nsMatch.groupValues[1].toIntOrNull()?.plus(1)
                val ep = nsMatch.groupValues[2].toIntOrNull()?.plus(1)
                return when {
                    season != null && ep != null -> "S$season E$ep"
                    ep != null -> "E$ep"
                    else -> trimmed
                }
            }
            return trimmed
        }
    }
}
