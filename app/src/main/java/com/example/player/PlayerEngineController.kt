package com.example.player

import android.content.Context
import android.media.MediaMetadata
import android.media.MediaPlayer
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.view.Surface
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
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
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.TransferListener
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlaybackException
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.audio.AudioCapabilities
import androidx.media3.exoplayer.audio.AudioRendererEventListener
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.hls.DefaultHlsExtractorFactory
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.LoadEventInfo
import androidx.media3.exoplayer.source.MediaLoadData
import androidx.media3.exoplayer.source.UnrecognizedInputFormatException
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.exoplayer.upstream.DefaultBandwidthMeter
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.ts.DefaultTsPayloadReaderFactory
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
import okhttp3.CookieJar
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.ByteArrayOutputStream

@OptIn(UnstableApi::class)
class ManagedPlayerInstance(
    private val context: Context,
    private val clientProvider: () -> OkHttpClient,
    private val scope: CoroutineScope,
    private val allowMediaSession: Boolean = true
) {
    private val okHttpClient: OkHttpClient
        get() = clientProvider()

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
    private var legacySurface: Surface? = null
    private var activeDecoder: DecoderEngine = DecoderEngine.EXOPLAYER
    private var currentChannel: Channel? = null
    private var lastResolvedStream: ResolvedStream? = null
    private var telemetryJob: Job? = null
    private var loadJob: Job? = null
    private var teletextSnifferJob: Job? = null
    private var tsProbeJob: Job? = null
    private var ebuTeletextParser = EbuTeletextParser()
    private var parsedTsMeta: ParsedTsElementaryMetadata? = null
    private val tsMetaLock = Any()
    private val tsMetaCaptureBuffer = ByteArrayOutputStream()
    private var tsMetaParsedOnce = false
    private val teletextParseLock = Any()
    private var activeTrackGroups: List<Tracks.Group> = emptyList()
    private val liveCueLines = mutableListOf<String>()
    private var measuredBitrateBps: Int = 0
    private var lastTrackVideoBitrateBps: Int = 0
    private var lastTrackAudioBitrateBps: Int = 0
    private var activeBandwidthMeter: DefaultBandwidthMeter? = null

    private var mediaSessionEnabled: Boolean = allowMediaSession
    private var mediaSession: MediaSession? = null
    private var onMediaNext: (() -> Unit)? = null
    private var onMediaPrev: (() -> Unit)? = null
    private var onMediaStopSession: (() -> Unit)? = null

    fun setMediaSessionNavigationCallbacks(
        onNext: () -> Unit,
        onPrev: () -> Unit,
        onStopSession: () -> Unit
    ) {
        onMediaNext = onNext
        onMediaPrev = onPrev
        onMediaStopSession = onStopSession
    }

    fun setMediaSessionEnabled(enabled: Boolean) {
        mediaSessionEnabled = enabled && allowMediaSession
        if (!mediaSessionEnabled) {
            releaseMediaSession()
        } else if (currentChannel != null && (_exoPlayer.value != null || androidMediaPlayer != null)) {
            syncMediaSession()
        }
    }

    fun setAudioChannelMode(mode: AudioChannelMode) {
        audioProcessor.mode = mode
        _techInfo.value = _techInfo.value.copy(audioChannelMode = mode)
    }

    fun setMuted(muted: Boolean) {
        val vol = if (muted) 0f else 1f
        _exoPlayer.value?.volume = vol
        runCatching { androidMediaPlayer?.setVolume(vol, vol) }
    }

    fun attachLegacySurface(surface: Surface?) {
        legacySurface = surface
        runCatching {
            androidMediaPlayer?.setSurface(surface)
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
        currentChannel = fakeChannel
        resetSessionParsers()
        syncMediaSession(PlaybackState.STATE_BUFFERING)
        loadJob?.cancel()
        loadJob = scope.launch {
            val uri = if (isExternalSaf) Uri.parse(uriOrPath) else Uri.fromFile(java.io.File(uriOrPath))
            val s = uri.toString()
            prepareExoPlayer(
                channel = fakeChannel,
                resolved = ResolvedStream(s, s, null, "Rekaman Lokal", emptyMap()),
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
        resetSessionParsers()
        syncMediaSession(PlaybackState.STATE_BUFFERING)

        loadJob?.cancel()
        teletextSnifferJob?.cancel()
        tsProbeJob?.cancel()
        _teletextState.value = _teletextState.value.copy(
            currentPage = 100,
            digitBuffer = "",
            hasManualPageSelection = false,
            livePages = emptyMap(),
            liveCueLines = emptyList(),
            hasLiveEbuSignal = false,
            hasLiveCuesSignal = false,
            signalStatusText = "Menunggu sinyal Teletext bawaan streaming..."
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

    private fun resetSessionParsers() {
        parsedTsMeta = null
        synchronized(tsMetaLock) {
            tsMetaCaptureBuffer.reset()
            tsMetaParsedOnce = false
        }
        synchronized(teletextParseLock) {
            ebuTeletextParser = EbuTeletextParser()
        }
        liveCueLines.clear()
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
                    syncMediaSession(PlaybackState.STATE_PLAYING)
                    _techInfo.value = _techInfo.value.copy(
                        width = videoWidth,
                        height = videoHeight,
                        videoCodec = if (decoder == DecoderEngine.MEDIA_PLAYER_PLUS) "MediaPlayer+ HTTP" else "Android MediaPlayer"
                    )
                }
                setOnErrorListener { _, what, extra ->
                    _isBuffering.value = false
                    syncMediaSession(PlaybackState.STATE_ERROR)
                    _errorMessage.value = "MediaPlayer error ($what/$extra) — coba ganti codec ke ExoPlayer"
                    true
                }
                val uri = Uri.parse(resolved.resolvedUrl)
                setDataSource(context, uri, resolved.headers)
                legacySurface?.let { setSurface(it) }
                prepareAsync()
            }
            androidMediaPlayer = mp
        } catch (e: Exception) {
            _isBuffering.value = false
            syncMediaSession(PlaybackState.STATE_ERROR)
            _errorMessage.value = e.message ?: "Gagal membuka stream di MediaPlayer"
        }
    }

    private fun prepareExoPlayer(
        channel: Channel,
        resolved: ResolvedStream,
        decoder: DecoderEngine,
        preferAudioDescription: Boolean,
        retryAttempt: Int = 0,
        containerFallbackAttempt: Int = 0,
        forceNoCookies: Boolean = false
    ) {
        releaseLegacyOnly()
        releaseExoOnly()
        _usingLegacyMediaPlayer.value = false

        val drmConfig = ClearKeyDrmHelper.parseChannelDrm(channel)
        val localClearKeyManager = ClearKeyDrmHelper.buildLocalClearKeyManager(drmConfig)

        val clientForPlayback = if (forceNoCookies) {
            okHttpClient.newBuilder().cookieJar(CookieJar.NO_COOKIES).build()
        } else {
            okHttpClient
        }
        val ua = resolved.headers.entries
            .firstOrNull { it.key.equals("User-Agent", ignoreCase = true) }
            ?.value
            ?: StreamResolver.DEFAULT_BROWSER_UA
        val extraProperties = resolved.headers
            .filterKeys { !it.equals("User-Agent", ignoreCase = true) }

        val httpFactory = OkHttpDataSource.Factory(clientForPlayback).apply {
            if (extraProperties.isNotEmpty()) {
                setDefaultRequestProperties(extraProperties)
            }
            setUserAgent(ua)
        }

        val audioCapabilities = AudioCapabilities.getCapabilities(context, AudioAttributes.DEFAULT, null)
        val renderersFactory = object : DefaultRenderersFactory(context) {
            override fun buildAudioSink(
                context: Context,
                enableFloatOutput: Boolean,
                enableAudioTrackPlaybackParams: Boolean
            ): AudioSink {
                return DefaultAudioSink.Builder(context)
                    .setAudioCapabilities(audioCapabilities)
                    .setAudioProcessors(arrayOf(audioProcessor))
                    .setEnableFloatOutput(true)
                    .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
                    .build()
            }

            override fun buildAudioRenderers(
                context: Context,
                extensionRendererMode: Int,
                mediaCodecSelector: MediaCodecSelector,
                enableDecoderFallback: Boolean,
                audioSink: AudioSink,
                eventHandler: Handler,
                eventListener: AudioRendererEventListener,
                out: ArrayList<Renderer>
            ) {
                // Handle MPEG-1/2 Audio Layer II (MP2) in software when needed without invoking c2.android.mp3.decoder
                out.add(MpegLayer2AudioRenderer(eventHandler, eventListener, audioSink))
                super.buildAudioRenderers(
                    context,
                    extensionRendererMode,
                    mediaCodecSelector,
                    enableDecoderFallback,
                    audioSink,
                    eventHandler,
                    eventListener,
                    out
                )
            }
        }.apply {
            setEnableDecoderFallback(true)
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
                else -> {
                    setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON)
                }
            }
        }

        val trackSelector = DefaultTrackSelector(context).apply {
            val paramsBuilder = buildUponParameters()
                .setAllowVideoMixedMimeTypeAdaptiveness(true)
                .setAllowAudioMixedMimeTypeAdaptiveness(true)
                .setAllowAudioMixedSampleRateAdaptiveness(true)
                .setAllowAudioMixedChannelCountAdaptiveness(true)
            if (preferAudioDescription) {
                paramsBuilder.setPreferredAudioRoleFlags(C.ROLE_FLAG_DESCRIBES_VIDEO)
            }
            setParameters(paramsBuilder)
        }

        val upstreamBaseFactory = DefaultDataSource.Factory(context, httpFactory)
        val tappedDataSourceFactory = DataSource.Factory {
            TsTapDataSource(upstreamBaseFactory.createDataSource()) { chunk ->
                handleTappedTsChunk(chunk)
            }
        }

        val tsFlags = DefaultTsPayloadReaderFactory.FLAG_ALLOW_NON_IDR_KEYFRAMES or
            DefaultTsPayloadReaderFactory.FLAG_DETECT_ACCESS_UNITS or
            DefaultTsPayloadReaderFactory.FLAG_ENABLE_HDMV_DTS_AUDIO_STREAMS

        val extractorsFactory = DefaultExtractorsFactory()
            .setConstantBitrateSeekingEnabled(true)
            .setTsExtractorFlags(tsFlags)
            .setTsExtractorTimestampSearchBytes(1_000_000)

        val mediaSourceFactory = if (resolved.mimeType == MimeTypes.APPLICATION_M3U8) {
            HlsMediaSource.Factory(tappedDataSourceFactory)
                .setExtractorFactory(DefaultHlsExtractorFactory(tsFlags, true))
                .setAllowChunklessPreparation(true)
                .apply {
                    if (localClearKeyManager != null) {
                        setDrmSessionManagerProvider { localClearKeyManager }
                    }
                }
        } else {
            DefaultMediaSourceFactory(tappedDataSourceFactory, extractorsFactory).apply {
                if (localClearKeyManager != null) {
                    setDrmSessionManagerProvider { localClearKeyManager }
                }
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
            private var tsProbedThisSession = false
            private var audioDisabledAfterError = false

            override fun onPlaybackStateChanged(playbackState: Int) {
                _isBuffering.value = playbackState == Player.STATE_BUFFERING
                _isPlaying.value = player.isPlaying
                when (playbackState) {
                    Player.STATE_BUFFERING -> syncMediaSession(PlaybackState.STATE_BUFFERING)
                    Player.STATE_READY -> {
                        _errorMessage.value = null
                        updateTracksAndTech(player, drmConfig?.schemeLabel ?: "Bebas Enkripsi (FTA)")
                        syncMediaSession(if (player.isPlaying) PlaybackState.STATE_PLAYING else PlaybackState.STATE_PAUSED)
                        if (!tsProbedThisSession && resolved.resolvedUrl.contains(".m3u8", ignoreCase = true)) {
                            tsProbedThisSession = true
                            probeTsMetadataIfHttp(resolved)
                        }
                    }
                    Player.STATE_ENDED -> syncMediaSession(PlaybackState.STATE_STOPPED)
                }
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                _isPlaying.value = isPlaying
                syncMediaSession(if (isPlaying) PlaybackState.STATE_PLAYING else PlaybackState.STATE_PAUSED)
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
                val httpCode = findInvalidResponseCode(error)
                if (httpCode != null && httpCode in setOf(400, 401, 403, 406) && retryAttempt < 3) {
                    val nextAttempt = retryAttempt + 1
                    val nextResolved: ResolvedStream
                    val nextNoCookies: Boolean
                    when (nextAttempt) {
                        1 -> {
                            val keptRef = resolved.headers["Referer"]
                            val h = buildMap<String, String> {
                                put("User-Agent", "VLC/3.0.20 LibVLC/3.0.20")
                                put("Accept", "*/*")
                                if (!keptRef.isNullOrBlank()) put("Referer", keptRef)
                            }
                            nextResolved = resolved.copy(
                                resolvedUrl = resolved.originalUrl,
                                headers = h
                            )
                            nextNoCookies = false
                        }
                        2 -> {
                            nextResolved = resolved.copy(
                                resolvedUrl = resolved.originalUrl,
                                headers = mapOf(
                                    "User-Agent" to "Lavf/60.16.100",
                                    "Accept" to "*/*"
                                )
                            )
                            nextNoCookies = true
                        }
                        else -> {
                            nextResolved = resolved.copy(
                                resolvedUrl = resolved.originalUrl,
                                mimeType = null,
                                headers = mapOf(
                                    "User-Agent" to "Dalvik/2.1.0 (Linux; U; Android 13)",
                                    "Accept" to "*/*"
                                )
                            )
                            nextNoCookies = true
                        }
                    }
                    lastResolvedStream = nextResolved
                    loadJob?.cancel()
                    loadJob = scope.launch {
                        prepareExoPlayer(
                            channel = channel,
                            resolved = nextResolved,
                            decoder = decoder,
                            preferAudioDescription = preferAudioDescription,
                            retryAttempt = nextAttempt,
                            containerFallbackAttempt = containerFallbackAttempt,
                            forceNoCookies = nextNoCookies
                        )
                    }
                    return
                }

                // Retry briefly when HDHomeRun / TVHeadend / KonomiTV tuner or encoder is warming up (502/503/504)
                if (httpCode != null && httpCode in setOf(502, 503, 504) && retryAttempt < 2) {
                    val nextAttempt = retryAttempt + 1
                    loadJob?.cancel()
                    loadJob = scope.launch {
                        delay(700L)
                        prepareExoPlayer(
                            channel = channel,
                            resolved = resolved,
                            decoder = decoder,
                            preferAudioDescription = preferAudioDescription,
                            retryAttempt = nextAttempt,
                            containerFallbackAttempt = containerFallbackAttempt,
                            forceNoCookies = forceNoCookies
                        )
                    }
                    return
                }

                // Container / manifest mismatch fallback (e.g., Astra /play/ without .m3u8 or mislabeled MPEG-TS)
                val isContainerOrManifestError = error.errorCode in setOf(
                    PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED,
                    PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED,
                    PlaybackException.ERROR_CODE_PARSING_MANIFEST_MALFORMED,
                    PlaybackException.ERROR_CODE_PARSING_MANIFEST_UNSUPPORTED
                ) || hasUnrecognizedInputFormat(error)
                if (isContainerOrManifestError && containerFallbackAttempt < 2) {
                    val nextMime = when {
                        containerFallbackAttempt == 0 && resolved.mimeType == MimeTypes.VIDEO_MP2T ->
                            MimeTypes.APPLICATION_M3U8
                        containerFallbackAttempt == 0 && resolved.mimeType == MimeTypes.APPLICATION_M3U8 ->
                            MimeTypes.VIDEO_MP2T
                        containerFallbackAttempt == 0 -> MimeTypes.VIDEO_MP2T
                        else -> null
                    }
                    val nextResolved = resolved.copy(
                        resolvedUrl = resolved.originalUrl,
                        mimeType = nextMime
                    )
                    lastResolvedStream = nextResolved
                    loadJob?.cancel()
                    loadJob = scope.launch {
                        prepareExoPlayer(
                            channel = channel,
                            resolved = nextResolved,
                            decoder = decoder,
                            preferAudioDescription = preferAudioDescription,
                            retryAttempt = retryAttempt,
                            containerFallbackAttempt = containerFallbackAttempt + 1,
                            forceNoCookies = forceNoCookies
                        )
                    }
                    return
                }

                val exoErr = error as? ExoPlaybackException
                val failedMime = exoErr?.rendererFormat?.sampleMimeType.orEmpty()
                if (!audioDisabledAfterError &&
                    exoErr != null &&
                    exoErr.type == ExoPlaybackException.TYPE_RENDERER &&
                    failedMime.startsWith("audio/")
                ) {
                    audioDisabledAfterError = true
                    trackSelector.setParameters(
                        trackSelector.buildUponParameters().setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, true)
                    )
                    player.prepare()
                    player.playWhenReady = true
                    _errorMessage.value = "Dekoder audio ($failedMime) tidak tersedia — memutar video"
                    return
                }
                _isBuffering.value = false
                syncMediaSession(PlaybackState.STATE_ERROR)
                _errorMessage.value = if (httpCode != null) {
                    "Server menolak akses stream (HTTP $httpCode)"
                } else {
                    "Playback error (${error.errorCodeName}): ${error.message ?: "Stream tidak tersedia"}"
                }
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

        _exoPlayer.value = player
        player.setMediaItem(mediaItemBuilder.build())
        player.playWhenReady = true
        player.prepare()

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

        val channels = (aFmt?.channelCount ?: selectedAudio?.channels ?: 0).coerceAtLeast(0)
        val sampleRate = (aFmt?.sampleRate ?: selectedAudio?.sampleRate ?: 0).coerceAtLeast(0)
        val tsMeta = parsedTsMeta
        val vFields = StreamMediaMetadataExtractor.deriveVideoFields(vFmt, tsMeta, width, height)
        val aFields = StreamMediaMetadataExtractor.deriveAudioFields(aFmt, tsMeta, channels, sampleRate)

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
            audioSampleRate = sampleRate,
            audioChannels = channels,
            audioChannelMode = audioProcessor.mode,
            hasAudioDescription = aList.any { it.isAudioDescription },
            subtitleStandards = sList.map { it.standardTag }.distinct(),
            hasTeletext = sList.any { it.isTeletext },
            drmScheme = drmLabel,
            droppedFrames = player.videoDecoderCounters?.droppedBufferCount ?: 0,
            bufferedMs = player.totalBufferedDuration,
            videoPid = vFields["pid"] ?: "-",
            videoFormatVersion = vFields["version"] ?: "-",
            videoProfile = vFields["profile"] ?: "-",
            videoLevel = vFields["level"] ?: "-",
            videoFormatSettings = vFields["settings"] ?: "-",
            videoCodecId = vFields["codecId"] ?: "-",
            videoBitrateMode = vFields["bitrateMode"] ?: "-",
            displayAspectRatio = vFields["dar"] ?: "-",
            colorSpace = vFields["colorSpace"] ?: "-",
            chromaSubsampling = vFields["chroma"] ?: "-",
            bitDepth = vFields["bitDepth"] ?: "-",
            scanType = vFields["scanType"] ?: "-",
            scanOrder = vFields["scanOrder"] ?: "-",
            colorPrimaries = vFields["primaries"] ?: "-",
            transferCharacteristics = vFields["transfer"] ?: "-",
            matrixCoefficients = vFields["matrix"] ?: "-",
            audioPid = aFields["pid"] ?: "-",
            audioFormatInfo = aFields["formatInfo"] ?: "-",
            audioFormatVersion = aFields["formatVersion"] ?: "-",
            audioMuxingMode = aFields["muxMode"] ?: "-",
            audioCodecId = aFields["codecId"] ?: "-",
            audioBitrateMode = aFields["bitrateMode"] ?: "-",
            audioChannelLayout = aFields["layout"] ?: "-",
            audioFrameRate = aFields["fps"] ?: "-",
            audioCompressionMode = aFields["compression"] ?: "-",
            audioDelayRelativeToVideo = aFields["delay"] ?: "-"
        )
    }

    private fun probeTsMetadataIfHttp(resolved: ResolvedStream) {
        val url = resolved.resolvedUrl
        if (!url.startsWith("http://", true) && !url.startsWith("https://", true)) return
        tsProbeJob?.cancel()
        tsProbeJob = scope.launch(Dispatchers.IO) {
            runCatching {
                val targetTsUrl = resolveSegmentUrlForTeletext(url, resolved.headers)
                val reqBuilder = Request.Builder().url(targetTsUrl)
                resolved.headers.forEach { (k, v) -> reqBuilder.header(k, v) }
                okHttpClient.newCall(reqBuilder.build()).execute().use { resp ->
                    if (resp.isSuccessful) {
                        val contentType = resp.header("Content-Type").orEmpty().lowercase()
                        val stream = resp.body?.byteStream()
                        if (stream != null && !contentType.contains("mpegurl")) {
                            val collected = java.io.ByteArrayOutputStream()
                            val buf = ByteArray(16 * 1024)
                            while (collected.size() < 240 * 1024) {
                                val r = stream.read(buf)
                                if (r <= 0) break
                                collected.write(buf, 0, r)
                            }
                            val parsed = StreamMediaMetadataExtractor.parseTsSegment(collected.toByteArray())
                            if (parsed.videoPid != null || parsed.audioPid != null) {
                                parsedTsMeta = parsed
                            }
                        }
                    }
                }
            }
        }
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
            digitBuffer = "",
            hasManualPageSelection = true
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
                digitBuffer = "",
                hasManualPageSelection = true
            )
        } else {
            _teletextState.value = cur.copy(digitBuffer = nextBuf)
        }
    }

    fun stepTeletextPage(delta: Int) {
        val cur = _teletextState.value
        val streamPages = buildSet {
            addAll(cur.livePages.keys)
            if (cur.hasLiveCuesSignal) add(888)
        }.sorted()
        val target = if (streamPages.size >= 2) {
            val idx = streamPages.indexOf(cur.currentPage)
            if (idx >= 0) streamPages[(idx + delta + streamPages.size) % streamPages.size]
            else streamPages.first()
        } else if (streamPages.size == 1) {
            streamPages.first()
        } else {
            (cur.currentPage + delta).coerceIn(100, 899)
        }
        _teletextState.value = cur.copy(
            currentPage = target,
            digitBuffer = "",
            hasManualPageSelection = true
        )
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

    private fun handleTappedTsChunk(chunk: ByteArray) {
        if (chunk.isEmpty()) return

        // Capture up to 240 KB once per stream to inspect PAT/PMT/PIDs/scan order/PTS delay without opening a second HTTP connection
        if (!tsMetaParsedOnce) {
            var batchToParse: ByteArray? = null
            synchronized(tsMetaLock) {
                if (!tsMetaParsedOnce) {
                    if (tsMetaCaptureBuffer.size() < 240 * 1024) {
                        val space = (240 * 1024) - tsMetaCaptureBuffer.size()
                        tsMetaCaptureBuffer.write(chunk, 0, minOf(chunk.size, space))
                    }
                    if (tsMetaCaptureBuffer.size() >= 96 * 1024) {
                        tsMetaParsedOnce = true
                        batchToParse = tsMetaCaptureBuffer.toByteArray()
                        tsMetaCaptureBuffer.reset()
                    }
                }
            }
            if (batchToParse != null) {
                val bytes = batchToParse!!
                scope.launch(Dispatchers.Default) {
                    val parsed = StreamMediaMetadataExtractor.parseTsSegment(bytes)
                    if (parsed.videoPid != null || parsed.audioPid != null) {
                        parsedTsMeta = parsed
                    }
                }
            }
        }

        // Feed live EBU Teletext packets directly from ExoPlayer's active TS stream
        val curState = _teletextState.value
        if (curState.isOpen && !curState.isHold) {
            scope.launch(Dispatchers.Default) {
                val pages = synchronized(teletextParseLock) {
                    ebuTeletextParser.feedTsBytes(chunk)
                }
                if (pages.isNotEmpty()) {
                    val latest = _teletextState.value
                    if (!latest.isHold) {
                        val autoPage = if (!latest.hasManualPageSelection && !pages.containsKey(latest.currentPage)) {
                            pages.keys.sorted().firstOrNull() ?: latest.currentPage
                        } else {
                            latest.currentPage
                        }
                        _teletextState.value = latest.copy(
                            currentPage = autoPage,
                            livePages = pages,
                            hasLiveEbuSignal = true,
                            signalStatusText = "EBU Teletext Aktif (${pages.size} hal. stream)"
                        )
                    }
                }
            }
        }
    }

    private fun startTeletextReader() {
        val cur = _teletextState.value
        if (!cur.hasLiveEbuSignal && !cur.hasLiveCuesSignal) {
            _teletextState.value = cur.copy(
                signalStatusText = if (_subtitleTracks.value.isNotEmpty()) {
                    "Trek teks siaran siap • Tekan 888"
                } else {
                    "Menunggu paket EBU Teletext (PES 0xBD) dari stream..."
                }
            )
        }
    }

    private fun resolveSegmentUrlForTeletext(streamUrl: String, headers: Map<String, String>): String {
        val lower = streamUrl.lowercase()
        if (!lower.contains(".m3u8")) return streamUrl
        val reqBuilder = Request.Builder().url(streamUrl)
        headers.forEach { (k, v) -> reqBuilder.header(k, v) }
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
            headers.forEach { (k, v) -> subBuilder.header(k, v) }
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

    private fun findInvalidResponseCode(error: Throwable?): Int? {
        var cur: Throwable? = error
        var depth = 0
        while (cur != null && depth < 10) {
            if (cur is HttpDataSource.InvalidResponseCodeException) {
                return cur.responseCode
            }
            cur = cur.cause
            depth++
        }
        return null
    }

    private fun hasUnrecognizedInputFormat(error: Throwable?): Boolean {
        var cur: Throwable? = error
        var depth = 0
        while (cur != null && depth < 10) {
            if (cur is UnrecognizedInputFormatException) {
                return true
            }
            cur = cur.cause
            depth++
        }
        return false
    }

    private fun ensureMediaSession(): MediaSession? {
        if (!allowMediaSession || !mediaSessionEnabled) return null
        mediaSession?.let { return it }
        return runCatching {
            val session = MediaSession(context, "WePlayerSession")
            session.setCallback(
                object : MediaSession.Callback() {
                    override fun onPlay() {
                        val player = _exoPlayer.value
                        if (player != null) {
                            player.play()
                        } else {
                            runCatching { androidMediaPlayer?.start() }
                            _isPlaying.value = true
                            syncMediaSession(PlaybackState.STATE_PLAYING)
                        }
                    }

                    override fun onPause() {
                        val player = _exoPlayer.value
                        if (player != null) {
                            player.pause()
                        } else {
                            runCatching { androidMediaPlayer?.pause() }
                            _isPlaying.value = false
                            syncMediaSession(PlaybackState.STATE_PAUSED)
                        }
                    }

                    override fun onStop() {
                        onMediaStopSession?.invoke() ?: stopAndRelease()
                    }

                    override fun onSkipToNext() {
                        onMediaNext?.invoke()
                    }

                    override fun onSkipToPrevious() {
                        onMediaPrev?.invoke()
                    }
                },
                Handler(Looper.getMainLooper())
            )
            session.isActive = true
            mediaSession = session
            session
        }.getOrNull()
    }

    private fun syncMediaSession(stateOverride: Int? = null) {
        if (!allowMediaSession || !mediaSessionEnabled) {
            releaseMediaSession()
            return
        }
        val session = ensureMediaSession() ?: return
        val ch = currentChannel
        val stateCode = stateOverride ?: when {
            _isBuffering.value -> PlaybackState.STATE_BUFFERING
            _isPlaying.value -> PlaybackState.STATE_PLAYING
            else -> PlaybackState.STATE_PAUSED
        }
        val actions = PlaybackState.ACTION_PLAY or
            PlaybackState.ACTION_PAUSE or
            PlaybackState.ACTION_PLAY_PAUSE or
            PlaybackState.ACTION_STOP or
            PlaybackState.ACTION_SKIP_TO_NEXT or
            PlaybackState.ACTION_SKIP_TO_PREVIOUS
        val pbState = PlaybackState.Builder()
            .setActions(actions)
            .setState(stateCode, PlaybackState.PLAYBACK_POSITION_UNKNOWN, 1.0f)
            .build()
        session.setPlaybackState(pbState)

        if (ch != null) {
            val meta = MediaMetadata.Builder()
                .putString(MediaMetadata.METADATA_KEY_TITLE, ch.name)
                .putString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE, ch.name)
                .putString(MediaMetadata.METADATA_KEY_ARTIST, ch.groupTitle.ifBlank { "WePlayer" })
                .putString(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE, ch.groupTitle)
                .build()
            session.setMetadata(meta)
        }
        session.isActive = true
    }

    private fun releaseMediaSession() {
        val old = mediaSession ?: return
        mediaSession = null
        runCatching {
            val stopped = PlaybackState.Builder()
                .setState(PlaybackState.STATE_STOPPED, PlaybackState.PLAYBACK_POSITION_UNKNOWN, 0f)
                .build()
            old.setPlaybackState(stopped)
            old.isActive = false
            old.release()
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
                syncMediaSession(PlaybackState.STATE_PAUSED)
            } else {
                it.start()
                _isPlaying.value = true
                syncMediaSession(PlaybackState.STATE_PLAYING)
            }
        }
    }

    fun stopAndRelease() {
        loadJob?.cancel()
        telemetryJob?.cancel()
        teletextSnifferJob?.cancel()
        tsProbeJob?.cancel()
        releaseExoOnly()
        releaseLegacyOnly()
        releaseMediaSession()
        _isPlaying.value = false
        _isBuffering.value = false
    }

    private fun releaseExoOnly() {
        telemetryJob?.cancel()
        val oldPlayer = _exoPlayer.value
        _exoPlayer.value = null
        if (oldPlayer != null) {
            runCatching {
                oldPlayer.playWhenReady = false
                oldPlayer.stop()
                oldPlayer.clearVideoSurface()
                oldPlayer.release()
            }
        }
    }

    private fun releaseLegacyOnly() {
        runCatching { androidMediaPlayer?.setSurface(null) }
        runCatching { androidMediaPlayer?.stop() }
        runCatching { androidMediaPlayer?.release() }
        androidMediaPlayer = null
    }
}

