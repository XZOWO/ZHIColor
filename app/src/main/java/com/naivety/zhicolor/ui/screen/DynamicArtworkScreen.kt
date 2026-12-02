package com.naivety.zhicolor.ui.screen

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.graphics.Bitmap
import android.text.format.Formatter
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.naivety.zhicolor.R
import com.naivety.zhicolor.artwork.DynamicArtworkFacade
import com.naivety.zhicolor.artwork.DynamicArtworkFacade.AlbumBinding
import com.naivety.zhicolor.artwork.DynamicArtworkFacade.ArtworkOperationException
import com.naivety.zhicolor.artwork.DynamicArtworkFacade.CacheStats
import com.naivety.zhicolor.artwork.DynamicArtworkFacade.MarketProbeResult
import com.naivety.zhicolor.artwork.DynamicArtworkFacade.NeteaseStatus
import com.naivety.zhicolor.artwork.DynamicArtworkFacade.QrPollState
import com.naivety.zhicolor.artwork.DynamicArtworkFacade.QrSession
import com.naivety.zhicolor.artwork.DynamicArtworkFacade.RecentAlbumItem
import com.naivety.zhicolor.artwork.DynamicArtworkFacade.RecentOutcome
import com.naivety.zhicolor.artwork.DynamicArtworkFacade.SearchCandidate
import com.naivety.zhicolor.artwork.DynamicArtworkFacade.SearchSource
import com.naivety.zhicolor.artwork.NcmQrGenerator
import com.naivety.zhicolor.bridge.systemui.artwork.ArtworkAppFilterPolicy
import com.naivety.zhicolor.bridge.systemui.artwork.ArtworkDisplaySettings
import com.naivety.zhicolor.bridge.systemui.artwork.ArtworkSettingsRepository
import com.naivety.zhicolor.ui.components.ActionPreference
import com.naivety.zhicolor.ui.components.AppDialog
import com.naivety.zhicolor.ui.components.AppSwitchPreference
import com.naivety.zhicolor.ui.components.AppVerticalScrollbar
import com.naivety.zhicolor.ui.components.DialogAction
import com.naivety.zhicolor.ui.components.DialogActions
import com.naivety.zhicolor.ui.components.DialogBody
import com.naivety.zhicolor.ui.components.GlassCard
import com.naivety.zhicolor.ui.components.GlassMenuItem
import com.naivety.zhicolor.ui.components.GlassSectionTitle
import com.naivety.zhicolor.ui.components.ScopeRestartActionButton
import com.naivety.zhicolor.ui.components.background.LocalArtworkBackgroundActive
import com.naivety.zhicolor.ui.components.motion.PredictiveBackPage
import com.naivety.zhicolor.ui.theme.headerBlur
import com.naivety.zhicolor.ui.theme.headerBlurSource
import com.naivety.zhicolor.ui.theme.rememberHeaderBlurState
import com.naivety.zhicolor.ui.theme.rememberHeaderBlurStyle
import com.naivety.zhicolor.ui.theme.rememberHeaderForegroundColor
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.basic.TopAppBar
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.overScrollVertical

internal object DynamicArtworkUiLogic {
    data class InstalledAppItem(
        val packageName: String,
        val label: String,
        val excluded: Boolean,
    )

    val FRAME_RATE_OPTIONS = listOf(30, 24, 20, 15, 10)
    val CACHE_LIMIT_PRESETS_MB = listOf(512, 1000, 2000, 4000, 8000)

    fun formatFrameRate(
        fps: Int,
        unlimitedLabel: String,
        formattedLabel: (Int) -> String,
    ): String = if (fps >= ArtworkDisplaySettings.FRAME_RATE_UNLIMITED) unlimitedLabel else formattedLabel(fps)

    fun validateCacheLimitInput(raw: String): Int? {
        val parsed = raw.trim().toIntOrNull() ?: return null
        return if (DynamicArtworkFacade.isValidCacheLimitMb(parsed)) parsed else null
    }

    fun filterAndSortApps(
        apps: List<Pair<String, String>>,
        query: String,
        excludedPackages: Set<String>,
        allowedDefaultPackages: Set<String>,
    ): List<InstalledAppItem> {
        val needle = query.trim().lowercase(Locale.ROOT)
        return apps.asSequence()
            .filter { (pkg, label) ->
                needle.isEmpty()
                    || pkg.lowercase(Locale.ROOT).contains(needle)
                    || label.lowercase(Locale.ROOT).contains(needle)
            }
            .map { (pkg, label) ->
                InstalledAppItem(
                    packageName = pkg,
                    label = label.ifBlank { pkg },
                    excluded = ArtworkAppFilterPolicy.isExcluded(pkg, excludedPackages, allowedDefaultPackages),
                )
            }
            .sortedWith(
                compareByDescending<InstalledAppItem> { it.excluded }
                    .thenBy { it.label.lowercase(Locale.ROOT) }
                    .thenBy { it.packageName },
            )
            .toList()
    }

    data class RuntimeStatusSnapshot(
        val received: Boolean = false,
        val timedOut: Boolean = false,
        val revision: Long = -1L,
        val hooks: Boolean = false,
        val active: Boolean = false,
        val state: String = "",
    )

    fun statusStringRes(
        enabled: Boolean,
        cardEnabled: Boolean,
        immersiveEnabled: Boolean,
        expectedRevision: Long,
        snapshot: RuntimeStatusSnapshot,
    ): Int {
        if (!enabled) return R.string.art_status_off
        if (!cardEnabled && !immersiveEnabled) return R.string.art_state_no_surface
        if (!snapshot.received) {
            return if (snapshot.timedOut) R.string.art_state_disconnected else R.string.scr_loading
        }
        if (!snapshot.hooks) return R.string.art_state_unsupported
        if (snapshot.revision != expectedRevision) return R.string.art_state_syncing
        return statusStringRes(true, snapshot.state)
    }

