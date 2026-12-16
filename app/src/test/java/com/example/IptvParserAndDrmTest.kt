package com.example

import com.example.data.model.AppOrientationMode
import com.example.data.model.Channel
import com.example.data.model.StreamTechInfo
import com.example.data.parser.BlindSearchMode
import com.example.data.parser.M3uParser
import com.example.data.parser.XmltvParser
import com.example.player.ClearKeyDrmHelper
import com.example.player.EbuTeletextParser
import com.example.player.TeletextColor
import com.example.ui.MultiScreenLayout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream

class IptvParserAndDrmTest {

    @Test
    fun parseM3u_extractsTvgChno_tvgUrl_typePlaylist_andKodiprop() {
        val sampleM3u = """
            #EXTM3U x-tvg-url="https://example.com/epg.xml.gz"
            #EXTINF:-1 tvg-id="qvc.jp" tvg-chno="117" tvg-logo="https://example.com/qvc.png" group-title="Belanja",QVC
            #KODIPROP:inputstream.adaptive.license_type=org.w3c.clearkey
            #KODIPROP:inputstream.adaptive.license_key=0123456789abcdef0123456789abcdef:fedcba9876543210fedcba9876543210
            https://example.com/stream/manifest.mpd
            #EXTINF:-1 type="playlist",Daftar Tambahan
            https://example.com/sub_playlist.m3u8
            #EXTINF:-1 tvg-chno="201" radio="true" group-title="Radio",Radio Nusantara
            https://example.com/live.php?id=radio1
        """.trimIndent()

        val result = M3uParser.parse(ByteArrayInputStream(sampleM3u.toByteArray()), providerId = 1L)

        assertEquals(listOf("https://example.com/epg.xml.gz"), result.epgUrls)
        assertEquals(listOf("https://example.com/sub_playlist.m3u8"), result.nestedPlaylistUrls)
        assertEquals(2, result.channels.size)

        val tv = result.channels[0]
        assertEquals(117, tv.channelNumber)
        assertEquals("CH 117", tv.displayNumberLabel)
        assertEquals("org.w3c.clearkey", tv.licenseType)
        assertTrue(tv.licenseKey.contains(":"))

        val radio = result.channels[1]
        assertTrue(radio.isRadio)
        assertEquals(201, radio.channelNumber)
    }

    @Test
    fun clearKeyHexPair_convertsToValidJwk() {
        val ch = Channel(
            id = "1",
            providerId = 1L,
            channelNumber = 1,
            channelNumberRaw = "1",
            name = "Test MPD",
            streamUrl = "https://example.com/stream.mpd",
            logoUrl = "",
            onlineFallbackLogoUrl = "",
            groupTitle = "Umum",
            tvgId = "",
            tvgName = "Test MPD",
            isRadio = false,
            licenseType = "org.w3c.clearkey",
            licenseKey = "0123456789abcdef0123456789abcdef:fedcba9876543210fedcba9876543210"
        )
        val parsed = ClearKeyDrmHelper.parseChannelDrm(ch)
        assertNotNull(parsed)
        assertNotNull(parsed?.localClearKeyJwk)
        assertTrue(parsed!!.localClearKeyJwk!!.contains("\"kty\":\"oct\""))
    }

    @Test
    fun xmltvAgeRatingExtraction_parsesNumericAndSymbolicRatings() {
        assertEquals(18, XmltvParser.extractAgeRating("18+", "Film", "Drama"))
        assertEquals(17, XmltvParser.extractAgeRating("R", "Thriller", "Movie"))
        assertEquals(14, XmltvParser.extractAgeRating("TV-14", "Show", "Series"))
        assertEquals(13, XmltvParser.extractAgeRating("BO", "Berita", "News"))
    }

    @Test
    fun streamTechInfo_formatsDetectedAndMeasuredBitrates() {
        val explicit = StreamTechInfo(
            width = 1920,
            height = 1080,
            videoBitrateBps = 4_500_000,
            audioBitrateBps = 192_000
        )
        assertEquals("4.50 Mbps", explicit.videoBitrateBadge)
        assertEquals("192 kbps", explicit.audioBitrateBadge)

        val measuredFallback = StreamTechInfo(
            width = 1280,
            height = 720,
            videoBitrateBps = 0,
            audioBitrateBps = 128_000,
            measuredStreamBitrateBps = 2_628_000
        )
        assertEquals("2.50 Mbps", measuredFallback.videoBitrateBadge)
        assertEquals("128 kbps", measuredFallback.audioBitrateBadge)

        val unknownBitrate = StreamTechInfo()
        assertEquals("0 kbps", unknownBitrate.videoBitrateBadge)
        assertEquals("0 kbps", unknownBitrate.audioBitrateBadge)

        assertEquals(9, MultiScreenLayout.NINE.slotCount)
        assertTrue(BlindSearchMode.entries.contains(BlindSearchMode.HLS_ID_SWEEP))
        assertTrue(BlindSearchMode.entries.contains(BlindSearchMode.UDP_PROXY))
        assertTrue(AppOrientationMode.entries.contains(AppOrientationMode.LANDSCAPE))
    }

