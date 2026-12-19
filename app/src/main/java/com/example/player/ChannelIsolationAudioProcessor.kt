package com.example.player

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import com.example.data.model.AudioChannelMode
import java.nio.ByteBuffer

/**
 * Real-time PCM AudioProcessor supporting Dual-Mono channel isolation:
 * - STEREO: pass-through (L -> L, R -> R)
 * - LEFT_ONLY: routes left channel to both speakers (L -> L, L -> R)
 * - RIGHT_ONLY: routes right channel to both speakers (R -> L, R -> R)
 */
@OptIn(UnstableApi::class)
class ChannelIsolationAudioProcessor : BaseAudioProcessor() {

    @Volatile
    var mode: AudioChannelMode = AudioChannelMode.STEREO

    override fun onConfigure(inputAudioFormat: AudioFormat): AudioFormat {
        if (inputAudioFormat.channelCount != 2) {
            return AudioFormat.NOT_SET
        }
        return when (inputAudioFormat.encoding) {
            C.ENCODING_PCM_16BIT, C.ENCODING_PCM_FLOAT -> inputAudioFormat
            else -> AudioFormat.NOT_SET
        }
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val remaining = inputBuffer.remaining()
        if (remaining <= 0) return

        val activeMode = mode
        if (activeMode == AudioChannelMode.STEREO || inputAudioFormat.channelCount != 2) {
            val out = replaceOutputBuffer(remaining)
            out.put(inputBuffer)
            out.flip()
            return
        }

        val frameBytes = if (inputAudioFormat.encoding == C.ENCODING_PCM_FLOAT) 8 else 4
        val usableBytes = (remaining / frameBytes) * frameBytes
        if (usableBytes <= 0) {
            inputBuffer.position(inputBuffer.limit())
            return
        }

        val out = replaceOutputBuffer(usableBytes)
        when (inputAudioFormat.encoding) {
            C.ENCODING_PCM_16BIT -> {
                while (inputBuffer.remaining() >= 4) {
                    val left = inputBuffer.short
                    val right = inputBuffer.short
                    val selected = if (activeMode == AudioChannelMode.LEFT_ONLY) left else right
                    out.putShort(selected)
                    out.putShort(selected)
                }
            }
            C.ENCODING_PCM_FLOAT -> {
                while (inputBuffer.remaining() >= 8) {
                    val left = inputBuffer.float
                    val right = inputBuffer.float
                    val selected = if (activeMode == AudioChannelMode.LEFT_ONLY) left else right
                    out.putFloat(selected)
                    out.putFloat(selected)
                }
            }
            else -> {
                out.put(inputBuffer)
            }
        }
        if (inputBuffer.hasRemaining()) {
            inputBuffer.position(inputBuffer.limit())
        }
        out.flip()
    }
}
