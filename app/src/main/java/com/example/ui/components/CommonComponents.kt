package com.example.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Campaign
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FiberManualRecord
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.LiveTv
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Radio
import androidx.compose.material.icons.filled.ScreenRotation
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.StayCurrentLandscape
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.SubcomposeAsyncImage
import coil.request.ImageRequest
import com.example.R
import com.example.data.model.Channel
import com.example.data.model.VisualStylePreset
import com.example.player.ActiveRecordingState
import com.example.ui.AppDestination
import com.example.ui.theme.AmberBright
import com.example.ui.theme.AmberFocus
import com.example.ui.theme.CrimsonLive
import com.example.ui.theme.DividerSubtle
import com.example.ui.theme.SlateCanvas
import com.example.ui.theme.SlateHeaderBar
import com.example.ui.theme.SlateSurfaceElevated
import com.example.ui.theme.SteelBright
import com.example.ui.theme.SteelFocus
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.WhiteLogoBox
import com.example.ui.theme.WhiteLogoText
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun MarbleAppBackdrop(
    preset: VisualStylePreset,
    content: @Composable () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(SlateCanvas)
    ) {
        if (preset != VisualStylePreset.OBSIDIAN) {
            Image(
                painter = painterResource(id = R.drawable.img_marble_bg),
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
                alpha = 0.72f
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                SlateCanvas.copy(alpha = 0.45f),
                                SlateCanvas.copy(alpha = 0.25f),
                                SlateCanvas.copy(alpha = 0.65f)
                            )
                        )
                    )
            )
        }
        content()
    }
}

@Composable
fun ChannelLogoBox(
    channel: Channel,
    showWhiteBox: Boolean,
    showChannelNumber: Boolean,
    enableOnlineFallback: Boolean,
    isLocked: Boolean = false,
    width: Dp = 76.dp,
    height: Dp = 60.dp,
    modifier: Modifier = Modifier
) {
    val bgColor = if (showWhiteBox) WhiteLogoBox else SlateSurfaceElevated
    val chTextColor = if (showWhiteBox) WhiteLogoText else TextPrimary
    val effectiveUrl = remember(channel.logoUrl, channel.onlineFallbackLogoUrl, enableOnlineFallback) {
        when {
            channel.logoUrl.isNotBlank() -> channel.logoUrl
            enableOnlineFallback && channel.onlineFallbackLogoUrl.isNotBlank() -> channel.onlineFallbackLogoUrl
            else -> ""
        }
    }

    Surface(
        modifier = modifier.size(width = width, height = height),
        shape = RoundedCornerShape(4.dp),
        color = bgColor,
        shadowElevation = 2.dp
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 4.dp, vertical = 3.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentAlignment = Alignment.Center
                ) {
                    if (effectiveUrl.isNotBlank()) {
                        SubcomposeAsyncImage(
                            model = ImageRequest.Builder(LocalContext.current)
                                .data(effectiveUrl)
                                .crossfade(true)
                                .build(),
                            contentDescription = "Logo ${channel.name}",
                            contentScale = ContentScale.Fit,
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(2.dp),
                            error = {
                                ChannelMonogram(name = channel.name, darkText = showWhiteBox)
                            },
                            loading = {
                                ChannelMonogram(name = channel.name, darkText = showWhiteBox)
                            }
                        )
                    } else {
                        ChannelMonogram(name = channel.name, darkText = showWhiteBox)
                    }
                }

                if (showChannelNumber) {
                    Text(
                        text = channel.displayNumberLabel,
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontWeight = FontWeight.Bold,
                            fontSize = 10.sp
                        ),
                        color = chTextColor,
                        maxLines = 1,
                        textAlign = TextAlign.Center
                    )
                }
            }

            if (isLocked) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(2.dp)
                        .size(16.dp)
                        .clip(CircleShape)
                        .background(CrimsonLive),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.Lock,
                        contentDescription = "Terkunci",
                        tint = Color.White,
                        modifier = Modifier.size(10.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun ChannelMonogram(name: String, darkText: Boolean) {
    val initials = name.split(" ", "-", "_")
        .filter { it.isNotBlank() }
        .take(2)
        .joinToString("") { it.first().uppercase() }
        .ifBlank { "TV" }
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(4.dp))
            .background(if (darkText) Color(0xFFE7ECF2) else Color(0xFF2B3948))
            .padding(horizontal = 8.dp, vertical = 2.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = initials,
            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
            color = if (darkText) Color(0xFF1A2838) else TextPrimary,
            maxLines = 1
        )
    }
}

