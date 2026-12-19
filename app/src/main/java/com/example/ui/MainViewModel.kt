package com.example.ui

import android.app.Application
import android.content.Intent
import android.content.pm.PackageManager
import android.media.MediaCodecList
import android.net.Uri
import android.os.Build
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.db.AppDatabase
import com.example.data.db.SettingsStore
import com.example.data.model.AppSettings
import com.example.data.model.AspectRatioMode
import com.example.data.model.AudioChannelMode
import com.example.data.model.BlindSearchCandidate
import com.example.data.model.Channel
import com.example.data.model.ChannelSortMode
import com.example.data.model.DecoderAccelerationMode
import com.example.data.model.DecoderEngine
import com.example.data.model.DeinterlaceMode
import com.example.data.model.EpgProgram
import com.example.data.model.HardwareCodecQualityMode
import com.example.data.model.Provider
import com.example.data.model.RecordingItem
import com.example.data.model.RecordingStorageMode
import com.example.data.model.StreamBufferSizeMode
import com.example.data.parser.BlindSearchMode
import com.example.data.parser.M3uParser
import com.example.data.repository.IptvRepository
import com.example.player.EngineCodecCatalogSnapshot
import com.example.player.EngineMediaCodecCatalog
import com.example.player.ManagedPlayerInstance
import com.example.player.StreamRecorder
import com.example.player.StreamResolver
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

enum class AppDestination {
    HOME,
    LIVE_TV,
    RADIO,
    EPG,
    MULTI_SCREEN,
    MEDIA,
    FULLSCREEN_PLAYER
}

enum class MultiScreenLayout(val slotCount: Int, val label: String) {
    AUTO(0, "Otomatis"),
    SINGLE(1, "1 Layar"),
    DUAL(2, "2 Layar"),
    QUAD(4, "4 Layar"),
    SIX(6, "6 Layar"),
    NINE(9, "9 Layar")
}

data class MultiScreenSlotState(
    val slotIndex: Int,
    val channel: Channel? = null,
    val isMuted: Boolean = true,
    val audioMode: AudioChannelMode = AudioChannelMode.STEREO
)

data class BlindSearchUiState(
    val isScanning: Boolean = false,
    val scanned: Int = 0,
    val total: Int = 0,
    val currentUrl: String = "",
    val results: List<BlindSearchCandidate> = emptyList(),
    val error: String? = null
)

