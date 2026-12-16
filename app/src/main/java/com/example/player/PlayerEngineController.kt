package com.example.player

import android.content.Context
import android.media.MediaPlayer
import android.net.Uri
import android.view.SurfaceHolder
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.text.CueGroup
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.mediacodec.MediaCodecInfo
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.LoadEventInfo
import androidx.media3.exoplayer.source.MediaLoadData
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.exoplayer.upstream.DefaultBandwidthMeter
import com.example.data.model.AudioChannelMode
import com.example.data.model.AudioTrackInfo
import com.example.data.model.Channel
import com.example.data.model.DecoderEngine
import com.example.data.model.StreamTechInfo
import com.example.data.model.SubtitleTrackInfo
import com.example.data.model.VideoTrackInfo
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request

@OptIn(UnstableApi::class)
class ManagedPlayerInstance(
    private val context: Context,
    private val okHttpClient: OkHttpClient,
    private val scope: CoroutineScope
) {
    val audioProcessor = ChannelIsolationAudioProcessor()

    private val _exoPlayer = MutableStateFlow<ExoPlayer?>(null)
    val exoPlayer: StateFlow<ExoPlayer?> = _exoPlayer.asStateFlow()

    private val _techInfo = MutableStateFlow(StreamTechInfo())
    val techInfo: StateFlow<StreamTechInfo> = _techInfo.asStateFlow()

    private val _videoTracks = MutableStateFlow<List<VideoTrackInfo>>(emptyList())
    val videoTracks: StateFlow<List<VideoTrackInfo>> = _videoTracks.asStateFlow()

    private val _audioTracks = MutableStateFlow<List<AudioTrackInfo>>(emptyList())
    val audioTracks: StateFlow<List<AudioTrackInfo>> = _audioTracks.asStateFlow()

    private val _subtitleTracks = MutableStateFlow<List<SubtitleTrackInfo>>(emptyList())
    val subtitleTracks: StateFlow<List<SubtitleTrackInfo>> = _subtitleTracks.asStateFlow()

    private val _isPlaying = MutableStateFlow(false)
    val isPlaying: StateFlow<Boolean> = _isPlaying.asStateFlow()

    private val _isBuffering = MutableStateFlow(false)
    val isBuffering: StateFlow<Boolean> = _isBuffering.asStateFlow()

    private val _errorMessage = MutableStateFlow<String?>(null)
    val errorMessage: StateFlow<String?> = _errorMessage.asStateFlow()

    private val _usingLegacyMediaPlayer = MutableStateFlow(false)
    val usingLegacyMediaPlayer: StateFlow<Boolean> = _usingLegacyMediaPlayer.asStateFlow()

    private val _teletextState = MutableStateFlow(TeletextSessionState())
    val teletextState: StateFlow<TeletextSessionState> = _teletextState.asStateFlow()

    private var androidMediaPlayer: MediaPlayer? = null
    private var legacySurfaceHolder: SurfaceHolder? = null
    private var activeDecoder: DecoderEngine = DecoderEngine.EXOPLAYER
    private var currentChannel: Channel? = null
    private var lastResolvedStream: ResolvedStream? = null
    private var telemetryJob: Job? = null
    private var loadJob: Job? = null
    private var teletextSnifferJob: Job? = null
    private var ebuTeletextParser = EbuTeletextParser()
    private var activeTrackGroups: List<Tracks.Group> = emptyList()
    private val liveCueLines = mutableListOf<String>()
    private var measuredBitrateBps: Int = 0
    private var lastTrackVideoBitrateBps: Int = 0
    private var lastTrackAudioBitrateBps: Int = 0
    private var activeBandwidthMeter: DefaultBandwidthMeter? = null

    fun setAudioChannelMode(mode: AudioChannelMode) {
        audioProcessor.mode = mode
        _techInfo.value = _techInfo.value.copy(audioChannelMode = mode)
    }

    fun setMuted(muted: Boolean) {
        val vol = if (muted) 0f else 1f
        _exoPlayer.value?.volume = vol
        runCatching { androidMediaPlayer?.setVolume(vol, vol) }
    }

    fun attachLegacySurface(holder: SurfaceHolder?) {
        legacySurfaceHolder = holder
        runCatching {
            if (holder != null) androidMediaPlayer?.setDisplay(holder)
        }
    }

    fun playLocalRecording(uriOrPath: String, title: String, isExternalSaf: Boolean, decoder: DecoderEngine) {
        val fakeChannel = Channel(
            id = "rec_${uriOrPath.hashCode()}",
            providerId = 0,
            channelNumber = 0,
            channelNumberRaw = "REC",
            name = title,
            streamUrl = uriOrPath,
            logoUrl = "",
            onlineFallbackLogoUrl = "",
            groupTitle = "Media",
            tvgId = "",
            tvgName = title,
            isRadio = false
        )
        loadJob?.cancel()
        loadJob = scope.launch {
            val uri = if (isExternalSaf) Uri.parse(uriOrPath) else Uri.fromFile(java.io.File(uriOrPath))
            prepareExoPlayer(
                channel = fakeChannel,
                resolved = ResolvedStream(uri.toString(), null, "Rekaman Lokal", emptyMap()),
                decoder = if (decoder == DecoderEngine.MEDIA_PLAYER || decoder == DecoderEngine.MEDIA_PLAYER_PLUS) {
                    DecoderEngine.EXOPLAYER
                } else decoder,
                preferAudioDescription = false
            )
        }
    }

    fun playChannel(
        channel: Channel,
        decoder: DecoderEngine,
        audioMode: AudioChannelMode,
        preferAudioDescription: Boolean
    ) {
        currentChannel = channel
        activeDecoder = decoder
        audioProcessor.mode = audioMode
        _errorMessage.value = null
        _isBuffering.value = true

        loadJob?.cancel()
        teletextSnifferJob?.cancel()
        ebuTeletextParser = EbuTeletextParser()
        liveCueLines.clear()
        _teletextState.value = _teletextState.value.copy(
            livePages = emptyMap(),
            liveCueLines = emptyList(),
            hasLiveEbuSignal = false,
            hasLiveCuesSignal = false,
            signalStatusText = "Memuat sinyal siaran..."
        )
        loadJob = scope.launch {
            val resolved = StreamResolver.resolve(channel, okHttpClient)
            lastResolvedStream = resolved
            _techInfo.value = StreamTechInfo(
                activeDecoder = decoder,
                protocol = resolved.protocolLabel,
                containerOrMime = resolved.mimeType ?: "Auto",
                audioChannelMode = audioMode,
                resolvedUrl = resolved.resolvedUrl
            )

            if (decoder == DecoderEngine.MEDIA_PLAYER || decoder == DecoderEngine.MEDIA_PLAYER_PLUS) {
                prepareLegacyMediaPlayer(resolved, decoder)
            } else {
                prepareExoPlayer(channel, resolved, decoder, preferAudioDescription)
            }
            if (_teletextState.value.isOpen) {
                startTeletextReader()
            }
        }
    }

    private fun prepareLegacyMediaPlayer(resolved: ResolvedStream, decoder: DecoderEngine) {
        releaseExoOnly()
        releaseLegacyOnly()
        _usingLegacyMediaPlayer.value = true

        try {
            val mp = MediaPlayer().apply {
                setOnPreparedListener {
                    _isBuffering.value = false
                    _isPlaying.value = true
                    start()
                    _techInfo.value = _techInfo.value.copy(
                        width = videoWidth,
                        height = videoHeight,
                        videoCodec = if (decoder == DecoderEngine.MEDIA_PLAYER_PLUS) "MediaPlayer+ HTTP" else "Android MediaPlayer"
                    )
                }
                setOnErrorListener { _, what, extra ->
                    _isBuffering.value = false
                    _errorMessage.value = "MediaPlayer error ($what/$extra) — coba ganti codec ke ExoPlayer"
                    true
                }
                val uri = Uri.parse(resolved.resolvedUrl)
                setDataSource(context, uri, resolved.headers)
                legacySurfaceHolder?.let { setDisplay(it) }
                prepareAsync()
            }
            androidMediaPlayer = mp
        } catch (e: Exception) {
            _isBuffering.value = false
            _errorMessage.value = e.message ?: "Gagal membuka stream di MediaPlayer"
        }
    }

    private fun prepareExoPlayer(
        channel: Channel,
        resolved: ResolvedStream,
        decoder: DecoderEngine,
        preferAudioDescription: Boolean
    ) {
        releaseLegacyOnly()
        releaseExoOnly()
        _usingLegacyMediaPlayer.value = false

        val drmConfig = ClearKeyDrmHelper.parseChannelDrm(channel)
        val localClearKeyManager = ClearKeyDrmHelper.buildLocalClearKeyManager(drmConfig)

        val httpFactory = OkHttpDataSource.Factory(okHttpClient).apply {
            if (resolved.headers.isNotEmpty()) {
                setDefaultRequestProperties(resolved.headers)
            }
            val ua = resolved.headers["User-Agent"] ?: "WePlayer-IPTV/1.0"
            setUserAgent(ua)
        }

        val renderersFactory = object : DefaultRenderersFactory(context) {
            override fun buildAudioSink(
                context: Context,
                enableFloatOutput: Boolean,
                enableAudioTrackPlaybackParams: Boolean
            ): AudioSink {
                return DefaultAudioSink.Builder(context)
                    .setAudioProcessors(arrayOf(audioProcessor))
                    .setEnableFloatOutput(enableFloatOutput)
                    .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
                    .build()
            }
        }.apply {
            when (decoder) {
                DecoderEngine.FFMPEG -> setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_PREFER)
                DecoderEngine.MEDIACODEC -> setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_OFF)
                DecoderEngine.OPENMAX -> {
                    setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON)
                    setMediaCodecSelector { mimeType, requiresSecure, requiresTunneling ->
                        val all = MediaCodecSelector.DEFAULT.getDecoderInfos(mimeType, requiresSecure, requiresTunneling)
                        val omx = all.filter { it.name.contains("OMX", ignoreCase = true) }
                        if (omx.isNotEmpty()) omx + all.filterNot { it in omx } else all
                    }
                }
                else -> setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON)
            }
        }

        val trackSelector = DefaultTrackSelector(context).apply {
            val paramsBuilder = buildUponParameters()
                .setAllowVideoMixedMimeTypeAdaptiveness(true)
                .setAllowAudioMixedMimeTypeAdaptiveness(true)
            if (preferAudioDescription) {
                paramsBuilder.setPreferredAudioRoleFlags(C.ROLE_FLAG_DESCRIBES_VIDEO)
            }
            setParameters(paramsBuilder)
        }

        val mediaSourceFactory = DefaultMediaSourceFactory(httpFactory).apply {
            if (localClearKeyManager != null) {
                setDrmSessionManagerProvider { localClearKeyManager }
            }
        }

        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(3000, 30000, 1000, 2000)
            .build()

        measuredBitrateBps = 0
        lastTrackVideoBitrateBps = 0
        lastTrackAudioBitrateBps = 0
        val bandwidthMeter = DefaultBandwidthMeter.Builder(context).build()
        activeBandwidthMeter = bandwidthMeter

        val player = ExoPlayer.Builder(context, renderersFactory)
            .setMediaSourceFactory(mediaSourceFactory)
            .setTrackSelector(trackSelector)
            .setLoadControl(loadControl)
            .setBandwidthMeter(bandwidthMeter)
            .build()

        val mediaItemBuilder = MediaItem.Builder()
            .setUri(resolved.resolvedUrl)
        if (!resolved.mimeType.isNullOrBlank()) {
            mediaItemBuilder.setMimeType(resolved.mimeType)
        }
        ClearKeyDrmHelper.applyToMediaItemBuilder(mediaItemBuilder, drmConfig)

        player.addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                _isBuffering.value = playbackState == Player.STATE_BUFFERING
                _isPlaying.value = player.isPlaying
                if (playbackState == Player.STATE_READY) {
                    updateTracksAndTech(player, drmConfig?.schemeLabel ?: "Bebas Enkripsi (FTA)")
                }
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                _isPlaying.value = isPlaying
            }

            override fun onTracksChanged(tracks: Tracks) {
                updateTracksAndTech(player, drmConfig?.schemeLabel ?: "Bebas Enkripsi (FTA)")
            }

            override fun onCues(cueGroup: CueGroup) {
                val cueTexts = cueGroup.cues.mapNotNull { it.text?.toString()?.trim() }.filter { it.isNotEmpty() }
                if (cueTexts.isNotEmpty()) {
                    liveCueLines.addAll(cueTexts)
                    while (liveCueLines.size > 18) liveCueLines.removeAt(0)
                    val cur = _teletextState.value
                    if (!cur.isHold) {
                        _teletextState.value = cur.copy(
                            liveCueLines = liveCueLines.toList(),
                            hasLiveCuesSignal = true,
                            signalStatusText = if (cur.hasLiveEbuSignal) {
                                "EBU Teletext + Subtitel Aktif (${cur.livePages.size} hal.)"
                            } else {
                                "Subtitel / Teks Siaran Langsung Aktif"
                            }
                        )
                    }
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                _isBuffering.value = false
                _errorMessage.value = "Playback error (${error.errorCodeName}): ${error.message ?: "Stream tidak tersedia"}"
            }
        })

        player.addAnalyticsListener(object : AnalyticsListener {
            override fun onLoadCompleted(
                eventTime: AnalyticsListener.EventTime,
                loadEventInfo: LoadEventInfo,
                mediaLoadData: MediaLoadData
            ) {
                val fmt = mediaLoadData.trackFormat
                if (fmt != null) {
                    val fmtBitrate = listOf(fmt.bitrate, fmt.averageBitrate, fmt.peakBitrate)
                        .firstOrNull { it > 0 } ?: 0
                    if (fmtBitrate > 0) {
                        when (mediaLoadData.trackType) {
                            C.TRACK_TYPE_VIDEO -> lastTrackVideoBitrateBps = fmtBitrate
                            C.TRACK_TYPE_AUDIO -> lastTrackAudioBitrateBps = fmtBitrate
                        }
                    }
                }
                if (loadEventInfo.bytesLoaded > 0 && loadEventInfo.loadDurationMs > 0) {
                    val segmentBps = ((loadEventInfo.bytesLoaded * 8L * 1000L) / loadEventInfo.loadDurationMs)
                        .toInt().coerceIn(8_000, 100_000_000)
                    measuredBitrateBps = if (measuredBitrateBps == 0) {
                        segmentBps
                    } else {
                        ((measuredBitrateBps * 0.7f) + (segmentBps * 0.3f)).toInt()
                    }
                }
            }

            override fun onVideoInputFormatChanged(
                eventTime: AnalyticsListener.EventTime,
                format: Format,
                decoderReuseEvaluation: androidx.media3.exoplayer.DecoderReuseEvaluation?
            ) {
                val br = listOf(format.bitrate, format.averageBitrate, format.peakBitrate)
                    .firstOrNull { it > 0 } ?: 0
                if (br > 0) lastTrackVideoBitrateBps = br
            }

            override fun onAudioInputFormatChanged(
                eventTime: AnalyticsListener.EventTime,
                format: Format,
                decoderReuseEvaluation: androidx.media3.exoplayer.DecoderReuseEvaluation?
            ) {
                val br = listOf(format.bitrate, format.averageBitrate, format.peakBitrate)
                    .firstOrNull { it > 0 } ?: 0
                if (br > 0) lastTrackAudioBitrateBps = br
            }
        })

        player.setMediaItem(mediaItemBuilder.build())
        player.prepare()
        player.playWhenReady = true
        _exoPlayer.value = player

        startTelemetryPolling(player, drmConfig?.schemeLabel ?: "Bebas Enkripsi (FTA)")
    }

    private fun startTelemetryPolling(player: ExoPlayer, drmLabel: String) {
        telemetryJob?.cancel()
        telemetryJob = scope.launch {
            while (isActive) {
                updateTracksAndTech(player, drmLabel)
                delay(1500L)
            }
        }
    }

    private fun updateTracksAndTech(player: ExoPlayer, drmLabel: String) {
        val tracks = player.currentTracks
        activeTrackGroups = tracks.groups

        val vList = mutableListOf<VideoTrackInfo>()
        val aList = mutableListOf<AudioTrackInfo>()
        val sList = mutableListOf<SubtitleTrackInfo>()

        tracks.groups.forEachIndexed { gIdx, group ->
            when (group.type) {
                C.TRACK_TYPE_VIDEO -> {
                    for (i in 0 until group.length) {
                        val fmt = group.getTrackFormat(i)
                        vList.add(
                            VideoTrackInfo(
                                groupIndex = gIdx,
                                trackIndex = i,
                                width = fmt.width.coerceAtLeast(0),
                                height = fmt.height.coerceAtLeast(0),
                                bitrateBps = fmt.bitrate.coerceAtLeast(0),
                                frameRate = fmt.frameRate.coerceAtLeast(0f),
                                codec = fmt.sampleMimeType ?: fmt.codecs ?: "Video",
                                isSelected = group.isTrackSelected(i),
                                isSupported = group.isTrackSupported(i)
                            )
                        )
                    }
                }
                C.TRACK_TYPE_AUDIO -> {
                    for (i in 0 until group.length) {
                        val fmt = group.getTrackFormat(i)
                        val isAd = (fmt.roleFlags and C.ROLE_FLAG_DESCRIBES_VIDEO) != 0 ||
                            (fmt.roleFlags and C.ROLE_FLAG_DESCRIBES_MUSIC_AND_SOUND) != 0 ||
                            fmt.label.orEmpty().contains("AD", true) ||
                            fmt.label.orEmpty().contains("description", true)
                        val baseLabel = fmt.label?.takeIf { it.isNotBlank() }
                            ?: fmt.language?.uppercase()?.takeIf { it.isNotBlank() }
                            ?: if (fmt.channelCount == 2) "Stereo" else "Audio ${i + 1}"
                        val labelWithAd = if (isAd) "$baseLabel [AD - Audio Description]" else baseLabel
                        aList.add(
                            AudioTrackInfo(
                                groupIndex = gIdx,
                                trackIndex = i,
                                label = labelWithAd,
                                language = fmt.language.orEmpty(),
                                codec = fmt.sampleMimeType ?: fmt.codecs ?: "Audio",
                                channels = fmt.channelCount.coerceAtLeast(0),
                                sampleRate = fmt.sampleRate.coerceAtLeast(0),
                                bitrateBps = fmt.bitrate.coerceAtLeast(0),
                                isAudioDescription = isAd,
                                isSelected = group.isTrackSelected(i)
                            )
                        )
                    }
                }
                C.TRACK_TYPE_TEXT -> {
                    for (i in 0 until group.length) {
                        val fmt = group.getTrackFormat(i)
                        val standard = classifySubtitleStandard(fmt)
                        val isTtx = standard.contains("Teletext", true)
                        val langLabel = fmt.label?.takeIf { it.isNotBlank() }
                            ?: fmt.language?.uppercase()?.takeIf { it.isNotBlank() }
                            ?: "Tidak diketahui"
                        sList.add(
                            SubtitleTrackInfo(
                                groupIndex = gIdx,
                                trackIndex = i,
                                label = "$langLabel ($standard)",
                                language = fmt.language.orEmpty(),
                                mimeType = fmt.sampleMimeType.orEmpty(),
                                standardTag = standard,
                                isTeletext = isTtx,
                                isSelected = group.isTrackSelected(i)
                            )
                        )
                    }
                }
            }
        }

        _videoTracks.value = vList.sortedByDescending { it.height }
        _audioTracks.value = aList
        _subtitleTracks.value = sList

        val vFmt = player.videoFormat
        val aFmt = player.audioFormat
        val selectedVideo = vList.firstOrNull { it.isSelected }
        val selectedAudio = aList.firstOrNull { it.isSelected }

        val width = (vFmt?.width ?: selectedVideo?.width ?: 0).coerceAtLeast(0)
        val height = (vFmt?.height ?: selectedVideo?.height ?: 0).coerceAtLeast(0)
        val fps = (vFmt?.frameRate ?: selectedVideo?.frameRate ?: 0f).coerceAtLeast(0f)
        val vBitrate = listOf(
            vFmt?.bitrate ?: 0,
            vFmt?.averageBitrate ?: 0,
            vFmt?.peakBitrate ?: 0,
            selectedVideo?.bitrateBps ?: 0,
            lastTrackVideoBitrateBps
        ).firstOrNull { it > 0 } ?: 0
        val aBitrate = listOf(
            aFmt?.bitrate ?: 0,
            aFmt?.averageBitrate ?: 0,
            aFmt?.peakBitrate ?: 0,
            selectedAudio?.bitrateBps ?: 0,
            lastTrackAudioBitrateBps
        ).firstOrNull { it > 0 } ?: 0

        val effectiveMeasuredBitrate = if (measuredBitrateBps > 0) {
            measuredBitrateBps
        } else {
            activeBandwidthMeter?.bitrateEstimate?.toInt()?.takeIf { it in 8_000..100_000_000 } ?: 0
        }

        _techInfo.value = _techInfo.value.copy(
            activeDecoder = activeDecoder,
            videoCodec = vFmt?.sampleMimeType ?: selectedVideo?.codec ?: "-",
            width = width,
            height = height,
            frameRate = fps,
            videoBitrateBps = vBitrate,
            audioCodec = aFmt?.sampleMimeType ?: selectedAudio?.codec ?: "-",
            audioBitrateBps = aBitrate,
            measuredStreamBitrateBps = effectiveMeasuredBitrate,
            audioSampleRate = (aFmt?.sampleRate ?: selectedAudio?.sampleRate ?: 0).coerceAtLeast(0),
            audioChannels = (aFmt?.channelCount ?: selectedAudio?.channels ?: 0).coerceAtLeast(0),
            audioChannelMode = audioProcessor.mode,
            hasAudioDescription = aList.any { it.isAudioDescription },
            subtitleStandards = sList.map { it.standardTag }.distinct(),
            hasTeletext = sList.any { it.isTeletext },
            drmScheme = drmLabel,
            droppedFrames = player.videoDecoderCounters?.droppedBufferCount ?: 0,
            bufferedMs = player.totalBufferedDuration
        )
    }

    private fun classifySubtitleStandard(fmt: Format): String {
        val mime = fmt.sampleMimeType.orEmpty().lowercase()
        val label = fmt.label.orEmpty().lowercase()
        val codecs = fmt.codecs.orEmpty().lowercase()
        return when {
            mime == MimeTypes.APPLICATION_DVBSUBS || label.contains("dvb") -> "DVB Subtitle"
            mime == MimeTypes.APPLICATION_CEA608 || mime == MimeTypes.APPLICATION_MP4CEA608 -> "CEA-608"
            mime == MimeTypes.APPLICATION_CEA708 -> "CEA-708"
            mime == MimeTypes.APPLICATION_TTML -> when {
                codecs.contains("im1t") || codecs.contains("im1i") || label.contains("imsc") -> "TTML / IMSC 1.1"
                label.contains("ebu") -> "EBU-TT-D"
                else -> "TTML / EBU-TT-D"
            }
            label.contains("arib") || label.contains("b24") || label.contains("b27") ||
                fmt.language.equals("ja", true) && mime.contains("ttml") -> "ARIB STD-B24 / B27"
            mime.contains("teletext") || label.contains("teletext") || label.contains("ttx") -> "Teletext"
            mime == MimeTypes.TEXT_VTT -> "WebVTT"
            mime == MimeTypes.APPLICATION_SUBRIP -> "SubRip (SRT)"
            mime == MimeTypes.TEXT_SSA -> "SSA / ASS"
            else -> mime.substringAfter("/").uppercase().ifBlank { "Teks Siaran" }
        }
    }

    fun selectVideoTrack(info: VideoTrackInfo?) {
        val player = _exoPlayer.value ?: return
        val builder = player.trackSelectionParameters.buildUpon()
            .clearOverridesOfType(C.TRACK_TYPE_VIDEO)
        if (info != null && info.groupIndex in activeTrackGroups.indices) {
            val group = activeTrackGroups[info.groupIndex]
            builder.addOverride(TrackSelectionOverride(group.mediaTrackGroup, info.trackIndex))
        }
        player.trackSelectionParameters = builder.build()
    }

    fun selectAudioTrack(info: AudioTrackInfo) {
        val player = _exoPlayer.value ?: return
        if (info.groupIndex !in activeTrackGroups.indices) return
        val group = activeTrackGroups[info.groupIndex]
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .clearOverridesOfType(C.TRACK_TYPE_AUDIO)
            .addOverride(TrackSelectionOverride(group.mediaTrackGroup, info.trackIndex))
            .build()
    }

    fun selectSubtitleTrack(info: SubtitleTrackInfo?) {
        val player = _exoPlayer.value ?: return
        val builder = player.trackSelectionParameters.buildUpon()
            .clearOverridesOfType(C.TRACK_TYPE_TEXT)
        if (info == null) {
            builder.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
        } else if (info.groupIndex in activeTrackGroups.indices) {
            val group = activeTrackGroups[info.groupIndex]
            builder.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
            builder.addOverride(TrackSelectionOverride(group.mediaTrackGroup, info.trackIndex))
        }
        player.trackSelectionParameters = builder.build()
    }

    fun setTeletextOpen(open: Boolean) {
        val prev = _teletextState.value
        _teletextState.value = prev.copy(isOpen = open, digitBuffer = "")
        if (open) {
            // Auto-enable Teletext or primary caption track so Media3 emits cues when present
            val tracks = _subtitleTracks.value
            if (tracks.isNotEmpty() && tracks.none { it.isSelected }) {
                val target = tracks.firstOrNull { it.isTeletext } ?: tracks.first()
                selectSubtitleTrack(target)
            }
            startTeletextReader()
        } else {
            teletextSnifferJob?.cancel()
            teletextSnifferJob = null
        }
    }

    fun selectTeletextPage(page: Int) {
        val normalized = page.coerceIn(100, 899)
        _teletextState.value = _teletextState.value.copy(
            currentPage = normalized,
            digitBuffer = ""
        )
    }

    fun pressTeletextDigit(digit: Int) {
        if (digit !in 0..9) return
        val cur = _teletextState.value
        val nextBuf = (cur.digitBuffer + digit.toString()).take(3)
        if (nextBuf.length == 3) {
            val target = nextBuf.toIntOrNull()?.coerceIn(100, 899) ?: cur.currentPage
            _teletextState.value = cur.copy(
                currentPage = target,
                digitBuffer = ""
            )
        } else {
            _teletextState.value = cur.copy(digitBuffer = nextBuf)
        }
    }

    fun stepTeletextPage(delta: Int) {
        val cur = _teletextState.value
        val known = (setOf(100, 200, 300, 777, 888) + cur.livePages.keys).sorted()
        val target = if (cur.livePages.size >= 2) {
            val idx = known.indexOf(cur.currentPage)
            if (idx >= 0) known[(idx + delta + known.size) % known.size]
            else (cur.currentPage + delta).coerceIn(100, 899)
        } else {
            (cur.currentPage + delta).coerceIn(100, 899)
        }
        _teletextState.value = cur.copy(currentPage = target, digitBuffer = "")
    }

    fun toggleTeletextHold() {
        _teletextState.value = _teletextState.value.copy(isHold = !_teletextState.value.isHold)
    }

    fun toggleTeletextMix() {
        _teletextState.value = _teletextState.value.copy(isMixMode = !_teletextState.value.isMixMode)
    }

    fun toggleTeletextReveal() {
        _teletextState.value = _teletextState.value.copy(isReveal = !_teletextState.value.isReveal)
    }

    private fun startTeletextReader() {
        val resolved = lastResolvedStream ?: return
        val url = resolved.resolvedUrl
        if (!url.startsWith("http://", ignoreCase = true) &&
            !url.startsWith("https://", ignoreCase = true)
        ) {
            _teletextState.value = _teletextState.value.copy(
                signalStatusText = "Mode Teletext Lokal (EPG / Teknis / Teks)"
            )
            return
        }

        teletextSnifferJob?.cancel()
        teletextSnifferJob = scope.launch(Dispatchers.IO) {
            while (isActive && _teletextState.value.isOpen) {
                if (!_teletextState.value.isHold) {
                    runCatching {
                        val targetTsUrl = resolveSegmentUrlForTeletext(url, resolved.headers)
                        val reqBuilder = Request.Builder().url(targetTsUrl)
                        resolved.headers.forEach { (k, v) -> reqBuilder.addHeader(k, v) }
                        val call = okHttpClient.newCall(reqBuilder.build())
                        call.execute().use { resp ->
                            if (resp.isSuccessful) {
                                val contentType = resp.header("Content-Type").orEmpty().lowercase()
                                val stream = resp.body?.byteStream()
                                if (stream != null && !contentType.contains("mpegurl")) {
                                    val buffer = ByteArray(16 * 1024)
                                    var totalRead = 0
                                    val maxSampleBytes = 320 * 1024
                                    while (isActive && _teletextState.value.isOpen && totalRead < maxSampleBytes) {
                                        val read = stream.read(buffer)
                                        if (read <= 0) break
                                        totalRead += read
                                        val pages = ebuTeletextParser.feedTsBytes(buffer.copyOf(read))
                                        if (pages.isNotEmpty() && !_teletextState.value.isHold) {
                                            _teletextState.value = _teletextState.value.copy(
                                                livePages = pages,
                                                hasLiveEbuSignal = true,
                                                signalStatusText = "EBU Teletext Aktif (${pages.size} hal. DVB)"
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                    val cur = _teletextState.value
                    if (!cur.hasLiveEbuSignal && !cur.hasLiveCuesSignal) {
                        _teletextState.value = cur.copy(
                            signalStatusText = if (_subtitleTracks.value.isNotEmpty()) {
                                "Trek teks siaran siap • Tekan 888"
                            } else {
                                "Siap • Indeks, EPG (200), Teknis (300)"
                            }
                        )
                    }
                }
                delay(4500L)
            }
        }
    }

    private fun resolveSegmentUrlForTeletext(streamUrl: String, headers: Map<String, String>): String {
        val lower = streamUrl.lowercase()
        if (!lower.contains(".m3u8")) return streamUrl
        val reqBuilder = Request.Builder().url(streamUrl)
        headers.forEach { (k, v) -> reqBuilder.addHeader(k, v) }
        val playlistBody = okHttpClient.newCall(reqBuilder.build()).execute().use { resp ->
            if (!resp.isSuccessful) return streamUrl
            resp.body?.string()?.take(131_072).orEmpty()
        }
        val lines = playlistBody.lines().map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("#") }
        val candidate = lines.lastOrNull() ?: return streamUrl
        val resolvedUri = runCatching {
            java.net.URI(streamUrl).resolve(candidate).toString()
        }.getOrDefault(candidate)
        return if (resolvedUri.lowercase().contains(".m3u8")) {
            val subBuilder = Request.Builder().url(resolvedUri)
            headers.forEach { (k, v) -> subBuilder.addHeader(k, v) }
            val subBody = okHttpClient.newCall(subBuilder.build()).execute().use { r2 ->
                if (!r2.isSuccessful) return resolvedUri
                r2.body?.string()?.take(131_072).orEmpty()
            }
            val subSeg = subBody.lines().map { it.trim() }.lastOrNull { it.isNotEmpty() && !it.startsWith("#") }
            if (subSeg != null) {
                runCatching { java.net.URI(resolvedUri).resolve(subSeg).toString() }.getOrDefault(resolvedUri)
            } else resolvedUri
        } else {
            resolvedUri
        }
    }

    fun togglePlayPause() {
        _exoPlayer.value?.let {
            if (it.isPlaying) it.pause() else it.play()
            return
        }
        androidMediaPlayer?.let {
            if (it.isPlaying) {
                it.pause()
                _isPlaying.value = false
            } else {
                it.start()
                _isPlaying.value = true
            }
        }
    }

    fun stopAndRelease() {
        loadJob?.cancel()
        telemetryJob?.cancel()
        teletextSnifferJob?.cancel()
        releaseExoOnly()
        releaseLegacyOnly()
        _isPlaying.value = false
        _isBuffering.value = false
    }

    private fun releaseExoOnly() {
        telemetryJob?.cancel()
        _exoPlayer.value?.release()
        _exoPlayer.value = null
    }

    private fun releaseLegacyOnly() {
        runCatching { androidMediaPlayer?.stop() }
        runCatching { androidMediaPlayer?.release() }
        androidMediaPlayer = null
    }
}