@Composable
fun ProgramArtworkBox(
    iconUrl: String,
    programTitle: String,
    channel: Channel?,
    enableOnlineFallback: Boolean,
    modifier: Modifier = Modifier
) {
    val fallbackUrl = remember(channel?.logoUrl, channel?.onlineFallbackLogoUrl, enableOnlineFallback) {
        when {
            channel == null -> ""
            channel.logoUrl.isNotBlank() -> channel.logoUrl
            enableOnlineFallback && channel.onlineFallbackLogoUrl.isNotBlank() -> channel.onlineFallbackLogoUrl
            else -> ""
        }
    }
    val effectiveImage = iconUrl.ifBlank { fallbackUrl }

    Box(
        modifier = modifier
            .background(
                Brush.linearGradient(
                    colors = listOf(
                        SlateSurfaceElevated,
                        SlateCanvas
                    )
                )
            ),
        contentAlignment = Alignment.Center
    ) {
        if (effectiveImage.isNotBlank()) {
            SubcomposeAsyncImage(
                model = ImageRequest.Builder(LocalContext.current)
                    .data(effectiveImage)
                    .crossfade(true)
                    .build(),
                contentDescription = "Gambar program $programTitle",
                contentScale = if (iconUrl.isNotBlank()) ContentScale.Crop else ContentScale.Fit,
                modifier = Modifier
                    .fillMaxSize()
                    .then(if (iconUrl.isBlank()) Modifier.padding(14.dp) else Modifier),
                error = {
                    ProgramArtworkFallback(programTitle = programTitle, channelName = channel?.name.orEmpty())
                },
                loading = {
                    ProgramArtworkFallback(programTitle = programTitle, channelName = channel?.name.orEmpty())
                }
            )
        } else {
            ProgramArtworkFallback(programTitle = programTitle, channelName = channel?.name.orEmpty())
        }
    }
}

@Composable
private fun ProgramArtworkFallback(
    programTitle: String,
    channelName: String
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        if (channelName.isNotBlank()) {
            Text(
                text = channelName,
                style = MaterialTheme.typography.labelMedium,
                color = SteelBright,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(4.dp))
        }
        Text(
            text = programTitle.ifBlank { "Jadwal Acara" },
            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
            color = TextPrimary,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center
        )
    }
}

