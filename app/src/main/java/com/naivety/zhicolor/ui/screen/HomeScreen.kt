package com.naivety.zhicolor.ui.screen

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.font.Typeface as ComposeTypeface
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kyant.backdrop.Backdrop
import com.naivety.zhicolor.R
import com.naivety.zhicolor.bridge.AppleLyricTypeface
import com.naivety.zhicolor.bridge.HomeCardLyricBridge
import com.naivety.zhicolor.home.HomeAudioState
import com.naivety.zhicolor.home.HomeCardPolicy
import com.naivety.zhicolor.home.HomePlayback
import com.naivety.zhicolor.home.HomeRepository
import com.naivety.zhicolor.ui.components.BurningCover
import com.naivety.zhicolor.ui.components.CardFluidCloudVoiceprint
import com.naivety.zhicolor.ui.components.HomeCardLyricViewport
import com.naivety.zhicolor.ui.components.HomeTransportControls
import com.naivety.zhicolor.ui.components.Interactive3DGlassCard
import com.naivety.zhicolor.ui.components.LocalCardBackdrop
import com.naivety.zhicolor.ui.components.LockscreenParitySeekBar
import com.naivety.zhicolor.ui.components.ScopeRestartActionButton
import com.naivety.zhicolor.ui.theme.LocalAdaptivePalette
import com.naivety.zhicolor.ui.theme.LocalDarkFraction
import com.naivety.zhicolor.ui.theme.LocalEffectiveDark
import com.naivety.zhicolor.ui.theme.rememberHeaderForegroundColor
import com.itos.coui.theme.CouiTheme
import io.github.proify.lyricon.lyric.model.Song
import kotlin.math.roundToInt

private val AppleRegularFontFamily by lazy {
    FontFamily(ComposeTypeface(AppleLyricTypeface.resolveWeight(400)))
}
private val AppleMediumFontFamily by lazy {
    FontFamily(ComposeTypeface(AppleLyricTypeface.resolveWeight(500)))
}
private val AppleBoldFontFamily by lazy {
    FontFamily(ComposeTypeface(AppleLyricTypeface.resolveWeight(700)))
}

/**
 * Centered portrait-first Home screen hosting a permanent liquid-glass music card with
 * top cover metadata, central continuous lockscreen-parity lyrics, and bottom transport controls.
 */
@Composable
internal fun HomeScreen(
    bottomInnerPadding: Dp,
    cover: ImageBitmap?,
    effectiveSong: Song?,
    plainLyric: String?,
    modifier: Modifier = Modifier,
    audio: HomeAudioState? = null,
    cardBackdropLuminance: Float? = null,
    onPagerGestureLockChanged: (Boolean) -> Unit = {},
) {
    val context = LocalContext.current
    val playback by HomeRepository.playback.collectAsState()
    val resumeSyncing by HomeRepository.resumeSyncing.collectAsState()

    var isScrubbing by remember { mutableStateOf(false) }
    var scrubPositionMs by remember { mutableLongStateOf(0L) }
    LaunchedEffect(isScrubbing) {
        onPagerGestureLockChanged(isScrubbing)
    }
    DisposableEffect(Unit) {
        onDispose {
            onPagerGestureLockChanged(false)
        }
    }

    val cardBackdrop = LocalCardBackdrop.current
    val safeInsets = WindowInsets.systemBars.asPaddingValues()
    val topInset = safeInsets.calculateTopPadding()
    val headerFg = rememberHeaderForegroundColor()

    Box(modifier.fillMaxSize()) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .padding(top = topInset, bottom = bottomInnerPadding),
            contentAlignment = Alignment.Center,
        ) {
            val availableHeight = maxHeight.coerceAtLeast(240.dp)
            val isLandscape = maxWidth > maxHeight
            val compactLandscape = isLandscape && availableHeight < 430.dp

            val cardWidth = if (isLandscape) {
                minOf(560.dp, (maxWidth - 40.dp).coerceAtLeast(320.dp))
            } else {
                minOf(354.dp, (maxWidth - 24.dp).coerceAtLeast(256.dp))
            }
            val cardHeight = if (compactLandscape) {
                (availableHeight - 16.dp).coerceIn(220.dp, 332.dp)
            } else {
                minOf(484.dp, (availableHeight - 24.dp).coerceAtLeast(320.dp))
            }
            val cardCorner = if (compactLandscape) 28.dp else 30.dp

            MusicControlCard(
                playback = playback,
                cover = cover,
                effectiveSong = effectiveSong,
                plainLyric = plainLyric,
                audio = audio,
                resumeSyncing = resumeSyncing,
                scrubPositionMs = scrubPositionMs,
                isScrubbing = isScrubbing,
                compactLandscape = compactLandscape,
                backdrop = cardBackdrop,
                cardBackdropLuminance = cardBackdropLuminance,
                width = cardWidth,
                height = cardHeight,
                cornerRadius = cardCorner,
                onScrubStateChanged = { scrubbing, pos ->
                    if (scrubbing) {
                        HomeRepository.updateOrBeginSeekScrub(pos)
                    } else {
                        HomeRepository.cancelSeekScrub()
                    }
                    isScrubbing = scrubbing
                    scrubPositionMs = pos
                },
                onPrevious = { HomeRepository.skipToPrevious(context) },
                onPlayPause = { HomeRepository.playPause(context) },
                onNext = { HomeRepository.skipToNext(context) },
                onSeekTo = { target ->
                    scrubPositionMs = target
                    isScrubbing = false
                    HomeRepository.seekTo(context, target)
                },
            )
        }
        ScopeRestartActionButton(
            iconTint = headerFg,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(top = topInset + 4.dp, end = 8.dp),
        )
    }
}

