package com.example.player

import android.os.Handler
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.decoder.CryptoConfig
import androidx.media3.decoder.DecoderException
import androidx.media3.decoder.DecoderInputBuffer
import androidx.media3.decoder.SimpleDecoder
import androidx.media3.decoder.SimpleDecoderOutputBuffer
import androidx.media3.exoplayer.audio.AudioRendererEventListener
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DecoderAudioRenderer
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.pow

class Mp2DecoderException(message: String, cause: Throwable? = null) : DecoderException(message, cause)

/**
 * Pure-Kotlin ISO/IEC 11172-3 & 13818-3 MPEG-1/2 Audio Layer II (MP2) decoder
 * integrated as a Media3 DecoderAudioRenderer so MP2 streams play cleanly on all
 * Android phones/TVs/emulators even when MediaCodec lacks `audio/mpeg-L2`
 * (preventing `c2.android.mp3.decoder` Error 0xe crashes).
 */
@OptIn(UnstableApi::class)
class MpegLayer2AudioRenderer(
    eventHandler: Handler?,
    eventListener: AudioRendererEventListener?,
    audioSink: AudioSink
) : DecoderAudioRenderer<Mp2AudioDecoder>(eventHandler, eventListener, audioSink) {

    override fun getName(): String = "MpegLayer2AudioRenderer"

    override fun supportsFormatInternal(format: Format): Int {
        val mime = format.sampleMimeType ?: return C.FORMAT_UNSUPPORTED_TYPE
        return if (mime.equals(MimeTypes.AUDIO_MPEG_L2, ignoreCase = true) ||
            mime.equals("audio/mp2", ignoreCase = true)
        ) {
            C.FORMAT_HANDLED
        } else {
            C.FORMAT_UNSUPPORTED_TYPE
        }
    }

    override fun createDecoder(format: Format, cryptoConfig: CryptoConfig?): Mp2AudioDecoder {
        return Mp2AudioDecoder(
            initialChannels = format.channelCount.takeIf { it > 0 } ?: 2,
            initialSampleRate = format.sampleRate.takeIf { it > 0 } ?: 48000
        )
    }

    override fun getOutputFormat(decoder: Mp2AudioDecoder): Format {
        return Format.Builder()
            .setSampleMimeType(MimeTypes.AUDIO_RAW)
            .setChannelCount(decoder.outputChannels)
            .setSampleRate(decoder.outputSampleRate)
            .setPcmEncoding(C.ENCODING_PCM_16BIT)
            .build()
    }
}

