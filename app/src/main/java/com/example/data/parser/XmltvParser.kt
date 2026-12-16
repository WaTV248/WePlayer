package com.example.data.parser

import com.example.data.model.EpgProgram
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.BufferedInputStream
import java.io.InputStream
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import java.util.zip.GZIPInputStream

object XmltvParser {

    fun parse(inputStream: InputStream, offsetHours: Int = 0): List<EpgProgram> {
        val programs = mutableListOf<EpgProgram>()
        val channelNames = mutableMapOf<String, String>()
        val buffered = BufferedInputStream(inputStream)
        val actualStream = if (isGzipStream(buffered)) GZIPInputStream(buffered) else buffered

        val factory = XmlPullParserFactory.newInstance()
        val parser = factory.newPullParser()
        parser.setInput(actualStream, "UTF-8")

        var eventType = parser.eventType
        var currentChannelId = ""
        var inChannel = false
        var inProgramme = false
        var inRating = false

        var progChannel = ""
        var progStart = 0L
        var progStop = 0L
        var progTitle = ""
        var progDesc = ""
        var progCategory = ""
        var progRatingLabel = ""

        val offsetMs = offsetHours * 3600_000L

        while (eventType != XmlPullParser.END_DOCUMENT) {
            when (eventType) {
                XmlPullParser.START_TAG -> {
                    when (parser.name.lowercase()) {
                        "channel" -> {
                            inChannel = true
                            currentChannelId = parser.getAttributeValue(null, "id").orEmpty()
                        }
                        "display-name" -> {
                            if (inChannel && currentChannelId.isNotBlank()) {
                                val text = safeNextText(parser)
                                if (text.isNotBlank() && !channelNames.containsKey(currentChannelId)) {
                                    channelNames[currentChannelId] = text
                                }
                            }
                        }
                        "programme" -> {
                            inProgramme = true
                            progChannel = parser.getAttributeValue(null, "channel").orEmpty()
                            progStart = parseXmltvDate(parser.getAttributeValue(null, "start")) + offsetMs
                            progStop = parseXmltvDate(parser.getAttributeValue(null, "stop")) + offsetMs
                            progTitle = ""
                            progDesc = ""
                            progCategory = ""
                            progRatingLabel = ""
                        }
                        "title" -> if (inProgramme) progTitle = safeNextText(parser)
                        "desc" -> if (inProgramme) progDesc = safeNextText(parser)
                        "category" -> if (inProgramme && progCategory.isBlank()) progCategory = safeNextText(parser)
                        "rating" -> if (inProgramme) inRating = true
                        "value" -> if (inProgramme && inRating) progRatingLabel = safeNextText(parser)
                    }
                }
                XmlPullParser.END_TAG -> {
                    when (parser.name.lowercase()) {
                        "channel" -> inChannel = false
                        "rating" -> inRating = false
                        "programme" -> {
                            if (inProgramme && progChannel.isNotBlank() && progStart > 0 && progStop > progStart) {
                                val parsedAge = extractAgeRating(progRatingLabel, progTitle, progCategory)
                                programs.add(
                                    EpgProgram(
                                        channelTvgId = progChannel,
                                        channelNameHint = channelNames[progChannel].orEmpty(),
                                        title = progTitle.ifBlank { "Program Siaran" },
                                        description = progDesc,
                                        category = progCategory.ifBlank { "Umum" },
                                        startTimeMs = progStart,
                                        endTimeMs = progStop,
                                        ageRating = parsedAge,
                                        ratingLabel = progRatingLabel
                                    )
                                )
                            }
                            inProgramme = false
                        }
                    }
                }
            }
            eventType = parser.next()
        }
        return programs
    }

    private fun safeNextText(parser: XmlPullParser): String {
        return try {
            parser.nextText().trim()
        } catch (_: Exception) {
            ""
        }
    }

    private fun isGzipStream(bis: BufferedInputStream): Boolean {
        bis.mark(2)
        val b0 = bis.read()
        val b1 = bis.read()
        bis.reset()
        return b0 == 0x1F && b1 == 0x8B
    }

    private fun parseXmltvDate(raw: String?): Long {
        if (raw.isNullOrBlank()) return 0L
        val cleaned = raw.trim()
        val formats = listOf(
            "yyyyMMddHHmmss Z",
            "yyyyMMddHHmmss",
            "yyyyMMddHHmm Z",
            "yyyyMMddHHmm"
        )
        for (pattern in formats) {
            try {
                val sdf = SimpleDateFormat(pattern, Locale.US)
                if (!pattern.contains("Z")) {
                    sdf.timeZone = TimeZone.getTimeZone("UTC")
                }
                val date = sdf.parse(cleaned)
                if (date != null) return date.time
            } catch (_: Exception) {
            }
        }
        return 0L
    }

    fun extractAgeRating(ratingValue: String, title: String, category: String): Int? {
        val raw = ratingValue.trim().uppercase()
        if (raw.isNotEmpty()) {
            val digits = Regex("""(\d{1,2})""").find(raw)?.groupValues?.get(1)?.toIntOrNull()
            if (digits != null) return digits
            return when {
                raw.contains("TV-MA") || raw.contains("NC-17") || raw == "D" || raw == "X" || raw == "ADULT" -> 18
                raw == "R" || raw.contains("D17") || raw.contains("M18") -> 17
                raw.contains("TV-14") || raw.contains("PG-13") || raw == "R15" -> 14
                raw.contains("TV-PG") || raw == "BO" || raw == "PG" -> 13
                raw.contains("SU") || raw.contains("TV-G") || raw == "G" -> 0
                else -> null
            }
        }
        val combined = "$title $category".uppercase()
        return when {
            combined.contains("18+") || combined.contains("DEWASA") || combined.contains("ADULT") -> 18
            combined.contains("17+") -> 17
            combined.contains("13+") -> 13
            else -> null
        }
    }
}
