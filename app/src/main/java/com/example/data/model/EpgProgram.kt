package com.example.data.model

data class EpgProgram(
    val id: Long = 0,
    val channelTvgId: String,
    val channelNameHint: String = "",
    val title: String,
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
}
