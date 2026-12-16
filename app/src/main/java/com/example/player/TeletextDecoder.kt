package com.example.player

import com.example.data.model.EpgProgram
import com.example.data.model.StreamTechInfo
import java.io.ByteArrayOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class TeletextColor(val argb: Long) {
    BLACK(0xFF000000L),
    RED(0xFFFF1E1EL),
    GREEN(0xFF00E639L),
    YELLOW(0xFFFFE600L),
    BLUE(0xFF1E6BFFL),
    MAGENTA(0xFFFF38FFL),
    CYAN(0xFF00F0F0L),
    WHITE(0xFFFFFFFFL)
}

data class TeletextSpan(
    val text: String,
    val fg: TeletextColor = TeletextColor.WHITE,
    val bg: TeletextColor = TeletextColor.BLACK,
    val concealed: Boolean = false,
    val flash: Boolean = false,
    val linkPage: Int? = null
)

data class TeletextRow(
    val rowNumber: Int,
    val spans: List<TeletextSpan>,
    val isDoubleHeight: Boolean = false
) {
    val plainText: String
        get() = spans.joinToString("") { it.text }.take(40).padEnd(40)
}

data class TeletextFastTextLink(
    val label: String,
    val pageNumber: Int,
    val color: TeletextColor
)

data class TeletextPage(
    val pageNumber: Int,
    val subPage: Int = 1,
    val totalSubPages: Int = 1,
    val stationHeader: String = "WEPLAYER TTX",
    val rows: List<TeletextRow>,
    val fastTextLinks: List<TeletextFastTextLink> = defaultFastTextLinks(),
    val isLiveEbuData: Boolean = false,
    val isSubtitlePage: Boolean = false,
    val updatedAtMs: Long = System.currentTimeMillis()
)

data class TeletextSessionState(
    val isOpen: Boolean = false,
    val currentPage: Int = 100,
    val digitBuffer: String = "",
    val isHold: Boolean = false,
    val isMixMode: Boolean = false,
    val isReveal: Boolean = false,
    val hasLiveEbuSignal: Boolean = false,
    val hasLiveCuesSignal: Boolean = false,
    val signalStatusText: String = "Siap • Menunggu data VBI/DVB/Teks",
    val livePages: Map<Int, TeletextPage> = emptyMap(),
    val liveCueLines: List<String> = emptyList()
)

fun defaultFastTextLinks(): List<TeletextFastTextLink> = listOf(
    TeletextFastTextLink("Indeks", 100, TeletextColor.RED),
    TeletextFastTextLink("Acara", 200, TeletextColor.GREEN),
    TeletextFastTextLink("Teknis", 300, TeletextColor.YELLOW),
    TeletextFastTextLink("Subtitel", 888, TeletextColor.BLUE)
)

/**
 * Pure-Kotlin ETS 300 706 (EBU Teletext) + EN 300 472 (DVB PES over MPEG-TS) decoder.
 * Decodes real MPEG-TS PID private_stream_1 (0xBD, data_identifier 0x10..0x1F) Teletext data units
 * into 40-column colored TeletextRow pages, as well as generating authentic 40x22 magazine pages
 * for live captions (P888/P777), channel EPG schedule (P200), stream info (P300), and Index (P100).
 */
class EbuTeletextParser {

    private class MagazineBuffer {
        var currentPageNumber: Int = -1
        var currentSubPage: Int = 1
        var isSubtitle: Boolean = false
        var headerTitle: String = "TELETEXT"
        val rows = arrayOfNulls<TeletextRow>(24)
        var fastLinks: List<TeletextFastTextLink>? = null
    }

    private val magazines = Array(9) { MagazineBuffer() }
    private val pesBuffers = HashMap<Int, ByteArrayOutputStream>()
    private val tsRemainder = ByteArrayOutputStream()
    private val decodedPages = LinkedHashMap<Int, TeletextPage>()

    var detectedTeletextUnits: Int = 0
        private set

    fun feedTsBytes(chunk: ByteArray): Map<Int, TeletextPage> {
        if (chunk.isEmpty()) return decodedPages.toMap()

        val combined = if (tsRemainder.size() > 0) {
            val prev = tsRemainder.toByteArray()
            tsRemainder.reset()
            prev + chunk
        } else {
            chunk
        }

        var idx = findTsSyncOffset(combined)
        if (idx < 0) return decodedPages.toMap()

        while (idx + 188 <= combined.size) {
            if (combined[idx].toInt() and 0xFF != 0x47) {
                idx++
                val nextSync = findTsSyncOffset(combined, idx)
                if (nextSync < 0) break
                idx = nextSync
                continue
            }
            processTsPacket(combined, idx)
            idx += 188
        }

        if (idx < combined.size) {
            tsRemainder.write(combined, idx, combined.size - idx)
        }
        return decodedPages.toMap()
    }

