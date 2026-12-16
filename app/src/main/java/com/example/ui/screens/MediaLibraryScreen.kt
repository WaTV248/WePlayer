package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.LiveTv
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Radio
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.model.AppSettings
import com.example.data.model.RecordingItem
import com.example.data.model.RecordingStorageMode
import com.example.data.model.VisualStylePreset
import com.example.ui.components.formatBytes
import com.example.ui.components.formatDurationShort
import com.example.ui.theme.AmberBright
import com.example.ui.theme.CrimsonLive
import com.example.ui.theme.SlateSurface
import com.example.ui.theme.SteelBright
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MediaLibraryScreen(
    recordings: List<RecordingItem>,
    settings: AppSettings,
    onScanFolders: () -> Unit,
    onOpenStorageSettings: () -> Unit,
    onPlayRecording: (RecordingItem) -> Unit,
    onDeleteRecording: (RecordingItem) -> Unit
) {
    val accent = if (settings.visualStyle != VisualStylePreset.MARBLE_STEEL) {
        AmberBright
    } else SteelBright

    val activeFolder = when (settings.recordingStorageMode) {
        RecordingStorageMode.EXTERNAL_SAF ->
            settings.externalSafTreeUri.ifBlank { "Eksternal belum dipilih (fallback Internal)" }
        RecordingStorageMode.INTERNAL ->
            settings.internalSafTreeUri.ifBlank { "Internal Bawaan (/files/recordings)" }
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .navigationBarsPadding()
    ) {
        val isShortLandscape = maxHeight < 460.dp

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(
                    horizontal = 16.dp,
                    vertical = if (isShortLandscape) 6.dp else 10.dp
                )
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Media — Rekaman TV & Radio",
                        style = if (isShortLandscape) MaterialTheme.typography.titleLarge else MaterialTheme.typography.headlineMedium,
                        color = TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "Lokasi (${settings.recordingStorageMode.label}): $activeFolder",
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(Modifier.width(8.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    OutlinedButton(
                        onClick = onScanFolders,
                        modifier = Modifier.testTag("media_scan_folders_btn")
                    ) {
                        Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Pindai")
                    }
                    OutlinedButton(
                        onClick = onOpenStorageSettings,
                        modifier = Modifier.testTag("media_storage_settings_btn")
                    ) {
                        Icon(Icons.Default.FolderOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Pilih Folder")
                    }
                }
            }
            Spacer(Modifier.height(if (isShortLandscape) 8.dp else 12.dp))

            if (recordings.isEmpty()) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(
                            imageVector = Icons.Default.VideoLibrary,
                            contentDescription = null,
                            tint = TextMuted,
                            modifier = Modifier.size(if (isShortLandscape) 48.dp else 60.dp)
                        )
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = "Belum ada rekaman siaran",
                            style = MaterialTheme.typography.titleMedium,
                            color = TextPrimary
                        )
                        Text(
                            text = "Tekan tombol Rekam saat menonton TV/Radio atau tekan Pindai untuk memuat berkas dari folder penyimpanan.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextSecondary
                        )
                    }
                }
            } else {
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(bottom = 16.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    items(recordings, key = { it.id }) { item ->
                        val dateStr = SimpleDateFormat("dd MMM yyyy HH:mm", Locale.getDefault())
                            .format(Date(item.startedAtMs))
                        var focused by remember { mutableStateOf(false) }

                        Surface(
                            color = SlateSurface.copy(alpha = 0.85f),
                            border = if (focused) BorderStroke(2.dp, accent) else null,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .onFocusChanged { focused = it.isFocused }
                                .focusable()
                                .clickable { onPlayRecording(item) }
                                .testTag("recording_item_${item.id}")
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = if (item.isRadio) Icons.Default.Radio else Icons.Default.LiveTv,
                                    contentDescription = null,
                                    tint = accent,
                                    modifier = Modifier.size(32.dp)
                                )
                                Spacer(Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "${item.channelName} — ${item.programTitle}",
                                        style = MaterialTheme.typography.titleMedium,
                                        color = TextPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "$dateStr • ${formatDurationShort(item.durationMs)} • ${formatBytes(item.fileSizeBytes)} • ${if (item.isExternalSaf) "SAF / SD Card" else "Internal"}",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = TextSecondary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                IconButton(onClick = { onPlayRecording(item) }) {
                                    Icon(Icons.Default.PlayArrow, contentDescription = "Putar", tint = accent)
                                }
                                IconButton(onClick = { onDeleteRecording(item) }) {
                                    Icon(Icons.Default.Delete, contentDescription = "Hapus", tint = CrimsonLive)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
