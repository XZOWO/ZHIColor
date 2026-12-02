package com.naivety.zhicolor.ui.screen

import android.graphics.BlurMaskFilter
import android.os.SystemClock
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import kotlin.math.abs
import kotlin.math.hypot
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
import com.naivety.zhicolor.ui.components.ScopeRestartActionButton
import com.naivety.zhicolor.ui.components.controlFrostBackdrop
import com.naivety.zhicolor.ui.theme.ADAPTIVE_THEME_TRANSITION_MS
import com.naivety.zhicolor.ui.theme.LocalAdaptivePalette
import com.naivety.zhicolor.ui.theme.LocalDarkFraction
import com.naivety.zhicolor.ui.theme.LocalEffectiveDark
import com.naivety.zhicolor.ui.theme.rememberHeaderForegroundColor
import io.github.proify.lyricon.lyric.model.Song
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme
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
    val seekBarGlowSpec = remember(
        seekBarEnabled,
        lyricConfig.glowEnabled,
        lyricConfig.glowIntensityPercent,
        lyricConfig.glowRadiusPercent,
        palette.glowColor,
        playback.playing,
        isScrubbing,
        dark,
        quantizedCardLum,
    ) {
        HomeCardPolicy.computeSeekBarGlowSpec(
            mediaEnabled = seekBarEnabled,
            lyricGlowEnabled = lyricConfig.glowEnabled,
            glowIntensityPercent = lyricConfig.glowIntensityPercent,
            glowRadiusPercent = lyricConfig.glowRadiusPercent,
            paletteGlowArgb = palette.glowColor.toArgb(),
            playing = playback.playing,
            dragging = isScrubbing,
            isDark = dark,
            cardBackdropLuminance = quantizedCardLum,
        )
    }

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
                                .shadow(
                                    elevation = 8.dp,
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
                    Text(
                        text = title,
                        fontFamily = AppleBoldFontFamily,
                        fontSize = 15.5.sp,
                        fontWeight = FontWeight.Bold,
                        color = MiuixTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (hasTrack) {
                        Spacer(Modifier.height(3.dp))
                        Text(
                            text = artist,
                            fontFamily = AppleRegularFontFamily,
                            fontSize = 12.5.sp,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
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
                    CardSeekBar(
                        playback = playback,
                        durationMs = duration,
                        enabled = seekBarEnabled,
                        glowSpec = seekBarGlowSpec,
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
                            .shadow(
                                elevation = 8.dp,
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
                        Text(
                            text = title,
                            fontFamily = AppleBoldFontFamily,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold,
                            color = MiuixTheme.colorScheme.onSurface,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (hasTrack) {
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = artist,
                                fontFamily = AppleMediumFontFamily,
                                fontSize = 13.5.sp,
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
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
                    CardSeekBar(
                        playback = playback,
                        durationMs = duration,
                        enabled = seekBarEnabled,
                        glowSpec = seekBarGlowSpec,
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

@Composable
private fun CardSeekBar(
    playback: HomePlayback,
    durationMs: Long,
    enabled: Boolean,
    glowSpec: HomeCardPolicy.SeekBarGlowSpec,
    onScrubStateChanged: (Boolean, Long) -> Unit,
    onSeekTo: (Long) -> Unit,
) {
    val darkFraction = LocalDarkFraction.current
    val palette = LocalAdaptivePalette.current
    val accent = palette.accentHighlight
    val onSurface = MiuixTheme.colorScheme.onSurface
    val glowColorTarget = if (glowSpec.enabled && glowSpec.colorArgb != 0) Color(glowSpec.colorArgb) else palette.glowColor
    val animatedGlowColor by animateColorAsState(
        targetValue = glowColorTarget,
        animationSpec = tween(durationMillis = ADAPTIVE_THEME_TRANSITION_MS, easing = FastOutSlowInEasing),
        label = "seekGlowColor",
    )
    val animatedGlowAlpha by animateFloatAsState(
        targetValue = if (glowSpec.enabled) glowSpec.alpha else 0f,
        animationSpec = tween(durationMillis = ADAPTIVE_THEME_TRANSITION_MS, easing = FastOutSlowInEasing),
        label = "seekGlowAlpha",
    )
    val trackSurfaceAlpha = 0.12f + (0.14f - 0.12f) * darkFraction
    val trackHighlightAlpha = 0.22f + (0.16f - 0.22f) * darkFraction
    val activeBarAlpha = 0.74f + (0.68f - 0.74f) * darkFraction
    var livePosMs by remember { mutableLongStateOf(HomeRepository.currentEffectivePositionMs()) }
    LaunchedEffect(playback) {
        val now = SystemClock.elapsedRealtime()
        livePosMs = HomeRepository.currentEffectivePositionMs(now)
        val keepPollingAtStart = playback.playing ||
            HomeRepository.isSeekScrubOrCommitActive(now) ||
            HomeRepository.isSeekPostGuardActive(now)
        if (!keepPollingAtStart) return@LaunchedEffect
        while (isActive) {
            val tickNow = SystemClock.elapsedRealtime()
            livePosMs = HomeRepository.currentEffectivePositionMs(tickNow)
            val keepPolling = playback.playing ||
                HomeRepository.isSeekScrubOrCommitActive(tickNow) ||
                HomeRepository.isSeekPostGuardActive(tickNow)
            if (!keepPolling) break
            delay(75L)
        }
    }
    var dragging by remember { mutableStateOf(false) }
    var dragFraction by remember { mutableFloatStateOf(0f) }

    val safeDuration = durationMs.coerceAtLeast(1L)
    val fraction = if (dragging) dragFraction else (livePosMs.toFloat() / safeDuration).coerceIn(0f, 1f)
    val displayPos = if (dragging) (dragFraction * durationMs).toLong() else livePosMs
    val displaySec = displayPos.coerceAtLeast(0L) / 1000L
    val totalSec = durationMs.coerceAtLeast(0L) / 1000L
    val displayTimeText = remember(displaySec) { formatMediaTimeSeconds(displaySec) }
    val totalTimeText = remember(totalSec) { formatMediaTimeSeconds(totalSec) }
    val trackHeight by animateFloatAsState(
        targetValue = if (dragging) 8.5.dp.value else 5.5.dp.value,
        animationSpec = tween(160),
        label = "seekHeight",
    )

    val glowPaint = remember {
        android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            style = android.graphics.Paint.Style.STROKE
            strokeCap = android.graphics.Paint.Cap.ROUND
        }
    }
    var cachedBlurKey by remember { mutableIntStateOf(-1) }
    var cachedBlurFilter by remember { mutableStateOf<BlurMaskFilter?>(null) }

    val latestEnabled by rememberUpdatedState(enabled)
    val latestDurationMs by rememberUpdatedState(durationMs)
    val latestOnScrubStateChanged by rememberUpdatedState(onScrubStateChanged)
    val latestOnSeekTo by rememberUpdatedState(onSeekTo)

    Column(Modifier.fillMaxWidth()) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(32.dp)
                .pointerInput(Unit) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Main)
                        val dur = latestDurationMs
                        if (!latestEnabled || dur <= 0L) return@awaitEachGesture
                        // Claim DOWN immediately so HorizontalPager never starts a competing swipe
                        // during aggressive seekbar drags; 3D card tilt observes Initial pass upstream.
                        down.consume()
                        val touchSlop = viewConfiguration.touchSlop
                        var dragStarted = false
                        var currentFraction = (down.position.x / size.width.toFloat().coerceAtLeast(1f)).coerceIn(0f, 1f)
                        dragFraction = currentFraction
                        while (true) {
                            val event = awaitPointerEvent(PointerEventPass.Main)
                            val change = event.changes.firstOrNull { it.id == down.id }
                            if (change == null) {
                                if (dragStarted) {
                                    val current = HomeRepository.currentEffectivePositionMs()
                                    livePosMs = current
                                    latestOnScrubStateChanged(false, current)
                                    dragging = false
                                }
                                break
                            }
                            if (change.changedToUpIgnoreConsumed() || !change.pressed) {
                                change.consume()
                                val finalF = if (dragStarted) {
                                    currentFraction
                                } else {
                                    (change.position.x / size.width.toFloat().coerceAtLeast(1f)).coerceIn(0f, 1f)
                                }
                                val target = (finalF * latestDurationMs.coerceAtLeast(0L)).toLong()
                                livePosMs = target
                                latestOnSeekTo(target)
                                dragging = false
                                break
                            }
                            val dx = change.position.x - down.position.x
                            val dy = change.position.y - down.position.y
                            if (!dragStarted && (abs(dx) >= touchSlop * 0.35f || hypot(dx, dy) >= touchSlop * 0.5f)) {
                                dragStarted = true
                                dragging = true
                            }
                            change.consume()
                            for (other in event.changes) {
                                if (!other.isConsumed) other.consume()
                            }
                            if (dragStarted) {
                                currentFraction = (change.position.x / size.width.toFloat().coerceAtLeast(1f)).coerceIn(0f, 1f)
                                dragFraction = currentFraction
                                val activeDur = latestDurationMs.coerceAtLeast(0L)
                                latestOnScrubStateChanged(true, (currentFraction * activeDur).toLong())
                            }
                        }
                    }
                },
            contentAlignment = Alignment.Center,
        ) {
            if (animatedGlowAlpha > 0.005f && fraction > 0.002f) {
                Canvas(Modifier.fillMaxSize()) {
                    val cy = size.height * 0.5f
                    val endX = (size.width * fraction).coerceIn(0f, size.width)
                    val strokePx = trackHeight.dp.toPx()
                    val blurPx = glowSpec.radiusDp.coerceAtLeast(1f).dp.toPx().coerceAtLeast(1f)
                    val blurKey = (blurPx * 4f).roundToInt().coerceAtLeast(1)
                    if (cachedBlurFilter == null || cachedBlurKey != blurKey) {
                        cachedBlurKey = blurKey
                        cachedBlurFilter = BlurMaskFilter(blurPx, BlurMaskFilter.Blur.NORMAL)
                    }
                    glowPaint.maskFilter = cachedBlurFilter
                    glowPaint.color = animatedGlowColor.copy(alpha = animatedGlowAlpha).toArgb()
                    glowPaint.strokeWidth = strokePx * 1.35f
                    drawIntoCanvas { canvas ->
                        canvas.nativeCanvas.drawLine(0f, cy, endX, cy, glowPaint)
                        glowPaint.style = android.graphics.Paint.Style.FILL
                        canvas.nativeCanvas.drawCircle(
                            endX,
                            cy,
                            (if (dragging) 8.dp.toPx() else 5.5.dp.toPx()) + blurPx * 0.18f,
                            glowPaint,
                        )
                        glowPaint.style = android.graphics.Paint.Style.STROKE
                    }
                }
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(trackHeight.dp)
                    .controlFrostBackdrop(
                        shape = CircleShape,
                        blurRadius = 14.dp,
                        surfaceTint = onSurface.copy(alpha = trackSurfaceAlpha),
                        highlightAlpha = trackHighlightAlpha,
                    ),
            ) {
                Canvas(Modifier.fillMaxSize()) {
                    val cy = size.height * 0.5f
                    val endX = size.width * fraction
                    val stroke = size.height
                    drawLine(
                        color = accent.copy(alpha = activeBarAlpha),
                        start = Offset(0f, cy),
                        end = Offset(endX, cy),
                        strokeWidth = stroke,
                        cap = StrokeCap.Round,
                    )
                }
            }
            Canvas(Modifier.fillMaxSize()) {
                if (enabled) {
                    val cy = size.height * 0.5f
                    val cx = size.width * fraction
                    drawCircle(
                        color = accent.copy(alpha = 0.96f),
                        radius = if (dragging) 7.5.dp.toPx() else 5.dp.toPx(),
                        center = Offset(cx, cy),
                    )
                }
            }
        }
        val timeStyle = TextStyle(
            fontFamily = AppleMediumFontFamily,
            fontSize = 11.sp,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            fontFeatureSettings = "tnum",
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            BasicText(
                text = displayTimeText,
                style = timeStyle,
            )
            BasicText(
                text = totalTimeText,
                style = timeStyle,
            )
        }
    }
}

private fun formatMediaTimeSeconds(totalSec: Long): String {
    if (totalSec <= 0L) return "00:00"
    return "%02d:%02d".format(totalSec / 60L, totalSec % 60L)
}
