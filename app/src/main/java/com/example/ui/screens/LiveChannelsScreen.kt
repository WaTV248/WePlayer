package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardDoubleArrowRight
import androidx.compose.material.icons.filled.AddCircleOutline
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.FiberManualRecord
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.LiveTv
import androidx.compose.material.icons.filled.Radio
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.model.AppSettings
import com.example.data.model.AspectRatioMode
import com.example.data.model.Channel
import com.example.data.model.EpgProgram
import com.example.player.ActiveRecordingState
import com.example.player.ManagedPlayerInstance
import com.example.ui.components.ChannelLogoBox
import com.example.ui.components.FocusableRowItem
import com.example.ui.components.UnifiedPlayerSurface
import com.example.ui.components.formatRelativeMinutes
import com.example.ui.components.formatTimeRange
import com.example.ui.theme.AmberBright
import com.example.ui.theme.CrimsonLive
import com.example.ui.theme.DividerSubtle
import com.example.ui.theme.SlateSurface
import com.example.ui.theme.SlateSurfaceElevated
import com.example.ui.theme.SteelBright
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary

@Composable
fun LiveChannelsScreen(
    isRadioScreen: Boolean,
    channels: List<Channel>,
    selectedChannel: Channel?,
    selectedCategory: String,
    settings: AppSettings,
    playerInstance: ManagedPlayerInstance,
    aspectRatioMode: AspectRatioMode,
    recordingState: ActiveRecordingState,
    currentProgramLookup: (Channel) -> EpgProgram?,
    upcomingLookup: (Channel) -> List<EpgProgram>,
    isChannelLocked: (Channel) -> Boolean,
    onSelectCategory: (String) -> Unit,
    onChannelClick: (Channel, Boolean) -> Unit,
    onToggleFavorite: (Channel) -> Unit,
    onToggleRecord: () -> Unit,
    onOpenProviders: () -> Unit
) {
    val useAmber = settings.visualStyle != com.example.data.model.VisualStylePreset.MARBLE_STEEL
    val accent = if (useAmber) AmberBright else SteelBright
    val techInfo by playerInstance.techInfo.collectAsStateWithLifecycle()

    val scopedChannels = remember(channels, isRadioScreen) {
        channels.filter { it.isRadio == isRadioScreen }
    }

    val categories = remember(scopedChannels) {
        val groups = scopedChannels.map { it.groupTitle }.distinct().sorted()
        listOf("Semua", "Favorit") + groups
    }

    val visibleChannels = remember(scopedChannels, selectedCategory) {
        when (selectedCategory) {
            "Semua" -> scopedChannels
            "Favorit" -> scopedChannels.filter { it.isFavorite }
            else -> scopedChannels.filter { it.groupTitle == selectedCategory }
        }
    }

    val previewChannel = selectedChannel?.takeIf { it.isRadio == isRadioScreen }
        ?: visibleChannels.firstOrNull()

    if (scopedChannels.isEmpty()) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .navigationBarsPadding()
                .padding(24.dp),
            contentAlignment = Alignment.Center
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(
                    imageVector = if (isRadioScreen) Icons.Default.Radio else Icons.Default.LiveTv,
                    contentDescription = null,
                    tint = TextMuted,
                    modifier = Modifier.size(64.dp)
                )
                Spacer(Modifier.height(12.dp))
                Text(
                    text = if (isRadioScreen) "Belum ada stasiun radio" else "Belum ada saluran televisi",
                    style = MaterialTheme.typography.titleLarge,
                    color = TextPrimary
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "Impor playlist M3U/M3U8 atau jalankan IPTV Blind Search melalui menu Pengaturan -> Pemberi.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextSecondary
                )
                Spacer(Modifier.height(16.dp))
                Button(
                    onClick = onOpenProviders,
                    colors = ButtonDefaults.buttonColors(containerColor = accent),
                    modifier = Modifier.testTag("empty_open_providers")
                ) {
                    Icon(Icons.Default.AddCircleOutline, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Tambah Penyedia M3U", color = Color(0xFF0E141B), fontWeight = FontWeight.Bold)
                }
            }
        }
        return
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .navigationBarsPadding()
    ) {
        val isSplitLayout = maxWidth >= 680.dp

        if (isSplitLayout) {
            // TV & Landscape split view matching reference screenshot
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(18.dp)
            ) {
                Column(
                    modifier = Modifier
                        .weight(0.56f)
                        .fillMaxHeight()
                ) {
                    CategoryFilterStrip(
                        categories = categories,
                        selectedCategory = selectedCategory,
                        accent = accent,
                        onSelectCategory = onSelectCategory
                    )
                    Spacer(Modifier.height(8.dp))
                    ChannelListColumn(
                        channels = visibleChannels,
                        activeChannelId = previewChannel?.id,
                        settings = settings,
                        useAmber = useAmber,
                        currentProgramLookup = currentProgramLookup,
                        isChannelLocked = isChannelLocked,
                        onChannelClick = { ch ->
                            val isSame = selectedChannel?.id == ch.id
                            onChannelClick(ch, isSame)
                        }
                    )
                }

                Column(
                    modifier = Modifier
                        .weight(0.44f)
                        .fillMaxHeight()
                ) {
                    PreviewAndEpgPane(
                        previewChannel = previewChannel,
                        playerInstance = playerInstance,
                        aspectRatioMode = aspectRatioMode,
                        settings = settings,
                        accent = accent,
                        techBadge = "${techInfo.resolutionBadge} • V:${techInfo.videoBitrateBadge} • A:${techInfo.audioBitrateBadge} • ${techInfo.activeDecoder.displayName}",
                        currentProgram = previewChannel?.let { currentProgramLookup(it) },
                        upcomingPrograms = previewChannel?.let { upcomingLookup(it) }.orEmpty(),
                        recordingState = recordingState,
                        onOpenFullscreen = {
                            previewChannel?.let { onChannelClick(it, true) }
                        },
                        onToggleFavorite = {
                            previewChannel?.let(onToggleFavorite)
                        },
                        onToggleRecord = onToggleRecord
                    )
                }
            }
        } else {
            // Smartphone portrait layout
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 12.dp, vertical = 8.dp)
            ) {
                if (previewChannel != null) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(16f / 9f)
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { onChannelClick(previewChannel, true) }
                    ) {
                        UnifiedPlayerSurface(
                            playerInstance = playerInstance,
                            channel = previewChannel,
                            aspectRatioMode = aspectRatioMode,
                            showWhiteLogoBox = settings.showWhiteLogoBox,
                            enableOnlineLogoFallback = settings.enableOnlineLogoFallback,
                            modifier = Modifier.fillMaxSize()
                        )
                        Surface(
                            color = Color.Black.copy(alpha = 0.55f),
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .padding(8.dp)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    Icons.Default.Fullscreen,
                                    contentDescription = "Layar penuh",
                                    tint = Color.White,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(Modifier.width(4.dp))
                                Text("Layar Penuh", style = MaterialTheme.typography.labelSmall, color = Color.White)
                            }
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                }

                CategoryFilterStrip(
                    categories = categories,
                    selectedCategory = selectedCategory,
                    accent = accent,
                    onSelectCategory = onSelectCategory
                )
                Spacer(Modifier.height(6.dp))
                ChannelListColumn(
                    channels = visibleChannels,
                    activeChannelId = previewChannel?.id,
                    settings = settings,
                    useAmber = useAmber,
                    currentProgramLookup = currentProgramLookup,
                    isChannelLocked = isChannelLocked,
                    onChannelClick = { ch -> onChannelClick(ch, true) }
                )
            }
        }
    }
}

