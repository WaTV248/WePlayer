package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.aspectRatio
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
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardDoubleArrowRight
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.model.AppSettings
import com.example.data.model.Channel
import com.example.data.model.EpgProgram
import com.example.data.model.VisualStylePreset
import com.example.ui.components.ProgramArtworkBox
import com.example.ui.components.formatRelativeMinutes
import com.example.ui.components.formatTimeRange
import com.example.ui.theme.AmberBright
import com.example.ui.theme.AmberFocus
import com.example.ui.theme.CrimsonLive
import com.example.ui.theme.DividerSubtle
import com.example.ui.theme.EmeraldAction
import com.example.ui.theme.SlateCanvas
import com.example.ui.theme.SlateSurface
import com.example.ui.theme.SlateSurfaceElevated
import com.example.ui.theme.SteelBright
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

private data class ChannelScheduleDayBucket(
    val dayStartMs: Long,
    val label: String
)

/**
 * Overlay "Jadwal Acara Saluran" shown directly on top of the currently playing live channel
 * (with the live broadcast rendered behind it as the background, matching
 * `Contoh_jadwal_acara_saluran_5ca0740d.jpg`).
 */
@Composable
fun ChannelScheduleOverlay(
    channel: Channel?,
    channelPrograms: List<EpgProgram>,
    settings: AppSettings,
    onClose: () -> Unit,
    modifier: Modifier = Modifier
) {
    val accent = if (settings.visualStyle != VisualStylePreset.MARBLE_STEEL) AmberBright else SteelBright
    var query by remember { mutableStateOf("") }
    var searchExpanded by remember { mutableStateOf(false) }
    var dayMenuExpanded by remember { mutableStateOf(false) }
    val nowMs = System.currentTimeMillis()
    val todayStartMs = remember(nowMs) { channelStartOfDayMs(nowMs) }
    var selectedDayStartMs by remember(todayStartMs, channel?.id) { mutableLongStateOf(todayStartMs) }

    val searchedPrograms = remember(channelPrograms, query) {
        val base = if (query.isBlank()) {
            channelPrograms
        } else {
            channelPrograms.filter {
                it.title.contains(query, true) ||
                    it.subTitle.contains(query, true) ||
                    it.description.contains(query, true)
            }
        }
        base.sortedBy { it.startTimeMs }
    }

    val availableDays = remember(searchedPrograms, todayStartMs) {
        val starts = searchedPrograms
            .map { channelStartOfDayMs(it.startTimeMs) }
            .distinct()
            .sorted()
            .ifEmpty { listOf(todayStartMs) }
        starts.map { dayStart ->
            ChannelScheduleDayBucket(
                dayStartMs = dayStart,
                label = formatChannelDayLabel(dayStart, todayStartMs)
            )
        }
    }

    LaunchedEffect(availableDays) {
        if (availableDays.none { it.dayStartMs == selectedDayStartMs }) {
            selectedDayStartMs = availableDays.firstOrNull { it.dayStartMs >= todayStartMs }?.dayStartMs
                ?: availableDays.first().dayStartMs
        }
    }

    val dayPrograms = remember(searchedPrograms, selectedDayStartMs, todayStartMs, query, nowMs) {
        val dayEndMs = selectedDayStartMs + 86_400_000L
        val inDay = searchedPrograms.filter { prog ->
            prog.endTimeMs > selectedDayStartMs && prog.startTimeMs < dayEndMs
        }
        val effective = if (selectedDayStartMs == todayStartMs && query.isBlank()) {
            inDay.filter { it.endTimeMs >= nowMs - 1_800_000L }.ifEmpty { inDay }
        } else {
            inDay
        }
        effective.take(200)
    }

    var selectedProgramId by remember(channel?.id) { mutableStateOf<Long?>(null) }
    val selectedProgram = remember(dayPrograms, selectedProgramId, nowMs) {
        dayPrograms.firstOrNull { it.id == selectedProgramId }
            ?: dayPrograms.firstOrNull { it.isAiringAt(nowMs) }
            ?: dayPrograms.firstOrNull()
    }
    val selectedDayLabel = remember(availableDays, selectedDayStartMs, todayStartMs) {
        availableDays.firstOrNull { it.dayStartMs == selectedDayStartMs }?.label
            ?: formatChannelDayLabel(selectedDayStartMs, todayStartMs)
    }
    val breadcrumbText = remember(channel) {
        if (channel == null) ".. / Jadwal Acara Saluran"
        else ".. / ${channel.groupTitle.ifBlank { "Umum" }} / ${channel.name}"
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.72f))
            .clickable(enabled = false) {}
            .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal))
            .navigationBarsPadding()
            .testTag("channel_schedule_overlay")
    ) {
        val isSplitLayout = maxWidth >= 560.dp || (maxWidth > maxHeight && maxWidth >= 480.dp)
        val isShortLandscape = maxHeight < 460.dp

        if (isSplitLayout) {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 16.dp, vertical = if (isShortLandscape) 8.dp else 12.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                // LEFT PANE: Breadcrumb + Day Jumper + Search + Single-Channel Schedule List
                Column(
                    modifier = Modifier
                        .weight(0.54f)
                        .fillMaxHeight()
                ) {
                    ChannelScheduleHeader(
                        breadcrumb = breadcrumbText,
                        selectedDayLabel = selectedDayLabel,
                        availableDays = availableDays,
                        dayMenuExpanded = dayMenuExpanded,
                        searchExpanded = searchExpanded,
                        onToggleSearch = { searchExpanded = !searchExpanded },
                        onOpenDayMenu = { dayMenuExpanded = true },
                        onDismissDayMenu = { dayMenuExpanded = false },
                        onSelectDay = { dayStart ->
                            selectedDayStartMs = dayStart
                            dayMenuExpanded = false
                        },
                        onClose = onClose
                    )

                    if (searchExpanded || query.isNotBlank()) {
                        Spacer(Modifier.height(6.dp))
                        OutlinedTextField(
                            value = query,
                            onValueChange = { query = it },
                            placeholder = { Text("Cari acara pada saluran ini...") },
                            singleLine = true,
                            trailingIcon = {
                                if (query.isNotBlank()) {
                                    IconButton(onClick = { query = "" }) {
                                        Icon(Icons.Default.Close, contentDescription = "Hapus pencarian", tint = TextSecondary)
                                    }
                                }
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("channel_schedule_search_input")
                        )
                    }

                    Spacer(Modifier.height(6.dp))

                    if (dayPrograms.isEmpty()) {
                        EmptyChannelScheduleState()
                    } else {
                        LazyColumn(
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                            contentPadding = PaddingValues(bottom = 14.dp),
                            modifier = Modifier.fillMaxSize()
                        ) {
                            items(dayPrograms, key = { "${it.id}_${it.startTimeMs}" }) { prog ->
                                val isLiveNow = prog.isAiringAt(nowMs)
                                val isSelected = selectedProgram?.id == prog.id &&
                                    selectedProgram.startTimeMs == prog.startTimeMs
                                val isAgeRestricted = settings.parentalLockEnabled &&
                                    (prog.ageRating ?: 0) >= settings.parentalMinAgeRating

                                ChannelScheduleRow(
                                    program = prog,
                                    isLiveNow = isLiveNow,
                                    isSelected = isSelected,
                                    isAgeRestricted = isAgeRestricted,
                                    nowMs = nowMs,
                                    accent = accent,
                                    onSelectProgram = { selectedProgramId = prog.id },
                                    onResumeFullscreen = onClose
                                )
                            }
                        }
                    }
                }

                // RIGHT PANE: Top 16:9 Program Artwork (XMLTV <icon src>) + Bottom Detail Card
                Column(
                    modifier = Modifier
                        .weight(0.46f)
                        .fillMaxHeight(),
                    verticalArrangement = Arrangement.spacedBy(if (isShortLandscape) 8.dp else 12.dp)
                ) {
                    Surface(
                        color = SlateSurface.copy(alpha = 0.85f),
                        border = BorderStroke(1.dp, DividerSubtle),
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .then(if (isShortLandscape) Modifier.heightIn(max = 178.dp) else Modifier)
                            .aspectRatio(16f / 9f)
                            .testTag("channel_schedule_artwork")
                    ) {
                        ProgramArtworkBox(
                            iconUrl = selectedProgram?.iconUrl.orEmpty(),
                            programTitle = selectedProgram?.title ?: channel?.name.orEmpty(),
                            channel = channel,
                            enableOnlineFallback = settings.enableOnlineLogoFallback,
                            modifier = Modifier.fillMaxSize()
                        )
                    }

                    ChannelProgramDetailCard(
                        program = selectedProgram,
                        channelName = channel?.name ?: selectedProgram?.channelNameHint.orEmpty(),
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                    )
                }
            }
        } else {
            // PORTRAIT LAYOUT OVER LIVE BACKGROUND
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 12.dp, vertical = 10.dp)
            ) {
                ChannelScheduleHeader(
                    breadcrumb = breadcrumbText,
                    selectedDayLabel = selectedDayLabel,
                    availableDays = availableDays,
                    dayMenuExpanded = dayMenuExpanded,
                    searchExpanded = searchExpanded,
                    onToggleSearch = { searchExpanded = !searchExpanded },
                    onOpenDayMenu = { dayMenuExpanded = true },
                    onDismissDayMenu = { dayMenuExpanded = false },
                    onSelectDay = { dayStart ->
                        selectedDayStartMs = dayStart
                        dayMenuExpanded = false
                    },
                    onClose = onClose
                )

                if (searchExpanded || query.isNotBlank()) {
                    Spacer(Modifier.height(6.dp))
                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it },
                        placeholder = { Text("Cari acara pada saluran ini...") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("channel_schedule_search_input")
                    )
                }

                Spacer(Modifier.height(8.dp))
                Surface(
                    color = SlateSurface.copy(alpha = 0.85f),
                    border = BorderStroke(1.dp, DividerSubtle),
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(16f / 9f)
                        .testTag("channel_schedule_artwork")
                ) {
                    ProgramArtworkBox(
                        iconUrl = selectedProgram?.iconUrl.orEmpty(),
                        programTitle = selectedProgram?.title ?: channel?.name.orEmpty(),
                        channel = channel,
                        enableOnlineFallback = settings.enableOnlineLogoFallback,
                        modifier = Modifier.fillMaxSize()
                    )
                }

                if (selectedProgram != null) {
                    Spacer(Modifier.height(8.dp))
                    ChannelProgramDetailCard(
                        program = selectedProgram,
                        channelName = channel?.name ?: selectedProgram.channelNameHint,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 165.dp)
                    )
                }

                Spacer(Modifier.height(8.dp))
                if (dayPrograms.isEmpty()) {
                    EmptyChannelScheduleState()
                } else {
                    LazyColumn(
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                        contentPadding = PaddingValues(bottom = 16.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        items(dayPrograms, key = { "${it.id}_${it.startTimeMs}" }) { prog ->
                            val isLiveNow = prog.isAiringAt(nowMs)
                            val isSelected = selectedProgram?.id == prog.id &&
                                selectedProgram.startTimeMs == prog.startTimeMs
                            val isAgeRestricted = settings.parentalLockEnabled &&
                                (prog.ageRating ?: 0) >= settings.parentalMinAgeRating

                            ChannelScheduleRow(
                                program = prog,
                                isLiveNow = isLiveNow,
                                isSelected = isSelected,
                                isAgeRestricted = isAgeRestricted,
                                nowMs = nowMs,
                                accent = accent,
                                onSelectProgram = { selectedProgramId = prog.id },
                                onResumeFullscreen = onClose
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ChannelScheduleHeader(
    breadcrumb: String,
    selectedDayLabel: String,
    availableDays: List<ChannelScheduleDayBucket>,
    dayMenuExpanded: Boolean,
    searchExpanded: Boolean,
    onToggleSearch: () -> Unit,
    onOpenDayMenu: () -> Unit,
    onDismissDayMenu: () -> Unit,
    onSelectDay: (Long) -> Unit,
    onClose: () -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = breadcrumb,
                style = MaterialTheme.typography.titleMedium,
                color = TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            IconButton(
                onClick = onToggleSearch,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("channel_schedule_search_btn")
            ) {
                Icon(
                    imageVector = Icons.Default.Search,
                    contentDescription = "Cari Jadwal Saluran",
                    tint = if (searchExpanded) EmeraldAction else TextSecondary,
                    modifier = Modifier.size(20.dp)
                )
            }
            IconButton(
                onClick = onClose,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("channel_schedule_close_btn")
            ) {
                Icon(
                    imageVector = Icons.Default.Close,
                    contentDescription = "Tutup Jadwal Saluran",
                    tint = TextPrimary,
                    modifier = Modifier.size(20.dp)
                )
            }
        }

        Box(
            modifier = Modifier.fillMaxWidth(),
            contentAlignment = Alignment.CenterEnd
        ) {
            var dayFocused by remember { mutableStateOf(false) }
            Column(
                horizontalAlignment = Alignment.End,
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(if (dayFocused) AmberFocus.copy(alpha = 0.35f) else Color.Transparent)
                    .onFocusChanged { dayFocused = it.isFocused }
                    .focusable()
                    .clickable(onClick = onOpenDayMenu)
                    .padding(horizontal = 6.dp, vertical = 2.dp)
                    .testTag("channel_schedule_day_jumper")
            ) {
                Text(
                    text = selectedDayLabel,
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = EmeraldAction,
                    textAlign = TextAlign.End
                )
                Text(
                    text = "Tekan untuk melompat ke hari lain.",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary,
                    textAlign = TextAlign.End
                )
            }

            DropdownMenu(
                expanded = dayMenuExpanded,
                onDismissRequest = onDismissDayMenu
            ) {
                availableDays.forEach { bucket ->
                    DropdownMenuItem(
                        text = { Text(bucket.label) },
                        onClick = { onSelectDay(bucket.dayStartMs) }
                    )
                }
            }
        }
    }
}

@Composable
private fun ChannelScheduleRow(
    program: EpgProgram,
    isLiveNow: Boolean,
    isSelected: Boolean,
    isAgeRestricted: Boolean,
    nowMs: Long,
    accent: Color,
    onSelectProgram: () -> Unit,
    onResumeFullscreen: () -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    val bg = when {
        focused -> AmberFocus.copy(alpha = 0.45f)
        isSelected -> SlateSurface.copy(alpha = 0.72f)
        else -> Color.Transparent
    }
    val border = if (focused) BorderStroke(1.5.dp, accent) else null
    val epLine = program.episodeListLine

    Surface(
        color = bg,
        border = border,
        shape = RoundedCornerShape(8.dp),
        modifier = Modifier
            .fillMaxWidth()
            .minimumInteractiveComponentSize()
            .onFocusChanged { focused = it.isFocused }
            .focusable()
            .clickable {
                if (isSelected && isLiveNow) onResumeFullscreen()
                else onSelectProgram()
            }
            .testTag("channel_schedule_row_${program.id}")
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 6.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier.width(44.dp),
                    contentAlignment = Alignment.Center
                ) {
                    if (isLiveNow) {
                        Box(
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .size(34.dp)
                                .clip(CircleShape)
                                .background(EmeraldAction)
                                .clickable(onClick = onResumeFullscreen),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.PlayArrow,
                                contentDescription = "Kembali ke Siaran",
                                tint = SlateCanvas,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                }

                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = formatTimeRange(program.startTimeMs, program.endTimeMs),
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary,
                            maxLines = 1
                        )
                        if (!isLiveNow && program.startTimeMs > nowMs) {
                            Text(
                                text = formatRelativeMinutes(program.startTimeMs, nowMs),
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary,
                                maxLines = 1
                            )
                        }
                        if (isAgeRestricted) {
                            Text(
                                text = "${program.ageRating}+",
                                style = MaterialTheme.typography.labelSmall,
                                color = CrimsonLive,
                                modifier = Modifier
                                    .background(SlateSurfaceElevated, RoundedCornerShape(4.dp))
                                    .padding(horizontal = 4.dp, vertical = 1.dp)
                            )
                        }
                    }

                    Text(
                        text = program.title,
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = if (isLiveNow) EmeraldAction else TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )

                    if (epLine.isNotBlank()) {
                        Text(
                            text = epLine,
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    if (isLiveNow) {
                        Spacer(Modifier.height(5.dp))
                        LinearProgressIndicator(
                            progress = { program.progressFraction(nowMs) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(2.5.dp)
                                .clip(RoundedCornerShape(2.dp)),
                            color = Color.White.copy(alpha = 0.78f),
                            trackColor = Color.White.copy(alpha = 0.16f)
                        )
                    }
                }

                Spacer(Modifier.width(8.dp))
                Icon(
                    imageVector = Icons.Filled.KeyboardDoubleArrowRight,
                    contentDescription = null,
                    tint = TextMuted,
                    modifier = Modifier.size(18.dp)
                )
            }
            HorizontalDivider(color = DividerSubtle.copy(alpha = 0.35f), thickness = 0.5.dp)
        }
    }
}

@Composable
private fun ChannelProgramDetailCard(
    program: EpgProgram?,
    channelName: String,
    modifier: Modifier = Modifier
) {
    Surface(
        color = SlateSurface.copy(alpha = 0.84f),
        border = BorderStroke(1.dp, DividerSubtle),
        shape = RoundedCornerShape(8.dp),
        modifier = modifier.testTag("channel_schedule_detail_card")
    ) {
        if (program == null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(14.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "Belum ada rincian program untuk saluran ini",
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextSecondary,
                    textAlign = TextAlign.Center
                )
            }
        } else {
            val episodeMeta = program.seasonEpisodeDetailLine
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(12.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                if (channelName.isNotBlank()) {
                    Text(
                        text = channelName,
                        style = MaterialTheme.typography.labelMedium,
                        color = TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Text(
                    text = program.title,
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = EmeraldAction,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                if (episodeMeta.isNotBlank()) {
                    Text(
                        text = episodeMeta,
                        style = MaterialTheme.typography.bodyMedium,
                        color = EmeraldAction,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Spacer(Modifier.height(2.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(SlateSurfaceElevated.copy(alpha = 0.65f), RoundedCornerShape(4.dp))
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = program.durationMinutesLabel,
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                        color = TextPrimary
                    )
                    Text(
                        text = program.category.ifBlank { "Umum" }.lowercase(),
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    if (program.ageRating != null && program.ageRating > 0) {
                        Text(
                            text = "${program.ageRating}+",
                            style = MaterialTheme.typography.labelSmall,
                            color = AmberBright
                        )
                    }
                }

                Spacer(Modifier.height(4.dp))
                Text(
                    text = program.description.ifBlank { "Tidak ada sinopsis program." },
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextPrimary
                )
            }
        }
    }
}

@Composable
private fun EmptyChannelScheduleState() {
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(
                Icons.Default.CalendarMonth,
                contentDescription = null,
                tint = TextMuted,
                modifier = Modifier.size(52.dp)
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = "Belum ada data jadwal acara untuk saluran ini",
                style = MaterialTheme.typography.titleMedium,
                color = TextPrimary,
                textAlign = TextAlign.Center
            )
        }
    }
}

private fun channelStartOfDayMs(timeMs: Long): Long {
    val cal = Calendar.getInstance().apply {
        this.timeInMillis = timeMs
        set(Calendar.HOUR_OF_DAY, 0)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }
    return cal.timeInMillis
}

private fun formatChannelDayLabel(dayStartMs: Long, todayStartMs: Long): String {
    val diffDays = ((dayStartMs - todayStartMs) / 86_400_000L).toInt()
    return when (diffDays) {
        0 -> "Hari ini"
        1 -> "Besok"
        -1 -> "Kemarin"
        else -> SimpleDateFormat("EEE, dd MMM", Locale("id", "ID")).format(Date(dayStartMs))
    }
}
