package com.example.player

import android.content.Context
import android.media.MediaCodec
import android.media.MediaCodecList
import android.media.MediaFormat
import android.media.MediaMetadata
import android.media.MediaPlayer
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.Surface
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.FileTypes
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.common.text.CueGroup
import androidx.media3.common.util.TimestampAdjuster
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.TransferListener
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlaybackException
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.analytics.PlayerId
import androidx.media3.exoplayer.audio.AudioCapabilities
import androidx.media3.exoplayer.audio.AudioRendererEventListener
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.audio.DefaultAudioTrackBufferSizeProvider
import androidx.media3.exoplayer.hls.BundledHlsMediaChunkExtractor
import androidx.media3.exoplayer.hls.DefaultHlsExtractorFactory
import androidx.media3.exoplayer.hls.HlsExtractorFactory
import androidx.media3.exoplayer.hls.HlsMediaChunkExtractor
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.exoplayer.mediacodec.MediaCodecDecoderException
import androidx.media3.exoplayer.mediacodec.MediaCodecRenderer
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.LoadEventInfo
import androidx.media3.exoplayer.source.MediaLoadData
import androidx.media3.exoplayer.source.UnrecognizedInputFormatException
import androidx.media3.exoplayer.text.TextOutput
import androidx.media3.exoplayer.text.TextRenderer
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.exoplayer.upstream.DefaultAllocator
import androidx.media3.exoplayer.upstream.DefaultBandwidthMeter
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import androidx.media3.exoplayer.video.MediaCodecVideoRenderer
import androidx.media3.exoplayer.video.VideoRendererEventListener
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.Extractor
import androidx.media3.extractor.ExtractorInput
import androidx.media3.extractor.ExtractorsFactory
import androidx.media3.extractor.ts.DefaultTsPayloadReaderFactory
import androidx.media3.extractor.ts.TsExtractor
import com.example.data.model.AspectRatioMode
import com.example.data.model.AudioChannelMode
import com.example.data.model.AudioTrackInfo
import com.example.data.model.Channel
import com.example.data.model.DecoderAccelerationMode
import com.example.data.model.DecoderEngine
import com.example.data.model.DeinterlaceMode
import com.example.data.model.HardwareCodecQualityMode
import com.example.data.model.StreamBufferSizeMode
import com.example.data.model.StreamTechInfo
import com.example.data.model.SubtitleTrackInfo
import com.example.data.model.VideoTrackInfo
import org.videolan.libvlc.util.VLCVideoLayout
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel as CoroutineChannel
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
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.abs
import kotlin.math.roundToInt

