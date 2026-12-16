package com.example

import android.app.Activity
import android.app.UiModeManager
import android.content.Context
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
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
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.data.model.AppOrientationMode
import com.example.data.model.Channel
import com.example.data.model.VisualStylePreset
import com.example.ui.AppDestination
import com.example.ui.MainViewModel
import com.example.ui.components.AppTopBar
import com.example.ui.components.ChannelLogoBox
import com.example.ui.components.MarbleAppBackdrop
import com.example.ui.screens.EpgScheduleScreen
import com.example.ui.screens.FullscreenPlayerScreen
import com.example.ui.screens.HomeScreen
import com.example.ui.screens.LiveChannelsScreen
import com.example.ui.screens.MediaLibraryScreen
import com.example.ui.screens.MultiScreenScreen
import com.example.ui.screens.SettingsDrawerOverlay
import com.example.ui.screens.SettingsSection
import com.example.ui.theme.CrimsonLive
import com.example.ui.theme.LayarTvTheme
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary

class MainActivity : ComponentActivity() {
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
        setContent {
            LayarTvAppRoot()
        }
    }
}

@Composable
fun LayarTvAppRoot(
    viewModel: MainViewModel = viewModel()
) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val providers by viewModel.providers.collectAsStateWithLifecycle()
    val channels by viewModel.allChannels.collectAsStateWithLifecycle()
    val epgPrograms by viewModel.epgPrograms.collectAsStateWithLifecycle()
    val recordings by viewModel.recordings.collectAsStateWithLifecycle()
    val currentDest by viewModel.currentDestination.collectAsStateWithLifecycle()
    val selectedChannel by viewModel.selectedChannel.collectAsStateWithLifecycle()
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
    val statusBanner by viewModel.statusBanner.collectAsStateWithLifecycle()
    val isImporting by viewModel.isImporting.collectAsStateWithLifecycle()
    val blindSearchState by viewModel.blindSearchState.collectAsStateWithLifecycle()
    val playingRecording by viewModel.playingRecording.collectAsStateWithLifecycle()

    var initialSettingsSection by remember { mutableStateOf(SettingsSection.ROOT) }
    val snackbarHostState = remember { SnackbarHostState() }
    val context = LocalContext.current
    val activity = context as? Activity
    val isTvDevice = remember(context) {
        val uiModeManager = context.getSystemService(Context.UI_MODE_SERVICE) as? UiModeManager
        uiModeManager?.currentModeType == Configuration.UI_MODE_TYPE_TELEVISION
    }

    LaunchedEffect(isTvDevice, settings.orientationMode, currentDest, selectedChannel?.isRadio) {
        val targetOrientation = when {
            isTvDevice -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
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

    BackHandler(
        enabled = showSettings || showSearch || currentDest != AppDestination.HOME
    ) {
        viewModel.navigateBack()
    }

    LayarTvTheme(useAmberAccent = useAmber) {
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val isCompact = maxWidth < 600.dp

            MarbleAppBackdrop(preset = settings.visualStyle) {
                Box(modifier = Modifier.fillMaxSize()) {
                    if (currentDest == AppDestination.FULLSCREEN_PLAYER) {
                        val currentProg = selectedChannel?.let { viewModel.currentProgramFor(it) }
                        val upcomingList = selectedChannel?.let { viewModel.upcomingProgramsFor(it) } ?: emptyList()
                        val nextProg = selectedChannel?.let {
                            val now = System.currentTimeMillis()
                            upcomingList.firstOrNull {
                                it.id != currentProg?.id && it.startTimeMs >= (currentProg?.endTimeMs ?: now)
                            }
                        }
                        FullscreenPlayerScreen(
                            channel = selectedChannel,
                            playingRecording = playingRecording,
                            allChannels = channels,
                            playerInstance = viewModel.mainPlayer,
                            settings = settings,
                            aspectRatioMode = aspectRatio,
                            activeDecoder = activeDecoder,
                            recordingState = recordingState,
                            currentProgram = currentProg,
                            nextProgram = nextProg,
                            upcomingPrograms = upcomingList,
                            onBack = { viewModel.navigateBack() },
                            onSelectChannel = { ch -> viewModel.requestChannelPlayback(ch, goFullscreen = true) },
                            onSelectAspectRatio = viewModel::setAspectRatio,
                            onSwitchDecoder = viewModel::switchDecoder,
                            onSelectAudioChannelMode = viewModel::setAudioChannelMode,
                            onToggleRecord = viewModel::toggleRecordCurrent,
                            onOpenExternalPlayer = viewModel::openExternalPlayer,
                            onOpenEpg = { viewModel.navigateTo(AppDestination.EPG) },
                            onOpenSettings = {
                                initialSettingsSection = SettingsSection.ROOT
                                viewModel.setSettingsDrawerOpen(true)
                            }
                        )
                    } else {
                        Column(modifier = Modifier.fillMaxSize()) {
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
                                            selectedChannel = selectedChannel,
                                            selectedCategory = selectedCategory,
                                            settings = settings,
                                            playerInstance = viewModel.mainPlayer,
                                            aspectRatioMode = aspectRatio,
                                            recordingState = recordingState,
                                            currentProgramLookup = { ch -> viewModel.currentProgramFor(ch) },
                                            upcomingLookup = { ch -> viewModel.upcomingProgramsFor(ch) },
                                            isChannelLocked = { ch -> viewModel.isChannelLocked(ch) },
                                            onSelectCategory = viewModel::selectCategory,
                                            onChannelClick = { ch, fullscreen ->
                                                viewModel.requestChannelPlayback(ch, fullscreen)
                                            },
                                            onToggleFavorite = viewModel::toggleFavorite,
                                            onToggleRecord = viewModel::toggleRecordCurrent,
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
                                            selectedChannel = selectedChannel,
                                            selectedCategory = selectedCategory,
                                            settings = settings,
                                            playerInstance = viewModel.mainPlayer,
                                            aspectRatioMode = aspectRatio,
                                            recordingState = recordingState,
                                            currentProgramLookup = { ch -> viewModel.currentProgramFor(ch) },
                                            upcomingLookup = { ch -> viewModel.upcomingProgramsFor(ch) },
                                            isChannelLocked = { ch -> viewModel.isChannelLocked(ch) },
                                            onSelectCategory = viewModel::selectCategory,
                                            onChannelClick = { ch, fullscreen ->
                                                viewModel.requestChannelPlayback(ch, fullscreen)
                                            },
                                            onToggleFavorite = viewModel::toggleFavorite,
                                            onToggleRecord = viewModel::toggleRecordCurrent,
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
                                            onTuneChannel = { ch -> viewModel.requestChannelPlayback(ch, true) }
                                        )
                                    }

                                    AppDestination.MULTI_SCREEN -> {
                                        MultiScreenScreen(
                                            layout = multiLayout,
                                            slots = multiSlots,
                                            players = viewModel.multiPlayers,
                                            allChannels = channels,
                                            settings = settings,
                                            onSelectLayout = viewModel::setMultiScreenLayout,
                                            onAssignChannel = viewModel::assignMultiSlotChannel,
                                            onToggleMute = viewModel::toggleMultiSlotMute,
                                            onSetAudioMode = viewModel::setMultiSlotAudioMode,
                                            onClearSlot = viewModel::clearMultiSlot,
                                            onExpandFullscreen = { ch ->
                                                viewModel.requestChannelPlayback(ch, true)
                                            }
                                        )
                                    }

                                    AppDestination.MEDIA -> {
                                        MediaLibraryScreen(
                                            recordings = recordings,
                                            settings = settings,
                                            onPlayRecording = viewModel::playRecording,
                                            onDeleteRecording = viewModel::deleteRecording
                                        )
                                    }

                                    AppDestination.FULLSCREEN_PLAYER -> {}
                                }
                            }
                        }
                    }

                    // Global Settings Drawer Overlay
                    if (showSettings) {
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
                            onClose = { viewModel.setSettingsDrawerOpen(false) },
                            onUpdateSettings = viewModel::updateSettings,
                            onAddM3uUrl = viewModel::addM3uUrl,
                            onImportLocalM3u = viewModel::importLocalM3u,
                            onRefreshProvider = viewModel::refreshProvider,
                            onToggleProvider = viewModel::toggleProvider,
                            onDeleteProvider = viewModel::deleteProvider,
                            onRunBlindSearch = viewModel::runBlindSearch,
                            onImportBlindCandidate = viewModel::importBlindCandidate,
                            onImportXmltvUrl = viewModel::importXmltvUrl,
                            onImportXmltvUri = viewModel::importXmltvUri,
                            onClearEpg = viewModel::clearEpgCache,
                            onPickExternalRecordingTree = viewModel::setExternalRecordingFolder
                        )
                    }

                    // Global Video / Channel Search Dialog
                    if (showSearch) {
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

                    // Parental Lock PIN Gate Dialog (Spec 11)
                    pendingPinChannel?.let { lockedChannel ->
                        val prog = viewModel.currentProgramFor(lockedChannel)
                        ParentalPinDialog(
                            channel = lockedChannel,
                            ageRating = prog?.ageRating ?: settings.parentalMinAgeRating,
                            onVerifyPin = viewModel::submitParentalPin,
                            onDismiss = viewModel::dismissParentalPrompt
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
                    modifier = Modifier.height(280.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    items(matches, key = { it.id }) { ch ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onSelectChannel(ch) }
                                .padding(vertical = 4.dp),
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
