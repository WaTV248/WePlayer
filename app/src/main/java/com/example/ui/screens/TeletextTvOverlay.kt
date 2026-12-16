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
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.player.TeletextColor
import com.example.player.TeletextMagazineRenderer
import com.example.player.TeletextRow
import com.example.player.TeletextSessionState
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val TeletextMonoFont = FontFamily(Font(R.font.jetbrains_mono))

private fun TeletextColor.toComposeColor(): Color = Color(this.argb)

@Composable
fun TeletextTvOverlay(
    state: TeletextSessionState,
    channelName: String,
    onPressDigit: (Int) -> Unit,
    onSelectPage: (Int) -> Unit,
    onStepPage: (Int) -> Unit,
    onToggleHold: () -> Unit,
    onToggleMix: () -> Unit,
    onToggleReveal: () -> Unit,
    onClose: () -> Unit
) {
    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var flashPhaseOn by remember { mutableStateOf(true) }

    LaunchedEffect(Unit) {
        while (true) {
            nowMs = System.currentTimeMillis()
            flashPhaseOn = !flashPhaseOn
            delay(500L)
        }
    }

    val page = remember(
        state.currentPage,
        state.livePages,
        state.liveCueLines,
        state.hasLiveEbuSignal,
        state.hasLiveCuesSignal,
        state.signalStatusText,
        channelName
    ) {
        TeletextMagazineRenderer.buildPageForDisplay(
            pageNumber = state.currentPage,
            state = state,
            channelName = channelName
        )
    }

    val crtBg = if (state.isMixMode) Color.Black.copy(alpha = 0.34f) else Color.Black
    val backdropScrim = if (state.isMixMode) Color.Transparent else Color.Black.copy(alpha = 0.86f)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(backdropScrim)
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(8.dp)
            .onPreviewKeyEvent { event ->
                if (event.type == KeyEventType.KeyDown) {
                    when (event.key) {
                        Key.Zero, Key.NumPad0 -> { onPressDigit(0); true }
                        Key.One, Key.NumPad1 -> { onPressDigit(1); true }
                        Key.Two, Key.NumPad2 -> { onPressDigit(2); true }
                        Key.Three, Key.NumPad3 -> { onPressDigit(3); true }
                        Key.Four, Key.NumPad4 -> { onPressDigit(4); true }
                        Key.Five, Key.NumPad5 -> { onPressDigit(5); true }
                        Key.Six, Key.NumPad6 -> { onPressDigit(6); true }
                        Key.Seven, Key.NumPad7 -> { onPressDigit(7); true }
                        Key.Eight, Key.NumPad8 -> { onPressDigit(8); true }
                        Key.Nine, Key.NumPad9 -> { onPressDigit(9); true }
                        Key.DirectionLeft, Key.PageDown, Key.ChannelDown -> { onStepPage(-1); true }
                        Key.DirectionRight, Key.PageUp, Key.ChannelUp -> { onStepPage(1); true }
                        Key.Back, Key.Escape -> { onClose(); true }
                        else -> when (event.nativeKeyEvent.keyCode) {
                            android.view.KeyEvent.KEYCODE_PROG_RED -> {
                                page.fastTextLinks.getOrNull(0)?.let { onSelectPage(it.pageNumber) }
                                true
                            }
                            android.view.KeyEvent.KEYCODE_PROG_GREEN -> {
                                page.fastTextLinks.getOrNull(1)?.let { onSelectPage(it.pageNumber) }
                                true
                            }
                            android.view.KeyEvent.KEYCODE_PROG_YELLOW -> {
                                page.fastTextLinks.getOrNull(2)?.let { onSelectPage(it.pageNumber) }
                                true
                            }
                            android.view.KeyEvent.KEYCODE_PROG_BLUE -> {
                                page.fastTextLinks.getOrNull(3)?.let { onSelectPage(it.pageNumber) }
                                true
                            }
                            else -> false
                        }
                    }
                } else false
            }
            .testTag("teletext_tv_overlay")
    ) {
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val isWide = maxWidth >= 520.dp || maxWidth > maxHeight

            if (isWide) {
                Row(
                    modifier = Modifier.fillMaxSize(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TeletextCrtDisplay(
                        page = page,
                        state = state,
                        nowMs = nowMs,
                        flashPhaseOn = flashPhaseOn,
                        crtBg = crtBg,
                        onSelectPage = onSelectPage,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                    )

                    TeletextRemoteKeypad(
                        state = state,
                        onPressDigit = onPressDigit,
                        onStepPage = onStepPage,
                        onSelectPage = onSelectPage,
                        onToggleHold = onToggleHold,
                        onToggleMix = onToggleMix,
                        onToggleReveal = onToggleReveal,
                        onClose = onClose,
                        compactHorizontal = false,
                        modifier = Modifier
                            .width(196.dp)
                            .fillMaxHeight()
                    )
                }
            } else {
                Column(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    TeletextCrtDisplay(
                        page = page,
                        state = state,
                        nowMs = nowMs,
                        flashPhaseOn = flashPhaseOn,
                        crtBg = crtBg,
                        onSelectPage = onSelectPage,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                    )

                    TeletextRemoteKeypad(
                        state = state,
                        onPressDigit = onPressDigit,
                        onStepPage = onStepPage,
                        onSelectPage = onSelectPage,
                        onToggleHold = onToggleHold,
                        onToggleMix = onToggleMix,
                        onToggleReveal = onToggleReveal,
                        onClose = onClose,
                        compactHorizontal = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }
    }
}

@Composable
private fun TeletextCrtDisplay(
    page: com.example.player.TeletextPage,
    state: TeletextSessionState,
    nowMs: Long,
    flashPhaseOn: Boolean,
    crtBg: Color,
    onSelectPage: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val clockFormat = remember { SimpleDateFormat("EEE dd MMM HH:mm:ss", Locale("id", "ID")) }
    val timeText = clockFormat.format(Date(nowMs))
    val pageLabel = when {
        state.isHold -> "HOLD "
        state.digitBuffer.isNotEmpty() -> "P${state.digitBuffer.padEnd(3, '-')}"
        else -> "P${page.pageNumber} "
    }
    val headerPageColor = when {
        state.isHold -> TeletextColor.CYAN.toComposeColor()
        state.digitBuffer.isNotEmpty() -> TeletextColor.YELLOW.toComposeColor()
        else -> TeletextColor.GREEN.toComposeColor()
    }

    Surface(
        color = crtBg,
        shape = RoundedCornerShape(6.dp),
        border = BorderStroke(2.dp, if (state.isMixMode) Color.White.copy(alpha = 0.25f) else Color(0xFF28303B)),
        modifier = modifier.clickable(enabled = false) {}
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 8.dp, vertical = 6.dp)
        ) {
            val charWidthBound = maxWidth.value / 25.2f
            val rowHeightBound = maxHeight.value / 29.5f
            val cellFontSp = minOf(charWidthBound, rowHeightBound).coerceIn(8.5f, 19.0f).sp
            val rowHeight = (maxHeight / 24.4f).coerceAtLeast(11.dp)

            Column(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                // Row 0: Classic Rolling Teletext Header
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(rowHeight)
                        .background(if (state.isMixMode) Color.Black.copy(alpha = 0.65f) else Color.Black),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = pageLabel,
                        fontFamily = TeletextMonoFont,
                        fontWeight = FontWeight.Bold,
                        fontSize = cellFontSp,
                        color = headerPageColor,
                        maxLines = 1,
                        softWrap = false
                    )
                    Text(
                        text = "${page.stationHeader.take(15)} ${page.pageNumber}",
                        fontFamily = TeletextMonoFont,
                        fontWeight = FontWeight.Bold,
                        fontSize = cellFontSp,
                        color = TeletextColor.WHITE.toComposeColor(),
                        maxLines = 1,
                        overflow = TextOverflow.Clip,
                        softWrap = false,
                        modifier = Modifier.testTag("teletext_header_title")
                    )
                    Text(
                        text = timeText,
                        fontFamily = TeletextMonoFont,
                        fontWeight = FontWeight.Bold,
                        fontSize = cellFontSp,
                        color = TeletextColor.YELLOW.toComposeColor(),
                        maxLines = 1,
                        softWrap = false
                    )
                }

                // Rows 1..22: 40-column CRT Magazine Body
                page.rows.take(22).forEach { row ->
                    TeletextCrtRow(
                        row = row,
                        rowHeight = if (row.isDoubleHeight) rowHeight * 1.28f else rowHeight,
                        fontSizeSp = if (row.isDoubleHeight) (cellFontSp.value * 1.15f).sp else cellFontSp,
                        isMixMode = state.isMixMode,
                        isReveal = state.isReveal,
                        flashPhaseOn = flashPhaseOn,
                        onSelectPage = onSelectPage
                    )
                }

                // Row 23: FastText Colored Links (only from live stream Teletext pages)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height((rowHeight * 1.2f).coerceAtLeast(22.dp))
                        .padding(top = 2.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (page.fastTextLinks.isEmpty()) {
                        Text(
                            text = "Teletext Bawaan Streaming • Ketik P100-P899",
                            fontFamily = TeletextMonoFont,
                            fontSize = (cellFontSp.value * 0.86f).coerceAtLeast(9f).sp,
                            color = TeletextColor.CYAN.toComposeColor(),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    } else {
                        page.fastTextLinks.take(4).forEachIndexed { idx, link ->
                            val bg = link.color.toComposeColor()
                            val fg = if (link.color == TeletextColor.YELLOW || link.color == TeletextColor.GREEN) {
                                Color.Black
                            } else {
                                Color.White
                            }
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight()
                                    .clip(RoundedCornerShape(3.dp))
                                    .background(bg)
                                    .clickable { onSelectPage(link.pageNumber) }
                                    .testTag("teletext_fasttext_$idx"),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = "${link.label} ${link.pageNumber}",
                                    fontFamily = TeletextMonoFont,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = (cellFontSp.value * 0.92f).coerceAtLeast(9f).sp,
                                    color = fg,
                                    maxLines = 1,
                                    overflow = TextOverflow.Clip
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
private fun TeletextCrtRow(
    row: TeletextRow,
    rowHeight: androidx.compose.ui.unit.Dp,
    fontSizeSp: androidx.compose.ui.unit.TextUnit,
    isMixMode: Boolean,
    isReveal: Boolean,
    flashPhaseOn: Boolean,
    onSelectPage: (Int) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(rowHeight),
        verticalAlignment = Alignment.CenterVertically
    ) {
        row.spans.forEach { span ->
            val hidden = span.concealed && !isReveal
            val blinkOff = span.flash && !flashPhaseOn
            val displayText = if (hidden || blinkOff) " ".repeat(span.text.length) else span.text
            val spanBg = when {
                span.bg != TeletextColor.BLACK -> span.bg.toComposeColor()
                isMixMode && displayText.isNotBlank() -> Color.Black.copy(alpha = 0.65f)
                isMixMode -> Color.Transparent
                else -> Color.Black
            }
            val spanFg = if (span.linkPage != null && span.fg == TeletextColor.WHITE) {
                TeletextColor.YELLOW.toComposeColor()
            } else {
                span.fg.toComposeColor()
            }

            Text(
                text = displayText,
                fontFamily = TeletextMonoFont,
                fontWeight = if (row.isDoubleHeight || span.linkPage != null) FontWeight.Bold else FontWeight.Medium,
                fontSize = fontSizeSp,
                lineHeight = fontSizeSp,
                color = spanFg,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Clip,
                modifier = Modifier
                    .background(spanBg)
                    .then(
                        if (span.linkPage != null) {
                            Modifier.clickable { onSelectPage(span.linkPage) }
                        } else Modifier
                    )
            )
        }
    }
}

@Composable
private fun TeletextRemoteKeypad(
    state: TeletextSessionState,
    onPressDigit: (Int) -> Unit,
    onStepPage: (Int) -> Unit,
    onSelectPage: (Int) -> Unit,
    onToggleHold: () -> Unit,
    onToggleMix: () -> Unit,
    onToggleReveal: () -> Unit,
    onClose: () -> Unit,
    compactHorizontal: Boolean,
    modifier: Modifier = Modifier
) {
    Surface(
        color = Color(0xEE141920),
        shape = RoundedCornerShape(8.dp),
        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.14f)),
        modifier = modifier.clickable(enabled = false) {}
    ) {
        if (compactHorizontal) {
            Column(
                modifier = Modifier.padding(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    (1..5).forEach { d ->
                        RemoteKeyButton(d.toString(), Modifier.weight(1f)) { onPressDigit(d) }
                    }
                    RemoteKeyButton("P-", Modifier.weight(1f)) { onStepPage(-1) }
                    RemoteKeyButton("HOLD", Modifier.weight(1.2f), active = state.isHold, onClick = onToggleHold)
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    listOf(6, 7, 8, 9, 0).forEach { d ->
                        RemoteKeyButton(d.toString(), Modifier.weight(1f)) { onPressDigit(d) }
                    }
                    RemoteKeyButton("P+", Modifier.weight(1f)) { onStepPage(1) }
                    RemoteKeyButton("MIX", Modifier.weight(1.2f), active = state.isMixMode, onClick = onToggleMix)
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    RemoteKeyButton("P100", Modifier.weight(1f)) { onSelectPage(100) }
                    RemoteKeyButton("P888", Modifier.weight(1f)) { onSelectPage(888) }
                    RemoteKeyButton("REVEAL", Modifier.weight(1.2f), active = state.isReveal, onClick = onToggleReveal)
                    RemoteKeyButton("TUTUP", Modifier.weight(1.2f), danger = true, onClick = onClose)
                }
            }
        } else {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(10.dp),
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "REMOT TELETEXT",
                        fontFamily = TeletextMonoFont,
                        fontWeight = FontWeight.Bold,
                        fontSize = 12.sp,
                        color = Color(0xFFFFE600),
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text(
                        text = if (state.digitBuffer.isNotEmpty()) {
                            "HAL: ${state.digitBuffer.padEnd(3, '_')}"
                        } else {
                            "HALAMAN: P${state.currentPage}"
                        },
                        fontFamily = TeletextMonoFont,
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.sp,
                        color = Color.White,
                        textAlign = TextAlign.Center,
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(Color.Black, RoundedCornerShape(4.dp))
                            .padding(vertical = 4.dp)
                    )

                    listOf(
                        listOf(1, 2, 3),
                        listOf(4, 5, 6),
                        listOf(7, 8, 9)
                    ).forEach { rowDigits ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            rowDigits.forEach { d ->
                                RemoteKeyButton(
                                    label = d.toString(),
                                    modifier = Modifier.weight(1f),
                                    testTag = "ttx_key_$d",
                                    onClick = { onPressDigit(d) }
                                )
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        RemoteKeyButton("P-", Modifier.weight(1f), testTag = "ttx_prev_btn") { onStepPage(-1) }
                        RemoteKeyButton("0", Modifier.weight(1f), testTag = "ttx_key_0") { onPressDigit(0) }
                        RemoteKeyButton("P+", Modifier.weight(1f), testTag = "ttx_next_btn") { onStepPage(1) }
                    }

                    Spacer(Modifier.height(4.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        RemoteKeyButton("HOLD", Modifier.weight(1f), active = state.isHold, testTag = "ttx_hold_btn", onClick = onToggleHold)
                        RemoteKeyButton("MIX", Modifier.weight(1f), active = state.isMixMode, testTag = "ttx_mix_btn", onClick = onToggleMix)
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        RemoteKeyButton("REVEAL", Modifier.weight(1f), active = state.isReveal, testTag = "ttx_reveal_btn", onClick = onToggleReveal)
                        RemoteKeyButton("SUB 888", Modifier.weight(1f), testTag = "ttx_sub_btn") { onSelectPage(888) }
                    }
                }

                RemoteKeyButton(
                    label = "TUTUP TELETEXT",
                    modifier = Modifier.fillMaxWidth(),
                    danger = true,
                    testTag = "ttx_close_btn",
                    onClick = onClose
                )
            }
        }
    }
}

@Composable
private fun RemoteKeyButton(
    label: String,
    modifier: Modifier = Modifier,
    active: Boolean = false,
    danger: Boolean = false,
    testTag: String = "",
    onClick: () -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    val bg = when {
        danger -> Color(0xFFB71C1C)
        active -> Color(0xFF00897B)
        focused -> Color(0xFFD9822B)
        else -> Color(0xFF28323E)
    }
    Button(
        onClick = onClick,
        shape = RoundedCornerShape(6.dp),
        colors = ButtonDefaults.buttonColors(containerColor = bg, contentColor = Color.White),
        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 6.dp),
        modifier = modifier
            .height(36.dp)
            .onFocusChanged { focused = it.isFocused }
            .focusable()
            .then(if (testTag.isNotBlank()) Modifier.testTag(testTag) else Modifier)
    ) {
        Text(
            text = label,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