@Composable
private fun CategoryFilterStrip(
    categories: List<String>,
    selectedCategory: String,
    accent: Color,
    onSelectCategory: (String) -> Unit
) {
    LazyRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        items(categories) { category ->
            val selected = category == selectedCategory
            FilterChip(
                selected = selected,
                onClick = { onSelectCategory(category) },
                label = {
                    Text(
                        text = category,
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1
                    )
                },
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = accent.copy(alpha = 0.25f),
                    selectedLabelColor = accent,
                    containerColor = SlateSurface.copy(alpha = 0.65f),
                    labelColor = TextSecondary
                )
            )
        }
    }
}

@Composable
private fun ChannelListColumn(
    channels: List<Channel>,
    activeChannelId: String?,
    settings: AppSettings,
    useAmber: Boolean,
    currentProgramLookup: (Channel) -> EpgProgram?,
    isChannelLocked: (Channel) -> Boolean,
    onChannelClick: (Channel) -> Unit
) {
    LazyColumn(
        verticalArrangement = Arrangement.spacedBy(4.dp),
        contentPadding = PaddingValues(bottom = 16.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        items(channels, key = { it.id }) { channel ->
            val currentProg = currentProgramLookup(channel)
            val locked = isChannelLocked(channel)
            val now = System.currentTimeMillis()
            val progress = currentProg?.progressFraction(now) ?: 0f

            FocusableRowItem(
                selected = channel.id == activeChannelId,
                useAmberAccent = useAmber,
                onClick = { onChannelClick(channel) },
                testTag = "channel_row_${channel.channelNumber}"
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        ChannelLogoBox(
                            channel = channel,
                            showWhiteBox = settings.showWhiteLogoBox,
                            showChannelNumber = settings.showChannelNumbers,
                            enableOnlineFallback = settings.enableOnlineLogoFallback,
                            isLocked = locked,
                            width = 76.dp,
                            height = 60.dp
                        )
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = channel.name,
                                style = MaterialTheme.typography.titleMedium,
                                color = TextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Spacer(Modifier.height(2.dp))
                            Text(
                                text = if (currentProg != null) {
                                    "${formatTimeRange(currentProg.startTimeMs, currentProg.endTimeMs)} • ${currentProg.title}"
                                } else {
                                    "Jadwal program tidak tersedia"
                                },
                                style = MaterialTheme.typography.bodyLarge,
                                color = TextSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (currentProg != null) {
                                Spacer(Modifier.height(4.dp))
                                LinearProgressIndicator(
                                    progress = { progress },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(3.dp)
                                        .clip(RoundedCornerShape(2.dp)),
                                    color = if (useAmber) AmberBright else SteelBright,
                                    trackColor = Color.White.copy(alpha = 0.15f)
                                )
                            }
                        }
                        Spacer(Modifier.width(8.dp))
                        Column(horizontalAlignment = Alignment.End) {
                            if (currentProg != null) {
                                Text(
                                    text = formatTimeRange(currentProg.startTimeMs, currentProg.endTimeMs),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = TextSecondary
                                )
                            }
                            Icon(
                                imageVector = Icons.Filled.KeyboardDoubleArrowRight,
                                contentDescription = null,
                                tint = TextMuted,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                    HorizontalDivider(color = DividerSubtle, thickness = 0.5.dp)
                }
            }
        }
    }
}

@Composable
private fun PreviewAndEpgPane(
    previewChannel: Channel?,
    playerInstance: ManagedPlayerInstance,
    aspectRatioMode: AspectRatioMode,
    settings: AppSettings,
    accent: Color,
    techBadge: String,
    currentProgram: EpgProgram?,
    upcomingPrograms: List<EpgProgram>,
    recordingState: ActiveRecordingState,
    onOpenFullscreen: () -> Unit,
    onToggleFavorite: () -> Unit,
    onToggleRecord: () -> Unit
) {
    Column(modifier = Modifier.fillMaxSize()) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .clip(RoundedCornerShape(8.dp))
                .clickable(onClick = onOpenFullscreen)
                .testTag("preview_video_box")
        ) {
            UnifiedPlayerSurface(
                playerInstance = playerInstance,
                channel = previewChannel,
                aspectRatioMode = aspectRatioMode,
                showWhiteLogoBox = settings.showWhiteLogoBox,
                enableOnlineLogoFallback = settings.enableOnlineLogoFallback,
                modifier = Modifier.fillMaxSize()
            )
            if (previewChannel != null) {
                Surface(
                    color = Color.Black.copy(alpha = 0.6f),
                    shape = RoundedCornerShape(6.dp),
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(8.dp)
                ) {
                    Text(
                        text = techBadge,
                        style = MaterialTheme.typography.labelSmall,
                        color = TextPrimary,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }
        }

        Spacer(Modifier.height(10.dp))

        if (previewChannel != null) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Button(
                    onClick = onOpenFullscreen,
                    colors = ButtonDefaults.buttonColors(containerColor = accent),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("open_fullscreen_button")
                ) {
                    Icon(Icons.Default.Fullscreen, contentDescription = null, tint = Color(0xFF0E141B), modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Layar Penuh", color = Color(0xFF0E141B), fontWeight = FontWeight.Bold)
                }
                OutlinedButton(
                    onClick = onToggleRecord,
                    modifier = Modifier.testTag("preview_record_button")
                ) {
                    Icon(
                        Icons.Default.FiberManualRecord,
                        contentDescription = "Rekam",
                        tint = if (recordingState.isRecording) CrimsonLive else TextSecondary,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(if (recordingState.isRecording) "Stop" else "Rekam", color = TextPrimary)
                }
                IconButton(onClick = onToggleFavorite) {
                    Icon(
                        imageVector = if (previewChannel.isFavorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                        contentDescription = "Favorit",
                        tint = if (previewChannel.isFavorite) AmberBright else TextSecondary
                    )
                }
            }

            Spacer(Modifier.height(10.dp))

            Surface(
                color = SlateSurface.copy(alpha = 0.72f),
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Text(
                        text = previewChannel.name,
                        style = MaterialTheme.typography.labelMedium,
                        color = accent
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = currentProgram?.title ?: "Siaran Langsung • ${previewChannel.groupTitle}",
                        style = MaterialTheme.typography.titleMedium,
                        color = TextPrimary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (!currentProgram?.description.isNullOrBlank()) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = currentProgram?.description.orEmpty(),
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextSecondary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            Spacer(Modifier.height(8.dp))

            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier.weight(1f)
            ) {
                items(upcomingPrograms) { prog ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(SlateSurfaceElevated.copy(alpha = 0.45f), RoundedCornerShape(6.dp))
                            .padding(horizontal = 10.dp, vertical = 7.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = java.text.SimpleDateFormat("HH:mm", java.util.Locale.getDefault())
                                .format(java.util.Date(prog.startTimeMs)),
                            style = MaterialTheme.typography.labelMedium,
                            color = TextSecondary
                        )
                        Spacer(Modifier.width(10.dp))
                        Text(
                            text = prog.title,
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = formatRelativeMinutes(prog.startTimeMs),
                            style = MaterialTheme.typography.labelSmall,
                            color = TextMuted
                        )
                    }
                }
            }
        }
    }
}
