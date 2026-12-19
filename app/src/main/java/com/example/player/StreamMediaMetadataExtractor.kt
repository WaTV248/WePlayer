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
    val audioContentBitrateBps: Int? = null,
    val detectedSubtitleStandards: List<String> = emptyList()
)

object StreamMediaMetadataExtractor {

    fun snapSourceBroadcastFps(rawFps: Float): Float {
        if (!rawFps.isFinite() || rawFps <= 0f) return 0f
        val standards = floatArrayOf(23.976f, 24f, 25f, 29.97f, 30f, 50f, 59.94f, 59.97f, 60f)
        var bestStd = 0f
        var bestDiff = Float.MAX_VALUE
        for (std in standards) {
            val diff = abs(rawFps - std)
            if (diff < bestDiff) {
                bestDiff = diff
                bestStd = std
            }
        }
        return if (bestDiff <= 0.85f) bestStd else kotlin.math.round(rawFps * 100f) / 100f
    }

    fun formatFpsShort(fps: Float): String {
        if (!fps.isFinite() || fps <= 0f) return ""
        val roundedInt = kotlin.math.round(fps).toInt()
        return if (abs(fps - roundedInt) < 0.008f) {
            "$roundedInt"
        } else {
            String.format(java.util.Locale.US, "%.2f", fps).trimEnd('0').trimEnd('.')
        }
    }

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
        val detectedSubStandards = LinkedHashSet<String>()

        var firstVideoPts90k: Long? = null
        var lastVideoPts90k: Long? = null
        var videoEsBytesAccumulated = 0L
        var videoEsBytesAtLastPts = 0L
        val videoPtsSamples = ArrayList<Long>(64)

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