    fun getPagesSnapshot(): Map<Int, TeletextPage> = decodedPages.toMap()

    private fun findTsSyncOffset(data: ByteArray, start: Int = 0): Int {
        for (i in start until data.size) {
            if (data[i].toInt() and 0xFF == 0x47) {
                if (i + 188 < data.size) {
                    if (data[i + 188].toInt() and 0xFF == 0x47) return i
                } else {
                    return i
                }
            }
        }
        return -1
    }

    private fun processTsPacket(packet: ByteArray, offset: Int) {
        val tei = (packet[offset + 1].toInt() and 0x80) != 0
        if (tei) return

        val pusi = (packet[offset + 1].toInt() and 0x40) != 0
        val pid = ((packet[offset + 1].toInt() and 0x1F) shl 8) or (packet[offset + 2].toInt() and 0xFF)
        if (pid == 0x1FFF || pid == 0x0000) return

        val afc = (packet[offset + 3].toInt() and 0x30) ushr 4
        if (afc == 0 || afc == 2) return

        var payloadOffset = offset + 4
        if (afc == 3) {
            val adaptLen = packet[payloadOffset].toInt() and 0xFF
            payloadOffset += 1 + adaptLen
        }
        val payloadEnd = offset + 188
        if (payloadOffset >= payloadEnd) return

        if (pusi) {
            pesBuffers[pid]?.let { existing ->
                if (existing.size() > 0) {
                    parsePesPacket(existing.toByteArray())
                }
                existing.reset()
            }
            if (payloadOffset + 4 <= payloadEnd &&
                (packet[payloadOffset].toInt() and 0xFF) == 0x00 &&
                (packet[payloadOffset + 1].toInt() and 0xFF) == 0x00 &&
                (packet[payloadOffset + 2].toInt() and 0xFF) == 0x01 &&
                (packet[payloadOffset + 3].toInt() and 0xFF) == 0xBD
            ) {
                val buf = pesBuffers.getOrPut(pid) { ByteArrayOutputStream(2048) }
                buf.write(packet, payloadOffset, payloadEnd - payloadOffset)
            }
        } else {
            val buf = pesBuffers[pid] ?: return
            if (buf.size() < 65_536) {
                buf.write(packet, payloadOffset, payloadEnd - payloadOffset)
            }
        }
    }

    fun parsePesPacket(pes: ByteArray) {
        if (pes.size < 12) return
        if ((pes[0].toInt() and 0xFF) != 0x00 ||
            (pes[1].toInt() and 0xFF) != 0x00 ||
            (pes[2].toInt() and 0xFF) != 0x01 ||
            (pes[3].toInt() and 0xFF) != 0xBD
        ) return

        val pesHeaderLen = pes[8].toInt() and 0xFF
        var pos = 9 + pesHeaderLen
        if (pos >= pes.size) return

        val dataIdentifier = pes[pos].toInt() and 0xFF
        if (dataIdentifier !in 0x10..0x1F) return
        pos++

        while (pos + 2 <= pes.size) {
            val unitId = pes[pos].toInt() and 0xFF
            val unitLen = pes[pos + 1].toInt() and 0xFF
            pos += 2
            if (pos + unitLen > pes.size) break
            if ((unitId == 0x02 || unitId == 0x03) && unitLen >= 44) {
                parseDataUnit(pes, pos, isSubtitleUnit = (unitId == 0x03))
            }
            pos += unitLen
        }
    }

