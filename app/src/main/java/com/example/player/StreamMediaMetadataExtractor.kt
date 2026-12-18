package com.example.player

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.ColorInfo
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import kotlin.math.abs

data class ParsedTsElementaryMetadata(
    val videoPid: Int? = null,
    val videoStreamType: Int? = null,
    val audioPid: Int? = null,
    val audioStreamType: Int? = null,
    val audioMuxingMode: String? = null,
    val audioPtsMinusVideoPtsMs: Long? = null,
    val audioFrameRateFps: Float? = null,
    val audioBitrateMode: String? = null,
    val mpegAudioVersion: String? = null,
    val mpegAudioLayer: String? = null,
    val videoBitrateMode: String? = null,
    val videoScanType: String? = null,
    val videoScanOrder: String? = null,
    val avcProfileIdc: Int? = null,
    val avcLevelIdc: Int? = null,
    val hevcProfileIdc: Int? = null,
    val hevcLevelIdc: Int? = null,
    val bitDepthLuma: Int? = null,
    val chromaFormatIdc: Int? = null,
    val videoFrameRateFps: Float? = null,
    val videoContentBitrateBps: Int? = null,
    val audioContentBitrateBps: Int? = null
)

object StreamMediaMetadataExtractor {

    fun parseTsSegment(bytes: ByteArray): ParsedTsElementaryMetadata {
        if (bytes.size < 188) return ParsedTsElementaryMetadata()

        var syncOffset = 0
        while (syncOffset + 188 * 2 <= bytes.size && bytes[syncOffset] != 0x47.toByte()) {
            syncOffset++
        }
        if (syncOffset + 188 > bytes.size || bytes[syncOffset] != 0x47.toByte()) {
            return ParsedTsElementaryMetadata()
        }

        var pmtPid = -1
        var videoPid: Int? = null
        var videoStreamType: Int? = null
        var audioPid: Int? = null
        var audioStreamType: Int? = null
        var audioIsAc3Desc = false
        var audioIsEac3Desc = false
        var audioIsOpusDesc = false

        var firstVideoPts90k: Long? = null
        var lastVideoPts90k: Long? = null
        var videoEsBytesAccumulated = 0L
        var videoEsBytesAtLastPts = 0L
        var firstAudioPts90k: Long? = null
        var lastAudioPts90k: Long? = null
        var audioEsBytesAccumulated = 0L
        var audioEsBytesAtLastPts = 0L

        var avcProfile: Int? = null
        var avcLevel: Int? = null
        var hevcProfile: Int? = null
        var hevcLevel: Int? = null
        var bitDepthLuma: Int? = null
        var chromaIdc: Int? = null
        var scanType: String? = null
        var scanOrder: String? = null
        var videoFps: Float? = null

        var mpegVer: String? = null
        var mpegLayer: String? = null
        var adtsDetected = false
        var latmDetected = false
        var audioFrameRateFps: Float? = null
        var audioBitrateMode: String? = null
        var parsedMpegAudioBitrateBps: Int? = null

        var offset = syncOffset
        while (offset + 188 <= bytes.size) {
            if (bytes[offset] != 0x47.toByte()) {
                offset++
                continue
            }
            val b1 = bytes[offset + 1].toInt() and 0xFF
            val b2 = bytes[offset + 2].toInt() and 0xFF
            val b3 = bytes[offset + 3].toInt() and 0xFF
            val pusi = (b1 and 0x40) != 0
            val pid = ((b1 and 0x1F) shl 8) or b2
            val afc = (b3 ushr 4) and 0x03
            var payloadStart = offset + 4
            if (afc == 2 || afc == 0) {
                offset += 188
                continue
            }
            if (afc == 3 && payloadStart < offset + 188) {
                val adLen = bytes[payloadStart].toInt() and 0xFF
                payloadStart += 1 + adLen
            }
            val pktEnd = offset + 188
            if (payloadStart >= pktEnd) {
                offset += 188
                continue
            }

            if (pid == 0x0000 && pusi) {
                // PAT: skip pointer field
                val ptr = bytes[payloadStart].toInt() and 0xFF
                val sec = payloadStart + 1 + ptr
                if (sec + 12 <= pktEnd && (bytes[sec].toInt() and 0xFF) == 0x00) {
                    val secLen = ((bytes[sec + 1].toInt() and 0x0F) shl 8) or (bytes[sec + 2].toInt() and 0xFF)
                    val endProg = minOf(pktEnd, sec + 3 + secLen - 4)
                    var p = sec + 8
                    while (p + 4 <= endProg) {
                        val progNum = ((bytes[p].toInt() and 0xFF) shl 8) or (bytes[p + 1].toInt() and 0xFF)
                        val mappedPid = ((bytes[p + 2].toInt() and 0x1F) shl 8) or (bytes[p + 3].toInt() and 0xFF)
                        if (progNum != 0 && pmtPid == -1) {
                            pmtPid = mappedPid
                            break
                        }
                        p += 4
                    }
                }
            } else if (pid == pmtPid && pusi && pmtPid != -1) {
                val ptr = bytes[payloadStart].toInt() and 0xFF
                val sec = payloadStart + 1 + ptr
                if (sec + 12 <= pktEnd && (bytes[sec].toInt() and 0xFF) == 0x02) {
                    val secLen = ((bytes[sec + 1].toInt() and 0x0F) shl 8) or (bytes[sec + 2].toInt() and 0xFF)
                    val progInfoLen = ((bytes[sec + 10].toInt() and 0x0F) shl 8) or (bytes[sec + 11].toInt() and 0xFF)
                    val endStreams = minOf(pktEnd, sec + 3 + secLen - 4)
                    var p = sec + 12 + progInfoLen
                    while (p + 5 <= endStreams) {
                        val sType = bytes[p].toInt() and 0xFF
                        val elemPid = ((bytes[p + 1].toInt() and 0x1F) shl 8) or (bytes[p + 2].toInt() and 0xFF)
                        val esInfoLen = ((bytes[p + 3].toInt() and 0x0F) shl 8) or (bytes[p + 4].toInt() and 0xFF)
                        val descStart = p + 5
                        val descEnd = minOf(endStreams, descStart + esInfoLen)
                        var d = descStart
                        var hasAc3 = false
                        var hasEac3 = false
                        var hasOpus = false
                        while (d + 2 <= descEnd) {
                            val tag = bytes[d].toInt() and 0xFF
                            val dLen = bytes[d + 1].toInt() and 0xFF
                            when (tag) {
                                0x6A -> hasAc3 = true
                                0x7A -> hasEac3 = true
                                0x7F -> if (d + 2 < descEnd && (bytes[d + 2].toInt() and 0xFF) == 0x80) hasOpus = true
                            }
                            d += 2 + dLen
                        }
                        when (sType) {
                            0x01, 0x02, 0x10, 0x1B, 0x24, 0x42 -> {
                                if (videoPid == null) {
                                    videoPid = elemPid
                                    videoStreamType = sType
                                }
                            }
                            0x03, 0x04, 0x0F, 0x11, 0x81, 0x87 -> {
                                if (audioPid == null) {
                                    audioPid = elemPid
                                    audioStreamType = sType
                                    if (sType == 0x0F) adtsDetected = true
                                    if (sType == 0x11) latmDetected = true
                                    if (sType == 0x81) hasAc3 = true
                                    if (sType == 0x87) hasEac3 = true
                                }
                            }
                            0x06 -> {
                                if ((hasAc3 || hasEac3 || hasOpus) && audioPid == null) {
                                    audioPid = elemPid
                                    audioStreamType = sType
                                    audioIsAc3Desc = hasAc3
                                    audioIsEac3Desc = hasEac3
                                    audioIsOpusDesc = hasOpus
                                }
                            }
                        }
                        p = descEnd
                    }
                }
            } else if (pid == videoPid && videoPid != null) {
                if (pusi && payloadStart + 9 <= pktEnd &&
                    bytes[payloadStart] == 0x00.toByte() &&
                    bytes[payloadStart + 1] == 0x00.toByte() &&
                    bytes[payloadStart + 2] == 0x01.toByte()
                ) {
                    val pts = parsePesPts(bytes, payloadStart, pktEnd)
                    val hdrLen = bytes[payloadStart + 8].toInt() and 0xFF
                    val esStart = payloadStart + 9 + hdrLen
                    if (pts != null) {
                        if (firstVideoPts90k == null) {
                            firstVideoPts90k = pts
                            videoEsBytesAccumulated = 0L
                            videoEsBytesAtLastPts = 0L
                        } else if (pts > firstVideoPts90k && (pts - firstVideoPts90k) <= 2_700_000L) {
                            lastVideoPts90k = pts
                            videoEsBytesAtLastPts = videoEsBytesAccumulated
                        }
                    }
                    if (esStart < pktEnd && firstVideoPts90k != null) {
                        videoEsBytesAccumulated += (pktEnd - esStart).toLong()
                    }
                    if (esStart + 6 < pktEnd) {
                        if (videoStreamType == 0x1B && avcProfile == null) {
                            // Search NAL 7 (SPS)
                            for (i in esStart until pktEnd - 5) {
                                if (bytes[i] == 0x00.toByte() && bytes[i + 1] == 0x00.toByte() && bytes[i + 2] == 0x01.toByte()) {
                                    val nalType = bytes[i + 3].toInt() and 0x1F
                                    if (nalType == 7 && i + 6 < pktEnd) {
                                        avcProfile = bytes[i + 4].toInt() and 0xFF
                                        avcLevel = bytes[i + 6].toInt() and 0xFF
                                        break
                                    }
                                }
                            }
                        } else if (videoStreamType == 0x24 && hevcProfile == null) {
                            for (i in esStart until pktEnd - 6) {
                                if (bytes[i] == 0x00.toByte() && bytes[i + 1] == 0x00.toByte() && bytes[i + 2] == 0x01.toByte()) {
                                    val nalType = (bytes[i + 3].toInt() and 0x7E) ushr 1
                                    if (nalType == 33 && i + 17 < pktEnd) {
                                        hevcProfile = bytes[i + 6].toInt() and 0x1F
                                        hevcLevel = bytes[i + 17].toInt() and 0xFF
                                        break
                                    }
                                }
                            }
                        } else if ((videoStreamType == 0x01 || videoStreamType == 0x02)) {
                            for (i in esStart until pktEnd - 5) {
                                if (bytes[i] == 0x00.toByte() && bytes[i + 1] == 0x00.toByte() && bytes[i + 2] == 0x01.toByte()) {
                                    val startCode = bytes[i + 3].toInt() and 0xFF
                                    if (startCode == 0xB3 && videoFps == null && i + 7 < pktEnd) {
                                        val fpsCode = bytes[i + 7].toInt() and 0x0F
                                        videoFps = mpeg2FrameRate(fpsCode)
                                    } else if (startCode == 0xB5 &&
                                        scanType == null &&
                                        ((bytes[i + 4].toInt() and 0xF0) ushr 4) == 1
                                    ) {
                                        val progressiveSeq = ((bytes[i + 5].toInt() and 0x08) != 0)
                                        scanType = if (progressiveSeq) "Progresif (Progressive)" else "Interlaced"
                                        scanOrder = if (progressiveSeq) "Progresif" else "Top Field First"
                                        chromaIdc = (bytes[i + 5].toInt() ushr 1) and 0x03
                                        bitDepthLuma = 8
                                    }
                                }
                            }
                        }
                    }
                } else if (!pusi && firstVideoPts90k != null && payloadStart < pktEnd) {
                    videoEsBytesAccumulated += (pktEnd - payloadStart).toLong()
                }
            } else if (pid == audioPid && audioPid != null) {
                if (pusi && payloadStart + 9 <= pktEnd &&
                    bytes[payloadStart] == 0x00.toByte() &&
                    bytes[payloadStart + 1] == 0x00.toByte() &&
                    bytes[payloadStart + 2] == 0x01.toByte()
                ) {
                    val pts = parsePesPts(bytes, payloadStart, pktEnd)
                    val hdrLen = bytes[payloadStart + 8].toInt() and 0xFF
                    val esStart = payloadStart + 9 + hdrLen
                    if (pts != null) {
                        if (firstAudioPts90k == null) {
                            firstAudioPts90k = pts
                            audioEsBytesAccumulated = 0L
                            audioEsBytesAtLastPts = 0L
                        } else if (pts > firstAudioPts90k && (pts - firstAudioPts90k) <= 2_700_000L) {
                            lastAudioPts90k = pts
                            audioEsBytesAtLastPts = audioEsBytesAccumulated
                        }
                    }
                    if (esStart < pktEnd && firstAudioPts90k != null) {
                        audioEsBytesAccumulated += (pktEnd - esStart).toLong()
                    }
                    if (esStart + 4 <= pktEnd) {
                        val b0 = bytes[esStart].toInt() and 0xFF
                        val b1 = bytes[esStart + 1].toInt() and 0xFF
                        val b2 = bytes[esStart + 2].toInt() and 0xFF
                        // MPEG Audio syncword (0xFFFx or 0xFFEx)
                        if (b0 == 0xFF && (b1 and 0xE0) == 0xE0) {
                            val layerBits = (b1 ushr 1) and 0x03
                            if (layerBits == 0) {
                                adtsDetected = true
                                val srIdx = (b2 ushr 2) and 0x0F
                                val sr = adtsSampleRate(srIdx)
                                if (sr > 0) audioFrameRateFps = sr / 1024f
                                audioBitrateMode = "VBR / ADTS"
                            } else {
                                val verBits = (b1 ushr 3) and 0x03
                                mpegVer = when (verBits) {
                                    3 -> "Version 1"
                                    2 -> "Version 2"
                                    0 -> "Version 2.5"
                                    else -> "MPEG"
                                }
                                mpegLayer = when (layerBits) {
                                    3 -> "Layer I"
                                    2 -> "Layer II (MP2)"
                                    1 -> "Layer III (MP3)"
                                    else -> "Audio"
                                }
                                val brIdx = (b2 ushr 4) and 0x0F
                                if (parsedMpegAudioBitrateBps == null) {
                                    parsedMpegAudioBitrateBps = mpegAudioBitrateKbps(verBits, layerBits, brIdx)?.times(1000)
                                }
                                val srBits = (b2 ushr 2) and 0x03
                                val sr = mpegSampleRate(verBits, srBits)
                                if (sr > 0) {
                                    val spf = if (layerBits == 3) 384f else 1152f
                                    audioFrameRateFps = sr / spf
                                }
                                audioBitrateMode = "CBR"
                            }
                        } else if (b0 == 0x56 && (b1 and 0xE0) == 0xE0) {
                            latmDetected = true
                            audioBitrateMode = "VBR / LATM"
                        } else if (b0 == 0x0B && b1 == 0x77) {
                            audioFrameRateFps = 31.250f
                            audioBitrateMode = "CBR"
                        }
                    }
                } else if (!pusi && firstAudioPts90k != null && payloadStart < pktEnd) {
                    audioEsBytesAccumulated += (pktEnd - payloadStart).toLong()
                }
            }

            offset += 188
        }

        val delayMs = if (firstVideoPts90k != null && firstAudioPts90k != null) {
            (firstAudioPts90k - firstVideoPts90k) / 90L
        } else null

        // Content Bitrate = Video/Audio Elementary Stream payload bytes divided by PTS timeline duration
        val videoContentBitrateBps = if (firstVideoPts90k != null && lastVideoPts90k != null && videoEsBytesAtLastPts > 0L) {
            val deltaPts90k = lastVideoPts90k - firstVideoPts90k
            if (deltaPts90k >= 18_000L) {
                ((videoEsBytesAtLastPts * 8L * 90_000L) / deltaPts90k).toInt().takeIf { it in 50_000..120_000_000 }
            } else null
        } else null

        val audioContentBitrateBps = parsedMpegAudioBitrateBps ?: if (
            firstAudioPts90k != null && lastAudioPts90k != null && audioEsBytesAtLastPts > 0L
        ) {
            val deltaPts90k = lastAudioPts90k - firstAudioPts90k
            if (deltaPts90k >= 18_000L) {
                ((audioEsBytesAtLastPts * 8L * 90_000L) / deltaPts90k).toInt().takeIf { it in 16_000..2_000_000 }
            } else null
        } else null

        val muxMode = when {
            adtsDetected -> "ADTS"
            latmDetected -> "LOAS / LATM"
            audioIsAc3Desc || audioStreamType == 0x81 -> "PES MPEG-TS (AC-3)"
            audioIsEac3Desc || audioStreamType == 0x87 -> "PES MPEG-TS (E-AC-3)"
            audioIsOpusDesc -> "MPEG-TS Opus"
            audioStreamType == 0x03 || audioStreamType == 0x04 -> "MPEG-TS Audio PES"
            else -> if (audioPid != null) "MPEG-TS PES" else null
        }

        return ParsedTsElementaryMetadata(
            videoPid = videoPid,
            videoStreamType = videoStreamType,
            audioPid = audioPid,
            audioStreamType = audioStreamType,
            audioMuxingMode = muxMode,
            audioPtsMinusVideoPtsMs = delayMs,
            audioFrameRateFps = audioFrameRateFps,
            audioBitrateMode = audioBitrateMode,
            mpegAudioVersion = mpegVer,
            mpegAudioLayer = mpegLayer,
            videoBitrateMode = if (videoPid != null) "VBR / CBR Adaptif" else null,
            videoScanType = scanType,
            videoScanOrder = scanOrder,
            avcProfileIdc = avcProfile,
            avcLevelIdc = avcLevel,
            hevcProfileIdc = hevcProfile,
            hevcLevelIdc = hevcLevel,
            bitDepthLuma = bitDepthLuma,
            chromaFormatIdc = chromaIdc,
            videoFrameRateFps = videoFps,
            videoContentBitrateBps = videoContentBitrateBps,
            audioContentBitrateBps = audioContentBitrateBps
        )
    }