data class ExternalPlayerTarget(
    val id: String,
    val label: String,
    val packageName: String?,
    val isInstalled: Boolean,
    val description: String
)

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val db = AppDatabase.getInstance(application)
    private val settingsStore = SettingsStore(application)
    val repository = IptvRepository(application, db, settingsStore)

    val mainPlayer = ManagedPlayerInstance(application, repository::getHttpClient, viewModelScope, allowMediaSession = true)
    val multiPlayers = List(9) {
        ManagedPlayerInstance(application, repository::getHttpClient, viewModelScope, allowMediaSession = false)
    }
    val recorder = StreamRecorder(application, repository::getHttpClient, repository, viewModelScope)

    val settings: StateFlow<AppSettings> = repository.settingsFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, AppSettings())

    val providers: StateFlow<List<Provider>> = repository.providersFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val providerNameMap: StateFlow<Map<Long, String>> = providers
        .map { list -> list.associate { it.id to it.name } }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    val recordings: StateFlow<List<RecordingItem>> = repository.recordingsFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val epgPrograms: StateFlow<List<EpgProgram>> = repository.epgProgramsFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val allChannels: StateFlow<List<Channel>> = combine(
        repository.channelsFlow,
        settings,
        providers
    ) { list, cfg, providerList ->
        sortAndNumberChannelsByPlaylist(
            channels = list,
            providers = providerList,
            sortMode = cfg.channelSortMode
        )
    }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    private val _currentDestination = MutableStateFlow(AppDestination.HOME)
    val currentDestination: StateFlow<AppDestination> = _currentDestination.asStateFlow()

    private val _previousDestination = MutableStateFlow(AppDestination.LIVE_TV)

    private val _selectedChannel = MutableStateFlow<Channel?>(null)
    val selectedChannel: StateFlow<Channel?> = _selectedChannel.asStateFlow()

    private val _epgPreviewChannel = MutableStateFlow<Channel?>(null)
    val epgPreviewChannel: StateFlow<Channel?> = _epgPreviewChannel.asStateFlow()

    private val _showChannelScheduleOverlay = MutableStateFlow(false)
    val showChannelScheduleOverlay: StateFlow<Boolean> = _showChannelScheduleOverlay.asStateFlow()

    private val _selectedCategory = MutableStateFlow("Semua")
    val selectedCategory: StateFlow<String> = _selectedCategory.asStateFlow()

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    private val _showSearchDialog = MutableStateFlow(false)
    val showSearchDialog: StateFlow<Boolean> = _showSearchDialog.asStateFlow()

    private val _showSettingsDrawer = MutableStateFlow(false)
    val showSettingsDrawer: StateFlow<Boolean> = _showSettingsDrawer.asStateFlow()

    private val _activeAspectRatio = MutableStateFlow(AspectRatioMode.FIT)
    val activeAspectRatio: StateFlow<AspectRatioMode> = _activeAspectRatio.asStateFlow()

    private val _activeDecoder = MutableStateFlow(DecoderEngine.EXOPLAYER)
    val activeDecoder: StateFlow<DecoderEngine> = _activeDecoder.asStateFlow()

    private val _multiLayout = MutableStateFlow(MultiScreenLayout.AUTO)
    val multiLayout: StateFlow<MultiScreenLayout> = _multiLayout.asStateFlow()

    private val _multiSlots = MutableStateFlow(List(9) { MultiScreenSlotState(slotIndex = it, isMuted = it != 0) })
    val multiSlots: StateFlow<List<MultiScreenSlotState>> = _multiSlots.asStateFlow()

    private val _unlockedChannelsSession = MutableStateFlow<Set<String>>(emptySet())
    private val _pendingPinChannel = MutableStateFlow<Channel?>(null)
    val pendingPinChannel: StateFlow<Channel?> = _pendingPinChannel.asStateFlow()

    data class BilledMessageNotice(
        val id: Long,
        val message: String
    )

    private val _billedMessageNotice = MutableStateFlow<BilledMessageNotice?>(null)
    val billedMessageNotice: StateFlow<BilledMessageNotice?> = _billedMessageNotice.asStateFlow()
    private var billedNoticeSeq = 0L

    private val _statusBanner = MutableStateFlow<String?>(null)
    val statusBanner: StateFlow<String?> = _statusBanner.asStateFlow()

    private val _isImporting = MutableStateFlow(false)
    val isImporting: StateFlow<Boolean> = _isImporting.asStateFlow()

    private val _blindSearchState = MutableStateFlow(BlindSearchUiState())
    val blindSearchState: StateFlow<BlindSearchUiState> = _blindSearchState.asStateFlow()

    private val _playingRecording = MutableStateFlow<RecordingItem?>(null)
    val playingRecording: StateFlow<RecordingItem?> = _playingRecording.asStateFlow()

    private var autoRefreshJob: Job? = null

    init {
        mainPlayer.setMediaSessionNavigationCallbacks(
            onNext = { chStep(1) },
            onPrev = { chStep(-1) },
            onStopSession = { stopAllPlayback() }
        )
        viewModelScope.launch {
            settings.collect { cfg ->
                _activeAspectRatio.value = cfg.defaultAspectRatio
                _activeDecoder.value = cfg.defaultDecoder
                mainPlayer.setAudioChannelMode(cfg.defaultAudioChannelMode)
                mainPlayer.updateVideoProcessingSettings(
                    accelerationMode = cfg.decoderAccelerationMode,
                    deinterlaceMode = cfg.deinterlaceMode,
                    qualityMode = cfg.hardwareCodecQualityMode,
                    amlogicEnabled = cfg.amlogicCodecEnabled,
                    bufferSizeMode = cfg.streamBufferSizeMode,
                    useDeviceBuiltInHardware = cfg.useDeviceBuiltInHardware,
                    disabledEngineCodecs = cfg.disabledEngineCodecs,
                    reloadIfActive = true
                )
                multiPlayers.forEach { mp ->
                    mp.updateVideoProcessingSettings(
                        accelerationMode = cfg.decoderAccelerationMode,
                        deinterlaceMode = DeinterlaceMode.OFF,
                        qualityMode = cfg.hardwareCodecQualityMode,
                        amlogicEnabled = cfg.amlogicCodecEnabled,
                        bufferSizeMode = cfg.streamBufferSizeMode,
                        useDeviceBuiltInHardware = cfg.useDeviceBuiltInHardware,
                        disabledEngineCodecs = cfg.disabledEngineCodecs,
                        reloadIfActive = false
                    )
                }
                repository.setAllowInvalidSsl(cfg.allowInvalidSsl)
                mainPlayer.setMediaSessionEnabled(cfg.mediaSessionEnabled)
            }
        }
        viewModelScope.launch {
            settings
                .map { it.playlistAutoRefreshMinutes }
                .distinctUntilChanged()
                .collect { minutes ->
                    autoRefreshJob?.cancel()
                    if (minutes > 0) {
                        autoRefreshJob = viewModelScope.launch {
                            while (isActive) {
                                delay(minutes * 60_000L)
                                refreshAllProvidersInternal(silent = true)
                            }
                        }
                    }
                }
        }
    }

    fun navigateTo(dest: AppDestination) {
        val prev = _currentDestination.value
        if (prev != AppDestination.FULLSCREEN_PLAYER && dest == AppDestination.FULLSCREEN_PLAYER) {
            _previousDestination.value = prev
        }
        if (dest != AppDestination.FULLSCREEN_PLAYER) {
            _showChannelScheduleOverlay.value = false
        }
        if (dest != AppDestination.EPG) {
            _epgPreviewChannel.value = null
        }
        _currentDestination.value = dest
        enforcePlaybackScope(dest)
        if (dest == AppDestination.MEDIA) {
            scanRecordingFolders(silent = true)
        }
    }

    fun openChannelSchedule(channel: Channel) {
        if (isChannelLocked(channel)) {
            _pendingPinChannel.value = channel
            return
        }
        playChannelInternal(channel, goFullscreen = true)
        _showChannelScheduleOverlay.value = true
    }

    fun openChannelScheduleFromPlayer() {
        _showChannelScheduleOverlay.value = true
    }

    fun closeChannelScheduleFromPlayer() {
        _showChannelScheduleOverlay.value = false
    }

    fun stopEpgPreview() {
        _epgPreviewChannel.value = null
        mainPlayer.stopAndRelease()
    }

    fun navigateBack(): Boolean {
        if (_showSettingsDrawer.value) {
            _showSettingsDrawer.value = false
            return true
        }
        if (_showSearchDialog.value) {
            _showSearchDialog.value = false
            return true
        }
        if (_currentDestination.value == AppDestination.FULLSCREEN_PLAYER && _showChannelScheduleOverlay.value) {
            _showChannelScheduleOverlay.value = false
            return true
        }
        return when (_currentDestination.value) {
            AppDestination.FULLSCREEN_PLAYER -> {
                _playingRecording.value = null
                _showChannelScheduleOverlay.value = false
                val target = _previousDestination.value
                _currentDestination.value = target
                enforcePlaybackScope(target)
                true
            }
            AppDestination.HOME -> false
            else -> {
                _epgPreviewChannel.value = null
                _currentDestination.value = AppDestination.HOME
                enforcePlaybackScope(AppDestination.HOME)
                true
            }
        }
    }

    private fun enforcePlaybackScope(dest: AppDestination) {
        // Play stream ONLY in FULLSCREEN_PLAYER, MULTI_SCREEN, and when viewing a channel in EPG (Spec #2)
        when (dest) {
            AppDestination.FULLSCREEN_PLAYER -> {
                multiPlayers.forEach { it.stopAndRelease() }
            }
            AppDestination.MULTI_SCREEN -> {
                mainPlayer.stopAndRelease()
                // Restart active slots if needed
                _multiSlots.value.forEach { slot ->
                    val ch = slot.channel
                    if (ch != null && multiPlayers[slot.slotIndex].exoPlayer.value == null &&
                        !multiPlayers[slot.slotIndex].usingLegacyMediaPlayer.value &&
                        !multiPlayers[slot.slotIndex].usingLibVlc.value
                    ) {
                        multiPlayers[slot.slotIndex].playChannel(
                            channel = ch,
                            decoder = _activeDecoder.value,
                            audioMode = slot.audioMode,
                            preferAudioDescription = settings.value.preferAudioDescription
                        )
                        multiPlayers[slot.slotIndex].setMuted(slot.isMuted)
                    }
                }
            }
            AppDestination.EPG -> {
                multiPlayers.forEach { it.stopAndRelease() }
                if (_epgPreviewChannel.value == null) {
                    mainPlayer.stopAndRelease()
                }
            }
            AppDestination.HOME,
            AppDestination.LIVE_TV,
            AppDestination.RADIO,
            AppDestination.MEDIA -> {
                mainPlayer.stopAndRelease()
                multiPlayers.forEach { it.stopAndRelease() }
            }
        }
    }

    fun setSettingsDrawerOpen(open: Boolean) {
        _showSettingsDrawer.value = open
    }

    fun setSearchDialogOpen(open: Boolean) {
        _showSearchDialog.value = open
    }

    fun updateSearchQuery(q: String) {
        _searchQuery.value = q
    }

    fun selectCategory(cat: String) {
        _selectedCategory.value = cat
    }

    fun chStep(delta: Int) {
        val cur = _selectedChannel.value
        val list = if (cur != null) {
            allChannels.value.filter { it.isRadio == cur.isRadio }
        } else {
            allChannels.value
        }
        if (list.isEmpty()) return
        val curIdx = cur?.let { c -> list.indexOfFirst { it.id == c.id } } ?: -1
        val nextIdx = if (curIdx < 0) 0 else (curIdx + delta + list.size) % list.size
        val target = list[nextIdx]
        val shouldFullscreen = _currentDestination.value == AppDestination.FULLSCREEN_PLAYER
        requestChannelPlayback(target, goFullscreen = shouldFullscreen)
    }

    fun cycleAudioChannelMode() {
        val modes = AudioChannelMode.entries
        val cur = mainPlayer.techInfo.value.audioChannelMode
        val next = modes[(modes.indexOf(cur) + 1) % modes.size]
        setAudioChannelMode(next)
        postBanner("Audio: ${next.label}")
    }

    fun currentProgramFor(channel: Channel, nowMs: Long = System.currentTimeMillis()): EpgProgram? {
        if (epgPrograms.value.isEmpty()) return null
        return epgPrograms.value.firstOrNull { prog ->
            matchesEpgChannel(channel, prog) && prog.isAiringAt(nowMs)
        }
    }

    fun upcomingProgramsFor(channel: Channel, nowMs: Long = System.currentTimeMillis()): List<EpgProgram> {
        return epgPrograms.value.filter { prog ->
            matchesEpgChannel(channel, prog) && prog.endTimeMs > nowMs
        }.sortedBy { it.startTimeMs }.take(8)
    }

    fun programsForChannel(channel: Channel): List<EpgProgram> {
        return epgPrograms.value.filter { prog ->
            matchesEpgChannel(channel, prog)
        }.sortedBy { it.startTimeMs }
    }

    fun matchesEpgChannel(channel: Channel, prog: EpgProgram): Boolean {
        if (channel.tvgId.isNotBlank() && prog.channelTvgId.equals(channel.tvgId, ignoreCase = true)) {
            return true
        }
        if (prog.channelNameHint.isNotBlank() && prog.channelNameHint.equals(channel.name, ignoreCase = true)) {
            return true
        }
        if (channel.tvgName.isNotBlank() && prog.channelNameHint.equals(channel.tvgName, ignoreCase = true)) {
            return true
        }
        return prog.channelTvgId.equals(channel.tvgName, ignoreCase = true) ||
            prog.channelTvgId.equals(channel.name, ignoreCase = true)
    }

    fun isChannelLocked(channel: Channel): Boolean {
        val cfg = settings.value
        if (!cfg.parentalLockEnabled) return false
        if (_unlockedChannelsSession.value.contains(channel.id)) return false
        val currentProg = currentProgramFor(channel)
        val rating = currentProg?.ageRating ?: return false
        return rating >= cfg.parentalMinAgeRating
    }

    fun requestChannelPlayback(channel: Channel, goFullscreen: Boolean) {
        if (isChannelLocked(channel)) {
            _pendingPinChannel.value = channel
            return
        }
        playChannelInternal(channel, goFullscreen)
    }

    fun submitParentalPin(pin: String): Boolean {
        val cfg = settings.value
        return if (pin == cfg.parentalPin) {
            val ch = _pendingPinChannel.value
            _pendingPinChannel.value = null
            if (ch != null) {
                _unlockedChannelsSession.value = _unlockedChannelsSession.value + ch.id
                playChannelInternal(ch, goFullscreen = true)
            }
            true
        } else {
            false
        }
    }

    fun dismissParentalPrompt() {
        _pendingPinChannel.value = null
    }

    private fun playChannelInternal(channel: Channel, goFullscreen: Boolean) {
        _playingRecording.value = null
        val sameChannel = _selectedChannel.value?.id == channel.id
        _selectedChannel.value = channel
        val decoderToUse = channel.preferredDecoder
            ?.let { id -> DecoderEngine.entries.firstOrNull { it.id == id } }
            ?: _activeDecoder.value
        _activeDecoder.value = decoderToUse

        if (goFullscreen) {
            navigateTo(AppDestination.FULLSCREEN_PLAYER)
        }
        if (!sameChannel || (mainPlayer.exoPlayer.value == null && !mainPlayer.usingLegacyMediaPlayer.value && !mainPlayer.usingLibVlc.value)) {
            mainPlayer.playChannel(
                channel = channel,
                decoder = decoderToUse,
                audioMode = settings.value.defaultAudioChannelMode,
                preferAudioDescription = settings.value.preferAudioDescription
            )
        }
    }

    fun switchDecoder(engine: DecoderEngine, saveForChannelOnly: Boolean = false) {
        _activeDecoder.value = engine
        val ch = _selectedChannel.value ?: return
        if (saveForChannelOnly) {
            viewModelScope.launch { repository.saveChannelPreferredDecoder(ch.id, engine.id) }
        }
        mainPlayer.playChannel(
            channel = ch,
            decoder = engine,
            audioMode = mainPlayer.techInfo.value.audioChannelMode,
            preferAudioDescription = settings.value.preferAudioDescription
        )
        postBanner("Dekoder diganti ke ${engine.displayName}")
    }

    fun setAspectRatio(mode: AspectRatioMode) {
        _activeAspectRatio.value = mode
        mainPlayer.updateAspectRatio(mode)
    }

    fun setAudioChannelMode(mode: AudioChannelMode) {
        mainPlayer.setAudioChannelMode(mode)
    }

    fun setDecoderAccelerationMode(mode: DecoderAccelerationMode) {
        updateSettings { it.copy(decoderAccelerationMode = mode) }
        postBanner("Mode akselerasi: ${mode.label}")
    }

    fun setDeinterlaceMode(mode: DeinterlaceMode) {
        updateSettings { it.copy(deinterlaceMode = mode) }
        postBanner("Deinterlacing: ${mode.label}")
    }

    fun setHardwareCodecQualityMode(mode: HardwareCodecQualityMode) {
        updateSettings { it.copy(hardwareCodecQualityMode = mode) }
        postBanner("Kualitas Codec Hardware: ${mode.label}")
    }

    fun setAmlogicCodecEnabled(enabled: Boolean) {
        updateSettings { it.copy(amlogicCodecEnabled = enabled) }
        postBanner(if (enabled) "Dekoder AmLogic diaktifkan" else "Dekoder AmLogic dinonaktifkan")
    }

    fun setStreamBufferSizeMode(mode: StreamBufferSizeMode) {
        updateSettings { it.copy(streamBufferSizeMode = mode) }
        postBanner("Ukuran Buffer Siaran: ${mode.label}")
    }

    fun setUseDeviceBuiltInHardware(enabled: Boolean) {
        updateSettings { it.copy(useDeviceBuiltInHardware = enabled) }
        postBanner(
            if (enabled) "Perangkat Keras Bawaan Perangkat diaktifkan"
            else "Perangkat Keras Bawaan Perangkat dinonaktifkan"
        )
    }

    fun setShowDebugOverlay(enabled: Boolean) {
        updateSettings { it.copy(showDebugOverlay = enabled) }
        postBanner(
            if (enabled) "Overlay debug pemutar diaktifkan"
            else "Overlay debug pemutar dinonaktifkan"
        )
    }

    fun setEngineCodecEnabled(codecName: String, enabled: Boolean) {
        updateSettings { cfg ->
            val updated = if (enabled) {
                cfg.disabledEngineCodecs - codecName
            } else {
                cfg.disabledEngineCodecs + codecName
            }
            cfg.copy(disabledEngineCodecs = updated)
        }
    }

    fun enableAllEngineCodecs() {
        updateSettings { it.copy(disabledEngineCodecs = emptySet()) }
        postBanner("Semua 45 MediaCodec diaktifkan kembali")
    }

    fun queryInstalledExternalPlayers(): List<ExternalPlayerTarget> {
        val pm = getApplication<Application>().packageManager
        fun isPkgInstalled(pkg: String): Boolean = runCatching {
            if (Build.VERSION.SDK_INT >= 33) {
                pm.getPackageInfo(pkg, PackageManager.PackageInfoFlags.of(0))
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageInfo(pkg, 0)
            }
            true
        }.getOrDefault(false)

        val candidates = listOf(
            Triple("kodi", "Kodi Media Center", "org.xbmc.kodi" to "Pemutar HTPC + PVR & Deinterlacing HW/SW penuh"),
            Triple("vlc", "VLC for Android", "org.videolan.vlc" to "LibVLC dengan deinterlacing Yadif/Bob & MPEG-TS"),
            Triple("mpv", "mpv-android", "is.xyz.mpv" to "FFmpeg + GPU shader deinterlacing & latensi rendah"),
            Triple("mx_pro", "MX Player Pro", "com.mxtech.videoplayer.pro" to "Dekoder HW/HW+/SW Android"),
            Triple("mx_free", "MX Player", "com.mxtech.videoplayer.ad" to "Dekoder HW/HW+/SW Android")
        )
        return candidates.map { (id, name, pkgDesc) ->
            ExternalPlayerTarget(
                id = id,
                label = name,
                packageName = pkgDesc.first,
                isInstalled = isPkgInstalled(pkgDesc.first),
                description = pkgDesc.second
            )
        } + ExternalPlayerTarget(
            id = "system",
            label = "Pemutar Video Sistem Lainnya",
            packageName = null,
            isInstalled = true,
            description = "Pilih aplikasi pemutar video lain yang terpasang di perangkat"
        )
    }

    fun openExternalPlayer(targetPackage: String? = null, targetLabel: String? = null) {
        val ch = _selectedChannel.value
        val rec = _playingRecording.value
        val rawUrl = ch?.streamUrl ?: rec?.filePathOrUri ?: return
        val title = ch?.name ?: rec?.channelName ?: "WePlayer Stream"
        val isRadio = ch?.isRadio == true
        val headers = if (ch != null) StreamResolver.buildHeaders(ch, rawUrl) else emptyMap()
        val ua = headers["User-Agent"] ?: StreamResolver.DEFAULT_BROWSER_UA

        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(Uri.parse(rawUrl), if (isRadio) "audio/*" else "video/*")
            putExtra("title", title)
            putExtra("http-user-agent", ua)
            if (headers.isNotEmpty()) {
                val flat = headers.entries.flatMap { listOf(it.key, it.value) }.toTypedArray()
                putExtra("headers", flat)
            }
            if (!targetPackage.isNullOrBlank()) {
                setPackage(targetPackage)
            }
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching {
            getApplication<Application>().startActivity(intent)
        }.onFailure {
            val appName = targetLabel ?: "Pemutar eksternal"
            postBanner("$appName belum terpasang atau tidak mendukung stream ini")
        }
    }

    fun toggleRecordCurrent() {
        val recState = recorder.state.value
        if (recState.isRecording) {
            recorder.stopRecording()
            postBanner("Rekaman disimpan ke Perpustakaan Media")
            return
        }
        val ch = _selectedChannel.value ?: return
        val progTitle = currentProgramFor(ch)?.title ?: ch.name
        recorder.startRecording(ch, progTitle, settings.value) { err ->
            postBanner("Gagal merekam: $err")
        }
    }

    fun scanRecordingFolders(silent: Boolean = false) {
        viewModelScope.launch {
            val found = repository.scanStorageRecordings(settings.value)
            if (!silent) {
                postBanner(
                    if (found > 0) "Ditemukan $found berkas rekaman baru di folder penyimpanan"
                    else "Daftar rekaman sudah terbaru"
                )
            }
        }
    }

    fun playRecording(item: RecordingItem) {
        _playingRecording.value = item
        _selectedChannel.value = null
        navigateTo(AppDestination.FULLSCREEN_PLAYER)
        mainPlayer.playLocalRecording(
            uriOrPath = item.filePathOrUri,
            title = item.channelName,
            isExternalSaf = item.isExternalSaf,
            decoder = _activeDecoder.value
        )
    }

    fun deleteRecording(item: RecordingItem) {
        viewModelScope.launch {
            repository.deleteRecording(item)
            postBanner("Rekaman dihapus")
        }
    }

    // Multi-Screen controls
    fun setMultiScreenLayout(layout: MultiScreenLayout) {
        _multiLayout.value = layout
    }

    fun assignMultiSlotChannel(slotIndex: Int, channel: Channel) {
        if (isChannelLocked(channel)) {
            postBanner("Saluran terkunci oleh Kunci Orang Tua")
            return
        }
        val currentList = _multiSlots.value.toMutableList()
        val slot = currentList[slotIndex]
        currentList[slotIndex] = slot.copy(channel = channel)
        _multiSlots.value = currentList

        multiPlayers[slotIndex].playChannel(
            channel = channel,
            decoder = _activeDecoder.value,
            audioMode = slot.audioMode,
            preferAudioDescription = settings.value.preferAudioDescription
        )
        multiPlayers[slotIndex].setMuted(slot.isMuted)
    }

    fun addChannelToNextEmptyMultiSlot(channel: Channel) {
        val emptyIdx = _multiSlots.value.indexOfFirst { it.channel == null }
        val targetIdx = if (emptyIdx >= 0) emptyIdx else 8
        assignMultiSlotChannel(targetIdx, channel)
    }

    fun toggleMultiSlotMute(slotIndex: Int) {
        val currentList = _multiSlots.value.toMutableList()
        val target = currentList[slotIndex]
        val nextMuted = !target.isMuted
        currentList[slotIndex] = target.copy(isMuted = nextMuted)
        _multiSlots.value = currentList
        multiPlayers[slotIndex].setMuted(nextMuted)
    }

    fun setMultiSlotAudioMode(slotIndex: Int, mode: AudioChannelMode) {
        val currentList = _multiSlots.value.toMutableList()
        currentList[slotIndex] = currentList[slotIndex].copy(audioMode = mode)
        _multiSlots.value = currentList
        multiPlayers[slotIndex].setAudioChannelMode(mode)
    }

    fun clearMultiSlot(slotIndex: Int) {
        multiPlayers[slotIndex].stopAndRelease()
        val currentList = _multiSlots.value.toMutableList()
        currentList[slotIndex] = currentList[slotIndex].copy(channel = null)
        _multiSlots.value = currentList
    }

    // Provider & EPG Actions
    fun addM3uUrl(name: String, m3uUrl: String, xmltvUrl: String) {
        if (m3uUrl.isBlank()) {
            postBanner("Masukkan URL Playlist terlebih dahulu")
            return
        }
        viewModelScope.launch {
            _isImporting.value = true
            val res = repository.addAndImportM3uProvider(name, m3uUrl, xmltvUrl)
            _isImporting.value = false
            res.onSuccess { importResult ->
                val epgNote = if (importResult.epgCount > 0) " & ${importResult.epgCount} jadwal EPG" else ""
                postBanner("Berhasil memuat ${importResult.channelCount} saluran$epgNote")
                if (importResult.billedMessage.isNotBlank()) {
                    postBilledMessage(importResult.billedMessage)
                }
            }.onFailure {
                postBanner("Gagal memuat playlist: ${it.message}")
            }
        }
    }

    fun importLocalM3u(name: String, uri: Uri) {
        viewModelScope.launch {
            _isImporting.value = true
            val res = repository.importLocalM3uUri(name, uri)
            _isImporting.value = false
            res.onSuccess { importResult ->
                val epgNote = if (importResult.epgCount > 0) " & ${importResult.epgCount} jadwal EPG" else ""
                postBanner("Berhasil mengimpor ${importResult.channelCount} saluran$epgNote")
                if (importResult.billedMessage.isNotBlank()) {
                    postBilledMessage(importResult.billedMessage)
                }
            }.onFailure {
                postBanner("Gagal membaca berkas M3U: ${it.message}")
            }
        }
    }

    fun refreshProvider(provider: Provider) {
        viewModelScope.launch {
            _isImporting.value = true
            runCatching { repository.refreshProvider(provider.id) }
                .onSuccess { importResult ->
                    postBanner("Diperbarui: ${importResult.channelCount} saluran, ${importResult.epgCount} EPG")
                    if (importResult.billedMessage.isNotBlank()) {
                        postBilledMessage(importResult.billedMessage)
                    }
                }.onFailure {
                    postBanner("Gagal memperbarui: ${it.message}")
                }
            _isImporting.value = false
        }
    }

    fun refreshAllProviders() {
        viewModelScope.launch {
            refreshAllProvidersInternal(silent = false)
        }
    }

    private suspend fun refreshAllProvidersInternal(silent: Boolean) {
        val activeProviders = providers.value.filter { it.isEnabled && it.m3uUrl != "manual://blind-search" }
        if (activeProviders.isEmpty()) return
        if (!silent) _isImporting.value = true
        var totalCh = 0
        var totalEpg = 0
        val billedMessages = linkedSetOf<String>()
        activeProviders.forEach { p ->
            runCatching { repository.refreshProvider(p.id) }
                .onSuccess { importResult ->
                    totalCh += importResult.channelCount
                    totalEpg += importResult.epgCount
                    if (importResult.billedMessage.isNotBlank()) {
                        billedMessages.add(importResult.billedMessage)
                    }
                }
        }
        if (!silent) {
            _isImporting.value = false
            postBanner("Semua playlist diperbarui: $totalCh saluran, $totalEpg EPG")
        }
        if (billedMessages.isNotEmpty()) {
            postBilledMessage(billedMessages.joinToString("   •   "))
        }
    }

    fun toggleProvider(provider: Provider) {
        viewModelScope.launch { repository.toggleProviderEnabled(provider) }
    }

    fun deleteProvider(provider: Provider) {
        viewModelScope.launch {
            repository.deleteProvider(provider.id)
            postBanner("Penyedia ${provider.name} dihapus")
        }
    }

    fun importXmltvUrl(url: String) {
        if (url.isBlank()) return
        viewModelScope.launch {
            _isImporting.value = true
            repository.importXmltvFromUrl(url)
                .onSuccess { count -> postBanner("EPG diimpor: $count jadwal acara") }
                .onFailure { postBanner("Gagal impor EPG: ${it.message}") }
            _isImporting.value = false
        }
    }

    fun importXmltvUri(uri: Uri) {
        viewModelScope.launch {
            _isImporting.value = true
            repository.importXmltvFromUri(uri)
                .onSuccess { count -> postBanner("EPG diimpor: $count jadwal acara") }
                .onFailure { postBanner("Gagal membaca EPG: ${it.message}") }
            _isImporting.value = false
        }
    }

    fun clearEpgCache() {
        viewModelScope.launch {
            repository.clearEpg()
            postBanner("Cache EPG dibersihkan")
        }
    }

    fun runBlindSearch(
        mode: BlindSearchMode,
        hostInput: String,
        ports: String,
        scanSubnet: Boolean,
        sweepTemplate: String,
        sweepStartId: Int,
        sweepEndId: Int,
        udpMulticastPrefix: String,
        udpPort: Int
    ) {
        viewModelScope.launch {
            _blindSearchState.value = BlindSearchUiState(isScanning = true)
            runCatching {
                repository.blindSearch(
                    mode = mode,
                    hostOrInput = hostInput,
                    ports = ports,
                    scanSubnet = scanSubnet,
                    sweepTemplate = sweepTemplate,
                    sweepStartId = sweepStartId,
                    sweepEndId = sweepEndId,
                    udpMulticastPrefix = udpMulticastPrefix,
                    udpPort = udpPort
                ) { scanned, total, url ->
                    _blindSearchState.value = _blindSearchState.value.copy(
                        scanned = scanned,
                        total = total,
                        currentUrl = url
                    )
                }
            }.onSuccess { list ->
                _blindSearchState.value = _blindSearchState.value.copy(
                    isScanning = false,
                    results = list
                )
                if (list.isEmpty()) {
                    postBanner("Tidak ditemukan playlist/stream aktif pada target")
                }
            }.onFailure { err ->
                _blindSearchState.value = _blindSearchState.value.copy(
                    isScanning = false,
                    error = err.message
                )
            }
        }
    }

    fun importBlindCandidate(candidate: BlindSearchCandidate) {
        viewModelScope.launch {
            if (candidate.streamType.contains("M3U", true) && !candidate.streamType.contains("HLS")) {
                addM3uUrl("Blind Search", candidate.url, "")
            } else {
                repository.addDirectChannel(
                    name = candidate.label,
                    url = candidate.url,
                    isRadio = false,
                    group = "Blind Search"
                )
                postBanner("Ditambahkan: ${candidate.label}")
            }
        }
    }

    fun toggleFavorite(channel: Channel) {
        viewModelScope.launch { repository.toggleFavorite(channel) }
    }

    fun updateSettings(transform: (AppSettings) -> AppSettings) {
        viewModelScope.launch { settingsStore.update(transform) }
    }

    fun setInternalRecordingFolder(uri: Uri) {
        runCatching {
            val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            getApplication<Application>().contentResolver.takePersistableUriPermission(uri, flags)
        }
        updateSettings {
            it.copy(
                recordingStorageMode = RecordingStorageMode.INTERNAL,
                internalSafTreeUri = uri.toString()
            )
        }
        scanRecordingFolders(silent = true)
        postBanner("Folder penyimpanan internal diatur")
    }

    fun setExternalRecordingFolder(uri: Uri) {
        runCatching {
            val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            getApplication<Application>().contentResolver.takePersistableUriPermission(uri, flags)
        }
        updateSettings {
            it.copy(
                recordingStorageMode = RecordingStorageMode.EXTERNAL_SAF,
                externalSafTreeUri = uri.toString()
            )
        }
        scanRecordingFolders(silent = true)
        postBanner("Folder penyimpanan eksternal (SD Card) diatur")
    }

    fun queryEngineCodecCatalog(
        disabledCodecs: Set<String> = settings.value.disabledEngineCodecs
    ): EngineCodecCatalogSnapshot {
        val deviceDecoderNames = runCatching {
            MediaCodecList(MediaCodecList.ALL_CODECS).codecInfos
                .filter { !it.isEncoder }
                .map { it.name }
                .toSet()
        }.getOrDefault(emptySet())
        return EngineMediaCodecCatalog.buildSnapshot(deviceDecoderNames, disabledCodecs)
    }

    fun queryDeviceCodecs(): List<String> {
        return runCatching {
            MediaCodecList(MediaCodecList.ALL_CODECS).codecInfos
                .filter { !it.isEncoder }
                .map { info ->
                    val prefix = if (info.name.contains("OMX", true)) "[OMX]" else "[HW/SW]"
                    "$prefix ${info.name}"
                }
                .distinct()
        }.getOrDefault(emptyList())
    }

    fun postBilledMessage(message: String) {
        val clean = message.trim()
        if (clean.isBlank()) return
        billedNoticeSeq += 1L
        _billedMessageNotice.value = BilledMessageNotice(id = billedNoticeSeq, message = clean)
    }

    fun clearBilledMessage(noticeId: Long? = null) {
        val cur = _billedMessageNotice.value ?: return
        if (noticeId == null || cur.id == noticeId) {
            _billedMessageNotice.value = null
        }
    }

    fun postBanner(msg: String) {
        _statusBanner.value = msg
    }

    fun clearBanner() {
        _statusBanner.value = null
    }

    fun stopAllPlayback() {
        recorder.stopRecording()
        mainPlayer.stopAndRelease()
        multiPlayers.forEach { it.stopAndRelease() }
        _epgPreviewChannel.value = null
        if (_currentDestination.value == AppDestination.FULLSCREEN_PLAYER ||
            _currentDestination.value == AppDestination.MULTI_SCREEN
        ) {
            _currentDestination.value = AppDestination.HOME
        }
    }

    override fun onCleared() {
        super.onCleared()
        autoRefreshJob?.cancel()
        recorder.stopRecording()
        mainPlayer.stopAndRelease()
        multiPlayers.forEach { it.stopAndRelease() }
    }
}

