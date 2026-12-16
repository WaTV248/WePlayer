package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AspectRatio
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.ClosedCaption
import androidx.compose.material.icons.filled.FiberManualRecord
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PictureInPictureAlt
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.VideoSettings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.model.AppSettings
import com.example.data.model.AspectRatioMode
import com.example.data.model.AudioChannelMode
import com.example.data.model.Channel
import com.example.data.model.DecoderEngine
import com.example.data.model.EpgProgram
import com.example.data.model.RecordingItem
import com.example.data.model.RemoteAction
import com.example.data.model.StreamTechInfo
import com.example.player.ActiveRecordingState
import com.example.player.ManagedPlayerInstance
import com.example.ui.components.ChannelLogoBox
import com.example.ui.components.UnifiedPlayerSurface
import com.example.ui.components.formatBytes
import com.example.ui.components.formatDurationShort
import com.example.ui.components.formatRelativeMinutes
import com.example.ui.components.formatTimeRange
import com.example.ui.theme.AmberBright
import com.example.ui.theme.AmberFocus
import com.example.ui.theme.CrimsonLive
import com.example.ui.theme.DividerSubtle
import com.example.ui.theme.EmeraldAction
import com.example.ui.theme.SlateDrawerOverlay
import com.example.ui.theme.SlateSurface
import com.example.ui.theme.SlateSurfaceElevated
import com.example.ui.theme.SteelFocus
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private enum class FullscreenDrawer {
    NONE,
    PARAMETER,
    MEDIA_TRACKS,
    ASPECT_RATIO,
    CODEC_SWITCH,
    CHANNEL_LIST
}

