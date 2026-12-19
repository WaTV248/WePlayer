package com.example.player

import android.graphics.Color
import android.util.SparseArray
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.text.Cue
import androidx.media3.common.util.Consumer
import androidx.media3.common.util.ParsableByteArray
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.text.SubtitleDecoderFactory
import androidx.media3.extractor.ExtractorOutput
import androidx.media3.extractor.TrackOutput
import androidx.media3.extractor.text.CuesWithTiming
import androidx.media3.extractor.text.DefaultSubtitleParserFactory
import androidx.media3.extractor.text.SimpleSubtitleDecoder
import androidx.media3.extractor.text.Subtitle
import androidx.media3.extractor.text.SubtitleDecoder
import androidx.media3.extractor.text.SubtitleParser
import androidx.media3.extractor.text.ttml.TtmlParser
import androidx.media3.extractor.ts.DefaultTsPayloadReaderFactory
import androidx.media3.extractor.ts.DvbSubtitleReader
import androidx.media3.extractor.ts.ElementaryStreamReader
import androidx.media3.extractor.ts.PesReader
import androidx.media3.extractor.ts.TsPayloadReader
import java.nio.charset.Charset

object WePlayerSubtitleMimeTypes {
    const val APPLICATION_ARIB_B24 = "application/arib-b24"
    const val APPLICATION_ARIB_TTML = "application/arib-ttml+xml"
    const val APPLICATION_IMSC1 = "application/imsc1+xml"
    const val APPLICATION_EBUTTD = "application/ebu-tt-d+xml"
    const val TEXT_TTML = "text/ttml"

    fun isTtmlVariant(mimeType: String?): Boolean {
        val m = mimeType?.lowercase().orEmpty()
        return m == MimeTypes.APPLICATION_TTML ||
            m == APPLICATION_ARIB_TTML ||
            m == APPLICATION_IMSC1 ||
            m == APPLICATION_EBUTTD ||
            m == TEXT_TTML
    }
}

/**
 * Decoder untuk subtitel siaran ARIB STD-B24 (ISDB-T / PES 0xBD Data Group),
 * mampu mengurai data group management + statement body (ASCII/Alphanumeric,
 * Hiragana, Katakana, Kanji JIS X 0208, kode warna ARIB, serta fallback UTF-8).
 */
@OptIn(UnstableApi::class)
class AribB24SubtitleParser : SubtitleParser {

    override fun getCueReplacementBehavior(): Int = Format.CUE_REPLACEMENT_BEHAVIOR_REPLACE

    override fun parse(
        data: ByteArray,
        offset: Int,
        length: Int,
        outputOptions: SubtitleParser.OutputOptions,
        output: Consumer<CuesWithTiming>
    ) {
        if (length <= 0 || offset < 0 || offset + length > data.size) return
        val slice = if (offset == 0 && length == data.size) data else data.copyOfRange(offset, offset + length)
        val parsed = decodePesOrDataGroup(slice)
        val startUs = outputOptions.startTimeUs.takeIf { it != C.TIME_UNSET } ?: 0L
        if (parsed.clearScreen && parsed.lines.isEmpty()) {
            output.accept(CuesWithTiming(emptyList(), startUs, 100_000L))
            return
        }
        if (parsed.lines.isNotEmpty()) {
            val text = parsed.lines.joinToString("\n").trim()
            if (text.isNotEmpty()) {
                val cue = Cue.Builder()
                    .setText(text)
                    .setLine(0.86f, Cue.LINE_TYPE_FRACTION)
                    .setLineAnchor(Cue.ANCHOR_TYPE_END)
                    .setPosition(0.5f)
                    .setPositionAnchor(Cue.ANCHOR_TYPE_MIDDLE)
                    .build()
                output.accept(CuesWithTiming(listOf(cue), startUs, parsed.durationUs))
            }
        }
    }

    data class AribDecodedCue(
        val lines: List<String> = emptyList(),
        val clearScreen: Boolean = false,
        val durationUs: Long = 4_000_000L,
        val foregroundColor: Int = Color.WHITE
    )