    fun statusStringRes(enabled: Boolean, rawState: String?): Int {
        if (!enabled) return R.string.art_status_off
        val state = rawState.orEmpty().lowercase(Locale.ROOT)
        val reason = state.substringAfter(':', "")
        return when {
            state == "playing" -> R.string.art_state_playing
            state == "played" -> R.string.art_state_played
            state == "resolving" -> R.string.art_state_resolving
            state == "app_excluded" -> R.string.art_state_excluded
            state.startsWith("network_blocked") -> R.string.art_state_network_blocked
            state.startsWith("no_motion") || state == "unsupported:no_square_motion_asset" -> R.string.art_state_no_motion
            state == "no_match" || state.startsWith("no_match:")
                || state == "ambiguous" || state.startsWith("ambiguous:") -> R.string.art_state_unmatched
            state.startsWith("retry_later") -> {
                if (reason.startsWith("catalog_") && reason != "catalog_schema_changed") R.string.art_state_unmatched
                else R.string.art_state_retry
            }
            state == "waiting" || state.isEmpty() || state == "off" -> R.string.art_state_waiting
            else -> R.string.art_state_failed
        }
    }

    fun operationErrorRes(code: String?): Int = when (code) {
        "empty_query" -> R.string.art_err_empty_query
        "local_album_required" -> R.string.art_err_local_album
        "no_motion_cover" -> R.string.art_err_no_motion
        "netease_source_disabled" -> R.string.art_err_netease_disabled
        "netease_login_required" -> R.string.art_err_netease_login
        else -> R.string.art_err_operation
    }

    fun marketDisplayName(code: String): String {
        val clean = DynamicArtworkFacade.normalizeCountryCode(code) ?: return code.uppercase(Locale.ROOT)
        val regionName = runCatching {
            Locale.Builder().setRegion(clean.uppercase(Locale.ROOT)).build().displayCountry
        }.getOrDefault("")
        return if (regionName.isBlank()) clean.uppercase(Locale.ROOT)
        else "${clean.uppercase(Locale.ROOT)} ($regionName)"
    }
}

@Composable
internal fun DynamicArtworkScreen(
    bottomInnerPadding: Dp,
    onBack: () -> Unit,
    onChildActiveChanged: (Boolean) -> Unit = {},
) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val revision = rememberSettingsRevision()
    var subPage by rememberSaveable { mutableStateOf("main") }
    var refreshNonce by remember { mutableIntStateOf(0) }

    val titles = mapOf(
        "main" to stringResource(R.string.art_title),
        "excluded" to stringResource(R.string.art_excluded_apps),
        "ncm_login" to stringResource(R.string.art_netease_login_title),
        "bindings" to stringResource(R.string.art_bindings),
    )

    PredictiveBackPage(
        targetState = subPage,
        backTarget = "main",
        onBack = { subPage = "main" },
        label = "dynamic-artwork-subpage",
        onChildActiveChanged = onChildActiveChanged,
    ) { destination ->
        val scroll = MiuixScrollBehavior()
        val haze = rememberHeaderBlurState()
        val hazeStyle = rememberHeaderBlurStyle()
        Scaffold(
            containerColor = if (LocalArtworkBackgroundActive.current) Color.Transparent else MiuixTheme.colorScheme.background,
            topBar = {
                val headerFg = rememberHeaderForegroundColor()
                TopAppBar(
                    title = titles[destination] ?: stringResource(R.string.art_title),
                    actions = { ScopeRestartActionButton(iconTint = headerFg) },
                    scrollBehavior = scroll,
                    color = Color.Transparent,
                    titleColor = headerFg,
                    largeTitleColor = headerFg,
                    subtitleColor = headerFg.copy(alpha = 0.72f),
                    modifier = Modifier.headerBlur(haze, hazeStyle),
                    navigationIcon = {
                        IconButton(
                            onClick = {
                                if (destination == "main") onBack() else subPage = "main"
                            },
                            minHeight = 48.dp,
                            minWidth = 48.dp,
                        ) {
                            Icon(
                                Icons.Rounded.ChevronLeft,
                                contentDescription = stringResource(R.string.scr_back),
                                tint = headerFg,
                                modifier = Modifier.size(28.dp),
                            )
                        }
                    },
                )
            },
        ) { padding ->
            val topPadding = padding.calculateTopPadding() + 12.dp
            val bottomPadding = padding.calculateBottomPadding() + bottomInnerPadding + 12.dp
            val settings = remember(revision) { ArtworkSettingsRepository.load(context) }

            fun commitSettings(updated: ArtworkDisplaySettings) {
                runCatching {
                    ArtworkSettingsRepository.saveAndBroadcast(context, updated)
                }.onFailure {
                    Toast.makeText(context, resources.getString(R.string.scr_save_failed), Toast.LENGTH_SHORT).show()
                }
            }

            fun notifySourceChanged() {
                if (settings.enabled()) {
                    commitSettings(settings)
                }
            }

            when (destination) {
                "excluded" -> DynamicArtworkExcludedAppsContent(
                    settings = settings,
                    topPadding = topPadding,
                    bottomPadding = bottomPadding,
                    scroll = scroll,
                    haze = haze,
                    onSaveSettings = ::commitSettings,
                )
                "ncm_login" -> DynamicArtworkNeteaseLoginContent(
                    topPadding = topPadding,
                    bottomPadding = bottomPadding,
                    scroll = scroll,
                    haze = haze,
                    onSignedIn = {
                        refreshNonce++
                        notifySourceChanged()
                        subPage = "main"
                    },
                )
                "bindings" -> DynamicArtworkBindingsContent(
                    revision = revision,
                    refreshNonce = refreshNonce,
                    topPadding = topPadding,
                    bottomPadding = bottomPadding,
                    scroll = scroll,
                    haze = haze,
                    onChanged = {
                        refreshNonce++
                        notifySourceChanged()
                    },
                )
                else -> DynamicArtworkMainContent(
                    settings = settings,
                    revision = revision,
                    refreshNonce = refreshNonce,
                    topPadding = topPadding,
                    bottomPadding = bottomPadding,
                    scroll = scroll,
                    haze = haze,
                    onSaveSettings = ::commitSettings,
                    onSourceChanged = ::notifySourceChanged,
                    onOpenExcluded = { subPage = "excluded" },
                    onOpenNeteaseLogin = { subPage = "ncm_login" },
                    onOpenBindings = { subPage = "bindings" },
                    onCacheCleared = {
                        refreshNonce++
                        notifySourceChanged()
                    },
                )
            }
        }
    }
}