    private fun mpegAudioBitrateKbps(verBits: Int, layerBits: Int, brIdx: Int): Int? {
        if (brIdx <= 0 || brIdx >= 15) return null
        return when {
            verBits == 3 && layerBits == 2 -> intArrayOf(0, 32, 48, 56, 64, 80, 96, 112, 128, 160, 192, 224, 256, 320, 384)[brIdx]
            verBits == 3 && layerBits == 1 -> intArrayOf(0, 32, 40, 48, 56, 64, 80, 96, 112, 128, 160, 192, 224, 256, 320)[brIdx]
            verBits == 3 && layerBits == 3 -> intArrayOf(0, 32, 64, 96, 128, 160, 192, 224, 256, 288, 320, 352, 384, 416, 448)[brIdx]
            layerBits == 2 || layerBits == 1 -> intArrayOf(0, 8, 16, 24, 32, 40, 48, 56, 64, 80, 96, 112, 128, 144, 160)[brIdx]
            else -> null
        }
    }

    private fun mpeg2FrameRate(code: Int): Float? = when (code) {
        1 -> 23.976f
        2 -> 24.0f
        3 -> 25.0f
        4 -> 29.97f
        5 -> 30.0f
        6 -> 50.0f
        7 -> 59.94f
        8 -> 60.0f
        else -> null
    }