@Composable
fun AppTopBar(
    currentDestination: AppDestination,
    recordingState: ActiveRecordingState,
    useAmberAccent: Boolean,
    isCompact: Boolean,
    showOrientationToggle: Boolean = false,
    isLandscapeLocked: Boolean = false,
    onToggleLandscape: () -> Unit = {},
    onNavigate: (AppDestination) -> Unit,
    onOpenSearch: () -> Unit,
    onOpenSettings: () -> Unit,
    onStopRecording: () -> Unit
) {
    val activeTint = if (useAmberAccent) AmberBright else SteelBright
    Surface(
        color = SlateHeaderBar.copy(alpha = 0.88f),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(if (isCompact) 2.dp else 6.dp),
                modifier = Modifier
                    .weight(1f, fill = false)
                    .horizontalScroll(rememberScrollState())
            ) {
                TopBarNavIcon(
                    icon = Icons.Default.Search,
                    label = "Cari",
                    isActive = false,
                    activeTint = activeTint,
                    testTag = "top_search_button",
                    onClick = onOpenSearch
                )
                TopBarNavIcon(
                    icon = Icons.Default.Home,
                    label = "Beranda",
                    isActive = currentDestination == AppDestination.HOME,
                    activeTint = activeTint,
                    testTag = "top_home_button",
                    onClick = { onNavigate(AppDestination.HOME) }
                )
                TopBarNavIcon(
                    icon = Icons.Default.LiveTv,
                    label = "TV",
                    isActive = currentDestination == AppDestination.LIVE_TV,
                    activeTint = activeTint,
                    testTag = "top_livetv_button",
                    onClick = { onNavigate(AppDestination.LIVE_TV) }
                )
                TopBarNavIcon(
                    icon = Icons.Default.Radio,
                    label = "Radio",
                    isActive = currentDestination == AppDestination.RADIO,
                    activeTint = activeTint,
                    testTag = "top_radio_button",
                    onClick = { onNavigate(AppDestination.RADIO) }
                )
                TopBarNavIcon(
                    icon = Icons.Default.CalendarMonth,
                    label = "Jadwal",
                    isActive = currentDestination == AppDestination.EPG,
                    activeTint = activeTint,
                    testTag = "top_epg_button",
                    onClick = { onNavigate(AppDestination.EPG) }
                )
                TopBarNavIcon(
                    icon = Icons.Default.GridView,
                    label = "Multi",
                    isActive = currentDestination == AppDestination.MULTI_SCREEN,
                    activeTint = activeTint,
                    testTag = "top_multiscreen_button",
                    onClick = { onNavigate(AppDestination.MULTI_SCREEN) }
                )
                TopBarNavIcon(
                    icon = Icons.Default.VideoLibrary,
                    label = "Media",
                    isActive = currentDestination == AppDestination.MEDIA,
                    activeTint = activeTint,
                    testTag = "top_media_button",
                    onClick = { onNavigate(AppDestination.MEDIA) }
                )
                TopBarNavIcon(
                    icon = Icons.Default.Settings,
                    label = "Pengaturan",
                    isActive = false,
                    activeTint = activeTint,
                    testTag = "top_settings_button",
                    onClick = onOpenSettings
                )
                if (showOrientationToggle) {
                    if (isCompact) {
                        TopBarNavIcon(
                            icon = if (isLandscapeLocked) Icons.Default.StayCurrentLandscape else Icons.Default.ScreenRotation,
                            label = "Landscape",
                            isActive = isLandscapeLocked,
                            activeTint = activeTint,
                            testTag = "top_landscape_toggle",
                            onClick = onToggleLandscape
                        )
                    } else {
                        var landscapeFocused by remember { mutableStateOf(false) }
                        Surface(
                            color = when {
                                landscapeFocused -> activeTint.copy(alpha = 0.30f)
                                isLandscapeLocked -> activeTint.copy(alpha = 0.20f)
                                else -> Color.White.copy(alpha = 0.08f)
                            },
                            border = BorderStroke(
                                width = if (landscapeFocused || isLandscapeLocked) 1.5.dp else 1.dp,
                                color = if (landscapeFocused || isLandscapeLocked) activeTint else DividerSubtle
                            ),
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .onFocusChanged { landscapeFocused = it.isFocused }
                                .focusable()
                                .clip(RoundedCornerShape(8.dp))
                                .clickable(onClick = onToggleLandscape)
                                .testTag("top_landscape_toggle")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                Icon(
                                    imageVector = if (isLandscapeLocked) Icons.Default.StayCurrentLandscape else Icons.Default.ScreenRotation,
                                    contentDescription = "Mode Landscape",
                                    tint = if (isLandscapeLocked || landscapeFocused) activeTint else TextSecondary,
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = "Landscape",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (isLandscapeLocked || landscapeFocused) activeTint else TextSecondary,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }
            }

            if (recordingState.isRecording) {
                Surface(
                    color = CrimsonLive.copy(alpha = 0.9f),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .clickable { onStopRecording() }
                        .testTag("recording_active_badge")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.FiberManualRecord,
                            contentDescription = "Sedang merekam",
                            tint = Color.White,
                            modifier = Modifier.size(12.dp)
                        )
                        Text(
                            text = "REC ${formatDurationShort(recordingState.elapsedMs)}",
                            style = MaterialTheme.typography.labelMedium,
                            color = Color.White,
                            maxLines = 1
                        )
                    }
                }
            } else if (!isCompact) {
                Text(
                    text = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date()),
                    style = MaterialTheme.typography.labelMedium.copy(fontSize = 14.sp),
                    color = TextSecondary,
                    modifier = Modifier.padding(end = 8.dp)
                )
            }
        }
    }
}