@Composable
fun FullscreenPlayerScreen(
    channel: Channel?,
    playingRecording: RecordingItem?,
    allChannels: List<Channel>,
    playerInstance: ManagedPlayerInstance,
    settings: AppSettings,
    aspectRatioMode: AspectRatioMode,
    activeDecoder: DecoderEngine,
    recordingState: ActiveRecordingState,
    currentProgram: EpgProgram?,
    nextProgram: EpgProgram?,
    upcomingPrograms: List<EpgProgram> = emptyList(),
    channelPrograms: List<EpgProgram> = emptyList(),
    showChannelSchedule: Boolean = false,
    isInPipMode: Boolean = false,
    onEnterPip: () -> Unit = {},
    onBack: () -> Unit,
    onSelectChannel: (Channel) -> Unit,
    onSelectAspectRatio: (AspectRatioMode) -> Unit,
    onSwitchDecoder: (DecoderEngine, Boolean) -> Unit,
    onSelectAudioChannelMode: (AudioChannelMode) -> Unit,
    onToggleRecord: () -> Unit,
    onOpenExternalPlayer: () -> Unit,
    onOpenChannelSchedule: () -> Unit = {},
    onCloseChannelSchedule: () -> Unit = {},
    onOpenSettings: () -> Unit
) {
    val techInfo by playerInstance.techInfo.collectAsStateWithLifecycle()
    val videoTracks by playerInstance.videoTracks.collectAsStateWithLifecycle()
    val audioTracks by playerInstance.audioTracks.collectAsStateWithLifecycle()
    val subtitleTracks by playerInstance.subtitleTracks.collectAsStateWithLifecycle()
    val isPlaying by playerInstance.isPlaying.collectAsStateWithLifecycle()
    val teletextState by playerInstance.teletextState.collectAsStateWithLifecycle()

    var showOsd by remember { mutableStateOf(true) }
    var activeDrawer by remember { mutableStateOf(FullscreenDrawer.NONE) }
    var showTechDetailsDialog by remember { mutableStateOf(false) }
    var showTeletextOverlay by remember { mutableStateOf(false) }
    var applyCodecForAll by remember { mutableStateOf(true) }

    LaunchedEffect(showTeletextOverlay) {
        playerInstance.setTeletextOpen(showTeletextOverlay)
    }

    LaunchedEffect(teletextState.isOpen) {
        if (teletextState.isOpen != showTeletextOverlay) {
            showTeletextOverlay = teletextState.isOpen
        }
    }

    LaunchedEffect(showOsd, activeDrawer, isInPipMode) {
        if (isInPipMode) {
            showOsd = false
            activeDrawer = FullscreenDrawer.NONE
            showTeletextOverlay = false
            showTechDetailsDialog = false
        } else if (showOsd && activeDrawer == FullscreenDrawer.NONE) {
            delay(settings.osdTimeoutSeconds.coerceAtLeast(3) * 1000L)
            showOsd = false
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .onPreviewKeyEvent { event ->
                if (event.type == KeyEventType.KeyDown) {
                    val nativeCode = event.nativeKeyEvent.keyCode
                    val mapped = settings.remoteMappings.values.firstOrNull {
                        it.keyCode == nativeCode && it.action != RemoteAction.NONE
                    }
                    when (mapped?.action) {
                        RemoteAction.TOGGLE_OSD -> {
                            showOsd = !showOsd
                            return@onPreviewKeyEvent true
                        }
                        RemoteAction.OPEN_TELETEXT -> {
                            showTeletextOverlay = !showTeletextOverlay
                            return@onPreviewKeyEvent true
                        }
                        RemoteAction.ENTER_PIP -> {
                            onEnterPip()
                            return@onPreviewKeyEvent true
                        }
                        else -> Unit
                    }
                    when (event.key) {
                        Key.DirectionCenter, Key.Enter, Key.Menu -> {
                            if (activeDrawer == FullscreenDrawer.NONE) {
                                showOsd = !showOsd
                                true
                            } else false
                        }
                        Key.Back, Key.Escape -> {
                            when {
                                showTeletextOverlay -> {
                                    showTeletextOverlay = false
                                    true
                                }
                                showChannelSchedule -> {
                                    onCloseChannelSchedule()
                                    true
                                }
                                activeDrawer != FullscreenDrawer.NONE -> {
                                    activeDrawer = FullscreenDrawer.NONE
                                    true
                                }
                                showOsd -> {
                                    showOsd = false
                                    true
                                }
                                else -> false
                            }
                        }
                        else -> false
                    }
                } else false
            }
            .clickable {
                if (activeDrawer != FullscreenDrawer.NONE) {
                    activeDrawer = FullscreenDrawer.NONE
                } else if (!showChannelSchedule) {
                    showOsd = !showOsd
                }
            }
            .testTag("fullscreen_player_root")
    ) {
        // Video or Radio background canvas filling screen strictly per chosen AspectRatioMode
        UnifiedPlayerSurface(
            playerInstance = playerInstance,
            channel = channel,
            aspectRatioMode = aspectRatioMode,
            showWhiteLogoBox = settings.showWhiteLogoBox,
            enableOnlineLogoFallback = settings.enableOnlineLogoFallback,
            modifier = Modifier.fillMaxSize()
        )

        // Top Back, PiP & Recording Indicator when OSD visible (hidden in PiP or Channel Schedule)
        AnimatedVisibility(
            visible = showOsd && !isInPipMode && !showChannelSchedule,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Surface(
                        color = Color.Black.copy(alpha = 0.55f),
                        shape = RoundedCornerShape(24.dp)
                    ) {
                        IconButton(
                            onClick = onBack,
                            modifier = Modifier.testTag("fullscreen_back_button")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = "Kembali",
                                tint = Color.White
                            )
                        }
                    }
                    Surface(
                        color = Color.Black.copy(alpha = 0.55f),
                        shape = RoundedCornerShape(24.dp)
                    ) {
                        IconButton(
                            onClick = onEnterPip,
                            modifier = Modifier.testTag("fullscreen_pip_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.PictureInPictureAlt,
                                contentDescription = "Picture in Picture",
                                tint = Color.White
                            )
                        }
                    }
                }

                if (recordingState.isRecording) {
                    Surface(
                        color = CrimsonLive.copy(alpha = 0.92f),
                        shape = RoundedCornerShape(18.dp),
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .clickable { onToggleRecord() }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Default.FiberManualRecord, contentDescription = null, tint = Color.White, modifier = Modifier.size(12.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = "MEREKAM ${formatDurationShort(recordingState.elapsedMs)} (${formatBytes(recordingState.bytesWritten)})",
                                style = MaterialTheme.typography.labelMedium,
                                color = Color.White
                            )
                        }
                    }
                }
            }
        }

        // Bottom Translucent OSD Overlay + Action Bar (hidden in PiP or Channel Schedule)
        AnimatedVisibility(
            visible = showOsd && activeDrawer == FullscreenDrawer.NONE && !isInPipMode && !showChannelSchedule,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 10.dp, vertical = 8.dp)
            ) {
                Surface(
                    color = Color(0xCC222B33),
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (channel != null) {
                            ChannelLogoBox(
                                channel = channel,
                                showWhiteBox = settings.showWhiteLogoBox,
                                showChannelNumber = settings.showChannelNumbers,
                                enableOnlineFallback = settings.enableOnlineLogoFallback,
                                width = 76.dp,
                                height = 60.dp
                            )
                            Spacer(Modifier.width(12.dp))
                        }

                        Column(modifier = Modifier.weight(1f)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = channel?.name ?: playingRecording?.channelName ?: "Siaran",
                                    style = MaterialTheme.typography.titleLarge,
                                    color = TextPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false)
                                )
                                if (settings.showTechBadgesInOsd) {
                                    TechBadge(techInfo.resolutionBadge)
                                    if (techInfo.fpsBadge.isNotBlank()) TechBadge("${techInfo.fpsBadge}fps")
                                    if (subtitleTracks.isNotEmpty() || techInfo.hasTeletext) {
                                        TechBadge("CC ${subtitleTracks.size.coerceAtLeast(1)}")
                                    }
                                    TechBadge(techInfo.videoFormatShortBadge, testTag = "osd_video_format_badge")
                                    TechBadge(techInfo.audioFormatShortBadge, testTag = "osd_audio_format_badge")
                                    if (techInfo.audioChannelMode != AudioChannelMode.STEREO) {
                                        TechBadge(techInfo.audioChannelMode.shortLabel, highlight = AmberBright)
                                    }
                                }
                            }

                            Spacer(Modifier.height(4.dp))

                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier.testTag("osd_bitrate_row")
                            ) {
                                TechBadge("Video: ${techInfo.videoBitrateBadge}")
                                TechBadge("Audio: ${techInfo.audioBitrateBadge}")
                            }

                            Spacer(Modifier.height(4.dp))

                            if (currentProgram != null) {
                                val nowMs = System.currentTimeMillis()
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        text = "Sedang Tayang: ${formatTimeRange(currentProgram.startTimeMs, currentProgram.endTimeMs)}",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = AmberBright
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    LinearProgressIndicator(
                                        progress = { currentProgram.progressFraction(nowMs) },
                                        modifier = Modifier
                                            .width(64.dp)
                                            .height(3.dp)
                                            .clip(RoundedCornerShape(2.dp)),
                                        color = AmberBright,
                                        trackColor = Color.White.copy(alpha = 0.2f)
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        text = currentProgram.title,
                                        style = MaterialTheme.typography.bodyLarge,
                                        color = TextPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            } else {
                                Text(
                                    text = "Sedang Tayang: ${playingRecording?.programTitle ?: "Jadwal program tidak tersedia"}",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = TextSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }

                            Spacer(Modifier.height(2.dp))
                            if (nextProgram != null) {
                                Text(
                                    text = "Selanjutnya: ${formatTimeRange(nextProgram.startTimeMs, nextProgram.endTimeMs)}  ${nextProgram.title}  ${formatRelativeMinutes(nextProgram.startTimeMs)}",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = TextSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            } else if (playingRecording == null) {
                                Text(
                                    text = "Selanjutnya: Jadwal program tidak tersedia",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = TextSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }

                        Column(
                            horizontalAlignment = Alignment.End,
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date()),
                                style = MaterialTheme.typography.titleMedium,
                                color = TextPrimary
                            )
                            IconButton(
                                onClick = { playerInstance.togglePlayPause() },
                                modifier = Modifier.size(36.dp)
                            ) {
                                Icon(
                                    imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                                    contentDescription = "Putar / Jeda",
                                    tint = TextPrimary
                                )
                            }
                        }
                    }
                }

                Spacer(Modifier.height(6.dp))

                // Bottom action strip matching `tampilan_menu_di_layar_utama_936e1528.jpg`
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    OsdActionButton(
                        icon = Icons.Default.MoreHoriz,
                        label = "Saluran lain",
                        testTag = "osd_channels_btn",
                        onClick = { activeDrawer = FullscreenDrawer.CHANNEL_LIST },
                        modifier = Modifier.weight(1f)
                    )
                    OsdActionButton(
                        icon = Icons.Default.Tune,
                        label = "Parameter",
                        testTag = "osd_parameter_btn",
                        onClick = { activeDrawer = FullscreenDrawer.PARAMETER },
                        modifier = Modifier.weight(1f)
                    )
                    OsdActionButton(
                        icon = Icons.Default.CalendarMonth,
                        label = "Jadwal Saluran",
                        testTag = "osd_epg_btn",
                        onClick = {
                            showOsd = false
                            onOpenChannelSchedule()
                        },
                        modifier = Modifier.weight(1f)
                    )
                    OsdActionButton(
                        icon = Icons.Default.FiberManualRecord,
                        label = if (recordingState.isRecording) "Stop Rekam" else "Rekam",
                        iconTint = if (recordingState.isRecording) CrimsonLive else TextPrimary,
                        testTag = "osd_record_btn",
                        onClick = onToggleRecord,
                        modifier = Modifier.weight(1f)
                    )
                    OsdActionButton(
                        icon = Icons.Default.Subtitles,
                        label = "Teletext",
                        testTag = "osd_teletext_btn",
                        onClick = { showTeletextOverlay = !showTeletextOverlay },
                        modifier = Modifier.weight(1f)
                    )
                    OsdActionButton(
                        icon = Icons.Default.Settings,
                        label = "Pengaturan",
                        testTag = "osd_settings_btn",
                        onClick = onOpenSettings,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        // Right-side Overlays: Parameter / Trek Media / Aspect Ratio / Codec / Channel List
        AnimatedVisibility(
            visible = activeDrawer != FullscreenDrawer.NONE && !isInPipMode,
            enter = slideInHorizontally { it },
            exit = slideOutHorizontally { it },
            modifier = Modifier.align(Alignment.CenterEnd)
        ) {
            Surface(
                color = SlateDrawerOverlay,
                modifier = Modifier
                    .widthIn(min = 290.dp, max = 380.dp)
                    .fillMaxHeight()
                    .clickable(enabled = false) {}
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .navigationBarsPadding()
                        .padding(horizontal = 16.dp, vertical = 12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(
                            onClick = {
                                activeDrawer = when (activeDrawer) {
                                    FullscreenDrawer.MEDIA_TRACKS,
                                    FullscreenDrawer.ASPECT_RATIO,
                                    FullscreenDrawer.CODEC_SWITCH -> FullscreenDrawer.PARAMETER
                                    else -> FullscreenDrawer.NONE
                                }
                            }
                        ) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Kembali", tint = TextPrimary)
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = when (activeDrawer) {
                                    FullscreenDrawer.PARAMETER -> "Parameter"
                                    FullscreenDrawer.MEDIA_TRACKS -> "Trek media"
                                    FullscreenDrawer.ASPECT_RATIO -> "Rasio aspek"
                                    FullscreenDrawer.CODEC_SWITCH -> "Ganti codec"
                                    FullscreenDrawer.CHANNEL_LIST -> "Saluran lain"
                                    FullscreenDrawer.NONE -> ""
                                },
                                style = MaterialTheme.typography.titleLarge,
                                color = TextPrimary
                            )
                            Text(
                                text = channel?.name ?: playingRecording?.channelName.orEmpty(),
                                style = MaterialTheme.typography.bodyMedium,
                                color = TextSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    HorizontalDivider(color = DividerSubtle, modifier = Modifier.padding(vertical = 8.dp))

                    when (activeDrawer) {
                        FullscreenDrawer.PARAMETER -> {
                            LazyColumn(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                item {
                                    DrawerMenuRow(
                                        icon = Icons.Default.AspectRatio,
                                        title = "Rasio aspek",
                                        subtitle = aspectRatioMode.label,
                                        highlighted = true,
                                        testTag = "param_aspect_ratio",
                                        onClick = { activeDrawer = FullscreenDrawer.ASPECT_RATIO }
                                    )
                                }
                                item {
                                    DrawerMenuRow(
                                        icon = Icons.Default.VideoSettings,
                                        title = "Ganti codec",
                                        subtitle = "Muat streaming melalui decoder berbeda (${activeDecoder.displayName})",
                                        testTag = "param_switch_codec",
                                        onClick = { activeDrawer = FullscreenDrawer.CODEC_SWITCH }
                                    )
                                }
                                item {
                                    DrawerMenuRow(
                                        icon = Icons.Default.OpenInNew,
                                        title = "Buka di pemutar eksternal",
                                        subtitle = "Kirim URL stream ke aplikasi video eksternal",
                                        testTag = "param_external_player",
                                        onClick = onOpenExternalPlayer
                                    )
                                }
                                item {
                                    DrawerMenuRow(
                                        icon = Icons.Default.Tune,
                                        title = "Trek media",
                                        subtitle = "Video (${videoTracks.size}) • Audio (${audioTracks.size}) • Teks (${subtitleTracks.size})",
                                        testTag = "param_media_tracks",
                                        onClick = { activeDrawer = FullscreenDrawer.MEDIA_TRACKS }
                                    )
                                }
                                item {
                                    DrawerMenuRow(
                                        icon = Icons.Default.Info,
                                        title = "Deskripsi teknis streaming",
                                        subtitle = "${techInfo.resolutionBadge} • Video ${techInfo.videoBitrateBadge} • Audio ${techInfo.audioBitrateBadge}",
                                        testTag = "param_tech_details",
                                        onClick = { showTechDetailsDialog = true }
                                    )
                                }
                                item {
                                    DrawerMenuRow(
                                        icon = Icons.Default.PictureInPictureAlt,
                                        title = "Mode Picture-in-Picture (PiP)",
                                        subtitle = "Perkecil jendela siaran agar tetap tampil",
                                        testTag = "param_pip",
                                        onClick = {
                                            activeDrawer = FullscreenDrawer.NONE
                                            onEnterPip()
                                        }
                                    )
                                }
                                item {
                                    DrawerMenuRow(
                                        icon = Icons.Default.ClosedCaption,
                                        title = "Teletext & Subtitel",
                                        subtitle = "Halaman P${teletextState.currentPage} • ${techInfo.subtitleStandards.joinToString(", ").ifBlank { "Siap" }}",
                                        testTag = "param_teletext",
                                        onClick = {
                                            activeDrawer = FullscreenDrawer.NONE
                                            showTeletextOverlay = true
                                        }
                                    )
                                }
                            }
                        }

                        FullscreenDrawer.MEDIA_TRACKS -> {
                            LazyColumn(
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                // Video Tracks
                                item {
                                    TrackSectionHeader(
                                        icon = Icons.Default.List,
                                        title = "Video (${videoTracks.size})"
                                    )
                                }
                                if (videoTracks.isEmpty()) {
                                    item {
                                        Text(
                                            text = "Otomatis (${techInfo.width}×${techInfo.height})",
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = TextSecondary,
                                            modifier = Modifier.padding(start = 34.dp, bottom = 6.dp)
                                        )
                                    }
                                } else {
                                    item {
                                        TrackChoiceRow(
                                            label = "Otomatis (Adaptif)",
                                            selected = videoTracks.none { it.isSelected },
                                            onClick = { playerInstance.selectVideoTrack(null) }
                                        )
                                    }
                                    items(videoTracks) { track ->
                                        TrackChoiceRow(
                                            label = track.label,
                                            selected = track.isSelected,
                                            onClick = { playerInstance.selectVideoTrack(track) }
                                        )
                                    }
                                }

                                // Audio Tracks & Left/Right Channel Isolation
                                item {
                                    Spacer(Modifier.height(6.dp))
                                    TrackSectionHeader(
                                        icon = Icons.Default.GraphicEq,
                                        title = "Audio (${audioTracks.size})"
                                    )
                                }
                                if (audioTracks.isEmpty()) {
                                    item {
                                        Text(
                                            text = "Stereo",
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = TextSecondary,
                                            modifier = Modifier.padding(start = 34.dp)
                                        )
                                    }
                                } else {
                                    items(audioTracks) { track ->
                                        TrackChoiceRow(
                                            label = track.displayLabel,
                                            selected = track.isSelected,
                                            onClick = { playerInstance.selectAudioTrack(track) }
                                        )
                                    }
                                }

                                // Dual-mono Left-only / Right-only selector
                                item {
                                    Text(
                                        text = "Saluran Audio Dwibahasa (L/R)",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = AmberBright,
                                        modifier = Modifier.padding(start = 34.dp, top = 6.dp, bottom = 2.dp)
                                    )
                                }
                                items(AudioChannelMode.entries) { mode ->
                                    TrackChoiceRow(
                                        label = mode.label,
                                        selected = techInfo.audioChannelMode == mode,
                                        testTag = "audio_channel_${mode.id}",
                                        onClick = { onSelectAudioChannelMode(mode) }
                                    )
                                }

                                // Subtitle & Teletext tracks
                                item {
                                    Spacer(Modifier.height(6.dp))
                                    TrackSectionHeader(
                                        icon = Icons.Default.ClosedCaption,
                                        title = "Teks (${subtitleTracks.size})"
                                    )
                                }
                                item {
                                    TrackChoiceRow(
                                        label = "Matikan Teks / Subtitel",
                                        selected = subtitleTracks.none { it.isSelected },
                                        onClick = { playerInstance.selectSubtitleTrack(null) }
                                    )
                                }
                                if (subtitleTracks.isEmpty()) {
                                    item {
                                        Text(
                                            text = "Mendukung DVB, ARIB STD-B24/B27, CEA-608/708, TTML/IMSC 1.1, EBU-TT-D, Teletext",
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = TextSecondary,
                                            modifier = Modifier.padding(start = 34.dp, bottom = 6.dp)
                                        )
                                    }
                                } else {
                                    items(subtitleTracks) { sub ->
                                        TrackChoiceRow(
                                            label = sub.label,
                                            selected = sub.isSelected,
                                            onClick = { playerInstance.selectSubtitleTrack(sub) }
                                        )
                                    }
                                }

                                item {
                                    Spacer(Modifier.height(6.dp))
                                    DrawerMenuRow(
                                        icon = Icons.Default.VideoSettings,
                                        title = "Ganti codec",
                                        subtitle = "Muat streaming melalui decoder yang berbeda",
                                        onClick = { activeDrawer = FullscreenDrawer.CODEC_SWITCH }
                                    )
                                }
                            }

                            HorizontalDivider(color = DividerSubtle)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { applyCodecForAll = !applyCodecForAll }
                                    .padding(vertical = 10.dp),
                                horizontalArrangement = Arrangement.Center
                            ) {
                                Text(
                                    text = if (applyCodecForAll) "Semua saluran (secara default)" else "Hanya untuk saluran ini",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = EmeraldAction
                                )
                            }
                        }

                        FullscreenDrawer.ASPECT_RATIO -> {
                            LazyColumn(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                items(AspectRatioMode.entries) { mode ->
                                    TrackChoiceRow(
                                        label = mode.label,
                                        selected = aspectRatioMode == mode,
                                        testTag = "aspect_option_${mode.id}",
                                        onClick = { onSelectAspectRatio(mode) }
                                    )
                                }
                            }
                        }

                        FullscreenDrawer.CODEC_SWITCH -> {
                            LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                item {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable { applyCodecForAll = !applyCodecForAll }
                                            .padding(bottom = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        RadioButton(
                                            selected = applyCodecForAll,
                                            onClick = { applyCodecForAll = !applyCodecForAll }
                                        )
                                        Text(
                                            text = if (applyCodecForAll) "Terapkan ke semua saluran" else "Simpan khusus saluran ini",
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = EmeraldAction
                                        )
                                    }
                                }
                                items(DecoderEngine.entries) { engine ->
                                    Surface(
                                        color = if (activeDecoder == engine) SteelFocus.copy(alpha = 0.55f) else Color.Transparent,
                                        shape = RoundedCornerShape(6.dp),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable {
                                                onSwitchDecoder(engine, !applyCodecForAll)
                                            }
                                            .testTag("codec_option_${engine.id}")
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(12.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            RadioButton(
                                                selected = activeDecoder == engine,
                                                onClick = { onSwitchDecoder(engine, !applyCodecForAll) }
                                            )
                                            Spacer(Modifier.width(8.dp))
                                            Column {
                                                Text(engine.displayName, style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                                                Text(engine.subtitle, style = MaterialTheme.typography.bodyMedium, color = TextSecondary)
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        FullscreenDrawer.CHANNEL_LIST -> {
                            LazyColumn(
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                                contentPadding = PaddingValues(bottom = 16.dp)
                            ) {
                                items(allChannels, key = { it.id }) { ch ->
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(6.dp))
                                            .background(
                                                if (channel?.id == ch.id) SteelFocus.copy(alpha = 0.5f)
                                                else Color.Transparent
                                            )
                                            .clickable {
                                                onSelectChannel(ch)
                                                activeDrawer = FullscreenDrawer.NONE
                                            }
                                            .padding(8.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        ChannelLogoBox(
                                            channel = ch,
                                            showWhiteBox = settings.showWhiteLogoBox,
                                            showChannelNumber = settings.showChannelNumbers,
                                            enableOnlineFallback = settings.enableOnlineLogoFallback,
                                            width = 56.dp,
                                            height = 44.dp
                                        )
                                        Spacer(Modifier.width(10.dp))
                                        Column {
                                            Text(ch.name, style = MaterialTheme.typography.titleMedium, color = TextPrimary, maxLines = 1)
                                            Text(ch.groupTitle, style = MaterialTheme.typography.bodyMedium, color = TextSecondary, maxLines = 1)
                                        }
                                    }
                                }
                            }
                        }

                        FullscreenDrawer.NONE -> {}
                    }
                }
            }
        }

        // "Jadwal Acara Saluran" overlay rendered over live playing channel background
        if (showChannelSchedule && !isInPipMode) {
            ChannelScheduleOverlay(
                channel = channel,
                channelPrograms = channelPrograms,
                settings = settings,
                onClose = onCloseChannelSchedule
            )
        }

        // Classic TV-Set Interactive Teletext Screen (P100-P899)
        if (showTeletextOverlay && !isInPipMode) {
            TeletextTvOverlay(
                state = teletextState,
                channelName = channel?.name ?: playingRecording?.channelName ?: "WePlayer",
                onPressDigit = playerInstance::pressTeletextDigit,
                onSelectPage = playerInstance::selectTeletextPage,
                onStepPage = playerInstance::stepTeletextPage,
                onToggleHold = playerInstance::toggleTeletextHold,
                onToggleMix = playerInstance::toggleTeletextMix,
                onToggleReveal = playerInstance::toggleTeletextReveal,
                onClose = { showTeletextOverlay = false }
            )
        }
    }

    // Detailed Streaming Technical Description Dialog (Spec #8 Video 19 fields & Spec #9 Audio 13 fields)
    if (showTechDetailsDialog && !isInPipMode) {
        StreamTechDetailsDialog(
            tech = techInfo,
            aspectRatioMode = aspectRatioMode,
            onDismiss = { showTechDetailsDialog = false }
        )
    }
}

@Composable
private fun TechBadge(
    text: String,
    highlight: Color = Color.White.copy(alpha = 0.22f),
    testTag: String = ""
) {
    Surface(
        color = highlight,
        shape = RoundedCornerShape(4.dp),
        modifier = if (testTag.isNotBlank()) Modifier.testTag(testTag) else Modifier
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = if (highlight == AmberBright) Color.Black else Color.White,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
        )
    }
}

@Composable
private fun OsdActionButton(
    icon: ImageVector,
    label: String,
    iconTint: Color = TextPrimary,
    testTag: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    var focused by remember { mutableStateOf(false) }
    Surface(
        color = if (focused) AmberFocus.copy(alpha = 0.9f) else Color(0x99353F47),
        border = if (focused) BorderStroke(2.dp, AmberBright) else null,
        shape = RoundedCornerShape(6.dp),
        modifier = modifier
            .onFocusChanged { focused = it.isFocused }
            .focusable()
            .clickable(onClick = onClick)
            .testTag(testTag)
    ) {
        Column(
            modifier = Modifier.padding(vertical = 8.dp, horizontal = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Icon(icon, contentDescription = label, tint = iconTint, modifier = Modifier.size(20.dp))
            Spacer(Modifier.height(3.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun DrawerMenuRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    highlighted: Boolean = false,
    testTag: String = "",
    onClick: () -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    val bg = when {
        focused || highlighted -> SteelFocus.copy(alpha = 0.78f)
        else -> Color.Transparent
    }
    Surface(
        color = bg,
        border = if (focused) BorderStroke(2.dp, AmberBright) else null,
        shape = RoundedCornerShape(6.dp),
        modifier = Modifier
            .fillMaxWidth()
            .onFocusChanged { focused = it.isFocused }
            .focusable()
            .clickable(onClick = onClick)
            .then(if (testTag.isNotBlank()) Modifier.testTag(testTag) else Modifier)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(icon, contentDescription = null, tint = TextSecondary, modifier = Modifier.size(22.dp))
            Spacer(Modifier.width(12.dp))
            Column {
                Text(title, style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                if (subtitle.isNotBlank()) {
                    Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = TextSecondary)
                }
            }
        }
    }
}

@Composable
private fun TrackSectionHeader(icon: ImageVector, title: String) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.padding(vertical = 4.dp)
    ) {
        Icon(icon, contentDescription = null, tint = AmberBright, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(12.dp))
        Text(title, style = MaterialTheme.typography.titleMedium, color = TextPrimary, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun TrackChoiceRow(
    label: String,
    selected: Boolean,
    testTag: String = "",
    onClick: () -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(6.dp))
            .background(
                when {
                    focused -> AmberFocus.copy(alpha = 0.55f)
                    selected -> SteelFocus.copy(alpha = 0.45f)
                    else -> Color.Transparent
                }
            )
            .border(
                width = if (focused) 1.5.dp else 0.dp,
                color = if (focused) AmberBright else Color.Transparent,
                shape = RoundedCornerShape(6.dp)
            )
            .onFocusChanged { focused = it.isFocused }
            .focusable()
            .clickable(onClick = onClick)
            .padding(start = 24.dp, end = 8.dp, top = 4.dp, bottom = 4.dp)
            .then(if (testTag.isNotBlank()) Modifier.testTag(testTag) else Modifier),
        verticalAlignment = Alignment.CenterVertically
    ) {
        RadioButton(selected = selected, onClick = onClick)
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = if (selected || focused) TextPrimary else TextSecondary
        )
    }
}

@Composable
private fun StreamTechDetailsDialog(
    tech: StreamTechInfo,
    aspectRatioMode: AspectRatioMode,
    onDismiss: () -> Unit
) {
    val videoRows = listOf(
        "Video PID" to tech.videoPid,
        "Format Versi Kompresi Video" to tech.videoFormatVersion,
        "Format Profil" to tech.videoProfile,
        "Format Level Video" to tech.videoLevel,
        "Format Setting Video" to tech.videoFormatSettings,
        "Codec ID" to tech.videoCodecId,
        "Besaran Bitrate" to tech.videoBitrateBadge,
        "Bitrate Mode" to tech.videoBitrateMode,
        "Display Aspect Ratio" to tech.displayAspectRatio,
        "Width & Height Video" to tech.widthHeightFormatted,
        "Frame Rate Video" to tech.frameRateFormatted,
        "Color Space" to tech.colorSpace,
        "Chroma subsampling" to tech.chromaSubsampling,
        "Bit depth" to tech.bitDepth,
        "Scan type" to tech.scanType,
        "Scan order" to tech.scanOrder,
        "Color primaries" to tech.colorPrimaries,
        "Transfer Characteristics" to tech.transferCharacteristics,
        "Matrix coefficients" to tech.matrixCoefficients
    )

    val audioRows = listOf(
        "Audio PID" to tech.audioPid,
        "Format Info" to tech.audioFormatInfo,
        "Format Version" to tech.audioFormatVersion,
        "Muxing Mode" to tech.audioMuxingMode,
        "Codec ID" to tech.audioCodecId,
        "Besaran Bitrate Audio" to tech.audioBitrateBadge,
        "Bitrate Mode" to tech.audioBitrateMode,
        "Channel(s) Audio" to tech.audioChannelsFormatted,
        "Channel Layout" to tech.audioChannelLayout,
        "Sampling Rate" to tech.sampleRateFormatted,
        "Frame Rate Audio" to tech.audioFrameRate,
        "Compression Mode" to tech.audioCompressionMode,
        "Delay relative to video" to tech.audioDelayRelativeToVideo
    )

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Deskripsi Teknis Siaran Streaming") },
        text = {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 420.dp)
                    .testTag("tech_details_list"),
                verticalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                item {
                    Text(
                        text = "VIDEO (19 Parameter)",
                        style = MaterialTheme.typography.titleMedium,
                        color = AmberBright,
                        fontWeight = FontWeight.Bold
                    )
                }
                items(videoRows) { (k, v) ->
                    TechKeyVal(k, v)
                }
                item {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "AUDIO (13 Parameter)",
                        style = MaterialTheme.typography.titleMedium,
                        color = AmberBright,
                        fontWeight = FontWeight.Bold
                    )
                }
                items(audioRows) { (k, v) ->
                    TechKeyVal(k, v)
                }
                item {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "SISTEM & PEMUTAR",
                        style = MaterialTheme.typography.titleMedium,
                        color = AmberBright,
                        fontWeight = FontWeight.Bold
                    )
                }
                item { TechKeyVal("Dekoder Aktif", tech.activeDecoder.displayName) }
                item { TechKeyVal("Protokol / Kontainer", "${tech.protocol} (${tech.containerOrMime})") }
                item { TechKeyVal("Audio Description", if (tech.hasAudioDescription) "Tersedia" else "Tidak terdeteksi") }
                item { TechKeyVal("Standar Subtitel", tech.subtitleStandards.joinToString(", ").ifBlank { "DVB / ARIB / CEA / TTML / Teletext" }) }
                item { TechKeyVal("Skema DRM", tech.drmScheme) }
                item { TechKeyVal("Aspek Rasio Layar", aspectRatioMode.label) }
                item { TechKeyVal("Buffer / Frame Drop", "${tech.bufferedMs} ms / ${tech.droppedFrames} frame") }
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
private fun TechKeyVal(key: String, value: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(SlateSurfaceElevated.copy(alpha = 0.6f), RoundedCornerShape(4.dp))
            .padding(horizontal = 8.dp, vertical = 5.dp),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = key,
            style = MaterialTheme.typography.bodyMedium,
            color = TextSecondary,
            modifier = Modifier.weight(0.48f)
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.labelMedium,
            color = TextPrimary,
            modifier = Modifier.weight(0.52f)
        )
    }
}