    private fun parseDataUnit(buf: ByteArray, offset: Int, isSubtitleUnit: Boolean) {
        val framingCode = buf[offset + 1].toInt() and 0xFF
        val reverseBits = when (framingCode) {
            0xE4 -> true
            0x27 -> false
            else -> return
        }

        val pkt = IntArray(42)
        for (i in 0 until 42) {
            val raw = buf[offset + 2 + i].toInt() and 0xFF
            pkt[i] = if (reverseBits) BIT_REVERSE[raw] else raw
        }

        val mAndY0 = decodeHamming84(pkt[0])
        val y1To4 = decodeHamming84(pkt[1])
        if (mAndY0 < 0 || y1To4 < 0) return

        val rawMag = mAndY0 and 0x07
        val magazine = if (rawMag == 0) 8 else rawMag
        val packetY = (y1To4 shl 1) or ((mAndY0 ushr 3) and 0x01)
        val magBuf = magazines[magazine]

        if (packetY == 0) {
            // Commit previous completed page in this magazine before starting new header
            flushMagazinePage(magBuf)

            val pageUnits = decodeHamming84(pkt[2])
            val pageTens = decodeHamming84(pkt[3])
            if (pageUnits < 0 || pageTens < 0) return
            if (pageUnits > 9 || pageTens > 9) {
                // Time-filling header (xFF): ignore page body reset
                magBuf.currentPageNumber = -1
                return
            }

            val pageNumber = magazine * 100 + pageTens * 10 + pageUnits
            val s1 = decodeHamming84(pkt[4]).coerceAtLeast(0)
            val s2 = decodeHamming84(pkt[5]).coerceAtLeast(0)
            val s3 = decodeHamming84(pkt[6]).coerceAtLeast(0)
            val s4 = decodeHamming84(pkt[7]).coerceAtLeast(0)

            val subCode = ((s2 and 0x07) * 10 + s1).coerceAtLeast(1)
            val erasePage = (s2 and 0x08) != 0
            val c6Subtitle = (s3 and 0x08) != 0

            val headerChars = StringBuilder(32)
            for (c in 10 until 42) {
                headerChars.append(decodeOddParityChar(pkt[c]))
            }

            if (erasePage || magBuf.currentPageNumber != pageNumber) {
                for (r in 0..23) magBuf.rows[r] = null
                magBuf.fastLinks = null
            }
            magBuf.currentPageNumber = pageNumber
            magBuf.currentSubPage = subCode
            magBuf.isSubtitle = isSubtitleUnit || c6Subtitle
            magBuf.headerTitle = headerChars.toString().trim().ifBlank { "TELETEXT P$pageNumber" }
            detectedTeletextUnits++
        } else if (packetY in 1..23) {
            if (magBuf.currentPageNumber !in 100..899) return
            val rowData = IntArray(40)
            for (i in 0 until 40) rowData[i] = pkt[2 + i]
            magBuf.rows[packetY] = decodeTeletextRow(packetY, rowData)
            detectedTeletextUnits++
            flushMagazinePage(magBuf)
        } else if (packetY == 27) {
            if (magBuf.currentPageNumber !in 100..899) return
            val designation = decodeHamming84(pkt[2])
            if (designation == 0) {
                val links = mutableListOf<TeletextFastTextLink>()
                val colors = listOf(TeletextColor.RED, TeletextColor.GREEN, TeletextColor.YELLOW, TeletextColor.BLUE)
                val labels = listOf("Merah", "Hijau", "Kuning", "Biru")
                for (linkIdx in 0 until 4) {
                    val base = 3 + linkIdx * 6
                    if (base + 5 >= pkt.size) break
                    val pu = decodeHamming84(pkt[base])
                    val pt = decodeHamming84(pkt[base + 1])
                    val s2 = decodeHamming84(pkt[base + 3])
                    val s4 = decodeHamming84(pkt[base + 5])
                    if (pu in 0..9 && pt in 0..9 && s2 >= 0 && s4 >= 0) {
                        val relMag = ((s2 ushr 3) and 0x01) or (((s4 ushr 2) and 0x03) shl 1)
                        val linkMag = ((magazine xor relMag) and 0x07).let { if (it == 0) 8 else it }
                        val targetPage = linkMag * 100 + pt * 10 + pu
                        links.add(TeletextFastTextLink("P$targetPage", targetPage, colors[linkIdx]))
                    } else {
                        links.add(TeletextFastTextLink(labels[linkIdx], 100, colors[linkIdx]))
                    }
                }
                if (links.size == 4) {
                    magBuf.fastLinks = links
                    flushMagazinePage(magBuf)
                }
            }
        }
    }

    private fun flushMagazinePage(magBuf: MagazineBuffer) {
        val pageNum = magBuf.currentPageNumber
        if (pageNum !in 100..899) return
        val hasAnyRow = (1..22).any { magBuf.rows[it] != null }
        if (!hasAnyRow) return

        val bodyRows = (1..22).map { rowIdx ->
            magBuf.rows[rowIdx] ?: TeletextRow(
                rowNumber = rowIdx,
                spans = listOf(TeletextSpan(" ".repeat(40)))
            )
        }
        decodedPages[pageNum] = TeletextPage(
            pageNumber = pageNum,
            subPage = magBuf.currentSubPage,
            totalSubPages = 1,
            stationHeader = magBuf.headerTitle.take(20),
            rows = bodyRows,
            fastTextLinks = magBuf.fastLinks ?: defaultFastTextLinks(),
            isLiveEbuData = true,
            isSubtitlePage = magBuf.isSubtitle,
            updatedAtMs = System.currentTimeMillis()
        )
    }

