package com.example.ui.components

import android.graphics.Color as AndroidColor
import android.graphics.SurfaceTexture
import android.os.Build
import android.view.LayoutInflater
import android.view.Surface
import android.view.SurfaceView
import android.view.TextureView
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.annotation.OptIn
import org.videolan.libvlc.util.VLCVideoLayout
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.CaptionStyleCompat
import androidx.media3.ui.PlayerView
import com.example.R
import com.example.data.model.AspectRatioMode
import com.example.data.model.Channel
import com.example.data.model.DeinterlaceMode
import com.example.player.ManagedPlayerInstance
import com.example.player.PlaybackSyncPolicy
import com.example.player.StreamPlaybackStatus
import com.example.ui.theme.AmberBright
import com.example.ui.theme.CrimsonLive
import com.example.ui.theme.SlateCanvas
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

@OptIn(UnstableApi::class)
@Composable
fun UnifiedPlayerSurface(
    playerInstance: ManagedPlayerInstance,
    channel: Channel?,
    aspectRatioMode: AspectRatioMode,
    showRadioBackdrop: Boolean = true,
    showWhiteLogoBox: Boolean = true,
    enableOnlineLogoFallback: Boolean = true,
    deinterlaceMode: DeinterlaceMode = DeinterlaceMode.AUTO,
    allowHardwareSurface: Boolean = true,
    onManualReconnect: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier.background(Color.Black),
        contentAlignment = Alignment.Center
    ) {
        if (channel?.isRadio == true && showRadioBackdrop) {
            RadioPlayerCanvas(
                playerInstance = playerInstance,
                channel = channel,
                showWhiteLogoBox = showWhiteLogoBox,
                enableOnlineLogoFallback = enableOnlineLogoFallback
            )
        } else {
            StableVideoSurface(
                playerInstance = playerInstance,
                aspectRatioMode = aspectRatioMode,
                deinterlaceMode = deinterlaceMode,
                allowHardwareSurface = allowHardwareSurface
            )
        }

        PlaybackBufferingErrorOverlay(
            playerInstance = playerInstance,
            onManualReconnect = onManualReconnect,
            modifier = Modifier.fillMaxSize()
        )
    }
}

