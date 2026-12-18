package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AspectRatio
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ClosedCaption
import androidx.compose.material.icons.filled.FiberManualRecord
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.HighQuality
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PictureInPictureAlt
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Speed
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.model.AppSettings
import com.example.data.model.AspectRatioMode
import com.example.data.model.AudioChannelMode
import com.example.data.model.Channel
import com.example.data.model.DecoderAccelerationMode
import com.example.data.model.DecoderEngine
import com.example.data.model.DeinterlaceMode
import com.example.data.model.EpgProgram
import com.example.data.model.HardwareCodecQualityMode
import com.example.data.model.RecordingItem
import com.example.data.model.RemoteAction
import com.example.data.model.StreamBufferSizeMode
import com.example.data.model.StreamTechInfo
import com.example.data.model.SubtitleTrackInfo
import com.example.player.ActiveRecordingState
import com.example.player.ManagedPlayerInstance
import com.example.player.StreamPlaybackStatus
import com.example.ui.ExternalPlayerTarget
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
    SUBTITLE,
    ASPECT_RATIO,
    CODEC_SWITCH,
    DEINTERLACE,
    ACCELERATION,
    HW_QUALITY,
    BUFFER_SIZE,
    EXTERNAL_PLAYER,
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
    externalPlayers: List<ExternalPlayerTarget> = emptyList(),
    showChannelSchedule: Boolean = false,
    isInPipMode: Boolean = false,
    onEnterPip: () -> Unit = {},
    onBack: () -> Unit,
    onSelectChannel: (Channel) -> Unit,
    onSelectAspectRatio: (AspectRatioMode) -> Unit,
    onSwitchDecoder: (DecoderEngine, Boolean) -> Unit,
    onSelectAccelerationMode: (DecoderAccelerationMode) -> Unit = {},
    onToggleUseDeviceHardware: (Boolean) -> Unit = {},
    onSelectHardwareQualityMode: (HardwareCodecQualityMode) -> Unit = {},
    onToggleAmlogicCodec: (Boolean) -> Unit = {},
    onSelectStreamBufferSize: (StreamBufferSizeMode) -> Unit = {},
    onSelectDeinterlaceMode: (DeinterlaceMode) -> Unit = {},
    onToggleDebugOverlay: (Boolean) -> Unit = {},
    onSelectAudioChannelMode: (AudioChannelMode) -> Unit,
    onToggleRecord: () -> Unit,
    onOpenExternalPlayer: (String?, String?) -> Unit,
    onOpenChannelSchedule: () -> Unit = {},
    onCloseChannelSchedule: () -> Unit = {},
    onOpenSettings: () -> Unit
) {
    // Root hanya mengamati status pemutaran & Teletext agar polling telemetry 1.5 detik
    // tidak memicu re-render seluruh layar video HD/1080p/4K saat OSD tersembunyi.
    val teletextState by playerInstance.teletextState.collectAsStateWithLifecycle()
    val playbackStatus by playerInstance.playbackStatus.collectAsStateWithLifecycle()
    val reconnectAttempt by playerInstance.reconnectAttempt.collectAsStateWithLifecycle()
    val statusDetail by playerInstance.statusDetail.collectAsStateWithLifecycle()

    var showOsd by remember { mutableStateOf(true) }
    var activeDrawer by remember { mutableStateOf(FullscreenDrawer.NONE) }
    var showTechDetailsDialog by remember { mutableStateOf(false) }
    var applyCodecForAll by remember { mutableStateOf(true) }
    val showTeletextOverlay = teletextState.isOpen

    LaunchedEffect(showOsd, activeDrawer, isInPipMode) {
        if (isInPipMode) {
            showOsd = false
            activeDrawer = FullscreenDrawer.NONE
            if (teletextState.isOpen) {
                playerInstance.setTeletextOpen(false)
            }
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
                            playerInstance.setTeletextOpen(!teletextState.isOpen)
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
                                    playerInstance.setTeletextOpen(false)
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
            deinterlaceMode = settings.deinterlaceMode,
            allowHardwareSurface = true,
            onManualReconnect = { playerInstance.reconnectCurrentChannel() },
            modifier = Modifier.fillMaxSize()
        )

        // Top Back, PiP, Reconnect & Live/Recording Status Indicators
        val showStatusPill = !isInPipMode && !showChannelSchedule && (
            showOsd ||
                playbackStatus == StreamPlaybackStatus.RECONNECTING ||
                playbackStatus == StreamPlaybackStatus.BUFFERING ||
                playbackStatus == StreamPlaybackStatus.FAILED
            )
        if (showStatusPill) {
            Row(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                if (showOsd) {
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
                        Surface(
                            color = Color.Black.copy(alpha = 0.55f),
                            shape = RoundedCornerShape(24.dp)
                        ) {
                            IconButton(
                                onClick = { playerInstance.reconnectCurrentChannel() },
                                modifier = Modifier.testTag("fullscreen_reconnect_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Refresh,
                                    contentDescription = "Muat ulang streaming",
                                    tint = Color.White
                                )
                            }
                        }
                    }
                } else {
                    Spacer(Modifier.width(1.dp))
                }

                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (playingRecording == null && playbackStatus != StreamPlaybackStatus.IDLE) {
                        val badgeBg = when (playbackStatus) {
                            StreamPlaybackStatus.LIVE -> Color.Black.copy(alpha = 0.58f)
                            StreamPlaybackStatus.RECONNECTING, StreamPlaybackStatus.BUFFERING -> AmberFocus.copy(alpha = 0.88f)
                            StreamPlaybackStatus.FAILED -> CrimsonLive.copy(alpha = 0.9f)
                            else -> Color.Black.copy(alpha = 0.58f)
                        }
                        val dotColor = when (playbackStatus) {
                            StreamPlaybackStatus.LIVE -> EmeraldAction
                            StreamPlaybackStatus.RECONNECTING, StreamPlaybackStatus.BUFFERING -> AmberBright
                            StreamPlaybackStatus.FAILED -> Color.White
                            else -> TextSecondary
                        }
                        val badgeText = when (playbackStatus) {
                            StreamPlaybackStatus.RECONNECTING ->
                                if (reconnectAttempt > 0) "Menghubungkan ulang ($reconnectAttempt/3)" else "Menghubungkan ulang..."
                            StreamPlaybackStatus.FAILED ->
                                statusDetail.ifBlank { "Gagal memutar" }
                            else -> playbackStatus.label
                        }
                        Surface(
                            color = badgeBg,
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier.testTag("player_live_status_badge")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.FiberManualRecord,
                                    contentDescription = null,
                                    tint = dotColor,
                                    modifier = Modifier.size(9.dp)
                                )
                                Text(
                                    text = badgeText,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = Color.White,
                                    maxLines = 1
                                )
                            }
                        }
                    }

                    if (showOsd && recordingState.isRecording) {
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
        }

        if (settings.showDebugOverlay && !isInPipMode && !showChannelSchedule && !showTeletextOverlay) {
            PlaybackDebugOverlay(
                playerInstance = playerInstance,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(start = 14.dp, top = 66.dp)
            )
        }

        // Bottom Translucent OSD Overlay + Action Bar (diisolasi agar telemetry 1.5s hanya me-render OSD saat tampil)
        AnimatedVisibility(
            visible = showOsd && activeDrawer == FullscreenDrawer.NONE && !isInPipMode && !showChannelSchedule,
            enter = fadeIn(tween(120)),
            exit = fadeOut(tween(120)),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
        ) {
            OsdBottomOverlay(
                playerInstance = playerInstance,
                channel = channel,
                playingRecording = playingRecording,
                settings = settings,
                recordingState = recordingState,
                currentProgram = currentProgram,
                nextProgram = nextProgram,
                teletextIsOpen = teletextState.isOpen,
                onOpenDrawer = { activeDrawer = it },
                onOpenChannelSchedule = {
                    showOsd = false
                    onOpenChannelSchedule()
                },
                onToggleRecord = onToggleRecord,
                onOpenSettings = onOpenSettings
            )
        }

        // Right-side Overlays: Parameter / Trek Media / Aspect Ratio / Codec / Channel List
        AnimatedVisibility(
            visible = activeDrawer != FullscreenDrawer.NONE && !isInPipMode,
            enter = slideInHorizontally(tween(150)) { it },
            exit = slideOutHorizontally(tween(150)) { it },
            modifier = Modifier.align(Alignment.CenterEnd)
        ) {
            val techInfo by playerInstance.techInfo.collectAsStateWithLifecycle()
            val videoTracks by playerInstance.videoTracks.collectAsStateWithLifecycle()
            val audioTracks by playerInstance.audioTracks.collectAsStateWithLifecycle()
            val subtitleTracks by playerInstance.subtitleTracks.collectAsStateWithLifecycle()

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
                                    FullscreenDrawer.SUBTITLE,
                                    FullscreenDrawer.ASPECT_RATIO,
                                    FullscreenDrawer.CODEC_SWITCH,
                                    FullscreenDrawer.DEINTERLACE,
                                    FullscreenDrawer.ACCELERATION,
                                    FullscreenDrawer.HW_QUALITY,
                                    FullscreenDrawer.BUFFER_SIZE,
                                    FullscreenDrawer.EXTERNAL_PLAYER -> FullscreenDrawer.PARAMETER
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
                                    FullscreenDrawer.SUBTITLE -> "Subtitel"
                                    FullscreenDrawer.ASPECT_RATIO -> "Rasio aspek"
                                    FullscreenDrawer.CODEC_SWITCH -> "Ganti codec"
                                    FullscreenDrawer.DEINTERLACE -> "Deinterlacing Siaran"
                                    FullscreenDrawer.ACCELERATION -> "Akselerasi Dekoder"
                                    FullscreenDrawer.HW_QUALITY -> "Kualitas Codec Hardware"
                                    FullscreenDrawer.BUFFER_SIZE -> "Ukuran Buffer Siaran"
                                    FullscreenDrawer.EXTERNAL_PLAYER -> "Pemutar Kodi / VLC / MPV"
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
                                        icon = Icons.Default.Speed,
                                        title = "Mode akselerasi dekoder",
                                        subtitle = "${settings.decoderAccelerationMode.label} • Aktif: ${techInfo.decoderAccelBadge}",
                                        testTag = "param_accel_mode",
                                        onClick = { activeDrawer = FullscreenDrawer.ACCELERATION }
                                    )
                                }
                                item {
                                    DrawerMenuRow(
                                        icon = Icons.Default.HighQuality,
                                        title = "Kualitas codec hardware & AmLogic",
                                        subtitle = "${settings.hardwareCodecQualityMode.label} • AmLogic: ${if (settings.amlogicCodecEnabled) "Aktif" else "Nonaktif"}",
                                        testTag = "param_hw_quality",
                                        onClick = { activeDrawer = FullscreenDrawer.HW_QUALITY }
                                    )
                                }
                                item {
                                    DrawerMenuRow(
                                        icon = Icons.Default.Tune,
                                        title = "Ukuran buffer siaran",
                                        subtitle = settings.streamBufferSizeMode.label,
                                        testTag = "param_buffer_size",
                                        onClick = { activeDrawer = FullscreenDrawer.BUFFER_SIZE }
                                    )
                                }
                                item {
                                    DrawerMenuRow(
                                        icon = Icons.Default.HighQuality,
                                        title = "Deinterlacing (1080i / 576i)",
                                        subtitle = settings.deinterlaceMode.label,
                                        testTag = "param_deinterlace",
                                        onClick = { activeDrawer = FullscreenDrawer.DEINTERLACE }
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
                                        title = "Buka di Kodi / VLC / MPV",
                                        subtitle = "Putar stream MPEG-TS/HLS langsung di pemutar eksternal",
                                        testTag = "param_external_player",
                                        onClick = { activeDrawer = FullscreenDrawer.EXTERNAL_PLAYER }
                                    )
                                }
                                item {
                                    val subCount = subtitleTracks.count { !it.isTeletext }
                                    DrawerMenuRow(
                                        icon = Icons.Default.Tune,
                                        title = "Trek media",
                                        subtitle = "Video (${videoTracks.size}) • Audio (${audioTracks.size}) • Subtitel ($subCount)",
                                        testTag = "param_media_tracks",
                                        onClick = { activeDrawer = FullscreenDrawer.MEDIA_TRACKS }
                                    )
                                }
                                item {
                                    val subCount = subtitleTracks.count { !it.isTeletext }
                                    DrawerMenuRow(
                                        icon = Icons.Default.ClosedCaption,
                                        title = "Subtitel",
                                        subtitle = if (subCount > 0) "$subCount trek subtitel tersedia" else "Pilih atau matikan subtitel siaran",
                                        testTag = "param_subtitle",
                                        onClick = { activeDrawer = FullscreenDrawer.SUBTITLE }
                                    )
                                }
                                item {
                                    DrawerMenuRow(
                                        icon = Icons.Default.Subtitles,
                                        title = "Teletext",
                                        subtitle = "Halaman P${teletextState.currentPage} • EBU Teletext bawaan siaran",
                                        testTag = "param_teletext",
                                        onClick = {
                                            activeDrawer = FullscreenDrawer.NONE
                                            playerInstance.setTeletextOpen(true)
                                        }
                                    )
                                }
                                item {
                                    DrawerMenuRow(
                                        icon = Icons.Default.BugReport,
                                        title = "Overlay debug pemutar",
                                        subtitle = if (settings.showDebugOverlay) "Aktif — Dekoder, MIME, FPS, Drop & Buffer tampil di layar" else "Nonaktif — Ketuk untuk menampilkan diagnostik real-time",
                                        highlighted = settings.showDebugOverlay,
                                        testTag = "param_debug_overlay",
                                        onClick = { onToggleDebugOverlay(!settings.showDebugOverlay) }
                                    )
                                }
                                item {
                                    DrawerMenuRow(
                                        icon = Icons.Default.Info,
                                        title = "Deskripsi teknis streaming",
                                        subtitle = "${techInfo.resolutionBadge} • Drop: ${techInfo.droppedFrames} • ${techInfo.videoBitrateBadge}",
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

                                // Subtitle tracks (strictly separated from Teletext)
                                val nonTeletextSubtitles = subtitleTracks.filter { !it.isTeletext }
                                item {
                                    Spacer(Modifier.height(6.dp))
                                    TrackSectionHeader(
                                        icon = Icons.Default.ClosedCaption,
                                        title = "Subtitel (${nonTeletextSubtitles.size})"
                                    )
                                }
                                item {
                                    TrackChoiceRow(
                                        label = "Matikan Subtitel",
                                        selected = nonTeletextSubtitles.none { it.isSelected },
                                        onClick = { playerInstance.selectSubtitleTrack(null) }
                                    )
                                }
                                if (nonTeletextSubtitles.isEmpty()) {
                                    item {
                                        Text(
                                            text = "Mendukung DVB, ARIB STD-B24/B27, CEA-608/708, TTML/IMSC 1.1, EBU-TT-D, SRT & WebVTT",
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = TextSecondary,
                                            modifier = Modifier.padding(start = 34.dp, bottom = 6.dp)
                                        )
                                    }
                                } else {
                                    items(nonTeletextSubtitles) { sub ->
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

                        FullscreenDrawer.SUBTITLE -> {
                            val nonTeletextSubtitles = subtitleTracks.filter { !it.isTeletext }
                            LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                item {
                                    Text(
                                        text = "Subtitel bawaan aliran video (terpisah dari Teletext P100-P899). Mendukung DVB Subtitle, CEA-608/708, ARIB, TTML, SRT, dan WebVTT.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = TextSecondary,
                                        modifier = Modifier.padding(bottom = 6.dp)
                                    )
                                }
                                item {
                                    TrackChoiceRow(
                                        label = "Matikan Subtitel",
                                        selected = nonTeletextSubtitles.none { it.isSelected },
                                        testTag = "subtitle_off_option",
                                        onClick = { playerInstance.selectSubtitleTrack(null) }
                                    )
                                }
                                if (nonTeletextSubtitles.isEmpty()) {
                                    item {
                                        Surface(
                                            color = SlateSurface.copy(alpha = 0.65f),
                                            shape = RoundedCornerShape(8.dp),
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            Text(
                                                text = "Tidak ada trek subtitel terpisah yang terdeteksi pada siaran saat ini.",
                                                style = MaterialTheme.typography.bodyMedium,
                                                color = TextSecondary,
                                                modifier = Modifier.padding(12.dp)
                                            )
                                        }
                                    }
                                } else {
                                    items(nonTeletextSubtitles) { sub ->
                                        TrackChoiceRow(
                                            label = "${sub.label} (${sub.standardTag})",
                                            selected = sub.isSelected,
                                            testTag = "subtitle_track_${sub.groupIndex}_${sub.trackIndex}",
                                            onClick = { playerInstance.selectSubtitleTrack(sub) }
                                        )
                                    }
                                }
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

                        FullscreenDrawer.DEINTERLACE -> {
                            LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                item {
                                    Text(
                                        text = "Mengatur SurfaceView hardware overlay (HWC) & sinkronisasi frame rate Media3 agar tayangan 1080i/576i tidak bergaris sisir. Jika decoder hardware masih menampilkan garis, ubah Akselerasi ke Software.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = TextSecondary,
                                        modifier = Modifier.padding(bottom = 6.dp)
                                    )
                                }
                                items(DeinterlaceMode.entries) { mode ->
                                    val selected = settings.deinterlaceMode == mode
                                    Surface(
                                        color = if (selected) SteelFocus.copy(alpha = 0.55f) else Color.Transparent,
                                        shape = RoundedCornerShape(6.dp),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .focusable()
                                            .clickable { onSelectDeinterlaceMode(mode) }
                                            .testTag("deinterlace_option_${mode.id}")
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(10.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            RadioButton(
                                                selected = selected,
                                                onClick = { onSelectDeinterlaceMode(mode) }
                                            )
                                            Spacer(Modifier.width(8.dp))
                                            Column {
                                                Text(mode.label, style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                                                Text(mode.subtitle, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        FullscreenDrawer.ACCELERATION -> {
                            LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                item {
                                    Surface(
                                        color = if (settings.useDeviceBuiltInHardware) SteelFocus.copy(alpha = 0.55f) else Color.Transparent,
                                        shape = RoundedCornerShape(6.dp),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .focusable()
                                            .clickable { onToggleUseDeviceHardware(!settings.useDeviceBuiltInHardware) }
                                            .testTag("use_device_hw_switch")
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(10.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            androidx.compose.material3.Switch(
                                                checked = settings.useDeviceBuiltInHardware,
                                                onCheckedChange = onToggleUseDeviceHardware
                                            )
                                            Spacer(Modifier.width(10.dp))
                                            Column {
                                                Text(
                                                    "Gunakan Perangkat Keras Bawaan Perangkat",
                                                    style = MaterialTheme.typography.titleMedium,
                                                    color = TextPrimary
                                                )
                                                Text(
                                                    "Prioritaskan dekoder HW bawaan SoC perangkat dengan frame rate terkunci stabil",
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = TextSecondary
                                                )
                                            }
                                        }
                                    }
                                    HorizontalDivider(color = DividerSubtle, modifier = Modifier.padding(vertical = 6.dp))
                                    Text(
                                        text = "Dekoder video aktif: ${techInfo.videoDecoderName} (${techInfo.decoderAccelBadge})",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = AmberBright,
                                        modifier = Modifier.padding(bottom = 6.dp)
                                    )
                                }
                                items(DecoderAccelerationMode.entries) { mode ->
                                    val selected = settings.decoderAccelerationMode == mode
                                    Surface(
                                        color = if (selected) SteelFocus.copy(alpha = 0.55f) else Color.Transparent,
                                        shape = RoundedCornerShape(6.dp),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .focusable()
                                            .clickable { onSelectAccelerationMode(mode) }
                                            .testTag("accel_option_${mode.id}")
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(10.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            RadioButton(
                                                selected = selected,
                                                onClick = { onSelectAccelerationMode(mode) }
                                            )
                                            Spacer(Modifier.width(8.dp))
                                            Column {
                                                Text(mode.label, style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                                                Text(mode.subtitle, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        FullscreenDrawer.HW_QUALITY -> {
                            LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                item {
                                    Text(
                                        text = "Kualitas Codec Perangkat Keras (720p / 1080p / 4K)",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = AmberBright,
                                        modifier = Modifier.padding(bottom = 4.dp)
                                    )
                                }
                                items(HardwareCodecQualityMode.entries) { mode ->
                                    val selected = settings.hardwareCodecQualityMode == mode
                                    Surface(
                                        color = if (selected) SteelFocus.copy(alpha = 0.55f) else Color.Transparent,
                                        shape = RoundedCornerShape(6.dp),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .focusable()
                                            .clickable { onSelectHardwareQualityMode(mode) }
                                            .testTag("hw_quality_option_${mode.id}")
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(10.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            RadioButton(
                                                selected = selected,
                                                onClick = { onSelectHardwareQualityMode(mode) }
                                            )
                                            Spacer(Modifier.width(8.dp))
                                            Column {
                                                Text(mode.label, style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                                                Text(mode.subtitle, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                                            }
                                        }
                                    }
                                }
                                item {
                                    HorizontalDivider(color = DividerSubtle, modifier = Modifier.padding(vertical = 4.dp))
                                    val active = settings.amlogicCodecEnabled
                                    Surface(
                                        color = if (active) SteelFocus.copy(alpha = 0.55f) else Color.Transparent,
                                        shape = RoundedCornerShape(6.dp),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .focusable()
                                            .clickable { onToggleAmlogicCodec(!active) }
                                            .testTag("amlogic_quick_toggle")
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(10.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            androidx.compose.material3.Switch(
                                                checked = active,
                                                onCheckedChange = onToggleAmlogicCodec
                                            )
                                            Spacer(Modifier.width(10.dp))
                                            Column {
                                                Text("Aktivasi Dekoder AmLogic", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                                                Text(
                                                    "Prioritaskan OMX.amlogic / c2.amlogic pada Android TV Box",
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = TextSecondary
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        FullscreenDrawer.BUFFER_SIZE -> {
                            LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                item {
                                    Text(
                                        text = "Mengatur kapasitas buffer ExoPlayer agar minim frame drop pada siaran 720p/1080p/4K:",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = TextSecondary,
                                        modifier = Modifier.padding(bottom = 6.dp)
                                    )
                                }
                                items(StreamBufferSizeMode.entries) { mode ->
                                    val selected = settings.streamBufferSizeMode == mode
                                    Surface(
                                        color = if (selected) SteelFocus.copy(alpha = 0.55f) else Color.Transparent,
                                        shape = RoundedCornerShape(6.dp),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .focusable()
                                            .clickable { onSelectStreamBufferSize(mode) }
                                            .testTag("buffer_option_${mode.id}")
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(10.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            RadioButton(
                                                selected = selected,
                                                onClick = { onSelectStreamBufferSize(mode) }
                                            )
                                            Spacer(Modifier.width(8.dp))
                                            Column {
                                                Text(mode.label, style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                                                Text(mode.subtitle, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        FullscreenDrawer.EXTERNAL_PLAYER -> {
                            LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                item {
                                    Text(
                                        text = "Pilih pemutar eksternal (Kodi, VLC, mpv-android) untuk meneruskan URL & header streaming MPEG-TS:",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = TextSecondary,
                                        modifier = Modifier.padding(bottom = 6.dp)
                                    )
                                }
                                items(externalPlayers, key = { it.id }) { target ->
                                    DrawerMenuRow(
                                        icon = Icons.Default.OpenInNew,
                                        title = target.label,
                                        subtitle = if (target.packageName == null) {
                                            target.description
                                        } else if (target.isInstalled) {
                                            "Terpasang • ${target.description}"
                                        } else {
                                            "Belum terpasang • ${target.description}"
                                        },
                                        highlighted = target.isInstalled && target.packageName != null,
                                        testTag = "external_player_${target.id}",
                                        onClick = {
                                            activeDrawer = FullscreenDrawer.NONE
                                            onOpenExternalPlayer(target.packageName, target.label)
                                        }
                                    )
                                }
                            }
                        }

                        FullscreenDrawer.CHANNEL_LIST -> {
                            var drawerSearchQuery by remember { mutableStateOf("") }
                            val drawerListState = rememberLazyListState()
                            val filteredDrawerChannels = remember(allChannels, drawerSearchQuery) {
                                val q = drawerSearchQuery.trim()
                                if (q.isBlank()) allChannels
                                else allChannels.filter { ch ->
                                    ch.name.contains(q, ignoreCase = true) ||
                                        ch.groupTitle.contains(q, ignoreCase = true) ||
                                        ch.channelNumberRaw.contains(q, ignoreCase = true)
                                }
                            }

                            LaunchedEffect(activeDrawer, channel?.id, allChannels.size) {
                                if (activeDrawer == FullscreenDrawer.CHANNEL_LIST && drawerSearchQuery.isBlank() && channel != null) {
                                    val idx = allChannels.indexOfFirst { it.id == channel.id }
                                    if (idx >= 0) {
                                        drawerListState.scrollToItem(idx)
                                    }
                                }
                            }

                            OutlinedTextField(
                                value = drawerSearchQuery,
                                onValueChange = { drawerSearchQuery = it },
                                placeholder = { Text("Cari saluran...", style = MaterialTheme.typography.bodyMedium) },
                                singleLine = true,
                                leadingIcon = {
                                    Icon(Icons.Default.Search, contentDescription = null, tint = TextSecondary)
                                },
                                trailingIcon = {
                                    if (drawerSearchQuery.isNotBlank()) {
                                        IconButton(onClick = { drawerSearchQuery = "" }) {
                                            Icon(Icons.Default.Close, contentDescription = "Hapus pencarian", tint = TextSecondary)
                                        }
                                    }
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(bottom = 8.dp)
                                    .testTag("drawer_channel_search_input")
                            )

                            if (filteredDrawerChannels.isEmpty()) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .weight(1f),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = "Tidak ada saluran yang cocok",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = TextSecondary
                                    )
                                }
                            } else {
                                LazyColumn(
                                    state = drawerListState,
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                    contentPadding = PaddingValues(bottom = 16.dp)
                                ) {
                                    items(filteredDrawerChannels, key = { it.id }) { ch ->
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
                onClose = { playerInstance.setTeletextOpen(false) }
            )
        }
    }

    // Detailed Streaming Technical Description Dialog (diisolasi agar hanya membaca telemetry saat terbuka)
    if (showTechDetailsDialog && !isInPipMode) {
        val dialogTechInfo by playerInstance.techInfo.collectAsStateWithLifecycle()
        StreamTechDetailsDialog(
            tech = dialogTechInfo,
            aspectRatioMode = aspectRatioMode,
            onDismiss = { showTechDetailsDialog = false }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun OsdBottomOverlay(
    playerInstance: ManagedPlayerInstance,
    channel: Channel?,
    playingRecording: RecordingItem?,
    settings: AppSettings,
    recordingState: ActiveRecordingState,
    currentProgram: EpgProgram?,
    nextProgram: EpgProgram?,
    teletextIsOpen: Boolean,
    onOpenDrawer: (FullscreenDrawer) -> Unit,
    onOpenChannelSchedule: () -> Unit,
    onToggleRecord: () -> Unit,
    onOpenSettings: () -> Unit
) {
    val techInfo by playerInstance.techInfo.collectAsStateWithLifecycle()
    val subtitleTracks by playerInstance.subtitleTracks.collectAsStateWithLifecycle()
    val isPlaying by playerInstance.isPlaying.collectAsStateWithLifecycle()
    val clockFormatter = remember { SimpleDateFormat("HH:mm", Locale.getDefault()) }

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
                    FlowRow(
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = channel?.name ?: playingRecording?.channelName ?: "Siaran",
                            style = MaterialTheme.typography.titleLarge,
                            color = TextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (settings.showTechBadgesInOsd) {
                            TechBadge(techInfo.resolutionBadge)
                            if (channel?.isRadio != true) {
                                TechBadge(
                                    text = if (techInfo.fpsBadge.isNotBlank()) "${techInfo.fpsBadge} fps" else "-- fps",
                                    testTag = "osd_fps_badge"
                                )
                            }
                            val subOnlyTracks = subtitleTracks.filter { !it.isTeletext }
                            if (subOnlyTracks.isNotEmpty()) {
                                TechBadge("CC ${subOnlyTracks.size}", testTag = "osd_cc_badge")
                            }
                            if (techInfo.hasTeletext || subtitleTracks.any { it.isTeletext }) {
                                TechBadge("TTX", testTag = "osd_ttx_badge")
                            }
                            TechBadge(techInfo.videoFormatShortBadge, testTag = "osd_video_format_badge")
                            TechBadge(techInfo.audioFormatShortBadge, testTag = "osd_audio_format_badge")
                            if (techInfo.audioChannelMode != AudioChannelMode.STEREO) {
                                TechBadge(techInfo.audioChannelMode.shortLabel, highlight = AmberBright)
                            }
                            if (channel?.isRadio != true) {
                                TechBadge("Drop: ${techInfo.droppedFrames}", testTag = "osd_drop_badge")
                            }
                        }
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
                            text = "Sedang Tayang: ${playingRecording?.programTitle ?: "Tidak Ada Informasi"}",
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
                            text = "Selanjutnya: Tidak Ada Informasi",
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
                        text = clockFormatter.format(Date()),
                        style = MaterialTheme.typography.titleMedium,
                        color = TextPrimary
                    )
                    IconButton(
                        onClick = { playerInstance.togglePlayPause() },
                        modifier = Modifier.testTag("osd_play_pause_btn")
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

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            OsdActionButton(
                icon = Icons.Default.MoreHoriz,
                label = "Saluran lain",
                testTag = "osd_channels_btn",
                onClick = { onOpenDrawer(FullscreenDrawer.CHANNEL_LIST) },
                modifier = Modifier.weight(1f)
            )
            OsdActionButton(
                icon = Icons.Default.Tune,
                label = "Parameter",
                testTag = "osd_parameter_btn",
                onClick = { onOpenDrawer(FullscreenDrawer.PARAMETER) },
                modifier = Modifier.weight(1f)
            )
            OsdActionButton(
                icon = Icons.Default.CalendarMonth,
                label = "Jadwal Saluran",
                testTag = "osd_epg_btn",
                onClick = onOpenChannelSchedule,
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
                icon = Icons.Default.ClosedCaption,
                label = "Subtitel",
                testTag = "osd_subtitle_btn",
                onClick = { onOpenDrawer(FullscreenDrawer.SUBTITLE) },
                modifier = Modifier.weight(1f)
            )
            OsdActionButton(
                icon = Icons.Default.Subtitles,
                label = "Teletext",
                testTag = "osd_teletext_btn",
                onClick = { playerInstance.setTeletextOpen(!teletextIsOpen) },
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
                item { TechKeyVal("Perangkat Keras Bawaan", if (tech.useDeviceBuiltInHardware) "Aktif" else "Nonaktif") }
                item { TechKeyVal("Codec MediaCodec Video", "${tech.videoDecoderName} (${tech.decoderAccelBadge})") }
                item { TechKeyVal("Mode Akselerasi", tech.accelerationMode.label) }
                item { TechKeyVal("Kualitas Codec Hardware", tech.hardwareQualityMode.label) }
                item { TechKeyVal("Dekoder AmLogic", if (tech.amlogicCodecEnabled) "Aktif" else "Nonaktif") }
                item { TechKeyVal("Ukuran Buffer Siaran", tech.streamBufferSizeMode.label) }
                item { TechKeyVal("Deinterlacing", tech.deinterlaceStatusLabel) }
                item { TechKeyVal("HTTP User-Agent", tech.activeUserAgent.ifBlank { "-" }) }
                item { TechKeyVal("HTTP Origin", tech.activeOrigin.ifBlank { "-" }) }
                item { TechKeyVal("HTTP Referer", tech.activeReferer.ifBlank { "-" }) }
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

@Composable
private fun PlaybackDebugOverlay(
    playerInstance: ManagedPlayerInstance,
    modifier: Modifier = Modifier
) {
    val tech by playerInstance.techInfo.collectAsStateWithLifecycle()
    val status by playerInstance.playbackStatus.collectAsStateWithLifecycle()

    Surface(
        color = Color(0xCC0D1318),
        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.16f)),
        shape = RoundedCornerShape(8.dp),
        modifier = modifier
            .widthIn(min = 240.dp, max = 360.dp)
            .testTag("playback_debug_overlay")
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            val decoderMode = "${tech.decoderAccelBadge} (${tech.activeDecoder.displayName})"
            val decoderName = tech.videoDecoderName.ifBlank { "-" }
            val fpsText = if (tech.fpsBadge.isNotBlank()) "${tech.fpsBadge} fps" else "-- fps"
            val resText = "${tech.resolutionBadge} @ $fpsText"
            val mimeText = "${tech.videoCodec.ifBlank { "-" }} / ${tech.audioCodec.ifBlank { "-" }}"
            val bufferText = "${tech.bufferStateLabel.ifBlank { status.label }} • ${tech.bufferedMs} ms"

            Text(
                text = "DIAGNOSTIK PEMUTAR",
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                color = AmberBright,
                fontWeight = FontWeight.Bold
            )
            DebugHudLine("Dekoder", "$decoderMode • $decoderName")
            DebugHudLine("MIME", mimeText)
            DebugHudLine("Video", "$resText • Drop: ${tech.droppedFrames}")
            DebugHudLine("Buffer", "$bufferText • ${tech.videoBitrateBadge}")
            if (tech.decoderFallbackReason.isNotBlank()) {
                DebugHudLine("Fallback", tech.decoderFallbackReason, highlight = AmberBright)
            }
        }
    }
}

@Composable
private fun DebugHudLine(
    label: String,
    value: String,
    highlight: Color = Color.White
) {
    Text(
        text = "$label: $value",
        style = MaterialTheme.typography.labelSmall.copy(
            fontFamily = FontFamily.Monospace,
            fontSize = 10.sp,
            lineHeight = 13.sp
        ),
        color = highlight,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis
    )
}