    private fun parsePesPts(bytes: ByteArray, pesStart: Int, limit: Int): Long? {
        if (pesStart + 14 > limit) return null
        val flags = bytes[pesStart + 7].toInt() and 0xC0
        if (flags == 0) return null
        val p0 = bytes[pesStart + 9].toLong() and 0xFFL
        val p1 = bytes[pesStart + 10].toLong() and 0xFFL
        val p2 = bytes[pesStart + 11].toLong() and 0xFFL
        val p3 = bytes[pesStart + 12].toLong() and 0xFFL
        val p4 = bytes[pesStart + 13].toLong() and 0xFFL
        return ((p0 and 0x0E) shl 29) or
            (p1 shl 22) or
            ((p2 and 0xFE) shl 14) or
            (p3 shl 7) or
            (p4 ushr 1)
    }

    private fun adtsSampleRate(idx: Int): Int = when (idx) {
        0 -> 96000; 1 -> 88200; 2 -> 64000; 3 -> 48000; 4 -> 44100; 5 -> 32000
        6 -> 24000; 7 -> 22050; 8 -> 16000; 9 -> 12000; 10 -> 11025; 11 -> 8000; else -> 0
    }

    private fun mpegSampleRate(verBits: Int, srBits: Int): Int {
        val base = when (srBits) {
            0 -> 44100; 1 -> 48000; 2 -> 32000; else -> return 0
        }
        return when (verBits) {
            3 -> base
            2 -> base / 2
            0 -> base / 4
            else -> 0
        }
    }