@Composable
private fun MusicControlCard(
    playback: HomePlayback,
    cover: ImageBitmap?,
    effectiveSong: Song?,
    plainLyric: String?,
    audio: HomeAudioState?,
    resumeSyncing: Boolean,
    scrubPositionMs: Long,
    isScrubbing: Boolean,
    compactLandscape: Boolean,
    backdrop: Backdrop?,
    cardBackdropLuminance: Float?,
    width: Dp,
    height: Dp,
    cornerRadius: Dp,
    onScrubStateChanged: (Boolean, Long) -> Unit,
    onPrevious: () -> Unit,
    onPlayPause: () -> Unit,
    onNext: () -> Unit,
    onSeekTo: (Long) -> Unit,
) {
    val context = LocalContext.current
    val dark = LocalEffectiveDark.current
    val palette = LocalAdaptivePalette.current
    val settingsRevision = rememberSettingsRevision()
    val lyricConfig = remember(context, playback.playerPackage, settingsRevision) {
        HomeCardLyricBridge.loadConfig(context, playback.playerPackage.orEmpty())
    }
    val quantizedCardLum = remember(cardBackdropLuminance) {
        cardBackdropLuminance?.takeIf { it.isFinite() }?.let { (it * 50f).roundToInt() / 50f }
    }
    val lyricColors = remember(
        lyricConfig.primaryColorHex,
        lyricConfig.glowColorHex,
        dark,
        quantizedCardLum,
    ) {
        HomeCardPolicy.resolveReadableLyricColors(
            primaryColorHex = lyricConfig.primaryColorHex,
            glowColorHex = lyricConfig.glowColorHex,
            isDark = dark,
            cardBackdropLuminance = quantizedCardLum,
        )
    }
    val seekBarEnabled = playback.mediaAvailable && playback.durationMs > 0L

    val targetCoverSize = remember(cover?.width, cover?.height, compactLandscape) {
        HomeCardPolicy.computeShapedCoverDp(
            imageWidthPx = cover?.width ?: 0,
            imageHeightPx = cover?.height ?: 0,
            maxEdgeDp = if (compactLandscape) 88f else 98f,
            fallbackSquareDp = if (compactLandscape) 80f else 92f,
        )
    }
    val coverWidthDp by animateDpAsState(
        targetValue = targetCoverSize.widthDp.dp,
        animationSpec = tween(durationMillis = 320, easing = FastOutSlowInEasing),
        label = "coverWidthDp",
    )
    val coverHeightDp by animateDpAsState(
        targetValue = targetCoverSize.heightDp.dp,
        animationSpec = tween(durationMillis = 320, easing = FastOutSlowInEasing),
        label = "coverHeightDp",
    )
    val coverPlayScale by animateFloatAsState(
        targetValue = if (!playback.mediaAvailable || playback.playing) 1f else 0.92f,
        animationSpec = spring(dampingRatio = 0.72f, stiffness = 360f),
        label = "heroCoverPlayScale",
    )
    val coverShadowDp by animateDpAsState(
        targetValue = if (!playback.mediaAvailable || playback.playing) 10.dp else 4.dp,
        animationSpec = spring(dampingRatio = 0.80f, stiffness = 340f),
        label = "heroCoverShadow",
    )

    val title = playback.title?.takeIf(String::isNotBlank) ?: stringResource(R.string.scr_no_track)
    val artist = playback.artist?.takeIf(String::isNotBlank) ?: stringResource(R.string.scr_unknown_artist)
    val duration = playback.durationMs.coerceAtLeast(0L)
    val hasTrack = !playback.title.isNullOrBlank()

    Interactive3DGlassCard(
        modifier = Modifier.size(width, height),
        cornerRadius = cornerRadius,
        maxTiltDeg = 10.5f,
        blockHorizontalPagerSwipe = true,
        allowVerticalParentScroll = false,
        backdrop = backdrop,
    ) {
        if (compactLandscape) {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 20.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(
                    modifier = Modifier.width(188.dp).fillMaxHeight(),
                    verticalArrangement = Arrangement.Center,
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(coverWidthDp, coverHeightDp)
                                .graphicsLayer {
                                    scaleX = coverPlayScale
                                    scaleY = coverPlayScale
                                }
                                .shadow(
                                    elevation = coverShadowDp,
                                    shape = RoundedCornerShape(14.dp),
                                    ambientColor = Color.Black.copy(alpha = 0.32f),
                                    spotColor = Color.Black.copy(alpha = 0.36f),
                                ),
                        ) {
                            ShapedHeroCover(
                                cover = cover,
                                cornerRadius = 14.dp,
                                glowColor = palette.glowColor,
                                dark = dark,
                                rimStrength = 0.55f,
                                modifier = Modifier.fillMaxSize(),
                            )
                        }
                        CardFluidCloudVoiceprint(
                            audio = audio,
                            playing = playback.playing,
                            visible = playback.mediaAvailable,
                            lyricPrimaryArgb = lyricColors.primaryArgb,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    AnimatedContent(
                        targetState = Triple(title, artist, hasTrack),
                        transitionSpec = {
                            (fadeIn(tween(durationMillis = 220, delayMillis = 50)) +
                                slideInVertically(
                                    animationSpec = spring(dampingRatio = 0.85f, stiffness = 420f),
                                ) { (it * 0.22f).roundToInt() })
                                .togetherWith(fadeOut(tween(durationMillis = 130)))
                        },
                        contentAlignment = Alignment.CenterStart,
                        label = "compactTrackHeaderCrossfade",
                    ) { (t, a, showArtist) ->
                        Column(Modifier.fillMaxWidth()) {
                            BasicText(
                                text = t,
                                style = TextStyle(
                                    fontFamily = AppleBoldFontFamily,
                                    fontSize = 15.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = CouiTheme.colorScheme.onSurface,
                                ),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (showArtist) {
                                Spacer(Modifier.height(3.dp))
                                BasicText(
                                    text = a,
                                    style = TextStyle(
                                        fontFamily = AppleRegularFontFamily,
                                        fontSize = 12.5.sp,
                                        color = CouiTheme.colorScheme.onSurfaceVariant,
                                    ),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
                Spacer(Modifier.width(16.dp))
                Column(
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                ) {
                    HomeCardLyricViewport(
                        effectiveSong = effectiveSong,
                        plainLyric = plainLyric,
                        playerPackage = playback.playerPackage.orEmpty(),
                        trackTitle = playback.title,
                        trackArtist = playback.artist,
                        positionProvider = { HomeRepository.currentLyricPositionMs() },
                        scrubPositionMs = scrubPositionMs,
                        isScrubbing = isScrubbing,
                        isPlaying = playback.playing,
                        mediaAvailable = playback.mediaAvailable,
                        compactLandscape = true,
                        isDark = dark,
                        cardBackdropLuminance = cardBackdropLuminance,
                        resumeSyncing = resumeSyncing,
                        modifier = Modifier.fillMaxWidth().weight(1f),
                    )
                    Spacer(Modifier.height(6.dp))
                    LockscreenParitySeekBar(
                        playback = playback,
                        durationMs = duration,
                        enabled = seekBarEnabled,
                        cardBackdropLuminance = quantizedCardLum,
                        timeFontFamily = AppleMediumFontFamily,
                        onScrubStateChanged = onScrubStateChanged,
                        onSeekTo = onSeekTo,
                    )
                    Spacer(Modifier.height(6.dp))
                    HomeTransportControls(
                        playing = playback.playing,
                        onPrevious = onPrevious,
                        onPlayPause = onPlayPause,
                        onNext = onNext,
                    )
                }
            }
        } else {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(vertical = 18.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier
                            .size(coverWidthDp, coverHeightDp)
                            .graphicsLayer {
                                scaleX = coverPlayScale
                                scaleY = coverPlayScale
                            }
                            .shadow(
                                elevation = coverShadowDp,
                                shape = RoundedCornerShape(16.dp),
                                ambientColor = Color.Black.copy(alpha = 0.34f),
                                spotColor = Color.Black.copy(alpha = 0.38f),
                            ),
                    ) {
                        ShapedHeroCover(
                            cover = cover,
                            cornerRadius = 16.dp,
                            glowColor = palette.glowColor,
                            dark = dark,
                            rimStrength = 0.55f,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                    Spacer(Modifier.width(14.dp))
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = coverHeightDp),
                        verticalArrangement = Arrangement.Center,
                    ) {
                        AnimatedContent(
                            targetState = Triple(title, artist, hasTrack),
                            transitionSpec = {
                                (fadeIn(tween(durationMillis = 220, delayMillis = 50)) +
                                    slideInVertically(
                                        animationSpec = spring(dampingRatio = 0.85f, stiffness = 420f),
                                    ) { (it * 0.22f).roundToInt() })
                                    .togetherWith(fadeOut(tween(durationMillis = 130)))
                            },
                            contentAlignment = Alignment.CenterStart,
                            label = "portraitTrackHeaderCrossfade",
                        ) { (t, a, showArtist) ->
                            Column(Modifier.fillMaxWidth()) {
                                BasicText(
                                    text = t,
                                    style = TextStyle(
                                        fontFamily = AppleBoldFontFamily,
                                        fontSize = 18.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = CouiTheme.colorScheme.onSurface,
                                    ),
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (showArtist) {
                                    Spacer(Modifier.height(4.dp))
                                    BasicText(
                                        text = a,
                                        style = TextStyle(
                                            fontFamily = AppleMediumFontFamily,
                                            fontSize = 13.5.sp,
                                            color = CouiTheme.colorScheme.onSurfaceVariant,
                                        ),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }
                    Spacer(Modifier.width(10.dp))
                    CardFluidCloudVoiceprint(
                        audio = audio,
                        playing = playback.playing,
                        visible = playback.mediaAvailable,
                        lyricPrimaryArgb = lyricColors.primaryArgb,
                        modifier = Modifier.size(26.dp),
                    )
                }
                Spacer(Modifier.height(10.dp))
                HomeCardLyricViewport(
                    effectiveSong = effectiveSong,
                    plainLyric = plainLyric,
                    playerPackage = playback.playerPackage.orEmpty(),
                    trackTitle = playback.title,
                    trackArtist = playback.artist,
                    positionProvider = { HomeRepository.currentLyricPositionMs() },
                    scrubPositionMs = scrubPositionMs,
                    isScrubbing = isScrubbing,
                    isPlaying = playback.playing,
                    mediaAvailable = playback.mediaAvailable,
                    compactLandscape = false,
                    isDark = dark,
                    cardBackdropLuminance = cardBackdropLuminance,
                    resumeSyncing = resumeSyncing,
                    modifier = Modifier.fillMaxWidth().weight(1f),
                )
                Spacer(Modifier.height(10.dp))
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    LockscreenParitySeekBar(
                        playback = playback,
                        durationMs = duration,
                        enabled = seekBarEnabled,
                        cardBackdropLuminance = quantizedCardLum,
                        timeFontFamily = AppleMediumFontFamily,
                        onScrubStateChanged = onScrubStateChanged,
                        onSeekTo = onSeekTo,
                    )
                    Spacer(Modifier.height(10.dp))
                    HomeTransportControls(
                        playing = playback.playing,
                        onPrevious = onPrevious,
                        onPlayPause = onPlayPause,
                        onNext = onNext,
                    )
                }
            }
        }
    }
}

@Composable
private fun ShapedHeroCover(
    cover: ImageBitmap?,
    cornerRadius: Dp,
    glowColor: Color,
    dark: Boolean,
    rimStrength: Float,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(cornerRadius)
    Box(modifier = modifier.clip(shape)) {
        if (cover != null) {
            BurningCover(
                bitmap = cover,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Image(
                painter = painterResource(R.drawable.ic_brand_generated),
                contentDescription = stringResource(R.string.scr_cover),
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
        val darkFraction = LocalDarkFraction.current
        val rimColors = remember(glowColor, darkFraction, rimStrength) {
            val rimAlpha = (0.20f * rimStrength).coerceIn(0.08f, 0.56f)
            val lightRim = (rimAlpha + 0.14f).coerceAtMost(0.75f)
            val topRimAlpha = lightRim + (rimAlpha - lightRim) * darkFraction
            listOf(
                Color.White.copy(alpha = topRimAlpha),
                glowColor.copy(alpha = rimAlpha * 0.80f),
                Color.White.copy(alpha = 0.08f * rimStrength),
            )
        }
        Spacer(
            Modifier
                .matchParentSize()
                .drawWithCache {
                    val rPx = cornerRadius.toPx()
                    val corner = CornerRadius(rPx, rPx)
                    val brush = Brush.linearGradient(colors = rimColors)
                    val stroke = Stroke(width = 1.dp.toPx())
                    onDrawBehind {
                        drawRoundRect(
                            brush = brush,
                            cornerRadius = corner,
                            style = stroke,
                        )
                    }
                },
        )
    }
}
