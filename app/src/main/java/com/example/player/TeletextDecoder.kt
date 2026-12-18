package com.example.player

import java.io.ByteArrayOutputStream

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
    val stationHeader: String = "TELETEXT",
    val rows: List<TeletextRow>,
    val fastTextLinks: List<TeletextFastTextLink> = emptyList(),
    val isLiveEbuData: Boolean = false,
    val isSubtitlePage: Boolean = false,
    val updatedAtMs: Long = System.currentTimeMillis()
)

data class TeletextSessionState(
    val isOpen: Boolean = false,
    val currentPage: Int = 100,
    val digitBuffer: String = "",
    val hasManualPageSelection: Boolean = false,
    val isHold: Boolean = false,
    val isMixMode: Boolean = false,
    val isReveal: Boolean = false,
    val hasLiveEbuSignal: Boolean = false,
    val hasLiveCuesSignal: Boolean = false,
    val signalStatusText: String = "Menunggu sinyal Teletext bawaan streaming...",
    val livePages: Map<Int, TeletextPage> = emptyMap(),
    val liveCueLines: List<String> = emptyList()
)

fun defaultFastTextLinks(): List<TeletextFastTextLink> = emptyList()

/**
 * Pure-Kotlin ETS 300 706 (EBU Teletext) + EN 300 472 (DVB PES over MPEG-TS) decoder.
 * Decodes real MPEG-TS PID private_stream_1 (0xBD, data_identifier 0x10..0x1F) Teletext data units
 * into 40-column colored TeletextRow pages strictly from the broadcast stream.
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

        if (tsRemainder.size() > 376) {
            tsRemainder.reset()
        }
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

        val leftover = (combined.size - idx).coerceIn(0, 187)
        if (leftover > 0 && idx >= 0 && idx + leftover <= combined.size) {
            tsRemainder.write(combined, idx, leftover)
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
                if (pesBuffers.size >= 16 && !pesBuffers.containsKey(pid)) {
                    pesBuffers.clear()
                }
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
            flushMagazinePage(magBuf)

            val pageUnits = decodeHamming84(pkt[2])
            val pageTens = decodeHamming84(pkt[3])
            if (pageUnits < 0 || pageTens < 0) return
            if (pageUnits > 9 || pageTens > 9) {
                magBuf.currentPageNumber = -1
                return
            }

            val pageNumber = magazine * 100 + pageTens * 10 + pageUnits
            val s1 = decodeHamming84(pkt[4]).coerceAtLeast(0)
            val s2 = decodeHamming84(pkt[5]).coerceAtLeast(0)
            val s3 = decodeHamming84(pkt[6]).coerceAtLeast(0)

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
        if (decodedPages.size > 64 && !decodedPages.containsKey(pageNum)) {
            val oldestKey = decodedPages.entries.minByOrNull { it.value.updatedAtMs }?.key
            if (oldestKey != null) decodedPages.remove(oldestKey)
        }
        decodedPages[pageNum] = TeletextPage(
            pageNumber = pageNum,
            subPage = magBuf.currentSubPage,
            totalSubPages = 1,
            stationHeader = magBuf.headerTitle.take(20),
            rows = bodyRows,
            fastTextLinks = magBuf.fastLinks.orEmpty(),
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

/**
 * Renders ONLY Teletext / subtitle-cue pages sourced directly from the broadcast stream.
 * Never synthesizes fake application-model Index, EPG, or Tech Info pages.
 */
object TeletextMagazineRenderer {

    fun buildPageForDisplay(
        pageNumber: Int,
        state: TeletextSessionState,
        channelName: String
    ): TeletextPage {
        state.livePages[pageNumber]?.let { live ->
            if (live.fastTextLinks.isNotEmpty() || state.livePages.size <= 1) {
                return live
            }
            return live.copy(fastTextLinks = buildLiveCarouselLinks(state.livePages))
        }

        if (state.hasLiveCuesSignal &&
            state.liveCueLines.isNotEmpty() &&
            (pageNumber == 888 || state.livePages.isEmpty())
        ) {
            return buildStreamCuePage(pageNumber, channelName, state)
        }

        if (state.livePages.isNotEmpty()) {
            return buildPageNotInCarouselPage(pageNumber, channelName, state)
        }

        return buildNoStreamTeletextPage(pageNumber, channelName, state)
    }