enum class StreamPlaybackStatus(val label: String) {
    IDLE("Siap"),
    LOADING("Memuat"),
    LIVE("LIVE"),
    BUFFERING("Buffering"),
    RECONNECTING("Menghubungkan ulang..."),
    FAILED("Gagal memutar")
}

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

    private val _usingLibVlc = MutableStateFlow(false)
    val usingLibVlc: StateFlow<Boolean> = _usingLibVlc.asStateFlow()

    private val _teletextState = MutableStateFlow(TeletextSessionState())
    val teletextState: StateFlow<TeletextSessionState> = _teletextState.asStateFlow()

    private val _playbackStatus = MutableStateFlow(StreamPlaybackStatus.IDLE)
    val playbackStatus: StateFlow<StreamPlaybackStatus> = _playbackStatus.asStateFlow()

    private val _reconnectAttempt = MutableStateFlow(0)
    val reconnectAttempt: StateFlow<Int> = _reconnectAttempt.asStateFlow()

    private val _statusDetail = MutableStateFlow("")
    val statusDetail: StateFlow<String> = _statusDetail.asStateFlow()

    private var androidMediaPlayer: MediaPlayer? = null
    private var legacySurface: Surface? = null
    private var legacyVideoRendered: Boolean = false
    private var legacyIsPrepared: Boolean = false
    private var libVlcAdapter: LibVlcPlayerAdapter? = null
    private var pendingLibVlcLayout: VLCVideoLayout? = null
    private var currentAspectRatioMode: AspectRatioMode = AspectRatioMode.FIT
    private var activeDecoder: DecoderEngine = DecoderEngine.EXOPLAYER
    private var currentAccelerationMode: DecoderAccelerationMode = DecoderAccelerationMode.AUTO
    private var currentQualityMode: HardwareCodecQualityMode = HardwareCodecQualityMode.AUTO
    private var currentAmlogicEnabled: Boolean = false
    private var currentUseDeviceBuiltInHardware: Boolean = true
    private var currentDisabledEngineCodecs: Set<String> = emptySet()
    private var currentBufferSizeMode: StreamBufferSizeMode = StreamBufferSizeMode.DEFAULT
    private var currentDeinterlaceMode: DeinterlaceMode = DeinterlaceMode.AUTO
    private var activeVideoDecoderName: String = "-"
    private var activeVideoDecoderIsHardware: Boolean? = null
    private var currentActiveUserAgent: String = StreamResolver.DEFAULT_BROWSER_UA
    private var currentActiveOrigin: String = ""
    private var currentActiveReferer: String = ""
    private var currentChannel: Channel? = null
    private var currentAudioMode: AudioChannelMode = AudioChannelMode.STEREO
    private var currentPreferAudioDescription: Boolean = false
    private var isLocalRecordingSession: Boolean = false
    private var lastResolvedStream: ResolvedStream? = null
    private var telemetryJob: Job? = null
    private var watchdogJob: Job? = null
    private var reconnectJob: Job? = null
    private var loadJob: Job? = null
    private var teletextSnifferJob: Job? = null
    private var teletextChunkChannel: CoroutineChannel<ByteArray>? = null
    private var teletextAutoSelectedTrack: Boolean = false
    private var tsProbeJob: Job? = null
    private var ebuTeletextParser = EbuTeletextParser()
    private var parsedTsMeta: ParsedTsElementaryMetadata? = null
    private val tsMetaLock = Any()
    private val tsMetaCaptureBuffer = ByteArrayOutputStream()
    private var tsMetaParsedOnce = false
    private val teletextParseLock = Any()
    private val liveCueLock = Any()
    private var activeTrackGroups: List<Tracks.Group> = emptyList()
    private val liveCueLines = mutableListOf<String>()
    private val liveByteCounter = AtomicLong(0L)
    private var lockedNominalFps: Float = 0f
    private var lastTrackVideoBitrateBps: Int = 0
    private var lastTrackAudioBitrateBps: Int = 0
    private var activeBandwidthMeter: DefaultBandwidthMeter? = null
    private var activeAutoReconnectCount: Int = 0
    private var hasReachedReadyThisLoad: Boolean = false
    private val quarantinedHwDecoders = ConcurrentHashMap.newKeySet<String>()
    private var activeSessionAccelerationOverride: DecoderAccelerationMode? = null
    private var activeDecoderFallbackReason: String = ""
    private var hwRetryCountForChannel: Int = 0
    private var disableAsyncQueueingForChannel: Boolean = false
    private var disableFrameRateChangeForChannel: Boolean = false
    @Volatile
    private var lastDiscontinuityAtMs: Long = 0L
    private val consecutiveDropBursts = AtomicInteger(0)
    private val isRunningOnEmulator: Boolean = PlaybackSyncPolicy.isEmulatorEnvironment()

    private val supports4kUhd: Boolean by lazy {
        runCatching {
            MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.any { info ->
                if (info.isEncoder) return@any false
                info.supportedTypes.any { type ->
                    if (!type.startsWith("video/", ignoreCase = true)) return@any false
                    val vc = info.getCapabilitiesForType(type)?.videoCapabilities ?: return@any false
                    vc.isSizeSupported(3840, 2160) || vc.isSizeSupported(2160, 3840)
                }
            }
        }.getOrDefault(false)
    }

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
        } else if (currentChannel != null && (_exoPlayer.value != null || androidMediaPlayer != null || _usingLibVlc.value)) {
            syncMediaSession()
        }
    }

    fun setAudioChannelMode(mode: AudioChannelMode) {
        audioProcessor.mode = mode
        _techInfo.value = _techInfo.value.copy(audioChannelMode = mode)
    }

    fun updateVideoProcessingSettings(
        accelerationMode: DecoderAccelerationMode,
        deinterlaceMode: DeinterlaceMode,
        qualityMode: HardwareCodecQualityMode = currentQualityMode,
        amlogicEnabled: Boolean = currentAmlogicEnabled,
        bufferSizeMode: StreamBufferSizeMode = currentBufferSizeMode,
        useDeviceBuiltInHardware: Boolean = currentUseDeviceBuiltInHardware,
        disabledEngineCodecs: Set<String> = currentDisabledEngineCodecs,
        reloadIfActive: Boolean = false
    ) {
        val accelChanged = currentAccelerationMode != accelerationMode
        val qualityChanged = currentQualityMode != qualityMode
        val amlogicChanged = currentAmlogicEnabled != amlogicEnabled
        val bufferChanged = currentBufferSizeMode != bufferSizeMode
        val deintChanged = currentDeinterlaceMode != deinterlaceMode
        val hwChanged = currentUseDeviceBuiltInHardware != useDeviceBuiltInHardware
        val disabledCodecsChanged = currentDisabledEngineCodecs != disabledEngineCodecs

        currentAccelerationMode = accelerationMode
        currentDeinterlaceMode = deinterlaceMode
        currentQualityMode = qualityMode
        currentAmlogicEnabled = amlogicEnabled
        currentBufferSizeMode = bufferSizeMode
        currentUseDeviceBuiltInHardware = useDeviceBuiltInHardware
        currentDisabledEngineCodecs = disabledEngineCodecs

        _exoPlayer.value?.let { player ->
            applyDeinterlaceVideoParams(player, deinterlaceMode)
        }
        _techInfo.value = _techInfo.value.copy(
            accelerationMode = accelerationMode,
            hardwareQualityMode = qualityMode,
            amlogicCodecEnabled = amlogicEnabled,
            useDeviceBuiltInHardware = useDeviceBuiltInHardware,
            streamBufferSizeMode = bufferSizeMode,
            deinterlaceMode = deinterlaceMode
        )

        if (reloadIfActive &&
            (accelChanged || qualityChanged || amlogicChanged || bufferChanged || hwChanged || disabledCodecsChanged) &&
            currentChannel != null &&
            !isLocalRecordingSession
        ) {
            reconnectCurrentChannel()
        } else if (reloadIfActive && deintChanged && currentChannel != null) {
            if (_usingLibVlc.value) {
                reconnectCurrentChannel()
            } else {
                _exoPlayer.value?.let { player ->
                    updateTracksAndTech(player, _techInfo.value.drmScheme)
                }
            }
        }
    }

    private fun applyDeinterlaceVideoParams(player: ExoPlayer, mode: DeinterlaceMode) {
        /*
         * Sinkronkan Surface/Display cadence ke frame rate sumber siaran (25/29.97/30/50/59.97/60 fps)
         * menggunakan ONLY_IF_SEAMLESS pada perangkat fisik; nonaktifkan di emulator virtual
         * (Cuttlefish/Goldfish/AI Studio) agar SurfaceFlinger virtual tidak membekukan video.
         */
        runCatching {
            player.videoScalingMode = C.VIDEO_SCALING_MODE_SCALE_TO_FIT
            player.videoChangeFrameRateStrategy = if (
                !isRunningOnEmulator &&
                !disableFrameRateChangeForChannel &&
                mode != DeinterlaceMode.OFF
            ) {
                C.VIDEO_CHANGE_FRAME_RATE_STRATEGY_ONLY_IF_SEAMLESS
            } else {
                C.VIDEO_CHANGE_FRAME_RATE_STRATEGY_OFF
            }
        }
    }

    fun setMuted(muted: Boolean) {
        val vol = if (muted) 0f else 1f
        _exoPlayer.value?.volume = vol
        runCatching { androidMediaPlayer?.setVolume(vol, vol) }
        libVlcAdapter?.setMuted(muted)
    }

    fun attachLegacySurface(surface: Surface?) {
        legacySurface = surface
        val mp = androidMediaPlayer ?: return
        runCatching {
            mp.setSurface(surface)
            if (surface != null && surface.isValid && legacyIsPrepared && !mp.isPlaying) {
                mp.start()
                _isPlaying.value = true
                _isBuffering.value = false
                _playbackStatus.value = StreamPlaybackStatus.LIVE
                _statusDetail.value = "Live"
                syncMediaSession(PlaybackState.STATE_PLAYING)
            }
        }
    }

    fun attachLibVlcLayout(layout: VLCVideoLayout?, aspectRatio: AspectRatioMode) {
        pendingLibVlcLayout = layout
        currentAspectRatioMode = aspectRatio
        libVlcAdapter?.attachLayout(layout, aspectRatio)
    }

    fun updateAspectRatio(aspectRatio: AspectRatioMode) {
        currentAspectRatioMode = aspectRatio
        libVlcAdapter?.applyAspectRatio(aspectRatio)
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
        watchdogJob?.cancel()
        reconnectJob?.cancel()
        currentChannel = fakeChannel
        activeDecoder = if (decoder == DecoderEngine.MEDIA_PLAYER || decoder == DecoderEngine.MEDIA_PLAYER_PLUS) {
            DecoderEngine.EXOPLAYER
        } else decoder
        currentPreferAudioDescription = false
        isLocalRecordingSession = true
        activeAutoReconnectCount = 0
        resetChannelFallbackState(clearQuarantine = false)
        _reconnectAttempt.value = 0
        _playbackStatus.value = StreamPlaybackStatus.LOADING
        _statusDetail.value = "Memuat rekaman lokal..."
        _errorMessage.value = null
        resetSessionParsers()
        syncMediaSession(PlaybackState.STATE_BUFFERING)
        loadJob = scope.launch {
            val uri = if (isExternalSaf) Uri.parse(uriOrPath) else Uri.fromFile(java.io.File(uriOrPath))
            val s = uri.toString()
            val resolved = ResolvedStream(s, s, null, "Rekaman Lokal", emptyMap())
            if (activeDecoder == DecoderEngine.LIBVLC) {
                prepareLibVlcPlayer(fakeChannel, resolved, isLiveStream = false)
            } else {
                prepareExoPlayer(
                    channel = fakeChannel,
                    resolved = resolved,
                    decoder = activeDecoder,
                    preferAudioDescription = false,
                    isLiveStream = false
                )
            }
        }
    }

    fun playChannel(
        channel: Channel,
        decoder: DecoderEngine,
        audioMode: AudioChannelMode,
        preferAudioDescription: Boolean
    ) {
        loadJob?.cancel()
        watchdogJob?.cancel()
        reconnectJob?.cancel()
        teletextSnifferJob?.cancel()
        teletextChunkChannel?.close()
        teletextChunkChannel = null
        tsProbeJob?.cancel()

        currentChannel = channel
        activeDecoder = decoder
        currentAudioMode = audioMode
        currentPreferAudioDescription = preferAudioDescription
        isLocalRecordingSession = false
        activeAutoReconnectCount = 0
        resetChannelFallbackState(clearQuarantine = false)
        _reconnectAttempt.value = 0
        audioProcessor.mode = audioMode
        _errorMessage.value = null
        _isBuffering.value = true
        _playbackStatus.value = StreamPlaybackStatus.LOADING
        _statusDetail.value = "Menghubungkan ke ${channel.name}..."
        resetSessionParsers()
        syncMediaSession(PlaybackState.STATE_BUFFERING)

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
        startChannelLoad(channel, decoder, audioMode, preferAudioDescription)
    }

    fun reconnectCurrentChannel() {
        val ch = currentChannel ?: return
        if (isLocalRecordingSession) return
        reconnectJob?.cancel()
        watchdogJob?.cancel()
        loadJob?.cancel()
        activeAutoReconnectCount = 0
        resetChannelFallbackState(clearQuarantine = true)
        _reconnectAttempt.value = 0
        _errorMessage.value = null
        _isBuffering.value = true
        _playbackStatus.value = StreamPlaybackStatus.LOADING
        _statusDetail.value = "Memuat ulang ${ch.name}..."
        resetSessionParsers()
        startChannelLoad(ch, activeDecoder, currentAudioMode, currentPreferAudioDescription)
    }

    private fun resetChannelFallbackState(clearQuarantine: Boolean) {
        if (clearQuarantine) {
            quarantinedHwDecoders.clear()
        }
        activeSessionAccelerationOverride = null
        activeDecoderFallbackReason = ""
        hwRetryCountForChannel = 0
        disableAsyncQueueingForChannel = false
        disableFrameRateChangeForChannel = false
        lastDiscontinuityAtMs = 0L
        consecutiveDropBursts.set(0)
    }

    private fun startChannelLoad(
        channel: Channel,
        decoder: DecoderEngine,
        audioMode: AudioChannelMode,
        preferAudioDescription: Boolean
    ) {
        loadJob?.cancel()
        hasReachedReadyThisLoad = false
        loadJob = scope.launch {
            val resolved = StreamResolver.resolve(channel, okHttpClient)
            lastResolvedStream = resolved
            val initialUa = resolved.headers.entries
                .firstOrNull { it.key.equals("User-Agent", ignoreCase = true) }
                ?.value
                ?: StreamResolver.DEFAULT_BROWSER_UA
            val initialOrigin = resolved.headers.entries
                .firstOrNull { it.key.equals("Origin", ignoreCase = true) }
                ?.value
                .orEmpty()
            val initialReferer = resolved.headers.entries
                .firstOrNull { it.key.equals("Referer", ignoreCase = true) }
                ?.value
                .orEmpty()
            currentActiveUserAgent = initialUa
            currentActiveOrigin = initialOrigin
            currentActiveReferer = initialReferer
            _techInfo.value = StreamTechInfo(
                activeDecoder = decoder,
                accelerationMode = currentAccelerationMode,
                hardwareQualityMode = currentQualityMode,
                amlogicCodecEnabled = currentAmlogicEnabled,
                useDeviceBuiltInHardware = currentUseDeviceBuiltInHardware,
                streamBufferSizeMode = currentBufferSizeMode,
                deinterlaceMode = currentDeinterlaceMode,
                activeUserAgent = initialUa,
                activeOrigin = initialOrigin,
                activeReferer = initialReferer,
                protocol = resolved.protocolLabel,
                containerOrMime = resolved.mimeType ?: "Auto",
                audioChannelMode = audioMode,
                resolvedUrl = resolved.resolvedUrl
            )

            when (decoder) {
                DecoderEngine.MEDIA_PLAYER, DecoderEngine.MEDIA_PLAYER_PLUS -> {
                    prepareLegacyMediaPlayer(channel, resolved, decoder, isLiveStream = !isLocalRecordingSession)
                }
                DecoderEngine.LIBVLC -> {
                    prepareLibVlcPlayer(channel, resolved, isLiveStream = !isLocalRecordingSession)
                }
                else -> {
                    prepareExoPlayer(
                        channel = channel,
                        resolved = resolved,
                        decoder = decoder,
                        preferAudioDescription = preferAudioDescription,
                        isLiveStream = !isLocalRecordingSession
                    )
                }
            }
            if (_teletextState.value.isOpen) {
                startTeletextReader()
            }
        }
    }

    private fun resetSessionParsers() {
        parsedTsMeta = null
        activeVideoDecoderName = "-"
        activeVideoDecoderIsHardware = null
        teletextAutoSelectedTrack = false
        liveByteCounter.set(0L)
        lockedNominalFps = 0f
        lastTrackVideoBitrateBps = 0
        lastTrackAudioBitrateBps = 0
        synchronized(tsMetaLock) {
            tsMetaCaptureBuffer.reset()
            tsMetaParsedOnce = false
        }
        synchronized(teletextParseLock) {
            ebuTeletextParser = EbuTeletextParser()
        }
        synchronized(liveCueLock) {
            liveCueLines.clear()
        }
    }

    private fun prepareLibVlcPlayer(
        channel: Channel,
        resolved: ResolvedStream,
        isLiveStream: Boolean
    ) {
        releaseExoOnly()
        releaseLegacyOnly()
        releaseLibVlcOnly()
        _usingLegacyMediaPlayer.value = false
        _usingLibVlc.value = true

        val adapter = LibVlcPlayerAdapter(
            context = context,
            onBufferingChanged = { buffering, pct ->
                _isBuffering.value = buffering
                if (buffering) {
                    if (_playbackStatus.value != StreamPlaybackStatus.RECONNECTING) {
                        _playbackStatus.value = StreamPlaybackStatus.BUFFERING
                        _statusDetail.value = if (pct != null) "LibVLC Buffering ($pct%)..." else "LibVLC Buffering..."
                    }
                    syncMediaSession(PlaybackState.STATE_BUFFERING)
                } else {
                    _errorMessage.value = null
                    _playbackStatus.value = StreamPlaybackStatus.LIVE
                    _statusDetail.value = "Live (LibVLC)"
                    syncMediaSession(PlaybackState.STATE_PLAYING)
                }
            },
            onPlayingChanged = { playing ->
                _isPlaying.value = playing
                if (playing) {
                    _playbackStatus.value = StreamPlaybackStatus.LIVE
                    _statusDetail.value = "Live (LibVLC)"
                    syncMediaSession(PlaybackState.STATE_PLAYING)
                } else {
                    syncMediaSession(PlaybackState.STATE_PAUSED)
                }
            },
            onTelemetryUpdated = { snap ->
                _videoTracks.value = snap.videoTracks
                _audioTracks.value = snap.audioTracks
                _subtitleTracks.value = snap.subtitleTracks
                if (snap.frameRate > 0f && lockedNominalFps <= 0f) {
                    lockedNominalFps = snapBroadcastFps(snap.frameRate)
                }
                val finalFps = if (lockedNominalFps > 0f) lockedNominalFps else 0f
                activeVideoDecoderName = if (snap.isHardwareAccelerated) "LibVLC MediaCodec HW" else "LibVLC FFmpeg SW"
                activeVideoDecoderIsHardware = snap.isHardwareAccelerated
                _techInfo.value = _techInfo.value.copy(
                    activeDecoder = DecoderEngine.LIBVLC,
                    accelerationMode = currentAccelerationMode,
                    hardwareQualityMode = currentQualityMode,
                    amlogicCodecEnabled = currentAmlogicEnabled,
                    useDeviceBuiltInHardware = currentUseDeviceBuiltInHardware,
                    streamBufferSizeMode = currentBufferSizeMode,
                    deinterlaceMode = currentDeinterlaceMode,
                    videoDecoderName = activeVideoDecoderName,
                    isHardwareVideoDecoder = snap.isHardwareAccelerated,
                    activeUserAgent = currentActiveUserAgent,
                    activeOrigin = currentActiveOrigin,
                    activeReferer = currentActiveReferer,
                    videoCodec = snap.videoCodec,
                    width = snap.width,
                    height = snap.height,
                    frameRate = finalFps,
                    videoBitrateBps = snap.videoBitrateBps,
                    audioCodec = snap.audioCodec,
                    audioBitrateBps = snap.audioBitrateBps,
                    audioSampleRate = snap.audioSampleRate,
                    audioChannels = snap.audioChannels,
                    hasTeletext = snap.subtitleTracks.any { it.isTeletext },
                    subtitleStandards = snap.subtitleTracks.map { it.standardTag }.distinct(),
                    measuredStreamBitrateBps = 0
                )
            },
            onError = { msg ->
                if (isLiveStream && activeAutoReconnectCount < MAX_AUTO_RECONNECT) {
                    scheduleAutoReconnect(msg)
                } else {
                    _isBuffering.value = false
                    _playbackStatus.value = StreamPlaybackStatus.FAILED
                    _statusDetail.value = msg
                    _errorMessage.value = "$msg — coba ganti mesin dekoder atau muat ulang"
                    syncMediaSession(PlaybackState.STATE_ERROR)
                }
            },
            onEndReached = {
                if (isLiveStream && activeAutoReconnectCount < MAX_AUTO_RECONNECT) {
                    scheduleAutoReconnect("Aliran LibVLC terputus, menyambungkan ulang...")
                } else {
                    syncMediaSession(PlaybackState.STATE_STOPPED)
                }
            }
        )
        libVlcAdapter = adapter
        pendingLibVlcLayout?.let { layout ->
            adapter.attachLayout(layout, currentAspectRatioMode)
        }
        runCatching {
            adapter.start(
                url = resolved.resolvedUrl,
                headers = resolved.headers,
                accelMode = currentAccelerationMode,
                deinterlaceMode = currentDeinterlaceMode,
                bufferMode = currentBufferSizeMode,
                useDeviceBuiltInHardware = currentUseDeviceBuiltInHardware,
                aspectRatio = currentAspectRatioMode,
                isLiveStream = isLiveStream
            )
        }.onFailure { e ->
            _isBuffering.value = false
            _playbackStatus.value = StreamPlaybackStatus.FAILED
            _errorMessage.value = e.message ?: "Gagal memulai LibVLC"
        }

        if (isLiveStream) {
            telemetryJob?.cancel()
            telemetryJob = scope.launch {
                while (isActive && _usingLibVlc.value && currentChannel?.id == channel.id) {
                    delay(1500L)
                    libVlcAdapter?.pollTelemetry()
                }
            }
        }
    }

    private fun prepareLegacyMediaPlayer(
        channel: Channel,
        resolved: ResolvedStream,
        decoder: DecoderEngine,
        isLiveStream: Boolean
    ) {
        releaseExoOnly()
        releaseLibVlcOnly()
        releaseLegacyOnly()
        _usingLibVlc.value = false
        _usingLegacyMediaPlayer.value = true
        legacyVideoRendered = false
        legacyIsPrepared = false

        try {
            val mp = MediaPlayer().apply {
                setAudioAttributes(
                    android.media.AudioAttributes.Builder()
                        .setUsage(android.media.AudioAttributes.USAGE_MEDIA)
                        .setContentType(android.media.AudioAttributes.CONTENT_TYPE_MOVIE)
                        .build()
                )
                setVideoScalingMode(MediaPlayer.VIDEO_SCALING_MODE_SCALE_TO_FIT)
                setOnVideoSizeChangedListener { _, width, height ->
                    if (width > 0 && height > 0) {
                        legacyVideoRendered = true
                        _techInfo.value = _techInfo.value.copy(width = width, height = height)
                    }
                }
                setOnInfoListener { _, what, _ ->
                    when (what) {
                        MediaPlayer.MEDIA_INFO_VIDEO_RENDERING_START -> {
                            legacyVideoRendered = true
                            _isBuffering.value = false
                            _playbackStatus.value = StreamPlaybackStatus.LIVE
                            _statusDetail.value = "Live"
                            false
                        }
                        MediaPlayer.MEDIA_INFO_BUFFERING_START -> {
                            _isBuffering.value = true
                            _playbackStatus.value = StreamPlaybackStatus.BUFFERING
                            _statusDetail.value = "Buffering..."
                            false
                        }
                        MediaPlayer.MEDIA_INFO_BUFFERING_END -> {
                            _isBuffering.value = false
                            _playbackStatus.value = StreamPlaybackStatus.LIVE
                            _statusDetail.value = "Live"
                            false
                        }
                        else -> false
                    }
                }
                setOnPreparedListener { player ->
                    legacyIsPrepared = true
                    activeAutoReconnectCount = 0
                    _reconnectAttempt.value = 0
                    _isBuffering.value = false
                    legacySurface?.takeIf { it.isValid }?.let { validSurface ->
                        runCatching { player.setSurface(validSurface) }
                    }
                    player.start()
                    _isPlaying.value = true
                    _playbackStatus.value = StreamPlaybackStatus.LIVE
                    _statusDetail.value = "Live"
                    syncMediaSession(PlaybackState.STATE_PLAYING)
                    _techInfo.value = _techInfo.value.copy(
                        width = player.videoWidth.coerceAtLeast(0),
                        height = player.videoHeight.coerceAtLeast(0),
                        videoCodec = if (decoder == DecoderEngine.MEDIA_PLAYER_PLUS) "MediaPlayer+ HTTP" else "Android MediaPlayer"
                    )
                }
                setOnCompletionListener {
                    if (isLiveStream && activeAutoReconnectCount < MAX_AUTO_RECONNECT) {
                        scheduleAutoReconnect("Aliran MediaPlayer terputus, menyambungkan ulang...")
                    } else {
                        _isPlaying.value = false
                        syncMediaSession(PlaybackState.STATE_STOPPED)
                    }
                }
                setOnErrorListener { _, what, extra ->
                    if (isLiveStream && activeAutoReconnectCount < MAX_AUTO_RECONNECT) {
                        scheduleAutoReconnect("MediaPlayer gangguan ($what/$extra), menyambungkan ulang...")
                        true
                    } else {
                        _isBuffering.value = false
                        syncMediaSession(PlaybackState.STATE_ERROR)
                        _playbackStatus.value = StreamPlaybackStatus.FAILED
                        _statusDetail.value = "MediaPlayer error ($what/$extra)"
                        _errorMessage.value = "MediaPlayer error ($what/$extra) — coba ganti codec ke ExoPlayer"
                        true
                    }
                }
                val uri = Uri.parse(resolved.resolvedUrl)
                setDataSource(context, uri, resolved.headers)
                legacySurface?.takeIf { it.isValid }?.let { setSurface(it) }
                prepareAsync()
            }
            androidMediaPlayer = mp

            // Pantau MediaPlayer bila audio berjalan tapi visual tidak kunjung tampil/membeku
            watchdogJob?.cancel()
            watchdogJob = scope.launch {
                var frozenSec = 0
                var lastPos = -1
                while (isActive && androidMediaPlayer === mp && currentChannel?.id == channel.id) {
                    delay(1_000L)
                    if (!legacyIsPrepared) continue
                    val playing = runCatching { mp.isPlaying }.getOrDefault(false)
                    val curPos = runCatching { mp.currentPosition }.getOrDefault(0)
                    val hasVideo = !channel.isRadio
                    if (playing && hasVideo && !legacyVideoRendered && mp.videoWidth <= 0) {
                        frozenSec++
                        if (frozenSec >= 5 && isLiveStream) {
                            Log.w(TAG, "Legacy MediaPlayer visual membeku (0 frame), beralih ke ExoPlayer")
                            _statusDetail.value = "MediaPlayer visual macet, menyinkronkan dengan ExoPlayer..."
                            prepareExoPlayer(
                                channel = channel,
                                resolved = resolved,
                                decoder = DecoderEngine.EXOPLAYER,
                                preferAudioDescription = currentPreferAudioDescription,
                                isLiveStream = true
                            )
                            break
                        }
                    } else if (isLiveStream && playing && curPos == lastPos && frozenSec >= 5) {
                        Log.w(TAG, "Legacy MediaPlayer macet/tersendat ($frozenSec dtk), beralih ke ExoPlayer")
                        _statusDetail.value = "MediaPlayer tersendat, menyambungkan ulang lewat ExoPlayer..."
                        prepareExoPlayer(
                            channel = channel,
                            resolved = resolved,
                            decoder = DecoderEngine.EXOPLAYER,
                            preferAudioDescription = currentPreferAudioDescription,
                            isLiveStream = true
                        )
                        break
                    } else if (curPos == lastPos && isLiveStream && playing) {
                        frozenSec++
                    } else {
                        frozenSec = 0
                    }
                    lastPos = curPos
                }
            }
        } catch (e: Exception) {
            _isBuffering.value = false
            syncMediaSession(PlaybackState.STATE_ERROR)
            _playbackStatus.value = StreamPlaybackStatus.FAILED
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
        forceNoCookies: Boolean = false,
        isLiveStream: Boolean = true,
        sessionAccelerationOverride: DecoderAccelerationMode? = activeSessionAccelerationOverride,
        httpTransportMode: HttpTransportMode = HttpTransportMode.OKHTTP_DEFAULT
    ) {
        releaseLegacyOnly()
        releaseLibVlcOnly()
        watchdogJob?.cancel()
        telemetryJob?.cancel()
        _usingLegacyMediaPlayer.value = false
        _usingLibVlc.value = false

        val effectiveAccel = sessionAccelerationOverride ?: when {
            decoder == DecoderEngine.FFMPEG -> DecoderAccelerationMode.SOFTWARE
            decoder == DecoderEngine.MEDIACODEC || decoder == DecoderEngine.OPENMAX -> DecoderAccelerationMode.HARDWARE
            currentUseDeviceBuiltInHardware && currentAccelerationMode == DecoderAccelerationMode.AUTO ->
                DecoderAccelerationMode.HARDWARE
            else -> currentAccelerationMode
        }
        if (sessionAccelerationOverride != null) {
            activeSessionAccelerationOverride = sessionAccelerationOverride
        }

        val ua = resolved.headers.entries
            .firstOrNull { it.key.equals("User-Agent", ignoreCase = true) }
            ?.value
            ?: StreamResolver.DEFAULT_BROWSER_UA
        currentActiveUserAgent = ua
        currentActiveOrigin = resolved.headers.entries
            .firstOrNull { it.key.equals("Origin", ignoreCase = true) }
            ?.value
            .orEmpty()
        currentActiveReferer = resolved.headers.entries
            .firstOrNull { it.key.equals("Referer", ignoreCase = true) }
            ?.value
            .orEmpty()
        _techInfo.value = _techInfo.value.copy(
            activeUserAgent = currentActiveUserAgent,
            activeOrigin = currentActiveOrigin,
            activeReferer = currentActiveReferer
        )

        val extraProperties = resolved.headers.filterKeys { key ->
            !key.equals("User-Agent", ignoreCase = true) &&
                (!forceNoCookies || !key.equals("Cookie", ignoreCase = true))
        }

        val httpFactory: HttpDataSource.Factory = when (httpTransportMode) {
            HttpTransportMode.DEFAULT_HTTP_URL_CONNECTION -> {
                DefaultHttpDataSource.Factory()
                    .setUserAgent(ua)
                    .setAllowCrossProtocolRedirects(true)
                    .setConnectTimeoutMs(15_000)
                    .setReadTimeoutMs(30_000)
                    .apply {
                        if (extraProperties.isNotEmpty()) {
                            setDefaultRequestProperties(extraProperties)
                        }
                    }
            }
            HttpTransportMode.OKHTTP_HTTP_1_1 -> {
                val h1Client = HttpNetworkHelper.buildHttp11Client(okHttpClient, forceNoCookies = forceNoCookies)
                OkHttpDataSource.Factory(h1Client).apply {
                    if (extraProperties.isNotEmpty()) {
                        setDefaultRequestProperties(extraProperties)
                    }
                    setUserAgent(ua)
                }
            }
            HttpTransportMode.OKHTTP_DEFAULT -> {
                val clientForPlayback = if (forceNoCookies) {
                    okHttpClient.newBuilder().cookieJar(CookieJar.NO_COOKIES).build()
                } else {
                    okHttpClient
                }
                OkHttpDataSource.Factory(clientForPlayback).apply {
                    if (extraProperties.isNotEmpty()) {
                        setDefaultRequestProperties(extraProperties)
                    }
                    setUserAgent(ua)
                }
            }
        }

        val drmConfig = ClearKeyDrmHelper.parseChannelDrm(channel)
        val managedDrmSession = ClearKeyDrmHelper.buildDrmSessionManager(drmConfig, httpFactory)

        val effectiveQuality = currentQualityMode
        val effectiveAmlogic = currentAmlogicEnabled
        val effectiveBuffer = currentBufferSizeMode
        val effectiveUseBuiltInHw = currentUseDeviceBuiltInHardware && effectiveAccel != DecoderAccelerationMode.SOFTWARE
        // Asynchronous MediaCodec Queueing hanya diaktifkan eksplisit pada mode HW+ perangkat fisik (API 31+)
        // dan dinonaktifkan pada emulator agar antrean asinkron virtual tidak menambah latensi video vs audio.
        val useAsyncMediaCodecQueueing =
            Build.VERSION.SDK_INT >= 31 &&
                !isRunningOnEmulator &&
                effectiveAccel == DecoderAccelerationMode.HARDWARE_PLUS &&
                !disableAsyncQueueingForChannel

        Log.d(
            TAG,
            "prepareExoPlayer ch=${channel.name} accel=$effectiveAccel asyncQueue=$useAsyncMediaCodecQueueing " +
                "buffer=${effectiveBuffer.name}(${effectiveBuffer.minBufferMs}/${effectiveBuffer.maxBufferMs}) " +
                "quarantined=$quarantinedHwDecoders"
        )

        val subtitleParserFactory = WePlayerSubtitleParserFactory()
        val subtitleDecoderFactory = WePlayerSubtitleDecoderFactory()
        val sourceFpsProvider: () -> Float = {
            val fromMeta = parsedTsMeta?.videoFrameRateFps ?: 0f
            when {
                lockedNominalFps > 0f -> lockedNominalFps
                fromMeta > 0f -> fromMeta
                else -> 0f
            }
        }

        val audioCapabilities = AudioCapabilities.getCapabilities(context, AudioAttributes.DEFAULT, null)
        val audioBufferSizeProvider = DefaultAudioTrackBufferSizeProvider.Builder()
            .setMinPcmBufferDurationUs(if (isRunningOnEmulator) 120_000 else 80_000)
            .setMaxPcmBufferDurationUs(250_000)
            .setPcmBufferMultiplicationFactor(2)
            .build()
        val renderersFactory = object : DefaultRenderersFactory(context) {
            override fun buildAudioSink(
                context: Context,
                enableFloatOutput: Boolean,
                enableAudioTrackPlaybackParams: Boolean
            ): AudioSink {
                return DefaultAudioSink.Builder(context)
                    .setAudioCapabilities(audioCapabilities)
                    .setAudioProcessors(arrayOf(audioProcessor))
                    .setAudioTrackBufferSizeProvider(audioBufferSizeProvider)
                    .setEnableFloatOutput(enableFloatOutput)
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

            override fun buildVideoRenderers(
                context: Context,
                extensionRendererMode: Int,
                mediaCodecSelector: MediaCodecSelector,
                enableDecoderFallback: Boolean,
                eventHandler: Handler,
                eventListener: VideoRendererEventListener,
                allowedVideoJoiningTimeMs: Long,
                out: ArrayList<Renderer>
            ) {
                super.buildVideoRenderers(
                    context,
                    extensionRendererMode,
                    mediaCodecSelector,
                    enableDecoderFallback,
                    eventHandler,
                    eventListener,
                    allowedVideoJoiningTimeMs,
                    out
                )
                for (i in out.indices) {
                    if (out[i]::class.java == MediaCodecVideoRenderer::class.java) {
                        val builder = MediaCodecVideoRenderer.Builder(context)
                            .setCodecAdapterFactory(codecAdapterFactory)
                            .setMediaCodecSelector(mediaCodecSelector)
                            .setAllowedJoiningTimeMs(allowedVideoJoiningTimeMs)
                            .setEnableDecoderFallback(enableDecoderFallback)
                            .setEventHandler(eventHandler)
                            .setEventListener(eventListener)
                            .setMaxDroppedFramesToNotify(MAX_DROPPED_VIDEO_FRAME_COUNT_TO_NOTIFY)
                        out[i] = BroadcastMediaCodecVideoRenderer(
                            builder = builder,
                            sourceFpsProvider = sourceFpsProvider,
                            isCompatibilityMode = effectiveQuality == HardwareCodecQualityMode.COMPATIBILITY
                        )
                    }
                }
            }

            override fun buildTextRenderers(
                context: Context,
                output: TextOutput,
                outputLooper: Looper,
                extensionRendererMode: Int,
                out: ArrayList<Renderer>
            ) {
                out.add(TextRenderer(output, outputLooper, subtitleDecoderFactory))
            }
        }.apply {
            setEnableDecoderFallback(true)
            setAllowedVideoJoiningTimeMs(if (effectiveAmlogic) 4_000L else 3_000L)
            if (useAsyncMediaCodecQueueing) {
                forceEnableMediaCodecAsynchronousQueueing()
            } else if (Build.VERSION.SDK_INT >= 23) {
                forceDisableMediaCodecAsynchronousQueueing()
            }
            when {
                effectiveAccel == DecoderAccelerationMode.SOFTWARE ->
                    setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_PREFER)
                else ->
                    // MediaCodec HW tetap dijalankan pertama; extension renderer aktif sebagai cadangan aman
                    setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON)
            }
            setMediaCodecSelector(
                buildMediaCodecSelector(
                    decoder = decoder,
                    accelMode = effectiveAccel,
                    qualityMode = effectiveQuality,
                    amlogicEnabled = effectiveAmlogic,
                    disabledCodecNames = currentDisabledEngineCodecs,
                    quarantinedCodecNames = quarantinedHwDecoders,
                    preferBuiltInHardware = effectiveUseBuiltInHw
                )
            )
        }

        val trackSelector = DefaultTrackSelector(context).apply {
            val paramsBuilder = buildUponParameters()
                .setAllowVideoMixedMimeTypeAdaptiveness(true)
                .setAllowAudioMixedMimeTypeAdaptiveness(true)
                .setAllowAudioMixedSampleRateAdaptiveness(true)
                .setAllowAudioMixedChannelCountAdaptiveness(true)
                .setAllowInvalidateSelectionsOnRendererCapabilitiesChange(true)
                .setTunnelingEnabled(false)
            when (effectiveQuality) {
                HardwareCodecQualityMode.COMPATIBILITY -> {
                    paramsBuilder
                        .setAllowVideoNonSeamlessAdaptiveness(false)
                        .setMaxVideoSize(1920, 1080)
                        .setViewportSizeToPhysicalDisplaySize(this@ManagedPlayerInstance.context, true)
                        .setExceedVideoConstraintsIfNecessary(false)
                }
                HardwareCodecQualityMode.BEST_MATCH -> {
                    paramsBuilder
                        .setAllowVideoNonSeamlessAdaptiveness(true)
                        .setMaxVideoSize(if (supports4kUhd) 3840 else 1920, if (supports4kUhd) 2160 else 1080)
                        .setMaxVideoBitrate(Int.MAX_VALUE)
                        .apply {
                            if (supports4kUhd) {
                                setViewportSize(3840, 2160, false)
                            } else {
                                setViewportSizeToPhysicalDisplaySize(this@ManagedPlayerInstance.context, true)
                            }
                        }
                        .setExceedVideoConstraintsIfNecessary(true)
                }
                HardwareCodecQualityMode.AUTO -> {
                    paramsBuilder
                        .setAllowVideoNonSeamlessAdaptiveness(true)
                    if (supports4kUhd) {
                        paramsBuilder
                            .setMaxVideoSize(3840, 2160)
                            .setMaxVideoBitrate(Int.MAX_VALUE)
                            .setViewportSize(3840, 2160, false)
                            .setExceedVideoConstraintsIfNecessary(true)
                    } else {
                        paramsBuilder
                            .setViewportSizeToPhysicalDisplaySize(this@ManagedPlayerInstance.context, true)
                            .setExceedVideoConstraintsIfNecessary(false)
                    }
                }
            }
            if (preferAudioDescription) {
                paramsBuilder.setPreferredAudioRoleFlags(C.ROLE_FLAG_DESCRIBES_VIDEO)
            }
            setParameters(paramsBuilder)
        }

        val upstreamBaseFactory = DefaultDataSource.Factory(context, httpFactory)
        val tappedDataSourceFactory = DataSource.Factory {
            TsTapDataSource(
                upstream = upstreamBaseFactory.createDataSource(),
                shouldTapChunk = { !tsMetaParsedOnce || _teletextState.value.isOpen },
                onByteCount = { count -> liveByteCounter.addAndGet(count) },
                onTsChunk = { chunk -> handleTappedTsChunk(chunk) }
            )
        }

        // Gunakan FLAG_ALLOW_NON_IDR_KEYFRAMES sejak awal agar stream open-GOP / intra-refresh langsung terkunci tanpa membeku,
        // tetap TANPA FLAG_DETECT_ACCESS_UNITS agar field PAFF/MBAFF interlaced (1080i) tetap mulus dan tidak terpecah.
        val tsPayloadFlags =
            DefaultTsPayloadReaderFactory.FLAG_ALLOW_NON_IDR_KEYFRAMES or
                DefaultTsPayloadReaderFactory.FLAG_ENABLE_HDMV_DTS_AUDIO_STREAMS
        val tsSearchBytes = if (isLiveStream) maxOf(TsExtractor.DEFAULT_TIMESTAMP_SEARCH_BYTES, 225_600) else 600_000

        val baseExtractorsFactory = DefaultExtractorsFactory()
            .setConstantBitrateSeekingEnabled(!isLiveStream)
            .setTextTrackTranscodingEnabled(true)
            .setSubtitleParserFactory(subtitleParserFactory)
            .setTsExtractorFlags(tsPayloadFlags)
            .setTsExtractorTimestampSearchBytes(tsSearchBytes)

        val extractorsFactory = ExtractorsFactory {
            baseExtractorsFactory.createExtractors().map { ext ->
                if (ext is TsExtractor) {
                    TsExtractor(
                        TsExtractor.MODE_MULTI_PMT,
                        0,
                        subtitleParserFactory,
                        TimestampAdjuster(0L),
                        WePlayerTsPayloadReaderFactory(tsPayloadFlags),
                        tsSearchBytes
                    )
                } else ext
            }.toTypedArray()
        }

        val defaultHlsExtractorFactory = DefaultHlsExtractorFactory(tsPayloadFlags, true)
            .setSubtitleParserFactory(subtitleParserFactory)
            .experimentalParseSubtitlesDuringExtraction(true)

        val hlsExtractorFactory = object : HlsExtractorFactory {
            override fun setSubtitleParserFactory(factory: androidx.media3.extractor.text.SubtitleParser.Factory): HlsExtractorFactory {
                defaultHlsExtractorFactory.setSubtitleParserFactory(factory)
                return this
            }

            override fun experimentalParseSubtitlesDuringExtraction(parseSubtitlesDuringExtraction: Boolean): HlsExtractorFactory {
                defaultHlsExtractorFactory.experimentalParseSubtitlesDuringExtraction(parseSubtitlesDuringExtraction)
                return this
            }

            override fun experimentalSetCodecsToParseWithinGopSampleDependencies(codecs: Int): HlsExtractorFactory {
                defaultHlsExtractorFactory.experimentalSetCodecsToParseWithinGopSampleDependencies(codecs)
                return this
            }

            override fun getOutputTextFormat(sourceTextFormat: Format): Format {
                return defaultHlsExtractorFactory.getOutputTextFormat(sourceTextFormat)
            }

            override fun createExtractor(
                uri: Uri,
                format: Format,
                muxedCaptionFormats: MutableList<Format>?,
                timestampAdjuster: TimestampAdjuster,
                responseHeaders: MutableMap<String, MutableList<String>>,
                sniffingExtractorInput: ExtractorInput,
                playerId: PlayerId
            ): HlsMediaChunkExtractor {
                val isTsSegment = FileTypes.inferFileTypeFromMimeType(format.sampleMimeType) == FileTypes.TS ||
                    FileTypes.inferFileTypeFromUri(uri) == FileTypes.TS ||
                    FileTypes.inferFileTypeFromResponseHeaders(responseHeaders) == FileTypes.TS
                if (isTsSegment) {
                    val tsExtractor = TsExtractor(
                        TsExtractor.MODE_HLS,
                        0,
                        subtitleParserFactory,
                        timestampAdjuster,
                        WePlayerTsPayloadReaderFactory(tsPayloadFlags, muxedCaptionFormats ?: emptyList()),
                        TsExtractor.DEFAULT_TIMESTAMP_SEARCH_BYTES
                    )
                    return BundledHlsMediaChunkExtractor(tsExtractor, format, timestampAdjuster)
                }
                return defaultHlsExtractorFactory.createExtractor(
                    uri,
                    format,
                    muxedCaptionFormats,
                    timestampAdjuster,
                    responseHeaders,
                    sniffingExtractorInput,
                    playerId
                )
            }
        }

        val loadErrorHandlingPolicy = object : DefaultLoadErrorHandlingPolicy(4) {
            override fun getRetryDelayMsFor(loadErrorInfo: LoadErrorHandlingPolicy.LoadErrorInfo): Long {
                val cause = loadErrorInfo.exception
                if (cause is HttpDataSource.InvalidResponseCodeException &&
                    HttpRetryStrategy.isFastFailLoadPolicyHttpCode(cause.responseCode)
                ) {
                    return C.TIME_UNSET
                }
                return super.getRetryDelayMsFor(loadErrorInfo)
            }
        }

        val mediaSourceFactory = if (resolved.mimeType == MimeTypes.APPLICATION_M3U8) {
            HlsMediaSource.Factory(tappedDataSourceFactory)
                .setExtractorFactory(hlsExtractorFactory)
                .setAllowChunklessPreparation(containerFallbackAttempt == 0)
                .setLoadErrorHandlingPolicy(loadErrorHandlingPolicy)
                .apply {
                    if (managedDrmSession != null) {
                        setDrmSessionManagerProvider { managedDrmSession }
                    }
                }
        } else {
            DefaultMediaSourceFactory(tappedDataSourceFactory, extractorsFactory)
                .setLoadErrorHandlingPolicy(loadErrorHandlingPolicy)
                .apply {
                    if (managedDrmSession != null) {
                        setDrmSessionManagerProvider { managedDrmSession }
                    }
                }
        }

        val loadControl = DefaultLoadControl.Builder()
            .setAllocator(DefaultAllocator(true, C.DEFAULT_BUFFER_SEGMENT_SIZE))
            .setBufferDurationsMs(
                effectiveBuffer.minBufferMs,
                effectiveBuffer.maxBufferMs,
                effectiveBuffer.playbackMs,
                effectiveBuffer.rebufferMs
            )
            .setBackBuffer(if (isLiveStream) 0 else 5_000, false)
            .setPrioritizeTimeOverSizeThresholds(true)
            .build()

        lockedNominalFps = 0f
        lastTrackVideoBitrateBps = 0
        lastTrackAudioBitrateBps = 0
        consecutiveDropBursts.set(0)
        val bandwidthMeter = DefaultBandwidthMeter.Builder(context).build()
        activeBandwidthMeter = bandwidthMeter

        val audioAttributes = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
            .build()

        val player = ExoPlayer.Builder(context, renderersFactory)
            .setMediaSourceFactory(mediaSourceFactory)
            .setTrackSelector(trackSelector)
            .setLoadControl(loadControl)
            .setBandwidthMeter(bandwidthMeter)
            .setAudioAttributes(audioAttributes, true)
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .build()

        // Lock playback clock at exact 1.0x speed so built-in hardware decoder maintains rock-steady FPS
        player.playbackParameters = PlaybackParameters(1.0f, 1.0f)

        val mediaItemBuilder = MediaItem.Builder()
            .setUri(resolved.resolvedUrl)
        if (!resolved.mimeType.isNullOrBlank()) {
            mediaItemBuilder.setMimeType(resolved.mimeType)
        }
        if (isLiveStream) {
            mediaItemBuilder.setLiveConfiguration(
                MediaItem.LiveConfiguration.Builder()
                    .setTargetOffsetMs(effectiveBuffer.liveTargetOffsetMs)
                    .setMinOffsetMs((effectiveBuffer.playbackMs / 2L).coerceAtLeast(250L))
                    .setMaxOffsetMs(effectiveBuffer.liveMaxOffsetMs)
                    .setMinPlaybackSpeed(1.0f)
                    .setMaxPlaybackSpeed(1.0f)
                    .build()
            )
        }
        ClearKeyDrmHelper.applyToMediaItemBuilder(mediaItemBuilder, drmConfig)

        player.addListener(object : Player.Listener {
            private var tsProbedThisSession = false
            private var audioDisabledAfterError = false

            override fun onPlaybackStateChanged(playbackState: Int) {
                val buffering = playbackState == Player.STATE_BUFFERING
                _isBuffering.value = buffering
                _isPlaying.value = player.isPlaying
                when (playbackState) {
                    Player.STATE_BUFFERING -> {
                        if (_playbackStatus.value != StreamPlaybackStatus.RECONNECTING &&
                            _playbackStatus.value != StreamPlaybackStatus.LOADING
                        ) {
                            _playbackStatus.value = StreamPlaybackStatus.BUFFERING
                            _statusDetail.value = "Buffering..."
                        }
                        syncMediaSession(PlaybackState.STATE_BUFFERING)
                    }
                    Player.STATE_READY -> {
                        hasReachedReadyThisLoad = true
                        _errorMessage.value = null
                        _playbackStatus.value = StreamPlaybackStatus.LIVE
                        _statusDetail.value = "Live"
                        updateTracksAndTech(player, drmConfig?.schemeLabel ?: "Bebas Enkripsi (FTA)")
                        syncMediaSession(if (player.isPlaying) PlaybackState.STATE_PLAYING else PlaybackState.STATE_PAUSED)
                        if (!tsProbedThisSession && resolved.resolvedUrl.contains(".m3u8", ignoreCase = true)) {
                            tsProbedThisSession = true
                            probeTsMetadataIfHttp(resolved)
                        }
                    }
                    Player.STATE_ENDED -> {
                        syncMediaSession(PlaybackState.STATE_STOPPED)
                        if (isLiveStream && activeAutoReconnectCount < MAX_AUTO_RECONNECT) {
                            scheduleAutoReconnect("Aliran terputus, menyambungkan ulang...")
                        }
                    }
                }
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                _isPlaying.value = isPlaying
                if (isPlaying && player.playbackState == Player.STATE_READY) {
                    _playbackStatus.value = StreamPlaybackStatus.LIVE
                    _statusDetail.value = "Live"
                }
                syncMediaSession(if (isPlaying) PlaybackState.STATE_PLAYING else PlaybackState.STATE_PAUSED)
            }

            override fun onTracksChanged(tracks: Tracks) {
                updateTracksAndTech(player, drmConfig?.schemeLabel ?: "Bebas Enkripsi (FTA)")
            }

            override fun onVideoSizeChanged(videoSize: VideoSize) {
                if (videoSize.width > 0 && videoSize.height > 0) {
                    Log.d(TAG, "onVideoSizeChanged: ${videoSize.width}x${videoSize.height} ratio=${videoSize.pixelWidthHeightRatio}")
                    consecutiveDropBursts.set(0)
                    _techInfo.value = _techInfo.value.copy(
                        width = videoSize.width,
                        height = videoSize.height
                    )
                }
            }

            override fun onPositionDiscontinuity(
                oldPosition: Player.PositionInfo,
                newPosition: Player.PositionInfo,
                reason: Int
            ) {
                lastDiscontinuityAtMs = SystemClock.elapsedRealtime()
                consecutiveDropBursts.set(0)
                Log.d(
                    TAG,
                    "onPositionDiscontinuity reason=$reason oldMs=${oldPosition.positionMs} newMs=${newPosition.positionMs}"
                )
            }

            override fun onCues(cueGroup: CueGroup) {
                if (!_teletextState.value.isOpen) return
                val cueTexts = cueGroup.cues.mapNotNull { it.text?.toString()?.trim() }.filter { it.isNotEmpty() }
                if (cueTexts.isNotEmpty()) {
                    val snapshot = synchronized(liveCueLock) {
                        liveCueLines.addAll(cueTexts)
                        while (liveCueLines.size > 18) liveCueLines.removeAt(0)
                        liveCueLines.toList()
                    }
                    val cur = _teletextState.value
                    if (cur.isOpen && !cur.isHold) {
                        _teletextState.value = cur.copy(
                            liveCueLines = snapshot,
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
                val retryPlan = HttpRetryStrategy.nextPlanForHttpError(
                    httpCode = httpCode,
                    currentRetryAttempt = retryAttempt,
                    channel = channel,
                    resolved = resolved
                )
                if (retryPlan != null) {
                    lastResolvedStream = retryPlan.resolved
                    loadJob?.cancel()
                    loadJob = scope.launch {
                        prepareExoPlayer(
                            channel = channel,
                            resolved = retryPlan.resolved,
                            decoder = decoder,
                            preferAudioDescription = preferAudioDescription,
                            retryAttempt = retryPlan.nextAttempt,
                            containerFallbackAttempt = containerFallbackAttempt,
                            forceNoCookies = retryPlan.forceNoCookies,
                            isLiveStream = isLiveStream,
                            httpTransportMode = retryPlan.transportMode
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
                            forceNoCookies = forceNoCookies,
                            isLiveStream = isLiveStream,
                            httpTransportMode = httpTransportMode
                        )
                    }
                    return
                }

                // Container / manifest / open-GOP mismatch fallback (e.g., Astra /play/ without .m3u8 or open-GOP TS)
                val isContainerOrManifestError = error.errorCode in setOf(
                    PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED,
                    PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED,
                    PlaybackException.ERROR_CODE_PARSING_MANIFEST_MALFORMED,
                    PlaybackException.ERROR_CODE_PARSING_MANIFEST_UNSUPPORTED,
                    PlaybackException.ERROR_CODE_DECODING_FAILED
                ) || hasUnrecognizedInputFormat(error)
                if (isContainerOrManifestError && containerFallbackAttempt < 2) {
                    val nextMime = when {
                        containerFallbackAttempt == 0 && resolved.mimeType == MimeTypes.VIDEO_MP2T ->
                            MimeTypes.VIDEO_MP2T // First retry toggles FLAG_ALLOW_NON_IDR_KEYFRAMES for open-GOP TS
                        containerFallbackAttempt == 1 && resolved.mimeType == MimeTypes.VIDEO_MP2T ->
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
                            forceNoCookies = forceNoCookies,
                            isLiveStream = isLiveStream,
                            httpTransportMode = httpTransportMode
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

                // Disable text renderer gracefully if a faulty subtitle/teletext track caused a renderer error
                if (exoErr != null &&
                    exoErr.type == ExoPlaybackException.TYPE_RENDERER &&
                    (failedMime.startsWith("text/") || failedMime.startsWith("application/"))
                ) {
                    trackSelector.setParameters(
                        trackSelector.buildUponParameters().setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                    )
                    player.prepare()
                    player.playWhenReady = true
                    return
                }

                // Safe Hardware -> Next HW / Software fallback when AVC/HEVC/MPEG-2 hardware MediaCodec fails on a stream
                val codecErrorInfo = extractMediaCodecErrorInfo(error)
                val isVideoDecoderFailure = (exoErr?.type == ExoPlaybackException.TYPE_RENDERER && failedMime.startsWith("video/")) ||
                    codecErrorInfo.isCodecOrDecoderError ||
                    error.errorCode in setOf(
                        PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
                        PlaybackException.ERROR_CODE_DECODER_QUERY_FAILED,
                        PlaybackException.ERROR_CODE_DECODING_FAILED,
                        PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED
                    )
                if (isVideoDecoderFailure && effectiveAccel != DecoderAccelerationMode.SOFTWARE) {
                    val reason = "Codec HW error (${codecErrorInfo.summary.ifBlank { failedMime.ifBlank { error.errorCodeName } }})"
                    triggerHardwareFallback(
                        reason = reason,
                        channel = channel,
                        resolved = resolved,
                        decoder = decoder,
                        preferAudioDescription = preferAudioDescription,
                        retryAttempt = retryAttempt,
                        containerFallbackAttempt = containerFallbackAttempt,
                        forceNoCookies = forceNoCookies,
                        isLiveStream = isLiveStream,
                        explicitFailedCodecName = codecErrorInfo.decoderName,
                        httpTransportMode = httpTransportMode
                    )
                    return
                }

                // Progressive auto-reconnect on transient live stream errors (never infinite-loop initial 401/403 denials)
                val allowAutoReconnect = HttpRetryStrategy.shouldAutoReconnectOnError(
                    isLiveStream = isLiveStream,
                    httpCode = httpCode,
                    hasReachedReadyThisLoad = hasReachedReadyThisLoad,
                    activeAutoReconnectCount = activeAutoReconnectCount,
                    maxAutoReconnect = MAX_AUTO_RECONNECT
                )
                if (allowAutoReconnect) {
                    val causeText = if (httpCode != null) "HTTP $httpCode" else error.errorCodeName
                    scheduleAutoReconnect("Gangguan jaringan/dekoder ($causeText)")
                    return
                }

                _isBuffering.value = false
                _playbackStatus.value = StreamPlaybackStatus.FAILED
                syncMediaSession(PlaybackState.STATE_ERROR)
                val finalErr = if (httpCode != null) {
                    "Server menolak akses stream (HTTP $httpCode) — periksa header/token atau ganti dekoder"
                } else {
                    "Playback error (${error.errorCodeName}): ${error.message ?: "Stream tidak tersedia"}"
                }
                _statusDetail.value = finalErr
                _errorMessage.value = finalErr
            }
        })

        player.addAnalyticsListener(object : AnalyticsListener {
            override fun onLoadCompleted(
                eventTime: AnalyticsListener.EventTime,
                loadEventInfo: LoadEventInfo,
                mediaLoadData: MediaLoadData
            ) {
                // Rely strictly on Content Bitrate declared in format/manifest metadata (never demuxed transfer size)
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
            }

            override fun onVideoInputFormatChanged(
                eventTime: AnalyticsListener.EventTime,
                format: Format,
                decoderReuseEvaluation: androidx.media3.exoplayer.DecoderReuseEvaluation?
            ) {
                val br = listOf(format.bitrate, format.averageBitrate, format.peakBitrate)
                    .firstOrNull { it > 0 } ?: 0
                if (br > 0) lastTrackVideoBitrateBps = br
                if (format.frameRate > 0f) {
                    lockedNominalFps = snapBroadcastFps(format.frameRate)
                }
                Log.d(TAG, "onVideoInputFormatChanged: ${format.sampleMimeType} ${format.width}x${format.height} @ ${format.frameRate}fps")
            }

            override fun onVideoDecoderInitialized(
                eventTime: AnalyticsListener.EventTime,
                decoderName: String,
                initializedTimestampMs: Long,
                initializationDurationMs: Long
            ) {
                activeVideoDecoderName = decoderName
                activeVideoDecoderIsHardware = isHardwareDecoderName(decoderName)
                Log.d(TAG, "onVideoDecoderInitialized: $decoderName hw=$activeVideoDecoderIsHardware (${initializationDurationMs}ms)")
            }

            override fun onVideoCodecError(
                eventTime: AnalyticsListener.EventTime,
                videoCodecError: Exception
            ) {
                Log.w(TAG, "onVideoCodecError on $activeVideoDecoderName: ${videoCodecError.message}", videoCodecError)
            }

            override fun onAudioCodecError(
                eventTime: AnalyticsListener.EventTime,
                audioCodecError: Exception
            ) {
                Log.w(TAG, "onAudioCodecError: ${audioCodecError.message}", audioCodecError)
            }

            override fun onDroppedVideoFrames(
                eventTime: AnalyticsListener.EventTime,
                droppedFrames: Int,
                elapsedMs: Long
            ) {
                val inGrace = (SystemClock.elapsedRealtime() - lastDiscontinuityAtMs) < 6_000L
                if (!inGrace && droppedFrames >= 45 && elapsedMs in 1L..5_000L) {
                    val bursts = consecutiveDropBursts.incrementAndGet()
                    Log.w(TAG, "High frame drop burst #$bursts: $droppedFrames frames in ${elapsedMs}ms (decoder=$activeVideoDecoderName)")
                    if (bursts >= 3 && effectiveAccel != DecoderAccelerationMode.SOFTWARE) {
                        triggerHardwareFallback(
                            reason = "Frame drop tinggi ($droppedFrames frame) pada dekoder hardware",
                            channel = channel,
                            resolved = resolved,
                            decoder = decoder,
                            preferAudioDescription = preferAudioDescription,
                            retryAttempt = retryAttempt,
                            containerFallbackAttempt = containerFallbackAttempt,
                            forceNoCookies = forceNoCookies,
                            isLiveStream = isLiveStream,
                            explicitFailedCodecName = activeVideoDecoderName,
                            httpTransportMode = httpTransportMode
                        )
                    }
                } else if (droppedFrames < 15) {
                    consecutiveDropBursts.set(0)
                }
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

        applyDeinterlaceVideoParams(player, currentDeinterlaceMode)

        // Release ExoPlayer sebelumnya tepat sebelum memasang player baru tanpa memancarkan null
        // sehingga PlayerView / SurfaceView tidak mengalami recreate/flicker antar saluran.
        val previousPlayer = _exoPlayer.value
        if (previousPlayer != null) {
            runCatching {
                previousPlayer.playWhenReady = false
                previousPlayer.stop()
                previousPlayer.clearVideoSurface()
                previousPlayer.release()
            }
        }
        _exoPlayer.value = player
        player.setMediaItem(mediaItemBuilder.build())
        player.playWhenReady = true
        player.prepare()

        startTelemetryPolling(player, drmConfig?.schemeLabel ?: "Bebas Enkripsi (FTA)")
        startStallWatchdog(
            player = player,
            channel = channel,
            resolved = resolved,
            decoder = decoder,
            effectiveAccel = effectiveAccel,
            preferAudioDescription = preferAudioDescription,
            retryAttempt = retryAttempt,
            containerFallbackAttempt = containerFallbackAttempt,
            forceNoCookies = forceNoCookies,
            isLiveStream = isLiveStream,
            httpTransportMode = httpTransportMode
        )
    }

    private fun triggerHardwareFallback(
        reason: String,
        channel: Channel,
        resolved: ResolvedStream,
        decoder: DecoderEngine,
        preferAudioDescription: Boolean,
        retryAttempt: Int,
        containerFallbackAttempt: Int,
        forceNoCookies: Boolean,
        isLiveStream: Boolean,
        explicitFailedCodecName: String?,
        httpTransportMode: HttpTransportMode = HttpTransportMode.OKHTTP_DEFAULT
    ) {
        val candidateToQuarantine = explicitFailedCodecName?.takeIf { it.isNotBlank() && it != "-" }
            ?: activeVideoDecoderName.takeIf { it.isNotBlank() && it != "-" }
        if (candidateToQuarantine != null && isHardwareDecoderName(candidateToQuarantine)) {
            quarantinedHwDecoders.add(candidateToQuarantine)
        }
        disableAsyncQueueingForChannel = true
        disableFrameRateChangeForChannel = true

        val nextMode = if (hwRetryCountForChannel == 0 && !candidateToQuarantine.isNullOrBlank()) {
            hwRetryCountForChannel = 1
            DecoderAccelerationMode.HARDWARE
        } else {
            DecoderAccelerationMode.SOFTWARE
        }
        if (nextMode == DecoderAccelerationMode.SOFTWARE) {
            activeSessionAccelerationOverride = DecoderAccelerationMode.SOFTWARE
        }
        activeDecoderFallbackReason = reason
        Log.w(TAG, "HW fallback triggered ($reason). Quarantine=$candidateToQuarantine -> nextMode=$nextMode")

        _playbackStatus.value = StreamPlaybackStatus.RECONNECTING
        _statusDetail.value = if (nextMode == DecoderAccelerationMode.SOFTWARE) {
            "Beralih ke Dekoder Software ($reason)"
        } else {
            "Mencoba dekoder hardware alternatif..."
        }
        _errorMessage.value = null
        loadJob?.cancel()
        watchdogJob?.cancel()
        loadJob = scope.launch {
            delay(250L)
            if (isActive && currentChannel?.id == channel.id) {
                prepareExoPlayer(
                    channel = channel,
                    resolved = resolved,
                    decoder = decoder,
                    preferAudioDescription = preferAudioDescription,
                    retryAttempt = retryAttempt,
                    containerFallbackAttempt = containerFallbackAttempt,
                    forceNoCookies = forceNoCookies,
                    isLiveStream = isLiveStream,
                    sessionAccelerationOverride = nextMode,
                    httpTransportMode = httpTransportMode
                )
            }
        }
    }

    private fun scheduleAutoReconnect(reason: String) {
        val ch = currentChannel ?: return
        if (isLocalRecordingSession) return
        if (reconnectJob?.isActive == true) return
        val nextAttempt = activeAutoReconnectCount + 1
        if (nextAttempt > MAX_AUTO_RECONNECT) {
            _isBuffering.value = false
            _playbackStatus.value = StreamPlaybackStatus.FAILED
            _statusDetail.value = "$reason — silakan tekan Muat Ulang"
            _errorMessage.value = "$reason (gagal setelah $MAX_AUTO_RECONNECT percobaan)"
            return
        }
        activeAutoReconnectCount = nextAttempt
        _reconnectAttempt.value = nextAttempt
        _playbackStatus.value = StreamPlaybackStatus.RECONNECTING
        _isBuffering.value = true
        _errorMessage.value = null
        val waitMs = when (nextAttempt) {
            1 -> 2_000L
            2 -> 4_000L
            else -> 6_000L
        }
        _statusDetail.value = "$reason • Percobaan $nextAttempt/$MAX_AUTO_RECONNECT (${waitMs / 1000}d)"
        watchdogJob?.cancel()
        loadJob?.cancel()
        reconnectJob = scope.launch {
            delay(waitMs)
            if (isActive && currentChannel?.id == ch.id) {
                resetSessionParsers()
                startChannelLoad(ch, activeDecoder, currentAudioMode, currentPreferAudioDescription)
            }
        }
    }

    private fun startStallWatchdog(
        player: ExoPlayer,
        channel: Channel,
        resolved: ResolvedStream,
        decoder: DecoderEngine,
        effectiveAccel: DecoderAccelerationMode,
        preferAudioDescription: Boolean,
        retryAttempt: Int,
        containerFallbackAttempt: Int,
        forceNoCookies: Boolean,
        isLiveStream: Boolean,
        httpTransportMode: HttpTransportMode = HttpTransportMode.OKHTTP_DEFAULT
    ) {
        watchdogJob?.cancel()
        watchdogJob = scope.launch {
            var lastFrames = player.videoDecoderCounters?.renderedOutputBufferCount ?: 0
            var lastDropped = player.videoDecoderCounters?.droppedBufferCount ?: 0
            var lastPos = player.currentPosition
            var lastBytes = liveByteCounter.get()
            var videoFrozenSec = 0
            var stutterSec = 0
            var zeroFrameReadySec = 0
            var swSeekRecoveryAttempted = false
            var networkStagnantSec = 0
            var bufferingSec = 0
            var stableSec = 0
            var lastLiveEdgeSnapAtMs = 0L

            while (isActive && _exoPlayer.value === player && currentChannel?.id == channel.id) {
                delay(1_000L)
                val status = _playbackStatus.value
                if (status == StreamPlaybackStatus.FAILED || status == StreamPlaybackStatus.RECONNECTING) {
                    continue
                }
                val pbState = player.playbackState
                val maxBufferingSec = maxOf(10, (currentBufferSizeMode.playbackMs / 1000) + 9)
                val inGrace = (SystemClock.elapsedRealtime() - lastDiscontinuityAtMs) < 3_000L
                if (pbState == Player.STATE_BUFFERING && player.playWhenReady) {
                    bufferingSec++
                    videoFrozenSec = 0
                    stutterSec = 0
                    zeroFrameReadySec = 0
                    networkStagnantSec = 0
                    stableSec = 0
                    if (isLiveStream && bufferingSec >= maxBufferingSec) {
                        scheduleAutoReconnect("Buffering terlalu lama")
                        break
                    }
                } else if (pbState == Player.STATE_READY && player.isPlaying && !inGrace) {
                    bufferingSec = 0
                    val curFrames = player.videoDecoderCounters?.renderedOutputBufferCount ?: 0
                    val curDropped = player.videoDecoderCounters?.droppedBufferCount ?: 0
                    val curPos = player.currentPosition
                    val curBytes = liveByteCounter.get()
                    val hasVideo = !channel.isRadio && (player.videoFormat != null || _techInfo.value.height > 0)

                    if (hasVideo && curFrames == 0) {
                        zeroFrameReadySec++
                    } else {
                        zeroFrameReadySec = 0
                    }

                    val streamAdvancing = curPos != lastPos || curBytes != lastBytes
                    val frameDelta = (curFrames - lastFrames).coerceAtLeast(0)
                    val dropDelta = (curDropped - lastDropped).coerceAtLeast(0)
                    val videoFroze = PlaybackSyncPolicy.isVideoFrozen(
                        hasVideo = hasVideo,
                        renderedFrames = curFrames,
                        previousRenderedFrames = lastFrames,
                        zeroFrameReadySeconds = zeroFrameReadySec
                    )
                    val severeStutter = hasVideo && streamAdvancing && !videoFroze &&
                        ((curFrames > 0 && frameDelta in 1..4) || dropDelta >= 15)

                    if (videoFroze && streamAdvancing && effectiveAccel != DecoderAccelerationMode.SOFTWARE) {
                        videoFrozenSec++
                        stutterSec = 0
                        stableSec = 0
                        if (videoFrozenSec >= 4) {
                            triggerHardwareFallback(
                                reason = if (curFrames == 0) "Visual gagal merender frame awal" else "Video membeku (HW decode macet)",
                                channel = channel,
                                resolved = resolved,
                                decoder = decoder,
                                preferAudioDescription = preferAudioDescription,
                                retryAttempt = retryAttempt,
                                containerFallbackAttempt = containerFallbackAttempt,
                                forceNoCookies = forceNoCookies,
                                isLiveStream = isLiveStream,
                                explicitFailedCodecName = activeVideoDecoderName,
                                httpTransportMode = httpTransportMode
                            )
                            break
                        }
                    } else if (severeStutter && effectiveAccel != DecoderAccelerationMode.SOFTWARE) {
                        stutterSec++
                        videoFrozenSec = 0
                        stableSec = 0
                        if (stutterSec >= 6) {
                            triggerHardwareFallback(
                                reason = "Video tersendat (${frameDelta} fps / drop $dropDelta) pada dekoder hardware",
                                channel = channel,
                                resolved = resolved,
                                decoder = decoder,
                                preferAudioDescription = preferAudioDescription,
                                retryAttempt = retryAttempt,
                                containerFallbackAttempt = containerFallbackAttempt,
                                forceNoCookies = forceNoCookies,
                                isLiveStream = isLiveStream,
                                explicitFailedCodecName = activeVideoDecoderName,
                                httpTransportMode = httpTransportMode
                            )
                            break
                        }
                    } else if (videoFroze && streamAdvancing && effectiveAccel == DecoderAccelerationMode.SOFTWARE) {
                        videoFrozenSec++
                        stutterSec = 0
                        stableSec = 0
                        if (videoFrozenSec == 3 && !swSeekRecoveryAttempted && isLiveStream) {
                            swSeekRecoveryAttempted = true
                            Log.w(TAG, "SW video membeku — sinkronkan ulang posisi live ke keyframe terbaru")
                            runCatching { player.seekToDefaultPosition() }
                        } else if (videoFrozenSec >= 6 && isLiveStream) {
                            scheduleAutoReconnect("Visual membeku pada dekoder software")
                            break
                        }
                    } else if (videoFroze || (isLiveStream && !streamAdvancing)) {
                        networkStagnantSec++
                        videoFrozenSec = if (videoFroze) videoFrozenSec + 1 else 0
                        stutterSec = 0
                        stableSec = 0
                        if (networkStagnantSec >= 7 && isLiveStream) {
                            scheduleAutoReconnect(
                                if (videoFroze) "Gambar siaran membeku" else "Aliran data terhenti"
                            )
                            break
                        }
                    } else {
                        videoFrozenSec = 0
                        stutterSec = 0
                        networkStagnantSec = 0
                        stableSec++
                        if (stableSec >= 5) {
                            swSeekRecoveryAttempted = false
                            if (activeAutoReconnectCount > 0) {
                                activeAutoReconnectCount = 0
                                _reconnectAttempt.value = 0
                            }
                        }
                        // Kejar ujung siaran hanya jika offset live benar-benar tertinggal jauh (>25 dtk)
                        // agar pergantian segmen HLS normal (4-10 dtk) tidak memicu seek ulang berkala.
                        val nowMs = SystemClock.elapsedRealtime()
                        val liveOffsetMs = if (isLiveStream && player.isCurrentMediaItemLive) {
                            player.currentLiveOffset
                        } else {
                            C.TIME_UNSET
                        }
                        val runawayThresholdMs = maxOf(currentBufferSizeMode.liveMaxOffsetMs * 2L + 12_000L, 25_000L)
                        if (liveOffsetMs != C.TIME_UNSET &&
                            liveOffsetMs > runawayThresholdMs &&
                            (nowMs - lastLiveEdgeSnapAtMs) > 30_000L
                        ) {
                            lastLiveEdgeSnapAtMs = nowMs
                            Log.d(TAG, "Live drift ${liveOffsetMs}ms > batas ${runawayThresholdMs}ms; kejar tepi siaran langsung")
                            runCatching { player.seekToDefaultPosition() }
                        }
                    }
                    lastFrames = curFrames
                    lastDropped = curDropped
                    lastPos = curPos
                    lastBytes = curBytes
                } else {
                    bufferingSec = 0
                    videoFrozenSec = 0
                    zeroFrameReadySec = 0
                    networkStagnantSec = 0
                }
            }
        }
    }

    private fun startTelemetryPolling(player: ExoPlayer, drmLabel: String) {
        telemetryJob?.cancel()
        telemetryJob = scope.launch {
            while (isActive && _exoPlayer.value === player) {
                delay(1500L)
                updateTracksAndTech(player, drmLabel)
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
        val tsMeta = parsedTsMeta

        // Tampilkan & kunci frame rate murni dari sumber siaran (VUI SPS/VPS/MPEG-2/PES PTS),
        // BUKAN dari FPS render bawaan pemutar aplikasi.
        val candidateFps = listOf(
            vFmt?.frameRate?.takeIf { it > 0f } ?: 0f,
            selectedVideo?.frameRate?.takeIf { it > 0f } ?: 0f,
            tsMeta?.videoFrameRateFps?.takeIf { it > 0f } ?: 0f
        ).firstOrNull { it > 0f } ?: 0f

        if (candidateFps > 0f) {
            lockedNominalFps = snapBroadcastFps(candidateFps)
        }
        val fps = if (lockedNominalFps > 0f) lockedNominalFps else 0f

        // Strict Content Bitrate (container format bitrate or ES PTS content bitrate; never demuxed TS/HTTP byte rate)
        val vBitrate = listOf(
            vFmt?.bitrate ?: 0,
            vFmt?.averageBitrate ?: 0,
            vFmt?.peakBitrate ?: 0,
            selectedVideo?.bitrateBps ?: 0,
            lastTrackVideoBitrateBps,
            tsMeta?.videoContentBitrateBps ?: 0
        ).firstOrNull { it > 0 } ?: 0
        val aBitrate = listOf(
            aFmt?.bitrate ?: 0,
            aFmt?.averageBitrate ?: 0,
            aFmt?.peakBitrate ?: 0,
            selectedAudio?.bitrateBps ?: 0,
            lastTrackAudioBitrateBps,
            tsMeta?.audioContentBitrateBps ?: 0
        ).firstOrNull { it > 0 } ?: 0

        val channels = (aFmt?.channelCount ?: selectedAudio?.channels ?: 0).coerceAtLeast(0)
        val sampleRate = (aFmt?.sampleRate ?: selectedAudio?.sampleRate ?: 0).coerceAtLeast(0)
        val vFields = StreamMediaMetadataExtractor.deriveVideoFields(vFmt, tsMeta, width, height)
        val aFields = StreamMediaMetadataExtractor.deriveAudioFields(aFmt, tsMeta, channels, sampleRate)

        _techInfo.value = _techInfo.value.copy(
            activeDecoder = activeDecoder,
            accelerationMode = currentAccelerationMode,
            hardwareQualityMode = currentQualityMode,
            amlogicCodecEnabled = currentAmlogicEnabled,
            useDeviceBuiltInHardware = currentUseDeviceBuiltInHardware,
            streamBufferSizeMode = currentBufferSizeMode,
            deinterlaceMode = currentDeinterlaceMode,
            videoDecoderName = activeVideoDecoderName,
            isHardwareVideoDecoder = activeVideoDecoderIsHardware,
            activeUserAgent = currentActiveUserAgent,
            activeOrigin = currentActiveOrigin,
            activeReferer = currentActiveReferer,
            videoCodec = vFmt?.sampleMimeType ?: selectedVideo?.codec ?: "-",
            width = width,
            height = height,
            frameRate = fps,
            videoBitrateBps = vBitrate,
            audioCodec = aFmt?.sampleMimeType ?: selectedAudio?.codec ?: "-",
            audioBitrateBps = aBitrate,
            measuredStreamBitrateBps = 0,
            audioSampleRate = sampleRate,
            audioChannels = channels,
            audioChannelMode = audioProcessor.mode,
            hasAudioDescription = aList.any { it.isAudioDescription },
            subtitleStandards = (sList.map { it.standardTag } + tsMeta?.detectedSubtitleStandards.orEmpty()).distinct(),
            hasTeletext = sList.any { it.isTeletext } || (tsMeta?.detectedSubtitleStandards?.contains("Teletext") == true),
            drmScheme = drmLabel,
            droppedFrames = player.videoDecoderCounters?.droppedBufferCount ?: 0,
            bufferedMs = player.totalBufferedDuration,
            bufferStateLabel = when (player.playbackState) {
                Player.STATE_BUFFERING -> "BUFFERING"
                Player.STATE_READY -> if (player.isPlaying) "LIVE / READY" else "PAUSED"
                Player.STATE_ENDED -> "ENDED"
                else -> "IDLE"
            },
            decoderFallbackReason = activeDecoderFallbackReason,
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
                            while (collected.size() < 384 * 1024) {
                                val r = stream.read(buf)
                                if (r <= 0) break
                                collected.write(buf, 0, r)
                            }
                            val parsed = StreamMediaMetadataExtractor.parseTsSegment(collected.toByteArray())
                            if (parsed.videoPid != null || parsed.audioPid != null) {
                                parsedTsMeta = parsed
                                if (parsed.videoFrameRateFps != null && parsed.videoFrameRateFps > 0f && lockedNominalFps <= 0f) {
                                    lockedNominalFps = snapBroadcastFps(parsed.videoFrameRateFps)
                                }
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
            mime == WePlayerSubtitleMimeTypes.APPLICATION_ARIB_B24 || label.contains("b24") -> "ARIB STD-B24"
            mime == WePlayerSubtitleMimeTypes.APPLICATION_ARIB_TTML ||
                label.contains("b27") ||
                codecs.contains("arib") ||
                (fmt.language.equals("ja", true) && WePlayerSubtitleMimeTypes.isTtmlVariant(mime)) -> "ARIB STD-B27"
            mime == MimeTypes.APPLICATION_DVBSUBS || label.contains("dvb") -> "DVB Subtitle"
            mime == MimeTypes.APPLICATION_CEA608 || mime == MimeTypes.APPLICATION_MP4CEA608 || label.contains("608") -> "CEA-608"
            mime == MimeTypes.APPLICATION_CEA708 || label.contains("708") -> "CEA-708"
            mime == WePlayerSubtitleMimeTypes.APPLICATION_EBUTTD || label.contains("ebu") -> "EBU-TT-D"
            mime == WePlayerSubtitleMimeTypes.APPLICATION_IMSC1 ||
                codecs.contains("im1t") || codecs.contains("im1i") || label.contains("imsc") -> "TTML / IMSC 1.1"
            WePlayerSubtitleMimeTypes.isTtmlVariant(mime) -> "TTML / EBU-TT-D"
            label.contains("arib") -> "ARIB STD-B24 / B27"
            mime.contains("teletext") || label.contains("teletext") || label.contains("ttx") -> "Teletext"
            mime == MimeTypes.TEXT_VTT -> "WebVTT"
            mime == MimeTypes.APPLICATION_SUBRIP -> "SubRip (SRT)"
            mime == MimeTypes.TEXT_SSA -> "SSA / ASS"
            else -> mime.substringAfter("/").uppercase().ifBlank { "Teks Siaran" }
        }
    }

    fun selectVideoTrack(info: VideoTrackInfo?) {
        if (_usingLibVlc.value) {
            libVlcAdapter?.selectVideoTrack(info)
            return
        }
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
        if (_usingLibVlc.value) {
            libVlcAdapter?.selectAudioTrack(info)
            return
        }
        val player = _exoPlayer.value ?: return
        if (info.groupIndex !in activeTrackGroups.indices) return
        val group = activeTrackGroups[info.groupIndex]
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .clearOverridesOfType(C.TRACK_TYPE_AUDIO)
            .addOverride(TrackSelectionOverride(group.mediaTrackGroup, info.trackIndex))
            .build()
    }

    fun selectSubtitleTrack(info: SubtitleTrackInfo?) {
        if (_usingLibVlc.value) {
            libVlcAdapter?.selectSubtitleTrack(info)
            return
        }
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
            // Auto-enable Teletext or primary caption track only if user had none selected
            val tracks = _subtitleTracks.value
            if (tracks.isNotEmpty() && tracks.none { it.isSelected }) {
                val target = tracks.firstOrNull { it.isTeletext } ?: tracks.first()
                teletextAutoSelectedTrack = true
                selectSubtitleTrack(target)
            }
            startTeletextReader()
        } else {
            teletextSnifferJob?.cancel()
            teletextSnifferJob = null
            teletextChunkChannel?.close()
            teletextChunkChannel = null
            if (teletextAutoSelectedTrack) {
                teletextAutoSelectedTrack = false
                runCatching { selectSubtitleTrack(null) }
            }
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

        // Capture TS header / SPS VUI / PTS cadence once per stream without second HTTP connection
        if (!tsMetaParsedOnce) {
            var batchToParse: ByteArray? = null
            synchronized(tsMetaLock) {
                if (!tsMetaParsedOnce) {
                    if (tsMetaCaptureBuffer.size() < 448 * 1024) {
                        val space = (448 * 1024) - tsMetaCaptureBuffer.size()
                        tsMetaCaptureBuffer.write(chunk, 0, minOf(chunk.size, space))
                    }
                    if (tsMetaCaptureBuffer.size() >= 384 * 1024) {
                        tsMetaParsedOnce = true
                        batchToParse = tsMetaCaptureBuffer.toByteArray()
                        tsMetaCaptureBuffer.reset()
                    }
                }
            }
            if (batchToParse != null) {
                val bytes = batchToParse!!
                scope.launch(Dispatchers.Default) {
                    runCatching {
                        val parsed = StreamMediaMetadataExtractor.parseTsSegment(bytes)
                        if (parsed.videoPid != null || parsed.audioPid != null) {
                            parsedTsMeta = parsed
                            if (parsed.videoFrameRateFps != null && parsed.videoFrameRateFps > 0f && lockedNominalFps <= 0f) {
                                lockedNominalFps = snapBroadcastFps(parsed.videoFrameRateFps)
                            }
                        }
                    }
                }
            }
        }

        // Enqueue chunk into a single bounded worker channel (prevents coroutine storms & post-close races)
        val curState = _teletextState.value
        if (curState.isOpen && !curState.isHold) {
            teletextChunkChannel?.trySend(chunk)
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
        teletextSnifferJob?.cancel()
        teletextChunkChannel?.close()
        val channel = CoroutineChannel<ByteArray>(capacity = 24, onBufferOverflow = BufferOverflow.DROP_OLDEST)
        teletextChunkChannel = channel
        teletextSnifferJob = scope.launch(Dispatchers.Default) {
            for (chunk in channel) {
                if (!isActive || !_teletextState.value.isOpen) break
                if (_teletextState.value.isHold) continue
                val pages = runCatching {
                    synchronized(teletextParseLock) {
                        ebuTeletextParser.feedTsBytes(chunk)
                    }
                }.getOrDefault(emptyMap())
                if (pages.isNotEmpty() && _teletextState.value.isOpen) {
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

    private fun buildMediaCodecSelector(
        decoder: DecoderEngine,
        accelMode: DecoderAccelerationMode,
        qualityMode: HardwareCodecQualityMode,
        amlogicEnabled: Boolean,
        disabledCodecNames: Set<String>,
        quarantinedCodecNames: Set<String>,
        preferBuiltInHardware: Boolean
    ): MediaCodecSelector = MediaCodecSelector { mimeType, requiresSecure, requiresTunneling ->
        val all = MediaCodecSelector.DEFAULT.getDecoderInfos(mimeType, requiresSecure, requiresTunneling)
        if (!mimeType.startsWith("video/", ignoreCase = true) && !mimeType.startsWith("audio/", ignoreCase = true)) {
            return@MediaCodecSelector all
        }
        EngineMediaCodecCatalog.rankDecoderInfos(
            mimeType = mimeType,
            availableInfos = all,
            decoder = decoder,
            accelMode = accelMode,
            qualityMode = qualityMode,
            amlogicEnabled = amlogicEnabled,
            disabledCodecNames = disabledCodecNames,
            quarantinedCodecNames = quarantinedCodecNames,
            preferBuiltInHardware = preferBuiltInHardware
        )
    }

    private data class CodecErrorMeta(
        val isCodecOrDecoderError: Boolean,
        val decoderName: String?,
        val summary: String
    )

    private fun extractMediaCodecErrorInfo(error: Throwable?): CodecErrorMeta {
        var cur: Throwable? = error
        var depth = 0
        while (cur != null && depth < 12) {
            when (cur) {
                is MediaCodecRenderer.DecoderInitializationException -> {
                    val name = cur.codecInfo?.name
                    return CodecErrorMeta(true, name, "Init gagal: ${name ?: cur.mimeType.orEmpty()}")
                }
                is MediaCodecDecoderException -> {
                    val name = cur.codecInfo?.name
                    return CodecErrorMeta(true, name, "DecoderException: ${name ?: cur.diagnosticInfo.orEmpty()}")
                }
                is MediaCodec.CodecException -> {
                    return CodecErrorMeta(
                        true,
                        activeVideoDecoderName.takeIf { it != "-" },
                        "CodecException(recoverable=${cur.isRecoverable}, transient=${cur.isTransient})"
                    )
                }
            }
            cur = cur.cause
            depth++
        }
        return CodecErrorMeta(false, null, "")
    }

    private fun isHardwareDecoderName(name: String): Boolean {
        return EngineMediaCodecCatalog.isHardwareCodecName(name)
    }

    private fun snapBroadcastFps(rawFps: Float): Float {
        return StreamMediaMetadataExtractor.snapSourceBroadcastFps(rawFps)
    }

    companion object {
        private const val TAG = "WePlayerPlayback"
        private const val MAX_AUTO_RECONNECT = 3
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
                        if (_usingLibVlc.value) {
                            if (!_isPlaying.value) libVlcAdapter?.togglePlayPause()
                            return
                        }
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
                        if (_usingLibVlc.value) {
                            if (_isPlaying.value) libVlcAdapter?.togglePlayPause()
                            return
                        }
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
        if (_usingLibVlc.value) {
            libVlcAdapter?.togglePlayPause()
            return
        }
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
        reconnectJob?.cancel()
        watchdogJob?.cancel()
        telemetryJob?.cancel()
        teletextSnifferJob?.cancel()
        teletextSnifferJob = null
        teletextChunkChannel?.close()
        teletextChunkChannel = null
        teletextAutoSelectedTrack = false
        tsProbeJob?.cancel()
        releaseExoOnly()
        releaseLibVlcOnly()
        releaseLegacyOnly()
        releaseMediaSession()
        _usingLibVlc.value = false
        _usingLegacyMediaPlayer.value = false
        _isPlaying.value = false
        _isBuffering.value = false
        _reconnectAttempt.value = 0
        _playbackStatus.value = StreamPlaybackStatus.IDLE
        _statusDetail.value = ""
    }

    private fun releaseExoOnly() {
        watchdogJob?.cancel()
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

    private fun releaseLibVlcOnly() {
        val adapter = libVlcAdapter
        libVlcAdapter = null
        _usingLibVlc.value = false
        adapter?.stopAndRelease(detachViewOnly = true)
    }

    private fun releaseLegacyOnly() {
        legacyIsPrepared = false
        legacyVideoRendered = false
        runCatching { androidMediaPlayer?.setSurface(null) }
        runCatching { androidMediaPlayer?.stop() }
        runCatching { androidMediaPlayer?.release() }
        androidMediaPlayer = null
    }
}

object PlaybackSyncPolicy {
    const val OUTPUT_DROP_LATE_THRESHOLD_US: Long = -32_000L
    const val KEYFRAME_DROP_LATE_THRESHOLD_US: Long = -1_500_000L
    const val FORCE_RENDER_LATE_THRESHOLD_US: Long = -30_000L
    const val FORCE_RENDER_MAX_ELAPSED_US: Long = 75_000L

    fun shouldDropVideoOutputFrame(earlyUs: Long, isLastBuffer: Boolean): Boolean {
        return earlyUs < OUTPUT_DROP_LATE_THRESHOLD_US && !isLastBuffer
    }

    fun shouldDropVideoToKeyframe(earlyUs: Long, isLastBuffer: Boolean): Boolean {
        return earlyUs < KEYFRAME_DROP_LATE_THRESHOLD_US && !isLastBuffer
    }

    fun shouldForceRenderVideoFrame(earlyUs: Long, elapsedSinceLastRenderUs: Long): Boolean {
        return earlyUs < FORCE_RENDER_LATE_THRESHOLD_US && elapsedSinceLastRenderUs > FORCE_RENDER_MAX_ELAPSED_US
    }

    fun isVideoFrozen(
        hasVideo: Boolean,
        renderedFrames: Int,
        previousRenderedFrames: Int,
        zeroFrameReadySeconds: Int
    ): Boolean {
        if (!hasVideo) return false
        return (renderedFrames > 0 && renderedFrames == previousRenderedFrames) ||
            (renderedFrames == 0 && zeroFrameReadySeconds >= 3)
    }

    fun isEmulatorEnvironment(
        fingerprint: String? = Build.FINGERPRINT,
        hardware: String? = Build.HARDWARE,
        model: String? = Build.MODEL,
        product: String? = Build.PRODUCT,
        brand: String? = Build.BRAND,
        device: String? = Build.DEVICE,
        manufacturer: String? = Build.MANUFACTURER
    ): Boolean {
        val fp = fingerprint.orEmpty().lowercase()
        val hw = hardware.orEmpty().lowercase()
        val mdl = model.orEmpty().lowercase()
        val prd = product.orEmpty().lowercase()
        val brd = brand.orEmpty().lowercase()
        val dev = device.orEmpty().lowercase()
        val mfg = manufacturer.orEmpty().lowercase()
        return fp.startsWith("generic") ||
            fp.contains("vbox") ||
            hw.contains("goldfish") ||
            hw.contains("ranchu") ||
            hw.contains("cutf") ||
            mdl.contains("google_sdk") ||
            mdl.contains("emulator") ||
            mdl.contains("android sdk built for") ||
            mdl.contains("cuttlefish") ||
            prd.contains("sdk_gphone") ||
            prd.contains("sdk_x86") ||
            prd.contains("vbox86p") ||
            prd.contains("emulator") ||
            prd.contains("cf_x86") ||
            prd.contains("cf_arm") ||
            dev.startsWith("generic") ||
            dev.contains("emu64") ||
            dev.contains("vsoc_") ||
            (brd.startsWith("generic") && dev.startsWith("generic")) ||
            mfg.contains("genymotion")
    }
}

@OptIn(UnstableApi::class)
private class BroadcastMediaCodecVideoRenderer(
    builder: MediaCodecVideoRenderer.Builder,
    private val sourceFpsProvider: () -> Float,
    private val isCompatibilityMode: Boolean
) : MediaCodecVideoRenderer(builder) {

    override fun getMediaFormat(
        format: Format,
        codecMimeType: String,
        codecMaxValues: CodecMaxValues,
        codecOperatingRate: Float,
        deviceNeedsNoPostProcessWorkaround: Boolean,
        tunnelingAudioSessionId: Int
    ): MediaFormat {
        val mf = super.getMediaFormat(
            format,
            codecMimeType,
            codecMaxValues,
            codecOperatingRate,
            deviceNeedsNoPostProcessWorkaround,
            tunnelingAudioSessionId
        )
        val sourceFps = if (format.frameRate > 0f) format.frameRate else sourceFpsProvider()
        if (sourceFps > 0f && !mf.containsKey(MediaFormat.KEY_FRAME_RATE)) {
            mf.setFloat(MediaFormat.KEY_FRAME_RATE, sourceFps)
        }
        if (Build.VERSION.SDK_INT >= 30 &&
            !isCompatibilityMode &&
            !PlaybackSyncPolicy.isEmulatorEnvironment() &&
            !codecMimeType.contains("mpeg2", ignoreCase = true) &&
            !mf.containsKey(MediaFormat.KEY_LOW_LATENCY)
        ) {
            mf.setInteger(MediaFormat.KEY_LOW_LATENCY, 1)
        }
        if (Build.VERSION.SDK_INT >= 23) {
            if (!mf.containsKey(MediaFormat.KEY_PRIORITY)) {
                mf.setInteger(MediaFormat.KEY_PRIORITY, 0)
            }
            if (!isCompatibilityMode &&
                codecOperatingRate <= 0f &&
                !mf.containsKey(MediaFormat.KEY_OPERATING_RATE)
            ) {
                val headroomRate = if (sourceFps > 0f) {
                    maxOf(sourceFps * 2f, 60f).coerceAtMost(120f)
                } else {
                    60f
                }
                mf.setFloat(MediaFormat.KEY_OPERATING_RATE, headroomRate)
            }
        }
        return mf
    }

    override fun onOutputFormatChanged(format: Format, mediaFormat: MediaFormat?) {
        val sourceFps = if (format.frameRate > 0f) format.frameRate else sourceFpsProvider()
        val effectiveFormat = if (format.frameRate <= 0f && sourceFps > 0f) {
            format.buildUpon().setFrameRate(sourceFps).build()
        } else {
            format
        }
        super.onOutputFormatChanged(effectiveFormat, mediaFormat)
    }

    override fun shouldDropOutputBuffer(
        earlyUs: Long,
        elapsedRealtimeUs: Long,
        isLastBuffer: Boolean
    ): Boolean {
        return PlaybackSyncPolicy.shouldDropVideoOutputFrame(earlyUs, isLastBuffer)
    }

    override fun shouldDropBuffersToKeyframe(
        earlyUs: Long,
        elapsedRealtimeUs: Long,
        isLastBuffer: Boolean
    ): Boolean {
        return PlaybackSyncPolicy.shouldDropVideoToKeyframe(earlyUs, isLastBuffer)
    }

    override fun shouldForceRenderOutputBuffer(
        earlyUs: Long,
        elapsedSinceLastRenderUs: Long
    ): Boolean {
        return PlaybackSyncPolicy.shouldForceRenderVideoFrame(earlyUs, elapsedSinceLastRenderUs)
    }
}

@OptIn(UnstableApi::class)
private class TsTapDataSource(
    private val upstream: DataSource,
    private val shouldTapChunk: () -> Boolean,
    private val onByteCount: (Long) -> Unit,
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
            onByteCount(bytesRead.toLong())
            if (shouldTapChunk()) {
                if (looksLikeTs == null) {
                    looksLikeTs = detectTsSignature(buffer, offset, bytesRead)
                }
                if (looksLikeTs == true) {
                    val copy = ByteArray(bytesRead)
                    System.arraycopy(buffer, offset, copy, 0, bytesRead)
                    onTsChunk(copy)
                }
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
