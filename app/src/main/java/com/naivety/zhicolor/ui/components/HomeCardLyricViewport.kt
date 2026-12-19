package com.naivety.zhicolor.ui.components

import android.content.Context
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.sp
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.naivety.zhicolor.R
import com.naivety.zhicolor.bridge.HomeCardLyricBridge
import com.naivety.zhicolor.bridge.InAppLyricViewportView
import com.naivety.zhicolor.home.HomeCardPolicy
import com.naivety.zhicolor.lyrics.LyriconPayloadEncoder
import com.naivety.zhicolor.ui.screen.rememberSettingsRevision
import com.naivety.zhicolor.ui.theme.ADAPTIVE_THEME_TRANSITION_MS
import io.github.proify.lyricon.lyric.model.Song
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/**
 * Display-only continuous scrolling multi-line lyric viewport centered inside
 * the home music card. Delegates layout, word/line motion, alignment, glow,
 * waiting dots, translation/romanization, and vertical edge fade directly to the
 * lockscreen renderer in [InAppLyricViewportView] while staying touch-transparent.
 */
@Composable
internal fun HomeCardLyricViewport(
    effectiveSong: Song?,
    plainLyric: String?,
    playerPackage: String,
    trackTitle: String?,
    trackArtist: String?,
    positionProvider: () -> Long,
    scrubPositionMs: Long,
    isScrubbing: Boolean,
    isPlaying: Boolean,
    mediaAvailable: Boolean,
    compactLandscape: Boolean,
    isDark: Boolean,
    modifier: Modifier = Modifier,
    cardBackdropLuminance: Float? = null,
    resumeSyncing: Boolean = false,
) {
    val context = LocalContext.current
    val layoutDirection = LocalLayoutDirection.current
    val settingsRevision = rememberSettingsRevision()

    val config = remember(context, playerPackage, settingsRevision) {
        HomeCardLyricBridge.loadConfig(context, playerPackage)
    }

    var assembledState by remember {
        mutableStateOf(
            AssembledCardState(
                key = null,
                trackKey = "",
                cardModel = HomeCardLyricBridge.CardModel.empty(),
            ),
        )
    }

    val matchedSong = remember(effectiveSong, trackTitle, trackArtist) {
        effectiveSong?.takeIf {
            HomeCardPolicy.doesSongMatchTrack(it.name, it.artist, trackTitle, trackArtist)
        }
    }
    val matchedPlainLyric = if (effectiveSong != null && matchedSong == null) null else plainLyric

    val targetTrackKey = remember(
        playerPackage,
        trackTitle,
        trackArtist,
        matchedSong?.id,
        matchedSong?.name,
    ) {
        HomeCardPolicy.resolveCardTrackKey(
            playerPackage = playerPackage,
            title = trackTitle,
            artist = trackArtist,
            songId = matchedSong?.id,
            songName = matchedSong?.name,
        )
    }

    val hasCandidateInput = !matchedPlainLyric.isNullOrBlank() || !matchedSong?.lyrics.isNullOrEmpty()

    val modelKey = remember(
        matchedSong,
        matchedPlainLyric,
        playerPackage,
        targetTrackKey,
        config.cleanupEncoded,
        config.waitingDotsEnabled,
        mediaAvailable,
    ) {
        ModelBuildKey(
            song = matchedSong,
            plainLyric = matchedPlainLyric,
            playerPackage = playerPackage,
            trackKey = targetTrackKey,
            cleanupEncoded = config.cleanupEncoded,
            waitingDotsEnabled = config.waitingDotsEnabled,
            mediaAvailable = mediaAvailable,
        )
    }

    LaunchedEffect(modelKey) {
        if (!mediaAvailable) {
            assembledState = AssembledCardState(
                key = modelKey,
                trackKey = modelKey.trackKey,
                cardModel = HomeCardLyricBridge.CardModel.empty(),
            )
            return@LaunchedEffect
        }
        val built = withContext(Dispatchers.Default) {
            assembleCardModel(context, matchedSong, matchedPlainLyric, playerPackage)
        }
        assembledState = AssembledCardState(
            key = modelKey,
            trackKey = modelKey.trackKey,
            cardModel = built,
        )
    }

    val hasMatchingLyrics =
        mediaAvailable &&
            targetTrackKey.isNotEmpty() &&
            assembledState.trackKey == targetTrackKey &&
            assembledState.cardModel.rows.isNotEmpty()
    var timedOutTrackKey by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(mediaAvailable, targetTrackKey, hasMatchingLyrics) {
        if (!mediaAvailable || targetTrackKey.isEmpty() || hasMatchingLyrics) {
            timedOutTrackKey = null
            return@LaunchedEffect
        }
        timedOutTrackKey = null
        delay(HomeCardPolicy.TRACK_LYRIC_LOADING_TIMEOUT_MS)
        timedOutTrackKey = targetTrackKey
    }

    val quantizedCardLum = remember(cardBackdropLuminance) {
        cardBackdropLuminance?.takeIf { it.isFinite() }?.let { (it * 50f).roundToInt() / 50f }
    }
    val colors = remember(config.primaryColorHex, config.glowColorHex, isDark, quantizedCardLum) {
        HomeCardPolicy.resolveReadableLyricColors(
            primaryColorHex = config.primaryColorHex,
            glowColorHex = config.glowColorHex,
            isDark = isDark,
            cardBackdropLuminance = quantizedCardLum,
        )
    }
    val effectiveMainFontTenthsSp = remember(config.mainFontTenthsSp, compactLandscape) {
        HomeCardPolicy.computeCardMainFontTenthsSp(config.mainFontTenthsSp, compactLandscape)
    }
    val stablePositionProvider = remember(positionProvider) {
        InAppLyricViewportView.PositionProvider { positionProvider() }
    }

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.Center,
    ) {
        val stage = HomeCardPolicy.resolveCardLyricStage(
            mediaAvailable = mediaAvailable,
            targetTrackKey = targetTrackKey,
            assembledTrackKey = assembledState.trackKey,
            assembledHasRows = assembledState.cardModel.rows.isNotEmpty(),
            hasCandidateInput = hasCandidateInput,
            loadingTimedOut = targetTrackKey.isNotEmpty() && timedOutTrackKey == targetTrackKey,
            initialBuildPending = assembledState.key == null,
            resumeSyncing = resumeSyncing,
        )
        val isRtl = layoutDirection == LayoutDirection.Rtl
        val boundModel = if (mediaAvailable && stage.shouldBindAssembledModel) {
            assembledState.cardModel.model
        } else {
            null
        }
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx -> InAppLyricViewportView(ctx) },
            update = { view ->
                view.setHoldPositionForPendingTrackSwitch(false)
                view.bind(
                    boundModel,
                    config,
                    colors.primaryArgb,
                    colors.baseArgb,
                    colors.glowArgb,
                    colors.glowAllowed,
                    effectiveMainFontTenthsSp,
                    isPlaying,
                    isScrubbing,
                    scrubPositionMs,
                    stablePositionProvider,
                    compactLandscape,
                    isRtl,
                    if (mediaAvailable) targetTrackKey else "",
                    mediaAvailable && stage.showLoadingDots,
                )
            },
        )
        androidx.compose.animation.AnimatedVisibility(
            visible = !mediaAvailable,
            enter = fadeIn(tween(durationMillis = 220, delayMillis = 60)),
            exit = fadeOut(tween(durationMillis = 140)),
        ) {
            EmptyCardLyricNotice(
                text = stringResource(R.string.scr_no_track),
                colorArgb = colors.baseArgb,
            )
        }
        AnimatedVisibility(
            visible = mediaAvailable && stage.showNoLyricsNotice,
            enter = fadeIn(tween(durationMillis = 220, delayMillis = 80)),
            exit = fadeOut(tween(durationMillis = 140)),
        ) {
            EmptyCardLyricNotice(
                text = stringResource(R.string.scr_no_lyrics),
                colorArgb = colors.baseArgb,
            )
        }
    }
}