@Composable
private fun TopBarNavIcon(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    isActive: Boolean,
    activeTint: Color,
    testTag: String,
    onClick: () -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    IconButton(
        onClick = onClick,
        modifier = Modifier
            .minimumInteractiveComponentSize()
            .onFocusChanged { focused = it.isFocused }
            .focusable()
            .clip(RoundedCornerShape(8.dp))
            .background(
                when {
                    focused -> activeTint.copy(alpha = 0.30f)
                    isActive -> Color.White.copy(alpha = 0.12f)
                    else -> Color.Transparent
                }
            )
            .border(
                width = if (focused) 2.dp else 0.dp,
                color = if (focused) activeTint else Color.Transparent,
                shape = RoundedCornerShape(8.dp)
            )
            .testTag(testTag)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = if (isActive || focused) activeTint else TextSecondary,
            modifier = Modifier.size(22.dp)
        )
    }
}

@Composable
fun FocusableRowItem(
    selected: Boolean,
    useAmberAccent: Boolean = true,
    onClick: () -> Unit,
    testTag: String = "",
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    val highlight = if (useAmberAccent) AmberFocus else SteelFocus
    val ring = if (useAmberAccent) AmberBright else SteelBright
    val bg = when {
        focused -> highlight.copy(alpha = 0.72f)
        selected -> SteelFocus.copy(alpha = 0.42f)
        else -> Color.Transparent
    }
    val border = when {
        focused -> BorderStroke(2.dp, ring)
        selected -> BorderStroke(1.dp, Color.White.copy(alpha = 0.25f))
        else -> null
    }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .minimumInteractiveComponentSize()
            .onFocusChanged { focused = it.isFocused }
            .focusable()
            .clickable(onClick = onClick)
            .then(if (testTag.isNotBlank()) Modifier.testTag(testTag) else Modifier),
        color = bg,
        border = border,
        shape = RoundedCornerShape(8.dp)
    ) {
        content()
    }
}

@Composable
fun RadioEqualizerVisualizer(
    isPlaying: Boolean,
    accentColor: Color,
    modifier: Modifier = Modifier
) {
    val transition = rememberInfiniteTransition(label = "eq")
    val bars = 12
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        verticalAlignment = Alignment.Bottom
    ) {
        repeat(bars) { index ->
            val phase by transition.animateFloat(
                initialValue = 0.2f,
                targetValue = 1.0f,
                animationSpec = infiniteRepeatable(
                    animation = tween(durationMillis = 380 + (index % 5) * 110),
                    repeatMode = RepeatMode.Reverse
                ),
                label = "bar_$index"
            )
            val fraction = if (isPlaying) phase else 0.18f
            Box(
                modifier = Modifier
                    .width(6.dp)
                    .height((12 + fraction * 36).dp)
                    .clip(RoundedCornerShape(3.dp))
                    .background(accentColor.copy(alpha = 0.85f))
            )
        }
    }
}

fun formatTimeRange(startMs: Long, endMs: Long): String {
    val fmt = SimpleDateFormat("HH:mm", Locale.getDefault())
    return "${fmt.format(Date(startMs))}-${fmt.format(Date(endMs))}"
}