private fun extractNumericChannelParts(channel: Channel): List<Int> {
    val cleaned = channel.channelNumberRaw
        .trim()
        .removePrefix("CH")
        .removePrefix("ch")
        .trim()
    if (cleaned.isEmpty()) return listOf(channel.channelNumber)
    val parts = Regex("""\d+""")
        .findAll(cleaned)
        .mapNotNull { it.value.toIntOrNull() }
        .toList()
    return if (parts.isEmpty()) listOf(channel.channelNumber) else parts
}

private fun compareByChannelNumberOrder(a: Channel, b: Channel): Int {
    val numCmp = a.channelNumber.compareTo(b.channelNumber)
    if (numCmp != 0) return numCmp

    val partsA = extractNumericChannelParts(a)
    val partsB = extractNumericChannelParts(b)
    val minSize = minOf(partsA.size, partsB.size)
    for (i in 0 until minSize) {
        val partCmp = partsA[i].compareTo(partsB[i])
        if (partCmp != 0) return partCmp
    }
    val lenCmp = partsA.size.compareTo(partsB.size)
    if (lenCmp != 0) return lenCmp

    val rawCmp = a.channelNumberRaw.compareTo(b.channelNumberRaw, ignoreCase = true)
    if (rawCmp != 0) return rawCmp
    return 0
}