@OptIn(UnstableApi::class)
class Mp2AudioDecoder(
    initialChannels: Int = 2,
    initialSampleRate: Int = 48000
) : SimpleDecoder<DecoderInputBuffer, SimpleDecoderOutputBuffer, Mp2DecoderException>(
    Array(16) { DecoderInputBuffer(DecoderInputBuffer.BUFFER_REPLACEMENT_MODE_NORMAL) },
    Array(16) { SimpleDecoderOutputBuffer { /* populated by createOutputBuffer() */ } }
) {
    @Volatile
    var outputChannels: Int = initialChannels.coerceIn(1, 2)
        private set

    @Volatile
    var outputSampleRate: Int = initialSampleRate.coerceAtLeast(8000)
        private set

    private val core = Mp2FrameDecoder()
    private val pendingBytes = ByteArray(16384)
    private var pendingLen = 0
    private var nextFramePtsUs = C.TIME_UNSET

    init {
        setInitialInputBufferSize(8192)
    }

    override fun getName(): String = "Mp2KotlinDecoder"

    override fun createInputBuffer(): DecoderInputBuffer =
        DecoderInputBuffer(DecoderInputBuffer.BUFFER_REPLACEMENT_MODE_NORMAL)

    override fun createOutputBuffer(): SimpleDecoderOutputBuffer =
        SimpleDecoderOutputBuffer { buffer -> releaseOutputBuffer(buffer) }

    override fun createUnexpectedDecodeException(error: Throwable): Mp2DecoderException =
        Mp2DecoderException("MP2 decode error", error)

    override fun decode(
        inputBuffer: DecoderInputBuffer,
        outputBuffer: SimpleDecoderOutputBuffer,
        reset: Boolean
    ): Mp2DecoderException? {
        if (reset) {
            pendingLen = 0
            nextFramePtsUs = C.TIME_UNSET
            core.resetFilterbank()
        }

        val data = inputBuffer.data ?: return null
        val incomingLen = data.remaining()
        if (incomingLen <= 0) return null

        val inputPtsUs = inputBuffer.timeUs
        nextFramePtsUs = resolveNextPtsUs(pendingLen, nextFramePtsUs, inputPtsUs)

        if (pendingLen + incomingLen > pendingBytes.size) {
            // Preserve the newest tail when buffer fills instead of wiping whole sync
            val keep = maxOf(0, pendingBytes.size - incomingLen)
            if (keep in 1 until pendingLen) {
                System.arraycopy(pendingBytes, pendingLen - keep, pendingBytes, 0, keep)
                pendingLen = keep
            } else {
                pendingLen = 0
            }
            nextFramePtsUs = inputPtsUs
        }
        val toRead = minOf(incomingLen, pendingBytes.size - pendingLen)
        data.get(pendingBytes, pendingLen, toRead)
        pendingLen += toRead

        val consumed = core.decodeAvailableFrames(pendingBytes, pendingLen)
        val decodedShorts = core.takeDecodedPcm()
        if (consumed > 0 && consumed <= pendingLen) {
            val rem = pendingLen - consumed
            if (rem > 0) {
                System.arraycopy(pendingBytes, consumed, pendingBytes, 0, rem)
            }
            pendingLen = rem
        }

        if (core.lastSampleRate > 0) outputSampleRate = core.lastSampleRate
        if (core.lastChannels > 0) outputChannels = core.lastChannels

        if (decodedShorts.isNotEmpty()) {
            val emitPtsUs = if (nextFramePtsUs != C.TIME_UNSET) nextFramePtsUs else inputPtsUs
            val chCount = outputChannels.coerceAtLeast(1)
            val sr = outputSampleRate.coerceAtLeast(8000)
            val sampleFrames = decodedShorts.size / chCount
            val durationUs = (sampleFrames.toLong() * 1_000_000L) / sr.toLong()
            if (emitPtsUs != C.TIME_UNSET && durationUs > 0L) {
                nextFramePtsUs = emitPtsUs + durationUs
            }

            val outBuf: ByteBuffer = outputBuffer.init(emitPtsUs, decodedShorts.size * 2)
            outBuf.order(ByteOrder.LITTLE_ENDIAN)
            val sb = outBuf.asShortBuffer()
            sb.put(decodedShorts)
            outBuf.position(0)
            outBuf.limit(decodedShorts.size * 2)
        } else {
            // Mark 0-byte placeholder shouldBeSkipped so AudioSink clock/PTS never drifts
            outputBuffer.init(inputPtsUs, 0).limit(0)
            outputBuffer.shouldBeSkipped = true
        }
        return null
    }

    companion object {
        const val PTS_RESYNC_THRESHOLD_US: Long = 45_000L

        fun resolveNextPtsUs(pendingLen: Int, currentNextPtsUs: Long, inputPtsUs: Long): Long {
            if (pendingLen == 0 || currentNextPtsUs == C.TIME_UNSET) {
                return inputPtsUs
            }
            if (inputPtsUs != C.TIME_UNSET && kotlin.math.abs(inputPtsUs - currentNextPtsUs) > PTS_RESYNC_THRESHOLD_US) {
                return inputPtsUs
            }
            return currentNextPtsUs
        }
    }
}