fun formatRelativeMinutes(targetMs: Long, nowMs: Long = System.currentTimeMillis()): String {
    val diffMin = ((targetMs - nowMs) / 60_000L).toInt()
    return when {
        diffMin <= 0 -> "sekarang"
        diffMin < 60 -> "dalam $diffMin menit"
        else -> {
            val h = diffMin / 60
            val m = diffMin % 60
            if (m == 0) "dalam ${h}j" else "dalam ${h}j $m menit"
        }
    }
}

fun formatDurationShort(ms: Long): String {
    val sec = (ms / 1000L).coerceAtLeast(0L)
    val h = sec / 3600
    val m = (sec % 3600) / 60
    val s = sec % 60
    return if (h > 0) String.format("%02d:%02d:%02d", h, m, s)
    else String.format("%02d:%02d", m, s)
}

fun formatBytes(bytes: Long): String {
    return when {
        bytes >= 1_073_741_824 -> String.format("%.2f GB", bytes / 1_073_741_824.0)
        bytes >= 1_048_576 -> String.format("%.1f MB", bytes / 1_048_576.0)
        bytes >= 1024 -> "${bytes / 1024} KB"
        else -> "$bytes B"
    }
}

@Composable
fun BilledMessageRunningBanner(
    noticeId: Long,
    message: String,
    useAmberAccent: Boolean,
    onDismiss: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    if (message.isBlank()) return
    val accent = if (useAmberAccent) AmberBright else SteelBright
    val density = LocalDensity.current
    var containerWidthPx by remember(noticeId) { mutableIntStateOf(0) }
    var textWidthPx by remember(noticeId) { mutableIntStateOf(0) }
    val offsetX = remember(noticeId) { Animatable(0f) }

    LaunchedEffect(noticeId, message) {
        val (containerW, textW) = snapshotFlow { containerWidthPx to textWidthPx }
            .first { it.first > 0 && it.second > 0 }
        repeat(2) { passIndex ->
            offsetX.snapTo(containerW.toFloat())
            val distancePx = (containerW + textW).toFloat().coerceAtLeast(1f)
            val speedPxPerSec = with(density) { 95.dp.toPx() }.coerceAtLeast(120f)
            val durationMs = ((distancePx / speedPxPerSec) * 1000f).toInt().coerceIn(4_000, 24_000)
            offsetX.animateTo(
                targetValue = -textW.toFloat(),
                animationSpec = tween(durationMillis = durationMs, easing = LinearEasing)
            )
            if (passIndex == 0) {
                delay(180L)
            }
        }
        onDismiss(noticeId)
    }

    Surface(
        color = SlateSurfaceElevated.copy(alpha = 0.95f),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.65f)),
        shape = RoundedCornerShape(10.dp),
        shadowElevation = 8.dp,
        modifier = modifier
            .windowInsetsPadding(
                WindowInsets.statusBars.union(
                    WindowInsets.displayCutout.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)
                )
            )
            .padding(horizontal = 12.dp, vertical = 6.dp)
            .fillMaxWidth()
            .testTag("billed_msg_running_banner")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 10.dp, end = 2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Default.Campaign,
                contentDescription = "Info Playlist",
                tint = accent,
                modifier = Modifier.size(20.dp)
            )
            Spacer(Modifier.width(8.dp))
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(28.dp)
                    .clipToBounds()
                    .onSizeChanged { containerWidthPx = it.width },
                contentAlignment = Alignment.CenterStart
            ) {
                Text(
                    text = message,
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = TextPrimary,
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier
                        .wrapContentWidth(unbounded = true, align = Alignment.Start)
                        .onSizeChanged { textWidthPx = it.width }
                        .graphicsLayer { translationX = offsetX.value }
                        .testTag("billed_msg_text")
                )
            }
            IconButton(
                onClick = { onDismiss(noticeId) },
                modifier = Modifier.testTag("billed_msg_close_btn")
            ) {
                Icon(
                    imageVector = Icons.Default.Close,
                    contentDescription = "Tutup pesan running text",
                    tint = TextSecondary,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}