@Composable
private fun EmptyCardLyricNotice(
    text: String,
    colorArgb: Int,
) {
    val animatedColor by animateColorAsState(
        targetValue = Color(colorArgb).copy(alpha = 0.56f),
        animationSpec = tween(durationMillis = ADAPTIVE_THEME_TRANSITION_MS, easing = FastOutSlowInEasing),
        label = "emptyCardLyricNoticeColor",
    )
    BasicText(
        text = text,
        style = TextStyle(
            color = animatedColor,
            fontSize = 14.sp,
            lineHeight = 20.sp,
            fontWeight = FontWeight.Medium,
            textAlign = TextAlign.Center,
        ),
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.padding(horizontal = 20.dp),
    )
}

private data class AssembledCardState(
    val key: ModelBuildKey?,
    val trackKey: String,
    val cardModel: HomeCardLyricBridge.CardModel,
)

private data class ModelBuildKey(
    val song: Song?,
    val plainLyric: String?,
    val playerPackage: String,
    val trackKey: String,
    val cleanupEncoded: String,
    val waitingDotsEnabled: Boolean,
    val mediaAvailable: Boolean,
)

private fun assembleCardModel(
    context: Context,
    song: Song?,
    plainLyric: String?,
    playerPackage: String,
): HomeCardLyricBridge.CardModel {
    if (song != null) {
        val lyrics = song.lyrics.orEmpty()
        if (lyrics.size == 1 && lyrics[0].end > Long.MAX_VALUE / 8L) {
            return HomeCardLyricBridge.createPlainModel(lyrics[0].text)
        }
        val encoded = LyriconPayloadEncoder.encode(song, playerPackage)
        if (!encoded.isNullOrBlank()) {
            val assembled = HomeCardLyricBridge.assembleCardModel(context, encoded)
            if (assembled.rows.isNotEmpty()) {
                return assembled
            }
        }
    }
    val fallbackPlain = plainLyric?.trim().orEmpty()
    if (fallbackPlain.isNotEmpty()) {
        val firstLine = fallbackPlain.lineSequence()
            .map { it.trim() }
            .firstOrNull { it.isNotEmpty() }
            .orEmpty()
        if (firstLine.isNotEmpty()) {
            return HomeCardLyricBridge.createPlainModel(firstLine)
        }
    }
    return HomeCardLyricBridge.CardModel.empty()
}
