package com.example

import androidx.media3.common.MimeTypes
import com.example.data.model.AppOrientationMode
import com.example.data.model.AppSettings
import com.example.data.model.Channel
import com.example.data.model.DecoderAccelerationMode
import com.example.data.model.DecoderEngine
import com.example.data.model.DeinterlaceMode
import com.example.data.model.RemoteAction
import com.example.data.model.ChannelSortMode
import com.example.data.model.HardwareCodecQualityMode
import com.example.data.model.Provider
import com.example.data.model.StreamBufferSizeMode
import com.example.data.model.StreamTechInfo
import com.example.data.model.defaultRemoteMappings
import com.example.data.parser.BlindSearchMode
import com.example.data.parser.M3uParser
import com.example.data.parser.XmltvParser
import com.example.player.ClearKeyDrmHelper
import com.example.player.EbuTeletextParser
import com.example.player.EngineMediaCodecCatalog
import com.example.player.HttpNetworkHelper
import com.example.player.Mp2FrameDecoder
import com.example.player.StreamMediaMetadataExtractor
import com.example.player.StreamPlaybackStatus
import com.example.player.StreamResolver
import com.example.player.TeletextColor
import com.example.player.TeletextMagazineRenderer
import com.example.player.TeletextPage
import com.example.player.TeletextRow
import com.example.player.TeletextSessionState
import com.example.player.TeletextSpan
import com.example.ui.MultiScreenLayout
import com.example.ui.sortAndNumberChannelsByPlaylist
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream

class IptvParserAndDrmTest {