    @OptIn(UnstableApi::class)
    fun deriveVideoFields(
        vFmt: Format?,
        ts: ParsedTsElementaryMetadata?,
        width: Int,
        height: Int
    ): Map<String, String> {
        val mime = vFmt?.sampleMimeType.orEmpty().lowercase()
        val codecs = vFmt?.codecs.orEmpty()
        val pidStr = ts?.videoPid?.let { "0x%04X (%d)".format(it, it) }
            ?: vFmt?.id?.takeIf { it.isNotBlank() }
            ?: "-"

        val formatVersion = when {
            mime.contains("hevc") || mime.contains("h265") -> "HEVC (ITU-T H.265 / ISO 23008-2)"
            mime.contains("avc") || mime.contains("h264") -> "AVC (ITU-T H.264 / MPEG-4 Part 10)"
            mime.contains("mpeg2") -> "MPEG-2 Video (Version 2)"
            mime.contains("mpeg") -> "MPEG-1 Video (Version 1)"
            mime.contains("av01") -> "AV1 (AOMedia Video 1)"
            mime.contains("vp9") -> "VP9"
            mime.contains("vp8") -> "VP8"
            mime.isNotBlank() -> mime.substringAfter("/").uppercase()
            else -> "-"
        }

        val profile = parseVideoProfile(mime, codecs, ts)
        val level = parseVideoLevel(mime, codecs, ts)
        val settings = when {
            mime.contains("avc") -> "CABAC / Ref Frames Adaptif"
            mime.contains("hevc") -> "SAO / WPP / Main Tier"
            mime.contains("mpeg2") -> "GOP Terstruktur / B-Frames"
            else -> if (codecs.isNotBlank()) codecs else "Standar"
        }
        val codecId = when {
            codecs.isNotBlank() -> codecs
            ts?.videoStreamType != null -> "0x%02X (%s)".format(ts.videoStreamType, tsStreamTypeLabel(ts.videoStreamType))
            mime.contains("avc") -> "avc1 / H.264"
            mime.contains("hevc") -> "hev1 / hvc1"
            mime.contains("mpeg2") -> "2 (MPEG-2)"
            mime.isNotBlank() -> mime
            else -> "-"
        }
        val bitrateMode = when {
            vFmt != null && vFmt.bitrate > 0 && vFmt.averageBitrate > 0 && vFmt.bitrate != vFmt.averageBitrate -> "VBR"
            vFmt != null && vFmt.bitrate > 0 -> "CBR / Terukur"
            ts?.videoBitrateMode != null -> ts.videoBitrateMode
            else -> "VBR Adaptif"
        }
        val dar = computeDar(width, height, vFmt?.pixelWidthHeightRatio ?: 1f)

        val colorInfo = vFmt?.colorInfo
        val colorSpace = when (colorInfo?.colorSpace) {
            C.COLOR_SPACE_BT601 -> "YUV (BT.601)"
            C.COLOR_SPACE_BT709 -> "YUV (BT.709)"
            C.COLOR_SPACE_BT2020 -> "YUV (BT.2020)"
            else -> if (width > 0) "YUV" else "-"
        }
        val chroma = when (ts?.chromaFormatIdc) {
            1 -> "4:2:0"
            2 -> "4:2:2"
            3 -> "4:4:4"
            else -> if (width > 0) "4:2:0" else "-"
        }
        val bitDepth = when {
            ts?.bitDepthLuma != null -> "${ts.bitDepthLuma} bits"
            codecs.contains("10", true) || profile.contains("10", true) -> "10 bits"
            colorInfo?.colorSpace == C.COLOR_SPACE_BT2020 -> "10 bits"
            width > 0 -> "8 bits"
            else -> "-"
        }
        val scanType = ts?.videoScanType ?: if (height > 0) "Progresif (Progressive)" else "-"
        val scanOrder = ts?.videoScanOrder ?: if (height > 0) "Progresif" else "-"

        val primaries = colorPrimariesLabel(colorInfo, width, height)
        val transfer = transferCharLabel(colorInfo, width, height)
        val matrix = matrixCoeffLabel(colorInfo, width, height)

        return mapOf(
            "pid" to pidStr,
            "version" to formatVersion,
            "profile" to profile,
            "level" to level,
            "settings" to settings,
            "codecId" to codecId,
            "bitrateMode" to bitrateMode,
            "dar" to dar,
            "colorSpace" to colorSpace,
            "chroma" to chroma,
            "bitDepth" to bitDepth,
            "scanType" to scanType,
            "scanOrder" to scanOrder,
            "primaries" to primaries,
            "transfer" to transfer,
            "matrix" to matrix
        )
    }

