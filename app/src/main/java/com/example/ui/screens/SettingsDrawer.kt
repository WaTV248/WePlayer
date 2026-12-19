package com.example.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.FormatListNumbered
import androidx.compose.material.icons.filled.Gamepad
import androidx.compose.material.icons.filled.Input
import androidx.compose.material.icons.filled.KeyboardDoubleArrowRight
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.PermMedia
import androidx.compose.material.icons.filled.PlayCircleOutline
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SlowMotionVideo
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.model.AppOrientationMode
import com.example.data.model.AppSettings
import com.example.data.model.AspectRatioMode
import com.example.data.model.AudioChannelMode
import com.example.data.model.BlindSearchCandidate
import com.example.data.model.ChannelSortMode
import com.example.data.model.DecoderAccelerationMode
import com.example.data.model.DecoderEngine
import com.example.data.model.DeinterlaceMode
import com.example.data.model.HardwareCodecQualityMode
import com.example.data.model.Provider
import com.example.data.model.RecordingStorageMode
import com.example.data.model.RemoteAction
import com.example.data.model.RemoteButtonMapping
import com.example.data.model.RemoteButtonSlot
import com.example.data.model.StreamBufferSizeMode
import com.example.data.model.VisualStylePreset
import com.example.data.model.defaultRemoteMappings
import com.example.data.parser.BlindSearchMode
import com.example.player.EngineCodecCatalogSnapshot
import com.example.player.EngineCodecStatusItem
import com.example.player.EngineMediaCodecCatalog
import com.example.ui.BlindSearchUiState
import com.example.ui.theme.AmberBright
import com.example.ui.theme.AmberFocus
import com.example.ui.theme.CrimsonLive
import com.example.ui.theme.DividerSubtle
import com.example.ui.theme.SlateDrawerOverlay
import com.example.ui.theme.SlateSurface
import com.example.ui.theme.SlateSurfaceElevated
import com.example.ui.theme.SteelBright
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary

enum class SettingsSection(val title: String) {
    ROOT("Pengaturan"),
    PEMBERI("Pemberi"),
    GAYA_VISUAL("Gaya visual"),
    DAFTAR_PENGATURAN("Daftar pengaturan"),
    ANTARMUKA_PEMAIN("Antarmuka pemain"),
    PEMAIN("Pemain"),
    PERPUSTAKAAN_MEDIA("Perpustakaan media"),
    TELEGUIDE_EPG("Teleguide EPG"),
    PEMETAAN_TOMBOL("Pemetaan tombol remote"),
    PENGATURAN_LANJUTAN("Pengaturan lanjutan")
}