/**
 * Stateless/reusable ISO/IEC 11172-3 & 13818-3 Layer II frame decoder.
 * Exposed cleanly so JVM unit tests can verify MP2 header parsing, bit allocation,
 * dequantization, and 32-band polyphase synthesis filterbank directly.
 */
class Mp2FrameDecoder {

    var lastSampleRate: Int = 48000
        private set
    var lastChannels: Int = 2
        private set

    private val vBuf = Array(2) { FloatArray(1024) }
    private val vOffset = IntArray(2)
    private var pcmScratch = ShortArray(4608)
    private var pcmLen = 0

    // Subband samples for 1 frame = 36 time slots per subband (12 blocks * 3 granules)
    private val sbSamples = Array(2) { Array(32) { FloatArray(36) } }
    private val allocation = Array(2) { IntArray(32) }
    private val scfsi = Array(2) { IntArray(32) }
    private val scalefactors = Array(2) { Array(32) { IntArray(3) } }

    fun resetFilterbank() {
        vBuf[0].fill(0f)
        vBuf[1].fill(0f)
        vOffset[0] = 0
        vOffset[1] = 0
        pcmLen = 0
    }

    fun takeDecodedPcm(): ShortArray {
        val out = pcmScratch.copyOf(pcmLen)
        pcmLen = 0
        return out
    }

    /**
     * Decodes all complete Layer II frames in [bytes] (0 until [length]).
     * Returns number of bytes consumed from [bytes].
     */
    fun decodeAvailableFrames(bytes: ByteArray, length: Int): Int {
        var pos = 0
        while (pos + 4 <= length) {
            val b0 = bytes[pos].toInt() and 0xFF
            val b1 = bytes[pos + 1].toInt() and 0xFF
            if (b0 != 0xFF || (b1 and 0xE0) != 0xE0) {
                pos++
                continue
            }
            val header = parseHeader(bytes, pos)
            if (header == null) {
                pos++
                continue
            }
            if (pos + header.frameSize > length) {
                // Need more bytes for this frame
                break
            }
            decodeSingleFrame(bytes, pos, header)
            pos += header.frameSize
        }
        return pos
    }

    data class Mp2Header(
        val isLsf: Boolean,
        val hasCrc: Boolean,
        val bitrateKbps: Int,
        val sampleRate: Int,
        val padding: Int,
        val mode: Int,
        val bound: Int,
        val channels: Int,
        val frameSize: Int
    )

    fun parseHeader(bytes: ByteArray, offset: Int): Mp2Header? {
        if (offset + 4 > bytes.size) return null
        val b0 = bytes[offset].toInt() and 0xFF
        val b1 = bytes[offset + 1].toInt() and 0xFF
        val b2 = bytes[offset + 2].toInt() and 0xFF
        val b3 = bytes[offset + 3].toInt() and 0xFF
        if (b0 != 0xFF || (b1 and 0xE0) != 0xE0) return null

        val versionBits = (b1 ushr 3) and 0x03
        val layerBits = (b1 ushr 1) and 0x03
        if (versionBits == 1 || layerBits != 2) return null

        val hasCrc = (b1 and 0x01) == 0
        val bitrateIdx = (b2 ushr 4) and 0x0F
        val srIdx = (b2 ushr 2) and 0x03
        val padding = (b2 ushr 1) and 0x01
        if (bitrateIdx == 0 || bitrateIdx == 15 || srIdx == 3) return null

        val isLsf = versionBits != 3
        val bitrateKbps = if (isLsf) MP2_BITRATES_LSF[bitrateIdx] else MP2_BITRATES_MPEG1[bitrateIdx]
        val sampleRate = when (versionBits) {
            3 -> SAMPLE_RATES_MPEG1[srIdx]
            2 -> SAMPLE_RATES_MPEG1[srIdx] / 2
            else -> SAMPLE_RATES_MPEG1[srIdx] / 4
        }
        if (bitrateKbps <= 0 || sampleRate <= 0) return null

        val mode = (b3 ushr 6) and 0x03
        val modeExt = (b3 ushr 4) and 0x03
        val channels = if (mode == 3) 1 else 2
        val bound = if (mode == 1) ((modeExt + 1) * 4).coerceAtMost(32) else 32
        val frameSize = (144 * bitrateKbps * 1000) / sampleRate + padding
        if (frameSize < 8) return null

        return Mp2Header(
            isLsf = isLsf,
            hasCrc = hasCrc,
            bitrateKbps = bitrateKbps,
            sampleRate = sampleRate,
            padding = padding,
            mode = mode,
            bound = bound,
            channels = channels,
            frameSize = frameSize
        )
    }