    companion object {
        private val BIT_REVERSE = IntArray(256) { v ->
            var r = 0
            var x = v
            for (bit in 0 until 8) {
                r = (r shl 1) or (x and 1)
                x = x ushr 1
            }
            r
        }

        private val HAMMING_84_DECODE = IntArray(256) { b -> decodeHamming84Uncached(b) }

        private fun extractNibble(b: Int): Int {
            return ((b ushr 1) and 0x01) or
                ((b ushr 2) and 0x02) or
                ((b ushr 3) and 0x04) or
                ((b ushr 4) and 0x08)
        }

        private fun checkParity(b: Int): Boolean {
            val a = (b and 1) xor ((b ushr 1) and 1) xor ((b ushr 5) and 1) xor ((b ushr 7) and 1)
            val bb = ((b ushr 1) and 1) xor ((b ushr 2) and 1) xor ((b ushr 3) and 1) xor ((b ushr 7) and 1)
            val c = ((b ushr 1) and 1) xor ((b ushr 3) and 1) xor ((b ushr 4) and 1) xor ((b ushr 5) and 1)
            val d = Integer.bitCount(b and 0xFF) and 1
            return a == 1 && bb == 1 && c == 1 && d == 1
        }

        private fun decodeHamming84Uncached(raw: Int): Int {
            val b = raw and 0xFF
            if (checkParity(b)) return extractNibble(b)
            // Single-bit error correction
            val d = Integer.bitCount(b) and 1
            if (d == 0) {
                for (bit in 0 until 8) {
                    val flipped = b xor (1 shl bit)
                    if (checkParity(flipped)) return extractNibble(flipped)
                }
            }
            return -1
        }

        fun decodeHamming84(byteVal: Int): Int = HAMMING_84_DECODE[byteVal and 0xFF]

        fun encodeHamming84(nibble: Int): Int {
            val d = nibble and 0x0F
            for (cand in 0 until 256) {
                if (checkParity(cand) && extractNibble(cand) == d) return cand
            }
            return 0x15
        }

        fun encodeOddParityChar(ch: Char): Int {
            val code = ch.code and 0x7F
            val parityBit = if ((Integer.bitCount(code) and 1) == 0) 0x80 else 0x00
            return code or parityBit
        }

        fun bitReverseByte(v: Int): Int = BIT_REVERSE[v and 0xFF]

        fun decodeOddParityChar(rawByte: Int): Char {
            val code = rawByte and 0x7F
            return when {
                code == 0x7F -> '█'
                code < 0x20 -> ' '
                else -> code.toChar()
            }
        }

        fun decodeTeletextRow(rowNumber: Int, raw40: IntArray): TeletextRow {
            var fg = TeletextColor.WHITE
            var bg = TeletextColor.BLACK
            var mosaic = false
            var conceal = false
            var flash = false
            var doubleHeight = false

            val spans = mutableListOf<TeletextSpan>()
            val run = StringBuilder()

            fun flushRun() {
                if (run.isNotEmpty()) {
                    spans.add(
                        TeletextSpan(
                            text = run.toString(),
                            fg = fg,
                            bg = bg,
                            concealed = conceal,
                            flash = flash
                        )
                    )
                    run.clear()
                }
            }

            for (i in 0 until minOf(40, raw40.size)) {
                val c = raw40[i] and 0x7F
                if (c < 0x20) {
                    // Spacing control attribute occupies 1 character space on screen
                    flushRun()
                    when (c) {
                        in 0x00..0x07 -> {
                            mosaic = false
                            conceal = false
                            fg = TeletextColor.entries[c]
                        }
                        0x08 -> flash = true
                        0x09 -> flash = false
                        0x0C -> doubleHeight = false
                        0x0D -> doubleHeight = true
                        in 0x10..0x17 -> {
                            mosaic = true
                            conceal = false
                            fg = TeletextColor.entries[c - 0x10]
                        }
                        0x18 -> conceal = true
                        0x1C -> bg = TeletextColor.BLACK
                        0x1D -> bg = fg
                    }
                    run.append(' ')
                } else {
                    val outChar = if (mosaic && (c in 0x20..0x3F || c in 0x60..0x7F)) {
                        mosaicChar(c)
                    } else if (c == 0x7F) {
                        '█'
                    } else {
                        c.toChar()
                    }
                    run.append(outChar)
                }
            }
            flushRun()

            // Attach clickable page links for 3-digit numbers inside decoded rows
            val enriched = enrichClickablePageLinks(spans)
            return TeletextRow(
                rowNumber = rowNumber,
                spans = enriched,
                isDoubleHeight = doubleHeight
            )
        }

        private fun mosaicChar(c: Int): Char = when {
            c == 0x20 || c == 0x60 -> ' '
            c == 0x7F -> '█'
            (c and 0x0F) == 0x0F -> '▀'
            (c and 0x30) != 0 -> '▄'
            else -> '▪'
        }

        fun enrichClickablePageLinks(spans: List<TeletextSpan>): List<TeletextSpan> {
            val regex = Regex("\\b([1-8][0-9]{2})\\b")
            val out = mutableListOf<TeletextSpan>()
            for (span in spans) {
                if (span.linkPage != null || !regex.containsMatchIn(span.text)) {
                    out.add(span)
                    continue
                }
                var cursor = 0
                for (match in regex.findAll(span.text)) {
                    if (match.range.first > cursor) {
                        out.add(span.copy(text = span.text.substring(cursor, match.range.first)))
                    }
                    val pageNum = match.groupValues[1].toIntOrNull()
                    out.add(span.copy(text = match.value, linkPage = pageNum))
                    cursor = match.range.last + 1
                }
                if (cursor < span.text.length) {
                    out.add(span.copy(text = span.text.substring(cursor)))
                }
            }
            return out
        }
    }
}

