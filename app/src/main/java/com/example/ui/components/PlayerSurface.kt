package com.example.ui.components

import android.graphics.Color as AndroidColor
import android.graphics.SurfaceTexture
import android.view.LayoutInflater
import android.view.Surface
import android.view.TextureView
import android.view.ViewGroup
import androidx.annotation.OptIn
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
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
import com.example.player.ManagedPlayerInstance
import com.example.ui.theme.AmberBright
import com.example.ui.theme.CrimsonLive
import com.example.ui.theme.SlateCanvas
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary

@OptIn(UnstableApi::class)
@Composable
fun UnifiedPlayerSurface(
    playerInstance: ManagedPlayerInstance,
    channel: Channel?,
    aspectRatioMode: AspectRatioMode,
    showRadioBackdrop: Boolean = true,
    showWhiteLogoBox: Boolean = true,
    enableOnlineLogoFallback: Boolean = true,
    modifier: Modifier = Modifier
) {
    val exoPlayer by playerInstance.exoPlayer.collectAsStateWithLifecycle()
    val usingLegacy by playerInstance.usingLegacyMediaPlayer.collectAsStateWithLifecycle()
    val isBuffering by playerInstance.isBuffering.collectAsStateWithLifecycle()
    val isPlaying by playerInstance.isPlaying.collectAsStateWithLifecycle()
    val errorMsg by playerInstance.errorMessage.collectAsStateWithLifecycle()
    val techInfo by playerInstance.techInfo.collectAsStateWithLifecycle()

    val aspectModifier = when (aspectRatioMode) {
        AspectRatioMode.RATIO_16_9 -> Modifier.aspectRatio(16f / 9f, matchHeightConstraintsFirst = false)
        AspectRatioMode.RATIO_4_3 -> Modifier.aspectRatio(4f / 3f, matchHeightConstraintsFirst = false)
        AspectRatioMode.ORIGINAL -> {
            if (techInfo.width > 0 && techInfo.height > 0) {
                Modifier.aspectRatio(techInfo.width.toFloat() / techInfo.height.toFloat())
            } else Modifier.fillMaxSize()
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
        modifier = modifier.background(Color.Black),
        contentAlignment = Alignment.Center
    ) {
        if (channel?.isRadio == true && showRadioBackdrop) {
            // Spec 14: Dedicated radio streaming background with equalizer & logo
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
            // Keep hidden/minimal TextureView-backed PlayerView attached if ExoPlayer is running audio + subtitles
            if (!usingLegacy && exoPlayer != null) {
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
        } else {
            Box(
                modifier = aspectModifier,
                contentAlignment = Alignment.Center
            ) {
                if (usingLegacy) {
                    AndroidView(
                        factory = { ctx ->
                            TextureView(ctx).apply {
                                layoutParams = ViewGroup.LayoutParams(
                                    ViewGroup.LayoutParams.MATCH_PARENT,
                                    ViewGroup.LayoutParams.MATCH_PARENT
                                )
                                surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                                    private var surface: Surface? = null

                                    override fun onSurfaceTextureAvailable(
                                        st: SurfaceTexture,
                                        width: Int,
                                        height: Int
                                    ) {
                                        surface?.release()
                                        val s = Surface(st)
                                        surface = s
                                        playerInstance.attachLegacySurface(s)
                                    }

                                    override fun onSurfaceTextureSizeChanged(
                                        st: SurfaceTexture,
                                        width: Int,
                                        height: Int
                                    ) {}

                                    override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean {
                                        playerInstance.attachLegacySurface(null)
                                        surface?.release()
                                        surface = null
                                        return true
                                    }

                                    override fun onSurfaceTextureUpdated(st: SurfaceTexture) {}
                                }
                            }
                        },
                        onRelease = {
                            playerInstance.attachLegacySurface(null)
                        },
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    AndroidView(
                        factory = { ctx ->
                            (LayoutInflater.from(ctx).inflate(R.layout.view_player_texture, null, false) as PlayerView).apply {
                                layoutParams = ViewGroup.LayoutParams(
                                    ViewGroup.LayoutParams.MATCH_PARENT,
                                    ViewGroup.LayoutParams.MATCH_PARENT
                                )
                                useController = false
                                setKeepContentOnPlayerReset(false)
                                setShutterBackgroundColor(AndroidColor.BLACK)
                                subtitleView?.apply {
                                    setApplyEmbeddedStyles(true)
                                    setApplyEmbeddedFontSizes(true)
                                    setStyle(
                                        CaptionStyleCompat(
                                            AndroidColor.WHITE,
                                            AndroidColor.argb(160, 0, 0, 0),
                                            AndroidColor.TRANSPARENT,
                                            CaptionStyleCompat.EDGE_TYPE_DROP_SHADOW,
                                            AndroidColor.BLACK,
                                            null
                                        )
                                    )
                                }
                            }
                        },
                        update = { view ->
                            if (view.player !== exoPlayer) {
                                view.player = exoPlayer
                            }
                            if (view.resizeMode != resizeMode) {
                                view.resizeMode = resizeMode
                            }
                        },
                        onReset = { view -> view.player = null },
                        onRelease = { view -> view.player = null },
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }
        }

        if (isBuffering) {
            CircularProgressIndicator(
                color = AmberBright,
                modifier = Modifier.size(36.dp),
                strokeWidth = 3.dp
            )
        }

        if (!errorMsg.isNullOrBlank()) {
            Surface(
                color = SlateCanvas.copy(alpha = 0.88f),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier
                    .padding(16.dp)
                    .align(Alignment.Center)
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
                }
            }
        }
    }
}
