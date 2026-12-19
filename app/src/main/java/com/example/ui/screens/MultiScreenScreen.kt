package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.VolumeOff
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.model.AppSettings
import com.example.data.model.AspectRatioMode
import com.example.data.model.AudioChannelMode
import com.example.data.model.Channel
import com.example.data.model.DeinterlaceMode
import com.example.data.model.VisualStylePreset
import com.example.player.ManagedPlayerInstance
import com.example.ui.MultiScreenLayout
import com.example.ui.MultiScreenSlotState
import com.example.ui.components.ChannelLogoBox
import com.example.ui.components.WithSafeTextToolbar
import com.example.ui.components.UnifiedPlayerSurface
import com.example.ui.theme.AmberBright
import com.example.ui.theme.AmberFocus
import com.example.ui.theme.SlateCanvas
import com.example.ui.theme.SlateSurface
import com.example.ui.theme.SteelBright
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import kotlinx.coroutines.delay
import kotlin.math.ceil

@Composable
fun MultiScreenScreen(
    layout: MultiScreenLayout,
    slots: List<MultiScreenSlotState>,
    players: List<ManagedPlayerInstance>,
    allChannels: List<Channel>,
    settings: AppSettings,
    onBack: () -> Unit,
    onSelectLayout: (MultiScreenLayout) -> Unit,
    onAssignChannel: (Int, Channel) -> Unit,
    onAddNextChannel: (Channel) -> Unit,
    onToggleMute: (Int) -> Unit,
    onSetAudioMode: (Int, AudioChannelMode) -> Unit,
    onClearSlot: (Int) -> Unit,
    onExpandFullscreen: (Channel) -> Unit
) {
    val accent = if (settings.visualStyle != VisualStylePreset.MARBLE_STEEL) {
        AmberBright
    } else SteelBright

    var pickingChannelForSlot by remember { mutableStateOf<Int?>(null) }
    var formatDialogSlot by remember { mutableStateOf<Int?>(null) }
    var showOverlay by remember { mutableStateOf(true) }
    var interactionNonce by remember { mutableIntStateOf(0) }

    fun touchOverlay() {
        showOverlay = true
        interactionNonce++
    }

    // Spec #5: Hide Multi-Screen OSD & channel names automatically after 5 seconds
    LaunchedEffect(showOverlay, interactionNonce, pickingChannelForSlot, formatDialogSlot) {
        if (showOverlay && pickingChannelForSlot == null && formatDialogSlot == null) {
            delay(5000L)
            showOverlay = false
        }
    }

    val activeSlots = remember(slots) { slots.filter { it.channel != null } }

    // Determine visible slot indices and dynamic mosaic columns/rows (Spec #6)
    val displayedIndices: List<Int> = remember(layout, slots) {
        if (layout == MultiScreenLayout.AUTO) {
            val activeIds = slots.filter { it.channel != null }.map { it.slotIndex }
            if (activeIds.isEmpty()) listOf(0, 1, 2, 3) else activeIds
        } else {
            (0 until layout.slotCount).toList()
        }
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .navigationBarsPadding()
            .onPreviewKeyEvent {
                touchOverlay()
                false
            }
            .clickable { touchOverlay() }
            .testTag("multiscreen_fullscreen_root")
    ) {
        val count = displayedIndices.size.coerceIn(1, 9)
        val columns = when {
            count <= 1 -> 1
            count == 2 -> if (maxWidth >= 500.dp) 2 else 1
            count <= 4 -> 2
            else -> if (maxWidth >= 560.dp) 3 else 2
        }
        val rows = ceil(count / columns.toFloat()).toInt().coerceAtLeast(1)

        // Full-screen responsive 16:9 mosaic tailored dynamically to active channel count
        val gap = 4.dp
        val availW = (maxWidth - gap * (columns + 1)).coerceAtLeast(120.dp)
        val availH = (maxHeight - gap * (rows + 1)).coerceAtLeast(90.dp)
        val tileWByWidth = availW / columns
        val tileWByHeight = (availH / rows) * (16f / 9f)
        val tileW = minOf(tileWByWidth, tileWByHeight)
        val tileH = tileW * (9f / 16f)

        Column(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            for (r in 0 until rows) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(gap, Alignment.CenterHorizontally),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(vertical = gap / 2)
                ) {
                    for (c in 0 until columns) {
                        val pos = r * columns + c
                        if (pos < displayedIndices.size) {
                            val slotIdx = displayedIndices[pos]
                            MultiScreenTile(
                                slot = slots[slotIdx],
                                player = players[slotIdx],
                                settings = settings,
                                accent = accent,
                                showOverlay = showOverlay || slots[slotIdx].channel == null,
                                onInteraction = { touchOverlay() },
                                onPickChannel = {
                                    touchOverlay()
                                    pickingChannelForSlot = slotIdx
                                },
                                onOpenFormats = {
                                    touchOverlay()
                                    formatDialogSlot = slotIdx
                                },
                                onToggleMute = {
                                    touchOverlay()
                                    onToggleMute(slotIdx)
                                },
                                onClear = {
                                    touchOverlay()
                                    onClearSlot(slotIdx)
                                },
                                onExpand = {
                                    slots[slotIdx].channel?.let(onExpandFullscreen)
                                },
                                modifier = Modifier
                                    .width(tileW)
                                    .height(tileH)
                            )
                        }
                    }
                }
            }
        }

        // Auto-hiding top floating OSD bar (Spec #5)
        AnimatedVisibility(
            visible = showOverlay,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
        ) {
            Surface(
                color = SlateCanvas.copy(alpha = 0.84f),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("multiscreen_back_button")
                    ) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Kembali", tint = TextPrimary)
                    }
                    Text(
                        text = "Multi Layar (${activeSlots.size}/9)",
                        style = MaterialTheme.typography.titleMedium,
                        color = TextPrimary
                    )
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        items(MultiScreenLayout.entries) { option ->
                            FilterChip(
                                selected = layout == option,
                                onClick = {
                                    touchOverlay()
                                    onSelectLayout(option)
                                },
                                label = { Text(option.label, maxLines = 1) },
                                modifier = Modifier.testTag("multiscreen_layout_${option.slotCount}")
                            )
                        }
                    }
                    if (activeSlots.size < 9) {
                        FilterChip(
                            selected = false,
                            onClick = {
                                touchOverlay()
                                pickingChannelForSlot = -1
                            },
                            leadingIcon = { Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp)) },
                            label = { Text("Tambah Saluran", maxLines = 1) },
                            modifier = Modifier.testTag("multiscreen_add_channel_btn")
                        )
                    }
                }
            }
        }
    }

    // Channel picker dialog (-1 means append to next empty slot)
    pickingChannelForSlot?.let { slotIdx ->
        var channelQuery by remember(slotIdx) { mutableStateOf("") }
        val filteredChannels = remember(allChannels, channelQuery) {
            val q = channelQuery.trim()
            if (q.isBlank()) allChannels
            else allChannels.filter { ch ->
                ch.name.contains(q, ignoreCase = true) ||
                    ch.groupTitle.contains(q, ignoreCase = true) ||
                    ch.channelNumberRaw.contains(q, ignoreCase = true)
            }
        }
        AlertDialog(
            onDismissRequest = { pickingChannelForSlot = null },
            title = {
                Text(
                    if (slotIdx < 0) "Tambah Saluran ke Multi Layar"
                    else "Pilih Saluran — Layar ${slotIdx + 1}"
                )
            },
            text = {
                if (allChannels.isEmpty()) {
                    Text("Belum ada saluran tersedia. Tambahkan playlist di Pengaturan -> Pemberi.")
                } else {
                    WithSafeTextToolbar {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = channelQuery,
                            onValueChange = { channelQuery = it },
                            placeholder = { Text("Cari saluran, nomor CH, atau grup") },
                            singleLine = true,
                            leadingIcon = {
                                Icon(Icons.Default.Search, contentDescription = null, tint = TextSecondary)
                            },
                            trailingIcon = {
                                if (channelQuery.isNotBlank()) {
                                    IconButton(onClick = { channelQuery = "" }) {
                                        Icon(Icons.Default.Close, contentDescription = "Hapus pencarian", tint = TextSecondary)
                                    }
                                }
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("multiscreen_channel_search_input")
                        )

                        if (filteredChannels.isEmpty()) {
                            Text(
                                text = "Tidak ada saluran yang cocok dengan \"$channelQuery\"",
                                style = MaterialTheme.typography.bodyMedium,
                                color = TextSecondary,
                                modifier = Modifier.padding(vertical = 12.dp)
                            )
                        } else {
                            LazyColumn(
                                modifier = Modifier.heightIn(min = 120.dp, max = 230.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                items(filteredChannels, key = { it.id }) { ch ->
                                    var focused by remember { mutableStateOf(false) }
                                    Surface(
                                        color = if (focused) AmberFocus.copy(alpha = 0.65f) else Color.Transparent,
                                        border = if (focused) BorderStroke(1.5.dp, accent) else null,
                                        shape = RoundedCornerShape(6.dp),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .onFocusChanged { focused = it.isFocused }
                                            .focusable()
                                            .clickable {
                                                if (slotIdx < 0) onAddNextChannel(ch)
                                                else onAssignChannel(slotIdx, ch)
                                                pickingChannelForSlot = null
                                                touchOverlay()
                                            }
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(vertical = 6.dp, horizontal = 6.dp),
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
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { pickingChannelForSlot = null }) {
                    Text("Tutup")
                }
            }
        )
    }

    // Video & Audio format picker dialog per slot
    formatDialogSlot?.let { slotIdx ->
        val player = players[slotIdx]
        val slotState = slots[slotIdx]
        val videoTracks by player.videoTracks.collectAsStateWithLifecycle()
        val audioTracks by player.audioTracks.collectAsStateWithLifecycle()

        AlertDialog(
            onDismissRequest = { formatDialogSlot = null },
            title = { Text("Format Video & Audio — Layar ${slotIdx + 1}") },
            text = {
                LazyColumn(
                    modifier = Modifier.heightIn(min = 120.dp, max = 210.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    item {
                        Text(
                            text = "Format Video (${videoTracks.size})",
                            style = MaterialTheme.typography.titleMedium,
                            color = accent
                        )
                    }
                    if (videoTracks.isEmpty()) {
                        item {
                            Text("Otomatis / Belum terdeteksi", style = MaterialTheme.typography.bodyMedium, color = TextSecondary)
                        }
                    } else {
                        item {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { player.selectVideoTrack(null) }
                            ) {
                                RadioButton(
                                    selected = videoTracks.none { it.isSelected },
                                    onClick = { player.selectVideoTrack(null) }
                                )
                                Text("Otomatis (Adaptif)")
                            }
                        }
                        items(videoTracks) { track ->
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { player.selectVideoTrack(track) }
                            ) {
                                RadioButton(
                                    selected = track.isSelected,
                                    onClick = { player.selectVideoTrack(track) }
                                )
                                Text(track.label, style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                    }

                    item {
                        HorizontalDivider(modifier = Modifier.padding(vertical = 6.dp))
                        Text(
                            text = "Format Audio (${audioTracks.size})",
                            style = MaterialTheme.typography.titleMedium,
                            color = accent
                        )
                    }
                    if (audioTracks.isEmpty()) {
                        item {
                            Text("Trek audio default", style = MaterialTheme.typography.bodyMedium, color = TextSecondary)
                        }
                    } else {
                        items(audioTracks) { track ->
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { player.selectAudioTrack(track) }
                            ) {
                                RadioButton(
                                    selected = track.isSelected,
                                    onClick = { player.selectAudioTrack(track) }
                                )
                                Text(
                                    track.displayLabel,
                                    style = MaterialTheme.typography.bodyMedium
                                )
                            }
                        }
                    }

                    item {
                        HorizontalDivider(modifier = Modifier.padding(vertical = 6.dp))
                        Text(
                            text = "Saluran Audio Dwibahasa",
                            style = MaterialTheme.typography.titleMedium,
                            color = accent
                        )
                    }
                    items(AudioChannelMode.entries) { mode ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onSetAudioMode(slotIdx, mode) }
                        ) {
                            RadioButton(
                                selected = slotState.audioMode == mode,
                                onClick = { onSetAudioMode(slotIdx, mode) }
                            )
                            Text(mode.label, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { formatDialogSlot = null }) {
                    Text("Selesai")
                }
            }
        )
    }
}

@Composable
private fun MultiScreenTile(
    slot: MultiScreenSlotState,
    player: ManagedPlayerInstance,
    settings: AppSettings,
    accent: Color,
    showOverlay: Boolean,
    onInteraction: () -> Unit,
    onPickChannel: () -> Unit,
    onOpenFormats: () -> Unit,
    onToggleMute: () -> Unit,
    onClear: () -> Unit,
    onExpand: () -> Unit,
    modifier: Modifier = Modifier
) {
    val tech by player.techInfo.collectAsStateWithLifecycle()
    val ch = slot.channel
    var focused by remember { mutableStateOf(false) }

    Surface(
        modifier = modifier
            .onFocusChanged {
                focused = it.isFocused
                if (it.isFocused) onInteraction()
            }
            .focusable()
            .clickable { onInteraction() },
        color = SlateSurface,
        shape = RoundedCornerShape(6.dp),
        border = when {
            focused -> BorderStroke(2.5.dp, accent)
            !slot.isMuted && ch != null -> BorderStroke(1.5.dp, accent.copy(alpha = 0.7f))
            else -> BorderStroke(1.dp, Color.White.copy(alpha = 0.14f))
        }
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            if (ch == null) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .clickable(onClick = onPickChannel)
                        .testTag("multiscreen_empty_slot_${slot.slotIndex}"),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.Add,
                        contentDescription = "Tambah saluran",
                        tint = accent,
                        modifier = Modifier.size(34.dp)
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "Layar ${slot.slotIndex + 1} • Pilih Saluran",
                        style = MaterialTheme.typography.labelLarge,
                        color = TextSecondary
                    )
                }
            } else {
                UnifiedPlayerSurface(
                    playerInstance = player,
                    channel = ch,
                    aspectRatioMode = AspectRatioMode.RATIO_16_9,
                    showWhiteLogoBox = settings.showWhiteLogoBox,
                    enableOnlineLogoFallback = settings.enableOnlineLogoFallback,
                    deinterlaceMode = DeinterlaceMode.OFF,
                    allowHardwareSurface = false,
                    modifier = Modifier.fillMaxSize()
                )

                // Spec #5: Channel name & OSD controls automatically hide after 5 seconds
                AnimatedVisibility(
                    visible = showOverlay,
                    enter = fadeIn(),
                    exit = fadeOut(),
                    modifier = Modifier.align(Alignment.TopStart)
                ) {
                    Surface(
                        color = SlateCanvas.copy(alpha = 0.76f),
                        shape = RoundedCornerShape(6.dp),
                        modifier = Modifier.padding(6.dp)
                    ) {
                        Text(
                            text = "${ch.displayNumberLabel} ${ch.name} • ${tech.resolutionBadge} • V:${tech.videoBitrateBadge} • A:${tech.audioBitrateBadge}",
                            style = MaterialTheme.typography.labelSmall,
                            color = TextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                }

                AnimatedVisibility(
                    visible = showOverlay,
                    enter = fadeIn(),
                    exit = fadeOut(),
                    modifier = Modifier.align(Alignment.BottomEnd)
                ) {
                    Row(
                        modifier = Modifier
                            .padding(6.dp)
                            .background(SlateCanvas.copy(alpha = 0.78f), RoundedCornerShape(8.dp))
                            .padding(horizontal = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(onClick = onToggleMute, modifier = Modifier.size(36.dp)) {
                            Icon(
                                imageVector = if (slot.isMuted) Icons.Default.VolumeOff else Icons.Default.VolumeUp,
                                contentDescription = "Audio",
                                tint = if (slot.isMuted) TextSecondary else accent,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        IconButton(
                            onClick = onOpenFormats,
                            modifier = Modifier
                                .size(36.dp)
                                .testTag("multiscreen_format_btn_${slot.slotIndex}")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Tune,
                                contentDescription = "Format Video & Audio",
                                tint = TextPrimary,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        IconButton(onClick = onPickChannel, modifier = Modifier.size(36.dp)) {
                            Icon(
                                imageVector = Icons.Default.Add,
                                contentDescription = "Ganti saluran",
                                tint = TextPrimary,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        IconButton(onClick = onExpand, modifier = Modifier.size(36.dp)) {
                            Icon(
                                imageVector = Icons.Default.Fullscreen,
                                contentDescription = "Layar penuh",
                                tint = TextPrimary,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        IconButton(onClick = onClear, modifier = Modifier.size(36.dp)) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = "Hapus layar",
                                tint = TextSecondary,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}
