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
    private var lastStartedUrl: String = ""
    private var lastStartedHeaders: Map<String, String> = emptyMap()
    private var lastStartedAccel: DecoderAccelerationMode = DecoderAccelerationMode.AUTO
    private var lastStartedDeinterlace: DeinterlaceMode = DeinterlaceMode.AUTO
    private var lastStartedBuffer: StreamBufferSizeMode = StreamBufferSizeMode.DEFAULT
    private var lastStartedBuiltInHw: Boolean = true
    private var didAttemptSwFallbackForUrl: Boolean = false
    private var hasAttachedViewsToCurrentPlayer: Boolean = false
    private var voutFreezeCheckRunnable: Runnable? = null
    private var lastVlcProgressAtMs: Long = 0L
    private var lastVlcMediaTimeMs: Long = -1L

    fun start(
        url: String,
        headers: Map<String, String>,
        accelMode: DecoderAccelerationMode,
        deinterlaceMode: DeinterlaceMode,
        bufferMode: StreamBufferSizeMode,
        useDeviceBuiltInHardware: Boolean,
        aspectRatio: AspectRatioMode,
        isLiveStream: Boolean,
        forceSoftwareFallback: Boolean = false
    ) {
        stopAndRelease(detachViewOnly = true)
        if (!forceSoftwareFallback) {
            didAttemptSwFallbackForUrl = false
        }
        lastStartedUrl = url
        lastStartedHeaders = headers
        lastStartedAccel = accelMode
        lastStartedDeinterlace = deinterlaceMode
        lastStartedBuffer = bufferMode
        lastStartedBuiltInHw = useDeviceBuiltInHardware
        currentAspectRatio = aspectRatio
        currentIsLive = isLiveStream

        val useHw = resolveUseHardware(accelMode, useDeviceBuiltInHardware, forceSoftwareFallback)
        currentUseHw = useHw
        val cachingMs = resolveCachingMs(bufferMode)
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

        val options = ArrayList(
            buildLibVlcOptions(
                cachingMs = cachingMs,
                userAgent = userAgent,
                deinterlaceMode = deinterlaceMode,
                useHw = useHw
            )
        )

        val vlc = LibVLC(context, options)
        val player = VlcMediaPlayer(vlc)
        libVlc = vlc
        vlcPlayer = player
        hasAttachedViewsToCurrentPlayer = false

        val isEmulator = PlaybackSyncPolicy.isEmulatorEnvironment()
        val media = Media(vlc, Uri.parse(url)).apply {
            setHWDecoderEnabled(useHw, useHw && !isEmulator && accelMode == DecoderAccelerationMode.HARDWARE_PLUS)
            addOption(":network-caching=$cachingMs")
            addOption(":live-caching=$cachingMs")
            addOption(":file-caching=$cachingMs")
            addOption(":clock-jitter=500")
            addOption(":clock-synchro=-1")
            addOption(":audio-desync=0")
            addOption(":no-audio-time-stretch")
            addOption(":avcodec-error-resilience=1")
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
                        lastVlcProgressAtMs = android.os.SystemClock.elapsedRealtime()
                        lastVlcMediaTimeMs = runCatching { player.time }.getOrDefault(-1L)
                        onBufferingChanged(false, 100)
                        onPlayingChanged(true)
                        if (currentMuted) player.volume = 0 else player.volume = 100
                        applyAspectRatio(aspectRatio)
                        emitTelemetrySnapshot(player)
                        scheduleVoutFreezeCheck(player)
                    }
                    VlcMediaPlayer.Event.TimeChanged -> {
                        val t = event.timeChanged
                        if (t != lastVlcMediaTimeMs) {
                            lastVlcMediaTimeMs = t
                            lastVlcProgressAtMs = android.os.SystemClock.elapsedRealtime()
                        }
                    }
                    VlcMediaPlayer.Event.Paused -> {
                        cancelVoutFreezeCheck()
                        onPlayingChanged(false)
                    }
                    VlcMediaPlayer.Event.Stopped -> {
                        cancelVoutFreezeCheck()
                        onPlayingChanged(false)
                    }
                    VlcMediaPlayer.Event.Vout,
                    VlcMediaPlayer.Event.ESAdded,
                    VlcMediaPlayer.Event.ESSelected -> {
                        emitTelemetrySnapshot(player)
                    }
                    VlcMediaPlayer.Event.EncounteredError -> {
                        cancelVoutFreezeCheck()
                        if (useHw && !didAttemptSwFallbackForUrl && lastStartedUrl.isNotBlank()) {
                            didAttemptSwFallbackForUrl = true
                            start(
                                url = lastStartedUrl,
                                headers = lastStartedHeaders,
                                accelMode = DecoderAccelerationMode.SOFTWARE,
                                deinterlaceMode = lastStartedDeinterlace,
                                bufferMode = lastStartedBuffer,
                                useDeviceBuiltInHardware = false,
                                aspectRatio = currentAspectRatio,
                                isLiveStream = currentIsLive,
                                forceSoftwareFallback = true
                            )
                            return@post
                        }
                        onBufferingChanged(false, null)
                        onPlayingChanged(false)
                        onError("LibVLC gagal memutar stream ini")
                    }
                    VlcMediaPlayer.Event.EndReached -> {
                        cancelVoutFreezeCheck()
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
                hasAttachedViewsToCurrentPlayer = true
                applyScaleTypeToPlayer(player, currentAspectRatio)
            }
        }

        player.media = media
        media.release()
        player.play()
    }

    private fun scheduleVoutFreezeCheck(player: VlcMediaPlayer) {
        cancelVoutFreezeCheck()
        val check = object : Runnable {
            override fun run() {
                if (vlcPlayer !== player || !player.isPlaying) return
                val now = android.os.SystemClock.elapsedRealtime()
                val hasVideoTracks = runCatching { (player.videoTracks?.size ?: 0) > 0 }.getOrDefault(false)
                val stalledNoVout = hasVideoTracks && (lastWidth <= 0 || lastHeight <= 0)
                val stalledMidStream = lastVlcProgressAtMs > 0L && (now - lastVlcProgressAtMs) > 6_000L
                if (stalledNoVout || stalledMidStream) {
                    if (currentUseHw && !didAttemptSwFallbackForUrl && lastStartedUrl.isNotBlank()) {
                        didAttemptSwFallbackForUrl = true
                        start(
                            url = lastStartedUrl,
                            headers = lastStartedHeaders,
                            accelMode = DecoderAccelerationMode.SOFTWARE,
                            deinterlaceMode = lastStartedDeinterlace,
                            bufferMode = lastStartedBuffer,
                            useDeviceBuiltInHardware = false,
                            aspectRatio = currentAspectRatio,
                            isLiveStream = currentIsLive,
                            forceSoftwareFallback = true
                        )
                    } else {
                        onError("Aliran LibVLC tersendat / membeku")
                    }
                    return
                }
                voutFreezeCheckRunnable = this
                mainHandler.postDelayed(this, 3_500L)
            }
        }
        voutFreezeCheckRunnable = check
        mainHandler.postDelayed(check, 4_500L)
    }

    private fun cancelVoutFreezeCheck() {
        voutFreezeCheckRunnable?.let { mainHandler.removeCallbacks(it) }
        voutFreezeCheckRunnable = null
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
                hasAttachedViewsToCurrentPlayer = false
            }
            attachedLayout = null
            return
        }
        if (attachedLayout === layout && player != null && hasAttachedViewsToCurrentPlayer) {
            applyScaleTypeToPlayer(player, aspectRatio)
            return
        }
        if (attachedLayout != null && attachedLayout !== layout && player != null && hasAttachedViewsToCurrentPlayer) {
            runCatching { player.detachViews() }
            hasAttachedViewsToCurrentPlayer = false
        }
        attachedLayout = layout
        if (player != null) {
            val wasPlayingWithoutVout = !hasAttachedViewsToCurrentPlayer && runCatching { player.isPlaying }.getOrDefault(false)
            runCatching {
                player.attachViews(layout, null, true, false)
                hasAttachedViewsToCurrentPlayer = true
                player.setVideoTrackEnabled(true)
                applyScaleTypeToPlayer(player, aspectRatio)
                if (wasPlayingWithoutVout) {
                    val activeTrack = runCatching { player.videoTrack }.getOrDefault(-1)
                    if (activeTrack >= 0) {
                        player.setVideoTrack(-1)
                        player.setVideoTrack(activeTrack)
                    }
                }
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
                    val lower = (name + " " + codecText).lowercase()
                    val isTtx = lower.contains("teletext") || lower.contains("telx")
                    val stdTag = when {
                        isTtx -> "Teletext"
                        lower.contains("dvbs") || lower.contains("dvb") -> "DVB Subtitle"
                        lower.contains("arib") || lower.contains("b24") -> "ARIB STD-B24"
                        lower.contains("b27") -> "ARIB STD-B27"
                        lower.contains("608") || lower.contains("cea608") -> "CEA-608"
                        lower.contains("708") || lower.contains("cea708") -> "CEA-708"
                        lower.contains("imsc") || lower.contains("im1") -> "TTML / IMSC 1.1"
                        lower.contains("ebu") -> "EBU-TT-D"
                        lower.contains("ttml") -> "TTML / EBU-TT-D"
                        else -> "Subtitel LibVLC"
                    }
                    SubtitleTrackInfo(
                        groupIndex = 0,
                        trackIndex = desc.id,
                        label = name,
                        language = mt?.language.orEmpty(),
                        mimeType = codecText,
                        standardTag = stdTag,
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
        cancelVoutFreezeCheck()
        val player = vlcPlayer
        vlcPlayer = null
        val vlc = libVlc
        libVlc = null
        currentMedia = null
        lastWidth = 0
        lastHeight = 0
        hasAttachedViewsToCurrentPlayer = false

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

    companion object {
        fun resolveUseHardware(
            accelMode: DecoderAccelerationMode,
            useDeviceBuiltInHardware: Boolean,
            forceSoftwareFallback: Boolean = false
        ): Boolean = when {
            forceSoftwareFallback -> false
            accelMode == DecoderAccelerationMode.SOFTWARE -> false
            accelMode == DecoderAccelerationMode.HARDWARE ||
                accelMode == DecoderAccelerationMode.HARDWARE_PLUS -> true
            else -> useDeviceBuiltInHardware
        }

        fun resolveCachingMs(bufferMode: StreamBufferSizeMode): Int = when (bufferMode) {
            StreamBufferSizeMode.NONE -> 500
            StreamBufferSizeMode.DEFAULT -> 1_100
            StreamBufferSizeMode.INCREASED -> 1_800
            StreamBufferSizeMode.LARGE -> 2_800
        }

        fun buildLibVlcOptions(
            cachingMs: Int,
            userAgent: String,
            deinterlaceMode: DeinterlaceMode,
            useHw: Boolean
        ): List<String> = buildList {
            add("--network-caching=$cachingMs")
            add("--live-caching=$cachingMs")
            add("--file-caching=$cachingMs")
            add("--http-reconnect")
            // Jitter 500ms & synchro default (-1) menjaga jam PCR/PTS audio-video tetap real-time tanpa delay
            add("--clock-jitter=500")
            add("--clock-synchro=-1")
            add("--audio-desync=0")
            add("--no-audio-time-stretch")
            add("--avcodec-error-resilience=1")
            add("--drop-late-frames")
            add("--skip-frames")
            add("--avcodec-threads=0")
            add("--http-user-agent=$userAgent")
            // AudioTrack native memiliki latensi & AudioTimestamp lebih akurat daripada OpenSLES
            add("--aout=android_audiotrack,opensles")
            when (deinterlaceMode) {
                DeinterlaceMode.OFF -> add("--deinterlace=0")
                DeinterlaceMode.ON -> {
                    add("--deinterlace=1")
                    add(if (useHw) "--deinterlace-mode=blend" else "--deinterlace-mode=yadif")
                }
                DeinterlaceMode.AUTO -> {
                    add("--deinterlace=-1")
                    add(if (useHw) "--deinterlace-mode=blend" else "--deinterlace-mode=yadif")
                }
            }
            if (useHw) {
                add("--codec=mediacodec_ndk,mediacodec_jni,all")
            } else {
                add("--codec=avcodec,all")
            }
        }
    }
}