object TeletextMagazineRenderer {

    fun buildPageForDisplay(
        pageNumber: Int,
        state: TeletextSessionState,
        channelName: String,
        techInfo: StreamTechInfo,
        currentProgram: EpgProgram?,
        upcomingPrograms: List<EpgProgram>
    ): TeletextPage {
        state.livePages[pageNumber]?.let { live ->
            return live
        }

        return when (pageNumber) {
            100 -> buildIndexPage(channelName, state, currentProgram)
            200 -> buildEpgPage(channelName, currentProgram, upcomingPrograms)
            300 -> buildTechInfoPage(channelName, techInfo, state)
            777, 888 -> buildSubtitlePage(pageNumber, channelName, state)
            else -> buildMissingOrScanningPage(pageNumber, channelName, state)
        }
    }

    private fun padRow(text: String): String = text.take(40).padEnd(40)

    private fun row(
        num: Int,
        spans: List<TeletextSpan>,
        doubleHeight: Boolean = false
    ): TeletextRow {
        val total = spans.sumOf { it.text.length }
        val padded = if (total < 40) {
            spans + TeletextSpan(" ".repeat(40 - total), fg = TeletextColor.WHITE, bg = spans.lastOrNull()?.bg ?: TeletextColor.BLACK)
        } else {
            spans
        }
        return TeletextRow(num, padded, isDoubleHeight = doubleHeight)
    }

    private fun simpleRow(
        num: Int,
        text: String,
        fg: TeletextColor = TeletextColor.WHITE,
        bg: TeletextColor = TeletextColor.BLACK,
        doubleHeight: Boolean = false,
        linkPage: Int? = null
    ): TeletextRow = TeletextRow(
        rowNumber = num,
        spans = listOf(TeletextSpan(padRow(text), fg = fg, bg = bg, linkPage = linkPage)),
        isDoubleHeight = doubleHeight
    )

    private fun linkRow(num: Int, pageNum: Int, title: String, categoryColor: TeletextColor = TeletextColor.CYAN): TeletextRow {
        val code = pageNum.toString().padEnd(4)
        val body = title.take(33).padEnd(33)
        return row(
            num,
            listOf(
                TeletextSpan(" "),
                TeletextSpan(code, fg = TeletextColor.YELLOW, linkPage = pageNum),
                TeletextSpan("  "),
                TeletextSpan(body, fg = categoryColor, linkPage = pageNum)
            )
        )
    }

