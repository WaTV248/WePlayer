package com.example.player

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import com.example.data.model.AspectRatioMode
import com.example.data.model.AudioTrackInfo
import com.example.data.model.DecoderAccelerationMode
import com.example.data.model.DeinterlaceMode
import com.example.data.model.StreamBufferSizeMode
import com.example.data.model.SubtitleTrackInfo
import com.example.data.model.VideoTrackInfo
import org.videolan.libvlc.LibVLC
import org.videolan.libvlc.Media
import org.videolan.libvlc.MediaPlayer as VlcMediaPlayer
import org.videolan.libvlc.interfaces.IMedia
import org.videolan.libvlc.util.VLCVideoLayout

data class VlcTelemetrySnapshot(
    val width: Int = 0,
    val height: Int = 0,
    val frameRate: Float = 0f,
    val videoCodec: String = "-",
    val videoBitrateBps: Int = 0,
    val audioCodec: String = "-",
    val audioBitrateBps: Int = 0,
    val audioChannels: Int = 0,
    val audioSampleRate: Int = 0,
    val videoTracks: List<VideoTrackInfo> = emptyList(),
    val audioTracks: List<AudioTrackInfo> = emptyList(),
    val subtitleTracks: List<SubtitleTrackInfo> = emptyList(),
    val isHardwareAccelerated: Boolean = true
)

