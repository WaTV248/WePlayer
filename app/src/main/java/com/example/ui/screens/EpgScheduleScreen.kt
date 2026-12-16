package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import com.example.ui.components.ChannelLogoBox
import com.example.ui.components.formatTimeRange
import com.example.ui.theme.AmberBright
import com.example.ui.theme.CrimsonLive
import com.example.ui.theme.SlateSurface
import com.example.ui.theme.SlateSurfaceElevated
import com.example.ui.theme.SteelBright
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary

@Composable
fun EpgScheduleScreen(
    channels: List<Channel>,
    programs: List<EpgProgram>,
    settings: AppSettings,
    onTuneChannel: (Channel) -> Unit
) {
    val accent = if (settings.visualStyle != com.example.data.model.VisualStylePreset.MARBLE_STEEL) {
        AmberBright
    } else SteelBright
    var query by remember { mutableStateOf("") }
    val nowMs = System.currentTimeMillis()

    val channelByTvgOrName = remember(channels) {
        channels.associateBy { it.tvgId.ifBlank { it.name }.lowercase() }
    }

    val filteredPrograms = remember(programs, query) {
        val base = programs.filter { it.endTimeMs >= nowMs - 3600_000L }
        if (query.isBlank()) base.take(150)
        else base.filter {
            it.title.contains(query, true) ||
                it.channelNameHint.contains(query, true) ||
                it.channelTvgId.contains(query, true)
        }.take(150)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .navigationBarsPadding()
            .padding(horizontal = 16.dp, vertical = 10.dp)
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Text(
                text = "Jadwal Acara",
                style = MaterialTheme.typography.headlineMedium,
                color = TextPrimary
            )
            Text(
                text = "${programs.size} program dimuat • Batas usia kunci: ${settings.parentalMinAgeRating}+",
                style = MaterialTheme.typography.bodyMedium,
                color = TextSecondary
            )
        }

        Spacer(Modifier.height(10.dp))

        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            placeholder = { Text("Cari judul acara atau nama saluran...") },
            singleLine = true,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("epg_search_input")
        )

        Spacer(Modifier.height(10.dp))

        if (filteredPrograms.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(
                        Icons.Default.CalendarMonth,
                        contentDescription = null,
                        tint = TextMuted,
                        modifier = Modifier.size(56.dp)
                    )
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = "Belum ada data jadwal acara",
                        style = MaterialTheme.typography.titleMedium,
                        color = TextPrimary
                    )
                }
            }
        } else {
            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(bottom = 16.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                items(filteredPrograms) { prog ->
                    val matchedChannel = channels.firstOrNull { ch ->
                        (ch.tvgId.isNotBlank() && ch.tvgId.equals(prog.channelTvgId, true)) ||
                            ch.name.equals(prog.channelNameHint, true) ||
                            ch.name.equals(prog.channelTvgId, true)
                    } ?: channelByTvgOrName[prog.channelTvgId.lowercase()]

                    val isLiveNow = prog.isAiringAt(nowMs)
                    val isAgeRestricted = settings.parentalLockEnabled &&
                        (prog.ageRating ?: 0) >= settings.parentalMinAgeRating

                    Surface(
                        color = SlateSurface.copy(alpha = 0.85f),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(enabled = matchedChannel != null) {
                                matchedChannel?.let(onTuneChannel)
                            }
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (matchedChannel != null) {
                                ChannelLogoBox(
                                    channel = matchedChannel,
                                    showWhiteBox = settings.showWhiteLogoBox,
                                    showChannelNumber = settings.showChannelNumbers,
                                    enableOnlineFallback = settings.enableOnlineLogoFallback,
                                    isLocked = isAgeRestricted,
                                    width = 68.dp,
                                    height = 54.dp
                                )
                                Spacer(Modifier.width(12.dp))
                            }

                            Column(modifier = Modifier.weight(1f)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text(
                                        text = formatTimeRange(prog.startTimeMs, prog.endTimeMs),
                                        style = MaterialTheme.typography.labelMedium,
                                        color = if (isLiveNow) accent else TextSecondary
                                    )
                                    if (isLiveNow) {
                                        Text(
                                            text = "TAYANG",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = Color.White,
                                            modifier = Modifier
                                                .background(CrimsonLive, RoundedCornerShape(4.dp))
                                                .padding(horizontal = 6.dp, vertical = 2.dp)
                                        )
                                    }
                                    if (prog.ageRating != null && prog.ageRating > 0) {
                                        Text(
                                            text = "${prog.ageRating}+",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = if (isAgeRestricted) CrimsonLive else AmberBright,
                                            modifier = Modifier
                                                .background(SlateSurfaceElevated, RoundedCornerShape(4.dp))
                                                .padding(horizontal = 6.dp, vertical = 2.dp)
                                        )
                                    }
                                }
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    text = prog.title,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = TextPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "${matchedChannel?.name ?: prog.channelNameHint.ifBlank { prog.channelTvgId }} • ${prog.category}",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = TextSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (isLiveNow) {
                                    Spacer(Modifier.height(6.dp))
                                    LinearProgressIndicator(
                                        progress = { prog.progressFraction(nowMs) },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(3.dp)
                                            .clip(RoundedCornerShape(2.dp)),
                                        color = accent,
                                        trackColor = Color.White.copy(alpha = 0.14f)
                                    )
                                }
                            }

                            if (matchedChannel != null) {
                                Icon(
                                    imageVector = Icons.Default.PlayArrow,
                                    contentDescription = "Tonton",
                                    tint = accent,
                                    modifier = Modifier.size(28.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