    companion object {
        fun decodePesOrDataGroup(bytes: ByteArray): AribDecodedCue {
            if (bytes.isEmpty()) return AribDecodedCue()

            // Strip synchronized / asynchronous ARIB PES private data header if present:
            // data_identifier (0x80 for synchronized, 0x81 for async/superimpose), private_stream_id (0xFF), PES_data_packet_header_length
            var pos = 0
            if (bytes.size >= 4 &&
                ((bytes[0].toInt() and 0xFF) == 0x80 || (bytes[0].toInt() and 0xFF) == 0x81) &&
                (bytes[1].toInt() and 0xFF) == 0xFF
            ) {
                val headerLen = bytes[2].toInt() and 0x0F
                pos = 3 + headerLen
            }
            if (pos + 5 > bytes.size) {
                return decodeTextFallback(bytes)
            }

            // Parse Data Group header: data_group_id (6 bits) + version (2 bits), link_number, last_link_number, data_group_size(16)
            val dataGroupId = (bytes[pos].toInt() and 0xFC) ushr 2
            val dataGroupSize = ((bytes[pos + 3].toInt() and 0xFF) shl 8) or (bytes[pos + 4].toInt() and 0xFF)
            val groupBodyStart = pos + 5
            val groupBodyEnd = minOf(bytes.size, groupBodyStart + dataGroupSize)

            // Management group (0x00 or 0x20) has no display text; Caption statement is 0x01..0x08 / 0x21..0x28
            if ((dataGroupId and 0x1F) == 0) {
                return AribDecodedCue()
            }
            if (groupBodyStart + 5 > groupBodyEnd) {
                return decodeTextFallback(bytes)
            }

            // Caption statement data: TMD(2b) + reserved(6b) [+ STM if TMD!=0] + data_unit_loop_length(24b)
            val tmd = (bytes[groupBodyStart].toInt() ushr 6) and 0x03
            var cursor = groupBodyStart + 1
            if (tmd == 1 || tmd == 2) {
                cursor += 5 // STM (36 bits + 4 reserved bits = 5 bytes)
            }
            if (cursor + 3 > groupBodyEnd) return AribDecodedCue()
            val unitLoopLen = ((bytes[cursor].toInt() and 0xFF) shl 16) or
                ((bytes[cursor + 1].toInt() and 0xFF) shl 8) or
                (bytes[cursor + 2].toInt() and 0xFF)
            cursor += 3
            val loopEnd = minOf(groupBodyEnd, cursor + unitLoopLen)

            val sb = StringBuilder()
            var clearScreen = false
            var color = Color.WHITE

            while (cursor + 5 <= loopEnd) {
                val unitSeparator = bytes[cursor].toInt() and 0xFF
                val unitParam = bytes[cursor + 1].toInt() and 0xFF
                val unitSize = ((bytes[cursor + 2].toInt() and 0xFF) shl 16) or
                    ((bytes[cursor + 3].toInt() and 0xFF) shl 8) or
                    (bytes[cursor + 4].toInt() and 0xFF)
                val unitStart = cursor + 5
                val unitEnd = minOf(loopEnd, unitStart + unitSize)
                if (unitSeparator == 0x1F && unitParam == 0x20 && unitEnd > unitStart) {
                    val decoded = decodeArib8BitStatement(bytes, unitStart, unitEnd)
                    if (decoded.clearScreen) clearScreen = true
                    color = decoded.foregroundColor
                    if (decoded.text.isNotBlank()) {
                        if (sb.isNotEmpty() && !sb.endsWith('\n')) sb.append('\n')
                        sb.append(decoded.text)
                    }
                }
                cursor = unitEnd
                if (unitSize == 0) break
            }

            val lines = sb.toString()
                .lines()
                .map { it.trimEnd() }
                .filter { it.isNotBlank() }

            return AribDecodedCue(
                lines = lines,
                clearScreen = clearScreen,
                foregroundColor = color
            )
        }

        private data class StatementResult(
            val text: String,
            val clearScreen: Boolean,
            val foregroundColor: Int
        )

        private enum class AribGSet {
            KANJI,
            ALPHANUMERIC,
            HIRAGANA,
            KATAKANA
        }

        private fun decodeArib8BitStatement(bytes: ByteArray, start: Int, end: Int): StatementResult {
            val out = StringBuilder()
            var g0 = AribGSet.KANJI
            var g1 = AribGSet.ALPHANUMERIC
            var g2 = AribGSet.HIRAGANA
            var g3 = AribGSet.KATAKANA
            var gl = 0
            var gr = 2
            var ssShift = -1
            var clearScreen = false
            var color = Color.WHITE

            var i = start
            while (i < end) {
                val b = bytes[i].toInt() and 0xFF
                when {
                    // C0 control codes
                    b == 0x0C -> {
                        clearScreen = true
                        i++
                    }
                    b == 0x0D || b == 0x0A -> {
                        if (out.isNotEmpty() && !out.endsWith('\n')) out.append('\n')
                        i++
                    }
                    b == 0x0E -> { gl = 1; i++ } // LS1
                    b == 0x0F -> { gl = 0; i++ } // LS0
                    b == 0x19 -> { ssShift = 2; i++ } // SS2
                    b == 0x1D -> { ssShift = 3; i++ } // SS3
                    b == 0x20 || b == 0xA0 -> {
                        out.append(' ')
                        i++
                    }
                    b == 0x1B -> {
                        // ISO-2022 escape sequence for G-set switching
                        i++
                        if (i >= end) break
                        val esc1 = bytes[i].toInt() and 0xFF
                        when (esc1) {
                            0x6E -> { gl = 2; i++ } // LS2
                            0x6F -> { gl = 3; i++ } // LS3
                            0x7C -> { gr = 3; i++ } // LS3R
                            0x7D -> { gr = 2; i++ } // LS2R
                            0x7E -> { gr = 1; i++ } // LS1R
                            0x24 -> {
                                i++
                                if (i < end) {
                                    val nxt = bytes[i].toInt() and 0xFF
                                    if (nxt in 0x28..0x2B && i + 1 < end) {
                                        val fin = bytes[i + 1].toInt() and 0xFF
                                        val target = mapGSet(fin, twoByte = true)
                                        when (nxt) {
                                            0x28 -> g0 = target
                                            0x29 -> g1 = target
                                            0x2A -> g2 = target
                                            0x2B -> g3 = target
                                        }
                                        i += 2
                                    } else {
                                        g0 = mapGSet(nxt, twoByte = true)
                                        i++
                                    }
                                }
                            }
                            in 0x28..0x2B -> {
                                if (i + 1 < end) {
                                    val fin = bytes[i + 1].toInt() and 0xFF
                                    val target = mapGSet(fin, twoByte = false)
                                    when (esc1) {
                                        0x28 -> g0 = target
                                        0x29 -> g1 = target
                                        0x2A -> g2 = target
                                        0x2B -> g3 = target
                                    }
                                    i += 2
                                } else i++
                            }
                            else -> i++
                        }
                    }
                    b in 0x80..0x87 -> {
                        color = when (b) {
                            0x80 -> Color.BLACK
                            0x81 -> Color.RED
                            0x82 -> Color.GREEN
                            0x83 -> Color.YELLOW
                            0x84 -> Color.BLUE
                            0x85 -> Color.MAGENTA
                            0x86 -> Color.CYAN
                            else -> Color.WHITE
                        }
                        i++
                    }
                    b == 0x9B -> {
                        // CSI sequence: skip up to final byte (0x40..0x7E)
                        i++
                        while (i < end) {
                            val c = bytes[i].toInt() and 0xFF
                            i++
                            if (c in 0x40..0x7E) break
                        }
                    }
                    b in 0x00..0x1F || b in 0x88..0x9F -> {
                        if (b == 0x9D && i + 2 < end) {
                            // TIME control: parameter length or 2 bytes
                            i += 3
                        } else {
                            i++
                        }
                    }
                    b in 0x21..0x7E || b in 0xA1..0xFE -> {
                        val isGr = b >= 0xA1
                        val activeG = if (ssShift >= 0) {
                            val slot = ssShift
                            ssShift = -1
                            slot
                        } else if (isGr) gr else gl
                        val gSet = when (activeG) {
                            0 -> g0
                            1 -> g1
                            2 -> g2
                            else -> g3
                        }
                        val b7 = b and 0x7F
                        when (gSet) {
                            AribGSet.ALPHANUMERIC -> {
                                out.append(b7.toChar())
                                i++
                            }
                            AribGSet.HIRAGANA -> {
                                out.append(decodeHiragana(b7))
                                i++
                            }
                            AribGSet.KATAKANA -> {
                                out.append(decodeKatakana(b7))
                                i++
                            }
                            AribGSet.KANJI -> {
                                if (i + 1 < end) {
                                    val c2 = bytes[i + 1].toInt() and 0x7F
                                    out.append(decodeJisX0208Pair(b7, c2))
                                    i += 2
                                } else {
                                    i++
                                }
                            }
                        }
                    }
                    else -> i++
                }
            }
            return StatementResult(out.toString(), clearScreen, color)
        }

        private fun mapGSet(finalByte: Int, twoByte: Boolean): AribGSet = when (finalByte) {
            0x4A -> AribGSet.ALPHANUMERIC
            0x30 -> AribGSet.HIRAGANA
            0x31 -> AribGSet.KATAKANA
            0x42, 0x39 -> AribGSet.KANJI
            else -> if (twoByte) AribGSet.KANJI else AribGSet.ALPHANUMERIC
        }

        private fun decodeHiragana(code: Int): Char {
            return when (code) {
                in 0x21..0x73 -> (0x3041 + (code - 0x21)).toChar()
                0x74 -> '\u309D'
                0x75 -> '\u309E'
                else -> ' '
            }
        }

        private fun decodeKatakana(code: Int): Char {
            return when (code) {
                in 0x21..0x76 -> (0x30A1 + (code - 0x21)).toChar()
                0x77 -> '\u30FD'
                0x78 -> '\u30FE'
                else -> ' '
            }
        }

        private fun decodeJisX0208Pair(b1: Int, b2: Int): String {
            if (b1 !in 0x21..0x7E || b2 !in 0x21..0x7E) return ""
            // Wrap inside ISO-2022-JP ESC $ B <b1> <b2> so standard JVM charset maps JIS X 0208 Kanji cleanly
            val seq = byteArrayOf(0x1B, 0x24, 0x42, b1.toByte(), b2.toByte(), 0x1B, 0x28, 0x42)
            return runCatching {
                String(seq, Charset.forName("ISO-2022-JP")).replace("\uFFFD", "")
            }.getOrDefault("")
        }

        private fun decodeTextFallback(bytes: ByteArray): AribDecodedCue {
            val text = bytes.toString(Charsets.UTF_8)
                .replace(Regex("[\u0000-\u0008\u000B\u000E-\u001F\u007F-\u009F]"), "")
                .trim()
            return if (text.any { it.isLetterOrDigit() }) {
                AribDecodedCue(lines = text.lines().filter { it.isNotBlank() })
            } else {
                AribDecodedCue()
            }
        }
    }
}

