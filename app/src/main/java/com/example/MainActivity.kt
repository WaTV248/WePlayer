package com.example

import android.app.Activity
import android.app.PictureInPictureParams
import android.app.UiModeManager
import android.content.Context
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import android.util.Rational
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalTextToolbar
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.data.model.AppOrientationMode
import com.example.data.model.Channel
import com.example.data.model.RemoteAction
import com.example.data.model.VisualStylePreset
import com.example.ui.AppDestination
import com.example.ui.MainViewModel
import com.example.ui.components.AppTopBar
import com.example.ui.components.ChannelLogoBox
import com.example.ui.components.MarbleAppBackdrop
import com.example.ui.components.WithSafeTextToolbar
import com.example.ui.screens.EpgScheduleScreen
import com.example.ui.screens.FullscreenPlayerScreen
import com.example.ui.screens.HomeScreen
import com.example.ui.screens.LiveChannelsScreen
import com.example.ui.screens.MediaLibraryScreen
import com.example.ui.screens.MultiScreenScreen
import com.example.ui.screens.SettingsDrawerOverlay
import com.example.ui.screens.SettingsSection
import com.example.ui.theme.AmberBright
import com.example.ui.theme.AmberFocus
import com.example.ui.theme.CrimsonLive
import com.example.ui.theme.LayarTvTheme
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary

class MainActivity : ComponentActivity() {

    private val mainViewModel: MainViewModel by viewModels()
    private val isInPipState = mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val uiModeManager = getSystemService(Context.UI_MODE_SERVICE) as? UiModeManager
        if (uiModeManager?.currentModeType == Configuration.UI_MODE_TYPE_TELEVISION) {
            requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        }
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        )
        WindowCompat.setDecorFitsSystemWindows(window, false)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            window.attributes = window.attributes.apply {
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
        hideSystemStatusBar()

        setContent {
            WithSafeTextToolbar {
                LayarTvAppRoot(
                    viewModel = mainViewModel,
                    isInPipMode = isInPipState.value,
                    onRequestPip = { enterPipSafely() }
                )
            }
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            hideSystemStatusBar()
        }
    }

    override fun onResume() {
        super.onResume()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            isInPipState.value = isInPictureInPictureMode
        }
    }

    override fun onStop() {
        super.onStop()
        val inPip = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            isInPictureInPictureMode
        } else {
            isInPipState.value
        }
        if (!inPip && !isChangingConfigurations) {
            mainViewModel.stopAllPlayback()
        }
    }

    override fun onPictureInPictureModeChanged(
        isInPictureInPictureMode: Boolean,
        newConfig: Configuration
    ) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        isInPipState.value = isInPictureInPictureMode
        if (!isInPictureInPictureMode) {
            hideSystemStatusBar()
        }
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        val dest = mainViewModel.currentDestination.value
        val ch = mainViewModel.selectedChannel.value
        if (dest == AppDestination.FULLSCREEN_PLAYER && ch?.isRadio != true) {
            enterPipSafely()
        }
    }

    private fun hideSystemStatusBar() {
        WindowInsetsControllerCompat(window, window.decorView).apply {
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(WindowInsetsCompat.Type.statusBars())
        }
    }

    private fun enterPipSafely() {
        val result = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val params = PictureInPictureParams.Builder()
                    .setAspectRatio(Rational(16, 9))
                    .build()
                enterPictureInPictureMode(params)
            } else {
                @Suppress("DEPRECATION")
                enterPictureInPictureMode()
                true
            }
        }
        if (result.isFailure || result.getOrDefault(false) == false) {
            mainViewModel.postBanner("Mode Picture-in-Picture tidak tersedia pada perangkat ini")
        }
    }
}