@OptIn(UnstableApi::class)
private class TsTapDataSource(
    private val upstream: DataSource,
    private val onTsChunk: (ByteArray) -> Unit
) : DataSource {

    private var looksLikeTs: Boolean? = null

    override fun addTransferListener(transferListener: TransferListener) {
        upstream.addTransferListener(transferListener)
    }

    override fun open(dataSpec: DataSpec): Long {
        looksLikeTs = null
        return upstream.open(dataSpec)
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        val bytesRead = upstream.read(buffer, offset, length)
        if (bytesRead > 0) {
            if (looksLikeTs == null) {
                looksLikeTs = detectTsSignature(buffer, offset, bytesRead)
            }
            if (looksLikeTs == true) {
                val copy = ByteArray(bytesRead)
                System.arraycopy(buffer, offset, copy, 0, bytesRead)
                onTsChunk(copy)
            }
        }
        return bytesRead
    }

    override fun getUri(): Uri? = upstream.uri

    override fun getResponseHeaders(): Map<String, List<String>> = upstream.responseHeaders

    override fun close() {
        looksLikeTs = null
        upstream.close()
    }

    private fun detectTsSignature(buf: ByteArray, off: Int, len: Int): Boolean? {
        if (len < 16) return null
        val first = buf[off].toInt() and 0xFF
        // Ignore UTF-8 text playlists / XML manifests (#EXTM3U, <MPD, etc.)
        if (first == '#'.code || first == '<'.code || first == '{'.code) return false
        for (i in 0 until minOf(len, 512)) {
            if ((buf[off + i].toInt() and 0xFF) == 0x47) {
                if (i + 188 < len) {
                    if ((buf[off + i + 188].toInt() and 0xFF) == 0x47) return true
                } else if (i == 0) {
                    return true
                }
            }
        }
        return if (len >= 512) false else null
    }
}
