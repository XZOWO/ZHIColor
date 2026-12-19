package com.naivety.zhicolor

import android.content.Context
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.foundation.MutatePriority
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.stopScroll
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModelProvider
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.itos.coui.backdrop.couiBackdrop
import com.itos.coui.backdrop.rememberCouiBackdrop
import com.itos.coui.menu.ProvideCouiMenuBackdrop
import com.itos.coui.theme.CouiTheme
import com.naivety.zhicolor.access.AccessGateScreen
import com.naivety.zhicolor.access.AccessViewModel
import com.naivety.zhicolor.bridge.LyricAppearanceSettings
import com.naivety.zhicolor.home.BackgroundMotionPolicy
import com.naivety.zhicolor.home.HomeRepository
import com.naivety.zhicolor.home.rememberHomeArtwork
import com.naivety.zhicolor.home.rememberHomeAudio
import com.naivety.zhicolor.localization.AppLanguage
import com.naivety.zhicolor.ui.components.LocalCardBackdrop
import com.naivety.zhicolor.ui.components.contour.LocalAppContourHighlight
import com.naivety.zhicolor.ui.components.contour.rememberAppContourHighlightState
import com.naivety.zhicolor.ui.components.coui.LocalBackgroundCouiBackdrop
import com.naivety.zhicolor.ui.components.background.AmbientFlowArtwork
import com.naivety.zhicolor.ui.components.background.ArtworkMusicBackground
import com.naivety.zhicolor.ui.components.background.LocalArtworkBackgroundActive
import com.naivety.zhicolor.ui.components.motion.AppNavigationEntrance
import com.naivety.zhicolor.ui.components.motion.LocalMainTabActive
import com.naivety.zhicolor.ui.components.motion.PredictiveBackWindowCompat
import com.naivety.zhicolor.ui.components.navigation.AppNavigationBar
import com.naivety.zhicolor.ui.components.navigation.AppNavigationPolicy
import com.naivety.zhicolor.ui.screen.AboutScreen
import com.naivety.zhicolor.ui.screen.HomeScreen
import androidx.compose.ui.layout.onGloballyPositioned
import com.naivety.zhicolor.ui.screen.LyricsScreen
import com.naivety.zhicolor.ui.screen.ToolsScreen
import com.naivety.zhicolor.ui.screen.rememberSettingsRevision
import com.naivety.zhicolor.ui.theme.AdaptiveAccentPolicy
import com.naivety.zhicolor.ui.theme.AppTheme
import com.naivety.zhicolor.ui.theme.BackdropLuminanceSnapshot
import com.naivety.zhicolor.ui.theme.rememberArtworkAccentPalette
import com.naivety.zhicolor.ui.theme.rememberCoverBackdropLuminance
import com.naivety.zhicolor.update.UpdateFeedbackEffect
import com.naivety.zhicolor.update.UpdateViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private val access by lazy { ViewModelProvider(this)[AccessViewModel::class.java] }
    private val updates by lazy { ViewModelProvider(this)[UpdateViewModel::class.java] }
    private var foreground by mutableStateOf(false)

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(AppLanguage.wrap(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            AppTheme {
                if (!access.state.showGate) {
                    if (foreground && access.state.allowed) {
                        DisposableEffect(Unit) {
                            HomeRepository.start(this@MainActivity)
                            updates.onForeground()
                            onDispose {
                                updates.onBackground(isChangingConfigurations)
                                HomeRepository.stop()
                            }
                        }
                    }
                    AppShell(updates)
                } else {
                    LaunchedEffect(access.state.accessRevoked) {
                        // Only confirmed missing permissions open the gate; privileged work stays
                        // stopped while gated and resumes once both permissions are verified.
                        HomeRepository.stop()
                        if (access.state.accessRevoked) updates.onAccessRevoked()
                    }
                    AccessGateScreen(state = access.state)
                }
            }
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        PredictiveBackWindowCompat.onActivityAttachedToWindow(this)
    }

    override fun onStart() {
        super.onStart()
        HomeRepository.markForegroundResumePending()
        access.onForeground()
        foreground = true
    }

    override fun onStop() {
        foreground = false
        access.onBackground()
        super.onStop()
    }
}