    private fun buildIndexPage(
        channelName: String,
        state: TeletextSessionState,
        currentProgram: EpgProgram?
    ): TeletextPage {
        val discoveredLive = state.livePages.keys.sorted().take(6)
        val rows = mutableListOf<TeletextRow>()
        rows.add(simpleRow(1, "▀▀▀▀▀▀▀▀▀▀▀▀▀▀▀▀▀▀▀▀▀▀▀▀▀▀▀▀▀▀▀▀▀▀▀▀▀▀▀▀", fg = TeletextColor.BLUE))
        rows.add(simpleRow(2, "   WEPLAYER TELETEXT  *  SIARAN TV      ", fg = TeletextColor.YELLOW, bg = TeletextColor.BLUE, doubleHeight = true))
        rows.add(simpleRow(3, "   ${channelName.take(35).padEnd(35)}  ", fg = TeletextColor.WHITE, bg = TeletextColor.BLUE))
        rows.add(simpleRow(4, "▄▄▄▄▄▄▄▄▄▄▄▄▄▄▄▄▄▄▄▄▄▄▄▄▄▄▄▄▄▄▄▄▄▄▄▄▄▄▄▄", fg = TeletextColor.BLUE))
        rows.add(simpleRow(5, " INDEKS UTAMA LAYANAN                   ", fg = TeletextColor.CYAN))
        rows.add(linkRow(6, 100, "Halaman Utama Indeks Teletext", TeletextColor.WHITE))
        rows.add(linkRow(7, 200, "Jadwal Acara Saluran (EPG)", TeletextColor.GREEN))
        rows.add(linkRow(8, 300, "Deskripsi Teknis & Bitrate Stream", TeletextColor.YELLOW))
        rows.add(linkRow(9, 777, "Teks Siaran / Subtitel Langsung", TeletextColor.CYAN))
        rows.add(linkRow(10, 888, "Subtitel Tunarungu (DVB/CEA/TTX)", TeletextColor.CYAN))
        rows.add(simpleRow(11, "────────────────────────────────────────", fg = TeletextColor.BLUE))

        if (discoveredLive.isNotEmpty()) {
            rows.add(simpleRow(12, " HALAMAN EBU TELETEXT TERDETEKSI:       ", fg = TeletextColor.YELLOW))
            discoveredLive.forEachIndexed { idx, pg ->
                val title = state.livePages[pg]?.stationHeader ?: "Halaman $pg"
                rows.add(linkRow(13 + idx, pg, title, TeletextColor.GREEN))
            }
        } else {
            val progTitle = currentProgram?.title ?: "Siaran Langsung Berjalan"
            rows.add(simpleRow(12, " TAYANG SAAT INI:                       ", fg = TeletextColor.YELLOW))
            rows.add(simpleRow(13, " ${progTitle.take(38)}", fg = TeletextColor.WHITE))
            rows.add(simpleRow(14, "                                        "))
            rows.add(simpleRow(15, " STATUS SINYAL TELETEXT:                ", fg = TeletextColor.CYAN))
            rows.add(simpleRow(16, " ${state.signalStatusText.take(38)}", fg = if (state.hasLiveCuesSignal || state.hasLiveEbuSignal) TeletextColor.GREEN else TeletextColor.WHITE))
            rows.add(simpleRow(17, "                                        "))
            rows.add(simpleRow(18, " Ketik nomor 100-899 atau klik halaman  ", fg = TeletextColor.WHITE))
        }

        while (rows.size < 20) {
            rows.add(simpleRow(rows.size + 1, ""))
        }
        rows.add(
            row(
                21,
                listOf(
                    TeletextSpan(" [QUIZ] Siaran DVB: "),
                    TeletextSpan("EBU ETS 300 706", fg = TeletextColor.YELLOW, bg = TeletextColor.BLACK, concealed = true),
                    TeletextSpan(" (REVEAL)")
                )
            )
        )
        rows.add(simpleRow(22, " 100 Indeks  200 Acara  300 Tech 888 Sub", fg = TeletextColor.YELLOW, bg = TeletextColor.RED))

        return TeletextPage(
            pageNumber = 100,
            stationHeader = channelName.take(18).ifBlank { "WEPLAYER TTX" },
            rows = rows.take(22),
            isLiveEbuData = state.hasLiveEbuSignal
        )
    }

    private fun buildEpgPage(
        channelName: String,
        currentProgram: EpgProgram?,
        upcomingPrograms: List<EpgProgram>
    ): TeletextPage {
        val fmt = SimpleDateFormat("HH:mm", Locale.getDefault())
        val rows = mutableListOf<TeletextRow>()
        rows.add(simpleRow(1, "  P200  JADWAL ACARA TELEVISI (EPG)     ", fg = TeletextColor.YELLOW, bg = TeletextColor.BLUE, doubleHeight = true))
        rows.add(simpleRow(2, "  Saluran: ${channelName.take(29)}", fg = TeletextColor.CYAN))
        rows.add(simpleRow(3, "────────────────────────────────────────", fg = TeletextColor.BLUE))

        if (currentProgram != null) {
            val t = "${fmt.format(Date(currentProgram.startTimeMs))}-${fmt.format(Date(currentProgram.endTimeMs))}"
            rows.add(simpleRow(4, " SEDANG TAYANG ($t)          ", fg = TeletextColor.BLACK, bg = TeletextColor.YELLOW))
            rows.add(simpleRow(5, " ${currentProgram.title.take(38)}", fg = TeletextColor.GREEN))
            if (currentProgram.description.isNotBlank()) {
                rows.add(simpleRow(6, " ${currentProgram.description.take(38)}", fg = TeletextColor.WHITE))
            }
        } else {
            rows.add(simpleRow(4, " Data EPG XMLTV belum tersedia untuk    ", fg = TeletextColor.YELLOW))
            rows.add(simpleRow(5, " saluran ini.                           ", fg = TeletextColor.YELLOW))
        }

        rows.add(simpleRow(rows.size + 1, "────────────────────────────────────────", fg = TeletextColor.BLUE))
        rows.add(simpleRow(rows.size + 1, " PROGRAM SELANJUTNYA:                   ", fg = TeletextColor.CYAN))

        val nextList = upcomingPrograms.filter { it.id != currentProgram?.id }.take(10)
        if (nextList.isEmpty()) {
            rows.add(simpleRow(rows.size + 1, " Tidak ada jadwal lanjutan di cache EPG ", fg = TeletextColor.WHITE))
        } else {
            nextList.forEach { prog ->
                if (rows.size < 21) {
                    val startStr = fmt.format(Date(prog.startTimeMs))
                    rows.add(
                        row(
                            rows.size + 1,
                            listOf(
                                TeletextSpan(" $startStr ", fg = TeletextColor.YELLOW),
                                TeletextSpan(prog.title.take(32), fg = TeletextColor.WHITE)
                            )
                        )
                    )
                }
            }
        }

        while (rows.size < 21) rows.add(simpleRow(rows.size + 1, ""))
        rows.add(simpleRow(22, " 100 Indeks  300 Teknis  888 Subtitel   ", fg = TeletextColor.YELLOW, bg = TeletextColor.BLUE))

        return TeletextPage(
            pageNumber = 200,
            stationHeader = channelName.take(18).ifBlank { "WEPLAYER TTX" },
            rows = rows.take(22)
        )
    }