    private fun decodeSingleFrame(bytes: ByteArray, offset: Int, hdr: Mp2Header) {
        lastSampleRate = hdr.sampleRate
        lastChannels = hdr.channels

        val bitsStart = (offset + 4 + if (hdr.hasCrc) 2 else 0) * 8
        val frameEndBit = (offset + hdr.frameSize) * 8
        val reader = BitReader(bytes, bitsStart, frameEndBit)

        val table = selectTable(hdr)
        val nch = hdr.channels
        val bound = hdr.bound.coerceAtMost(table.sblimit)

        // 1. Read bit allocation
        allocation[0].fill(0)
        allocation[1].fill(0)
        for (sb in 0 until table.sblimit) {
            val nbal = table.nbal(sb)
            if (sb < bound) {
                for (ch in 0 until nch) {
                    allocation[ch][sb] = reader.readBits(nbal)
                }
            } else {
                val v = reader.readBits(nbal)
                allocation[0][sb] = v
                if (nch > 1) allocation[1][sb] = v
            }
        }

        // 2. Read scfsi (2 bits per active subband per channel)
        for (sb in 0 until table.sblimit) {
            for (ch in 0 until nch) {
                scfsi[ch][sb] = if (allocation[ch][sb] != 0) reader.readBits(2) else 0
            }
        }

        // 3. Read scale factors (6 bits each)
        for (sb in 0 until table.sblimit) {
            for (ch in 0 until nch) {
                if (allocation[ch][sb] != 0) {
                    when (scfsi[ch][sb]) {
                        0 -> {
                            scalefactors[ch][sb][0] = reader.readBits(6)
                            scalefactors[ch][sb][1] = reader.readBits(6)
                            scalefactors[ch][sb][2] = reader.readBits(6)
                        }
                        1 -> {
                            val s0 = reader.readBits(6)
                            val s2 = reader.readBits(6)
                            scalefactors[ch][sb][0] = s0
                            scalefactors[ch][sb][1] = s0
                            scalefactors[ch][sb][2] = s2
                        }
                        2 -> {
                            val s0 = reader.readBits(6)
                            scalefactors[ch][sb][0] = s0
                            scalefactors[ch][sb][1] = s0
                            scalefactors[ch][sb][2] = s0
                        }
                        else -> {
                            val s0 = reader.readBits(6)
                            val s1 = reader.readBits(6)
                            scalefactors[ch][sb][0] = s0
                            scalefactors[ch][sb][1] = s1
                            scalefactors[ch][sb][2] = s1
                        }
                    }
                }
            }
        }

        // Clear unused subbands
        for (ch in 0 until nch) {
            for (sb in table.sblimit until 32) {
                sbSamples[ch][sb].fill(0f)
            }
        }

        // 4. Read & dequantize 12 blocks (each block has 3 granules -> 36 samples per subband)
        for (grGroup in 0 until 12) {
            val part = grGroup / 4 // 0, 1, 2 -> selects scale factor index
            val baseSample = grGroup * 3

            for (sb in 0 until table.sblimit) {
                if (sb < bound) {
                    for (ch in 0 until nch) {
                        val allocIdx = allocation[ch][sb]
                        if (allocIdx == 0) {
                            sbSamples[ch][sb][baseSample] = 0f
                            sbSamples[ch][sb][baseSample + 1] = 0f
                            sbSamples[ch][sb][baseSample + 2] = 0f
                        } else {
                            val q = table.quantizer(sb, allocIdx)
                            val sf = SCALEFACTOR_TABLE[scalefactors[ch][sb][part].coerceIn(0, 62)]
                            readAndDequantize3(reader, q, sf, sbSamples[ch][sb], baseSample)
                        }
                    }
                } else {
                    val allocIdx = allocation[0][sb]
                    if (allocIdx == 0) {
                        for (ch in 0 until nch) {
                            sbSamples[ch][sb][baseSample] = 0f
                            sbSamples[ch][sb][baseSample + 1] = 0f
                            sbSamples[ch][sb][baseSample + 2] = 0f
                        }
                    } else {
                        val q = table.quantizer(sb, allocIdx)
                        readRaw3(reader, q, tmpTriplet)
                        val sf0 = SCALEFACTOR_TABLE[scalefactors[0][sb][part].coerceIn(0, 62)]
                        val sf1 = if (nch > 1) SCALEFACTOR_TABLE[scalefactors[1][sb][part].coerceIn(0, 62)] else sf0
                        for (k in 0..2) {
                            val norm = dequantValue(tmpTriplet[k], q.nlevels)
                            sbSamples[0][sb][baseSample + k] = norm * sf0
                            if (nch > 1) {
                                sbSamples[1][sb][baseSample + k] = norm * sf1
                            }
                        }
                    }
                }
            }
        }

        // 5. Polyphase synthesis filterbank -> 1152 PCM samples per channel
        val neededSamples = 1152 * nch
        if (pcmLen + neededSamples > pcmScratch.size) {
            pcmScratch = pcmScratch.copyOf(maxOf(pcmScratch.size * 2, pcmLen + neededSamples))
        }

        val bandIn = FloatArray(32)
        val bandOut0 = FloatArray(32)
        val bandOut1 = FloatArray(32)
        for (t in 0 until 36) {
            for (sb in 0 until 32) bandIn[sb] = sbSamples[0][sb][t]
            synthesize32(ch = 0, subband = bandIn, pcmOut = bandOut0)

            if (nch == 2) {
                for (sb in 0 until 32) bandIn[sb] = sbSamples[1][sb][t]
                synthesize32(ch = 1, subband = bandIn, pcmOut = bandOut1)
            }

            for (j in 0 until 32) {
                val s0 = (bandOut0[j] * 32767.0f).toInt().coerceIn(-32768, 32767).toShort()
                pcmScratch[pcmLen++] = s0
                if (nch == 2) {
                    val s1 = (bandOut1[j] * 32767.0f).toInt().coerceIn(-32768, 32767).toShort()
                    pcmScratch[pcmLen++] = s1
                }
            }
        }
    }

