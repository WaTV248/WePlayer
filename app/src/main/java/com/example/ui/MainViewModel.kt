package com.example.ui

import android.app.Application
import android.content.Intent
import android.media.MediaCodecList
import android.net.Uri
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
import com.example.data.model.DecoderEngine
import com.example.data.model.EpgProgram
import com.example.data.model.Provider
import com.example.data.model.RecordingItem
import com.example.data.model.RecordingStorageMode
import com.example.data.model.VisualStylePreset
import com.example.data.parser.BlindSearchMode
import com.example.data.repository.IptvRepository
import com.example.player.ManagedPlayerInstance
import com.example.player.StreamRecorder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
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

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val db = AppDatabase.getInstance(application)
    private val settingsStore = SettingsStore(application)
    val repository = IptvRepository(application, db, settingsStore)

    val mainPlayer = ManagedPlayerInstance(application, repository.okHttpClient, viewModelScope)
    val multiPlayers = List(9) {
        ManagedPlayerInstance(application, repository.okHttpClient, viewModelScope)
    }
    val recorder = StreamRecorder(application, repository.okHttpClient, repository, viewModelScope)

    val settings: StateFlow<AppSettings> = repository.settingsFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, AppSettings())

    val providers: StateFlow<List<Provider>> = repository.providersFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val recordings: StateFlow<List<RecordingItem>> = repository.recordingsFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val epgPrograms: StateFlow<List<EpgProgram>> = repository.epgProgramsFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val allChannels: StateFlow<List<Channel>> = combine(
        repository.channelsFlow,
        settings
    ) { list, cfg ->
        when (cfg.channelSortMode) {
            ChannelSortMode.CHANNEL_NUMBER -> list.sortedWith(compareBy({ it.channelNumber }, { it.name }))
            ChannelSortMode.NAME_ASC -> list.sortedBy { it.name.lowercase() }
            ChannelSortMode.GROUP -> list.sortedWith(compareBy({ it.groupTitle }, { it.channelNumber }))
        }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    private val _currentDestination = MutableStateFlow(AppDestination.HOME)
    val currentDestination: StateFlow<AppDestination> = _currentDestination.asStateFlow()

    private val _previousDestination = MutableStateFlow(AppDestination.LIVE_TV)

    private val _selectedChannel = MutableStateFlow<Channel?>(null)
    val selectedChannel: StateFlow<Channel?> = _selectedChannel.asStateFlow()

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

    private val _multiLayout = MutableStateFlow(MultiScreenLayout.QUAD)
    val multiLayout: StateFlow<MultiScreenLayout> = _multiLayout.asStateFlow()

    private val _multiSlots = MutableStateFlow(List(9) { MultiScreenSlotState(slotIndex = it, isMuted = it != 0) })
    val multiSlots: StateFlow<List<MultiScreenSlotState>> = _multiSlots.asStateFlow()

    private val _unlockedChannelsSession = MutableStateFlow<Set<String>>(emptySet())
    private val _pendingPinChannel = MutableStateFlow<Channel?>(null)
    val pendingPinChannel: StateFlow<Channel?> = _pendingPinChannel.asStateFlow()

    private val _statusBanner = MutableStateFlow<String?>(null)
    val statusBanner: StateFlow<String?> = _statusBanner.asStateFlow()

    private val _isImporting = MutableStateFlow(false)
    val isImporting: StateFlow<Boolean> = _isImporting.asStateFlow()

    private val _blindSearchState = MutableStateFlow(BlindSearchUiState())
    val blindSearchState: StateFlow<BlindSearchUiState> = _blindSearchState.asStateFlow()

    private val _playingRecording = MutableStateFlow<RecordingItem?>(null)
    val playingRecording: StateFlow<RecordingItem?> = _playingRecording.asStateFlow()

    init {
        viewModelScope.launch {
            settings.collect { cfg ->
                _activeAspectRatio.value = cfg.defaultAspectRatio
                _activeDecoder.value = cfg.defaultDecoder
                mainPlayer.setAudioChannelMode(cfg.defaultAudioChannelMode)
            }
        }
    }

    fun navigateTo(dest: AppDestination) {
        if (_currentDestination.value != AppDestination.FULLSCREEN_PLAYER &&
            dest == AppDestination.FULLSCREEN_PLAYER
        ) {
            _previousDestination.value = _currentDestination.value
        }
        _currentDestination.value = dest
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
        return when (_currentDestination.value) {
            AppDestination.FULLSCREEN_PLAYER -> {
                _playingRecording.value = null
                _currentDestination.value = _previousDestination.value
                true
            }
            AppDestination.HOME -> false
            else -> {
                _currentDestination.value = AppDestination.HOME
                true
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

    private fun matchesEpgChannel(channel: Channel, prog: EpgProgram): Boolean {
        if (channel.tvgId.isNotBlank() && prog.channelTvgId.equals(channel.tvgId, ignoreCase = true)) {
            return true
        }
        if (prog.channelNameHint.isNotBlank() && prog.channelNameHint.equals(channel.name, ignoreCase = true)) {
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

        if (!sameChannel || mainPlayer.exoPlayer.value == null && !mainPlayer.usingLegacyMediaPlayer.value) {
            mainPlayer.playChannel(
                channel = channel,
                decoder = decoderToUse,
                audioMode = settings.value.defaultAudioChannelMode,
                preferAudioDescription = settings.value.preferAudioDescription
            )
        }
        if (goFullscreen) {
            navigateTo(AppDestination.FULLSCREEN_PLAYER)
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
    }

    fun setAudioChannelMode(mode: AudioChannelMode) {
        mainPlayer.setAudioChannelMode(mode)
    }

    fun openExternalPlayer() {
        val ch = _selectedChannel.value ?: return
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(Uri.parse(ch.streamUrl), if (ch.isRadio) "audio/*" else "video/*")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching {
            getApplication<Application>().startActivity(intent)
        }.onFailure {
            postBanner("Tidak ada pemutar eksternal yang mendukung stream ini")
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

    fun playRecording(item: RecordingItem) {
        _playingRecording.value = item
        _selectedChannel.value = null
        mainPlayer.playLocalRecording(
            uriOrPath = item.filePathOrUri,
            title = item.channelName,
            isExternalSaf = item.isExternalSaf,
            decoder = _activeDecoder.value
        )
        navigateTo(AppDestination.FULLSCREEN_PLAYER)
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
            postBanner("Masukkan URL M3U terlebih dahulu")
            return
        }
        viewModelScope.launch {
            _isImporting.value = true
            val res = repository.addAndImportM3uProvider(name, m3uUrl, xmltvUrl)
            _isImporting.value = false
            res.onSuccess { (chCount, epgCount) ->
                val epgNote = if (epgCount > 0) " & $epgCount jadwal EPG" else ""
                postBanner("Berhasil memuat $chCount saluran$epgNote")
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
            res.onSuccess { (chCount, epgCount) ->
                val epgNote = if (epgCount > 0) " & $epgCount jadwal EPG" else ""
                postBanner("Berhasil mengimpor $chCount saluran$epgNote")
            }.onFailure {
                postBanner("Gagal membaca berkas M3U: ${it.message}")
            }
        }
    }

    fun refreshProvider(provider: Provider) {
        viewModelScope.launch {
            _isImporting.value = true
            runCatching { repository.refreshProvider(provider.id) }
                .onSuccess { (chCount, epgCount) ->
                    postBanner("Diperbarui: $chCount saluran, $epgCount EPG")
                }.onFailure {
                    postBanner("Gagal memperbarui: ${it.message}")
                }
            _isImporting.value = false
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
        postBanner("Folder penyimpanan eksternal diatur")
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
                .take(18)
        }.getOrDefault(emptyList())
    }

    fun postBanner(msg: String) {
        _statusBanner.value = msg
    }

    fun clearBanner() {
        _statusBanner.value = null
    }

    override fun onCleared() {
        super.onCleared()
        recorder.stopRecording()
        mainPlayer.stopAndRelease()
        multiPlayers.forEach { it.stopAndRelease() }
    }
}
