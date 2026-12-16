package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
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
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.data.model.AppSettings
import com.example.data.model.Channel
import com.example.data.model.EpgProgram
import com.example.data.model.VisualStylePreset
import com.example.ui.components.ChannelLogoBox
import com.example.ui.components.ProgramArtworkBox
import com.example.ui.components.formatTimeRange
import com.example.ui.theme.AmberBright
import com.example.ui.theme.AmberFocus
import com.example.ui.theme.CrimsonLive
import com.example.ui.theme.DividerSubtle
import com.example.ui.theme.SlateCanvas
import com.example.ui.theme.SlateSurface
import com.example.ui.theme.SlateSurfaceElevated
import com.example.ui.theme.SteelBright
import com.example.ui.theme.SteelFocus
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

private data class EpgDayBucket(
    val dayStartMs: Long,
    val label: String
)

private data class EpgChannelGuideRow(
    val channel: Channel,
    val programs: List<EpgProgram>
)

private const val DP_PER_MINUTE = 4.2f
private const val SLOT_MINUTES = 30
private const val WINDOW_HOURS = 12

/**
 * Menu "Jadwal Acara" opened from Home / Top Bar, displaying the multi-channel TV Guide
 * timeline grid with selected program artwork (<icon src> from XMLTV), subtitle,
 * duration, and synopsis at the top (matching `Contoh_Menu_Jadwal_Acara_2d02b269.jpeg`).
 */