    @OptIn(UnstableApi::class)
    fun deriveAudioFields(
        aFmt: Format?,
        ts: ParsedTsElementaryMetadata?,
        channels: Int,
        sampleRate: Int
    ): Map<String, String> {
        val mime = aFmt?.sampleMimeType.orEmpty().lowercase()
        val codecs = aFmt?.codecs.orEmpty()
        val pidStr = ts?.audioPid?.let { "0x%04X (%d)".format(it, it) }
            ?: aFmt?.id?.takeIf { it.isNotBlank() }
            ?: "-"

        val formatInfo = when {
            mime.contains("eac3-joc") -> "Dolby Digital Plus with Dolby Atmos"
            mime.contains("ac4") -> "Dolby AC-4"
            mime.contains("eac3") -> "Enhanced AC-3 (Dolby Digital Plus)"
            mime.contains("ac3") -> "AC-3 (Dolby Digital)"
            mime.contains("mpeg-l2") -> "MPEG-1/2 Audio Layer II (MP2)"
            mime.contains("mpeg") && !mime.contains("mp4a") -> "MPEG Audio Layer III (MP3)"
            codecs.contains("mp4a.40.5", true) || codecs.contains("mp4a.40.29", true) -> "HE-AAC (High Efficiency AAC)"
            mime.contains("mp4a") || mime.contains("aac") -> "AAC-LC (Advanced Audio Coding Low Complexity)"
            mime.contains("vorbis") -> "OGG Vorbis"
            mime.contains("opus") -> "Opus Interactive Audio"
            mime.isNotBlank() -> mime.substringAfter("/").uppercase()
            else -> "-"
        }

        val formatVersion = when {
            ts?.mpegAudioVersion != null -> "${ts.mpegAudioVersion} (${ts.mpegAudioLayer.orEmpty()})".trim()
            mime.contains("mpeg-l2") -> "Version 1 / Layer II"
            mime.contains("aac") || mime.contains("mp4a") -> "Version 4 (MPEG-4 Audio)"
            mime.contains("eac3") -> "E-AC-3 (ATSC A/52 Annex E)"
            mime.contains("ac3") -> "AC-3 (ATSC A/52)"
            mime.contains("opus") -> "Opus 1.x (RFC 6716)"
            mime.contains("vorbis") -> "Vorbis I"
            else -> if (mime.isNotBlank()) mime.substringAfter("/").uppercase() else "-"
        }

        val muxingMode = ts?.audioMuxingMode ?: when {
            mime.contains("aac") -> "ADTS / ISO BMFF"
            mime.contains("vorbis") -> "Ogg / WebM Container"
            mime.contains("opus") -> "Ogg / Matroska / MPEG-TS"
            mime.isNotBlank() -> "Stream Paket Media3"
            else -> "-"
        }

        val codecId = when {
            codecs.isNotBlank() -> codecs
            ts?.audioStreamType != null -> "0x%02X (%s)".format(ts.audioStreamType, tsStreamTypeLabel(ts.audioStreamType))
            mime == MimeTypes.AUDIO_MPEG_L2 -> "3 / MP2"
            mime == MimeTypes.AUDIO_AC3 -> "129 (0x81) / AC-3"
            mime == MimeTypes.AUDIO_E_AC3 -> "135 (0x87) / E-AC-3"
            mime == MimeTypes.AUDIO_E_AC3_JOC -> "ec+3 / JOC"
            mime == MimeTypes.AUDIO_VORBIS -> "vorbis"
            mime == MimeTypes.AUDIO_OPUS -> "Opus"
            mime == MimeTypes.AUDIO_AAC -> "mp4a.40.2"
            mime.isNotBlank() -> mime
            else -> "-"
        }

        val bitrateMode = ts?.audioBitrateMode ?: when {
            mime.contains("ac3") || mime.contains("mpeg-l2") -> "CBR"
            mime.contains("opus") || mime.contains("vorbis") || mime.contains("aac") || mime.contains("mp4a") -> "VBR / Adaptif"
            else -> "Konstan / Adaptif"
        }

        val channelLayout = when (channels) {
            1 -> "C (Mono)"
            2 -> "L R (Stereo)"
            3 -> "L R LFE"
            4 -> "L R Ls Rs"
            5 -> "L R C Ls Rs"
            6 -> "L R C LFE Ls Rs (5.1)"
            8 -> "L R C LFE Ls Rs Lss Rss (7.1)"
            else -> if (channels > 0) "$channels channels" else "-"
        }

        val audioFps = when {
            ts?.audioFrameRateFps != null -> String.format("%.3f FPS", ts.audioFrameRateFps)
            sampleRate > 0 -> {
                val spf = when {
                    mime.contains("ac3") || mime.contains("eac3") -> 1536f
                    mime.contains("mpeg") -> 1152f
                    mime.contains("opus") -> (sampleRate / 50f) // 20 ms -> 50 FPS
                    else -> 1024f
                }
                String.format("%.3f FPS", sampleRate / spf)
            }
            else -> "-"
        }

        val compressionMode = when {
            mime.contains("flac") || mime.contains("alac") || mime.contains("raw") -> "Lossless"
            mime.isNotBlank() -> "Lossy"
            else -> "-"
        }

        val delayStr = ts?.audioPtsMinusVideoPtsMs?.let { d ->
            when {
                d == 0L -> "0 ms (Sinkron)"
                d > 0L -> "+$d ms"
                else -> "$d ms (abs ${abs(d)} ms)"
            }
        } ?: if (sampleRate > 0) "0 ms (Sinkron Media3)" else "-"

        return mapOf(
            "pid" to pidStr,
            "formatInfo" to formatInfo,
            "formatVersion" to formatVersion,
            "muxMode" to muxingMode,
            "codecId" to codecId,
            "bitrateMode" to bitrateMode,
            "layout" to channelLayout,
            "fps" to audioFps,
            "compression" to compressionMode,
            "delay" to delayStr
        )
    }