    @Test
    fun parseM3u_extractsChNumber_tvgUrl_typePlaylist_andKodiprop() {
        val sampleM3u = """
            #EXTM3U x-tvg-url="https://example.com/epg.xml.gz"
            #EXTINF:-1 tvg-id="qvc.jp" ch-number="117" tvg-chno="999" tvg-logo="https://example.com/qvc.png" group-title="Belanja",QVC
            #KODIPROP:inputstream.adaptive.license_type=org.w3c.clearkey
            #KODIPROP:inputstream.adaptive.license_key=0123456789abcdef0123456789abcdef:fedcba9876543210fedcba9876543210
            https://example.com/stream/manifest.mpd
            #EXTINF:-1 type="playlist",Daftar Tambahan
            https://example.com/sub_playlist.m3u8
            #EXTINF:-1 ch-number="201" radio="true" group-title="Radio",Radio Nusantara
            https://example.com/live.php?id=radio1
            #EXTINF:-1 tvg-chno="888" group-title="Umum",Saluran Tanpa ChNumber
            https://example.com/fallback.m3u8
        """.trimIndent()

        val result = M3uParser.parse(ByteArrayInputStream(sampleM3u.toByteArray()), providerId = 1L)

        assertEquals(listOf("https://example.com/epg.xml.gz"), result.epgUrls)
        assertEquals(listOf("https://example.com/sub_playlist.m3u8"), result.nestedPlaylistUrls)
        assertEquals(3, result.channels.size)

        val tv = result.channels[0]
        assertEquals(117, tv.channelNumber)
        assertEquals("CH 117", tv.displayNumberLabel)
        assertEquals("org.w3c.clearkey", tv.licenseType)
        assertTrue(tv.licenseKey.contains(":"))

        val radio = result.channels[1]
        assertTrue(radio.isRadio)
        assertEquals(201, radio.channelNumber)

        // Spec #12: only ch-number is used, tvg-chno falls back to sequential numbering
        val fallbackCh = result.channels[2]
        assertEquals(202, fallbackCh.channelNumber)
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
    fun streamTechInfo_formatsBitrates_andVideoAudioShortBadges() {
        val explicit = StreamTechInfo(
            width = 1920,
            height = 1080,
            videoCodec = "video/hevc",
            audioCodec = "audio/eac3",
            videoBitrateBps = 4_500_000,
            audioBitrateBps = 192_000
        )
        assertEquals("4500 kbps", explicit.videoBitrateBadge)
        assertEquals("192 kbps", explicit.audioBitrateBadge)
        assertEquals("HEVC", explicit.videoFormatShortBadge)
        assertEquals("E-AC-3", explicit.audioFormatShortBadge)

        val uhd4k = StreamTechInfo(width = 3840, height = 2160, frameRate = 50f, videoBitrateBps = 18_500_000)
        assertEquals("4K", uhd4k.resolutionBadge)
        assertEquals("50", uhd4k.fpsBadge)
        assertEquals("18500 kbps", uhd4k.videoBitrateBadge)

        val mp2Tech = StreamTechInfo(videoCodec = "video/avc", audioCodec = "audio/mpeg-L2")
        assertEquals("H.264", mp2Tech.videoFormatShortBadge)
        assertEquals("MP2", mp2Tech.audioFormatShortBadge)

        val opusTech = StreamTechInfo(videoCodec = "video/mpeg2", audioCodec = "audio/opus")
        assertEquals("MPEG-2", opusTech.videoFormatShortBadge)
        assertEquals("Opus", opusTech.audioFormatShortBadge)

        val vorbisTech = StreamTechInfo(audioCodec = "audio/vorbis")
        assertEquals("OGG Vorbis", vorbisTech.audioFormatShortBadge)

        val ac3Tech = StreamTechInfo(audioCodec = "audio/ac3")
        assertEquals("AC-3", ac3Tech.audioFormatShortBadge)

        val heAacTech = StreamTechInfo(audioCodec = "audio/mp4a-latm", audioFormatInfo = "HE-AAC v2", audioCodecId = "mp4a.40.29")
        assertEquals("HE-AAC", heAacTech.audioFormatShortBadge)

        val measuredFallback = StreamTechInfo(
            width = 1280,
            height = 720,
            videoBitrateBps = 0,
            audioBitrateBps = 128_000,
            measuredStreamBitrateBps = 2_628_000
        )
        // Strict Content Bitrate: measuredStreamBitrateBps (demuxed data size estimate) MUST NOT override 0 content bitrate
        assertEquals("0 kbps", measuredFallback.videoBitrateBadge)
        assertEquals("128 kbps", measuredFallback.audioBitrateBadge)

        val unknownBitrate = StreamTechInfo()
        assertEquals("0 kbps", unknownBitrate.videoBitrateBadge)
        assertEquals("0 kbps", unknownBitrate.audioBitrateBadge)

        assertTrue(MultiScreenLayout.entries.contains(MultiScreenLayout.AUTO))
        assertEquals(9, MultiScreenLayout.NINE.slotCount)
        assertTrue(BlindSearchMode.entries.contains(BlindSearchMode.HLS_ID_SWEEP))
        assertTrue(BlindSearchMode.entries.contains(BlindSearchMode.UDP_PROXY))
        assertTrue(AppOrientationMode.entries.contains(AppOrientationMode.LANDSCAPE))

        val mappings = defaultRemoteMappings()
        assertTrue(mappings.values.any { it.action == RemoteAction.ENTER_PIP })
        assertTrue(mappings.values.any { it.action == RemoteAction.CH_NEXT })
        assertTrue(mappings.values.any { it.action == RemoteAction.CH_PREV })
        assertTrue(mappings.values.any { it.action == RemoteAction.OPEN_TELETEXT })
    }

    @Test
    fun streamMediaMetadataExtractor_parsesPatPmtPidAndMp2DelayFromSyntheticTs() {
        fun makeTsPacket(pid: Int, pusi: Boolean, payload: ByteArray): ByteArray {
            val pkt = ByteArray(188) { 0xFF.toByte() }
            pkt[0] = 0x47
            pkt[1] = (((if (pusi) 0x40 else 0x00) or ((pid ushr 8) and 0x1F))).toByte()
            pkt[2] = (pid and 0xFF).toByte()
            pkt[3] = 0x10
            System.arraycopy(payload, 0, pkt, 4, minOf(184, payload.size))
            return pkt
        }

        // PAT pointing Program 1 -> PMT PID 0x0100
        val patSection = byteArrayOf(
            0x00, // pointer_field
            0x00, // table_id = 0x00 (PAT)
            0xB0.toByte(), 0x0D, // section_length = 13
            0x00, 0x01, 0xC1.toByte(), 0x00, 0x00,
            0x00, 0x01, // program_number = 1
            0xE1.toByte(), 0x00, // PMT PID = 0x0100
            0x00, 0x00, 0x00, 0x00
        )

        // PMT: Video MPEG-2 (0x02) on PID 0x0101, Audio MP2 (0x04) on PID 0x0102
        val pmtSection = byteArrayOf(
            0x00, // pointer_field
            0x02, // table_id = 0x02 (PMT)
            0xB0.toByte(), 0x17, // section_length = 23
            0x00, 0x01, 0xC1.toByte(), 0x00, 0x00,
            0xE1.toByte(), 0x01, // PCR PID
            0xF0.toByte(), 0x00, // program_info_length = 0
            // Stream 1: MPEG-2 Video (0x02) PID 0x0101
            0x02, 0xE1.toByte(), 0x01, 0xF0.toByte(), 0x00,
            // Stream 2: MPEG-2 Audio MP2 (0x04) PID 0x0102
            0x04, 0xE1.toByte(), 0x02, 0xF0.toByte(), 0x00,
            0x00, 0x00, 0x00, 0x00
        )

        // Video PES with PTS = 90000 (1000 ms) + MPEG-2 sequence_extension (0xB5 0x14 0x0A -> progressive, 4:2:0)
        val videoPes = byteArrayOf(
            0x00, 0x00, 0x01, 0xE0.toByte(), 0x00, 0x00,
            0x80.toByte(), 0x80.toByte(), 0x05,
            // PTS = 90000 = 0x15F90 -> bits: 0010 000 | 1 | 00000010 | 10111111 | 00100001
            0x21, 0x00, 0x0B, 0xBF.toByte(), 0x21,
            0x00, 0x00, 0x01, 0xB5.toByte(), 0x14, 0x0A
        )

        // Audio PES with PTS = 90000 (same -> 0 ms) + MP2 frame header FF FC 80 00 (MPEG-1 Layer II 44.1kHz)
        val audioPes = byteArrayOf(
            0x00, 0x00, 0x01, 0xC0.toByte(), 0x00, 0x00,
            0x80.toByte(), 0x80.toByte(), 0x05,
            0x21, 0x00, 0x0B, 0xBF.toByte(), 0x21,
            0xFF.toByte(), 0xFC.toByte(), 0x80.toByte(), 0x00
        )

        val tsBytes = ByteArrayOutputStream().apply {
            write(makeTsPacket(0x0000, true, patSection))
            write(makeTsPacket(0x0100, true, pmtSection))
            write(makeTsPacket(0x0101, true, videoPes))
            write(makeTsPacket(0x0102, true, audioPes))
        }.toByteArray()

        val parsed = StreamMediaMetadataExtractor.parseTsSegment(tsBytes)
        assertEquals(0x0101, parsed.videoPid)
        assertEquals(0x02, parsed.videoStreamType)
        assertEquals(0x0102, parsed.audioPid)
        assertEquals(0x04, parsed.audioStreamType)
        assertEquals("Progresif (Progressive)", parsed.videoScanType)
        assertEquals("Version 1", parsed.mpegAudioVersion)
        assertEquals("Layer II (MP2)", parsed.mpegAudioLayer)
        assertEquals("CBR", parsed.audioBitrateMode)
        assertEquals(0L, parsed.audioPtsMinusVideoPtsMs)
    }

    @Test
    fun mp2FrameDecoder_parsesAndDecodes48kHzStereoFrame() {
        val decoder = Mp2FrameDecoder()
        // MPEG-1 Layer II, no CRC (protection=1), 192 kbps (idx 10), 48000 Hz (idx 1), stereo (mode=0)
        // Byte 0: 0xFF
        // Byte 1: 111 11 10 1 -> 0xFD (sync + MPEG1 + Layer II + no CRC)
        // Byte 2: 1010 01 0 0 -> 0xA4 (192 kbps + 48000 Hz + padding=0)
        // Byte 3: 0x00 (Stereo)
        val frame = ByteArray(576) { 0x00 }
        frame[0] = 0xFF.toByte()
        frame[1] = 0xFD.toByte()
        frame[2] = 0xA4.toByte()
        frame[3] = 0x00.toByte()
        // Set subband 0 allocation for ch0 & ch1 to non-zero (4-bit allocation = 0x4 -> 15 levels)
        frame[4] = 0x44.toByte()

        val hdr = decoder.parseHeader(frame, 0)
        assertNotNull(hdr)
        assertEquals(48000, hdr!!.sampleRate)
        assertEquals(192, hdr.bitrateKbps)
        assertEquals(2, hdr.channels)
        assertEquals(576, hdr.frameSize)

        val consumed = decoder.decodeAvailableFrames(frame, frame.size)
        assertEquals(576, consumed)
        val pcm = decoder.takeDecodedPcm()
        assertEquals(1152 * 2, pcm.size)
    }

    @Test
    fun mp2FrameDecoder_synthesizesSubband0CleanlyWithoutPolarityInversion() {
        val decoder = Mp2FrameDecoder()
        val frame = ByteArray(576) { 0x00 }
        frame[0] = 0xFF.toByte()
        frame[1] = 0xFD.toByte()
        frame[2] = 0xA4.toByte()
        frame[3] = 0x00.toByte()

        var bitCursor = 32
        fun writeBits(value: Int, count: Int) {
            for (b in count - 1 downTo 0) {
                val bit = (value ushr b) and 1
                val byteIdx = bitCursor ushr 3
                val shift = 7 - (bitCursor and 7)
                if (bit == 1) {
                    frame[byteIdx] = (frame[byteIdx].toInt() or (1 shl shift)).toByte()
                }
                bitCursor++
            }
        }

        // Allocation: sb=0 ch0 & ch1 = 1 (3 levels, 5-bit grouped), rest 0
        writeBits(1, 4)
        writeBits(1, 4)
        for (sb in 1 until 11) {
            writeBits(0, 4); writeBits(0, 4)
        }
        for (sb in 11 until 23) {
            writeBits(0, 3); writeBits(0, 3)
        }
        for (sb in 23 until 27) {
            writeBits(0, 2); writeBits(0, 2)
        }
        // SCFSI = 2 (single scalefactor for all 3 parts) on ch0 sb0 & ch1 sb0
        writeBits(2, 2)
        writeBits(2, 2)
        // Scalefactor index = 3 (1.0f) for ch0 & ch1
        writeBits(3, 6)
        writeBits(3, 6)
        // 12 blocks * 2 channels: grouped code 26 = (2, 2, 2) -> +2/3 constant subband 0
        for (gr in 0 until 12) {
            writeBits(26, 5)
            writeBits(26, 5)
        }

        // Decode 2 frames so the 512-tap synthesis filterbank reaches steady state
        val twoFrames = frame + frame
        val consumed = decoder.decodeAvailableFrames(twoFrames, twoFrames.size)
        assertEquals(twoFrames.size, consumed)
        val pcm = decoder.takeDecodedPcm()
        assertEquals(2 * 1152 * 2, pcm.size)

        // Inspect steady-state tail (second half of frame 2) for clean positive synthesis without block polarity flip
        val tailStart = 1152 * 2 + 512 * 2
        val leftTail = (tailStart until pcm.size step 2).map { pcm[it].toInt() }
        val rightTail = (tailStart + 1 until pcm.size step 2).map { pcm[it].toInt() }
        assertTrue("Expected positive steady-state L samples, min=${leftTail.min()}", leftTail.min() > 10_000)
        assertTrue("Expected non-clipping L samples, max=${leftTail.max()}", leftTail.max() < 30_000)
        assertTrue("Expected positive steady-state R samples, min=${rightTail.min()}", rightTail.min() > 10_000)
        val ripple = leftTail.max() - leftTail.min()
        assertTrue("Expected smooth filterbank output without 32-sample polarity flips, ripple=$ripple", ripple < 4_500)
    }

    @Test
    fun sortAndNumberChannelsByPlaylist_neverMixesPlaylistsAndNumbersSequentially() {
        val providers = listOf(
            Provider(id = 1L, name = "Playlist Pertama", m3uUrl = "https://example.com/p1.m3u", isEnabled = true),
            Provider(id = 2L, name = "Playlist Kedua", m3uUrl = "https://example.com/p2.m3u", isEnabled = true),
            Provider(id = 3L, name = "Playlist Ketiga", m3uUrl = "https://example.com/p3.m3u", isEnabled = true)
        )
        fun makeChannel(pid: Long, num: Int, title: String, group: String) = Channel(
            id = "${pid}_$num",
            providerId = pid,
            channelNumber = num,
            channelNumberRaw = num.toString(),
            name = title,
            streamUrl = "https://example.com/$pid/$num.m3u8",
            logoUrl = "",
            onlineFallbackLogoUrl = "",
            groupTitle = group,
            tvgId = "",
            tvgName = title,
            isRadio = false
        )

        val playlist1 = (1..100).map { i -> makeChannel(1L, i, "P1 Channel %03d".format(101 - i), if (i % 2 == 0) "Berita" else "Hiburan") }
        val playlist2 = (1..25).map { i -> makeChannel(2L, i, "P2 Channel %02d".format(i), "Olahraga") }
        val playlist3 = (1..10).map { i -> makeChannel(3L, i, "P3 Channel %02d".format(i), "Anak") }
        // Interleave input list to ensure sorting strictly unmixes by playlist order
        val mixedInput = (playlist2 + playlist3 + playlist1).reversed()

        for (mode in listOf(ChannelSortMode.CHANNEL_NUMBER, ChannelSortMode.NAME_ASC, ChannelSortMode.GROUP)) {
            val sorted = sortAndNumberChannelsByPlaylist(mixedInput, providers, mode)
            assertEquals(135, sorted.size)

            val firstBlock = sorted.subList(0, 100)
            val secondBlock = sorted.subList(100, 125)
            val thirdBlock = sorted.subList(125, 135)

            assertTrue(firstBlock.all { it.providerId == 1L })
            assertTrue(secondBlock.all { it.providerId == 2L })
            assertTrue(thirdBlock.all { it.providerId == 3L })

            assertEquals((1..100).toList(), firstBlock.map { it.channelNumber })
            assertEquals((101..125).toList(), secondBlock.map { it.channelNumber })
            assertEquals((126..135).toList(), thirdBlock.map { it.channelNumber })
            assertEquals("101", secondBlock.first().channelNumberRaw)
            assertEquals("CH 101", secondBlock.first().displayNumberLabel)
        }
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

    @Test
    fun parseM3u_handlesBomUnquotedAndRelativeUrlTvgAndTypePlaylist() {
        val sampleM3u = "\uFEFF" + """
            #EXTM3U url-tvg="guide.xml.gz, https://cdn.example.com/extra.xml"
            #EXTINF:-1 type=playlist group-title="Daerah",Saluran Daerah
            lists/regional.m3u8
            #EXTINF:-1 tvg-id="ten.au" ch-number=10 url-tvg='alt_epg.xml' group-title='Sydney',10
            https://example.com/10.m3u8
        """.trimIndent()

        val result = M3uParser.parse(
            inputStream = ByteArrayInputStream(sampleM3u.toByteArray()),
            providerId = 7L,
            baseUrl = "https://iptv.example.com/playlists/main.m3u",
            defaultGroupTitle = "FallbackGroup"
        )

        assertEquals(
            listOf(
                "https://iptv.example.com/playlists/guide.xml.gz",
                "https://cdn.example.com/extra.xml",
                "https://iptv.example.com/playlists/alt_epg.xml"
            ),
            result.epgUrls
        )
        assertEquals(
            listOf("https://iptv.example.com/playlists/lists/regional.m3u8"),
            result.nestedPlaylistUrls
        )
        assertEquals(1, result.nestedPlaylists.size)
        assertEquals("Daerah", result.nestedPlaylists[0].groupTitle)

        assertEquals(1, result.channels.size)
        assertEquals(10, result.channels[0].channelNumber)
        assertEquals("Sydney", result.channels[0].groupTitle)
        assertEquals("10", result.channels[0].name)
    }

    @Test
    fun epgProgram_formatsEpisodeListAndSeasonEpisodeLines() {
        val prog = com.example.data.model.EpgProgram(
            channelTvgId = "10.au",
            channelNameHint = "10",
            title = "10's Late News",
            subTitle = "Wednesday 16 December 2026",
            episodeNum = "2025.242.",
            iconUrl = "https://example.com/posters/news.jpg",
            description = "Comprehensive coverage of local, national and international news.",
            category = "News",
            startTimeMs = 1_765_910_580_000L,
            endTimeMs = 1_765_913_880_000L
        )
        assertEquals("https://example.com/posters/news.jpg", prog.iconUrl)
        assertEquals("episode 2026.243 — Wednesday 16 December 2026", prog.episodeListLine)
        assertEquals("S2026 E243 — Wednesday 16 December 2026", prog.seasonEpisodeDetailLine)
        assertEquals("55m", prog.durationMinutesLabel)
        assertEquals("30 menit tersisa", prog.remainingMinutesLabel(1_765_912_080_000L))
    }

    @Test
    fun streamResolver_classifiesTvheadendAstraHdhomerunKonomitvAndMpegTsFastPaths() {
        val tvh = StreamResolver.classifyFastPath("http://user:pass@192.168.1.10:9981/stream/channelid/12345?profile=pass")
        assertNotNull(tvh)
        assertEquals(MimeTypes.VIDEO_MP2T, tvh!!.mimeType)
        assertEquals("TVHeadend (MPEG-TS)", tvh.protocolLabel)

        val astraHls = StreamResolver.classifyFastPath("https://astra.example.com:8000/play/a01b/index.m3u8")
        assertNotNull(astraHls)
        assertEquals(MimeTypes.APPLICATION_M3U8, astraHls!!.mimeType)
        assertEquals("Astra HLS (M3U8)", astraHls.protocolLabel)

        val astraRaw = StreamResolver.classifyFastPath("http://astra.example.com:8000/play/a01b")
        assertNotNull(astraRaw)
        assertEquals(MimeTypes.VIDEO_MP2T, astraRaw!!.mimeType)

        val hdhr = StreamResolver.classifyFastPath("http://192.168.1.50:5004/auto/v2.1?transcode=heavy")
        assertNotNull(hdhr)
        assertEquals(MimeTypes.VIDEO_MP2T, hdhr!!.mimeType)
        assertEquals("HDHomeRun (MPEG-TS)", hdhr.protocolLabel)

        val konomiTs = StreamResolver.classifyFastPath("https://192.168.1.60:7000/api/streams/live/GR027-01024-720p/mpegts")
        assertNotNull(konomiTs)
        assertEquals(MimeTypes.VIDEO_MP2T, konomiTs!!.mimeType)
        assertEquals("KonomiTV (MPEG-TS)", konomiTs.protocolLabel)

        val udpxy = StreamResolver.classifyFastPath("http://192.168.1.1:4022/udp/239.0.0.1:5000")
        assertNotNull(udpxy)
        assertEquals(MimeTypes.VIDEO_MP2T, udpxy!!.mimeType)

        // Basic Auth extraction from embedded URL user:pass
        val ch = Channel(
            id = "tvh1",
            providerId = 1L,
            channelNumber = 1,
            channelNumberRaw = "1",
            name = "TVH Channel",
            streamUrl = "http://admin:secret@192.168.1.10:9981/stream/channelid/1",
            logoUrl = "",
            onlineFallbackLogoUrl = "",
            groupTitle = "TVH",
            tvgId = "",
            tvgName = "TVH Channel",
            isRadio = false
        )
        val headers = StreamResolver.buildHeaders(ch, ch.streamUrl)
        assertEquals(
            "Basic ${HttpNetworkHelper.encodeBase64Utf8("admin:secret")}",
            headers["Authorization"]
        )
    }

    @Test
    fun teletextRenderer_rendersStrictlyStreamDataWithoutSyntheticAppPages() {
        val emptyState = TeletextSessionState()
        val p100Empty = TeletextMagazineRenderer.buildPageForDisplay(100, emptyState, "TVRI")
        assertFalse(p100Empty.isLiveEbuData)
        assertTrue(p100Empty.fastTextLinks.isEmpty())
        val text100 = p100Empty.rows.joinToString("\n") { it.plainText }
        assertTrue(text100.contains("TIDAK ADA DATA TELETEXT"))
        assertFalse(text100.contains("Deskripsi Teknis"))

        val p200Empty = TeletextMagazineRenderer.buildPageForDisplay(200, emptyState, "TVRI")
        assertFalse(p200Empty.isLiveEbuData)
        assertFalse(p200Empty.rows.joinToString("\n") { it.plainText }.contains("JADWAL ACARA TELEVISI"))

        val livePage105 = TeletextPage(
            pageNumber = 105,
            stationHeader = "TVRI TTX",
            rows = listOf(TeletextRow(1, listOf(TeletextSpan("SIARAN LANGSUNG")))),
            isLiveEbuData = true
        )
        val liveState = TeletextSessionState(
            hasLiveEbuSignal = true,
            livePages = mapOf(105 to livePage105)
        )
        val rendered105 = TeletextMagazineRenderer.buildPageForDisplay(105, liveState, "TVRI")
        assertTrue(rendered105.isLiveEbuData)
        assertEquals("TVRI TTX", rendered105.stationHeader)

        val defaultSettings = AppSettings()
        assertFalse(defaultSettings.allowInvalidSsl)
        assertTrue(defaultSettings.mediaSessionEnabled)
    }

    @Test
    fun parseM3u_identifiesRadioWithoutExplicitTypeTag_andKeepsTvSeparate() {
        val m3u = """
            #EXTM3U
            #EXTINF:-1 type="radio" group-title="Umum",RRI Pro 1
            https://example.com/rri1.m3u8
            #EXTINF:-1 group-title="Musik & WebRadio",Prambors 102.2 FM
            https://example.com/prambors.aac
            #EXTINF:-1 group-title="Nasional",TVRI Nasional
            https://example.com/tvri.m3u8
            #EXTINF:-1 group-title="Berita",Radio Elshinta TV
            https://example.com/elshintatv.m3u8
        """.trimIndent()

        val parsed = M3uParser.parse(ByteArrayInputStream(m3u.toByteArray()), providerId = 10L)
        assertEquals(4, parsed.channels.size)
        assertTrue(parsed.channels[0].isRadio)
        assertTrue(parsed.channels[1].isRadio)
        assertFalse(parsed.channels[2].isRadio)
        assertFalse(parsed.channels[3].isRadio)

        assertTrue(StreamPlaybackStatus.entries.contains(StreamPlaybackStatus.RECONNECTING))
        assertTrue(StreamPlaybackStatus.entries.contains(StreamPlaybackStatus.LIVE))
    }

    @Test
    fun decoderAndDeinterlaceSettings_haveSafeDefaults_andStreamTechInfoBadges() {
        val defaults = AppSettings()
        assertEquals(DecoderAccelerationMode.AUTO, defaults.decoderAccelerationMode)
        assertEquals(DeinterlaceMode.AUTO, defaults.deinterlaceMode)

        val interlacedHw = StreamTechInfo(
            scanType = "Interlaced",
            videoDecoderName = "c2.qti.avc.decoder",
            isHardwareVideoDecoder = true,
            accelerationMode = DecoderAccelerationMode.HARDWARE,
            deinterlaceMode = DeinterlaceMode.AUTO
        )
        assertTrue(interlacedHw.isInterlacedStream)
        assertEquals("HW", interlacedHw.decoderAccelBadge)
        assertTrue(interlacedHw.deinterlaceStatusLabel.contains("Aktif"))

        val swFallback = StreamTechInfo(
            videoDecoderName = "c2.android.hevc.decoder",
            isHardwareVideoDecoder = false,
            accelerationMode = DecoderAccelerationMode.SOFTWARE,
            deinterlaceMode = DeinterlaceMode.OFF
        )
        assertFalse(swFallback.isInterlacedStream)
        assertEquals("SW", swFallback.decoderAccelBadge)
        assertEquals("Nonaktif (TextureView)", swFallback.deinterlaceStatusLabel)
    }

    @Test
    fun engineMediaCodecCatalog_containsAll22AudioAnd23VideoCodecs_andRanksProperly() {
        assertEquals(22, EngineMediaCodecCatalog.AUDIO_CODECS.size)
        assertEquals(23, EngineMediaCodecCatalog.VIDEO_CODECS.size)

        assertEquals("OMX.ffmpeg.atrial.decoder", EngineMediaCodecCatalog.AUDIO_CODECS.first().name)
        assertEquals("audio/ffmpeg", EngineMediaCodecCatalog.AUDIO_CODECS.first().mimeType)
        assertEquals("OMX.google.gsm.decoder", EngineMediaCodecCatalog.AUDIO_CODECS.last().name)
        assertEquals("audio/gsm", EngineMediaCodecCatalog.AUDIO_CODECS.last().mimeType)

        assertEquals("OMX.ffmpeg.vtrial.decoder", EngineMediaCodecCatalog.VIDEO_CODECS.first().name)
        assertEquals("video/ffmpeg", EngineMediaCodecCatalog.VIDEO_CODECS.first().mimeType)
        assertEquals("c2.android.av1.decoder", EngineMediaCodecCatalog.VIDEO_CODECS.last().name)
        assertEquals("video/av01", EngineMediaCodecCatalog.VIDEO_CODECS.last().mimeType)
        assertTrue(EngineMediaCodecCatalog.VIDEO_CODECS.any { it.name == "OMX.qcom.video.decoder.hevc" && it.mimeType == "video/hevc" })
        assertTrue(EngineMediaCodecCatalog.VIDEO_CODECS.any { it.name == "c2.android.av1-dav1d.decoder" && it.mimeType == "video/av01" })

        val avcCandidates = listOf("c2.android.avc.decoder", "OMX.google.h264.decoder", "OMX.qcom.video.decoder.avc")
        val hwRanked = EngineMediaCodecCatalog.rankCodecItems(
            mimeType = "video/avc",
            items = avcCandidates,
            nameOf = { it },
            isHardwareFlag = { it.contains("qcom") },
            isSoftwareFlag = { it.startsWith("c2.android.") || it.startsWith("OMX.google.") },
            decoder = DecoderEngine.EXOPLAYER,
            accelMode = DecoderAccelerationMode.HARDWARE
        )
        assertEquals("OMX.qcom.video.decoder.avc", hwRanked.first())

        val swRanked = EngineMediaCodecCatalog.rankCodecItems(
            mimeType = "video/avc",
            items = avcCandidates,
            nameOf = { it },
            isHardwareFlag = { it.contains("qcom") },
            isSoftwareFlag = { it.startsWith("c2.android.") || it.startsWith("OMX.google.") },
            decoder = DecoderEngine.EXOPLAYER,
            accelMode = DecoderAccelerationMode.SOFTWARE
        )
        assertEquals("c2.android.avc.decoder", swRanked.first())

        val ffmpegRanked = EngineMediaCodecCatalog.rankCodecItems(
            mimeType = "audio/mpeg",
            items = listOf("OMX.google.mp3.decoder", "c2.android.mp3.decoder", "OMX.ffmpeg.atrial.decoder"),
            nameOf = { it },
            isHardwareFlag = { false },
            isSoftwareFlag = { true },
            decoder = DecoderEngine.FFMPEG,
            accelMode = DecoderAccelerationMode.AUTO
        )
        assertEquals("OMX.ffmpeg.atrial.decoder", ffmpegRanked.first())

        val snapshot = EngineMediaCodecCatalog.buildSnapshot(
            setOf("OMX.qcom.video.decoder.avc", "c2.android.aac.decoder", "c2.qti.avc.decoder")
        )
        assertEquals(45, snapshot.totalEngineCount)
        assertEquals(2, snapshot.activeDeviceMatchesCount)
        assertEquals(listOf("c2.qti.avc.decoder"), snapshot.extraDeviceDecoders)
    }

    @Test
    fun parseM3u_extractsHttpUserAgentFromAllPlaylistTags_andStreamResolverAppliesIt() {
        val m3u = """
            #EXTM3U user-agent="GlobalPlayer/1.0"
            #EXTINF:-1 group-title="Global",CH Global UA
            https://example.com/ch1.m3u8
            #EXTINF:-1 user-agent="TiviMate/4.7" group-title="Custom",CH Extinf UA
            https://example.com/ch2.m3u8
            #EXTINF:-1 user-agent="IgnoredUA/0.1",CH VLCOPT UA
            #EXTVLCOPT:http-user-agent=VLC/3.0.20 LibVLC/3.0.20
            https://example.com/ch3.ts
            #EXTINF:-1,CH EXTHTTP UA
            #EXTHTTP:{"User-Agent":"Kodi/21.0","Referer":"https://tv.example.com/"}
            https://example.com/ch4.m3u8
            #EXTINF:-1,CH Pipe UA
            https://example.com/ch5.m3u8|User-Agent=PipeUA/9.0&Referer=https://ref.example.com/
        """.trimIndent()

        val parsed = M3uParser.parse(ByteArrayInputStream(m3u.toByteArray()), providerId = 42L)
        assertEquals(5, parsed.channels.size)

        assertEquals("GlobalPlayer/1.0", parsed.channels[0].userAgent)
        assertEquals("TiviMate/4.7", parsed.channels[1].userAgent)
        assertEquals("VLC/3.0.20 LibVLC/3.0.20", parsed.channels[2].userAgent)
        assertEquals("Kodi/21.0", parsed.channels[3].userAgent)
        assertEquals("https://tv.example.com/", parsed.channels[3].referer)
        assertEquals("PipeUA/9.0", parsed.channels[4].userAgent)
        assertEquals("https://ref.example.com/", parsed.channels[4].referer)
        assertEquals("https://example.com/ch5.m3u8", parsed.channels[4].streamUrl)

        val headersCh2 = StreamResolver.buildHeaders(parsed.channels[1], parsed.channels[1].streamUrl)
        assertEquals("TiviMate/4.7", headersCh2["User-Agent"])

        val headersCh5 = StreamResolver.buildHeaders(parsed.channels[4], parsed.channels[4].streamUrl)
        assertEquals("PipeUA/9.0", headersCh5["User-Agent"])
        assertEquals("https://ref.example.com/", headersCh5["Referer"])
    }

    @Test
    fun hardwareQuality_amlogic_andStreamBufferSize_modesAreValidAndPrioritized() {
        val defaults = AppSettings()
        assertEquals(HardwareCodecQualityMode.AUTO, defaults.hardwareCodecQualityMode)
        assertFalse(defaults.amlogicCodecEnabled)
        assertEquals(StreamBufferSizeMode.DEFAULT, defaults.streamBufferSizeMode)

        // ExoPlayer DefaultLoadControl invariant: maxBufferMs >= minBufferMs >= rebufferMs >= playbackMs > 0
        for (buf in StreamBufferSizeMode.entries) {
            assertTrue("${buf.name} playbackMs > 0", buf.playbackMs > 0)
            assertTrue("${buf.name} rebufferMs >= playbackMs", buf.rebufferMs >= buf.playbackMs)
            assertTrue("${buf.name} minBufferMs >= rebufferMs", buf.minBufferMs >= buf.rebufferMs)
            assertTrue("${buf.name} maxBufferMs >= minBufferMs", buf.maxBufferMs >= buf.minBufferMs)
            assertTrue("${buf.name} liveTargetOffsetMs > 0", buf.liveTargetOffsetMs > 0L)
            assertTrue("${buf.name} liveMaxOffsetMs >= liveTargetOffsetMs", buf.liveMaxOffsetMs >= buf.liveTargetOffsetMs)
        }

        val hwPlusInfo = StreamTechInfo(
            videoDecoderName = "c2.qti.hevc.decoder",
            isHardwareVideoDecoder = true,
            accelerationMode = DecoderAccelerationMode.HARDWARE_PLUS,
            hardwareQualityMode = HardwareCodecQualityMode.BEST_MATCH,
            amlogicCodecEnabled = true,
            streamBufferSizeMode = StreamBufferSizeMode.INCREASED,
            droppedFrames = 2
        )
        assertEquals("HW+", hwPlusInfo.decoderAccelBadge)
        assertEquals(2, hwPlusInfo.droppedFrames)

        val candidates = listOf(
            "c2.android.hevc.decoder",
            "OMX.qcom.video.decoder.hevc",
            "c2.qti.hevc.decoder",
            "OMX.amlogic.hevc.decoder"
        )
        val amlogicRanked = EngineMediaCodecCatalog.rankCodecItems(
            mimeType = "video/hevc",
            items = candidates,
            nameOf = { it },
            isHardwareFlag = { !it.startsWith("c2.android.") },
            isSoftwareFlag = { it.startsWith("c2.android.") },
            decoder = DecoderEngine.EXOPLAYER,
            accelMode = DecoderAccelerationMode.HARDWARE_PLUS,
            qualityMode = HardwareCodecQualityMode.BEST_MATCH,
            amlogicEnabled = true
        )
        assertEquals("OMX.amlogic.hevc.decoder", amlogicRanked.first())

        val bestMatchRanked = EngineMediaCodecCatalog.rankCodecItems(
            mimeType = "video/hevc",
            items = listOf("c2.android.hevc.decoder", "OMX.qcom.video.decoder.hevc", "c2.qti.hevc.decoder"),
            nameOf = { it },
            isHardwareFlag = { !it.startsWith("c2.android.") },
            isSoftwareFlag = { it.startsWith("c2.android.") },
            decoder = DecoderEngine.EXOPLAYER,
            accelMode = DecoderAccelerationMode.HARDWARE,
            qualityMode = HardwareCodecQualityMode.BEST_MATCH,
            amlogicEnabled = false
        )
        assertEquals("c2.qti.hevc.decoder", bestMatchRanked.first())
    }

    @Test
    fun parseM3u_extractsVlcOptUserAgentOriginAndReferrer_andStreamResolverAppliesHeaders() {
        val m3u = """
            #EXTM3U
            #EXTINF:-1 group-title="Global",CH VLC Headers
            #EXTVLCOPT:http-user-agent=VLC/3.0.21 LibVLC/3.7.8
            #EXTVLCOPT:http-origin=https://player.tv.example.com
            #EXTVLCOPT:http-referrer=https://player.tv.example.com/live/embed.html
            https://cdn.example.com/live/stream.m3u8
            #EXTINF:-1 group-title="Alt",CH Alias Referer
            #EXTVLCOPT:http-referer=https://alias.example.com/watch
            https://cdn.example.com/live/alt.ts
            #EXTINF:-1 type="playlist" group-title="Nested",Nested Constrained
            #EXTVLCOPT:http-user-agent=NestedUA/1.0
            #EXTVLCOPT:http-origin=https://nested-origin.example.com
            #EXTVLCOPT:http-referrer=https://nested-ref.example.com/
            https://cdn.example.com/playlists/sub.m3u
        """.trimIndent()

        val parsed = M3uParser.parse(ByteArrayInputStream(m3u.toByteArray()), providerId = 99L)
        assertEquals(2, parsed.channels.size)
        assertEquals(1, parsed.nestedPlaylists.size)

        val ch1 = parsed.channels[0]
        assertEquals("VLC/3.0.21 LibVLC/3.7.8", ch1.userAgent)
        assertEquals("https://player.tv.example.com/live/embed.html", ch1.referer)
        val headers1 = StreamResolver.buildHeaders(ch1, ch1.streamUrl)
        assertEquals("VLC/3.0.21 LibVLC/3.7.8", headers1["User-Agent"])
        assertEquals("https://player.tv.example.com", headers1["Origin"])
        assertEquals("https://player.tv.example.com/live/embed.html", headers1["Referer"])

        val ch2 = parsed.channels[1]
        assertEquals("https://alias.example.com/watch", ch2.referer)
        val headers2 = StreamResolver.buildHeaders(ch2, ch2.streamUrl)
        assertEquals("https://alias.example.com/watch", headers2["Referer"])

        val nested = parsed.nestedPlaylists[0]
        assertEquals("NestedUA/1.0", nested.userAgent)
        assertEquals("https://nested-origin.example.com", nested.origin)
        assertEquals("https://nested-ref.example.com/", nested.referer)
    }

    @Test
    fun libVlcEngine_and45CodecToggles_andBuiltInHardwareDefaults() {
        assertTrue(DecoderEngine.entries.contains(DecoderEngine.LIBVLC))
        assertEquals("libvlc", DecoderEngine.LIBVLC.id)

        val defaults = AppSettings()
        assertTrue(defaults.useDeviceBuiltInHardware)
        assertTrue(defaults.disabledEngineCodecs.isEmpty())

        val disabled = setOf("OMX.qcom.video.decoder.avc", "c2.android.aac.decoder")
        val snapshot = EngineMediaCodecCatalog.buildSnapshot(
            deviceDecoderNames = setOf("OMX.qcom.video.decoder.avc", "c2.qti.avc.decoder"),
            disabledCodecNames = disabled
        )
        assertEquals(45, snapshot.totalEngineCount)
        assertEquals(43, snapshot.enabledEngineCount)
        assertFalse(snapshot.videoCodecs.first { it.spec.name == "OMX.qcom.video.decoder.avc" }.isEnabledInSettings)
        assertFalse(snapshot.audioCodecs.first { it.spec.name == "c2.android.aac.decoder" }.isEnabledInSettings)

        val rankedWithDisabledAndBuiltInHw = EngineMediaCodecCatalog.rankCodecItems(
            mimeType = "video/avc",
            items = listOf("OMX.qcom.video.decoder.avc", "c2.android.avc.decoder", "c2.qti.avc.decoder"),
            nameOf = { it },
            isHardwareFlag = { !it.startsWith("c2.android.") },
            isSoftwareFlag = { it.startsWith("c2.android.") },
            decoder = DecoderEngine.EXOPLAYER,
            accelMode = DecoderAccelerationMode.AUTO,
            preferBuiltInHardware = true,
            disabledCodecNames = setOf("OMX.qcom.video.decoder.avc")
        )
        assertFalse(rankedWithDisabledAndBuiltInHw.contains("OMX.qcom.video.decoder.avc"))
        assertEquals("c2.qti.avc.decoder", rankedWithDisabledAndBuiltInHw.first())
    }

    @Test
    fun contentBitrate_computesFromTsElementaryStream_andIgnoresDemuxedByteEstimate() {
        fun makeTsPacket(pid: Int, pusi: Boolean, payload: ByteArray): ByteArray {
            val pkt = ByteArray(188) { 0xFF.toByte() }
            pkt[0] = 0x47
            pkt[1] = (((if (pusi) 0x40 else 0x00) or ((pid ushr 8) and 0x1F))).toByte()
            pkt[2] = (pid and 0xFF).toByte()
            pkt[3] = 0x10
            System.arraycopy(payload, 0, pkt, 4, minOf(184, payload.size))
            return pkt
        }

        fun encodePts(pts90k: Long): ByteArray {
            val b0 = (0x21 or (((pts90k ushr 29) and 0x0E).toInt())).toByte()
            val b1 = ((pts90k ushr 22) and 0xFF).toByte()
            val b2 = ((((pts90k ushr 14) and 0xFE) or 0x01)).toByte()
            val b3 = ((pts90k ushr 7) and 0xFF).toByte()
            val b4 = ((((pts90k shl 1) and 0xFE) or 0x01)).toByte()
            return byteArrayOf(b0, b1, b2, b3, b4)
        }

        val patSection = byteArrayOf(
            0x00, 0x00, 0xB0.toByte(), 0x0D,
            0x00, 0x01, 0xC1.toByte(), 0x00, 0x00,
            0x00, 0x01, 0xE1.toByte(), 0x00,
            0x00, 0x00, 0x00, 0x00
        )
        val pmtSection = byteArrayOf(
            0x00, 0x02, 0xB0.toByte(), 0x17,
            0x00, 0x01, 0xC1.toByte(), 0x00, 0x00,
            0xE1.toByte(), 0x01, 0xF0.toByte(), 0x00,
            0x1B, 0xE1.toByte(), 0x01, 0xF0.toByte(), 0x00, // H.264 video PID 0x0101
            0x04, 0xE1.toByte(), 0x02, 0xF0.toByte(), 0x00, // MP2 audio PID 0x0102
            0x00, 0x00, 0x00, 0x00
        )

        fun videoPesWithPts(pts90k: Long, esPayloadBytes: Int): ByteArray {
            val out = ByteArrayOutputStream()
            out.write(byteArrayOf(0x00, 0x00, 0x01, 0xE0.toByte(), 0x00, 0x00, 0x80.toByte(), 0x80.toByte(), 0x05))
            out.write(encodePts(pts90k))
            out.write(ByteArray(esPayloadBytes) { 0x11 })
            return out.toByteArray()
        }

        val audioPes = ByteArrayOutputStream().apply {
            write(byteArrayOf(0x00, 0x00, 0x01, 0xC0.toByte(), 0x00, 0x00, 0x80.toByte(), 0x80.toByte(), 0x05))
            write(encodePts(90_000L))
            // MPEG-1 Layer II, 192 kbps, 48 kHz header: FF FD A4 00
            write(byteArrayOf(0xFF.toByte(), 0xFD.toByte(), 0xA4.toByte(), 0x00))
        }.toByteArray()

        val tsBytes = ByteArrayOutputStream().apply {
            write(makeTsPacket(0x0000, true, patSection))
            write(makeTsPacket(0x0100, true, pmtSection))
            // 25 video PES frames over 1 second span (deltaPts = 90_000) with continuation packets -> ~150+ kbps ES content bitrate
            for (i in 0 until 26) {
                write(makeTsPacket(0x0101, true, videoPesWithPts(90_000L + i * 3_600L, 170)))
                write(makeTsPacket(0x0101, false, ByteArray(184) { 0x22 }))
                write(makeTsPacket(0x0101, false, ByteArray(184) { 0x33 }))
                write(makeTsPacket(0x0101, false, ByteArray(184) { 0x44 }))
            }
            write(makeTsPacket(0x0102, true, audioPes))
        }.toByteArray()

        val parsed = StreamMediaMetadataExtractor.parseTsSegment(tsBytes)
        assertNotNull(parsed.videoContentBitrateBps)
        assertTrue(parsed.videoContentBitrateBps!! >= 100_000)
        assertEquals(192_000, parsed.audioContentBitrateBps)
    }

    @Test
    fun quarantineAndDiagnostics_prioritizesStableC2DecodersAndSafeSwFallback() {
        val defaults = AppSettings()
        assertFalse(defaults.showDebugOverlay)

        val candidates = listOf(
            "OMX.google.h264.decoder",
            "OMX.qcom.video.decoder.avc",
            "c2.qti.avc.decoder",
            "c2.android.avc.decoder"
        )

        // 1. Prioritize stable c2.* vendor HW decoder over legacy OMX HW in AUTO/HARDWARE
        val initialRanked = EngineMediaCodecCatalog.rankCodecItems(
            mimeType = "video/avc",
            items = candidates,
            nameOf = { it },
            isHardwareFlag = { !it.startsWith("c2.android.") && !it.startsWith("OMX.google.") },
            isSoftwareFlag = { it.startsWith("c2.android.") || it.startsWith("OMX.google.") },
            decoder = DecoderEngine.EXOPLAYER,
            accelMode = DecoderAccelerationMode.AUTO,
            preferBuiltInHardware = true
        )
        assertEquals("c2.qti.avc.decoder", initialRanked.first())

        // 2. Quarantining failing HW decoder removes it and moves to remaining HW codec
        val afterFirstFailure = EngineMediaCodecCatalog.rankCodecItems(
            mimeType = "video/avc",
            items = candidates,
            nameOf = { it },
            isHardwareFlag = { !it.startsWith("c2.android.") && !it.startsWith("OMX.google.") },
            isSoftwareFlag = { it.startsWith("c2.android.") || it.startsWith("OMX.google.") },
            decoder = DecoderEngine.EXOPLAYER,
            accelMode = DecoderAccelerationMode.HARDWARE,
            quarantinedCodecNames = setOf("c2.qti.avc.decoder")
        )
        assertFalse(afterFirstFailure.contains("c2.qti.avc.decoder"))
        assertEquals("OMX.qcom.video.decoder.avc", afterFirstFailure.first())

        // 3. When all HW codecs fail/quarantined, fall back cleanly to SW codecs
        val swFallback = EngineMediaCodecCatalog.rankCodecItems(
            mimeType = "video/avc",
            items = candidates,
            nameOf = { it },
            isHardwareFlag = { !it.startsWith("c2.android.") && !it.startsWith("OMX.google.") },
            isSoftwareFlag = { it.startsWith("c2.android.") || it.startsWith("OMX.google.") },
            decoder = DecoderEngine.EXOPLAYER,
            accelMode = DecoderAccelerationMode.SOFTWARE,
            quarantinedCodecNames = setOf("c2.qti.avc.decoder", "OMX.qcom.video.decoder.avc")
        )
        assertEquals("c2.android.avc.decoder", swFallback.first())

        // 4. Even if everything is quarantined, rankCodecItems still preserves SW safety net
        val allQuarantinedSafetyNet = EngineMediaCodecCatalog.rankCodecItems(
            mimeType = "video/avc",
            items = candidates,
            nameOf = { it },
            isHardwareFlag = { !it.startsWith("c2.android.") && !it.startsWith("OMX.google.") },
            isSoftwareFlag = { it.startsWith("c2.android.") || it.startsWith("OMX.google.") },
            decoder = DecoderEngine.EXOPLAYER,
            accelMode = DecoderAccelerationMode.AUTO,
            quarantinedCodecNames = candidates.toSet()
        )
        assertTrue(allQuarantinedSafetyNet.isNotEmpty())
        assertTrue(EngineMediaCodecCatalog.isSoftwareCodecName(allQuarantinedSafetyNet.first()))

        // 5. Verify diagnostic fields on StreamTechInfo
        val diagInfo = StreamTechInfo(
            videoDecoderName = "c2.android.avc.decoder",
            isHardwareVideoDecoder = false,
            bufferStateLabel = "Siap (Play)",
            decoderFallbackReason = "Fallback SW: HW freeze > 4s"
        )
        assertEquals("SW", diagInfo.decoderAccelBadge)
        assertEquals("Siap (Play)", diagInfo.bufferStateLabel)
        assertEquals("Fallback SW: HW freeze > 4s", diagInfo.decoderFallbackReason)
    }
}