@Composable
private fun DynamicArtworkMainContent(
    settings: ArtworkDisplaySettings,
    revision: Int,
    refreshNonce: Int,
    topPadding: Dp,
    bottomPadding: Dp,
    scroll: top.yukonga.miuix.kmp.basic.ScrollBehavior,
    haze: dev.chrisbanes.haze.HazeState,
    onSaveSettings: (ArtworkDisplaySettings) -> Unit,
    onSourceChanged: () -> Unit,
    onOpenExcluded: () -> Unit,
    onOpenNeteaseLogin: () -> Unit,
    onOpenBindings: () -> Unit,
    onCacheCleared: () -> Unit,
) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val coroutine = rememberCoroutineScope()
    val lifecycleOwner = LocalLifecycleOwner.current

    var isResumed by remember { mutableStateOf(false) }
    var resumeNonce by remember { mutableIntStateOf(0) }
    var runtimeStatus by remember { mutableStateOf(DynamicArtworkUiLogic.RuntimeStatusSnapshot()) }
    var resyncedRevision by remember { mutableLongStateOf(-1L) }
    var probeGeneration by remember { mutableIntStateOf(0) }

    DisposableEffect(lifecycleOwner) {
        val lifecycle = lifecycleOwner.lifecycle
        isResumed = lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> {
                    isResumed = true
                    resumeNonce++
                }
                Lifecycle.Event.ON_PAUSE -> {
                    isResumed = false
                }
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            probeGeneration++
        }
    }

    LaunchedEffect(settings.enabled()) {
        if (DynamicArtworkFacade.isEnabled(context) != settings.enabled()) {
            DynamicArtworkFacade.setEnabled(context, settings.enabled())
        }
    }

    LaunchedEffect(
        isResumed,
        resumeNonce,
        revision,
        refreshNonce,
        settings.enabled(),
        settings.revision(),
        settings.cardEnabled(),
        settings.immersiveEnabled(),
    ) {
        if (!settings.enabled()) {
            runtimeStatus = DynamicArtworkUiLogic.RuntimeStatusSnapshot()
            return@LaunchedEffect
        }
        if (!isResumed) return@LaunchedEffect
        delay(120L)
        while (isActive) {
            val requestId = ++probeGeneration
            val replied = AtomicBoolean(false)
            val needQuickResync = AtomicBoolean(false)
            runCatching {
                ArtworkSettingsRepository.requestStatus(context) { bundle ->
                    if (requestId != probeGeneration) return@requestStatus
                    replied.set(true)
                    val replyRevision = bundle?.getLong(ArtworkDisplaySettings.STATUS_REVISION, -1L) ?: -1L
                    val replyHooks = bundle?.getBoolean(ArtworkDisplaySettings.STATUS_HOOKS, false) ?: false
                    val replyActive = bundle?.getBoolean(ArtworkDisplaySettings.STATUS_ACTIVE, false) ?: false
                    val replyState = bundle?.getString(ArtworkDisplaySettings.STATUS_STATE).orEmpty()
                    runtimeStatus = DynamicArtworkUiLogic.RuntimeStatusSnapshot(
                        received = bundle != null,
                        timedOut = bundle == null,
                        revision = replyRevision,
                        hooks = replyHooks,
                        active = replyActive,
                        state = replyState,
                    )
                    if (replyHooks && replyRevision != settings.revision() && resyncedRevision != settings.revision()) {
                        resyncedRevision = settings.revision()
                        ArtworkSettingsRepository.broadcastCurrent(context, settings)
                        needQuickResync.set(true)
                    }
                }
            }.onFailure {
                if (requestId == probeGeneration) {
                    replied.set(true)
                    runtimeStatus = runtimeStatus.copy(received = false, timedOut = true)
                }
            }
            var waitedMs = 0L
            while (!replied.get() && waitedMs < 2_500L) {
                delay(100L)
                waitedMs += 100L
            }
            if (!replied.get() && requestId == probeGeneration) {
                runtimeStatus = runtimeStatus.copy(received = false, timedOut = true)
            }
            if (needQuickResync.get()) {
                delay(250L)
                continue
            }
            delay(3_000L)
        }
    }

    val cacheStats by produceState<CacheStats?>(null, revision, refreshNonce) {
        value = withContext(Dispatchers.IO) { DynamicArtworkFacade.getCacheStats(context) }
    }
    val bindingsCount by produceState(0, revision, refreshNonce) {
        value = withContext(Dispatchers.IO) { DynamicArtworkFacade.getBindings(context).size }
    }
    val excludedCount by produceState(ArtworkAppFilterPolicy.DEFAULT_EXCLUDED_PACKAGES.size, revision, settings) {
        value = ArtworkAppFilterPolicy.effectiveExcluded(
            settings.excludedPackages(),
            settings.allowedDefaultPackages(),
        ).size
    }
    val neteaseEnabled = remember(revision, refreshNonce) { DynamicArtworkFacade.isNeteaseEnabled(context) }
    val neteaseStatus by produceState(
        NeteaseStatus(neteaseEnabled, false, DynamicArtworkFacade.isNeteaseExpired(context), "", "", 0L),
        revision,
        refreshNonce,
        neteaseEnabled,
    ) {
        value = withContext(Dispatchers.IO) { DynamicArtworkFacade.getNeteaseStatus(context, neteaseEnabled) }
    }

    var showMarketDialog by remember { mutableStateOf(false) }
    var showCustomMarketDialog by remember { mutableStateOf(false) }
    var customMarketDraft by remember { mutableStateOf("") }
    var showCacheLimitDialog by remember { mutableStateOf(false) }
    var customCacheDraft by remember { mutableStateOf("") }
    var showClearCacheDialog by remember { mutableStateOf(false) }
    var showLogoutDialog by remember { mutableStateOf(false) }

    val statusText = stringResource(
        DynamicArtworkUiLogic.statusStringRes(
            enabled = settings.enabled(),
            cardEnabled = settings.cardEnabled(),
            immersiveEnabled = settings.immersiveEnabled(),
            expectedRevision = settings.revision(),
            snapshot = runtimeStatus,
        ),
    )
    val country = remember(revision) { DynamicArtworkFacade.getCountry(context) }
    val matchLevel = remember(revision) { DynamicArtworkFacade.getMatchLevel(context) }
    val meteredAllowed = remember(revision) { DynamicArtworkFacade.isMeteredAllowed(context) }
    val cacheLimitMb = remember(revision) { DynamicArtworkFacade.getCacheLimitMb(context) }

    val listState = rememberLazyListState()
    Box(Modifier.fillMaxSize()) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize().overScrollVertical()
                .nestedScroll(scroll.nestedScrollConnection).headerBlurSource(haze),
            contentPadding = PaddingValues(top = topPadding, bottom = bottomPadding),
            overscrollEffect = null,
        ) {
        item(key = "master") {
            GlassCard(Modifier.padding(start = 12.dp, end = 12.dp, bottom = 12.dp)) {
                AppSwitchPreference(
                    title = stringResource(R.string.art_title),
                    summary = "${stringResource(R.string.art_runtime_status)}: $statusText",
                    checked = settings.enabled(),
                    onCheckedChange = { enabled ->
                        DynamicArtworkFacade.setEnabled(context, enabled)
                        onSaveSettings(settings.withEnabled(enabled))
                    },
                )
            }
        }

        item(key = "display_title") { GlassSectionTitle(stringResource(R.string.art_display_section)) }
        item(key = "display_card") {
            GlassCard(Modifier.padding(horizontal = 12.dp)) {
                AppSwitchPreference(
                    title = stringResource(R.string.art_immersive),
                    checked = settings.immersiveEnabled(),
                    onCheckedChange = { onSaveSettings(settings.withImmersive(it)) },
                )
                AppSwitchPreference(
                    title = stringResource(R.string.art_card),
                    checked = settings.cardEnabled(),
                    onCheckedChange = { onSaveSettings(settings.withCard(it)) },
                )
                AppSwitchPreference(
                    title = stringResource(R.string.art_keep_awake),
                    checked = settings.keepAwake(),
                    onCheckedChange = { onSaveSettings(settings.withKeepAwake(it)) },
                )
                val fpsLabels = DynamicArtworkUiLogic.FRAME_RATE_OPTIONS.map { fps ->
                    DynamicArtworkUiLogic.formatFrameRate(
                        fps,
                        resources.getString(R.string.art_fps_unlimited),
                    ) { resources.getString(R.string.art_fps_value, it) }
                }
                val selectedFpsIdx = DynamicArtworkUiLogic.FRAME_RATE_OPTIONS
                    .indexOf(settings.frameRateLimit()).let { if (it >= 0) it else 0 }
                ChoiceRow(
                    title = stringResource(R.string.art_frame_rate),
                    value = fpsLabels[selectedFpsIdx],
                    options = fpsLabels,
                    selected = selectedFpsIdx,
                    onSelect = { idx ->
                        onSaveSettings(settings.withFrameRateLimit(DynamicArtworkUiLogic.FRAME_RATE_OPTIONS[idx]))
                    },
                )
            }
        }

        item(key = "sources_title") { GlassSectionTitle(stringResource(R.string.art_sources_section)) }
        item(key = "sources_card") {
            GlassCard(Modifier.padding(horizontal = 12.dp)) {
                ActionPreference(
                    title = stringResource(R.string.art_market),
                    summary = DynamicArtworkUiLogic.marketDisplayName(country),
                    onClick = { showMarketDialog = true },
                )
                val levels = listOf("strict", "standard", "loose")
                val levelLabels = listOf(
                    stringResource(R.string.art_match_strict),
                    stringResource(R.string.art_match_standard),
                    stringResource(R.string.art_match_loose),
                )
                val selectedLevel = levels.indexOf(matchLevel).let { if (it >= 0) it else 1 }
                ChoiceRow(
                    title = stringResource(R.string.art_match_level),
                    value = levelLabels[selectedLevel],
                    options = levelLabels,
                    selected = selectedLevel,
                    onSelect = { idx ->
                        DynamicArtworkFacade.setMatchLevel(context, levels[idx])
                        onSourceChanged()
                    },
                )
                AppSwitchPreference(
                    title = stringResource(R.string.art_metered),
                    checked = meteredAllowed,
                    onCheckedChange = {
                        DynamicArtworkFacade.setMeteredAllowed(context, it)
                        onSourceChanged()
                    },
                )
                AppSwitchPreference(
                    title = stringResource(R.string.art_netease),
                    checked = neteaseEnabled,
                    onCheckedChange = { enabled ->
                        DynamicArtworkFacade.setNeteaseEnabled(context, enabled)
                        onSourceChanged()
                        if (enabled && DynamicArtworkFacade.getNeteaseStatus(context, false).loggedIn().not()) {
                            onOpenNeteaseLogin()
                        }
                    },
                )
                if (neteaseEnabled) {
                    val accountSummary = when {
                        neteaseStatus.loggedIn() -> {
                            val name = neteaseStatus.nickname().ifBlank { stringResource(R.string.art_netease_default_name) }
                            stringResource(R.string.art_netease_logged_in, name)
                        }
                        neteaseStatus.expired() -> stringResource(R.string.art_netease_expired)
                        else -> stringResource(R.string.art_netease_not_logged_in)
                    }
                    ActionPreference(
                        title = stringResource(R.string.art_netease_account),
                        summary = accountSummary,
                        onClick = {
                            if (neteaseStatus.loggedIn()) showLogoutDialog = true else onOpenNeteaseLogin()
                        },
                    )
                }
            }
        }

        item(key = "manage_title") { GlassSectionTitle(stringResource(R.string.art_manage_section)) }
        item(key = "manage_card") {
            GlassCard(Modifier.padding(horizontal = 12.dp)) {
                ActionPreference(
                    title = stringResource(R.string.art_excluded_apps),
                    summary = stringResource(R.string.art_excluded_count, excludedCount),
                    onClick = onOpenExcluded,
                )
                ActionPreference(
                    title = stringResource(R.string.art_bindings),
                    summary = stringResource(R.string.art_bindings_count, bindingsCount),
                    onClick = onOpenBindings,
                )
                ActionPreference(
                    title = stringResource(R.string.art_cache_limit),
                    summary = stringResource(R.string.art_cache_limit_value, cacheLimitMb),
                    onClick = {
                        customCacheDraft = cacheLimitMb.toString()
                        showCacheLimitDialog = true
                    },
                )
                val stats = cacheStats
                val cacheSummary = if (stats == null) {
                    stringResource(R.string.scr_loading)
                } else {
                    stringResource(
                        R.string.art_cache_summary,
                        Formatter.formatShortFileSize(context, stats.totalBytes()),
                        stats.count(),
                    )
                }
                ActionPreference(
                    title = stringResource(R.string.art_clear_cache),
                    summary = cacheSummary,
                    onClick = { showClearCacheDialog = true },
                )
            }
        }
        }
        AppVerticalScrollbar(
            state = listState,
            topPadding = topPadding,
            bottomPadding = bottomPadding,
            modifier = Modifier.align(Alignment.CenterEnd),
        )
    }

    if (showMarketDialog) {
        val presets = remember(country) {
            buildList {
                if (!DynamicArtworkFacade.MARKET_PRESETS.contains(country)) add(country)
                addAll(DynamicArtworkFacade.MARKET_PRESETS)
            }
        }
        val probes = remember { mutableStateMapOf<String, MarketProbeResult>() }
        LaunchedEffect(showMarketDialog) {
            for (code in presets) {
                probes[code] = withContext(Dispatchers.IO) { DynamicArtworkFacade.probeMarket(code) }
            }
        }
        AppDialog(
            show = showMarketDialog,
            title = stringResource(R.string.art_market),
            onDismissRequest = { showMarketDialog = false },
        ) {
            DialogBody(modifier = Modifier.selectableGroup(), verticalSpacing = 2.dp) {
                presets.forEach { code ->
                    val probe = probes[code]
                    val suffix = when {
                        probe == null -> ""
                        probe.reachable() -> " · " + stringResource(R.string.art_market_latency, probe.latencyMs())
                        else -> " · " + stringResource(R.string.art_market_timeout)
                    }
                    GlassMenuItem(
                        title = DynamicArtworkUiLogic.marketDisplayName(code) + suffix,
                        selected = code == country,
                        onClick = {
                            DynamicArtworkFacade.setCountry(context, code)
                            onSourceChanged()
                            showMarketDialog = false
                        },
                    )
                }
                GlassMenuItem(
                    title = stringResource(R.string.art_market_custom),
                    selected = null,
                    onClick = {
                        showMarketDialog = false
                        customMarketDraft = country
                        showCustomMarketDialog = true
                    },
                )
            }
        }
    }

    AppDialog(
        show = showCustomMarketDialog,
        title = stringResource(R.string.art_market_custom),
        onDismissRequest = { showCustomMarketDialog = false },
    ) {
        DialogBody {
            TextField(
                value = customMarketDraft,
                onValueChange = { if (it.length <= 4) customMarketDraft = it },
                label = stringResource(R.string.art_market_custom_hint),
                modifier = Modifier.fillMaxWidth(),
            )
        }
        DialogActions {
            DialogAction(text = stringResource(R.string.scr_cancel), onClick = { showCustomMarketDialog = false })
            DialogAction(
                text = stringResource(R.string.scr_confirm),
                onClick = {
                    if (DynamicArtworkFacade.setCountry(context, customMarketDraft)) {
                        onSourceChanged()
                        showCustomMarketDialog = false
                    } else {
                        Toast.makeText(context, resources.getString(R.string.art_market_invalid), Toast.LENGTH_SHORT).show()
                    }
                },
            )
        }
    }

    AppDialog(
        show = showCacheLimitDialog,
        title = stringResource(R.string.art_cache_limit),
        onDismissRequest = { showCacheLimitDialog = false },
    ) {
        DialogBody(modifier = Modifier.selectableGroup(), verticalSpacing = 4.dp) {
            DynamicArtworkUiLogic.CACHE_LIMIT_PRESETS_MB.forEach { mb ->
                GlassMenuItem(
                    title = stringResource(R.string.art_cache_limit_value, mb),
                    selected = mb == cacheLimitMb,
                    onClick = {
                        coroutine.launch(Dispatchers.IO) { DynamicArtworkFacade.setCacheLimitMb(context, mb) }
                        showCacheLimitDialog = false
                    },
                )
            }
            Spacer(Modifier.height(6.dp))
            TextField(
                value = customCacheDraft,
                onValueChange = { value -> if (value.all(Char::isDigit)) customCacheDraft = value },
                label = stringResource(R.string.art_cache_limit_hint),
                modifier = Modifier.fillMaxWidth(),
            )
        }
        DialogActions {
            DialogAction(text = stringResource(R.string.scr_cancel), onClick = { showCacheLimitDialog = false })
            DialogAction(
                text = stringResource(R.string.scr_confirm),
                onClick = {
                    val mb = DynamicArtworkUiLogic.validateCacheLimitInput(customCacheDraft)
                    if (mb == null) {
                        Toast.makeText(context, resources.getString(R.string.art_cache_limit_invalid), Toast.LENGTH_SHORT).show()
                    } else {
                        coroutine.launch(Dispatchers.IO) { DynamicArtworkFacade.setCacheLimitMb(context, mb) }
                        showCacheLimitDialog = false
                    }
                },
            )
        }
    }

    AppDialog(
        show = showClearCacheDialog,
        title = stringResource(R.string.art_clear_cache),
        onDismissRequest = { showClearCacheDialog = false },
    ) {
        Text(stringResource(R.string.art_clear_cache_confirm), color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
        DialogActions {
            DialogAction(text = stringResource(R.string.scr_cancel), onClick = { showClearCacheDialog = false })
            DialogAction(
                text = stringResource(R.string.scr_confirm),
                destructive = true,
                onClick = {
                    showClearCacheDialog = false
                    coroutine.launch {
                        withContext(Dispatchers.IO) { DynamicArtworkFacade.clearCache(context) }
                        onCacheCleared()
                        Toast.makeText(context, resources.getString(R.string.art_cache_cleared), Toast.LENGTH_SHORT).show()
                    }
                },
            )
        }
    }

    AppDialog(
        show = showLogoutDialog,
        title = stringResource(R.string.art_netease_logout),
        onDismissRequest = { showLogoutDialog = false },
    ) {
        Text(stringResource(R.string.art_netease_logout_confirm), color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
        DialogActions {
            DialogAction(text = stringResource(R.string.scr_cancel), onClick = { showLogoutDialog = false })
            DialogAction(
                text = stringResource(R.string.scr_confirm),
                destructive = true,
                onClick = {
                    showLogoutDialog = false
                    DynamicArtworkFacade.logoutNetease(context)
                    onCacheCleared()
                },
            )
        }
    }
}

@Composable
private fun DynamicArtworkExcludedAppsContent(
    settings: ArtworkDisplaySettings,
    topPadding: Dp,
    bottomPadding: Dp,
    scroll: top.yukonga.miuix.kmp.basic.ScrollBehavior,
    haze: dev.chrisbanes.haze.HazeState,
    onSaveSettings: (ArtworkDisplaySettings) -> Unit,
) {
    val context = LocalContext.current
    var search by rememberSaveable { mutableStateOf("") }

    val installedApps by produceState<List<Pair<String, String>>>(emptyList(), context) {
        value = withContext(Dispatchers.IO) { loadLaunchableAndMediaApps(context) }
    }

    val visibleApps = remember(installedApps, search, settings) {
        DynamicArtworkUiLogic.filterAndSortApps(
            apps = installedApps,
            query = search,
            excludedPackages = settings.excludedPackages(),
            allowedDefaultPackages = settings.allowedDefaultPackages(),
        )
    }

    val excludedListState = rememberLazyListState()
    Box(Modifier.fillMaxSize()) {
        LazyColumn(
            state = excludedListState,
            modifier = Modifier.fillMaxSize().overScrollVertical()
                .nestedScroll(scroll.nestedScrollConnection).headerBlurSource(haze),
            contentPadding = PaddingValues(top = topPadding, bottom = bottomPadding),
            overscrollEffect = null,
        ) {
            item(key = "controls") {
                GlassCard(Modifier.padding(start = 12.dp, end = 12.dp, bottom = 12.dp)) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextField(
                            value = search,
                            onValueChange = { search = it },
                            label = stringResource(R.string.art_search_apps),
                            modifier = Modifier.fillMaxWidth(),
                        )
                        if (settings.excludedPackages().isNotEmpty() || settings.allowedDefaultPackages().isNotEmpty()) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                                TextButton(
                                    text = stringResource(R.string.art_excluded_reset),
                                    onClick = { onSaveSettings(settings.withResetExclusions()) },
                                )
                            }
                        }
                    }
                }
            }
            item(key = "list") {
                GlassCard(Modifier.padding(horizontal = 12.dp)) {
                    visibleApps.forEach { app ->
                        androidx.compose.runtime.key(app.packageName) {
                            AppSwitchPreference(
                                title = app.label,
                                summary = app.packageName,
                                checked = app.excluded,
                                onCheckedChange = { exclude ->
                                    onSaveSettings(settings.withPackageExcluded(app.packageName, exclude))
                                },
                            )
                        }
                    }
                }
            }
        }
        AppVerticalScrollbar(
            state = excludedListState,
            topPadding = topPadding,
            bottomPadding = bottomPadding,
            modifier = Modifier.align(Alignment.CenterEnd),
        )
    }
}