@Composable
fun EpgScheduleScreen(
    channels: List<Channel>,
    programs: List<EpgProgram>,
    settings: AppSettings,
    matchesChannel: (Channel, EpgProgram) -> Boolean,
    onTuneChannel: (Channel) -> Unit
) {
    val useAmber = settings.visualStyle != VisualStylePreset.MARBLE_STEEL
    val accent = if (useAmber) AmberBright else SteelBright
    val focusFill = if (useAmber) AmberFocus else SteelFocus

    var query by remember { mutableStateOf("") }
    var searchExpanded by remember { mutableStateOf(false) }
    var dayMenuExpanded by remember { mutableStateOf(false) }
    var groupMenuExpanded by remember { mutableStateOf(false) }

    val nowMs = System.currentTimeMillis()
    val todayStartMs = remember(nowMs) { startOfDayMs(nowMs) }
    var selectedDayStartMs by remember(todayStartMs) { mutableLongStateOf(todayStartMs) }

    val categories = remember(channels) {
        val groups = channels.map { it.groupTitle.ifBlank { "Umum" } }.distinct().sorted()
        listOf("Semua Saluran") + groups
    }
    var selectedCategory by remember(categories) {
        mutableStateOf(categories.firstOrNull() ?: "Semua Saluran")
    }

    LaunchedEffect(categories) {
        if (selectedCategory !in categories) {
            selectedCategory = categories.firstOrNull() ?: "Semua Saluran"
        }
    }

    val availableDays = remember(programs, todayStartMs) {
        val starts = programs
            .map { startOfDayMs(it.startTimeMs) }
            .distinct()
            .sorted()
            .ifEmpty { listOf(todayStartMs) }
        starts.map { dayStart ->
            EpgDayBucket(
                dayStartMs = dayStart,
                label = formatDayBucketLabel(dayStart, todayStartMs)
            )
        }
    }

    LaunchedEffect(availableDays) {
        if (availableDays.none { it.dayStartMs == selectedDayStartMs }) {
            selectedDayStartMs = availableDays.firstOrNull { it.dayStartMs >= todayStartMs }?.dayStartMs
                ?: availableDays.first().dayStartMs
        }
    }

    val timelineWindowStartMs = remember(selectedDayStartMs, todayStartMs, nowMs) {
        if (selectedDayStartMs == todayStartMs) {
            val thirtyMinMs = SLOT_MINUTES * 60_000L
            ((nowMs / thirtyMinMs) * thirtyMinMs) - thirtyMinMs
        } else {
            selectedDayStartMs + 6 * 3600_000L
        }
    }
    val timelineWindowEndMs = remember(timelineWindowStartMs) {
        timelineWindowStartMs + WINDOW_HOURS * 3600_000L
    }
    val totalMinutes = remember(timelineWindowStartMs, timelineWindowEndMs) {
        ((timelineWindowEndMs - timelineWindowStartMs) / 60_000L).toInt().coerceAtLeast(60)
    }
    val totalTimelineWidth = remember(totalMinutes) { (totalMinutes * DP_PER_MINUTE).dp }
    val slotHeaders = remember(timelineWindowStartMs, timelineWindowEndMs) {
        val list = mutableListOf<Long>()
        var t = timelineWindowStartMs
        val stepMs = SLOT_MINUTES * 60_000L
        while (t < timelineWindowEndMs) {
            list.add(t)
            t += stepMs
        }
        list
    }

    val guideRows = remember(channels, programs, selectedCategory, query, timelineWindowStartMs, timelineWindowEndMs) {
        val scopedChannels = if (selectedCategory == "Semua Saluran") {
            channels
        } else {
            channels.filter { it.groupTitle.ifBlank { "Umum" } == selectedCategory }
        }

        val rows = scopedChannels.map { ch ->
            val chPrograms = programs.filter { prog ->
                matchesChannel(ch, prog) &&
                    prog.endTimeMs > timelineWindowStartMs &&
                    prog.startTimeMs < timelineWindowEndMs
            }.sortedBy { it.startTimeMs }
            EpgChannelGuideRow(channel = ch, programs = chPrograms)
        }

        if (query.isBlank()) {
            rows
        } else {
            rows.filter { row ->
                row.channel.name.contains(query, true) ||
                    row.channel.groupTitle.contains(query, true) ||
                    row.programs.any {
                        it.title.contains(query, true) ||
                            it.subTitle.contains(query, true)
                    }
            }
        }
    }

    var selectedCell by remember(selectedCategory, selectedDayStartMs) {
        mutableStateOf<Pair<Channel, EpgProgram?>?>(null)
    }
    val resolvedSelection = remember(guideRows, selectedCell, nowMs) {
        val explicit = selectedCell?.let { (ch, prog) ->
            guideRows.firstOrNull { it.channel.id == ch.id }?.let { row ->
                val matchedProg = prog?.let { p ->
                    row.programs.firstOrNull { it.id == p.id && it.startTimeMs == p.startTimeMs }
                } ?: row.programs.firstOrNull { it.isAiringAt(nowMs) } ?: row.programs.firstOrNull()
                row.channel to matchedProg
            }
        }
        if (explicit != null) {
            explicit
        } else {
            val firstWithProg = guideRows.firstOrNull { it.programs.isNotEmpty() }
            if (firstWithProg != null) {
                val p = firstWithProg.programs.firstOrNull { it.isAiringAt(nowMs) }
                    ?: firstWithProg.programs.firstOrNull()
                firstWithProg.channel to p
            } else {
                guideRows.firstOrNull()?.let { it.channel to null }
            }
        }
    }

    val selectedChannel = resolvedSelection?.first
    val selectedProgram = resolvedSelection?.second
    val selectedDayLabel = remember(availableDays, selectedDayStartMs, todayStartMs) {
        availableDays.firstOrNull { it.dayStartMs == selectedDayStartMs }?.label
            ?: formatDayBucketLabel(selectedDayStartMs, todayStartMs)
    }

    val timelineScrollState = rememberScrollState()
    val nowTimeHeader = remember(nowMs) {
        SimpleDateFormat("EEE, d MMM HH:mm", Locale("id", "ID")).format(Date(nowMs))
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .navigationBarsPadding()
    ) {
        val isWide = maxWidth >= 540.dp || maxWidth > maxHeight
        val isShortLandscape = maxHeight < 460.dp
        val channelColWidth = if (isWide) 168.dp else 118.dp
        val slotWidth = (SLOT_MINUTES * DP_PER_MINUTE).dp
        val rowHeight = if (isShortLandscape) 56.dp else 64.dp

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = if (isWide) 14.dp else 8.dp, vertical = if (isShortLandscape) 4.dp else 8.dp)
        ) {
            // TOP FEATURED STRIP: Artwork (<icon src>) + Title/Subtitle/Duration + Synopsis
            Surface(
                color = SlateSurface.copy(alpha = 0.84f),
                border = BorderStroke(1.dp, DividerSubtle),
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("epg_featured_program_banner")
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(if (isShortLandscape) 8.dp else 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .width(if (isShortLandscape) 136.dp else if (isWide) 176.dp else 120.dp)
                            .aspectRatio(16f / 9f)
                            .clip(RoundedCornerShape(6.dp))
                            .border(1.dp, DividerSubtle, RoundedCornerShape(6.dp))
                            .clickable(enabled = selectedChannel != null) {
                                selectedChannel?.let(onTuneChannel)
                            }
                            .testTag("epg_featured_artwork")
                    ) {
                        ProgramArtworkBox(
                            iconUrl = selectedProgram?.iconUrl.orEmpty(),
                            programTitle = selectedProgram?.title ?: selectedChannel?.name.orEmpty(),
                            channel = selectedChannel,
                            enableOnlineFallback = settings.enableOnlineLogoFallback,
                            modifier = Modifier.fillMaxSize()
                        )
                    }

                    Column(
                        modifier = Modifier.weight(if (isWide) 0.42f else 1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            text = selectedProgram?.title
                                ?: selectedChannel?.name
                                ?: "Jadwal Acara Semua Saluran",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            color = TextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        val subtitleLine = selectedProgram?.seasonEpisodeDetailLine?.ifBlank {
                            selectedProgram.subTitle
                        }.orEmpty()
                        if (subtitleLine.isNotBlank()) {
                            Text(
                                text = subtitleLine,
                                style = MaterialTheme.typography.bodyMedium,
                                color = accent,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            if (selectedProgram != null) {
                                Text(
                                    text = selectedProgram.durationMinutesLabel,
                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                    color = TextPrimary
                                )
                            }
                            if (selectedChannel != null) {
                                Text(
                                    text = selectedChannel.name,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = TextSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false)
                                )
                            }
                            if (selectedChannel != null && !isWide) {
                                IconButton(
                                    onClick = { onTuneChannel(selectedChannel) },
                                    modifier = Modifier.minimumInteractiveComponentSize()
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.PlayArrow,
                                        contentDescription = "Putar Saluran",
                                        tint = accent
                                    )
                                }
                            }
                        }
                        if (!isWide && !selectedProgram?.description.isNullOrBlank()) {
                            Text(
                                text = selectedProgram?.description.orEmpty(),
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    if (isWide) {
                        Column(
                            modifier = Modifier
                                .weight(0.58f)
                                .heightIn(max = if (isShortLandscape) 86.dp else 108.dp)
                                .verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = selectedProgram?.description?.ifBlank {
                                    "Tidak ada deskripsi program."
                                } ?: "Pilih acara pada tabel jadwal di bawah untuk melihat rincian dan gambar program.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = TextPrimary
                            )
                            if (selectedChannel != null) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.End
                                ) {
                                    Button(
                                        onClick = { onTuneChannel(selectedChannel) },
                                        colors = ButtonDefaults.buttonColors(containerColor = accent),
                                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                                        modifier = Modifier
                                            .minimumInteractiveComponentSize()
                                            .testTag("epg_tune_selected_btn")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.PlayArrow,
                                            contentDescription = null,
                                            tint = SlateCanvas,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Spacer(Modifier.width(4.dp))
                                        Text(
                                            text = "Putar ${selectedChannel.name}",
                                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                            color = SlateCanvas,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(if (isShortLandscape) 4.dp else 8.dp))

            // GROUP SELECTOR (< Group >) + DAY JUMPER + SEARCH
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Box {
                    Surface(
                        color = SlateSurface.copy(alpha = 0.72f),
                        shape = RoundedCornerShape(6.dp),
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .clickable { dayMenuExpanded = true }
                            .testTag("epg_day_jumper")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.CalendarMonth,
                                contentDescription = "Pilih Hari",
                                tint = accent,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = selectedDayLabel,
                                style = MaterialTheme.typography.labelMedium,
                                color = TextPrimary
                            )
                        }
                    }
                    DropdownMenu(
                        expanded = dayMenuExpanded,
                        onDismissRequest = { dayMenuExpanded = false }
                    ) {
                        availableDays.forEach { bucket ->
                            DropdownMenuItem(
                                text = { Text(bucket.label) },
                                onClick = {
                                    selectedDayStartMs = bucket.dayStartMs
                                    dayMenuExpanded = false
                                }
                            )
                        }
                    }
                }

                // Centered < Category > pager
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Spacer(Modifier.weight(1f))
                    IconButton(
                        onClick = {
                            val curIdx = categories.indexOf(selectedCategory).coerceAtLeast(0)
                            val prevIdx = (curIdx - 1 + categories.size) % categories.size
                            selectedCategory = categories[prevIdx]
                        },
                        modifier = Modifier.minimumInteractiveComponentSize()
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                            contentDescription = "Grup Sebelumnya",
                            tint = TextSecondary
                        )
                    }

                    Box {
                        Surface(
                            color = SlateSurface.copy(alpha = 0.65f),
                            shape = RoundedCornerShape(6.dp),
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .clickable { groupMenuExpanded = true }
                                .testTag("epg_group_selector")
                        ) {
                            Text(
                                text = selectedCategory,
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = TextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                            )
                        }
                        DropdownMenu(
                            expanded = groupMenuExpanded,
                            onDismissRequest = { groupMenuExpanded = false }
                        ) {
                            categories.forEach { cat ->
                                DropdownMenuItem(
                                    text = { Text(cat) },
                                    onClick = {
                                        selectedCategory = cat
                                        groupMenuExpanded = false
                                    }
                                )
                            }
                        }
                    }

                    IconButton(
                        onClick = {
                            val curIdx = categories.indexOf(selectedCategory).coerceAtLeast(0)
                            val nextIdx = (curIdx + 1) % categories.size
                            selectedCategory = categories[nextIdx]
                        },
                        modifier = Modifier.minimumInteractiveComponentSize()
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                            contentDescription = "Grup Berikutnya",
                            tint = TextSecondary
                        )
                    }
                    Spacer(Modifier.weight(1f))
                }

                IconButton(
                    onClick = { searchExpanded = !searchExpanded },
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("epg_toggle_search_btn")
                ) {
                    Icon(
                        imageVector = Icons.Default.Search,
                        contentDescription = "Cari Jadwal Acara",
                        tint = if (searchExpanded || query.isNotBlank()) accent else TextSecondary
                    )
                }
            }

            if (searchExpanded || query.isNotBlank()) {
                Spacer(Modifier.height(4.dp))
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text("Cari judul acara atau nama saluran...") },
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
                        .testTag("epg_search_input")
                )
            }

            Spacer(Modifier.height(4.dp))

            if (guideRows.isEmpty()) {
                EmptyGuideMatrixState()
            } else {
                // TIMELINE HEADER ROW (Current time + 30-min ruler)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(SlateSurfaceElevated.copy(alpha = 0.72f))
                        .height(34.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .width(channelColWidth)
                            .fillMaxHeight()
                            .border(0.5.dp, DividerSubtle)
                            .padding(horizontal = 8.dp),
                        contentAlignment = Alignment.CenterStart
                    ) {
                        Text(
                            text = nowTimeHeader,
                            style = MaterialTheme.typography.labelMedium,
                            color = TextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .horizontalScroll(timelineScrollState)
                    ) {
                        slotHeaders.forEach { slotStartMs ->
                            Box(
                                modifier = Modifier
                                    .width(slotWidth)
                                    .fillMaxHeight()
                                    .border(0.5.dp, DividerSubtle.copy(alpha = 0.55f))
                                    .padding(horizontal = 8.dp),
                                contentAlignment = Alignment.CenterStart
                            ) {
                                Text(
                                    text = formatTimeLabel(slotStartMs),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = TextSecondary,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }

                HorizontalDivider(color = DividerSubtle)

                // CHANNEL ROWS + PROGRAM CELLS MATRIX
                LazyColumn(
                    contentPadding = PaddingValues(bottom = 14.dp),
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .testTag("epg_timeline_grid")
                ) {
                    items(guideRows, key = { it.channel.id }) { row ->
                        val isRowChannelSelected = selectedChannel?.id == row.channel.id
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(rowHeight),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            // Fixed Channel Column
                            var chFocused by remember { mutableStateOf(false) }
                            Row(
                                modifier = Modifier
                                    .width(channelColWidth)
                                    .fillMaxHeight()
                                    .background(
                                        when {
                                            chFocused -> focusFill.copy(alpha = 0.55f)
                                            isRowChannelSelected -> SlateSurface.copy(alpha = 0.90f)
                                            else -> SlateSurface.copy(alpha = 0.55f)
                                        }
                                    )
                                    .border(
                                        width = if (chFocused) 1.5.dp else 0.5.dp,
                                        color = if (chFocused) accent else DividerSubtle.copy(alpha = 0.55f)
                                    )
                                    .onFocusChanged { chFocused = it.isFocused }
                                    .focusable()
                                    .clickable {
                                        if (isRowChannelSelected) {
                                            onTuneChannel(row.channel)
                                        } else {
                                            val airing = row.programs.firstOrNull { it.isAiringAt(nowMs) }
                                                ?: row.programs.firstOrNull()
                                            selectedCell = row.channel to airing
                                        }
                                    }
                                    .padding(horizontal = 6.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                ChannelLogoBox(
                                    channel = row.channel,
                                    showWhiteBox = settings.showWhiteLogoBox,
                                    showChannelNumber = settings.showChannelNumbers,
                                    enableOnlineFallback = settings.enableOnlineLogoFallback,
                                    width = if (isWide) 46.dp else 36.dp,
                                    height = if (isWide) 36.dp else 30.dp
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = row.channel.name,
                                    style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                                    color = if (isRowChannelSelected) TextPrimary else TextSecondary,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }

                            // Synchronized Horizontal Timeline Track
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight()
                                    .horizontalScroll(timelineScrollState)
                            ) {
                                TimelineChannelCellsTrack(
                                    channel = row.channel,
                                    programs = row.programs,
                                    windowStartMs = timelineWindowStartMs,
                                    windowEndMs = timelineWindowEndMs,
                                    totalWidth = totalTimelineWidth,
                                    nowMs = nowMs,
                                    selectedProgram = if (isRowChannelSelected) selectedProgram else null,
                                    accent = accent,
                                    focusFill = focusFill,
                                    onClickProgram = { prog ->
                                        val same = isRowChannelSelected &&
                                            selectedProgram?.id == prog.id &&
                                            selectedProgram.startTimeMs == prog.startTimeMs
                                        if (same) {
                                            onTuneChannel(row.channel)
                                        } else {
                                            selectedCell = row.channel to prog
                                        }
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TimelineChannelCellsTrack(
    channel: Channel,
    programs: List<EpgProgram>,
    windowStartMs: Long,
    windowEndMs: Long,
    totalWidth: Dp,
    nowMs: Long,
    selectedProgram: EpgProgram?,
    accent: Color,
    focusFill: Color,
    onClickProgram: (EpgProgram) -> Unit
) {
    Box(
        modifier = Modifier
            .width(totalWidth)
            .fillMaxHeight()
            .background(SlateCanvas.copy(alpha = 0.45f))
    ) {
        if (programs.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .border(0.5.dp, DividerSubtle.copy(alpha = 0.4f))
                    .padding(horizontal = 12.dp),
                contentAlignment = Alignment.CenterStart
            ) {
                Text(
                    text = "Belum ada data jadwal untuk ${channel.name}",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextMuted,
                    maxLines = 1
                )
            }
        } else {
            programs.forEach { prog ->
                val clampedStart = maxOf(prog.startTimeMs, windowStartMs)
                val clampedEnd = minOf(prog.endTimeMs, windowEndMs)
                if (clampedEnd > clampedStart) {
                    val offsetMin = (clampedStart - windowStartMs) / 60_000f
                    val durMin = ((clampedEnd - clampedStart) / 60_000f).coerceAtLeast(10f)
                    val xOffset = (offsetMin * DP_PER_MINUTE).dp
                    val cellWidth = (durMin * DP_PER_MINUTE).dp

                    val isSelected = selectedProgram?.id == prog.id &&
                        selectedProgram.startTimeMs == prog.startTimeMs
                    val isLiveNow = prog.isAiringAt(nowMs)
                    var focused by remember { mutableStateOf(false) }

                    val cellBg = when {
                        focused || isSelected -> focusFill.copy(alpha = 0.72f)
                        else -> SlateSurface.copy(alpha = 0.65f)
                    }
                    val cellBorder = when {
                        focused -> BorderStroke(1.5.dp, accent)
                        isSelected -> BorderStroke(1.dp, accent.copy(alpha = 0.9f))
                        else -> BorderStroke(0.5.dp, DividerSubtle.copy(alpha = 0.55f))
                    }

                    Surface(
                        color = cellBg,
                        border = cellBorder,
                        modifier = Modifier
                            .offset(x = xOffset)
                            .width(cellWidth)
                            .fillMaxHeight()
                            .onFocusChanged { focused = it.isFocused }
                            .focusable()
                            .clickable { onClickProgram(prog) }
                            .testTag("epg_cell_${prog.id}")
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(horizontal = 8.dp, vertical = 5.dp),
                            verticalArrangement = Arrangement.Center
                        ) {
                            val titleWithSub = buildString {
                                append(prog.title)
                                if (prog.subTitle.isNotBlank()) append(" — ${prog.subTitle}")
                            }
                            Text(
                                text = titleWithSub,
                                style = MaterialTheme.typography.bodyMedium.copy(
                                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal
                                ),
                                color = if (isSelected || focused) TextPrimary else TextPrimary.copy(alpha = 0.9f),
                                maxLines = if (isSelected && isLiveNow) 1 else 2,
                                overflow = TextOverflow.Ellipsis
                            )

                            if (isSelected && isLiveNow) {
                                Spacer(Modifier.height(3.dp))
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text(
                                        text = formatTimeRange(prog.startTimeMs, prog.endTimeMs),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = TextPrimary,
                                        maxLines = 1
                                    )
                                    LinearProgressIndicator(
                                        progress = { prog.progressFraction(nowMs) },
                                        modifier = Modifier
                                            .weight(1f, fill = false)
                                            .width(68.dp)
                                            .height(3.dp)
                                            .clip(RoundedCornerShape(2.dp)),
                                        color = Color.White,
                                        trackColor = Color.White.copy(alpha = 0.28f)
                                    )
                                    Text(
                                        text = prog.remainingMinutesLabel(nowMs),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = TextPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            } else if (isSelected) {
                                Text(
                                    text = "${formatTimeRange(prog.startTimeMs, prog.endTimeMs)} • ${prog.durationMinutesLabel}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = accent,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }
            }
        }

        if (nowMs in windowStartMs..windowEndMs) {
            val nowOffsetDp = (((nowMs - windowStartMs) / 60_000f) * DP_PER_MINUTE).dp
            Box(
                modifier = Modifier
                    .offset(x = nowOffsetDp)
                    .width(2.dp)
                    .fillMaxHeight()
                    .background(CrimsonLive.copy(alpha = 0.85f))
            )
        }
    }
}

@Composable
private fun EmptyGuideMatrixState() {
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
                text = "Belum ada saluran atau data jadwal acara",
                style = MaterialTheme.typography.titleMedium,
                color = TextPrimary,
                textAlign = TextAlign.Center
            )
        }
    }
}

private fun startOfDayMs(timeMs: Long): Long {
    val cal = Calendar.getInstance().apply {
        this.timeInMillis = timeMs
        set(Calendar.HOUR_OF_DAY, 0)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }
    return cal.timeInMillis
}

private fun formatTimeLabel(timeMs: Long): String {
    return SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(timeMs))
}

private fun formatDayBucketLabel(dayStartMs: Long, todayStartMs: Long): String {
    val diffDays = ((dayStartMs - todayStartMs) / 86_400_000L).toInt()
    return when (diffDays) {
        0 -> "Hari ini"
        1 -> "Besok"
        -1 -> "Kemarin"
        else -> SimpleDateFormat("EEE, dd MMM", Locale("id", "ID")).format(Date(dayStartMs))
    }
}