    private fun buildLiveCarouselLinks(livePages: Map<Int, TeletextPage>): List<TeletextFastTextLink> {
        val colors = listOf(TeletextColor.RED, TeletextColor.GREEN, TeletextColor.YELLOW, TeletextColor.BLUE)
        return livePages.keys.sorted().take(4).mapIndexed { idx, pg ->
            TeletextFastTextLink("P$pg", pg, colors[idx])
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

    private fun buildStreamCuePage(
        pageNumber: Int,
        channelName: String,
        state: TeletextSessionState
    ): TeletextPage {
        val rows = mutableListOf<TeletextRow>()
        rows.add(simpleRow(1, "  P$pageNumber  TEKS / SUBTITEL BAWAAN STREAM   ", fg = TeletextColor.YELLOW, bg = TeletextColor.BLUE))
        rows.add(simpleRow(2, "  ${channelName.take(36)}", fg = TeletextColor.CYAN))
        rows.add(simpleRow(3, ""))
        val wrapped = state.liveCueLines.flatMap { wrapTo40(it) }.takeLast(14)
        val startRow = (20 - wrapped.size).coerceAtLeast(5)
        while (rows.size + 1 < startRow) rows.add(simpleRow(rows.size + 1, ""))
        wrapped.forEach { textLine ->
            rows.add(
                TeletextRow(
                    rowNumber = rows.size + 1,
                    spans = listOf(TeletextSpan(padRow(" $textLine"), fg = TeletextColor.WHITE, bg = TeletextColor.BLACK))
                )
            )
        }
        while (rows.size < 22) rows.add(simpleRow(rows.size + 1, ""))
        return TeletextPage(
            pageNumber = pageNumber,
            stationHeader = channelName.take(18).ifBlank { "STREAM TTX" },
            rows = rows.take(22),
            fastTextLinks = buildLiveCarouselLinks(state.livePages),
            isSubtitlePage = true,
            isLiveEbuData = state.hasLiveEbuSignal || state.hasLiveCuesSignal
        )
    }

    private fun buildPageNotInCarouselPage(
        pageNumber: Int,
        channelName: String,
        state: TeletextSessionState
    ): TeletextPage {
        val available = state.livePages.keys.sorted()
        val rows = mutableListOf<TeletextRow>()
        rows.add(simpleRow(1, "  P$pageNumber  MENUNGGU HALAMAN DARI STREAM    ", fg = TeletextColor.YELLOW, bg = TeletextColor.BLUE, doubleHeight = true))
        rows.add(simpleRow(2, "────────────────────────────────────────", fg = TeletextColor.BLUE))
        rows.add(simpleRow(4, " Halaman P$pageNumber belum diterima di karusel ", fg = TeletextColor.CYAN))
        rows.add(simpleRow(5, " DVB Teletext siaran ini.               ", fg = TeletextColor.CYAN))
        rows.add(simpleRow(7, " HALAMAN BAWAAN STREAMING TERSEDIA:     ", fg = TeletextColor.YELLOW))
        available.take(10).forEachIndexed { idx, pg ->
            val hdr = state.livePages[pg]?.stationHeader?.ifBlank { "Halaman $pg" } ?: "Halaman $pg"
            rows.add(linkRow(9 + idx, pg, hdr, TeletextColor.GREEN))
        }
        while (rows.size < 22) rows.add(simpleRow(rows.size + 1, ""))
        return TeletextPage(
            pageNumber = pageNumber,
            stationHeader = channelName.take(18).ifBlank { "STREAM TTX" },
            rows = rows.take(22),
            fastTextLinks = buildLiveCarouselLinks(state.livePages),
            isLiveEbuData = true
        )
    }

    private fun buildNoStreamTeletextPage(
        pageNumber: Int,
        channelName: String,
        state: TeletextSessionState
    ): TeletextPage {
        val rows = mutableListOf<TeletextRow>()
        rows.add(simpleRow(1, "  P$pageNumber  SINYAL TELETEXT SIARAN STREAM   ", fg = TeletextColor.YELLOW, bg = TeletextColor.BLUE, doubleHeight = true))
        rows.add(simpleRow(2, "────────────────────────────────────────", fg = TeletextColor.BLUE))
        rows.add(simpleRow(4, " Saluran: ${channelName.take(29)}", fg = TeletextColor.CYAN))
        rows.add(simpleRow(7, "   TIDAK ADA DATA TELETEXT DARI STREAM  ", fg = TeletextColor.YELLOW, bg = TeletextColor.BLACK))
        rows.add(simpleRow(9, "  Fitur ini hanya menampilkan paket     ", fg = TeletextColor.WHITE))
        rows.add(simpleRow(10, "  EBU Teletext (PES 0xBD) / trek teks   ", fg = TeletextColor.WHITE))
        rows.add(simpleRow(11, "  yang disiarkan langsung oleh stream.  ", fg = TeletextColor.WHITE))
        rows.add(simpleRow(14, "  Status: ${state.signalStatusText.take(29)}", fg = TeletextColor.CYAN))
        while (rows.size < 22) rows.add(simpleRow(rows.size + 1, ""))
        return TeletextPage(
            pageNumber = pageNumber,
            stationHeader = channelName.take(18).ifBlank { "STREAM TTX" },
            rows = rows.take(22),
            fastTextLinks = emptyList(),
            isLiveEbuData = false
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