        // Assemble multi-packet PES video header buffer so SPS/VPS NALUs spanning 188B TS packets still parse cleanly
        val videoNalScratch = java.io.ByteArrayOutputStream(4096)
        var collectingVideoHeader = false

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
                        var hasDvbSub = false
                        var hasTeletext = false
                        var hasAribB24 = false
                        while (d + 2 <= descEnd) {
                            val tag = bytes[d].toInt() and 0xFF
                            val dLen = bytes[d + 1].toInt() and 0xFF
                            when (tag) {
                                0x56 -> hasTeletext = true
                                0x59 -> hasDvbSub = true
                                0x6A -> hasAc3 = true
                                0x7A -> hasEac3 = true
                                0x7F -> if (d + 2 < descEnd && (bytes[d + 2].toInt() and 0xFF) == 0x80) hasOpus = true
                                0xFD -> if (d + 3 < descEnd) {
                                    val compId = ((bytes[d + 2].toInt() and 0xFF) shl 8) or (bytes[d + 3].toInt() and 0xFF)
                                    if (compId == 0x0008 || compId == 0x0007 || compId == 0x0012) {
                                        hasAribB24 = true
                                    }
                                }
                                0x52 -> if (d + 2 < descEnd) {
                                    val cTag = bytes[d + 2].toInt() and 0xFF
                                    if (cTag in 0x30..0x37 || cTag == 0x87) {
                                        hasAribB24 = true
                                    }
                                }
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
                            0x59 -> {
                                detectedSubStandards.add("DVB Subtitle")
                            }
                            0x06 -> {
                                if (hasDvbSub) detectedSubStandards.add("DVB Subtitle")
                                if (hasTeletext) detectedSubStandards.add("Teletext")
                                if (hasAribB24) detectedSubStandards.add("ARIB STD-B24")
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
                        if (videoPtsSamples.size < 96) {
                            videoPtsSamples.add(pts)
                        }
                        if (firstVideoPts90k == null) {
                            firstVideoPts90k = pts
                            videoEsBytesAccumulated = 0L
                            videoEsBytesAtLastPts = 0L
                        } else {
                            val delta = ptsDiff90k(firstVideoPts90k, pts)
                            if (delta in 1L..2_700_000L) {
                                lastVideoPts90k = pts
                                videoEsBytesAtLastPts = videoEsBytesAccumulated
                            }
                        }
                    }
                    if (esStart < pktEnd && firstVideoPts90k != null) {
                        videoEsBytesAccumulated += (pktEnd - esStart).toLong()
                    }

                    // Parse previous assembled PES header bytes if needed
                    if (videoNalScratch.size() > 0 && videoFps == null) {
                        val assembled = videoNalScratch.toByteArray()
                        val info = parseVideoParameterSets(videoStreamType, assembled)
                        if (info.profile != null) {
                            if (videoStreamType == 0x1B) avcProfile = info.profile
                            if (videoStreamType == 0x24) hevcProfile = info.profile
                        }
                        if (info.level != null) {
                            if (videoStreamType == 0x1B) avcLevel = info.level
                            if (videoStreamType == 0x24) hevcLevel = info.level
                        }
                        if (info.bitDepth != null) bitDepthLuma = info.bitDepth
                        if (info.chromaIdc != null) chromaIdc = info.chromaIdc
                        if (info.scanType != null) scanType = info.scanType
                        if (info.scanOrder != null) scanOrder = info.scanOrder
                        if (info.fps != null) videoFps = info.fps
                    }
                    videoNalScratch.reset()
                    collectingVideoHeader = (videoFps == null || scanType == null) && esStart < pktEnd
                    if (collectingVideoHeader) {
                        videoNalScratch.write(bytes, esStart, minOf(pktEnd - esStart, 2048))
                    }
                } else if (!pusi && firstVideoPts90k != null && payloadStart < pktEnd) {
                    videoEsBytesAccumulated += (pktEnd - payloadStart).toLong()
                    if (collectingVideoHeader && videoNalScratch.size() < 3072) {
                        val remain = 3072 - videoNalScratch.size()
                        videoNalScratch.write(bytes, payloadStart, minOf(pktEnd - payloadStart, remain))
                    }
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
                        } else {
                            val delta = ptsDiff90k(firstAudioPts90k, pts)
                            if (delta in 1L..2_700_000L) {
                                lastAudioPts90k = pts
                                audioEsBytesAtLastPts = audioEsBytesAccumulated
                            }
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

        if (videoNalScratch.size() > 0 && videoFps == null) {
            val info = parseVideoParameterSets(videoStreamType, videoNalScratch.toByteArray())
            if (info.profile != null) {
                if (videoStreamType == 0x1B) avcProfile = info.profile
                if (videoStreamType == 0x24) hevcProfile = info.profile
            }
            if (info.level != null) {
                if (videoStreamType == 0x1B) avcLevel = info.level
                if (videoStreamType == 0x24) hevcLevel = info.level
            }
            if (info.bitDepth != null) bitDepthLuma = info.bitDepth
            if (info.chromaIdc != null) chromaIdc = info.chromaIdc
            if (info.scanType != null) scanType = info.scanType
            if (info.scanOrder != null) scanOrder = info.scanOrder
            if (info.fps != null) videoFps = info.fps
        }

        // Source-PTS cadence fallback when SPS/VPS VUI omits timing_info (purely derived from stream PTS timestamps)
        if (videoFps == null && videoPtsSamples.size >= 6) {
            videoFps = estimateSourceFpsFromPtsTimeline(videoPtsSamples)
        }

        val delayMs = if (firstVideoPts90k != null && firstAudioPts90k != null) {
            ptsSignedDiff90k(firstVideoPts90k, firstAudioPts90k) / 90L
        } else null

        // Content Bitrate = Video/Audio Elementary Stream payload bytes divided by PTS timeline duration
        val videoContentBitrateBps = if (firstVideoPts90k != null && lastVideoPts90k != null && videoEsBytesAtLastPts > 0L) {
            val deltaPts90k = ptsDiff90k(firstVideoPts90k, lastVideoPts90k)
            if (deltaPts90k >= 18_000L) {
                ((videoEsBytesAtLastPts * 8L * 90_000L) / deltaPts90k).toInt().takeIf { it in 50_000..120_000_000 }
            } else null
        } else null

        val audioContentBitrateBps = parsedMpegAudioBitrateBps ?: if (
            firstAudioPts90k != null && lastAudioPts90k != null && audioEsBytesAtLastPts > 0L
        ) {
            val deltaPts90k = ptsDiff90k(firstAudioPts90k, lastAudioPts90k)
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
            videoFrameRateFps = videoFps?.let { snapSourceBroadcastFps(it) },
            videoContentBitrateBps = videoContentBitrateBps,
            audioContentBitrateBps = audioContentBitrateBps,
            detectedSubtitleStandards = detectedSubStandards.toList()
        )
    }

    private data class ParsedVpsSpsInfo(
        val profile: Int? = null,
        val level: Int? = null,
        val bitDepth: Int? = null,
        val chromaIdc: Int? = null,
        val scanType: String? = null,
        val scanOrder: String? = null,
        val fps: Float? = null
    )

    private fun parseVideoParameterSets(streamType: Int?, esBytes: ByteArray): ParsedVpsSpsInfo {
        if (esBytes.size < 6) return ParsedVpsSpsInfo()
        val nalOffsets = ArrayList<Int>(16)
        var i = 0
        while (i + 3 < esBytes.size) {
            if (esBytes[i] == 0x00.toByte() && esBytes[i + 1] == 0x00.toByte()) {
                if (esBytes[i + 2] == 0x01.toByte()) {
                    nalOffsets.add(i + 3)
                    i += 3
                    continue
                } else if (i + 4 < esBytes.size && esBytes[i + 2] == 0x00.toByte() && esBytes[i + 3] == 0x01.toByte()) {
                    nalOffsets.add(i + 4)
                    i += 4
                    continue
                }
            }
            i++
        }
        if (nalOffsets.isEmpty()) return ParsedVpsSpsInfo()

        var profile: Int? = null
        var level: Int? = null
        var bitDepth: Int? = null
        var chromaIdc: Int? = null
        var scanType: String? = null
        var scanOrder: String? = null
        var fps: Float? = null

        for (idx in nalOffsets.indices) {
            val start = nalOffsets[idx]
            val end = if (idx + 1 < nalOffsets.size) {
                var e = nalOffsets[idx + 1] - 3
                if (e > start && esBytes[e - 1] == 0x00.toByte()) e--
                e
            } else {
                esBytes.size
            }
            if (end <= start + 1) continue

            when (streamType) {
                0x1B -> {
                    val nalType = esBytes[start].toInt() and 0x1F
                    if (nalType == 7) {
                        val parsed = parseAvcSps(esBytes, start + 1, end)
                        if (parsed.profile != null) profile = parsed.profile
                        if (parsed.level != null) level = parsed.level
                        if (parsed.bitDepth != null) bitDepth = parsed.bitDepth
                        if (parsed.chromaIdc != null) chromaIdc = parsed.chromaIdc
                        if (parsed.scanType != null) scanType = parsed.scanType
                        if (parsed.scanOrder != null) scanOrder = parsed.scanOrder
                        if (parsed.fps != null) fps = parsed.fps
                    }
                }
                0x24 -> {
                    val nalType = (esBytes[start].toInt() and 0x7E) ushr 1
                    if (nalType == 32) {
                        val vpsFps = parseHevcVpsTiming(esBytes, start + 2, end)
                        if (vpsFps != null && fps == null) fps = vpsFps
                    } else if (nalType == 33) {
                        val parsed = parseHevcSps(esBytes, start + 2, end)
                        if (parsed.profile != null) profile = parsed.profile
                        if (parsed.level != null) level = parsed.level
                        if (parsed.bitDepth != null) bitDepth = parsed.bitDepth
                        if (parsed.chromaIdc != null) chromaIdc = parsed.chromaIdc
                        if (parsed.scanType != null) scanType = parsed.scanType
                        if (parsed.scanOrder != null) scanOrder = parsed.scanOrder
                        if (parsed.fps != null) fps = parsed.fps
                    }
                }
                0x01, 0x02 -> {
                    val code = esBytes[start].toInt() and 0xFF
                    if (code == 0xB3 && start + 5 <= end && fps == null) {
                        fps = mpeg2FrameRate(esBytes[start + 4].toInt() and 0x0F)
                    } else if (code == 0xB5 && start + 3 <= end && ((esBytes[start + 1].toInt() and 0xF0) ushr 4) == 1) {
                        val extByte = esBytes[start + 2].toInt() and 0xFF
                        val progressiveSeq = (extByte and 0x08) != 0
                        scanType = if (progressiveSeq) "Progresif (Progressive)" else "Interlaced"
                        scanOrder = if (progressiveSeq) "Progresif" else "Top Field First"
                        chromaIdc = (extByte ushr 1) and 0x03
                        bitDepth = 8
                    }
                }
            }
        }
        return ParsedVpsSpsInfo(profile, level, bitDepth, chromaIdc, scanType, scanOrder, fps)
    }

    private fun parseAvcSps(src: ByteArray, start: Int, end: Int): ParsedVpsSpsInfo {
        val rbsp = unescapeRbsp(src, start, end)
        if (rbsp.size < 4) return ParsedVpsSpsInfo()
        return runCatching {
            val br = NalBitReader(rbsp)
            val profileIdc = br.readBits(8)
            br.skipBits(8) // constraint_set flags
            val levelIdc = br.readBits(8)
            br.readUe() // seq_parameter_set_id

            var chromaIdc = 1
            var bitDepth = 8
            if (profileIdc in intArrayOf(100, 110, 122, 244, 44, 83, 86, 118, 128, 138, 139, 134, 135)) {
                chromaIdc = br.readUe()
                if (chromaIdc == 3) {
                    br.skipBits(1) // separate_colour_plane_flag
                }
                bitDepth = 8 + br.readUe()
                br.readUe() // bit_depth_chroma_minus8
                br.skipBits(1) // qpprime_y_zero_transform_bypass_flag
                val seqScalingPresent = br.readBit()
                if (seqScalingPresent == 1) {
                    val count = if (chromaIdc != 3) 8 else 12
                    for (k in 0 until count) {
                        if (br.readBit() == 1) {
                            skipAvcScalingList(br, if (k < 6) 16 else 64)
                        }
                    }
                }
            }

            br.readUe() // log2_max_frame_num_minus4
            val picOrderCntType = br.readUe()
            if (picOrderCntType == 0) {
                br.readUe() // log2_max_pic_order_cnt_lsb_minus4
            } else if (picOrderCntType == 1) {
                br.skipBits(1) // delta_pic_order_always_zero_flag
                br.readSe() // offset_for_non_ref_pic
                br.readSe() // offset_for_top_to_bottom_field
                val numRef = br.readUe().coerceAtMost(255)
                repeat(numRef) { br.readSe() }
            }
            br.readUe() // max_num_ref_frames
            br.skipBits(1) // gaps_in_frame_num_value_allowed_flag
            br.readUe() // pic_width_in_mbs_minus1
            br.readUe() // pic_height_in_map_units_minus1

            val frameMbsOnlyFlag = br.readBit()
            var mbaff = 0
            if (frameMbsOnlyFlag == 0) {
                mbaff = br.readBit()
            }
            val scanType = if (frameMbsOnlyFlag == 1) "Progresif (Progressive)" else "Interlaced"
            val scanOrder = when {
                frameMbsOnlyFlag == 1 -> "Progresif"
                mbaff == 1 -> "MBAFF (Interlaced)"
                else -> "PAFF / Top Field First"
            }

            br.skipBits(1) // direct_8x8_inference_flag
            if (br.readBit() == 1) { // frame_cropping_flag
                br.readUe(); br.readUe(); br.readUe(); br.readUe()
            }

            var fps: Float? = null
            if (br.hasMoreBits() && br.readBit() == 1) { // vui_parameters_present_flag
                if (br.readBit() == 1) { // aspect_ratio_info_present_flag
                    val aspectIdc = br.readBits(8)
                    if (aspectIdc == 255) br.skipBits(32)
                }
                if (br.readBit() == 1) br.skipBits(1) // overscan_info_present_flag
                if (br.readBit() == 1) { // video_signal_type_present_flag
                    br.skipBits(4)
                    if (br.readBit() == 1) br.skipBits(24) // colour_description_present_flag
                }
                if (br.readBit() == 1) { // chroma_loc_info_present_flag
                    br.readUe(); br.readUe()
                }
                if (br.hasMoreBits() && br.readBit() == 1) { // timing_info_present_flag
                    val numUnitsInTick = br.readLongBits(32)
                    val timeScale = br.readLongBits(32)
                    if (numUnitsInTick > 0L && timeScale > 0L) {
                        val rawFps = (timeScale.toDouble() / (2.0 * numUnitsInTick.toDouble())).toFloat()
                        if (rawFps in 10f..120f) {
                            fps = snapSourceBroadcastFps(rawFps)
                        }
                    }
                }
            }
            ParsedVpsSpsInfo(
                profile = profileIdc,
                level = levelIdc,
                bitDepth = bitDepth,
                chromaIdc = chromaIdc,
                scanType = scanType,
                scanOrder = scanOrder,
                fps = fps
            )
        }.getOrElse { ParsedVpsSpsInfo() }
    }

    private fun parseHevcVpsTiming(src: ByteArray, start: Int, end: Int): Float? {
        val rbsp = unescapeRbsp(src, start, end)
        if (rbsp.size < 16) return null
        return runCatching {
            val br = NalBitReader(rbsp)
            br.skipBits(12) // vps_video_parameter_set_id(4), base_layer_internal(1), available(1), max_layers_minus1(6)
            val maxSubLayersMinus1 = br.readBits(3)
            br.skipBits(17) // temporal_id_nesting(1) + reserved(16)
            skipHevcProfileTierLevel(br, maxSubLayersMinus1)
            val subLayerOrdering = br.readBit()
            val startLayer = if (subLayerOrdering == 1) 0 else maxSubLayersMinus1
            for (k in startLayer..maxSubLayersMinus1) {
                br.readUe(); br.readUe(); br.readUe()
            }
            val maxLayerId = br.readBits(6)
            val numLayerSetsMinus1 = br.readUe().coerceAtMost(64)
            for (k in 1..numLayerSetsMinus1) {
                br.skipBits(maxLayerId + 1)
            }
            if (br.hasMoreBits() && br.readBit() == 1) { // vps_timing_info_present_flag
                val numUnits = br.readLongBits(32)
                val timeScale = br.readLongBits(32)
                if (numUnits > 0L && timeScale > 0L) {
                    val raw = (timeScale.toDouble() / numUnits.toDouble()).toFloat()
                    if (raw in 10f..120f) return snapSourceBroadcastFps(raw)
                }
            }
            null
        }.getOrNull()
    }

    private fun parseHevcSps(src: ByteArray, start: Int, end: Int): ParsedVpsSpsInfo {
        val rbsp = unescapeRbsp(src, start, end)
        if (rbsp.size < 12) return ParsedVpsSpsInfo()
        return runCatching {
            val br = NalBitReader(rbsp)
            br.skipBits(4) // sps_video_parameter_set_id
            val maxSubLayersMinus1 = br.readBits(3)
            br.skipBits(1) // sps_temporal_id_nesting_flag
            val (profileIdc, levelIdc, interlacedFlag, progressiveFlag) = skipHevcProfileTierLevel(br, maxSubLayersMinus1)
            br.readUe() // sps_seq_parameter_set_id
            val chromaIdc = br.readUe()
            if (chromaIdc == 3) br.skipBits(1)
            br.readUe() // pic_width_in_luma_samples
            br.readUe() // pic_height_in_luma_samples
            if (br.readBit() == 1) { // conformance_window_flag
                br.readUe(); br.readUe(); br.readUe(); br.readUe()
            }
            val bitDepth = 8 + br.readUe()
            br.readUe() // bit_depth_chroma_minus8
            val log2MaxPicOrderCntLsbMinus4 = br.readUe()
            val subLayerOrdering = br.readBit()
            val startLayer = if (subLayerOrdering == 1) 0 else maxSubLayersMinus1
            for (k in startLayer..maxSubLayersMinus1) {
                br.readUe(); br.readUe(); br.readUe()
            }
            br.readUe(); br.readUe(); br.readUe(); br.readUe(); br.readUe(); br.readUe()
            if (br.readBit() == 1 && br.readBit() == 1) { // scaling_list_enabled && scaling_list_data_present
                skipHevcScalingListData(br)
            }
            br.skipBits(2) // amp_enabled, sample_adaptive_offset_enabled
            if (br.readBit() == 1) { // pcm_enabled_flag
                br.skipBits(8)
                br.readUe(); br.readUe(); br.skipBits(1)
            }
            val numShortTermRps = br.readUe().coerceAtMost(64)
            skipHevcShortTermRpsList(br, numShortTermRps)
            if (br.readBit() == 1) { // long_term_ref_pics_present_flag
                val nLong = br.readUe().coerceAtMost(32)
                repeat(nLong) {
                    br.skipBits(log2MaxPicOrderCntLsbMinus4 + 4 + 1)
                }
            }
            br.skipBits(2) // sps_temporal_mvp_enabled_flag, strong_intra_smoothing_enabled_flag

            var fps: Float? = null
            if (br.hasMoreBits() && br.readBit() == 1) { // vui_parameters_present_flag
                if (br.readBit() == 1) {
                    val aspectIdc = br.readBits(8)
                    if (aspectIdc == 255) br.skipBits(32)
                }
                if (br.readBit() == 1) br.skipBits(1)
                if (br.readBit() == 1) {
                    br.skipBits(4)
                    if (br.readBit() == 1) br.skipBits(24)
                }
                if (br.readBit() == 1) {
                    br.readUe(); br.readUe()
                }
                br.skipBits(3) // neutral_chroma_indication, field_seq, frame_field_info_present
                if (br.readBit() == 1) { // default_display_window_flag
                    br.readUe(); br.readUe(); br.readUe(); br.readUe()
                }
                if (br.hasMoreBits() && br.readBit() == 1) { // vui_timing_info_present_flag
                    val numUnits = br.readLongBits(32)
                    val timeScale = br.readLongBits(32)
                    if (numUnits > 0L && timeScale > 0L) {
                        val raw = (timeScale.toDouble() / numUnits.toDouble()).toFloat()
                        if (raw in 10f..120f) fps = snapSourceBroadcastFps(raw)
                    }
                }
            }
            val scanType = when {
                interlacedFlag == 1 && progressiveFlag == 0 -> "Interlaced"
                progressiveFlag == 1 -> "Progresif (Progressive)"
                else -> null
            }
            val scanOrder = when {
                interlacedFlag == 1 && progressiveFlag == 0 -> "Field Interlaced"
                progressiveFlag == 1 -> "Progresif"
                else -> null
            }
            ParsedVpsSpsInfo(
                profile = profileIdc,
                level = levelIdc,
                bitDepth = bitDepth,
                chromaIdc = chromaIdc,
                scanType = scanType,
                scanOrder = scanOrder,
                fps = fps
            )
        }.getOrElse { ParsedVpsSpsInfo() }
    }

    private data class HevcPtlResult(
        val profileIdc: Int,
        val levelIdc: Int,
        val interlacedSourceFlag: Int,
        val progressiveSourceFlag: Int
    )

    private fun skipHevcProfileTierLevel(br: NalBitReader, maxSubLayersMinus1: Int): HevcPtlResult {
        br.skipBits(3) // profile_space(2), tier_flag(1)
        val profileIdc = br.readBits(5)
        br.skipBits(32) // general_profile_compatibility_flags
        val progressiveSourceFlag = br.readBit()
        val interlacedSourceFlag = br.readBit()
        br.skipBits(46) // rest of 48-bit general constraint flags
        val levelIdc = br.readBits(8)
        val subProfilePresent = BooleanArray(maxSubLayersMinus1)
        val subLevelPresent = BooleanArray(maxSubLayersMinus1)
        for (i in 0 until maxSubLayersMinus1) {
            subProfilePresent[i] = br.readBit() == 1
            subLevelPresent[i] = br.readBit() == 1
        }
        if (maxSubLayersMinus1 > 0) {
            for (i in maxSubLayersMinus1 until 8) {
                br.skipBits(2)
            }
        }
        for (i in 0 until maxSubLayersMinus1) {
            if (subProfilePresent[i]) br.skipBits(88)
            if (subLevelPresent[i]) br.skipBits(8)
        }
        return HevcPtlResult(profileIdc, levelIdc, interlacedSourceFlag, progressiveSourceFlag)
    }

    private fun skipHevcScalingListData(br: NalBitReader) {
        for (sizeId in 0 until 4) {
            val matrixCount = if (sizeId == 3) 2 else 6
            for (matrixId in 0 until matrixCount) {
                if (br.readBit() == 0) {
                    br.readUe()
                } else {
                    val coefNum = minOf(64, 1 shl (4 + (sizeId shl 1)))
                    if (sizeId > 1) br.readSe()
                    repeat(coefNum) { br.readSe() }
                }
            }
        }
    }

    private fun skipHevcShortTermRpsList(br: NalBitReader, numShortTermRps: Int) {
        var prevDeltaCount = 0
        for (stRpsIdx in 0 until numShortTermRps) {
            val interRefPicSetPredictionFlag = if (stRpsIdx != 0) br.readBit() else 0
            if (interRefPicSetPredictionFlag == 1) {
                if (stRpsIdx == numShortTermRps) br.readUe()
                br.skipBits(1)
                br.readUe()
                var nextCount = 0
                for (j in 0..prevDeltaCount) {
                    val used = br.readBit()
                    val useDelta = if (used == 0) br.readBit() else 1
                    if (used == 1 || useDelta == 1) nextCount++
                }
                prevDeltaCount = nextCount
            } else {
                val numNeg = br.readUe().coerceAtMost(32)
                val numPos = br.readUe().coerceAtMost(32)
                repeat(numNeg) { br.readUe(); br.skipBits(1) }
                repeat(numPos) { br.readUe(); br.skipBits(1) }
                prevDeltaCount = numNeg + numPos
            }
        }
    }

    private fun skipAvcScalingList(br: NalBitReader, size: Int) {
        var lastScale = 8
        var nextScale = 8
        for (j in 0 until size) {
            if (nextScale != 0) {
                val delta = br.readSe()
                nextScale = (lastScale + delta + 256) % 256
            }
            lastScale = if (nextScale == 0) lastScale else nextScale
        }
    }

    private fun unescapeRbsp(src: ByteArray, start: Int, end: Int): ByteArray {
        val out = ByteArray(end - start)
        var outLen = 0
        var zeros = 0
        for (i in start until end) {
            val b = src[i].toInt() and 0xFF
            if (zeros == 2 && b == 0x03) {
                zeros = 0
                continue
            }
            zeros = if (b == 0) zeros + 1 else 0
            out[outLen++] = b.toByte()
        }
        return if (outLen == out.size) out else out.copyOf(outLen)
    }

    private class NalBitReader(private val data: ByteArray) {
        private var byteOffset = 0
        private var bitOffset = 0

        fun hasMoreBits(): Boolean = byteOffset < data.size

        fun readBit(): Int {
            if (byteOffset >= data.size) throw IndexOutOfBoundsException("EOF RBSP")
            val v = (data[byteOffset].toInt() ushr (7 - bitOffset)) and 1
            bitOffset++
            if (bitOffset == 8) {
                bitOffset = 0
                byteOffset++
            }
            return v
        }

        fun readBits(count: Int): Int {
            var res = 0
            repeat(count) {
                res = (res shl 1) or readBit()
            }
            return res
        }

        fun readLongBits(count: Int): Long {
            var res = 0L
            repeat(count) {
                res = (res shl 1) or readBit().toLong()
            }
            return res
        }

        fun skipBits(count: Int) {
            val totalBits = byteOffset * 8 + bitOffset + count
            byteOffset = totalBits / 8
            bitOffset = totalBits % 8
        }

        fun readUe(): Int {
            var leadingZeros = 0
            while (readBit() == 0 && leadingZeros < 31) {
                leadingZeros++
            }
            return if (leadingZeros == 0) 0 else ((1 shl leadingZeros) - 1 + readBits(leadingZeros))
        }

        fun readSe(): Int {
            val codeNum = readUe()
            val sign = if ((codeNum and 1) == 1) 1 else -1
            return sign * ((codeNum + 1) ushr 1)
        }
    }

    private fun estimateSourceFpsFromPtsTimeline(samples: List<Long>): Float? {
        if (samples.size < 6) return null
        // Sort PTS samples mod-safe to neutralize B-frame reordering just like mpegts.js
        val base = samples.first()
        val relative = samples.map { ptsDiff90k(base, it) }.distinct().sorted()
        if (relative.size < 5) return null
        val deltas = ArrayList<Long>(relative.size)
        for (i in 1 until relative.size) {
            val d = relative[i] - relative[i - 1]
            if (d in 1_000L..6_000L) {
                deltas.add(d)
            }
        }
        if (deltas.size < 4) return null
        deltas.sort()
        val medianDelta = deltas[deltas.size / 2]
        if (medianDelta <= 0L) return null
        val rawFps = (90_000.0 / medianDelta.toDouble()).toFloat()
        if (rawFps !in 14f..120f) return null
        return snapSourceBroadcastFps(rawFps)
    }

    private fun ptsDiff90k(earlier: Long, later: Long): Long {
        val diff = later - earlier
        return if (diff >= 0L) diff else (diff + 0x200000000L)
    }

    private fun ptsSignedDiff90k(ref: Long, target: Long): Long {
        val raw = target - ref
        val wrap = 0x200000000L
        return when {
            raw > wrap / 2L -> raw - wrap
            raw < -wrap / 2L -> raw + wrap
            else -> raw
        }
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