    private val tmpTriplet = IntArray(3)
    private val synthU = FloatArray(512)

    private fun synthesize32(ch: Int, subband: FloatArray, pcmOut: FloatArray) {
        val v = vBuf[ch]
        val off = (vOffset[ch] - 64) and 1023
        vOffset[ch] = off

        // Matrixing: N[i][k] * subband[k]
        for (i in 0 until 64) {
            var sum = 0f
            val row = SYNTH_COS_MATRIX[i]
            for (k in 0 until 32) {
                sum += row[k] * subband[k]
            }
            v[(off + i) and 1023] = sum
        }

        // Vector U[0..511]
        for (i in 0 until 8) {
            val uBase = i shl 6
            val vBase = off + (i shl 7)
            for (j in 0 until 32) {
                synthU[uBase + j] = v[(vBase + j) and 1023]
                synthU[uBase + 32 + j] = v[(vBase + 96 + j) and 1023]
            }
        }

        // Window & accumulate 32 PCM samples
        for (j in 0 until 32) {
            var sum = 0f
            var idx = j
            for (i in 0 until 16) {
                sum += synthU[idx] * SYNTH_WINDOW[idx]
                idx += 32
            }
            pcmOut[j] = sum
        }
    }

    private fun readAndDequantize3(
        reader: BitReader,
        q: QuantSpec,
        sf: Float,
        dest: FloatArray,
        baseIdx: Int
    ) {
        readRaw3(reader, q, tmpTriplet)
        dest[baseIdx] = dequantValue(tmpTriplet[0], q.nlevels) * sf
        dest[baseIdx + 1] = dequantValue(tmpTriplet[1], q.nlevels) * sf
        dest[baseIdx + 2] = dequantValue(tmpTriplet[2], q.nlevels) * sf
    }