class LibVlcPlayerAdapter(
    private val context: Context,
    private val onBufferingChanged: (Boolean, Int?) -> Unit,
    private val onPlayingChanged: (Boolean) -> Unit,
    private val onTelemetryUpdated: (VlcTelemetrySnapshot) -> Unit,
    private val onError: (String) -> Unit,
    private val onEndReached: () -> Unit
) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private var libVlc: LibVLC? = null
    private var vlcPlayer: VlcMediaPlayer? = null
    private var currentMedia: Media? = null
    private var attachedLayout: VLCVideoLayout? = null
    private var currentAspectRatio: AspectRatioMode = AspectRatioMode.FIT
    private var currentUseHw: Boolean = true
    private var currentIsLive: Boolean = true
    private var currentMuted: Boolean = false
    private var lastWidth: Int = 0
    private var lastHeight: Int = 0

    fun start(
        url: String,
        headers: Map<String, String>,
        accelMode: DecoderAccelerationMode,
        deinterlaceMode: DeinterlaceMode,
        bufferMode: StreamBufferSizeMode,
        useDeviceBuiltInHardware: Boolean,
        aspectRatio: AspectRatioMode,
        isLiveStream: Boolean
    ) {
        stopAndRelease(detachViewOnly = false)
        currentAspectRatio = aspectRatio
        currentIsLive = isLiveStream

        val useHw = useDeviceBuiltInHardware || accelMode != DecoderAccelerationMode.SOFTWARE
        currentUseHw = useHw
        val cachingMs = bufferMode.playbackMs.coerceIn(1000, 6000)
        val userAgent = headers.entries
            .firstOrNull { it.key.equals("User-Agent", ignoreCase = true) }
            ?.value
            ?.takeIf { it.isNotBlank() }
            ?: StreamResolver.DEFAULT_BROWSER_UA
        val referer = headers.entries
            .firstOrNull { it.key.equals("Referer", ignoreCase = true) }
            ?.value
            ?.takeIf { it.isNotBlank() }
            .orEmpty()

        val options = arrayListOf(
            "--network-caching=$cachingMs",
            "--live-caching=$cachingMs",
            "--http-reconnect",
            "--clock-jitter=0",
            "--clock-synchro=0",
            "--http-user-agent=$userAgent",
            "--aout=opensles"
        ).apply {
            when (deinterlaceMode) {
                DeinterlaceMode.OFF -> add("--deinterlace=0")
                DeinterlaceMode.ON -> {
                    add("--deinterlace=1")
                    add("--deinterlace-mode=yadif2x")
                }
                DeinterlaceMode.AUTO -> {
                    add("--deinterlace=-1")
                    add("--deinterlace-mode=yadif2x")
                }
            }
            if (useHw) {
                add("--codec=mediacodec_ndk,mediacodec_jni,all")
            } else {
                add("--codec=avcodec,all")
            }
        }

        val vlc = LibVLC(context, options)
        val player = VlcMediaPlayer(vlc)
        libVlc = vlc
        vlcPlayer = player

        val media = Media(vlc, Uri.parse(url)).apply {
            setHWDecoderEnabled(useHw, useHw && accelMode == DecoderAccelerationMode.HARDWARE_PLUS)
            addOption(":network-caching=$cachingMs")
            addOption(":live-caching=$cachingMs")
            addOption(":http-user-agent=$userAgent")
            if (referer.isNotBlank()) {
                addOption(":http-referrer=$referer")
            }
        }
        currentMedia = media

        player.setEventListener { event ->
            mainHandler.post {
                if (vlcPlayer !== player) return@post
                when (event.type) {
                    VlcMediaPlayer.Event.Buffering -> {
                        val pct = event.buffering.toInt().coerceIn(0, 100)
                        onBufferingChanged(pct < 100, pct)
                        if (pct >= 100) {
                            emitTelemetrySnapshot(player)
                        }
                    }
                    VlcMediaPlayer.Event.Playing -> {
                        onBufferingChanged(false, 100)
                        onPlayingChanged(true)
                        if (currentMuted) player.volume = 0 else player.volume = 100
                        applyAspectRatio(aspectRatio)
                        emitTelemetrySnapshot(player)
                    }
                    VlcMediaPlayer.Event.Paused -> {
                        onPlayingChanged(false)
                    }
                    VlcMediaPlayer.Event.Stopped -> {
                        onPlayingChanged(false)
                    }
                    VlcMediaPlayer.Event.Vout,
                    VlcMediaPlayer.Event.ESAdded,
                    VlcMediaPlayer.Event.ESSelected -> {
                        emitTelemetrySnapshot(player)
                    }
                    VlcMediaPlayer.Event.EncounteredError -> {
                        onBufferingChanged(false, null)
                        onPlayingChanged(false)
                        onError("LibVLC gagal memutar stream ini")
                    }
                    VlcMediaPlayer.Event.EndReached -> {
                        onPlayingChanged(false)
                        onEndReached()
                    }
                }
            }
        }

        player.videoTrackCallbackCompatibility()
        attachedLayout?.let { layout ->
            runCatching {
                player.attachViews(layout, null, true, false)
                applyScaleTypeToPlayer(player, currentAspectRatio)
            }
        }

        player.media = media
        media.release()
        player.play()
    }

    private fun VlcMediaPlayer.videoTrackCallbackCompatibility() {
        runCatching {
            setVideoTrackEnabled(true)
        }
    }

    fun attachLayout(layout: VLCVideoLayout?, aspectRatio: AspectRatioMode) {
        currentAspectRatio = aspectRatio
        val player = vlcPlayer
        if (layout == null) {
            if (attachedLayout != null && player != null) {
                runCatching { player.detachViews() }
            }
            attachedLayout = null
            return
        }
        if (attachedLayout === layout && player != null) {
            applyScaleTypeToPlayer(player, aspectRatio)
            return
        }
        if (attachedLayout != null && player != null) {
            runCatching { player.detachViews() }
        }
        attachedLayout = layout
        if (player != null) {
            runCatching {
                player.attachViews(layout, null, true, false)
                applyScaleTypeToPlayer(player, aspectRatio)
            }
        }
    }

    fun applyAspectRatio(aspectRatio: AspectRatioMode) {
        currentAspectRatio = aspectRatio
        vlcPlayer?.let { applyScaleTypeToPlayer(it, aspectRatio) }
    }

    private fun applyScaleTypeToPlayer(player: VlcMediaPlayer, aspectRatio: AspectRatioMode) {
        val scale = when (aspectRatio) {
            AspectRatioMode.FIT -> VlcMediaPlayer.ScaleType.SURFACE_BEST_FIT
            AspectRatioMode.FILL -> VlcMediaPlayer.ScaleType.SURFACE_FILL
            AspectRatioMode.ZOOM -> VlcMediaPlayer.ScaleType.SURFACE_FIT_SCREEN
            AspectRatioMode.RATIO_16_9 -> VlcMediaPlayer.ScaleType.SURFACE_16_9
            AspectRatioMode.RATIO_4_3 -> VlcMediaPlayer.ScaleType.SURFACE_4_3
            AspectRatioMode.ORIGINAL -> VlcMediaPlayer.ScaleType.SURFACE_ORIGINAL
        }
        runCatching { player.videoScale = scale }
    }

    fun setMuted(muted: Boolean) {
        currentMuted = muted
        runCatching { vlcPlayer?.volume = if (muted) 0 else 100 }
    }

    fun togglePlayPause(): Boolean {
        val p = vlcPlayer ?: return false
        return if (p.isPlaying) {
            p.pause()
            onPlayingChanged(false)
            false
        } else {
            p.play()
            onPlayingChanged(true)
            true
        }
    }

    fun selectVideoTrack(info: VideoTrackInfo?) {
        val p = vlcPlayer ?: return
        runCatching {
            val targetId = info?.trackIndex ?: -1
            p.setVideoTrack(targetId)
            emitTelemetrySnapshot(p)
        }
    }

    fun selectAudioTrack(info: AudioTrackInfo) {
        val p = vlcPlayer ?: return
        runCatching {
            p.setAudioTrack(info.trackIndex)
            emitTelemetrySnapshot(p)
        }
    }

    fun selectSubtitleTrack(info: SubtitleTrackInfo?) {
        val p = vlcPlayer ?: return
        runCatching {
            p.setSpuTrack(info?.trackIndex ?: -1)
            emitTelemetrySnapshot(p)
        }
    }

    fun pollTelemetry() {
        vlcPlayer?.let { emitTelemetrySnapshot(it) }
    }

    private fun emitTelemetrySnapshot(player: VlcMediaPlayer) {
        val media = runCatching { player.media }.getOrNull()
        try {
            val rawVideoDescs = runCatching { player.videoTracks?.toList().orEmpty() }.getOrDefault(emptyList())
            val rawAudioDescs = runCatching { player.audioTracks?.toList().orEmpty() }.getOrDefault(emptyList())
            val rawSpuDescs = runCatching { player.spuTracks?.toList().orEmpty() }.getOrDefault(emptyList())

            val selectedVideoId = runCatching { player.videoTrack }.getOrDefault(-1)
            val selectedAudioId = runCatching { player.audioTrack }.getOrDefault(-1)
            val selectedSpuId = runCatching { player.spuTrack }.getOrDefault(-1)

            val mediaVideoTracks = mutableListOf<IMedia.VideoTrack>()
            val mediaAudioTracks = mutableListOf<IMedia.AudioTrack>()
            val mediaTextTracks = mutableListOf<IMedia.SubtitleTrack>()

            if (media != null) {
                val count = runCatching { media.trackCount }.getOrDefault(0)
                for (i in 0 until count) {
                    when (val tr = runCatching { media.getTrack(i) }.getOrNull()) {
                        is IMedia.VideoTrack -> mediaVideoTracks.add(tr)
                        is IMedia.AudioTrack -> mediaAudioTracks.add(tr)
                        is IMedia.SubtitleTrack -> mediaTextTracks.add(tr)
                    }
                }
            }

            val activeVideoTrack = mediaVideoTracks.firstOrNull { it.id == selectedVideoId }
                ?: mediaVideoTracks.firstOrNull()
            val activeAudioTrack = mediaAudioTracks.firstOrNull { it.id == selectedAudioId }
                ?: mediaAudioTracks.firstOrNull()

            val vWidth = (activeVideoTrack?.width ?: lastWidth).coerceAtLeast(0).also {
                if (it > 0) lastWidth = it
            }
            val vHeight = (activeVideoTrack?.height ?: lastHeight).coerceAtLeast(0).also {
                if (it > 0) lastHeight = it
            }
            val vFps = if (activeVideoTrack != null && activeVideoTrack.frameRateDen > 0 && activeVideoTrack.frameRateNum > 0) {
                activeVideoTrack.frameRateNum.toFloat() / activeVideoTrack.frameRateDen.toFloat()
            } else 0f

            val vCodec = formatVlcCodec(activeVideoTrack?.codec, activeVideoTrack?.fourcc ?: 0, isVideo = true)
            val aCodec = formatVlcCodec(activeAudioTrack?.codec, activeAudioTrack?.fourcc ?: 0, isVideo = false)

            val vTracks = rawVideoDescs
                .filter { it.id >= 0 }
                .mapIndexed { idx, desc ->
                    val mt = mediaVideoTracks.firstOrNull { it.id == desc.id } ?: mediaVideoTracks.getOrNull(idx)
                    VideoTrackInfo(
                        groupIndex = 0,
                        trackIndex = desc.id,
                        width = (mt?.width ?: vWidth).coerceAtLeast(0),
                        height = (mt?.height ?: vHeight).coerceAtLeast(0),
                        bitrateBps = (mt?.bitrate ?: 0).coerceAtLeast(0),
                        frameRate = if (mt != null && mt.frameRateDen > 0) {
                            mt.frameRateNum.toFloat() / mt.frameRateDen.toFloat()
                        } else 0f,
                        codec = desc.name?.takeIf { it.isNotBlank() } ?: vCodec,
                        isSelected = desc.id == selectedVideoId,
                        isSupported = true
                    )
                }

            val aTracks = rawAudioDescs
                .filter { it.id >= 0 }
                .mapIndexed { idx, desc ->
                    val mt = mediaAudioTracks.firstOrNull { it.id == desc.id } ?: mediaAudioTracks.getOrNull(idx)
                    AudioTrackInfo(
                        groupIndex = 0,
                        trackIndex = desc.id,
                        label = desc.name?.takeIf { it.isNotBlank() } ?: "Audio ${idx + 1}",
                        language = mt?.language.orEmpty(),
                        codec = formatVlcCodec(mt?.codec, mt?.fourcc ?: 0, isVideo = false),
                        channels = (mt?.channels ?: 0).coerceAtLeast(0),
                        sampleRate = (mt?.rate ?: 0).coerceAtLeast(0),
                        bitrateBps = (mt?.bitrate ?: 0).coerceAtLeast(0),
                        isAudioDescription = desc.name.orEmpty().contains("description", true),
                        isSelected = desc.id == selectedAudioId
                    )
                }

            val sTracks = rawSpuDescs
                .filter { it.id >= 0 }
                .mapIndexed { idx, desc ->
                    val mt = mediaTextTracks.firstOrNull { it.id == desc.id } ?: mediaTextTracks.getOrNull(idx)
                    val name = desc.name.orEmpty().ifBlank { mt?.language?.uppercase() ?: "Subtitel ${idx + 1}" }
                    val codecText = mt?.codec?.toString().orEmpty()
                    val isTtx = name.contains("teletext", true) || codecText.contains("telx", true)
                    SubtitleTrackInfo(
                        groupIndex = 0,
                        trackIndex = desc.id,
                        label = name,
                        language = mt?.language.orEmpty(),
                        mimeType = codecText,
                        standardTag = if (isTtx) "Teletext" else "Subtitel LibVLC",
                        isTeletext = isTtx,
                        isSelected = desc.id == selectedSpuId
                    )
                }

            onTelemetryUpdated(
                VlcTelemetrySnapshot(
                    width = vWidth,
                    height = vHeight,
                    frameRate = vFps,
                    videoCodec = vCodec,
                    videoBitrateBps = (activeVideoTrack?.bitrate ?: 0).coerceAtLeast(0),
                    audioCodec = aCodec,
                    audioBitrateBps = (activeAudioTrack?.bitrate ?: 0).coerceAtLeast(0),
                    audioChannels = (activeAudioTrack?.channels ?: 0).coerceAtLeast(0),
                    audioSampleRate = (activeAudioTrack?.rate ?: 0).coerceAtLeast(0),
                    videoTracks = vTracks,
                    audioTracks = aTracks,
                    subtitleTracks = sTracks,
                    isHardwareAccelerated = currentUseHw
                )
            )
        } finally {
            runCatching { media?.release() }
        }
    }

    private fun formatVlcCodec(codec: Any?, fourcc: Int, isVideo: Boolean): String {
        val c = codec?.toString().orEmpty().lowercase()
        return when {
            c.contains("hevc") || c.contains("h265") -> "video/hevc"
            c.contains("h264") || c.contains("avc") -> "video/avc"
            c.contains("mpgv") || c.contains("mp2v") || (c.contains("mpeg") && isVideo) -> "video/mpeg2"
            c.contains("mp4a") || c.contains("aac") -> "audio/mp4a-latm"
            c.contains("mpga") || c.contains("mp2") -> "audio/mpeg-L2"
            c.contains("a52") || c.contains("ac3") -> "audio/ac3"
            c.contains("eac3") -> "audio/eac3"
            c.contains("opus") -> "audio/opus"
            c.isNotBlank() && c != "0" -> c
            fourcc != 0 -> "0x%08x".format(fourcc)
            else -> "-"
        }
    }

    fun stopAndRelease(detachViewOnly: Boolean = false) {
        val player = vlcPlayer
        vlcPlayer = null
        val vlc = libVlc
        libVlc = null
        currentMedia = null
        lastWidth = 0
        lastHeight = 0

        if (player != null) {
            runCatching { player.setEventListener(null) }
            runCatching { player.stop() }
            runCatching { player.detachViews() }
            runCatching { player.release() }
        }
        if (vlc != null) {
            runCatching { vlc.release() }
        }
        if (!detachViewOnly) {
            attachedLayout = null
        }
    }
}