    private fun buildTechInfoPage(
        channelName: String,
        tech: StreamTechInfo,
        state: TeletextSessionState
    ): TeletextPage {
        val rows = mutableListOf<TeletextRow>()
        rows.add(simpleRow(1, "  P300  STATUS TEKNIS SIARAN STREAMING  ", fg = TeletextColor.BLACK, bg = TeletextColor.CYAN, doubleHeight = true))
        rows.add(simpleRow(2, "────────────────────────────────────────", fg = TeletextColor.CYAN))
        rows.add(row(3, listOf(TeletextSpan(" Saluran  : ", fg = TeletextColor.YELLOW), TeletextSpan(channelName.take(27)))))
        rows.add(row(4, listOf(TeletextSpan(" Dekoder  : ", fg = TeletextColor.YELLOW), TeletextSpan(tech.activeDecoder.displayName.take(27)))))
        rows.add(row(5, listOf(TeletextSpan(" Protokol : ", fg = TeletextColor.YELLOW), TeletextSpan(tech.protocol.take(27)))))
        rows.add(row(6, listOf(TeletextSpan(" Resolusi : ", fg = TeletextColor.YELLOW), TeletextSpan("${tech.width}x${tech.height} (${tech.fpsBadge.ifBlank { "Auto" }} fps)".take(27)))))
        rows.add(row(7, listOf(TeletextSpan(" Bitrate V: ", fg = TeletextColor.YELLOW), TeletextSpan(tech.videoBitrateBadge, fg = TeletextColor.GREEN))))
        rows.add(row(8, listOf(TeletextSpan(" Bitrate A: ", fg = TeletextColor.YELLOW), TeletextSpan(tech.audioBitrateBadge, fg = TeletextColor.GREEN))))
        rows.add(row(9, listOf(TeletextSpan(" Video    : ", fg = TeletextColor.YELLOW), TeletextSpan(tech.videoCodec.take(27)))))
        rows.add(row(10, listOf(TeletextSpan(" Audio    : ", fg = TeletextColor.YELLOW), TeletextSpan("${tech.audioCodec} (${tech.audioChannelMode.shortLabel})".take(27)))))
        rows.add(row(11, listOf(TeletextSpan(" DRM      : ", fg = TeletextColor.YELLOW), TeletextSpan(tech.drmScheme.take(27)))))
        rows.add(row(12, listOf(TeletextSpan(" Teletext : ", fg = TeletextColor.YELLOW), TeletextSpan(state.signalStatusText.take(27), fg = TeletextColor.CYAN))))
        rows.add(row(13, listOf(TeletextSpan(" Subtitel : ", fg = TeletextColor.YELLOW), TeletextSpan(tech.subtitleStandards.joinToString(",").ifBlank { "DVB/CEA/TTML/TTX" }.take(27)))))
        rows.add(simpleRow(14, "────────────────────────────────────────", fg = TeletextColor.CYAN))
        rows.add(simpleRow(15, " Halaman ditemukan dari stream EBU:     ", fg = TeletextColor.YELLOW))
        val pagesStr = if (state.livePages.isEmpty()) "(Belum ada paket PES 0xBD EBU)" else state.livePages.keys.sorted().joinToString(" ")
        rows.add(simpleRow(16, " ${pagesStr.take(38)}", fg = TeletextColor.GREEN))
        while (rows.size < 21) rows.add(simpleRow(rows.size + 1, ""))
        rows.add(simpleRow(22, " 100 Indeks  200 Jadwal  888 Subtitel   ", fg = TeletextColor.YELLOW, bg = TeletextColor.BLUE))
        return TeletextPage(
            pageNumber = 300,
            stationHeader = channelName.take(18).ifBlank { "WEPLAYER TTX" },
            rows = rows.take(22)
        )
    }