@Composable
private fun AppShell(updates: UpdateViewModel) {
    val playback by HomeRepository.playback.collectAsState()
    val cover by rememberHomeArtwork(playback.cover, playback.mediaAvailable)
    var displayedCover by remember { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(playback.mediaAvailable, cover) {
        if (!playback.mediaAvailable || cover == null) {
            displayedCover = null
        } else if (displayedCover !== cover) {
            delay(250L)
            if (displayedCover !== cover) {
                displayedCover = cover
            }
        }
    }
    val context = LocalContext.current
    val settingsRevision = rememberSettingsRevision()
    val appearance = remember(context, settingsRevision) { LyricAppearanceSettings.load(context) }
    val backgroundAudioReactive = appearance.backgroundAnimation
    val artworkBackgroundActive = BackgroundMotionPolicy.showArtwork(playback.mediaAvailable, cover != null)
    val backgroundTrackKey = "${playback.playerPackage}|${playback.title}|${playback.artist}"
    val routes = AppNavigationPolicy.routes
    val pager = rememberPagerState { routes.size }
    val homeTabVisible = routes[pager.settledPage] == "home" || routes[pager.targetPage] == "home"
    val audio = rememberHomeAudio(
        playing = playback.playing,
        audioSessionId = playback.audioSessionId,
        audioRouteKey = playback.audioRouteKey,
        mediaKey = backgroundTrackKey,
        playerPackage = playback.playerPackage.orEmpty(),
        needsBands = homeTabVisible && playback.playing,
        captureEnabled = homeTabVisible || (artworkBackgroundActive && backgroundAudioReactive),
    )
    val scope = rememberCoroutineScope()
    var pageChange by remember { mutableStateOf<Job?>(null) }
    var lyricsHasChildPage by remember { mutableStateOf(false) }
    var aboutHasChildPage by remember { mutableStateOf(false) }
    var homeCardGestureLocked by remember { mutableStateOf(false) }
    var navigationHeight by remember { mutableStateOf(88.dp) }
    var navigationVisible by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { navigationVisible = true }
    val navigationShadow by animateFloatAsState(
        targetValue = if (navigationVisible) 1f else 0f,
        animationSpec = tween(
            durationMillis = if (navigationVisible) 380 else 240,
            easing = if (navigationVisible) FastOutSlowInEasing else FastOutLinearInEasing,
        ),
        label = "navigationShadow",
    )

    val song by HomeRepository.song.collectAsState()
    val plainLyric by HomeRepository.plainLyric.collectAsState()
    val effectiveSong = remember(song, plainLyric, playback.title, playback.artist) {
        HomeRepository.effectiveSong()
    }

    val systemDark = isSystemInDarkTheme()
    val ambientArtwork = remember(systemDark) { AmbientFlowArtwork.obtain(systemDark) }
    val dynamicBackdropActive = true
    val backdropArtwork = if (artworkBackgroundActive) cover else ambientArtwork
    val backdropTrackKey = if (artworkBackgroundActive) backgroundTrackKey else AmbientFlowArtwork.trackKey(systemDark)
    val backdropPlaying = if (artworkBackgroundActive) playback.playing else true
    var liveBackdropLuminance by remember { mutableStateOf<BackdropLuminanceSnapshot?>(null) }
    LaunchedEffect(artworkBackgroundActive, backdropTrackKey) {
        liveBackdropLuminance = null
    }
    val coverEstimate = rememberCoverBackdropLuminance(
        cover = if (artworkBackgroundActive) (displayedCover ?: cover) else ambientArtwork,
        active = dynamicBackdropActive,
        systemDark = systemDark,
    )
    val effectiveSnapshot = if (dynamicBackdropActive) (liveBackdropLuminance ?: coverEstimate) else null
    var effectiveDark by remember { mutableStateOf(systemDark) }
    var headerDark by remember { mutableStateOf(systemDark) }
    var previousZoneTrackKey by remember { mutableStateOf<String?>(null) }
    val trackReset = previousZoneTrackKey != backdropTrackKey
    if (previousZoneTrackKey != backdropTrackKey) {
        previousZoneTrackKey = backdropTrackKey
    }
    val nextEffectiveDark = AdaptiveAccentPolicy.resolveEffectiveDark(
        systemDark = systemDark,
        artworkActive = dynamicBackdropActive,
        snapshot = effectiveSnapshot,
        previousDark = if (trackReset) null else effectiveDark,
    )
    val nextHeaderDark = AdaptiveAccentPolicy.resolveZoneDark(
        systemDark = systemDark,
        artworkActive = dynamicBackdropActive,
        zoneLuminance = effectiveSnapshot?.headerLuminance,
        previousDark = if (trackReset) null else headerDark,
    )
    if (effectiveDark != nextEffectiveDark) effectiveDark = nextEffectiveDark
    if (headerDark != nextHeaderDark) headerDark = nextHeaderDark

    val adaptivePalette = rememberArtworkAccentPalette(
        cover = displayedCover ?: cover,
        active = artworkBackgroundActive,
        isDark = effectiveDark,
    )
    AppTheme(
        darkTheme = effectiveDark,
        headerDarkTheme = headerDark,
        accentPalette = adaptivePalette,
    ) {
        val surface = CouiTheme.colorScheme.background
        val cardBackdrop = rememberLayerBackdrop()
        val backdrop = rememberLayerBackdrop {
            drawRect(surface)
            drawContent()
        }
        val bgCouiBackdrop = rememberCouiBackdrop(diagnosticName = "artwork-bg")
        val appContourHighlight = rememberAppContourHighlightState()
        ProvideCouiMenuBackdrop(isolateContent = false) { windowSource ->
            val modalActive = false
            val currentRoute = routes[pager.targetPage]
            val settledRoute = routes[pager.settledPage]
            val childPageActive = (settledRoute == "lyrics" && lyricsHasChildPage) ||
                (settledRoute == "about" && aboutHasChildPage)
            val density = LocalDensity.current

            CompositionLocalProvider(LocalAppContourHighlight provides appContourHighlight) {
                Box(Modifier.fillMaxSize().then(windowSource).clipToBounds().background(surface)) {
                Box(Modifier.fillMaxSize().layerBackdrop(backdrop)) {
                    Box(Modifier.fillMaxSize().layerBackdrop(cardBackdrop)) {
                        val backgroundAudioProvider = remember(audio, artworkBackgroundActive, backgroundAudioReactive) {
                            if (artworkBackgroundActive && backgroundAudioReactive) {
                                { audio.backgroundAudio }
                            } else {
                                null
                            }
                        }
                        Box(
                            Modifier
                                .fillMaxSize()
                                .couiBackdrop(bgCouiBackdrop)
                                .background(surface),
                        ) {
                            ArtworkMusicBackground(
                                artwork = backdropArtwork,
                                playing = backdropPlaying,
                                active = audio.visible,
                                modifier = Modifier.fillMaxSize(),
                                onArtworkReady = { readyImage ->
                                    if (artworkBackgroundActive && readyImage === cover) {
                                        displayedCover = readyImage
                                    }
                                },
                                trackKey = backdropTrackKey,
                                backgroundAudioProvider = backgroundAudioProvider,
                                onBackdropLuminance = { liveBackdropLuminance = it },
                            )
                        }
                    }
                    HorizontalPager(
                        state = pager,
                        modifier = Modifier.fillMaxSize(),
                        key = { index -> routes[index] },
                        userScrollEnabled = AppNavigationPolicy.isMainPagerUserScrollEnabled(
                            modalActive = modalActive,
                            childPageActive = childPageActive,
                            cardGestureLocked = homeCardGestureLocked,
                        ),
                    ) { index ->
                        CompositionLocalProvider(
                            LocalCardBackdrop provides cardBackdrop,
                            LocalBackgroundCouiBackdrop provides bgCouiBackdrop,
                            LocalMainTabActive provides (index == pager.currentPage && !pager.isScrollInProgress),
                            LocalArtworkBackgroundActive provides dynamicBackdropActive,
                        ) {
                            when (routes[index]) {
                                "home" -> HomeScreen(
                                    bottomInnerPadding = navigationHeight,
                                    cover = displayedCover.takeIf { playback.mediaAvailable },
                                    effectiveSong = effectiveSong,
                                    plainLyric = plainLyric,
                                    audio = audio,
                                    cardBackdropLuminance = effectiveSnapshot?.cardLuminance,
                                    onPagerGestureLockChanged = { homeCardGestureLocked = it },
                                )
                                "tools" -> ToolsScreen(bottomInnerPadding = navigationHeight)
                                "lyrics" -> LyricsScreen(
                                    bottomInnerPadding = navigationHeight,
                                    onChildPageActiveChanged = { lyricsHasChildPage = it },
                                )
                                "about" -> AboutScreen(
                                    bottomInnerPadding = navigationHeight,
                                    updates = updates,
                                    onChildPageActiveChanged = { aboutHasChildPage = it },
                                )
                            }
                        }
                    }
                }
                AppNavigationEntrance(
                    visible = navigationVisible,
                    modifier = Modifier.fillMaxSize(),
                ) {
                    Box(Modifier.fillMaxSize()) {
                        AppNavigationBar(
                            currentScreen = currentRoute,
                            onScreenSelected = { route ->
                                val index = routes.indexOf(route)
                                if (index >= 0) {
                                    pageChange?.cancel()
                                    pageChange = scope.launch {
                                        pager.stopScroll(MutatePriority.PreventUserInput)
                                        pager.animateScrollToPage(index, animationSpec = tween(280))
                                    }
                                }
                            },
                            backdrop = backdrop,
                            shadowVisibilityProgress = navigationShadow,
                            modifier = Modifier
                                .align(androidx.compose.ui.Alignment.BottomCenter)
                                .onGloballyPositioned { coords ->
                                    val h = with(density) { coords.size.height.toDp() }
                                    if (h > 0.dp) navigationHeight = h
                                },
                        )
                    }
                }
            }
            }
            UpdateFeedbackEffect(updates)
        }
    }
}
