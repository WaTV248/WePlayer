package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddCircleOutline
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.KeyboardDoubleArrowRight
import androidx.compose.material.icons.filled.LiveTv
import androidx.compose.material.icons.filled.Radio
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedIconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.model.AppSettings
import com.example.data.model.Channel
import com.example.data.model.EpgProgram
import com.example.data.model.VisualStylePreset
import com.example.ui.components.ChannelLogoBox
import com.example.ui.components.FocusableRowItem
import com.example.ui.components.formatRelativeMinutes
import com.example.ui.components.formatTimeRange
import com.example.ui.theme.AmberBright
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
    providerNames: Map<Long, String>,
    selectedChannel: Channel?,
    selectedCategory: String,
    settings: AppSettings,
    currentProgramLookup: (Channel) -> EpgProgram?,
    upcomingLookup: (Channel) -> List<EpgProgram>,
    isChannelLocked: (Channel) -> Boolean,
    onSelectCategory: (String) -> Unit,
    onChannelClick: (Channel) -> Unit,
    onOpenSchedule: (Channel) -> Unit,
    onToggleFavorite: (Channel) -> Unit,
    onOpenProviders: () -> Unit
) {
    val useAmber = settings.visualStyle != VisualStylePreset.MARBLE_STEEL
    val accent = if (useAmber) AmberBright else SteelBright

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

    var inspectedChannelId by remember(isRadioScreen) {
        mutableStateOf(selectedChannel?.takeIf { it.isRadio == isRadioScreen }?.id)
    }
    LaunchedEffect(selectedChannel?.id, isRadioScreen) {
        val scopedSelected = selectedChannel?.takeIf { it.isRadio == isRadioScreen }
        if (scopedSelected != null) {
            inspectedChannelId = scopedSelected.id
        }
    }
    val inspectedChannel = remember(visibleChannels, inspectedChannelId, selectedChannel) {
        visibleChannels.firstOrNull { it.id == inspectedChannelId }
            ?: selectedChannel?.takeIf { it.isRadio == isRadioScreen }
            ?: visibleChannels.firstOrNull()
    }
    val listState = rememberLazyListState()
    LaunchedEffect(selectedChannel?.id, selectedCategory, isRadioScreen, visibleChannels.size) {
        val targetId = selectedChannel?.takeIf { it.isRadio == isRadioScreen }?.id ?: inspectedChannelId
        if (!targetId.isNullOrBlank()) {
            val idx = visibleChannels.indexOfFirst { it.id == targetId }
            if (idx >= 0) {
                listState.scrollToItem(idx)
            }
        }
    }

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
                    text = "Impor playlist atau jalankan IPTV Blind Search melalui menu Pengaturan -> Pemberi.",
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
                    Text("Tambah Penyedia", color = Color(0xFF0E141B), fontWeight = FontWeight.Bold)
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
        val isSplitLayout = maxWidth >= 560.dp || (maxWidth > maxHeight && maxWidth >= 480.dp)

        if (isSplitLayout) {
            // TV & Landscape split view WITHOUT video screen (Spec #3)
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(18.dp)
            ) {
                Column(
                    modifier = Modifier
                        .weight(0.58f)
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
                        listState = listState,
                        channels = visibleChannels,
                        providerNames = providerNames,
                        activeChannelId = inspectedChannel?.id,
                        settings = settings,
                        useAmber = useAmber,
                        currentProgramLookup = currentProgramLookup,
                        isChannelLocked = isChannelLocked,
                        onChannelClick = { ch ->
                            if (inspectedChannel?.id == ch.id) {
                                onChannelClick(ch)
                            } else {
                                inspectedChannelId = ch.id
                            }
                        }
                    )
                }

                Column(
                    modifier = Modifier
                        .weight(0.42f)
                        .fillMaxHeight()
                ) {
                    ChannelScheduleSummaryPane(
                        channel = inspectedChannel,
                        providerName = inspectedChannel?.let { providerNames[it.providerId].orEmpty() }.orEmpty(),
                        settings = settings,
                        accent = accent,
                        currentProgram = inspectedChannel?.let { currentProgramLookup(it) },
                        upcomingPrograms = inspectedChannel?.let { upcomingLookup(it) }.orEmpty(),
                        onOpenFullscreen = {
                            inspectedChannel?.let(onChannelClick)
                        },
                        onOpenSchedule = {
                            inspectedChannel?.let(onOpenSchedule)
                        },
                        onToggleFavorite = {
                            inspectedChannel?.let(onToggleFavorite)
                        }
                    )
                }
            }
        } else {
            // Portrait layout directly displaying channel list without preview player screen (Spec #3)
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 12.dp, vertical = 8.dp)
            ) {
                CategoryFilterStrip(
                    categories = categories,
                    selectedCategory = selectedCategory,
                    accent = accent,
                    onSelectCategory = onSelectCategory
                )
                Spacer(Modifier.height(6.dp))
                ChannelListColumn(
                    listState = listState,
                    channels = visibleChannels,
                    providerNames = providerNames,
                    activeChannelId = inspectedChannel?.id,
                    settings = settings,
                    useAmber = useAmber,
                    currentProgramLookup = currentProgramLookup,
                    isChannelLocked = isChannelLocked,
                    onChannelClick = onChannelClick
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
    listState: LazyListState,
    channels: List<Channel>,
    providerNames: Map<Long, String>,
    activeChannelId: String?,
    settings: AppSettings,
    useAmber: Boolean,
    currentProgramLookup: (Channel) -> EpgProgram?,
    isChannelLocked: (Channel) -> Boolean,
    onChannelClick: (Channel) -> Unit
) {
    LazyColumn(
        state = listState,
        verticalArrangement = Arrangement.spacedBy(2.dp),
        contentPadding = PaddingValues(bottom = 16.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        items(channels, key = { it.id }) { channel ->
            val currentProg = currentProgramLookup(channel)
            val locked = isChannelLocked(channel)
            val now = System.currentTimeMillis()
            val progress = currentProg?.progressFraction(now) ?: 0f
            val providerSource = providerNames[channel.providerId].orEmpty()
            val episodeDetail = currentProg?.episodeListLine.orEmpty()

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
                            .padding(horizontal = 8.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        ChannelLogoBox(
                            channel = channel,
                            showWhiteBox = settings.showWhiteLogoBox,
                            showChannelNumber = settings.showChannelNumbers,
                            enableOnlineFallback = settings.enableOnlineLogoFallback,
                            isLocked = locked,
                            width = 74.dp,
                            height = 56.dp
                        )
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = channel.name,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = TextSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false)
                                )
                                if (providerSource.isNotBlank()) {
                                    Text(
                                        text = providerSource,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (useAmber) AmberBright else SteelBright,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier
                                            .background(SlateSurfaceElevated.copy(alpha = 0.75f), RoundedCornerShape(4.dp))
                                            .padding(horizontal = 5.dp, vertical = 1.dp)
                                    )
                                }
                            }
                            Text(
                                text = currentProg?.title ?: "Tidak Ada Informasi",
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = TextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (episodeDetail.isNotBlank()) {
                                Text(
                                    text = episodeDetail,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = TextSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            if (currentProg != null) {
                                Spacer(Modifier.height(5.dp))
                                LinearProgressIndicator(
                                    progress = { progress },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(2.5.dp)
                                        .clip(RoundedCornerShape(2.dp)),
                                    color = Color.White.copy(alpha = 0.75f),
                                    trackColor = Color.White.copy(alpha = 0.16f)
                                )
                            }
                        }
                        Spacer(Modifier.width(10.dp))
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            if (currentProg != null) {
                                Text(
                                    text = formatTimeRange(currentProg.startTimeMs, currentProg.endTimeMs),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = TextSecondary,
                                    maxLines = 1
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
                    HorizontalDivider(color = DividerSubtle.copy(alpha = 0.4f), thickness = 0.5.dp)
                }
            }
        }
    }
}

@Composable
private fun ChannelScheduleSummaryPane(
    channel: Channel?,
    providerName: String,
    settings: AppSettings,
    accent: Color,
    currentProgram: EpgProgram?,
    upcomingPrograms: List<EpgProgram>,
    onOpenFullscreen: () -> Unit,
    onOpenSchedule: () -> Unit,
    onToggleFavorite: () -> Unit
) {
    if (channel == null) return
    Column(modifier = Modifier.fillMaxSize()) {
        Surface(
            color = SlateSurface.copy(alpha = 0.78f),
            shape = RoundedCornerShape(10.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                ChannelLogoBox(
                    channel = channel,
                    showWhiteBox = settings.showWhiteLogoBox,
                    showChannelNumber = settings.showChannelNumbers,
                    enableOnlineFallback = settings.enableOnlineLogoFallback,
                    width = 88.dp,
                    height = 68.dp
                )
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = channel.name,
                        style = MaterialTheme.typography.titleLarge,
                        color = TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = buildString {
                            append(channel.groupTitle)
                            if (providerName.isNotBlank()) append(" • $providerName")
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = accent,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = currentProgram?.title ?: "Tidak Ada Informasi",
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextSecondary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        Spacer(Modifier.height(10.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            FilledIconButton(
                onClick = onOpenFullscreen,
                colors = IconButtonDefaults.filledIconButtonColors(
                    containerColor = accent,
                    contentColor = Color(0xFF0E141B)
                ),
                modifier = Modifier.testTag("open_fullscreen_button")
            ) {
                Icon(
                    imageVector = Icons.Default.Fullscreen,
                    contentDescription = "Putar Layar Penuh",
                    modifier = Modifier.size(24.dp)
                )
            }
            OutlinedIconButton(
                onClick = onOpenSchedule,
                border = BorderStroke(1.dp, DividerSubtle),
                colors = IconButtonDefaults.outlinedIconButtonColors(contentColor = TextPrimary),
                modifier = Modifier.testTag("open_schedule_button")
            ) {
                Icon(
                    imageVector = Icons.Default.CalendarMonth,
                    contentDescription = "Jadwal",
                    modifier = Modifier.size(22.dp)
                )
            }
            IconButton(onClick = onToggleFavorite) {
                Icon(
                    imageVector = if (channel.isFavorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                    contentDescription = "Favorit",
                    tint = if (channel.isFavorite) AmberBright else TextSecondary
                )
            }
        }

        Spacer(Modifier.height(10.dp))

        Text(
            text = "Jadwal Acara Saluran Ini",
            style = MaterialTheme.typography.titleMedium,
            color = accent
        )
        Spacer(Modifier.height(6.dp))

        if (upcomingPrograms.isEmpty()) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .background(SlateSurfaceElevated.copy(alpha = 0.35f), RoundedCornerShape(8.dp)),
                contentAlignment = Alignment.Center
            ) {
                Text("Tidak Ada Informasi", style = MaterialTheme.typography.bodyMedium, color = TextSecondary)
            }
        } else {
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