    private fun readRaw3(reader: BitReader, q: QuantSpec, out: IntArray) {
        if (q.grouped) {
            val code = reader.readBits(q.bits)
            val nl = q.nlevels
            out[0] = code % nl
            out[1] = (code / nl) % nl
            out[2] = (code / (nl * nl)) % nl
        } else {
            out[0] = reader.readBits(q.bits)
            out[1] = reader.readBits(q.bits)
            out[2] = reader.readBits(q.bits)
        }
    }

    private fun dequantValue(raw: Int, nlevels: Int): Float {
        val clamped = raw.coerceIn(0, nlevels - 1)
        return (2.0 * clamped - (nlevels - 1)).toFloat() / nlevels.toFloat()
    }

    private class BitReader(
        private val bytes: ByteArray,
        private var bitPos: Int,
        private val endBit: Int
    ) {
        fun readBits(count: Int): Int {
            if (count <= 0) return 0
            if (bitPos + count > endBit) {
                bitPos = endBit
                return 0
            }
            var result = 0
            var rem = count
            while (rem > 0) {
                val byteIdx = bitPos ushr 3
                val bitInByte = bitPos and 7
                val take = minOf(rem, 8 - bitInByte)
                val shift = 8 - bitInByte - take
                val mask = (1 shl take) - 1
                val bits = (bytes[byteIdx].toInt() ushr shift) and mask
                result = (result shl take) or bits
                bitPos += take
                rem -= take
            }
            return result
        }
    }

    private data class QuantSpec(
        val nlevels: Int,
        val bits: Int,
        val grouped: Boolean
    )

    private class AllocTable(
        val sblimit: Int,
        private val nbalForSb: (Int) -> Int,
        private val levelsForSb: (Int) -> IntArray
    ) {
        fun nbal(sb: Int): Int = nbalForSb(sb)
        fun quantizer(sb: Int, allocIdx: Int): QuantSpec {
            val levelsArr = levelsForSb(sb)
            val nl = levelsArr.getOrElse(allocIdx) { 65535 }
            return when (nl) {
                3 -> QuantSpec(3, 5, true)
                5 -> QuantSpec(5, 7, true)
                9 -> QuantSpec(9, 10, true)
                else -> {
                    val b = 32 - Integer.numberOfLeadingZeros(nl)
                    QuantSpec(nl, b, false)
                }
            }
        }
    }

    private fun selectTable(hdr: Mp2Header): AllocTable {
        if (hdr.isLsf) return TABLE_LSF_B1
        val brPerCh = if (hdr.mode == 3) hdr.bitrateKbps else hdr.bitrateKbps / 2
        return when {
            brPerCh <= 48 && hdr.sampleRate == 32000 -> TABLE_B2D
            brPerCh <= 48 -> TABLE_B2C
            hdr.sampleRate != 44100 -> TABLE_B2A
            brPerCh <= 80 -> TABLE_B2A
            else -> TABLE_B2B
        }
    }