    @Test
    fun ebuTeletextParser_decodesHamming84AndSyntheticTsTeletextPage() {
        for (nibble in 0..15) {
            val encoded = EbuTeletextParser.encodeHamming84(nibble)
            assertEquals(nibble, EbuTeletextParser.decodeHamming84(encoded))
            // Verify single-bit error correction
            assertEquals(nibble, EbuTeletextParser.decodeHamming84(encoded xor 0x04))
        }

        fun buildEbuUnit(pktLsbBytes: IntArray): ByteArray {
            val unit = ByteArray(46)
            unit[0] = 0x02 // EBU Teletext non-subtitle
            unit[1] = 0x2C // 44 bytes
            unit[2] = 0xE7.toByte() // field parity + line offset
            unit[3] = 0xE4.toByte() // MSB-first DVB framing code
            for (i in 0 until 42) {
                unit[4 + i] = EbuTeletextParser.bitReverseByte(pktLsbBytes[i]).toByte()
            }
            return unit
        }

        // Packet Y=0 header for Magazine 1, Page 105 ("WEPLAYER TTX")
        val headerPkt = IntArray(42) { EbuTeletextParser.encodeOddParityChar(' ') }
        headerPkt[0] = EbuTeletextParser.encodeHamming84(1) // mag=1, y0=0
        headerPkt[1] = EbuTeletextParser.encodeHamming84(0) // y=0
        headerPkt[2] = EbuTeletextParser.encodeHamming84(5) // page units = 5
        headerPkt[3] = EbuTeletextParser.encodeHamming84(0) // page tens = 0 -> 105
        headerPkt[4] = EbuTeletextParser.encodeHamming84(1)
        headerPkt[5] = EbuTeletextParser.encodeHamming84(8) // erase flag
        headerPkt[6] = EbuTeletextParser.encodeHamming84(0)
        headerPkt[7] = EbuTeletextParser.encodeHamming84(0)
        headerPkt[8] = EbuTeletextParser.encodeOddParityChar('1')
        headerPkt[9] = EbuTeletextParser.encodeOddParityChar('0')
        val hdrTitle = "WEPLAYER TTX".padEnd(32)
        for (i in 0 until 32) {
            headerPkt[10 + i] = EbuTeletextParser.encodeOddParityChar(hdrTitle[i])
        }

        // Packet Y=1 body row with yellow color attribute + clickable P200 reference
        val row1Pkt = IntArray(42) { EbuTeletextParser.encodeOddParityChar(' ') }
        row1Pkt[0] = EbuTeletextParser.encodeHamming84(1 or 8) // mag=1, y0=1
        row1Pkt[1] = EbuTeletextParser.encodeHamming84(0)     // y=1
        row1Pkt[2] = EbuTeletextParser.encodeOddParityChar(0x03.toChar()) // Alpha Yellow control
        val bodyText = "BERITA TV 200 LANGSUNG".padEnd(39)
        for (i in 0 until 39) {
            row1Pkt[3 + i] = EbuTeletextParser.encodeOddParityChar(bodyText[i])
        }

        // Wrap into MPEG-TS PES (stream_id = 0xBD, data_identifier = 0x10)
        val pesPayload = ByteArrayOutputStream().apply {
            write(byteArrayOf(0x00, 0x00, 0x01, 0xBD.toByte(), 0x00, 0x00, 0x80.toByte(), 0x00, 0x00))
            write(0x10) // EBU Teletext data_identifier
            write(buildEbuUnit(headerPkt))
            write(buildEbuUnit(row1Pkt))
        }.toByteArray()

        val tsStream = ByteArrayOutputStream()
        var pos = 0
        var first = true
        while (pos < pesPayload.size) {
            val pkt = ByteArray(188) { 0xFF.toByte() }
            pkt[0] = 0x47
            pkt[1] = (if (first) 0x41 else 0x01).toByte() // PID 0x0120, PUSI on first
            pkt[2] = 0x20
            pkt[3] = 0x10
            val copyLen = minOf(184, pesPayload.size - pos)
            System.arraycopy(pesPayload, pos, pkt, 4, copyLen)
            tsStream.write(pkt)
            pos += copyLen
            first = false
        }
        // Extra TS packet with PUSI=1 to flush previous PES
        val flushPkt = ByteArray(188) { 0xFF.toByte() }
        flushPkt[0] = 0x47
        flushPkt[1] = 0x41
        flushPkt[2] = 0x20
        flushPkt[3] = 0x10
        tsStream.write(flushPkt)

        val parser = EbuTeletextParser()
        val pages = parser.feedTsBytes(tsStream.toByteArray())
        val page105 = pages[105]
        assertNotNull(page105)
        assertTrue(page105!!.isLiveEbuData)
        assertTrue(page105.stationHeader.contains("WEPLAYER TTX"))
        val row1 = page105.rows[0]
        assertTrue(row1.plainText.contains("BERITA TV 200 LANGSUNG"))
        assertTrue(row1.spans.any { it.fg == TeletextColor.YELLOW })
        assertTrue(row1.spans.any { it.linkPage == 200 })
    }
}