private fun loadLaunchableAndMediaApps(context: Context): List<Pair<String, String>> {
    val pm = context.packageManager
    val seen = LinkedHashMap<String, String>()
    val mainIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
    for (resolved in pm.queryIntentActivities(mainIntent, 0)) {
        val info = resolved.activityInfo?.applicationInfo ?: continue
        if (info.packageName == context.packageName) continue
        val label = resolved.loadLabel(pm).toString()
        seen.putIfAbsent(info.packageName, label)
    }
    for (pkg in ArtworkAppFilterPolicy.DEFAULT_EXCLUDED_PACKAGES) {
        if (seen.containsKey(pkg) || pkg == context.packageName || pkg == "com.android.systemui") continue
        runCatching {
            val info: ApplicationInfo = pm.getApplicationInfo(pkg, 0)
            seen[pkg] = pm.getApplicationLabel(info).toString()
        }
    }
    return seen.entries.map { it.key to it.value }
}

@Composable
private fun DynamicArtworkNeteaseLoginContent(
    topPadding: Dp,
    bottomPadding: Dp,
    scroll: top.yukonga.miuix.kmp.basic.ScrollBehavior,
    haze: dev.chrisbanes.haze.HazeState,
    onSignedIn: () -> Unit,
) {
    val context = LocalContext.current
    val resources = LocalResources.current
    var attempt by remember { mutableIntStateOf(0) }
    var qrSession by remember { mutableStateOf<QrSession?>(null) }
    var qrBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var statusRes by remember { mutableIntStateOf(R.string.art_qr_loading) }
    var expired by remember { mutableStateOf(false) }

    LaunchedEffect(attempt) {
        qrSession = null
        qrBitmap = null
        expired = false
        statusRes = R.string.art_qr_loading
        val created = withContext(Dispatchers.IO) {
            runCatching {
                val qr = DynamicArtworkFacade.createNeteaseQr(context)
                val bmp = NcmQrGenerator.generateBitmap(qr.url(), 520)
                qr to bmp
            }
        }
        created.onSuccess { (session, bmp) ->
            qrSession = session
            qrBitmap = bmp
            statusRes = R.string.art_qr_waiting
        }.onFailure {
            statusRes = R.string.art_qr_error
            expired = true
        }
    }

    LaunchedEffect(qrSession) {
        val session = qrSession ?: return@LaunchedEffect
        while (true) {
            delay(2_000L)
            val result = withContext(Dispatchers.IO) {
                runCatching { DynamicArtworkFacade.pollNeteaseQr(context, session) }
            }
            val poll = result.getOrNull() ?: continue
            when (poll.state()) {
                QrPollState.WAITING -> statusRes = R.string.art_qr_waiting
                QrPollState.SCANNED -> statusRes = R.string.art_qr_scanned
                QrPollState.EXPIRED -> {
                    statusRes = R.string.art_qr_expired
                    expired = true
                    break
                }
                QrPollState.CONFIRMED -> {
                    statusRes = R.string.art_qr_confirmed
                    Toast.makeText(context, resources.getString(R.string.art_qr_confirmed), Toast.LENGTH_SHORT).show()
                    onSignedIn()
                    break
                }
            }
        }
    }

    val qrListState = rememberLazyListState()
    Box(Modifier.fillMaxSize()) {
        LazyColumn(
            state = qrListState,
            modifier = Modifier.fillMaxSize().overScrollVertical()
                .nestedScroll(scroll.nestedScrollConnection).headerBlurSource(haze),
            contentPadding = PaddingValues(top = topPadding, bottom = bottomPadding),
            overscrollEffect = null,
        ) {
            item(key = "qr_card") {
                GlassCard(Modifier.padding(horizontal = 12.dp)) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(224.dp)
                                .clip(RoundedCornerShape(16.dp))
                                .background(Color.White)
                                .padding(12.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            val bmp = qrBitmap
                            if (bmp != null) {
                                Image(
                                    bitmap = bmp.asImageBitmap(),
                                    contentDescription = stringResource(R.string.art_netease_login_title),
                                    modifier = Modifier.fillMaxSize(),
                                )
                            }
                        }
                        Text(
                            text = stringResource(statusRes),
                            fontSize = 15.sp,
                            color = MiuixTheme.colorScheme.onSurface,
                        )
                        if (expired) {
                            Button(onClick = { attempt++ }) {
                                Text(stringResource(R.string.art_qr_refresh))
                            }
                        }
                    }
                }
            }
        }
        AppVerticalScrollbar(
            state = qrListState,
            topPadding = topPadding,
            bottomPadding = bottomPadding,
            modifier = Modifier.align(Alignment.CenterEnd),
        )
    }
}