/**
 * Keeps channels strictly grouped by playlist order (Playlist 1 first, then Playlist 2, etc.)
 * without mixing playlists, preserves explicit M3U `ch-number` tags, and sorts channels
 * strictly by channel number order without mixing different `ch-number` entries.
 */
fun sortAndNumberChannelsByPlaylist(
    channels: List<Channel>,
    providers: List<Provider>,
    sortMode: ChannelSortMode
): List<Channel> {
    if (channels.isEmpty()) return emptyList()
    val grouped = channels.groupBy { it.providerId }
    val enabledOrderedIds = providers
        .filter { it.isEnabled }
        .sortedBy { it.id }
        .map { it.id }
    val remainingIds = grouped.keys.filterNot { it in enabledOrderedIds }.sorted()
    val playlistOrder = (enabledOrderedIds + remainingIds).filter { grouped.containsKey(it) }

    val channelNumberComparator = Comparator<Channel> { a, b ->
        compareByChannelNumberOrder(a, b)
    }

    val result = ArrayList<Channel>(channels.size)
    var nextStart = 1
    for (pid in playlistOrder) {
        val rawList = grouped[pid].orEmpty()
        val sortedWithinPlaylist = when (sortMode) {
            ChannelSortMode.CHANNEL_NUMBER -> rawList.sortedWith(channelNumberComparator)
            ChannelSortMode.NAME_ASC -> rawList.sortedBy { it.name.lowercase() }
            ChannelSortMode.GROUP -> rawList.sortedWith(
                compareBy<Channel> { it.groupTitle.lowercase() }
                    .thenComparator { a, b -> compareByChannelNumberOrder(a, b) }
                    .thenBy { it.name.lowercase() }
            )
        }

        val usedInPlaylist = sortedWithinPlaylist
            .filter { it.hasExplicitChNumber }
            .map { it.channelNumber }
            .toHashSet()

        val autoChannels = sortedWithinPlaylist.filter { !it.hasExplicitChNumber }
        val minAutoCh = autoChannels.minOfOrNull { it.channelNumber } ?: 1
        val autoOffset = if (minAutoCh < nextStart) nextStart - minAutoCh else 0
        var autoSeqIdx = 0
        var maxAssignedInPlaylist = nextStart - 1

        val numberedPlaylist = ArrayList<Channel>(sortedWithinPlaylist.size)
        sortedWithinPlaylist.forEach { ch ->
            val assigned: Int
            val assignedRaw: String
            if (ch.hasExplicitChNumber) {
                assigned = ch.channelNumber
                assignedRaw = ch.channelNumberRaw.ifBlank { ch.channelNumber.toString() }
            } else {
                var candidate = if (sortMode == ChannelSortMode.CHANNEL_NUMBER) {
                    maxOf(nextStart, ch.channelNumber + autoOffset)
                } else {
                    nextStart + autoSeqIdx
                }
                while (!usedInPlaylist.add(candidate)) {
                    candidate++
                }
                assigned = candidate
                assignedRaw = if (
                    sortMode == ChannelSortMode.CHANNEL_NUMBER &&
                    assigned == ch.channelNumber &&
                    autoOffset == 0 &&
                    ch.channelNumberRaw.isNotBlank()
                ) {
                    ch.channelNumberRaw
                } else {
                    assigned.toString()
                }
                autoSeqIdx++
            }

            if (assigned > maxAssignedInPlaylist) {
                maxAssignedInPlaylist = assigned
            }

            val effectiveIsRadio = ch.isRadio
            numberedPlaylist.add(
                if (assigned == ch.channelNumber &&
                    assignedRaw == ch.channelNumberRaw &&
                    effectiveIsRadio == ch.isRadio
                ) {
                    ch
                } else {
                    ch.copy(
                        channelNumber = assigned,
                        channelNumberRaw = assignedRaw,
                        isRadio = effectiveIsRadio
                    )
                }
            )
        }

        val finalPlaylist = if (sortMode == ChannelSortMode.CHANNEL_NUMBER) {
            numberedPlaylist.sortedWith(channelNumberComparator)
        } else {
            numberedPlaylist
        }
        result.addAll(finalPlaylist)
        nextStart = maxOf(nextStart, maxAssignedInPlaylist + 1)
    }
    return result
}