@Composable
fun SettingsDrawerOverlay(
    initialSection: SettingsSection = SettingsSection.ROOT,
    settings: AppSettings,
    providers: List<Provider>,
    tvCount: Int,
    radioCount: Int,
    epgCount: Int,
    recordingCount: Int,
    isImporting: Boolean,
    blindSearchState: BlindSearchUiState,
    deviceCodecs: List<String>,
    codecCatalog: EngineCodecCatalogSnapshot = EngineMediaCodecCatalog.buildSnapshot(emptySet()),
    onClose: () -> Unit,
    onUpdateSettings: ((AppSettings) -> AppSettings) -> Unit,
    onAddM3uUrl: (String, String, String) -> Unit,
    onImportLocalM3u: (String, Uri) -> Unit,
    onRefreshProvider: (Provider) -> Unit,
    onRefreshAllProviders: () -> Unit,
    onToggleProvider: (Provider) -> Unit,
    onDeleteProvider: (Provider) -> Unit,
    onRunBlindSearch: (BlindSearchMode, String, String, Boolean, String, Int, Int, String, Int) -> Unit,
    onImportBlindCandidate: (BlindSearchCandidate) -> Unit,
    onImportXmltvUrl: (String) -> Unit,
    onImportXmltvUri: (Uri) -> Unit,
    onClearEpg: () -> Unit,
    onPickInternalRecordingTree: (Uri) -> Unit,
    onPickExternalRecordingTree: (Uri) -> Unit,
    onScanRecordingFolders: () -> Unit,
    onToggleEngineCodec: (String, Boolean) -> Unit = { _, _ -> },
    onEnableAllEngineCodecs: () -> Unit = {}
) {
    var activeSection by remember(initialSection) { mutableStateOf(initialSection) }
    var searchExpanded by remember { mutableStateOf(false) }
    var searchText by remember { mutableStateOf("") }

    val accent = if (settings.visualStyle != VisualStylePreset.MARBLE_STEEL) AmberBright else SteelBright

    val m3uFilePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) onImportLocalM3u("Playlist Lokal", uri)
    }

    val xmltvFilePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) onImportXmltvUri(uri)
    }

    val internalFolderPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) onPickInternalRecordingTree(uri)
    }

    val externalFolderPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) onPickExternalRecordingTree(uri)
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.55f))
            .clickable { onClose() }
    ) {
        Surface(
            color = SlateDrawerOverlay,
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .widthIn(min = 310.dp, max = 440.dp)
                .fillMaxHeight()
                .clickable(enabled = false) {}
                .testTag("settings_drawer_surface")
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.End))
                    .navigationBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = {
                            if (activeSection == SettingsSection.ROOT) onClose()
                            else activeSection = SettingsSection.ROOT
                        },
                        modifier = Modifier.testTag("settings_back_button")
                    ) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Kembali", tint = TextPrimary)
                    }
                    Text(
                        text = activeSection.title,
                        style = MaterialTheme.typography.titleLarge,
                        color = TextPrimary,
                        modifier = Modifier.weight(1f)
                    )
                    if (activeSection == SettingsSection.ROOT) {
                        IconButton(onClick = { searchExpanded = !searchExpanded }) {
                            Icon(Icons.Default.Search, contentDescription = "Cari pengaturan", tint = TextPrimary)
                        }
                    }
                }

                if (searchExpanded && activeSection == SettingsSection.ROOT) {
                    OutlinedTextField(
                        value = searchText,
                        onValueChange = { searchText = it },
                        placeholder = { Text("Cari menu pengaturan...") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 6.dp)
                    )
                }

                if (isImporting) {
                    LinearProgressIndicator(
                        color = accent,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp)
                    )
                }

                HorizontalDivider(color = DividerSubtle, modifier = Modifier.padding(vertical = 6.dp))

                when (activeSection) {
                    SettingsSection.ROOT -> {
                        val rootItems = listOf(
                            Triple(SettingsSection.PEMBERI, Icons.Default.Input, "Input Playlist, Refresh Otomatis, Blind Search"),
                            Triple(SettingsSection.GAYA_VISUAL, Icons.Default.Palette, "${settings.visualStyle.label} • ${settings.orientationMode.label}"),
                            Triple(SettingsSection.DAFTAR_PENGATURAN, Icons.Default.FormatListNumbered, settings.channelSortMode.label),
                            Triple(SettingsSection.ANTARMUKA_PEMAIN, Icons.Default.PlayCircleOutline, "OSD ${settings.osdTimeoutSeconds}s • ${settings.defaultAspectRatio.label}"),
                            Triple(SettingsSection.PEMAIN, Icons.Default.SlowMotionVideo, "${settings.decoderAccelerationMode.shortLabel} • ${settings.hardwareCodecQualityMode.shortLabel} • Buf ${settings.streamBufferSizeMode.label}"),
                            Triple(SettingsSection.PERPUSTAKAAN_MEDIA, Icons.Default.PermMedia, settings.recordingStorageMode.label),
                            Triple(SettingsSection.TELEGUIDE_EPG, Icons.Default.CalendarMonth, "$epgCount jadwal tersimpan"),
                            Triple(SettingsSection.PEMETAAN_TOMBOL, Icons.Default.Gamepad, "Atur ulang tombol remote TV & D-pad"),
                            Triple(SettingsSection.PENGATURAN_LANJUTAN, Icons.Default.Build, "Parental Lock (${settings.parentalMinAgeRating}+), Daftar Media Codec (${codecCatalog.totalEngineCount})")
                        ).filter {
                            searchText.isBlank() ||
                                it.first.title.contains(searchText, true) ||
                                it.third.contains(searchText, true)
                        }

                        LazyColumn(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            item {
                                Text(
                                    text = "Orientasi Layar",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = accent,
                                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp)
                                )
                                LazyRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(bottom = 6.dp)
                                ) {
                                    items(AppOrientationMode.entries) { mode ->
                                        val label = when (mode) {
                                            AppOrientationMode.AUTO -> "Otomatis"
                                            AppOrientationMode.LANDSCAPE -> "Landscape"
                                            AppOrientationMode.PORTRAIT -> "Potret"
                                        }
                                        FilterChip(
                                            selected = settings.orientationMode == mode,
                                            onClick = { onUpdateSettings { it.copy(orientationMode = mode) } },
                                            label = { Text(label, maxLines = 1) },
                                            modifier = Modifier.testTag("settings_orientation_${mode.name.lowercase()}")
                                        )
                                    }
                                }
                            }
                            items(rootItems) { (section, icon, desc) ->
                                SettingsRootRow(
                                    icon = icon,
                                    title = section.title,
                                    subtitle = desc,
                                    highlighted = section == SettingsSection.PEMBERI,
                                    testTag = "settings_row_${section.name.lowercase()}",
                                    onClick = { activeSection = section }
                                )
                            }
                        }
                    }

                    SettingsSection.PEMBERI -> {
                        PemberiSectionContent(
                            providers = providers,
                            accent = accent,
                            refreshIntervalMinutes = settings.playlistAutoRefreshMinutes,
                            blindSearchState = blindSearchState,
                            onAddM3uUrl = onAddM3uUrl,
                            onPickLocalM3u = { m3uFilePicker.launch(arrayOf("*/*")) },
                            onRefreshProvider = onRefreshProvider,
                            onRefreshAllProviders = onRefreshAllProviders,
                            onChangeRefreshInterval = { mins ->
                                onUpdateSettings { it.copy(playlistAutoRefreshMinutes = mins) }
                            },
                            onToggleProvider = onToggleProvider,
                            onDeleteProvider = onDeleteProvider,
                            onRunBlindSearch = onRunBlindSearch,
                            onImportBlindCandidate = onImportBlindCandidate
                        )
                    }

                    SettingsSection.GAYA_VISUAL -> {
                        LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            item {
                                Text("Orientasi Tampilan (Menu, Beranda & Lainnya)", style = MaterialTheme.typography.titleMedium, color = accent)
                            }
                            items(AppOrientationMode.entries) { mode ->
                                SettingsRadioRow(
                                    label = mode.label,
                                    selected = settings.orientationMode == mode,
                                    onClick = { onUpdateSettings { it.copy(orientationMode = mode) } }
                                )
                            }
                            item {
                                HorizontalDivider(color = DividerSubtle)
                                Text("Tema Tampilan", style = MaterialTheme.typography.titleMedium, color = accent)
                            }
                            items(VisualStylePreset.entries) { preset ->
                                SettingsRadioRow(
                                    label = preset.label,
                                    selected = settings.visualStyle == preset,
                                    onClick = { onUpdateSettings { it.copy(visualStyle = preset) } }
                                )
                            }
                            item {
                                HorizontalDivider(color = DividerSubtle)
                                SettingsSwitchRow(
                                    title = "Kotak Putih Logo Saluran",
                                    subtitle = "Tampilkan logo saluran di dalam persegi putih di samping nomor CH",
                                    checked = settings.showWhiteLogoBox,
                                    onCheckedChange = { v -> onUpdateSettings { it.copy(showWhiteLogoBox = v) } }
                                )
                            }
                            item {
                                SettingsSwitchRow(
                                    title = "Tampilkan Nomor Saluran (ch-number)",
                                    subtitle = "Sertakan nomor CH dari tag ch-number pada daftar dan OSD",
                                    checked = settings.showChannelNumbers,
                                    onCheckedChange = { v -> onUpdateSettings { it.copy(showChannelNumbers = v) } }
                                )
                            }
                        }
                    }

                    SettingsSection.DAFTAR_PENGATURAN -> {
                        LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            item {
                                Text("Urutan Saluran TV & Radio", style = MaterialTheme.typography.titleMedium, color = accent)
                            }
                            items(ChannelSortMode.entries) { mode ->
                                SettingsRadioRow(
                                    label = mode.label,
                                    selected = settings.channelSortMode == mode,
                                    onClick = { onUpdateSettings { it.copy(channelSortMode = mode) } }
                                )
                            }
                            item {
                                HorizontalDivider(color = DividerSubtle)
                                SettingsSwitchRow(
                                    title = "Pencarian Logo Daring Otomatis",
                                    subtitle = "Gunakan sumber logo daring sesuai nama saluran bila M3U tanpa tvg-logo",
                                    checked = settings.enableOnlineLogoFallback,
                                    onCheckedChange = { v -> onUpdateSettings { it.copy(enableOnlineLogoFallback = v) } }
                                )
                            }
                        }
                    }

                    SettingsSection.ANTARMUKA_PEMAIN -> {
                        LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            item {
                                SettingsSwitchRow(
                                    title = "Tampilkan Info Teknis di OSD",
                                    subtitle = "Resolusi, FPS, bitrate video & audio, dan badge subtitel",
                                    checked = settings.showTechBadgesInOsd,
                                    onCheckedChange = { v -> onUpdateSettings { it.copy(showTechBadgesInOsd = v) } }
                                )
                            }
                            item {
                                SettingsSwitchRow(
                                    title = "Overlay Debug Pemutar",
                                    subtitle = "Tampilkan dekoder aktif (HW/SW), MIME, resolusi/FPS, frame drop, dan status buffer",
                                    checked = settings.showDebugOverlay,
                                    onCheckedChange = { v -> onUpdateSettings { it.copy(showDebugOverlay = v) } },
                                    modifier = Modifier.testTag("settings_debug_overlay_switch")
                                )
                            }
                            item {
                                HorizontalDivider(color = DividerSubtle)
                                Text("Rasio Aspek Layar Penuh Bawaan", style = MaterialTheme.typography.titleMedium, color = accent)
                            }
                            items(AspectRatioMode.entries) { mode ->
                                SettingsRadioRow(
                                    label = mode.label,
                                    selected = settings.defaultAspectRatio == mode,
                                    onClick = { onUpdateSettings { it.copy(defaultAspectRatio = mode) } }
                                )
                            }
                        }
                    }

                    SettingsSection.PEMAIN -> {
                        LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            item {
                                SettingsSwitchRow(
                                    title = "Gunakan Perangkat Keras Bawaan Perangkat",
                                    subtitle = "Putar streaming menggunakan dekoder hardware bawaan SoC perangkat dengan FPS terkunci stabil",
                                    checked = settings.useDeviceBuiltInHardware,
                                    onCheckedChange = { v -> onUpdateSettings { it.copy(useDeviceBuiltInHardware = v) } },
                                    modifier = Modifier.testTag("settings_use_device_hw_switch")
                                )
                                HorizontalDivider(color = DividerSubtle)
                            }
                            item {
                                Text("Mode Akselerasi Dekoder (AVC / H.264 / HEVC)", style = MaterialTheme.typography.titleMedium, color = accent)
                            }
                            items(DecoderAccelerationMode.entries) { accel ->
                                SettingsRadioRow(
                                    label = accel.label,
                                    subtitle = accel.subtitle,
                                    selected = settings.decoderAccelerationMode == accel,
                                    testTag = "settings_accel_${accel.id}",
                                    onClick = { onUpdateSettings { it.copy(decoderAccelerationMode = accel) } }
                                )
                            }
                            item {
                                HorizontalDivider(color = DividerSubtle)
                                Text("Deinterlacing Siaran Interlaced (1080i / 576i)", style = MaterialTheme.typography.titleMedium, color = accent)
                            }
                            items(DeinterlaceMode.entries) { deint ->
                                SettingsRadioRow(
                                    label = deint.label,
                                    subtitle = deint.subtitle,
                                    selected = settings.deinterlaceMode == deint,
                                    testTag = "settings_deinterlace_${deint.id}",
                                    onClick = { onUpdateSettings { it.copy(deinterlaceMode = deint) } }
                                )
                            }
                            item {
                                HorizontalDivider(color = DividerSubtle)
                                Text("Kualitas Codec Perangkat Keras", style = MaterialTheme.typography.titleMedium, color = accent)
                            }
                            items(HardwareCodecQualityMode.entries) { quality ->
                                SettingsRadioRow(
                                    label = quality.label,
                                    subtitle = quality.subtitle,
                                    selected = settings.hardwareCodecQualityMode == quality,
                                    testTag = "settings_hw_quality_${quality.id}",
                                    onClick = { onUpdateSettings { it.copy(hardwareCodecQualityMode = quality) } }
                                )
                            }
                            item {
                                HorizontalDivider(color = DividerSubtle)
                                SettingsSwitchRow(
                                    title = "AmLogic",
                                    subtitle = "Aktifkan prioritas dekoder hardware MediaCodec AmLogic (OMX.amlogic.* / c2.amlogic.*)",
                                    checked = settings.amlogicCodecEnabled,
                                    onCheckedChange = { v -> onUpdateSettings { it.copy(amlogicCodecEnabled = v) } },
                                    modifier = Modifier.testTag("settings_amlogic_switch")
                                )
                            }
                            item {
                                HorizontalDivider(color = DividerSubtle)
                                Text("Ukuran Buffer Siaran", style = MaterialTheme.typography.titleMedium, color = accent)
                            }
                            items(StreamBufferSizeMode.entries) { buf ->
                                SettingsRadioRow(
                                    label = buf.label,
                                    subtitle = buf.subtitle,
                                    selected = settings.streamBufferSizeMode == buf,
                                    testTag = "settings_buffer_${buf.id}",
                                    onClick = { onUpdateSettings { it.copy(streamBufferSizeMode = buf) } }
                                )
                            }
                            item {
                                HorizontalDivider(color = DividerSubtle)
                                Text("Mesin Dekoder Streaming", style = MaterialTheme.typography.titleMedium, color = accent)
                            }
                            items(DecoderEngine.entries) { engine ->
                                SettingsRadioRow(
                                    label = "${engine.displayName} — ${engine.subtitle}",
                                    selected = settings.defaultDecoder == engine,
                                    onClick = { onUpdateSettings { it.copy(defaultDecoder = engine) } }
                                )
                            }
                            item {
                                HorizontalDivider(color = DividerSubtle)
                                Text("Saluran Audio Dwibahasa Bawaan", style = MaterialTheme.typography.titleMedium, color = accent)
                            }
                            items(AudioChannelMode.entries) { mode ->
                                SettingsRadioRow(
                                    label = mode.label,
                                    selected = settings.defaultAudioChannelMode == mode,
                                    onClick = { onUpdateSettings { it.copy(defaultAudioChannelMode = mode) } }
                                )
                            }
                            item {
                                HorizontalDivider(color = DividerSubtle)
                                SettingsSwitchRow(
                                    title = "Prioritaskan Audio Description (AD)",
                                    subtitle = "Otomatis pilih trek narasi audio bila tersedia",
                                    checked = settings.preferAudioDescription,
                                    onCheckedChange = { v -> onUpdateSettings { it.copy(preferAudioDescription = v) } }
                                )
                            }
                        }
                    }

                    SettingsSection.PERPUSTAKAAN_MEDIA -> {
                        LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            item {
                                Text("Penyimpanan Rekaman Siaran", style = MaterialTheme.typography.titleMedium, color = accent)
                                Text(
                                    text = "Pilih folder penyimpanan internal atau eksternal (SD Card) yang dapat diakses langsung di Menu Media.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = TextSecondary
                                )
                            }
                            item {
                                SettingsRadioRow(
                                    label = RecordingStorageMode.INTERNAL.label,
                                    selected = settings.recordingStorageMode == RecordingStorageMode.INTERNAL,
                                    onClick = {
                                        onUpdateSettings { it.copy(recordingStorageMode = RecordingStorageMode.INTERNAL) }
                                    }
                                )
                                OutlinedButton(
                                    onClick = { internalFolderPicker.launch(null) },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("pick_internal_folder_btn")
                                ) {
                                    Icon(Icons.Default.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(8.dp))
                                    Text("Pilih Folder Penyimpanan Internal")
                                }
                                Text(
                                    text = if (settings.internalSafTreeUri.isNotBlank()) "Folder Internal: ${settings.internalSafTreeUri}"
                                    else "Folder Internal Bawaan: /files/recordings",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = TextSecondary,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(top = 4.dp)
                                )
                            }
                            item {
                                HorizontalDivider(color = DividerSubtle)
                                SettingsRadioRow(
                                    label = RecordingStorageMode.EXTERNAL_SAF.label,
                                    selected = settings.recordingStorageMode == RecordingStorageMode.EXTERNAL_SAF,
                                    onClick = {
                                        if (settings.externalSafTreeUri.isBlank()) {
                                            externalFolderPicker.launch(null)
                                        } else {
                                            onUpdateSettings { it.copy(recordingStorageMode = RecordingStorageMode.EXTERNAL_SAF) }
                                        }
                                    }
                                )
                                OutlinedButton(
                                    onClick = { externalFolderPicker.launch(null) },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("pick_external_folder_btn")
                                ) {
                                    Icon(Icons.Default.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(8.dp))
                                    Text("Pilih Folder Penyimpanan Eksternal (SD Card)")
                                }
                                if (settings.externalSafTreeUri.isNotBlank()) {
                                    Text(
                                        text = "Folder Eksternal: ${settings.externalSafTreeUri}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = TextSecondary,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.padding(top = 4.dp)
                                    )
                                }
                            }
                            item {
                                HorizontalDivider(color = DividerSubtle)
                                Button(
                                    onClick = onScanRecordingFolders,
                                    colors = ButtonDefaults.buttonColors(containerColor = accent),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("settings_scan_recordings_btn")
                                ) {
                                    Icon(Icons.Default.Refresh, contentDescription = null, tint = Color(0xFF0E141B), modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(8.dp))
                                    Text("Pindai Folder Rekaman ke Menu Media", color = Color(0xFF0E141B), fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }

                    SettingsSection.TELEGUIDE_EPG -> {
                        var xmltvInput by remember { mutableStateOf("") }
                        LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            item {
                                Text("Impor EPG XMLTV Manual", style = MaterialTheme.typography.titleMedium, color = accent)
                                Spacer(Modifier.height(6.dp))
                                OutlinedTextField(
                                    value = xmltvInput,
                                    onValueChange = { xmltvInput = it },
                                    label = { Text("URL XMLTV (.xml / .xml.gz)") },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth()
                                )
                                Spacer(Modifier.height(8.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Button(
                                        onClick = { onImportXmltvUrl(xmltvInput) },
                                        colors = ButtonDefaults.buttonColors(containerColor = accent),
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Text("Impor URL", color = Color(0xFF0E141B), fontWeight = FontWeight.Bold)
                                    }
                                    OutlinedButton(
                                        onClick = { xmltvFilePicker.launch(arrayOf("*/*")) },
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Text("Berkas Lokal")
                                    }
                                }
                            }
                            item {
                                HorizontalDivider(color = DividerSubtle)
                                Text(
                                    text = "Pergeseran Zona Waktu EPG: ${settings.epgTimeOffsetHours} jam",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = TextPrimary
                                )
                                Spacer(Modifier.height(6.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    OutlinedButton(onClick = {
                                        onUpdateSettings { it.copy(epgTimeOffsetHours = (it.epgTimeOffsetHours - 1).coerceAtLeast(-12)) }
                                    }) { Text("-1 Jam") }
                                    OutlinedButton(onClick = {
                                        onUpdateSettings { it.copy(epgTimeOffsetHours = 0) }
                                    }) { Text("Reset (0)") }
                                    OutlinedButton(onClick = {
                                        onUpdateSettings { it.copy(epgTimeOffsetHours = (it.epgTimeOffsetHours + 1).coerceAtMost(12)) }
                                    }) { Text("+1 Jam") }
                                }
                            }
                            item {
                                HorizontalDivider(color = DividerSubtle)
                                OutlinedButton(
                                    onClick = onClearEpg,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text("Bersihkan Cache Jadwal EPG ($epgCount acara)", color = CrimsonLive)
                                }
                            }
                        }
                    }

                    SettingsSection.PEMETAAN_TOMBOL -> {
                        RemoteButtonMapperSection(
                            settings = settings,
                            accent = accent,
                            onUpdateSettings = onUpdateSettings
                        )
                    }

                    SettingsSection.PENGATURAN_LANJUTAN -> {
                        var pinInput by remember(settings.parentalPin) { mutableStateOf(settings.parentalPin) }
                        var ageInput by remember(settings.parentalMinAgeRating) {
                            mutableStateOf(settings.parentalMinAgeRating.toString())
                        }
                        var codecTab by remember { mutableStateOf(0) } // 0 = Semua, 1 = Audio, 2 = Video
                        LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            item {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.Default.Lock, contentDescription = null, tint = accent, modifier = Modifier.size(20.dp))
                                    Spacer(Modifier.width(8.dp))
                                    Text("Parental Lock (Kunci Orang Tua)", style = MaterialTheme.typography.titleMedium, color = accent)
                                }
                                SettingsSwitchRow(
                                    title = "Aktifkan Kunci Rating Usia",
                                    subtitle = "Kunci siaran yang program tayangnya >= batas rating usia",
                                    checked = settings.parentalLockEnabled,
                                    onCheckedChange = { v -> onUpdateSettings { it.copy(parentalLockEnabled = v) } }
                                )
                                Spacer(Modifier.height(6.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    OutlinedTextField(
                                        value = ageInput,
                                        onValueChange = { raw ->
                                            val clean = raw.filter { it.isDigit() }.take(2)
                                            ageInput = clean
                                            clean.toIntOrNull()?.let { age ->
                                                onUpdateSettings { it.copy(parentalMinAgeRating = age) }
                                            }
                                        },
                                        label = { Text("Batas Usia (mis. 17)") },
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                        singleLine = true,
                                        modifier = Modifier
                                            .weight(1f)
                                            .testTag("parental_age_input")
                                    )
                                    OutlinedTextField(
                                        value = pinInput,
                                        onValueChange = { raw ->
                                            val clean = raw.filter { it.isDigit() }.take(6)
                                            pinInput = clean
                                            if (clean.length >= 4) {
                                                onUpdateSettings { it.copy(parentalPin = clean) }
                                            }
                                        },
                                        label = { Text("PIN (4-6 digit)") },
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                                        singleLine = true,
                                        modifier = Modifier
                                            .weight(1f)
                                            .testTag("parental_pin_input")
                                    )
                                }
                            }

                            item {
                                HorizontalDivider(color = DividerSubtle)
                                Text("Jaringan & Sesi Media", style = MaterialTheme.typography.titleMedium, color = accent)
                                Spacer(Modifier.height(4.dp))
                                SettingsSwitchRow(
                                    title = "Izinkan sertifikat SSL Tidak Valid",
                                    subtitle = "Izinkan HTTPS dengan sertifikat self-signed/kedaluwarsa pada server IPTV & playlist",
                                    checked = settings.allowInvalidSsl,
                                    onCheckedChange = { v -> onUpdateSettings { it.copy(allowInvalidSsl = v) } },
                                    modifier = Modifier.testTag("allow_invalid_ssl_switch")
                                )
                                Spacer(Modifier.height(4.dp))
                                SettingsSwitchRow(
                                    title = "MediaSession",
                                    subtitle = "Aktifkan kontrol pemutaran sistem Android, tombol media remote, dan metadata siaran",
                                    checked = settings.mediaSessionEnabled,
                                    onCheckedChange = { v -> onUpdateSettings { it.copy(mediaSessionEnabled = v) } },
                                    modifier = Modifier.testTag("media_session_switch")
                                )
                            }

                            item {
                                HorizontalDivider(color = DividerSubtle)
                                Text("Status Aplikasi", style = MaterialTheme.typography.titleMedium, color = accent)
                                Spacer(Modifier.height(6.dp))
                                Surface(
                                    color = SlateSurface.copy(alpha = 0.8f),
                                    shape = RoundedCornerShape(8.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Image(
                                                painter = painterResource(id = R.drawable.ic_weplayer_logo),
                                                contentDescription = "Logo WePlayer",
                                                contentScale = ContentScale.Crop,
                                                modifier = Modifier
                                                    .size(40.dp)
                                                    .clip(RoundedCornerShape(8.dp))
                                            )
                                            Spacer(Modifier.width(10.dp))
                                            Text("WePlayer IPTV • Versi 1.2", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                                        }
                                        Text("Penyedia: ${providers.size} • TV: $tvCount • Radio: $radioCount", style = MaterialTheme.typography.bodyMedium, color = TextSecondary)
                                        Text("Program EPG: $epgCount • Rekaman Media: $recordingCount", style = MaterialTheme.typography.bodyMedium, color = TextSecondary)
                                        Text(
                                            "Dekoder Default: ${settings.defaultDecoder.displayName} • ${settings.decoderAccelerationMode.shortLabel}",
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = TextSecondary
                                        )
                                    }
                                }
                            }

                            item {
                                HorizontalDivider(color = DividerSubtle)
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "Daftar Media Codec (Engine Playback)",
                                        style = MaterialTheme.typography.titleMedium,
                                        color = accent,
                                        modifier = Modifier.weight(1f)
                                    )
                                    OutlinedButton(
                                        onClick = onEnableAllEngineCodecs,
                                        modifier = Modifier.testTag("codec_enable_all_btn")
                                    ) {
                                        Text("Aktifkan Semua (${codecCatalog.totalEngineCount})")
                                    }
                                }
                                Text(
                                    text = "${codecCatalog.enabledEngineCount}/${codecCatalog.totalEngineCount} MediaCodec aktif (${codecCatalog.audioCodecs.size} Audio & ${codecCatalog.videoCodecs.size} Video • ${codecCatalog.activeDeviceMatchesCount} tersedia di perangkat ini).",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = TextSecondary,
                                    modifier = Modifier.padding(top = 2.dp, bottom = 6.dp)
                                )
                                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    item {
                                        FilterChip(
                                            selected = codecTab == 0,
                                            onClick = { codecTab = 0 },
                                            label = { Text("Semua (${codecCatalog.totalEngineCount})") },
                                            modifier = Modifier.testTag("codec_catalog_tab_all")
                                        )
                                    }
                                    item {
                                        FilterChip(
                                            selected = codecTab == 1,
                                            onClick = { codecTab = 1 },
                                            label = { Text("Audio (${codecCatalog.audioCodecs.size})") },
                                            modifier = Modifier.testTag("codec_catalog_tab_audio")
                                        )
                                    }
                                    item {
                                        FilterChip(
                                            selected = codecTab == 2,
                                            onClick = { codecTab = 2 },
                                            label = { Text("Video (${codecCatalog.videoCodecs.size})") },
                                            modifier = Modifier.testTag("codec_catalog_tab_video")
                                        )
                                    }
                                }
                            }

                            if (codecTab == 0 || codecTab == 1) {
                                item {
                                    Text(
                                        text = "Audio MediaCodec (${codecCatalog.audioCodecs.size})",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = accent,
                                        modifier = Modifier.padding(top = 2.dp)
                                    )
                                }
                                items(codecCatalog.audioCodecs, key = { "audio_${it.spec.number}_${it.spec.name}" }) { entry ->
                                    EngineCodecCatalogRow(
                                        item = entry,
                                        accent = accent,
                                        onToggle = { enabled -> onToggleEngineCodec(entry.spec.name, enabled) }
                                    )
                                }
                            }

                            if (codecTab == 0 || codecTab == 2) {
                                item {
                                    Text(
                                        text = "Video MediaCodec (${codecCatalog.videoCodecs.size})",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = accent,
                                        modifier = Modifier.padding(top = 4.dp)
                                    )
                                }
                                items(codecCatalog.videoCodecs, key = { "video_${it.spec.number}_${it.spec.name}" }) { entry ->
                                    EngineCodecCatalogRow(
                                        item = entry,
                                        accent = accent,
                                        onToggle = { enabled -> onToggleEngineCodec(entry.spec.name, enabled) }
                                    )
                                }
                            }

                            if (codecCatalog.extraDeviceDecoders.isNotEmpty() && codecTab == 0) {
                                item {
                                    Surface(
                                        color = SlateSurface.copy(alpha = 0.65f),
                                        shape = RoundedCornerShape(8.dp),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Column(
                                            modifier = Modifier.padding(10.dp),
                                            verticalArrangement = Arrangement.spacedBy(2.dp)
                                        ) {
                                            Text(
                                                text = "Dekoder Tambahan Terdeteksi di Perangkat (${codecCatalog.extraDeviceDecoders.size}):",
                                                style = MaterialTheme.typography.labelMedium,
                                                color = TextPrimary
                                            )
                                            codecCatalog.extraDeviceDecoders.take(15).forEach { extraName ->
                                                Text(
                                                    text = "• $extraName",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = TextSecondary
                                                )
                                            }
                                        }
                                    }
                                }
                            } else if (codecCatalog.extraDeviceDecoders.isEmpty() && deviceCodecs.isNotEmpty() && codecTab == 0) {
                                item {
                                    Text(
                                        text = "Semua dekoder perangkat sudah tercakup di daftar Engine Playback di atas.",
                                        style = MaterialTheme.typography.labelSmall,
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PemberiSectionContent(
    providers: List<Provider>,
    accent: Color,
    refreshIntervalMinutes: Int,
    blindSearchState: BlindSearchUiState,
    onAddM3uUrl: (String, String, String) -> Unit,
    onPickLocalM3u: () -> Unit,
    onRefreshProvider: (Provider) -> Unit,
    onRefreshAllProviders: () -> Unit,
    onChangeRefreshInterval: (Int) -> Unit,
    onToggleProvider: (Provider) -> Unit,
    onDeleteProvider: (Provider) -> Unit,
    onRunBlindSearch: (BlindSearchMode, String, String, Boolean, String, Int, Int, String, Int) -> Unit,
    onImportBlindCandidate: (BlindSearchCandidate) -> Unit
) {
    var providerName by remember { mutableStateOf("") }
    var m3uUrl by remember { mutableStateOf("") }
    var xmltvUrl by remember { mutableStateOf("") }

    var blindMode by remember { mutableStateOf(BlindSearchMode.PLAYLIST_HOST) }
    var blindHost by remember { mutableStateOf("") }
    var blindPorts by remember { mutableStateOf("80,8080,8000") }
    var scanSubnet by remember { mutableStateOf(false) }
    var sweepTemplate by remember { mutableStateOf("") }
    var sweepStartText by remember { mutableStateOf("1") }
    var sweepEndText by remember { mutableStateOf("50") }
    var udpMulticastPrefix by remember { mutableStateOf("239.0.0") }
    var udpPortText by remember { mutableStateOf("5000") }

    LazyColumn(
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        item {
            Text("Tambah Playlist", style = MaterialTheme.typography.titleMedium, color = accent)
            Spacer(Modifier.height(6.dp))
            OutlinedTextField(
                value = providerName,
                onValueChange = { providerName = it },
                label = { Text("Nama Penyedia (Opsional)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(6.dp))
            OutlinedTextField(
                value = m3uUrl,
                onValueChange = { m3uUrl = it },
                label = { Text("URL Playlist") },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("provider_m3u_url_input")
            )
            Spacer(Modifier.height(6.dp))
            OutlinedTextField(
                value = xmltvUrl,
                onValueChange = { xmltvUrl = it },
                label = { Text("URL EPG XMLTV") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = {
                        onAddM3uUrl(providerName, m3uUrl, xmltvUrl)
                        providerName = ""
                        m3uUrl = ""
                        xmltvUrl = ""
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = accent),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("provider_add_m3u_btn")
                ) {
                    Text("Muat URL Playlist", color = Color(0xFF0E141B), fontWeight = FontWeight.Bold)
                }
                OutlinedButton(
                    onClick = onPickLocalM3u,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("provider_pick_local_btn")
                ) {
                    Text("Berkas Lokal")
                }
            }
        }

        item {
            HorizontalDivider(color = DividerSubtle)
            Text("IPTV Blind Search", style = MaterialTheme.typography.titleMedium, color = accent)
            Text(
                text = "Pindai host, Sweep ID saluran HLS, atau UDP Proxy untuk menemukan stream aktif.",
                style = MaterialTheme.typography.bodyMedium,
                color = TextSecondary
            )
            Spacer(Modifier.height(6.dp))
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                items(BlindSearchMode.entries) { mode ->
                    FilterChip(
                        selected = blindMode == mode,
                        onClick = {
                            blindMode = mode
                            if (mode == BlindSearchMode.UDP_PROXY && blindPorts == "80,8080,8000") {
                                blindPorts = "4022,8080"
                            } else if (mode == BlindSearchMode.PLAYLIST_HOST && blindPorts == "4022,8080") {
                                blindPorts = "80,8080,8000"
                            }
                        },
                        label = { Text(mode.label, maxLines = 1) },
                        modifier = Modifier.testTag("blind_mode_${mode.name.lowercase()}")
                    )
                }
            }
            Spacer(Modifier.height(6.dp))

            when (blindMode) {
                BlindSearchMode.PLAYLIST_HOST -> {
                    OutlinedTextField(
                        value = blindHost,
                        onValueChange = { blindHost = it },
                        label = { Text("Host / IP / URL Dasar (mis. 192.168.1.1 atau domain.com)") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("blind_search_host_input")
                    )
                    Spacer(Modifier.height(6.dp))
                    OutlinedTextField(
                        value = blindPorts,
                        onValueChange = { blindPorts = it },
                        label = { Text("Port (pisahkan koma)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    SettingsSwitchRow(
                        title = "Pindai Subnet LAN (/24)",
                        subtitle = "Periksa rentang IP pada jaringan lokal yang sama",
                        checked = scanSubnet,
                        onCheckedChange = { scanSubnet = it }
                    )
                }

                BlindSearchMode.HLS_ID_SWEEP -> {
                    OutlinedTextField(
                        value = sweepTemplate,
                        onValueChange = { sweepTemplate = it },
                        label = { Text("Pola URL HLS (gunakan {id}, mis. http://host/live/{id}.m3u8)") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("blind_hls_template_input")
                    )
                    Spacer(Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = sweepStartText,
                            onValueChange = { sweepStartText = it.filter { c -> c.isDigit() }.take(5) },
                            label = { Text("ID Awal") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = sweepEndText,
                            onValueChange = { sweepEndText = it.filter { c -> c.isDigit() }.take(5) },
                            label = { Text("ID Akhir") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                }

                BlindSearchMode.UDP_PROXY -> {
                    OutlinedTextField(
                        value = blindHost,
                        onValueChange = { blindHost = it },
                        label = { Text("IP / Host UDP Proxy (udpxy, mis. 192.168.1.1)") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("blind_udp_proxy_host_input")
                    )
                    Spacer(Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = blindPorts,
                            onValueChange = { blindPorts = it },
                            label = { Text("Port Proxy") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = udpPortText,
                            onValueChange = { udpPortText = it.filter { c -> c.isDigit() }.take(5) },
                            label = { Text("Port UDP") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    OutlinedTextField(
                        value = udpMulticastPrefix,
                        onValueChange = { udpMulticastPrefix = it },
                        label = { Text("Prefiks IP Multicast (mis. 239.0.0)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = sweepStartText,
                            onValueChange = { sweepStartText = it.filter { c -> c.isDigit() }.take(3) },
                            label = { Text("Oktet Awal (1-254)") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = sweepEndText,
                            onValueChange = { sweepEndText = it.filter { c -> c.isDigit() }.take(3) },
                            label = { Text("Oktet Akhir") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                }
            }

            val canStartScan = when (blindMode) {
                BlindSearchMode.HLS_ID_SWEEP -> sweepTemplate.isNotBlank() || blindHost.isNotBlank()
                else -> blindHost.isNotBlank()
            }
            Button(
                onClick = {
                    onRunBlindSearch(
                        blindMode,
                        blindHost,
                        blindPorts,
                        scanSubnet,
                        sweepTemplate,
                        sweepStartText.toIntOrNull() ?: 1,
                        sweepEndText.toIntOrNull() ?: 50,
                        udpMulticastPrefix,
                        udpPortText.toIntOrNull() ?: 5000
                    )
                },
                enabled = !blindSearchState.isScanning && canStartScan,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("blind_search_start_btn")
            ) {
                if (blindSearchState.isScanning) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = Color.White)
                    Spacer(Modifier.width(8.dp))
                    Text("Memindai ${blindSearchState.scanned}/${blindSearchState.total}...")
                } else {
                    Text(
                        when (blindMode) {
                            BlindSearchMode.PLAYLIST_HOST -> "Mulai IPTV Blind Search"
                            BlindSearchMode.HLS_ID_SWEEP -> "Mulai Sweep ID Saluran HLS"
                            BlindSearchMode.UDP_PROXY -> "Mulai Pindai UDP Proxy"
                        }
                    )
                }
            }
        }

        if (blindSearchState.results.isNotEmpty()) {
            items(blindSearchState.results) { candidate ->
                Surface(
                    color = SlateSurfaceElevated,
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(candidate.streamType, style = MaterialTheme.typography.labelMedium, color = accent)
                            Text(candidate.url, style = MaterialTheme.typography.bodyMedium, color = TextPrimary, maxLines = 2)
                        }
                        Spacer(Modifier.width(8.dp))
                        Button(onClick = { onImportBlindCandidate(candidate) }) {
                            Text("Impor")
                        }
                    }
                }
            }
        }

        item {
            HorizontalDivider(color = DividerSubtle)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Refresh Playlist Otomatis", style = MaterialTheme.typography.titleMedium, color = accent)
                OutlinedButton(
                    onClick = onRefreshAllProviders,
                    modifier = Modifier.testTag("refresh_all_providers_btn")
                ) {
                    Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Refresh Semua")
                }
            }
            Text(
                text = "Perbarui daftar saluran secara berkala sesuai interval waktu pilihan Anda.",
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary
            )
            Spacer(Modifier.height(6.dp))
            val intervals = listOf(
                0 to "Manual",
                15 to "15 Menit",
                30 to "30 Menit",
                60 to "1 Jam",
                180 to "3 Jam",
                360 to "6 Jam",
                720 to "12 Jam",
                1440 to "24 Jam"
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                intervals.forEach { (mins, label) ->
                    FilterChip(
                        selected = refreshIntervalMinutes == mins,
                        onClick = { onChangeRefreshInterval(mins) },
                        label = { Text(label, maxLines = 1) },
                        modifier = Modifier.testTag("refresh_interval_$mins")
                    )
                }
            }
        }

        item {
            HorizontalDivider(color = DividerSubtle)
            Text("Kelola Penyedia (${providers.size})", style = MaterialTheme.typography.titleMedium, color = accent)
        }

        if (providers.isEmpty()) {
            item {
                Text("Belum ada penyedia tersimpan.", style = MaterialTheme.typography.bodyMedium, color = TextSecondary)
            }
        } else {
            items(providers, key = { it.id }) { provider ->
                Surface(
                    color = SlateSurface.copy(alpha = 0.85f),
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Switch(
                            checked = provider.isEnabled,
                            onCheckedChange = { onToggleProvider(provider) }
                        )
                        Spacer(Modifier.width(8.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(provider.name, style = MaterialTheme.typography.titleMedium, color = TextPrimary, maxLines = 1)
                            Text(
                                text = "${provider.channelCount} saluran • ${provider.m3uUrl}",
                                style = MaterialTheme.typography.bodyMedium,
                                color = TextSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        IconButton(onClick = { onRefreshProvider(provider) }) {
                            Icon(Icons.Default.Refresh, contentDescription = "Perbarui", tint = accent)
                        }
                        IconButton(onClick = { onDeleteProvider(provider) }) {
                            Icon(Icons.Default.Delete, contentDescription = "Hapus", tint = CrimsonLive)
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RemoteButtonMapperSection(
    settings: AppSettings,
    accent: Color,
    onUpdateSettings: ((AppSettings) -> AppSettings) -> Unit
) {
    var capturingSlot by remember { mutableStateOf<RemoteButtonSlot?>(null) }
    var editingActionSlot by remember { mutableStateOf<RemoteButtonSlot?>(null) }

    LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Pemetaan Tombol Remote (Button Mapper)", style = MaterialTheme.typography.titleMedium, color = accent)
                    Text(
                        text = "Sesuaikan fungsi tombol remote Android TV atau tangkap tombol baru secara langsung.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                }
                OutlinedButton(
                    onClick = {
                        onUpdateSettings { it.copy(remoteMappings = defaultRemoteMappings()) }
                    },
                    modifier = Modifier.testTag("reset_remote_mapping_btn")
                ) {
                    Text("Reset")
                }
            }
        }

        items(RemoteButtonSlot.entries, key = { it.id }) { slot ->
            val currentMap = settings.remoteMappings[slot.id] ?: RemoteButtonMapping(
                keyCode = slot.defaultKeyCode,
                keyLabel = android.view.KeyEvent.keyCodeToString(slot.defaultKeyCode).removePrefix("KEYCODE_"),
                action = slot.defaultAction
            )
            Surface(
                color = SlateSurface.copy(alpha = 0.85f),
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(slot.label, style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                            Text(
                                text = "Tombol: ${currentMap.keyLabel} -> ${currentMap.action.label}",
                                style = MaterialTheme.typography.bodyMedium,
                                color = accent
                            )
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = { capturingSlot = slot },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("capture_key_${slot.id}")
                        ) {
                            Text("Tangkap Tombol", maxLines = 1)
                        }
                        Button(
                            onClick = { editingActionSlot = slot },
                            colors = ButtonDefaults.buttonColors(containerColor = accent),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("map_action_${slot.id}")
                        ) {
                            Text("Ubah Aksi", color = Color(0xFF0E141B), fontWeight = FontWeight.Bold, maxLines = 1)
                        }
                    }
                }
            }
        }
    }

    capturingSlot?.let { slot ->
        val focusRequester = remember { FocusRequester() }
        LaunchedEffect(slot) { focusRequester.requestFocus() }

        AlertDialog(
            onDismissRequest = { capturingSlot = null },
            title = { Text("Tekan Tombol Remote") },
            text = {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(SlateSurfaceElevated, RoundedCornerShape(8.dp))
                        .border(2.dp, accent, RoundedCornerShape(8.dp))
                        .focusRequester(focusRequester)
                        .focusable()
                        .onPreviewKeyEvent { ev ->
                            if (ev.type == KeyEventType.KeyDown) {
                                val code = ev.nativeKeyEvent.keyCode
                                // Ignore D-pad navigation & Back inside dialog so user can cancel if needed
                                if (code != android.view.KeyEvent.KEYCODE_BACK &&
                                    code != android.view.KeyEvent.KEYCODE_DPAD_CENTER &&
                                    code != android.view.KeyEvent.KEYCODE_ENTER
                                ) {
                                    val label = android.view.KeyEvent.keyCodeToString(code).removePrefix("KEYCODE_")
                                    onUpdateSettings { cfg ->
                                        val prev = cfg.remoteMappings[slot.id] ?: RemoteButtonMapping(
                                            slot.defaultKeyCode, label, slot.defaultAction
                                        )
                                        val nextMap = cfg.remoteMappings.toMutableMap()
                                        nextMap[slot.id] = prev.copy(keyCode = code, keyLabel = label)
                                        cfg.copy(remoteMappings = nextMap)
                                    }
                                    capturingSlot = null
                                    return@onPreviewKeyEvent true
                                }
                            }
                            false
                        }
                        .padding(16.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "Tekan tombol fisik pada remote Anda untuk dipetakan ke \"${slot.label}\"...",
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextPrimary
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { capturingSlot = null }) {
                    Text("Batal")
                }
            }
        )
    }

    editingActionSlot?.let { slot ->
        val currentMap = settings.remoteMappings[slot.id] ?: RemoteButtonMapping(
            slot.defaultKeyCode,
            android.view.KeyEvent.keyCodeToString(slot.defaultKeyCode).removePrefix("KEYCODE_"),
            slot.defaultAction
        )
        AlertDialog(
            onDismissRequest = { editingActionSlot = null },
            title = { Text("Pilih Aksi — ${slot.label}") },
            text = {
                LazyColumn(modifier = Modifier.heightIn(min = 120.dp, max = 210.dp)) {
                    items(RemoteAction.entries) { act ->
                        SettingsRadioRow(
                            label = act.label,
                            selected = currentMap.action == act,
                            onClick = {
                                onUpdateSettings { cfg ->
                                    val nextMap = cfg.remoteMappings.toMutableMap()
                                    nextMap[slot.id] = currentMap.copy(action = act)
                                    cfg.copy(remoteMappings = nextMap)
                                }
                                editingActionSlot = null
                            }
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { editingActionSlot = null }) {
                    Text("Tutup")
                }
            }
        )
    }
}

@Composable
private fun SettingsRootRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    highlighted: Boolean,
    testTag: String,
    onClick: () -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    val bg = when {
        focused || highlighted -> AmberFocus.copy(alpha = 0.72f)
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
            .testTag(testTag)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(icon, contentDescription = null, tint = TextPrimary, modifier = Modifier.size(22.dp))
            Spacer(Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Icon(
                imageVector = Icons.Filled.KeyboardDoubleArrowRight,
                contentDescription = null,
                tint = TextSecondary,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

@Composable
private fun SettingsRadioRow(
    label: String,
    selected: Boolean,
    subtitle: String = "",
    testTag: String = "",
    onClick: () -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(6.dp))
            .background(if (focused) AmberFocus.copy(alpha = 0.45f) else Color.Transparent)
            .border(
                width = if (focused) 1.5.dp else 0.dp,
                color = if (focused) AmberBright else Color.Transparent,
                shape = RoundedCornerShape(6.dp)
            )
            .onFocusChanged { focused = it.isFocused }
            .focusable()
            .clickable(onClick = onClick)
            .padding(vertical = 4.dp, horizontal = 4.dp)
            .then(if (testTag.isNotBlank()) Modifier.testTag(testTag) else Modifier),
        verticalAlignment = Alignment.CenterVertically
    ) {
        RadioButton(selected = selected, onClick = onClick)
        Spacer(Modifier.width(6.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.bodyLarge, color = TextPrimary)
            if (subtitle.isNotBlank()) {
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
            }
        }
    }
}

@Composable
private fun SettingsSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    var focused by remember { mutableStateOf(false) }
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(6.dp))
            .background(if (focused) AmberFocus.copy(alpha = 0.45f) else Color.Transparent)
            .border(
                width = if (focused) 1.5.dp else 0.dp,
                color = if (focused) AmberBright else Color.Transparent,
                shape = RoundedCornerShape(6.dp)
            )
            .onFocusChanged { focused = it.isFocused }
            .focusable()
            .clickable { onCheckedChange(!checked) }
            .padding(vertical = 6.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = TextPrimary)
            Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = TextSecondary)
        }
        Spacer(Modifier.width(8.dp))
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun EngineCodecCatalogRow(
    item: EngineCodecStatusItem,
    accent: Color,
    onToggle: (Boolean) -> Unit
) {
    val spec = item.spec
    val typeTag = if (spec.isVideo) "Video" else "Audio"
    val hwSwTag = if (spec.isSoftware) "SW" else "HW"
    val enabled = item.isEnabledInSettings
    Surface(
        color = SlateSurface.copy(alpha = if (enabled) 0.72f else 0.35f),
        shape = RoundedCornerShape(8.dp),
        border = BorderStroke(
            width = 1.dp,
            color = when {
                !enabled -> DividerSubtle.copy(alpha = 0.4f)
                item.isPresentOnDevice -> accent.copy(alpha = 0.45f)
                else -> DividerSubtle
            }
        ),
        modifier = Modifier
            .fillMaxWidth()
            .focusable()
            .clickable { onToggle(!enabled) }
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "${spec.number}. ${spec.name}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (enabled) TextPrimary else TextSecondary,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${spec.mimeType} • $typeTag ($hwSwTag) • ${if (item.isPresentOnDevice) "Perangkat" else "Engine"}",
                    style = MaterialTheme.typography.labelSmall,
                    color = TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Switch(
                checked = enabled,
                onCheckedChange = onToggle,
                modifier = Modifier.testTag("codec_toggle_${spec.name}")
            )
        }
    }
}