@Composable
private fun DynamicArtworkBindingsContent(
    revision: Int,
    refreshNonce: Int,
    topPadding: Dp,
    bottomPadding: Dp,
    scroll: top.yukonga.miuix.kmp.basic.ScrollBehavior,
    haze: dev.chrisbanes.haze.HazeState,
    onChanged: () -> Unit,
) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val coroutine = rememberCoroutineScope()

    var localAlbum by rememberSaveable { mutableStateOf("") }
    var localArtist by rememberSaveable { mutableStateOf("") }
    var searchTerm by rememberSaveable { mutableStateOf("") }
    var sourceTab by rememberSaveable { mutableIntStateOf(0) }
    var searching by remember { mutableStateOf(false) }
    var searchedOnce by remember { mutableStateOf(false) }
    var candidates by remember { mutableStateOf<List<SearchCandidate>>(emptyList()) }
    var importing by remember { mutableStateOf(false) }
    var importProgress by remember { mutableIntStateOf(0) }
    val cancelFlag = remember { AtomicBoolean(false) }
    var pendingDelete by remember { mutableStateOf<AlbumBinding?>(null) }

    val bindings by produceState<List<AlbumBinding>>(emptyList(), revision, refreshNonce) {
        value = withContext(Dispatchers.IO) { DynamicArtworkFacade.getBindings(context) }
    }
    val recents by produceState<List<RecentAlbumItem>>(emptyList(), revision, refreshNonce) {
        value = withContext(Dispatchers.IO) { DynamicArtworkFacade.getRecentAlbums(context) }
    }
    val neteaseEnabled = remember(revision, refreshNonce) { DynamicArtworkFacade.isNeteaseEnabled(context) }

    fun showError(error: Throwable) {
        val resId = DynamicArtworkUiLogic.operationErrorRes((error as? ArtworkOperationException)?.code)
        Toast.makeText(context, resources.getString(resId), Toast.LENGTH_SHORT).show()
    }

    fun triggerSearch() {
        val term = searchTerm.ifBlank { localAlbum }.trim()
        if (term.isEmpty()) {
            Toast.makeText(context, resources.getString(R.string.art_err_empty_query), Toast.LENGTH_SHORT).show()
            return
        }
        searching = true
        searchedOnce = true
        coroutine.launch {
            val res = withContext(Dispatchers.IO) {
                runCatching {
                    if (sourceTab == 1) {
                        DynamicArtworkFacade.searchNetease(context, term)
                    } else {
                        DynamicArtworkFacade.searchApple(context, term, DynamicArtworkFacade.getCountry(context))
                    }
                }
            }
            searching = false
            res.onSuccess { candidates = it }.onFailure { showError(it) }
        }
    }

    val pickVideoLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        cancelFlag.set(false)
        importing = true
        importProgress = 0
        coroutine.launch {
            val res = withContext(Dispatchers.IO) {
                runCatching {
                    DynamicArtworkFacade.importAndBindLocalVideo(
                        context,
                        uri,
                        localAlbum,
                        localArtist,
                        { pct -> importProgress = pct },
                        { cancelFlag.get() },
                    )
                }
            }
            importing = false
            res.onSuccess {
                Toast.makeText(context, resources.getString(R.string.art_import_done), Toast.LENGTH_SHORT).show()
                onChanged()
            }.onFailure { err ->
                if ((err as? ArtworkOperationException)?.code != "cancelled") showError(err)
            }
        }
    }

    val bindingsListState = rememberLazyListState()
    Box(Modifier.fillMaxSize()) {
        LazyColumn(
            state = bindingsListState,
            modifier = Modifier.fillMaxSize().overScrollVertical()
                .nestedScroll(scroll.nestedScrollConnection).headerBlurSource(haze),
            contentPadding = PaddingValues(top = topPadding, bottom = bottomPadding),
            overscrollEffect = null,
        ) {
        item(key = "bind_form") {
            GlassCard(Modifier.padding(horizontal = 12.dp)) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    TextField(
                        value = localAlbum,
                        onValueChange = { localAlbum = it },
                        label = stringResource(R.string.art_local_album),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    TextField(
                        value = localArtist,
                        onValueChange = { localArtist = it },
                        label = stringResource(R.string.art_local_artist),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        SourceChip(
                            label = stringResource(R.string.art_bind_source_apple),
                            selected = sourceTab == 0,
                            onClick = { sourceTab = 0; candidates = emptyList(); searchedOnce = false },
                            modifier = Modifier.weight(1f),
                        )
                        if (neteaseEnabled) {
                            SourceChip(
                                label = stringResource(R.string.art_bind_source_netease),
                                selected = sourceTab == 1,
                                onClick = { sourceTab = 1; candidates = emptyList(); searchedOnce = false },
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                    TextField(
                        value = searchTerm,
                        onValueChange = { searchTerm = it },
                        label = stringResource(R.string.art_search_term),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = ::triggerSearch,
                            enabled = !searching && !importing,
                            modifier = Modifier.weight(1f),
                        ) {
                            Text(if (searching) stringResource(R.string.scr_loading) else stringResource(R.string.art_search_action))
                        }
                        TextButton(
                            text = if (importing) {
                                stringResource(R.string.art_importing_progress, importProgress)
                            } else {
                                stringResource(R.string.art_import_local)
                            },
                            enabled = !importing,
                            onClick = {
                                if (localAlbum.trim().isEmpty()) {
                                    Toast.makeText(context, resources.getString(R.string.art_err_local_album), Toast.LENGTH_SHORT).show()
                                } else {
                                    pickVideoLauncher.launch(arrayOf("video/*"))
                                }
                            },
                        )
                    }
                    if (importing) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                            TextButton(
                                text = stringResource(R.string.art_cancel_import),
                                onClick = { cancelFlag.set(true) },
                            )
                        }
                    }
                }
            }
        }

        if (searchedOnce) {
            item(key = "results_card") {
                Spacer(Modifier.height(10.dp))
                GlassCard(Modifier.padding(horizontal = 12.dp)) {
                    if (candidates.isEmpty() && !searching) {
                        Text(
                            text = stringResource(R.string.art_no_results),
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            modifier = Modifier.padding(16.dp),
                        )
                    } else {
                        candidates.forEach { candidate ->
                            CandidateRow(candidate = candidate) {
                                if (localAlbum.trim().isEmpty()) {
                                    Toast.makeText(context, resources.getString(R.string.art_err_local_album), Toast.LENGTH_SHORT).show()
                                } else {
                                    coroutine.launch {
                                        val res = withContext(Dispatchers.IO) {
                                            runCatching {
                                                DynamicArtworkFacade.confirmAndBind(context, localAlbum, localArtist, candidate)
                                            }
                                        }
                                        res.onSuccess {
                                            Toast.makeText(context, resources.getString(R.string.art_bind_saved), Toast.LENGTH_SHORT).show()
                                            onChanged()
                                        }.onFailure { showError(it) }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        if (recents.isNotEmpty()) {
            item(key = "recent_title") { GlassSectionTitle(stringResource(R.string.art_recent_albums)) }
            item(key = "recent_card") {
                GlassCard(Modifier.padding(horizontal = 12.dp)) {
                    recents.forEach { entry ->
                        val labelRes = when (entry.outcome()) {
                            RecentOutcome.MATCHED -> R.string.art_outcome_matched
                            RecentOutcome.BOUND -> R.string.art_outcome_bound
                            RecentOutcome.NO_MOTION -> R.string.art_outcome_no_motion
                            RecentOutcome.UNMATCHED -> R.string.art_outcome_unmatched
                            RecentOutcome.EDITIONS -> R.string.art_outcome_editions
                            RecentOutcome.FAILED -> R.string.art_outcome_failed
                        }
                        ActionPreference(
                            title = entry.album(),
                            summary = listOf(entry.artist(), stringResource(labelRes))
                                .filter { it.isNotBlank() }.joinToString(" · "),
                            onClick = {
                                localAlbum = entry.album()
                                localArtist = entry.artist()
                                searchTerm = if (sourceTab == 1 && entry.title().isNotBlank()) {
                                    entry.title()
                                } else {
                                    entry.album()
                                }
                                triggerSearch()
                            },
                        )
                    }
                    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp), horizontalArrangement = Arrangement.End) {
                        TextButton(
                            text = stringResource(R.string.art_clear_recent),
                            onClick = {
                                DynamicArtworkFacade.clearRecentAlbums(context)
                                onChanged()
                            },
                        )
                    }
                }
            }
        }

        item(key = "saved_title") { GlassSectionTitle(stringResource(R.string.art_saved_bindings)) }
        item(key = "saved_card") {
            GlassCard(Modifier.padding(horizontal = 12.dp)) {
                if (bindings.isEmpty()) {
                    Text(
                        text = stringResource(R.string.art_no_bindings),
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        modifier = Modifier.padding(16.dp),
                    )
                } else {
                    bindings.forEach { binding ->
                        SavedBindingRow(binding = binding, onClick = { pendingDelete = binding })
                    }
                }
            }
        }
    }
        AppVerticalScrollbar(
            state = bindingsListState,
            topPadding = topPadding,
            bottomPadding = bottomPadding,
            modifier = Modifier.align(Alignment.CenterEnd),
        )
    }

    val deleteTarget = pendingDelete
    AppDialog(
        show = deleteTarget != null,
        title = stringResource(R.string.scr_delete),
        onDismissRequest = { pendingDelete = null },
    ) {
        if (deleteTarget != null) {
            Text(
                text = stringResource(R.string.art_bind_delete_confirm, deleteTarget.localAlbum()),
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            )
        }
        DialogActions {
            DialogAction(text = stringResource(R.string.scr_cancel), onClick = { pendingDelete = null })
            DialogAction(
                text = stringResource(R.string.scr_confirm),
                destructive = true,
                onClick = {
                    val target = deleteTarget
                    pendingDelete = null
                    if (target != null) {
                        coroutine.launch {
                            withContext(Dispatchers.IO) { DynamicArtworkFacade.removeBinding(context, target) }
                            onChanged()
                        }
                    }
                },
            )
        }
    }
}

@Composable
private fun SourceChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val primary = MiuixTheme.colorScheme.primary
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(if (selected) primary.copy(alpha = 0.16f) else MiuixTheme.colorScheme.surface.copy(alpha = 0.55f))
            .clickable(onClick = onClick)
            .padding(vertical = 10.dp, horizontal = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            fontSize = 14.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = if (selected) primary else MiuixTheme.colorScheme.onSurface,
        )
    }
}

@Composable
private fun CandidateRow(candidate: SearchCandidate, onClick: () -> Unit) {
    val context = LocalContext.current
    val thumb by produceState<Bitmap?>(null, candidate.artworkUrl()) {
        value = if (candidate.artworkUrl().isBlank()) null else withContext(Dispatchers.IO) {
            DynamicArtworkFacade.loadUrlThumbnail(context, candidate.artworkUrl(), 120)
        }
    }
    Row(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CoverThumbnail(thumb)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = candidate.title(),
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                color = MiuixTheme.colorScheme.onSurface,
            )
            val sub = listOf(candidate.artist(), candidate.detail())
                .filter { it.isNotBlank() }.joinToString(" · ")
            if (sub.isNotBlank()) {
                Text(
                    text = sub,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )
            }
        }
    }
}

@Composable
private fun SavedBindingRow(binding: AlbumBinding, onClick: () -> Unit) {
    val context = LocalContext.current
    val thumb by produceState<Bitmap?>(null, binding) {
        value = withContext(Dispatchers.IO) {
            DynamicArtworkFacade.loadBindingThumbnail(context, binding, 120)
        }
    }
    val sourceLabel = when {
        binding.local() -> stringResource(R.string.art_bind_source_local)
        binding.netease() -> stringResource(R.string.art_bind_source_netease)
        else -> stringResource(R.string.art_bind_source_apple)
    }
    Row(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CoverThumbnail(thumb)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = binding.localAlbum(),
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                color = MiuixTheme.colorScheme.onSurface,
            )
            val subtitle = listOf(binding.title(), sourceLabel)
                .filter { it.isNotBlank() }.joinToString(" · ")
            Text(
                text = subtitle,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            )
        }
    }
}

@Composable
private fun CoverThumbnail(bitmap: Bitmap?) {
    Box(
        modifier = Modifier
            .size(48.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(MiuixTheme.colorScheme.surface.copy(alpha = 0.55f)),
    ) {
        if (bitmap != null) {
            Image(
                bitmap = bitmap.asImageBitmap(),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}