/**
 * Wrapper TTML parser untuk **TTML**, **IMSC 1.1**, **EBU-TT-D**, dan **ARIB STD-B27 (ARIB-TTML)**:
 * Menormalkan namespace / atribut ARIB & EBU-TT-D sebelum memanggil Media3 `TtmlParser`.
 */
@OptIn(UnstableApi::class)
class AribB27TtmlParser : SubtitleParser {
    private val delegate = TtmlParser()

    override fun getCueReplacementBehavior(): Int = delegate.cueReplacementBehavior

    override fun reset() {
        delegate.reset()
    }

    override fun parse(
        data: ByteArray,
        offset: Int,
        length: Int,
        outputOptions: SubtitleParser.OutputOptions,
        output: Consumer<CuesWithTiming>
    ) {
        if (length <= 0 || offset < 0 || offset + length > data.size) return
        val normalized = normalizeTtmlBytes(data, offset, length)
        runCatching {
            delegate.parse(normalized, 0, normalized.size, outputOptions, output)
        }.onFailure {
            // Fallback: extract plain text inside <p> tags if an external broadcaster sends non-strict TTML fragment
            val raw = String(normalized, Charsets.UTF_8)
            val fallbackLines = Regex("""<p\b[^>]*>(.*?)</p>""", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
                .findAll(raw)
                .map { m ->
                    m.groupValues[1]
                        .replace(Regex("""<br\s*/?>""", RegexOption.IGNORE_CASE), "\n")
                        .replace(Regex("""<[^>]+>"""), "")
                        .trim()
                }
                .filter { it.isNotEmpty() }
                .toList()
            if (fallbackLines.isNotEmpty()) {
                val startUs = outputOptions.startTimeUs.takeIf { it != C.TIME_UNSET } ?: 0L
                output.accept(
                    CuesWithTiming(
                        listOf(Cue.Builder().setText(fallbackLines.joinToString("\n")).build()),
                        startUs,
                        4_000_000L
                    )
                )
            }
        }
    }

    companion object {
        fun normalizeTtmlBytes(data: ByteArray, offset: Int, length: Int): ByteArray {
            var raw = String(data, offset, length, Charsets.UTF_8)
                .removePrefix("\uFEFF")
                .trimStart()

            // Trim any stray prefix before <?xml or <tt
            val xmlIdx = raw.indexOf("<?xml")
            val ttIdx = raw.indexOf("<tt")
            val startIdx = when {
                xmlIdx >= 0 && ttIdx >= 0 -> minOf(xmlIdx, ttIdx)
                xmlIdx >= 0 -> xmlIdx
                ttIdx >= 0 -> ttIdx
                else -> 0
            }
            if (startIdx > 0) raw = raw.substring(startIdx)

            // Strip ARIB STD-B27 specific ruby/tcy/alt wrapper tags while keeping text intact
            raw = raw
                .replace(Regex("""</?arib:[^>]+>""", RegexOption.IGNORE_CASE), "")
                .replace(Regex("""\s+arib:[A-Za-z0-9_:-]+="[^"]*""""), "")
                .replace(Regex("""\s+ebutts:[A-Za-z0-9_:-]+="[^"]*""""), "")
                .replace(Regex("""\s+ittp:[A-Za-z0-9_:-]+="[^"]*""""), "")
                .replace(Regex("""\s+itts:[A-Za-z0-9_:-]+="[^"]*""""), "")

            // Wrap bare <body> or <p> fragment cleanly if a live segment omitted <tt>
            if (!raw.contains("<tt", ignoreCase = true) && raw.contains("<p", ignoreCase = true)) {
                raw = """<tt xmlns="http://www.w3.org/ns/ttml" xmlns:tts="http://www.w3.org/ns/ttml#styling"><body><div>$raw</div></body></tt>"""
            }
            return raw.toByteArray(Charsets.UTF_8)
        }
    }
}

@OptIn(UnstableApi::class)
class WePlayerSubtitleParserFactory : SubtitleParser.Factory {
    private val defaultFactory = DefaultSubtitleParserFactory()

    override fun supportsFormat(format: Format): Boolean {
        val mime = format.sampleMimeType.orEmpty().lowercase()
        return mime == WePlayerSubtitleMimeTypes.APPLICATION_ARIB_B24 ||
            WePlayerSubtitleMimeTypes.isTtmlVariant(mime) ||
            defaultFactory.supportsFormat(format)
    }

    override fun getCueReplacementBehavior(format: Format): Int {
        val mime = format.sampleMimeType.orEmpty().lowercase()
        return when {
            mime == WePlayerSubtitleMimeTypes.APPLICATION_ARIB_B24 ||
                WePlayerSubtitleMimeTypes.isTtmlVariant(mime) -> Format.CUE_REPLACEMENT_BEHAVIOR_REPLACE
            else -> defaultFactory.getCueReplacementBehavior(format)
        }
    }

    override fun create(format: Format): SubtitleParser {
        val mime = format.sampleMimeType.orEmpty().lowercase()
        return when {
            mime == WePlayerSubtitleMimeTypes.APPLICATION_ARIB_B24 -> AribB24SubtitleParser()
            WePlayerSubtitleMimeTypes.isTtmlVariant(mime) -> AribB27TtmlParser()
            else -> defaultFactory.create(format)
        }
    }
}

@OptIn(UnstableApi::class)
class WePlayerSubtitleDecoderFactory : SubtitleDecoderFactory {
    private val parserFactory = WePlayerSubtitleParserFactory()
    private val defaultDecoderFactory = SubtitleDecoderFactory.DEFAULT

    override fun supportsFormat(format: Format): Boolean {
        val mime = format.sampleMimeType.orEmpty().lowercase()
        return mime == WePlayerSubtitleMimeTypes.APPLICATION_ARIB_B24 ||
            WePlayerSubtitleMimeTypes.isTtmlVariant(mime) ||
            defaultDecoderFactory.supportsFormat(format)
    }

    override fun createDecoder(format: Format): SubtitleDecoder {
        val mime = format.sampleMimeType.orEmpty().lowercase()
        return when {
            mime == MimeTypes.APPLICATION_CEA608 ||
                mime == MimeTypes.APPLICATION_MP4CEA608 ||
                mime == MimeTypes.APPLICATION_CEA708 -> defaultDecoderFactory.createDecoder(format)
            mime == WePlayerSubtitleMimeTypes.APPLICATION_ARIB_B24 ||
                WePlayerSubtitleMimeTypes.isTtmlVariant(mime) -> {
                ParserDelegatingSubtitleDecoder("WePlayer-$mime", parserFactory.create(format))
            }
            else -> defaultDecoderFactory.createDecoder(format)
        }
    }
}

@OptIn(UnstableApi::class)
private class ParserDelegatingSubtitleDecoder(
    name: String,
    private val parser: SubtitleParser
) : SimpleSubtitleDecoder(name) {
    override fun decode(data: ByteArray, length: Int, reset: Boolean): Subtitle {
        if (reset) parser.reset()
        return parser.parseToLegacySubtitle(data, 0, length)
    }
}

/**
 * ElementaryStreamReader untuk PES ARIB STD-B24 di dalam MPEG-TS (stream_type 0x06,
 * descriptor 0xFD data_component_id 0x0008/0x0007 atau component_tag 0x30..0x37 / 0x87).
 */
@OptIn(UnstableApi::class)
class AribB24ElementaryStreamReader(
    private val language: String?
) : ElementaryStreamReader {

    private var trackOutput: TrackOutput? = null
    private var writingSample = false
    private var sampleTimeUs: Long = C.TIME_UNSET
    private var sampleBytesWritten = 0

    override fun seek() {
        writingSample = false
        sampleBytesWritten = 0
    }

    override fun createTracks(
        extractorOutput: ExtractorOutput,
        idGenerator: TsPayloadReader.TrackIdGenerator
    ) {
        idGenerator.generateNewId()
        val output = extractorOutput.track(idGenerator.trackId, C.TRACK_TYPE_TEXT)
        val fmt = Format.Builder()
            .setId(idGenerator.formatId)
            .setSampleMimeType(WePlayerSubtitleMimeTypes.APPLICATION_ARIB_B24)
            .setContainerMimeType(MimeTypes.VIDEO_MP2T)
            .setLanguage(language?.takeIf { it.isNotBlank() } ?: "ja")
            .setLabel("ARIB STD-B24")
            .build()
        output.format(fmt)
        trackOutput = output
    }

    override fun packetStarted(pesTimeUs: Long, flags: Int) {
        if ((flags and TsPayloadReader.FLAG_DATA_ALIGNMENT_INDICATOR) == 0 && !writingSample) {
            // Still accept PES packets on PUSI even if DAI flag is omitted by broadcaster
        }
        writingSample = true
        sampleTimeUs = if (pesTimeUs != C.TIME_UNSET) pesTimeUs else 0L
        sampleBytesWritten = 0
    }

    override fun consume(data: ParsableByteArray) {
        val output = trackOutput ?: return
        if (!writingSample) return
        val bytesToWrite = data.bytesLeft()
        if (bytesToWrite <= 0) return
        output.sampleData(data, bytesToWrite)
        sampleBytesWritten += bytesToWrite
    }

    override fun packetFinished() {
        val output = trackOutput ?: return
        if (writingSample && sampleBytesWritten > 0) {
            val pts = if (sampleTimeUs != C.TIME_UNSET) sampleTimeUs else 0L
            output.sampleMetadata(pts, C.BUFFER_FLAG_KEY_FRAME, sampleBytesWritten, 0, null)
        }
        writingSample = false
        sampleBytesWritten = 0
    }
}

/**
 * Custom TsPayloadReader.Factory yang membungkus DefaultTsPayloadReaderFactory agar:
 * - Mempertahankan H.264/HEVC/MPEG-2 + CEA-608/708 SeiReader + DVB Subtitle (0x59) bawaan Media3
 * - Juga mengenali DVB Subtitle (`subtitling_descriptor` 0x59) yang dimux sebagai `stream_type 0x06`
 * - Mengenali ARIB STD-B24 (`0xFD` / `0x52`) yang dimux sebagai `stream_type 0x06`
 */
@OptIn(UnstableApi::class)
class WePlayerTsPayloadReaderFactory(
    flags: Int,
    closedCaptionFormats: List<Format> = emptyList()
) : TsPayloadReader.Factory {

    private val delegate = DefaultTsPayloadReaderFactory(flags, closedCaptionFormats)

    override fun createInitialPayloadReaders(): SparseArray<TsPayloadReader> {
        return delegate.createInitialPayloadReaders()
    }

    override fun createPayloadReader(
        streamType: Int,
        esInfo: TsPayloadReader.EsInfo
    ): TsPayloadReader? {
        delegate.createPayloadReader(streamType, esInfo)?.let { return it }

        if (streamType == 0x06) {
            val dvbInfos = parseDvbSubtitleDescriptors(esInfo.descriptorBytes)
            if (dvbInfos.isNotEmpty()) {
                return PesReader(DvbSubtitleReader(dvbInfos, MimeTypes.VIDEO_MP2T))
            }
            if (isAribB24Descriptor(esInfo.descriptorBytes)) {
                return PesReader(AribB24ElementaryStreamReader(esInfo.language))
            }
        }
        return null
    }

    companion object {
        fun parseDvbSubtitleDescriptors(desc: ByteArray?): List<TsPayloadReader.DvbSubtitleInfo> {
            if (desc == null || desc.size < 2) return emptyList()
            val out = mutableListOf<TsPayloadReader.DvbSubtitleInfo>()
            var pos = 0
            while (pos + 2 <= desc.size) {
                val tag = desc[pos].toInt() and 0xFF
                val len = desc[pos + 1].toInt() and 0xFF
                val bodyStart = pos + 2
                val bodyEnd = minOf(desc.size, bodyStart + len)
                if (tag == 0x59) {
                    var p = bodyStart
                    while (p + 8 <= bodyEnd) {
                        val lang = String(desc, p, 3, Charsets.ISO_8859_1)
                        val type = desc[p + 3].toInt() and 0xFF
                        val initData = desc.copyOfRange(p + 4, p + 8)
                        out.add(TsPayloadReader.DvbSubtitleInfo(lang, type, initData))
                        p += 8
                    }
                }
                pos = bodyEnd
            }
            return out
        }

        fun isAribB24Descriptor(desc: ByteArray?): Boolean {
            if (desc == null || desc.size < 2) return false
            var pos = 0
            while (pos + 2 <= desc.size) {
                val tag = desc[pos].toInt() and 0xFF
                val len = desc[pos + 1].toInt() and 0xFF
                val bodyStart = pos + 2
                val bodyEnd = minOf(desc.size, bodyStart + len)
                if (tag == 0xFD && bodyStart + 2 <= bodyEnd) {
                    val dataComponentId = ((desc[bodyStart].toInt() and 0xFF) shl 8) or (desc[bodyStart + 1].toInt() and 0xFF)
                    if (dataComponentId == 0x0008 || dataComponentId == 0x0007 || dataComponentId == 0x0012) {
                        return true
                    }
                } else if (tag == 0x52 && bodyStart + 1 <= bodyEnd) {
                    val componentTag = desc[bodyStart].toInt() and 0xFF
                    if (componentTag in 0x30..0x37 || componentTag == 0x87) {
                        return true
                    }
                }
                pos = bodyEnd
            }
            return false
        }
    }
}
