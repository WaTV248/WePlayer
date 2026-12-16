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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.LiveTv
import androidx.compose.material.icons.filled.Radio
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.ui.AppDestination
import com.example.ui.theme.AmberBright
import com.example.ui.theme.AmberFocus
import com.example.ui.theme.SlateSurface
import com.example.ui.theme.SteelBright
import com.example.ui.theme.SteelFocus
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary

private data class HomeMenuTile(
    val title: String,
    val subtitle: String,
    val icon: ImageVector,
    val testTag: String,
    val onClick: () -> Unit
)

@Composable
fun HomeScreen(
    tvCount: Int,
    radioCount: Int,
    epgCount: Int,
    recordingCount: Int,
    useAmberAccent: Boolean,
    onNavigate: (AppDestination) -> Unit,
    onOpenSearch: () -> Unit,
    onOpenSettings: () -> Unit
) {
    val accent = if (useAmberAccent) AmberBright else SteelBright
    val focusBg = if (useAmberAccent) AmberFocus else SteelFocus

    val tiles = remember(tvCount, radioCount, epgCount, recordingCount) {
        listOf(
            HomeMenuTile(
                title = "Pencarian video",
                subtitle = "Cari saluran & acara",
                icon = Icons.Default.Search,
                testTag = "home_tile_search",
                onClick = onOpenSearch
            ),
            HomeMenuTile(
                title = "Siaran langsung",
                subtitle = "$tvCount saluran TV",
                icon = Icons.Default.LiveTv,
                testTag = "home_tile_livetv",
                onClick = { onNavigate(AppDestination.LIVE_TV) }
            ),
            HomeMenuTile(
                title = "Stasiun radio",
                subtitle = "$radioCount stasiun radio",
                icon = Icons.Default.Radio,
                testTag = "home_tile_radio",
                onClick = { onNavigate(AppDestination.RADIO) }
            ),
            HomeMenuTile(
                title = "Jadwal acara",
                subtitle = "$epgCount program EPG",
                icon = Icons.Default.CalendarMonth,
                testTag = "home_tile_epg",
                onClick = { onNavigate(AppDestination.EPG) }
            ),
            HomeMenuTile(
                title = "Multi layar",
                subtitle = "Putar hingga 9 saluran",
                icon = Icons.Default.GridView,
                testTag = "home_tile_multiscreen",
                onClick = { onNavigate(AppDestination.MULTI_SCREEN) }
            ),
            HomeMenuTile(
                title = "Media",
                subtitle = "$recordingCount rekaman",
                icon = Icons.Default.VideoLibrary,
                testTag = "home_tile_media",
                onClick = { onNavigate(AppDestination.MEDIA) }
            ),
            HomeMenuTile(
                title = "Pengaturan",
                subtitle = "Penyedia, Dekoder & EPG",
                icon = Icons.Default.Settings,
                testTag = "home_tile_settings",
                onClick = onOpenSettings
            )
        )
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .navigationBarsPadding(),
        contentAlignment = Alignment.Center
    ) {
        val isWide = maxWidth >= 520.dp || maxWidth > maxHeight
        val isShortLandscape = maxHeight < 460.dp
        val columns = if (isWide) 4 else 2

        Column(
            modifier = Modifier
                .widthIn(max = 880.dp)
                .fillMaxWidth()
                .padding(
                    horizontal = if (isWide) 20.dp else 16.dp,
                    vertical = if (isShortLandscape) 4.dp else 12.dp
                ),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            LazyVerticalGrid(
                columns = GridCells.Fixed(columns),
                contentPadding = PaddingValues(if (isShortLandscape) 4.dp else 8.dp),
                horizontalArrangement = Arrangement.spacedBy(if (isWide) 14.dp else 12.dp),
                verticalArrangement = Arrangement.spacedBy(if (isShortLandscape) 8.dp else if (isWide) 18.dp else 12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                items(tiles, key = { it.testTag }) { tile ->
                    var focused by remember { mutableStateOf(false) }
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .minimumInteractiveComponentSize()
                            .onFocusChanged { focused = it.isFocused }
                            .focusable()
                            .clip(RoundedCornerShape(14.dp))
                            .clickable(onClick = tile.onClick)
                            .testTag(tile.testTag),
                        color = if (focused) focusBg.copy(alpha = 0.50f) else SlateSurface.copy(alpha = 0.32f),
                        border = if (focused) BorderStroke(1.5.dp, accent) else BorderStroke(1.dp, Color.White.copy(alpha = 0.08f)),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(
                                    vertical = when {
                                        isShortLandscape -> 10.dp
                                        isWide -> 22.dp
                                        else -> 16.dp
                                    },
                                    horizontal = 10.dp
                                ),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center
                        ) {
                            Icon(
                                imageVector = tile.icon,
                                contentDescription = tile.title,
                                tint = if (focused) Color.White else Color(0xFFADB6C0),
                                modifier = Modifier.size(
                                    when {
                                        isShortLandscape -> 34.dp
                                        isWide -> 56.dp
                                        else -> 44.dp
                                    }
                                )
                            )
                            Spacer(Modifier.height(if (isShortLandscape) 6.dp else 10.dp))
                            Text(
                                text = tile.title,
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = TextPrimary,
                                textAlign = TextAlign.Center,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                            Spacer(Modifier.height(2.dp))
                            Text(
                                text = tile.subtitle,
                                style = MaterialTheme.typography.bodyMedium,
                                color = if (focused) Color.White.copy(alpha = 0.9f) else TextSecondary,
                                textAlign = TextAlign.Center,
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