    private fun buildSubtitlePage(
        pageNumber: Int,
        channelName: String,
        state: TeletextSessionState
    ): TeletextPage {
        val rows = mutableListOf<TeletextRow>()
        rows.add(simpleRow(1, "  P$pageNumber  SUBTITEL & TEKS SIARAN LANGSUNG  ", fg = TeletextColor.YELLOW, bg = TeletextColor.BLUE))
        rows.add(simpleRow(2, "  $channelName", fg = TeletextColor.CYAN))
        rows.add(simpleRow(3, ""))
        val lines = state.liveCueLines
        if (lines.isEmpty()) {
            rows.add(simpleRow(9, "   [ Menunggu aliran teks DVB / TTX ]   ", fg = TeletextColor.YELLOW, bg = TeletextColor.BLACK))
            rows.add(simpleRow(11, "  Mengaktifkan trek teks secara otomatis", fg = TeletextColor.WHITE))
            rows.add(simpleRow(12, "  bila siaran menyediakan subtitel/TTX. ", fg = TeletextColor.WHITE))
        } else {
            val wrapped = lines.flatMap { wrapTo40(it) }.takeLast(12)
            val startRow = (19 - wrapped.size).coerceAtLeast(5)
            while (rows.size + 1 < startRow) rows.add(simpleRow(rows.size + 1, ""))
            wrapped.forEach { textLine ->
                rows.add(
                    TeletextRow(
                        rowNumber = rows.size + 1,
                        spans = listOf(TeletextSpan(padRow(" $textLine"), fg = TeletextColor.WHITE, bg = TeletextColor.BLACK))
                    )
                )
            }
        }
        while (rows.size < 21) rows.add(simpleRow(rows.size + 1, ""))
        rows.add(simpleRow(22, " 100 Indeks  200 Jadwal  300 Teknis     ", fg = TeletextColor.YELLOW, bg = TeletextColor.BLUE))
        return TeletextPage(
            pageNumber = pageNumber,
            stationHeader = channelName.take(18).ifBlank { "WEPLAYER TTX" },
            rows = rows.take(22),
            isSubtitlePage = true,
            isLiveEbuData = state.hasLiveCuesSignal
        )
    }

    private fun buildMissingOrScanningPage(
        pageNumber: Int,
        channelName: String,
        state: TeletextSessionState
    ): TeletextPage {
        val available = state.livePages.keys.sorted()
        val rows = mutableListOf<TeletextRow>()
        rows.add(simpleRow(1, "  P$pageNumber  HALAMAN TELETEXT ($pageNumber)          ", fg = TeletextColor.YELLOW, bg = TeletextColor.BLUE, doubleHeight = true))
        rows.add(simpleRow(2, "────────────────────────────────────────", fg = TeletextColor.BLUE))
        rows.add(simpleRow(4, " Mencari halaman P$pageNumber di karusel DVB...", fg = TeletextColor.CYAN))
        rows.add(simpleRow(6, " Status: ${state.signalStatusText.take(30)}", fg = TeletextColor.WHITE))
        rows.add(simpleRow(8, " Halaman standar WePlayer yang selalu   ", fg = TeletextColor.WHITE))
        rows.add(simpleRow(9, " tersedia kapan saja:                   ", fg = TeletextColor.WHITE))
        rows.add(linkRow(11, 100, "Indeks Utama Teletext", TeletextColor.YELLOW))
        rows.add(linkRow(12, 200, "Jadwal Acara (EPG Saluran)", TeletextColor.GREEN))
        rows.add(linkRow(13, 300, "Deskripsi Teknis & Bitrate", TeletextColor.CYAN))
        rows.add(linkRow(14, 777, "Teks Siaran / Subtitel", TeletextColor.WHITE))
        rows.add(linkRow(15, 888, "Subtitel Tunarungu", TeletextColor.WHITE))
        if (available.isNotEmpty()) {
            rows.add(simpleRow(17, " Halaman DVB Live: ${available.joinToString(" ").take(20)}", fg = TeletextColor.GREEN))
        }
        while (rows.size < 21) rows.add(simpleRow(rows.size + 1, ""))
        rows.add(simpleRow(22, " Tekan P-/P+ atau angka 100-899         ", fg = TeletextColor.YELLOW, bg = TeletextColor.BLUE))
        return TeletextPage(
            pageNumber = pageNumber,
            stationHeader = channelName.take(18).ifBlank { "WEPLAYER TTX" },
            rows = rows.take(22)
        )
    }

    private fun wrapTo40(text: String): List<String> {
        val clean = text.replace("\n", " ").trim()
        if (clean.length <= 38) return listOf(clean)
        val lines = mutableListOf<String>()
        var remaining = clean
        while (remaining.isNotEmpty() && lines.size < 4) {
            if (remaining.length <= 38) {
                lines.add(remaining)
                break
            }
            var split = remaining.lastIndexOf(' ', 38)
            if (split <= 10) split = 38
            lines.add(remaining.substring(0, split).trim())
            remaining = remaining.substring(split).trim()
        }
        return lines
    }
}