    private fun parseVideoProfile(mime: String, codecs: String, ts: ParsedTsElementaryMetadata?): String {
        val c = codecs.lowercase()
        return when {
            c.startsWith("avc1.64") || ts?.avcProfileIdc == 100 -> "High"
            c.startsWith("avc1.4d") || ts?.avcProfileIdc == 77 -> "Main"
            c.startsWith("avc1.42") || ts?.avcProfileIdc == 66 -> "Baseline / Constrained Baseline"
            ts?.hevcProfileIdc == 1 -> "Main"
            ts?.hevcProfileIdc == 2 -> "Main 10"
            mime.contains("hevc") -> if (c.contains(".2.")) "Main 10" else "Main"
            mime.contains("mpeg2") -> "Main"
            mime.contains("avc") -> "High / Main"
            else -> if (codecs.isNotBlank()) codecs else "Main"
        }
    }

    private fun parseVideoLevel(mime: String, codecs: String, ts: ParsedTsElementaryMetadata?): String {
        val hexPart = Regex("""avc1\.[0-9a-fA-F]{4}([0-9a-fA-F]{2})""").find(codecs)?.groupValues?.get(1)
        val avcLvl = hexPart?.toIntOrNull(16) ?: ts?.avcLevelIdc
        if (avcLvl != null && avcLvl > 0) {
            return "L%.1f".format(avcLvl / 10.0)
        }
        if (ts?.hevcLevelIdc != null && ts.hevcLevelIdc > 0) {
            return "L%.1f".format(ts.hevcLevelIdc / 30.0)
        }
        return when {
            mime.contains("mpeg2") -> "High / Main"
            else -> if (codecs.isNotBlank()) codecs else "Auto"
        }
    }

