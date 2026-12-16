package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.VolumeOff
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.model.AppSettings
import com.example.data.model.AspectRatioMode
import com.example.data.model.AudioChannelMode
import com.example.data.model.Channel
import com.example.player.ManagedPlayerInstance
import com.example.ui.MultiScreenLayout
import com.example.ui.MultiScreenSlotState
import com.example.ui.components.ChannelLogoBox
import com.example.ui.components.UnifiedPlayerSurface
import com.example.ui.theme.AmberBright
import com.example.ui.theme.SlateCanvas
import com.example.ui.theme.SlateSurface
import com.example.ui.theme.SteelBright
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary

@Composable
fun MultiScreenScreen(
    layout: MultiScreenLayout,
    slots: List<MultiScreenSlotState>,
    players: List<ManagedPlayerInstance>,
    allChannels: List<Channel>,
    settings: AppSettings,
    onSelectLayout: (MultiScreenLayout) -> Unit,
    onAssignChannel: (Int, Channel) -> Unit,
    onToggleMute: (Int) -> Unit,
    onSetAudioMode: (Int, AudioChannelMode) -> Unit,
    onClearSlot: (Int) -> Unit,
    onExpandFullscreen: (Channel) -> Unit
) {
    val accent = if (settings.visualStyle != com.example.data.model.VisualStylePreset.MARBLE_STEEL) {
        AmberBright
    } else SteelBright

    var pickingChannelForSlot by remember { mutableStateOf<Int?>(null) }
    var formatDialogSlot by remember { mutableStateOf<Int?>(null) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .navigationBarsPadding()
            .padding(horizontal = 12.dp, vertical = 8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = "Multi Layar",
                style = MaterialTheme.typography.headlineMedium,
                color = TextPrimary
            )
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.weight(1f)
            ) {
                items(MultiScreenLayout.entries) { option ->
                    FilterChip(
                        selected = layout == option,
                        onClick = { onSelectLayout(option) },
                        label = { Text(option.label, maxLines = 1) },
                        modifier = Modifier.testTag("multiscreen_layout_${option.slotCount}")
                    )
                }
            }
        }

        Spacer(Modifier.height(8.dp))

        BoxWithConstraints(modifier = Modifier.weight(1f)) {
            val isLandscapeOrWide = maxWidth >= 600.dp
            val visibleCount = layout.slotCount
            val columns = when (layout) {
                MultiScreenLayout.SINGLE -> 1
                MultiScreenLayout.DUAL -> if (isLandscapeOrWide) 2 else 1
                MultiScreenLayout.QUAD -> 2
                MultiScreenLayout.SIX -> if (isLandscapeOrWide) 3 else 2
                MultiScreenLayout.NINE -> if (isLandscapeOrWide) 3 else 2
            }

            if (visibleCount == 1) {
                val maxW = maxWidth
                val maxH = maxHeight
                val targetW = minOf(maxW, maxH * (16f / 9f))
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    MultiScreenTile(
                        slot = slots[0],
                        player = players[0],
                        settings = settings,
                        accent = accent,
                        onPickChannel = { pickingChannelForSlot = 0 },
                        onOpenFormats = { formatDialogSlot = 0 },
                        onToggleMute = { onToggleMute(0) },
                        onClear = { onClearSlot(0) },
                        onExpand = { slots[0].channel?.let(onExpandFullscreen) },
                        modifier = Modifier
                            .width(targetW)
                            .aspectRatio(16f / 9f)
                    )
                }
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(columns),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    items(visibleCount) { idx ->
                        MultiScreenTile(
                            slot = slots[idx],
                            player = players[idx],
                            settings = settings,
                            accent = accent,
                            onPickChannel = { pickingChannelForSlot = idx },
                            onOpenFormats = { formatDialogSlot = idx },
                            onToggleMute = { onToggleMute(idx) },
                            onClear = { onClearSlot(idx) },
                            onExpand = { slots[idx].channel?.let(onExpandFullscreen) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .aspectRatio(16f / 9f)
                        )
                    }
                }
            }
        }
    }

    // Channel picker dialog for selected tile
    pickingChannelForSlot?.let { slotIdx ->
        AlertDialog(
            onDismissRequest = { pickingChannelForSlot = null },
            title = { Text("Pilih Saluran — Layar ${slotIdx + 1}") },
            text = {
                if (allChannels.isEmpty()) {
                    Text("Belum ada saluran tersedia. Tambahkan playlist M3U di Pengaturan -> Pemberi.")
                } else {
                    LazyColumn(
                        modifier = Modifier.height(340.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        items(allChannels, key = { it.id }) { ch ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        onAssignChannel(slotIdx, ch)
                                        pickingChannelForSlot = null
                                    }
                                    .padding(vertical = 6.dp),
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
            },
            confirmButton = {
                TextButton(onClick = { pickingChannelForSlot = null }) {
                    Text("Tutup")
                }
            }
        )
    }

    // Video & Audio format picker dialog per slot (Prompt requirement #4!)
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
                    modifier = Modifier.height(360.dp),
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
    onPickChannel: () -> Unit,
    onOpenFormats: () -> Unit,
    onToggleMute: () -> Unit,
    onClear: () -> Unit,
    onExpand: () -> Unit,
    modifier: Modifier = Modifier
) {
    val tech by player.techInfo.collectAsStateWithLifecycle()
    val ch = slot.channel

    Surface(
        modifier = modifier,
        color = SlateSurface,
        shape = RoundedCornerShape(8.dp),
        border = BorderStroke(1.dp, if (!slot.isMuted && ch != null) accent else Color.White.copy(alpha = 0.14f))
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
                        modifier = Modifier.size(36.dp)
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "Layar ${slot.slotIndex + 1} • Pilih Saluran",
                        style = MaterialTheme.typography.titleMedium,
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
                    modifier = Modifier.fillMaxSize()
                )

                // Top-left label
                Surface(
                    color = SlateCanvas.copy(alpha = 0.72f),
                    shape = RoundedCornerShape(6.dp),
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(6.dp)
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

                // Bottom-right quick controls
                Row(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(6.dp)
                        .background(SlateCanvas.copy(alpha = 0.76f), RoundedCornerShape(8.dp))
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