@Composable
fun LayarTvAppRoot(
    viewModel: MainViewModel = viewModel(),
    isInPipMode: Boolean = false,
    onRequestPip: () -> Unit = {}
) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val providers by viewModel.providers.collectAsStateWithLifecycle()
    val providerNameMap by viewModel.providerNameMap.collectAsStateWithLifecycle()
    val channels by viewModel.allChannels.collectAsStateWithLifecycle()
    val epgPrograms by viewModel.epgPrograms.collectAsStateWithLifecycle()
    val recordings by viewModel.recordings.collectAsStateWithLifecycle()
    val currentDest by viewModel.currentDestination.collectAsStateWithLifecycle()
    val selectedChannel by viewModel.selectedChannel.collectAsStateWithLifecycle()
    val showChannelScheduleOverlay by viewModel.showChannelScheduleOverlay.collectAsStateWithLifecycle()
    val selectedCategory by viewModel.selectedCategory.collectAsStateWithLifecycle()
    val showSettings by viewModel.showSettingsDrawer.collectAsStateWithLifecycle()
    val showSearch by viewModel.showSearchDialog.collectAsStateWithLifecycle()
    val searchQuery by viewModel.searchQuery.collectAsStateWithLifecycle()
    val aspectRatio by viewModel.activeAspectRatio.collectAsStateWithLifecycle()
    val activeDecoder by viewModel.activeDecoder.collectAsStateWithLifecycle()
    val recordingState by viewModel.recorder.state.collectAsStateWithLifecycle()
    val multiLayout by viewModel.multiLayout.collectAsStateWithLifecycle()
    val multiSlots by viewModel.multiSlots.collectAsStateWithLifecycle()
    val pendingPinChannel by viewModel.pendingPinChannel.collectAsStateWithLifecycle()
    val billedMessageNotice by viewModel.billedMessageNotice.collectAsStateWithLifecycle()
    val statusBanner by viewModel.statusBanner.collectAsStateWithLifecycle()
    val isImporting by viewModel.isImporting.collectAsStateWithLifecycle()
    val blindSearchState by viewModel.blindSearchState.collectAsStateWithLifecycle()
    val playingRecording by viewModel.playingRecording.collectAsStateWithLifecycle()

    var initialSettingsSection by remember { mutableStateOf(SettingsSection.ROOT) }
    val snackbarHostState = remember { SnackbarHostState() }
    val textToolbar = LocalTextToolbar.current
    val context = LocalContext.current
    val activity = context as? Activity
    val isTvDevice = remember(context) {
        val uiModeManager = context.getSystemService(Context.UI_MODE_SERVICE) as? UiModeManager
        uiModeManager?.currentModeType == Configuration.UI_MODE_TYPE_TELEVISION
    }

    LaunchedEffect(isInPipMode, currentDest, showSettings, showSearch) {
        if (isInPipMode || (!showSettings && !showSearch)) {
            textToolbar.hide()
        }
    }

    val isStreamingActive = currentDest == AppDestination.FULLSCREEN_PLAYER ||
        currentDest == AppDestination.MULTI_SCREEN ||
        currentDest == AppDestination.EPG

    DisposableEffect(activity, isStreamingActive) {
        if (activity != null && isStreamingActive) {
            activity.window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            activity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        onDispose {
            activity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    LaunchedEffect(isTvDevice, settings.orientationMode, currentDest, selectedChannel?.isRadio) {
        val targetOrientation = when {
            isTvDevice -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            currentDest == AppDestination.MULTI_SCREEN -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            currentDest == AppDestination.FULLSCREEN_PLAYER && selectedChannel?.isRadio != true ->
                ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            settings.orientationMode == AppOrientationMode.LANDSCAPE ->
                ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            settings.orientationMode == AppOrientationMode.PORTRAIT ->
                ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
            else -> ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
        if (activity != null && activity.requestedOrientation != targetOrientation) {
            activity.requestedOrientation = targetOrientation
        }
    }

    LaunchedEffect(statusBanner) {
        val msg = statusBanner ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
        viewModel.clearBanner()
    }

    val useAmber = settings.visualStyle != VisualStylePreset.MARBLE_STEEL
    val tvChannels = remember(channels) { channels.filter { !it.isRadio } }
    val radioChannels = remember(channels) { channels.filter { it.isRadio } }
    val deviceCodecs = remember { viewModel.queryDeviceCodecs() }
    val codecCatalog = remember(settings.disabledEngineCodecs) {
        viewModel.queryEngineCodecCatalog(settings.disabledEngineCodecs)
    }

    BackHandler(
        enabled = !isInPipMode && (showSettings || showSearch || currentDest != AppDestination.HOME)
    ) {
        viewModel.navigateBack()
    }

    LayarTvTheme(useAmberAccent = useAmber) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .onKeyEvent { keyEvent ->
                    if (keyEvent.type == KeyEventType.KeyDown && !showSettings && !showSearch && !isInPipMode) {
                        val code = keyEvent.nativeKeyEvent.keyCode
                        val matched = settings.remoteMappings.values.firstOrNull {
                            it.keyCode == code && it.action != RemoteAction.NONE
                        }
                        if (matched != null) {
                            when (matched.action) {
                                RemoteAction.CH_NEXT -> {
                                    viewModel.chStep(1)
                                    true
                                }
                                RemoteAction.CH_PREV -> {
                                    viewModel.chStep(-1)
                                    true
                                }
                                RemoteAction.PLAY_PAUSE -> {
                                    viewModel.mainPlayer.togglePlayPause()
                                    true
                                }
                                RemoteAction.TOGGLE_RECORD -> {
                                    viewModel.toggleRecordCurrent()
                                    true
                                }
                                RemoteAction.ENTER_PIP -> {
                                    if (currentDest == AppDestination.FULLSCREEN_PLAYER) {
                                        onRequestPip()
                                    } else if (selectedChannel != null) {
                                        viewModel.requestChannelPlayback(selectedChannel!!, goFullscreen = true)
                                        onRequestPip()
                                    }
                                    true
                                }
                                RemoteAction.OPEN_MULTISCREEN -> {
                                    viewModel.navigateTo(AppDestination.MULTI_SCREEN)
                                    true
                                }
                                RemoteAction.OPEN_EPG -> {
                                    if (currentDest == AppDestination.FULLSCREEN_PLAYER) {
                                        viewModel.openChannelScheduleFromPlayer()
                                    } else {
                                        viewModel.navigateTo(AppDestination.EPG)
                                    }
                                    true
                                }
                                RemoteAction.SWITCH_AUDIO_LR -> {
                                    viewModel.cycleAudioChannelMode()
                                    true
                                }
                                RemoteAction.OPEN_MENU -> {
                                    initialSettingsSection = SettingsSection.ROOT
                                    viewModel.setSettingsDrawerOpen(true)
                                    true
                                }
                                RemoteAction.OPEN_TELETEXT -> {
                                    viewModel.mainPlayer.setTeletextOpen(true)
                                    true
                                }
                                RemoteAction.TOGGLE_OSD, RemoteAction.NONE -> false
                            }
                        } else false
                    } else false
                }
        ) {
            val isCompact = maxWidth < 600.dp

            MarbleAppBackdrop(preset = settings.visualStyle) {
                Box(modifier = Modifier.fillMaxSize()) {
                    when (currentDest) {
                        AppDestination.FULLSCREEN_PLAYER -> {
                            val currentProg = selectedChannel?.let { viewModel.currentProgramFor(it) }
                            val upcomingList = selectedChannel?.let { viewModel.upcomingProgramsFor(it) } ?: emptyList()
                            val nextProg = selectedChannel?.let {
                                val now = System.currentTimeMillis()
                                upcomingList.firstOrNull {
                                    it.id != currentProg?.id && it.startTimeMs >= (currentProg?.endTimeMs ?: now)
                                }
                            }
                            val channelSchedulePrograms = selectedChannel?.let { viewModel.programsForChannel(it) } ?: emptyList()
                            val fullscreenChannelList = if (selectedChannel != null) {
                                if (selectedChannel!!.isRadio) radioChannels else tvChannels
                            } else {
                                tvChannels
                            }
                            val externalPlayers = remember(currentDest) { viewModel.queryInstalledExternalPlayers() }
                            FullscreenPlayerScreen(
                                channel = selectedChannel,
                                playingRecording = playingRecording,
                                allChannels = fullscreenChannelList,
                                playerInstance = viewModel.mainPlayer,
                                settings = settings,
                                aspectRatioMode = aspectRatio,
                                activeDecoder = activeDecoder,
                                recordingState = recordingState,
                                currentProgram = currentProg,
                                nextProgram = nextProg,
                                upcomingPrograms = upcomingList,
                                channelPrograms = channelSchedulePrograms,
                                externalPlayers = externalPlayers,
                                showChannelSchedule = showChannelScheduleOverlay,
                                isInPipMode = isInPipMode,
                                onEnterPip = onRequestPip,
                                onBack = { viewModel.navigateBack() },
                                onSelectChannel = { ch -> viewModel.requestChannelPlayback(ch, goFullscreen = true) },
                                onSelectAspectRatio = viewModel::setAspectRatio,
                                onSwitchDecoder = viewModel::switchDecoder,
                                onSelectAccelerationMode = viewModel::setDecoderAccelerationMode,
                                onToggleUseDeviceHardware = viewModel::setUseDeviceBuiltInHardware,
                                onSelectHardwareQualityMode = viewModel::setHardwareCodecQualityMode,
                                onToggleAmlogicCodec = viewModel::setAmlogicCodecEnabled,
                                onSelectStreamBufferSize = viewModel::setStreamBufferSizeMode,
                                onSelectDeinterlaceMode = viewModel::setDeinterlaceMode,
                                onToggleDebugOverlay = viewModel::setShowDebugOverlay,
                                onSelectAudioChannelMode = viewModel::setAudioChannelMode,
                                onToggleRecord = viewModel::toggleRecordCurrent,
                                onOpenExternalPlayer = { pkg, label -> viewModel.openExternalPlayer(pkg, label) },
                                onOpenChannelSchedule = { viewModel.openChannelScheduleFromPlayer() },
                                onCloseChannelSchedule = { viewModel.closeChannelScheduleFromPlayer() },
                                onOpenSettings = {
                                    initialSettingsSection = SettingsSection.ROOT
                                    viewModel.setSettingsDrawerOpen(true)
                                }
                            )
                        }

                        AppDestination.MULTI_SCREEN -> {
                            // Full-screen Multi-Screen mosaic without top header bar (Spec #6)
                            MultiScreenScreen(
                                layout = multiLayout,
                                slots = multiSlots,
                                players = viewModel.multiPlayers,
                                allChannels = channels,
                                settings = settings,
                                onBack = { viewModel.navigateBack() },
                                onSelectLayout = viewModel::setMultiScreenLayout,
                                onAssignChannel = viewModel::assignMultiSlotChannel,
                                onAddNextChannel = viewModel::addChannelToNextEmptyMultiSlot,
                                onToggleMute = viewModel::toggleMultiSlotMute,
                                onSetAudioMode = viewModel::setMultiSlotAudioMode,
                                onClearSlot = viewModel::clearMultiSlot,
                                onExpandFullscreen = { ch ->
                                    viewModel.requestChannelPlayback(ch, true)
                                }
                            )
                        }

                        else -> {
                            Column(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal))
                            ) {
                                AppTopBar(
                                    currentDestination = currentDest,
                                    recordingState = recordingState,
                                    useAmberAccent = useAmber,
                                    isCompact = isCompact,
                                    showOrientationToggle = !isTvDevice,
                                    isLandscapeLocked = settings.orientationMode == AppOrientationMode.LANDSCAPE,
                                    onToggleLandscape = {
                                        val nextMode = if (settings.orientationMode == AppOrientationMode.LANDSCAPE) {
                                            AppOrientationMode.AUTO
                                        } else {
                                            AppOrientationMode.LANDSCAPE
                                        }
                                        viewModel.updateSettings { it.copy(orientationMode = nextMode) }
                                    },
                                    onNavigate = { dest -> viewModel.navigateTo(dest) },
                                    onOpenSearch = { viewModel.setSearchDialogOpen(true) },
                                    onOpenSettings = {
                                        initialSettingsSection = SettingsSection.ROOT
                                        viewModel.setSettingsDrawerOpen(true)
                                    },
                                    onStopRecording = { viewModel.toggleRecordCurrent() }
                                )

                                Box(modifier = Modifier.weight(1f)) {
                                    when (currentDest) {
                                        AppDestination.HOME -> {
                                            HomeScreen(
                                                tvCount = tvChannels.size,
                                                radioCount = radioChannels.size,
                                                epgCount = epgPrograms.size,
                                                recordingCount = recordings.size,
                                                useAmberAccent = useAmber,
                                                onNavigate = { viewModel.navigateTo(it) },
                                                onOpenSearch = { viewModel.setSearchDialogOpen(true) },
                                                onOpenSettings = {
                                                    initialSettingsSection = SettingsSection.ROOT
                                                    viewModel.setSettingsDrawerOpen(true)
                                                }
                                            )
                                        }

                                        AppDestination.LIVE_TV -> {
                                            LiveChannelsScreen(
                                                isRadioScreen = false,
                                                channels = channels,
                                                providerNames = providerNameMap,
                                                selectedChannel = selectedChannel,
                                                selectedCategory = selectedCategory,
                                                settings = settings,
                                                currentProgramLookup = { ch -> viewModel.currentProgramFor(ch) },
                                                upcomingLookup = { ch -> viewModel.upcomingProgramsFor(ch) },
                                                isChannelLocked = { ch -> viewModel.isChannelLocked(ch) },
                                                onSelectCategory = viewModel::selectCategory,
                                                onChannelClick = { ch ->
                                                    viewModel.requestChannelPlayback(ch, goFullscreen = true)
                                                },
                                                onOpenSchedule = { ch ->
                                                    viewModel.openChannelSchedule(ch)
                                                },
                                                onToggleFavorite = viewModel::toggleFavorite,
                                                onOpenProviders = {
                                                    initialSettingsSection = SettingsSection.PEMBERI
                                                    viewModel.setSettingsDrawerOpen(true)
                                                }
                                            )
                                        }

                                        AppDestination.RADIO -> {
                                            LiveChannelsScreen(
                                                isRadioScreen = true,
                                                channels = channels,
                                                providerNames = providerNameMap,
                                                selectedChannel = selectedChannel,
                                                selectedCategory = selectedCategory,
                                                settings = settings,
                                                currentProgramLookup = { ch -> viewModel.currentProgramFor(ch) },
                                                upcomingLookup = { ch -> viewModel.upcomingProgramsFor(ch) },
                                                isChannelLocked = { ch -> viewModel.isChannelLocked(ch) },
                                                onSelectCategory = viewModel::selectCategory,
                                                onChannelClick = { ch ->
                                                    viewModel.requestChannelPlayback(ch, goFullscreen = true)
                                                },
                                                onOpenSchedule = { ch ->
                                                    viewModel.openChannelSchedule(ch)
                                                },
                                                onToggleFavorite = viewModel::toggleFavorite,
                                                onOpenProviders = {
                                                    initialSettingsSection = SettingsSection.PEMBERI
                                                    viewModel.setSettingsDrawerOpen(true)
                                                }
                                            )
                                        }

                                        AppDestination.EPG -> {
                                            EpgScheduleScreen(
                                                channels = channels,
                                                programs = epgPrograms,
                                                settings = settings,
                                                matchesChannel = viewModel::matchesEpgChannel,
                                                onTuneChannel = { ch ->
                                                    viewModel.requestChannelPlayback(ch, true)
                                                }
                                            )
                                        }

                                        AppDestination.MEDIA -> {
                                            MediaLibraryScreen(
                                                recordings = recordings,
                                                settings = settings,
                                                onScanFolders = { viewModel.scanRecordingFolders(silent = false) },
                                                onOpenStorageSettings = {
                                                    initialSettingsSection = SettingsSection.PERPUSTAKAAN_MEDIA
                                                    viewModel.setSettingsDrawerOpen(true)
                                                },
                                                onPlayRecording = viewModel::playRecording,
                                                onDeleteRecording = viewModel::deleteRecording
                                            )
                                        }

                                        AppDestination.FULLSCREEN_PLAYER,
                                        AppDestination.MULTI_SCREEN -> {}
                                    }
                                }
                            }
                        }
                    }

                    // Global Settings Drawer Overlay
                    if (showSettings && !isInPipMode) {
                        SettingsDrawerOverlay(
                            initialSection = initialSettingsSection,
                            settings = settings,
                            providers = providers,
                            tvCount = tvChannels.size,
                            radioCount = radioChannels.size,
                            epgCount = epgPrograms.size,
                            recordingCount = recordings.size,
                            isImporting = isImporting,
                            blindSearchState = blindSearchState,
                            deviceCodecs = deviceCodecs,
                            codecCatalog = codecCatalog,
                            onClose = { viewModel.setSettingsDrawerOpen(false) },
                            onUpdateSettings = viewModel::updateSettings,
                            onAddM3uUrl = viewModel::addM3uUrl,
                            onImportLocalM3u = viewModel::importLocalM3u,
                            onRefreshProvider = viewModel::refreshProvider,
                            onRefreshAllProviders = viewModel::refreshAllProviders,
                            onToggleProvider = viewModel::toggleProvider,
                            onDeleteProvider = viewModel::deleteProvider,
                            onRunBlindSearch = viewModel::runBlindSearch,
                            onImportBlindCandidate = viewModel::importBlindCandidate,
                            onImportXmltvUrl = viewModel::importXmltvUrl,
                            onImportXmltvUri = viewModel::importXmltvUri,
                            onClearEpg = viewModel::clearEpgCache,
                            onPickInternalRecordingTree = viewModel::setInternalRecordingFolder,
                            onPickExternalRecordingTree = viewModel::setExternalRecordingFolder,
                            onScanRecordingFolders = { viewModel.scanRecordingFolders(silent = false) },
                            onToggleEngineCodec = viewModel::setEngineCodecEnabled,
                            onEnableAllEngineCodecs = viewModel::enableAllEngineCodecs
                        )
                    }

                    // Global Video / Channel Search Dialog
                    if (showSearch && !isInPipMode) {
                        SearchChannelsDialog(
                            query = searchQuery,
                            channels = channels,
                            showWhiteBox = settings.showWhiteLogoBox,
                            showChNum = settings.showChannelNumbers,
                            onlineLogoFallback = settings.enableOnlineLogoFallback,
                            onQueryChange = viewModel::updateSearchQuery,
                            onSelectChannel = { ch ->
                                viewModel.setSearchDialogOpen(false)
                                viewModel.requestChannelPlayback(ch, true)
                            },
                            onDismiss = { viewModel.setSearchDialogOpen(false) }
                        )
                    }

                    // Parental Lock PIN Gate Dialog
                    if (!isInPipMode) {
                        pendingPinChannel?.let { lockedChannel ->
                            val prog = viewModel.currentProgramFor(lockedChannel)
                            ParentalPinDialog(
                                channel = lockedChannel,
                                ageRating = prog?.ageRating ?: settings.parentalMinAgeRating,
                                onVerifyPin = viewModel::submitParentalPin,
                                onDismiss = viewModel::dismissParentalPrompt
                            )
                        }
                    }

                    if (!isInPipMode) {
                        billedMessageNotice?.let { notice ->
                            com.example.ui.components.BilledMessageRunningBanner(
                                noticeId = notice.id,
                                message = notice.message,
                                useAmberAccent = useAmber,
                                onDismiss = { id -> viewModel.clearBilledMessage(id) },
                                modifier = Modifier.align(Alignment.TopCenter)
                            )
                        }
                        SnackbarHost(
                            hostState = snackbarHostState,
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .padding(bottom = 16.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SearchChannelsDialog(
    query: String,
    channels: List<Channel>,
    showWhiteBox: Boolean,
    showChNum: Boolean,
    onlineLogoFallback: Boolean,
    onQueryChange: (String) -> Unit,
    onSelectChannel: (Channel) -> Unit,
    onDismiss: () -> Unit
) {
    val matches = remember(query, channels) {
        if (query.isBlank()) channels.take(30)
        else channels.filter {
            it.name.contains(query, true) ||
                it.groupTitle.contains(query, true) ||
                it.channelNumberRaw.contains(query, true)
        }.take(40)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Pencarian Video & Saluran") },
        text = {
            WithSafeTextToolbar {
                Column {
                    OutlinedTextField(
                        value = query,
                        onValueChange = onQueryChange,
                        label = { Text("Nama saluran, nomor CH, atau grup") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("global_search_input")
                    )
                Spacer(Modifier.height(10.dp))
                LazyColumn(
                    modifier = Modifier.heightIn(min = 100.dp, max = 185.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    items(matches, key = { it.id }) { ch ->
                        var focused by remember { mutableStateOf(false) }
                        Surface(
                            color = if (focused) AmberFocus.copy(alpha = 0.65f) else Color.Transparent,
                            border = if (focused) BorderStroke(1.5.dp, AmberBright) else null,
                            shape = RoundedCornerShape(6.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .onFocusChanged { focused = it.isFocused }
                                .focusable()
                                .clickable { onSelectChannel(ch) }
                        ) {
                            Row(
                                modifier = Modifier.padding(vertical = 4.dp, horizontal = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                ChannelLogoBox(
                                    channel = ch,
                                    showWhiteBox = showWhiteBox,
                                    showChannelNumber = showChNum,
                                    enableOnlineFallback = onlineLogoFallback,
                                    width = 56.dp,
                                    height = 44.dp
                                )
                                Spacer(Modifier.width(10.dp))
                                Column {
                                    Text(ch.name, style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                                    Text(
                                        if (ch.isRadio) "Radio • ${ch.groupTitle}" else ch.groupTitle,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = TextSecondary
                                    )
                                }
                            }
                        }
                    }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Tutup")
            }
        }
    )
}

@Composable
private fun ParentalPinDialog(
    channel: Channel,
    ageRating: Int,
    onVerifyPin: (String) -> Boolean,
    onDismiss: () -> Unit
) {
    var pin by remember { mutableStateOf("") }
    var wrongPin by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Siaran Terkunci ($ageRating+)") },
        text = {
            WithSafeTextToolbar {
                Column {
                    Text(
                        text = "Program pada ${channel.name} memiliki rating usia $ageRating+. Masukkan PIN untuk membuka siaran.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextSecondary
                    )
                    Spacer(Modifier.height(10.dp))
                    OutlinedTextField(
                        value = pin,
                        onValueChange = {
                            pin = it.filter { c -> c.isDigit() }.take(6)
                            wrongPin = false
                        },
                        label = { Text("PIN Orang Tua") },
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                        singleLine = true,
                        isError = wrongPin,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("parental_unlock_pin_input")
                    )
                    if (wrongPin) {
                        Spacer(Modifier.height(4.dp))
                        Text("PIN salah. Coba lagi.", color = CrimsonLive, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (!onVerifyPin(pin)) wrongPin = true
                },
                modifier = Modifier.testTag("parental_unlock_confirm_btn")
            ) {
                Text("Buka Kunci")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Batal")
            }
        }
    )
}