    private fun computeDar(w: Int, h: Int, par: Float): String {
        if (w <= 0 || h <= 0) return "-"
        val ratio = (w.toFloat() / h.toFloat()) * par.takeIf { it > 0f }.let { it ?: 1f }
        return when {
            abs(ratio - 16f / 9f) < 0.08f -> "16:9 (%.3f)".format(ratio)
            abs(ratio - 4f / 3f) < 0.08f -> "4:3 (%.3f)".format(ratio)
            abs(ratio - 21f / 9f) < 0.12f -> "21:9 (%.3f)".format(ratio)
            else -> "%.3f:1".format(ratio)
        }
    }

    @OptIn(UnstableApi::class)
    private fun colorPrimariesLabel(ci: ColorInfo?, w: Int, h: Int): String = when (ci?.colorSpace) {
        C.COLOR_SPACE_BT2020 -> "BT.2020"
        C.COLOR_SPACE_BT709 -> "BT.709"
        C.COLOR_SPACE_BT601 -> "BT.601 PAL / NTSC"
        else -> if (h >= 720 || w >= 1280) "BT.709" else if (h > 0) "BT.601" else "-"
    }

    @OptIn(UnstableApi::class)
    private fun transferCharLabel(ci: ColorInfo?, w: Int, h: Int): String = when (ci?.colorTransfer) {
        C.COLOR_TRANSFER_ST2084 -> "PQ (SMPTE ST 2084 / HDR10)"
        C.COLOR_TRANSFER_HLG -> "HLG (ARIB STD-B67)"
        C.COLOR_TRANSFER_SDR -> "BT.709 / SDR"
        else -> if (h >= 720 || w >= 1280) "BT.709" else if (h > 0) "BT.601" else "-"
    }

    @OptIn(UnstableApi::class)
    private fun matrixCoeffLabel(ci: ColorInfo?, w: Int, h: Int): String = when (ci?.colorSpace) {
        C.COLOR_SPACE_BT2020 -> "BT.2020 non-constant"
        C.COLOR_SPACE_BT709 -> "BT.709"
        C.COLOR_SPACE_BT601 -> "BT.601"
        else -> if (h >= 720 || w >= 1280) "BT.709" else if (h > 0) "BT.601" else "-"
    }

    private fun tsStreamTypeLabel(type: Int): String = when (type) {
        0x01 -> "MPEG-1 Video"
        0x02 -> "MPEG-2 Video"
        0x03 -> "MPEG-1 Audio (MP1/MP2)"
        0x04 -> "MPEG-2 Audio (MP2)"
        0x0F -> "AAC (ADTS)"
        0x11 -> "HE-AAC (LATM)"
        0x1B -> "H.264 / AVC"
        0x24 -> "H.265 / HEVC"
        0x81 -> "AC-3"
        0x87 -> "E-AC-3"
        else -> "Stream $type"
    }
}