    companion object {
        private val SAMPLE_RATES_MPEG1 = intArrayOf(44100, 48000, 32000)
        private val MP2_BITRATES_MPEG1 = intArrayOf(0, 32, 48, 56, 64, 80, 96, 112, 128, 160, 192, 224, 256, 320, 384)
        private val MP2_BITRATES_LSF = intArrayOf(0, 8, 16, 24, 32, 40, 48, 56, 64, 80, 96, 112, 128, 144, 160)

        private val LEVELS_SB0_2 = intArrayOf(
            0, 3, 7, 15, 31, 63, 127, 255, 511, 1023, 2047, 4095, 8191, 16383, 32767, 65535
        )
        private val LEVELS_NBAL4 = intArrayOf(
            0, 3, 5, 7, 9, 15, 31, 63, 127, 255, 511, 1023, 2047, 4095, 8191, 65535
        )
        private val LEVELS_NBAL3 = intArrayOf(0, 3, 5, 7, 9, 15, 31, 65535)
        private val LEVELS_NBAL2 = intArrayOf(0, 3, 5, 65535)

        private val TABLE_B2A = AllocTable(
            sblimit = 27,
            nbalForSb = { sb -> if (sb < 11) 4 else if (sb < 23) 3 else 2 },
            levelsForSb = { sb ->
                when {
                    sb < 3 -> LEVELS_SB0_2
                    sb < 11 -> LEVELS_NBAL4
                    sb < 23 -> LEVELS_NBAL3
                    else -> LEVELS_NBAL2
                }
            }
        )

        private val TABLE_B2B = AllocTable(
            sblimit = 30,
            nbalForSb = { sb -> if (sb < 11) 4 else if (sb < 23) 3 else 2 },
            levelsForSb = { sb ->
                when {
                    sb < 3 -> LEVELS_SB0_2
                    sb < 11 -> LEVELS_NBAL4
                    sb < 23 -> LEVELS_NBAL3
                    else -> LEVELS_NBAL2
                }
            }
        )

        private val TABLE_B2C = AllocTable(
            sblimit = 8,
            nbalForSb = { sb -> if (sb < 2) 4 else 3 },
            levelsForSb = { sb -> if (sb < 2) LEVELS_NBAL4 else LEVELS_NBAL3 }
        )

        private val TABLE_B2D = AllocTable(
            sblimit = 12,
            nbalForSb = { sb -> if (sb < 2) 4 else 3 },
            levelsForSb = { sb -> if (sb < 2) LEVELS_NBAL4 else LEVELS_NBAL3 }
        )

        private val TABLE_LSF_B1 = AllocTable(
            sblimit = 30,
            nbalForSb = { sb -> if (sb < 4) 4 else if (sb < 11) 3 else 2 },
            levelsForSb = { sb ->
                when {
                    sb < 4 -> LEVELS_NBAL4
                    sb < 11 -> LEVELS_NBAL3
                    else -> LEVELS_NBAL2
                }
            }
        )

        private val SCALEFACTOR_TABLE = FloatArray(63) { idx ->
            2.0.pow(1.0 - idx / 3.0).toFloat()
        }

        private val SYNTH_COS_MATRIX = Array(64) { i ->
            FloatArray(32) { k ->
                cos((16 + i) * (2 * k + 1) * PI / 64.0).toFloat()
            }
        }

        // ISO/IEC 11172-3 Annex B Table B.3 32-band synthesis filterbank prototype window D[0..511].
        // Cutoff is 1/64 of sample rate; odd 64-sample subblocks negate so polyphase sum matches cos((16+j)*pi/64 - j*pi/64) = 1/sqrt(2) across all j = 0..31.
        private val SYNTH_WINDOW = FloatArray(512) { n ->
            if (n == 0) 0f else {
                val x = (n - 256).toDouble() / 64.0
                val sinc = if (kotlin.math.abs(x) < 1e-9) 1.0 else kotlin.math.sin(PI * x) / (PI * x)
                val w = 0.54 - 0.46 * cos(2.0 * PI * n / 512.0)
                val blockSign = if (((n ushr 6) and 1) == 1) -1.0 else 1.0
                (sinc * w * blockSign).toFloat()
            }
        }
    }
}