@OptIn(UnstableApi::class)
@Composable
private fun StableVideoSurface(
    playerInstance: ManagedPlayerInstance,
    aspectRatioMode: AspectRatioMode,
    deinterlaceMode: DeinterlaceMode,
    allowHardwareSurface: Boolean
) {
    // Hanya berlangganan exoPlayer, usingLegacy, dan dimensi video (bukan telemetry 1.5 detik)
    // agar PlayerView/SurfaceView tidak memicu re-render saat siaran HD/1080p/4K berlangsung.
    val exoPlayer by playerInstance.exoPlayer.collectAsStateWithLifecycle()
    val usingLegacy by playerInstance.usingLegacyMediaPlayer.collectAsStateWithLifecycle()
    val usingLibVlc by playerInstance.usingLibVlc.collectAsStateWithLifecycle()
    val videoDimensionsFlow = remember(playerInstance) {
        playerInstance.techInfo
            .map { it.width to it.height }
            .distinctUntilChanged()
    }
    val videoDimensions by videoDimensionsFlow.collectAsStateWithLifecycle(initialValue = 0 to 0)
    val sourceFpsFlow = remember(playerInstance) {
        playerInstance.techInfo
            .map { it.frameRate }
            .distinctUntilChanged()
    }
    val sourceFps by sourceFpsFlow.collectAsStateWithLifecycle(initialValue = 0f)
    var playerViewRef by remember { mutableStateOf<PlayerView?>(null) }

    val aspectModifier = when (aspectRatioMode) {
        AspectRatioMode.RATIO_16_9 -> Modifier.aspectRatio(16f / 9f, matchHeightConstraintsFirst = false)
        AspectRatioMode.RATIO_4_3 -> Modifier.aspectRatio(4f / 3f, matchHeightConstraintsFirst = false)
        AspectRatioMode.ORIGINAL -> {
            val (w, h) = videoDimensions
            if (w > 0 && h > 0) Modifier.aspectRatio(w.toFloat() / h.toFloat())
            else Modifier.fillMaxSize()
        }
        else -> Modifier.fillMaxSize()
    }

    val resizeMode = when (aspectRatioMode) {
        AspectRatioMode.FIT, AspectRatioMode.ORIGINAL -> AspectRatioFrameLayout.RESIZE_MODE_FIT
        AspectRatioMode.FILL, AspectRatioMode.RATIO_16_9, AspectRatioMode.RATIO_4_3 ->
            AspectRatioFrameLayout.RESIZE_MODE_FILL
        AspectRatioMode.ZOOM -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
    }

    Box(
        modifier = aspectModifier,
        contentAlignment = Alignment.Center
    ) {
        if (usingLibVlc) {
            AndroidView(
                factory = { ctx ->
                    FrameLayout(ctx).apply {
                        layoutParams = ViewGroup.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT
                        )
                        val vlcLayout = VLCVideoLayout(ctx).apply {
                            layoutParams = FrameLayout.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.MATCH_PARENT
                            )
                        }
                        addView(vlcLayout)
                        playerInstance.attachLibVlcLayout(vlcLayout, aspectRatioMode)
                    }
                },
                update = { container ->
                    val vlcLayout = container.getChildAt(0) as? VLCVideoLayout
                    playerInstance.attachLibVlcLayout(vlcLayout, aspectRatioMode)
                },
                onReset = {
                    playerInstance.attachLibVlcLayout(null, aspectRatioMode)
                },
                onRelease = {
                    playerInstance.attachLibVlcLayout(null, aspectRatioMode)
                },
                modifier = Modifier.fillMaxSize()
            )
        } else if (usingLegacy) {
            var legacyTextureSurface by remember { mutableStateOf<Surface?>(null) }
            AndroidView(
                factory = { ctx ->
                    TextureView(ctx).apply {
                        layoutParams = ViewGroup.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT
                        )
                        surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                            override fun onSurfaceTextureAvailable(
                                st: SurfaceTexture,
                                width: Int,
                                height: Int
                            ) {
                                legacyTextureSurface?.release()
                                val s = Surface(st)
                                legacyTextureSurface = s
                                playerInstance.attachLegacySurface(s)
                            }

                            override fun onSurfaceTextureSizeChanged(
                                st: SurfaceTexture,
                                width: Int,
                                height: Int
                            ) {}

                            override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean {
                                playerInstance.attachLegacySurface(null)
                                legacyTextureSurface?.release()
                                legacyTextureSurface = null
                                return true
                            }

                            override fun onSurfaceTextureUpdated(st: SurfaceTexture) {}
                        }
                    }
                },
                update = { view ->
                    if (view.isAvailable && legacyTextureSurface?.isValid != true) {
                        view.surfaceTexture?.let { st ->
                            legacyTextureSurface?.release()
                            val s = Surface(st)
                            legacyTextureSurface = s
                            playerInstance.attachLegacySurface(s)
                        }
                    } else if (legacyTextureSurface?.isValid == true) {
                        playerInstance.attachLegacySurface(legacyTextureSurface)
                    }
                },
                onRelease = {
                    playerInstance.attachLegacySurface(null)
                    legacyTextureSurface?.release()
                    legacyTextureSurface = null
                },
                modifier = Modifier.fillMaxSize()
            )
        } else {
            /**
             * SurfaceView (R.layout.view_player_surface) memungkinkan frame dari MediaCodec
             * langsung diteruskan ke Hardware Composer (HWC) / VPU sehingga akselerasi hardware
             * & deinterlacing (1080i/576i/480i) aktif tanpa GPU TextureView copy.
             * KeepContentOnPlayerReset(true) menjaga view tetap stabil saat ganti saluran HD/4K.
             */
            val useHardwareSurface = allowHardwareSurface && deinterlaceMode != DeinterlaceMode.OFF
            val layoutResId = if (useHardwareSurface) {
                R.layout.view_player_surface
            } else {
                R.layout.view_player_texture
            }
            key(layoutResId) {
                AndroidView(
                    factory = { ctx ->
                        (LayoutInflater.from(ctx).inflate(layoutResId, null, false) as PlayerView).apply {
                            layoutParams = ViewGroup.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.MATCH_PARENT
                            )
                            useController = false
                            setKeepContentOnPlayerReset(true)
                            setShutterBackgroundColor(AndroidColor.BLACK)
                            setShowBuffering(PlayerView.SHOW_BUFFERING_NEVER)
                            subtitleView?.apply {
                                setApplyEmbeddedStyles(true)
                                setApplyEmbeddedFontSizes(true)
                                setBottomPaddingFraction(0.07f)
                                setStyle(
                                    CaptionStyleCompat(
                                        AndroidColor.WHITE,
                                        AndroidColor.argb(165, 0, 0, 0),
                                        AndroidColor.TRANSPARENT,
                                        CaptionStyleCompat.EDGE_TYPE_DROP_SHADOW,
                                        AndroidColor.BLACK,
                                        null
                                    )
                                )
                            }
                            playerViewRef = this
                        }
                    },
                    update = { view ->
                        playerViewRef = view
                        val activePlayer = exoPlayer
                        if (activePlayer != null && view.player !== activePlayer) {
                            view.player = activePlayer
                        } else if (activePlayer == null && view.player != null) {
                            view.player = null
                        }
                        if (view.resizeMode != resizeMode) {
                            view.resizeMode = resizeMode
                        }
                    },
                    onReset = { view ->
                        view.player = null
                        if (playerViewRef === view) playerViewRef = null
                    },
                    onRelease = { view ->
                        view.player = null
                        if (playerViewRef === view) playerViewRef = null
                    },
                    modifier = Modifier.fillMaxSize()
                )
            }
            // Media3 VideoFrameReleaseHelper sudah menyinkronkan Surface.setFrameRate() secara internal via BroadcastMediaCodecVideoRenderer.
            // Hanya panggil manual saat ExoPlayer belum terpasang dan bukan di emulator virtual (SurfaceFlinger Cuttlefish/Goldfish dapat macet).
            LaunchedEffect(playerViewRef, exoPlayer, sourceFps) {
                if (Build.VERSION.SDK_INT >= 30 &&
                    sourceFps > 0f &&
                    exoPlayer == null &&
                    !PlaybackSyncPolicy.isEmulatorEnvironment()
                ) {
                    val sv = playerViewRef?.videoSurfaceView as? SurfaceView
                    val s = sv?.holder?.surface
                    if (s != null && s.isValid) {
                        runCatching {
                            s.setFrameRate(
                                sourceFps,
                                Surface.FRAME_RATE_COMPATIBILITY_FIXED_SOURCE,
                                Surface.CHANGE_FRAME_RATE_ONLY_IF_SEAMLESS
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(UnstableApi::class)
@Composable
private fun RadioPlayerCanvas(
    playerInstance: ManagedPlayerInstance,
    channel: Channel,
    showWhiteLogoBox: Boolean,
    enableOnlineLogoFallback: Boolean
) {
    val exoPlayer by playerInstance.exoPlayer.collectAsStateWithLifecycle()
    val usingLegacy by playerInstance.usingLegacyMediaPlayer.collectAsStateWithLifecycle()
    val usingLibVlc by playerInstance.usingLibVlc.collectAsStateWithLifecycle()
    val isPlaying by playerInstance.isPlaying.collectAsStateWithLifecycle()
    val techInfo by playerInstance.techInfo.collectAsStateWithLifecycle()

    Image(
        painter = painterResource(id = R.drawable.img_radio_bg),
        contentDescription = "Latar Belakang Siaran Radio",
        modifier = Modifier.fillMaxSize(),
        contentScale = ContentScale.Crop
    )
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    listOf(
                        SlateCanvas.copy(alpha = 0.35f),
                        SlateCanvas.copy(alpha = 0.65f)
                    )
                )
            )
    )
    if (!usingLegacy && !usingLibVlc && exoPlayer != null) {
        AndroidView(
            factory = { ctx ->
                (LayoutInflater.from(ctx).inflate(R.layout.view_player_texture, null, false) as PlayerView).apply {
                    useController = false
                    setShowBuffering(PlayerView.SHOW_BUFFERING_NEVER)
                }
            },
            update = { view ->
                if (view.player !== exoPlayer) {
                    view.player = exoPlayer
                }
            },
            onReset = { view -> view.player = null },
            onRelease = { view -> view.player = null },
            modifier = Modifier.size(1.dp)
        )
    }
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
        modifier = Modifier.padding(16.dp)
    ) {
        ChannelLogoBox(
            channel = channel,
            showWhiteBox = showWhiteLogoBox,
            showChannelNumber = true,
            enableOnlineFallback = enableOnlineLogoFallback,
            width = 128.dp,
            height = 96.dp
        )
        Spacer(Modifier.height(14.dp))
        Text(
            text = channel.name,
            style = MaterialTheme.typography.headlineMedium,
            color = TextPrimary,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = "${techInfo.audioCodec} • ${techInfo.audioBitrateBadge} • ${techInfo.audioChannelMode.label}",
            style = MaterialTheme.typography.labelMedium,
            color = AmberBright
        )
        Spacer(Modifier.height(14.dp))
        RadioEqualizerVisualizer(
            isPlaying = isPlaying,
            accentColor = AmberBright
        )
    }
}

@Composable
private fun PlaybackBufferingErrorOverlay(
    playerInstance: ManagedPlayerInstance,
    onManualReconnect: (() -> Unit)?,
    modifier: Modifier = Modifier
) {
    val isBuffering by playerInstance.isBuffering.collectAsStateWithLifecycle()
    val errorMsg by playerInstance.errorMessage.collectAsStateWithLifecycle()
    val playbackStatus by playerInstance.playbackStatus.collectAsStateWithLifecycle()
    val reconnectAttempt by playerInstance.reconnectAttempt.collectAsStateWithLifecycle()
    val statusDetail by playerInstance.statusDetail.collectAsStateWithLifecycle()

    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        if (isBuffering && errorMsg.isNullOrBlank()) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                CircularProgressIndicator(
                    color = AmberBright,
                    modifier = Modifier.size(36.dp),
                    strokeWidth = 3.dp
                )
                if (playbackStatus == StreamPlaybackStatus.RECONNECTING) {
                    Surface(
                        color = SlateCanvas.copy(alpha = 0.80f),
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Text(
                            text = statusDetail.ifBlank { "Menghubungkan ulang ($reconnectAttempt/3)..." },
                            style = MaterialTheme.typography.labelMedium,
                            color = AmberBright,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }
                }
            }
        }

        if (!errorMsg.isNullOrBlank()) {
            Surface(
                color = SlateCanvas.copy(alpha = 0.90f),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.padding(16.dp)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = "Gangguan Pemutaran",
                        style = MaterialTheme.typography.titleMedium,
                        color = CrimsonLive,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = errorMsg.orEmpty(),
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextSecondary,
                        textAlign = TextAlign.Center
                    )
                    if (onManualReconnect != null) {
                        Spacer(Modifier.height(12.dp))
                        Button(
                            onClick = onManualReconnect,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = AmberBright,
                                contentColor = Color.Black
                            ),
                            modifier = Modifier.testTag("player_error_reconnect_btn")
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = Icons.Default.Refresh,
                                    contentDescription = "Muat ulang",
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(Modifier.width(6.dp))
                                Text("Muat Ulang / Reconnect", fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }
        }
    }
}
