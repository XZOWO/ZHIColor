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
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.itos.coui.button.Button
import com.itos.coui.button.CouiButtonStyle
import com.itos.coui.effect.couiButtonFeedback
import com.itos.coui.icons.CouiIcons
import com.itos.coui.layout.Item
import com.itos.coui.radiobutton.RadioButton
import com.itos.coui.text.CouiTextKind
import com.itos.coui.text.Text as CouiText
import com.itos.coui.textfield.UnderlinedTextField
import com.itos.coui.theme.CouiTheme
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
import com.naivety.zhicolor.artwork.NcmQrGenerator
import com.naivety.zhicolor.bridge.systemui.artwork.ArtworkAppFilterPolicy
import com.naivety.zhicolor.bridge.systemui.artwork.ArtworkDisplaySettings
import com.naivety.zhicolor.bridge.systemui.artwork.ArtworkSettingsRepository
import com.naivety.zhicolor.ui.components.ScopeRestartActionButton
import com.naivety.zhicolor.ui.components.coui.GlassGroup
import com.naivety.zhicolor.ui.components.coui.GroupItemPosition
import com.naivety.zhicolor.ui.components.coui.ZhiBottomSheet
import com.naivety.zhicolor.ui.components.coui.ZhiCouiPage
import com.naivety.zhicolor.ui.components.coui.ZhiDialog
import com.naivety.zhicolor.ui.components.coui.ZhiDivider
import com.naivety.zhicolor.ui.components.coui.ZhiIcon
import com.naivety.zhicolor.ui.components.coui.ZhiInputDialog
import com.naivety.zhicolor.ui.components.coui.ZhiNavItem
import com.naivety.zhicolor.ui.components.coui.ZhiSegmentedControl
import com.naivety.zhicolor.ui.components.coui.ZhiSwitchItem
import com.naivety.zhicolor.ui.components.coui.groupItemMinHeight
import com.naivety.zhicolor.ui.components.coui.groupItemVerticalPadding
import com.naivety.zhicolor.ui.components.coui.resolveGroupPosition
import com.naivety.zhicolor.ui.components.motion.PredictiveBackPage
import com.naivety.zhicolor.ui.theme.rememberHeaderForegroundColor
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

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
                needle.isEmpty() ||
                    pkg.lowercase(Locale.ROOT).contains(needle) ||
                    label.lowercase(Locale.ROOT).contains(needle)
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
            state == "no_match" || state.startsWith("no_match:") ||
                state == "ambiguous" || state.startsWith("ambiguous:") -> R.string.art_state_unmatched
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

        val pageTitle = titles[destination] ?: stringResource(R.string.art_title)
        val handleBack: () -> Unit = {
            if (destination == "main") onBack() else subPage = "main"
        }

        when (destination) {
            "excluded" -> DynamicArtworkExcludedAppsContent(
                title = pageTitle,
                bottomInnerPadding = bottomInnerPadding,
                settings = settings,
                onBack = handleBack,
                onSaveSettings = ::commitSettings,
            )
            "ncm_login" -> DynamicArtworkNeteaseLoginContent(
                title = pageTitle,
                bottomInnerPadding = bottomInnerPadding,
                onBack = handleBack,
                onSignedIn = {
                    refreshNonce++
                    notifySourceChanged()
                    subPage = "main"
                },
            )
            "bindings" -> DynamicArtworkBindingsContent(
                title = pageTitle,
                bottomInnerPadding = bottomInnerPadding,
                revision = revision,
                refreshNonce = refreshNonce,
                onBack = handleBack,
                onChanged = {
                    refreshNonce++
                    notifySourceChanged()
                },
            )
            else -> DynamicArtworkMainContent(
                title = pageTitle,
                bottomInnerPadding = bottomInnerPadding,
                settings = settings,
                revision = revision,
                refreshNonce = refreshNonce,
                onBack = handleBack,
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

@Composable
private fun DynamicArtworkMainContent(
    title: String,
    bottomInnerPadding: Dp,
    settings: ArtworkDisplaySettings,
    revision: Int,
    refreshNonce: Int,
    onBack: () -> Unit,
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
    val dark = CouiTheme.isDark
    val scheme = CouiTheme.colorSchemeFor(dark)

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

    var showMarketSheet by remember { mutableStateOf(false) }
    var showCustomMarketDialog by remember { mutableStateOf(false) }
    val customMarketState = rememberTextFieldState()
    var showCacheLimitSheet by remember { mutableStateOf(false) }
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
    val headerFg = rememberHeaderForegroundColor()

    ZhiCouiPage(
        title = title,
        largeTitle = true,
        onBack = onBack,
        backContentDescription = stringResource(R.string.scr_back),
        actions = { ScopeRestartActionButton(iconTint = headerFg) },
        listState = listState,
        bottomInnerPadding = bottomInnerPadding,
    ) {
        item(key = "master") {
            GlassGroup {
                ZhiSwitchItem(
                    title = stringResource(R.string.art_title),
                    summary = "${stringResource(R.string.art_runtime_status)}: $statusText",
                    checked = settings.enabled(),
                    position = GroupItemPosition.Single,
                    onCheckedChange = { enabled ->
                        DynamicArtworkFacade.setEnabled(context, enabled)
                        onSaveSettings(settings.withEnabled(enabled))
                    },
                )
            }
        }

        item(key = "display_card") {
            GlassGroup(title = stringResource(R.string.art_display_section)) {
                ZhiSwitchItem(
                    title = stringResource(R.string.art_immersive),
                    checked = settings.immersiveEnabled(),
                    position = GroupItemPosition.First,
                    onCheckedChange = { onSaveSettings(settings.withImmersive(it)) },
                )
                ZhiDivider()
                ZhiSwitchItem(
                    title = stringResource(R.string.art_card),
                    checked = settings.cardEnabled(),
                    position = GroupItemPosition.Middle,
                    onCheckedChange = { onSaveSettings(settings.withCard(it)) },
                )
                ZhiDivider()
                ZhiSwitchItem(
                    title = stringResource(R.string.art_keep_awake),
                    checked = settings.keepAwake(),
                    position = GroupItemPosition.Middle,
                    onCheckedChange = { onSaveSettings(settings.withKeepAwake(it)) },
                )
                ZhiDivider()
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
                    position = GroupItemPosition.Last,
                    onSelect = { idx ->
                        onSaveSettings(settings.withFrameRateLimit(DynamicArtworkUiLogic.FRAME_RATE_OPTIONS[idx]))
                    },
                )
            }
        }

        item(key = "sources_card") {
            GlassGroup(title = stringResource(R.string.art_sources_section)) {
                ZhiNavItem(
                    title = stringResource(R.string.art_market),
                    value = DynamicArtworkUiLogic.marketDisplayName(country),
                    position = GroupItemPosition.First,
                    onClick = { showMarketSheet = true },
                )
                ZhiDivider()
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
                    position = GroupItemPosition.Middle,
                    onSelect = { idx ->
                        DynamicArtworkFacade.setMatchLevel(context, levels[idx])
                        onSourceChanged()
                    },
                )
                ZhiDivider()
                ZhiSwitchItem(
                    title = stringResource(R.string.art_metered),
                    checked = meteredAllowed,
                    position = GroupItemPosition.Middle,
                    onCheckedChange = {
                        DynamicArtworkFacade.setMeteredAllowed(context, it)
                        onSourceChanged()
                    },
                )
                ZhiDivider()
                ZhiSwitchItem(
                    title = stringResource(R.string.art_netease),
                    checked = neteaseEnabled,
                    position = if (neteaseEnabled) GroupItemPosition.Middle else GroupItemPosition.Last,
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
                    ZhiDivider()
                    ZhiNavItem(
                        title = stringResource(R.string.art_netease_account),
                        summary = accountSummary,
                        position = GroupItemPosition.Last,
                        onClick = {
                            if (neteaseStatus.loggedIn()) showLogoutDialog = true else onOpenNeteaseLogin()
                        },
                    )
                }
            }
        }

        item(key = "manage_card") {
            GlassGroup(title = stringResource(R.string.art_manage_section)) {
                ZhiNavItem(
                    title = stringResource(R.string.art_excluded_apps),
                    value = stringResource(R.string.art_excluded_count, excludedCount),
                    position = GroupItemPosition.First,
                    onClick = onOpenExcluded,
                )
                ZhiDivider()
                ZhiNavItem(
                    title = stringResource(R.string.art_bindings),
                    value = stringResource(R.string.art_bindings_count, bindingsCount),
                    position = GroupItemPosition.Middle,
                    onClick = onOpenBindings,
                )
                ZhiDivider()
                ZhiNavItem(
                    title = stringResource(R.string.art_cache_limit),
                    value = stringResource(R.string.art_cache_limit_value, cacheLimitMb),
                    position = GroupItemPosition.Middle,
                    onClick = {
                        customCacheDraft = cacheLimitMb.toString()
                        showCacheLimitSheet = true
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
                ZhiDivider()
                ZhiNavItem(
                    title = stringResource(R.string.art_clear_cache),
                    summary = cacheSummary,
                    position = GroupItemPosition.Last,
                    onClick = { showClearCacheDialog = true },
                )
            }
        }
    }

    val presets = remember(country) {
        buildList {
            if (!DynamicArtworkFacade.MARKET_PRESETS.contains(country)) add(country)
            addAll(DynamicArtworkFacade.MARKET_PRESETS)
        }
    }
    val probes = remember { mutableStateMapOf<String, MarketProbeResult>() }
    LaunchedEffect(showMarketSheet) {
        if (!showMarketSheet) return@LaunchedEffect
        for (code in presets) {
            probes[code] = withContext(Dispatchers.IO) { DynamicArtworkFacade.probeMarket(code) }
        }
    }

    ZhiBottomSheet(
        visible = showMarketSheet,
        onDismissRequest = { showMarketSheet = false },
        title = stringResource(R.string.art_market),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(bottom = 20.dp),
        ) {
            GlassGroup(
                modifier = Modifier.selectableGroup(),
                insideSheet = true,
            ) {
                val totalRows = presets.size + 1
                presets.forEachIndexed { idx, code ->
                    if (idx > 0) ZhiDivider()
                    val pos = resolveGroupPosition(idx, totalRows)
                    val selected = code == country
                    val probe = probes[code]
                    val suffix = when {
                        probe == null -> ""
                        probe.reachable() -> " · " + stringResource(R.string.art_market_latency, probe.latencyMs())
                        else -> " · " + stringResource(R.string.art_market_timeout)
                    }
                    val source = remember(code) { MutableInteractionSource() }
                    Item(
                        modifier = Modifier
                            .defaultMinSize(minHeight = groupItemMinHeight(pos))
                            .couiButtonFeedback(dark = dark, interactionSource = source, list = true)
                            .selectable(
                                selected = selected,
                                interactionSource = source,
                                indication = null,
                                role = Role.RadioButton,
                                onClick = {
                                    DynamicArtworkFacade.setCountry(context, code)
                                    onSourceChanged()
                                    showMarketSheet = false
                                },
                            ),
                        trailing = {
                            Spacer(Modifier.width(12.dp))
                            RadioButton(selected = selected)
                        },
                        dark = dark,
                        contentPadding = groupItemVerticalPadding(pos),
                    ) {
                        CouiText(
                            text = DynamicArtworkUiLogic.marketDisplayName(code) + suffix,
                            kind = CouiTextKind.ItemTitle,
                            color = scheme.onSurface,
                        )
                    }
                }
                ZhiDivider()
                ZhiNavItem(
                    title = stringResource(R.string.art_market_custom),
                    position = GroupItemPosition.Last,
                    onClick = {
                        showMarketSheet = false
                        customMarketState.setTextAndPlaceCursorAtEnd(country)
                        showCustomMarketDialog = true
                    },
                )
            }
        }
    }

    ZhiInputDialog(
        visible = showCustomMarketDialog,
        state = customMarketState,
        onDismissRequest = { showCustomMarketDialog = false },
        title = stringResource(R.string.art_market_custom),
        placeholder = stringResource(R.string.art_market_custom_hint),
        confirmText = stringResource(R.string.scr_confirm),
        dismissText = stringResource(R.string.scr_cancel),
        onConfirm = {
            val draft = customMarketState.text.toString()
            if (DynamicArtworkFacade.setCountry(context, draft)) {
                onSourceChanged()
                showCustomMarketDialog = false
            } else {
                Toast.makeText(context, resources.getString(R.string.art_market_invalid), Toast.LENGTH_SHORT).show()
            }
        },
        inputTransformation = InputTransformation {
            if (asCharSequence().length > 4) revertAllChanges()
        },
    )

    ZhiBottomSheet(
        visible = showCacheLimitSheet,
        onDismissRequest = { showCacheLimitSheet = false },
        title = stringResource(R.string.art_cache_limit),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            GlassGroup(
                modifier = Modifier.selectableGroup(),
                insideSheet = true,
            ) {
                DynamicArtworkUiLogic.CACHE_LIMIT_PRESETS_MB.forEachIndexed { idx, mb ->
                    if (idx > 0) ZhiDivider()
                    val pos = resolveGroupPosition(idx, DynamicArtworkUiLogic.CACHE_LIMIT_PRESETS_MB.size)
                    val selected = mb == cacheLimitMb
                    val source = remember(mb) { MutableInteractionSource() }
                    Item(
                        modifier = Modifier
                            .defaultMinSize(minHeight = groupItemMinHeight(pos))
                            .couiButtonFeedback(dark = dark, interactionSource = source, list = true)
                            .selectable(
                                selected = selected,
                                interactionSource = source,
                                indication = null,
                                role = Role.RadioButton,
                                onClick = {
                                    coroutine.launch(Dispatchers.IO) { DynamicArtworkFacade.setCacheLimitMb(context, mb) }
                                    showCacheLimitSheet = false
                                },
                            ),
                        trailing = {
                            Spacer(Modifier.width(12.dp))
                            RadioButton(selected = selected)
                        },
                        dark = dark,
                        contentPadding = groupItemVerticalPadding(pos),
                    ) {
                        CouiText(
                            text = stringResource(R.string.art_cache_limit_value, mb),
                            kind = CouiTextKind.ItemTitle,
                            color = scheme.onSurface,
                        )
                    }
                }
            }
            UnderlinedTextField(
                value = customCacheDraft,
                onValueChange = { value -> if (value.all(Char::isDigit)) customCacheDraft = value },
                title = stringResource(R.string.art_cache_limit_hint),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                dark = dark,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            )
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Button(
                    modifier = Modifier.weight(1f),
                    text = stringResource(R.string.scr_cancel),
                    onClick = { showCacheLimitSheet = false },
                    style = CouiButtonStyle.Secondary,
                    dark = dark,
                )
                Button(
                    modifier = Modifier.weight(1f),
                    text = stringResource(R.string.scr_confirm),
                    onClick = {
                        val mb = DynamicArtworkUiLogic.validateCacheLimitInput(customCacheDraft)
                        if (mb == null) {
                            Toast.makeText(
                                context,
                                resources.getString(R.string.art_cache_limit_invalid),
                                Toast.LENGTH_SHORT,
                            ).show()
                        } else {
                            coroutine.launch(Dispatchers.IO) { DynamicArtworkFacade.setCacheLimitMb(context, mb) }
                            showCacheLimitSheet = false
                        }
                    },
                    style = CouiButtonStyle.Primary,
                    dark = dark,
                )
            }
        }
    }

    ZhiDialog(
        visible = showClearCacheDialog,
        onDismissRequest = { showClearCacheDialog = false },
        title = stringResource(R.string.art_clear_cache),
        message = stringResource(R.string.art_clear_cache_confirm),
        confirmText = stringResource(R.string.scr_confirm),
        destructiveConfirm = true,
        dismissText = stringResource(R.string.scr_cancel),
        onConfirm = {
            showClearCacheDialog = false
            coroutine.launch {
                withContext(Dispatchers.IO) { DynamicArtworkFacade.clearCache(context) }
                onCacheCleared()
                Toast.makeText(context, resources.getString(R.string.art_cache_cleared), Toast.LENGTH_SHORT).show()
            }
        },
    )

    ZhiDialog(
        visible = showLogoutDialog,
        onDismissRequest = { showLogoutDialog = false },
        title = stringResource(R.string.art_netease_logout),
        message = stringResource(R.string.art_netease_logout_confirm),
        confirmText = stringResource(R.string.scr_confirm),
        destructiveConfirm = true,
        dismissText = stringResource(R.string.scr_cancel),
        onConfirm = {
            showLogoutDialog = false
            DynamicArtworkFacade.logoutNetease(context)
            onCacheCleared()
        },
    )
}

@Composable
private fun DynamicArtworkExcludedAppsContent(
    title: String,
    bottomInnerPadding: Dp,
    settings: ArtworkDisplaySettings,
    onBack: () -> Unit,
    onSaveSettings: (ArtworkDisplaySettings) -> Unit,
) {
    val context = LocalContext.current
    val dark = CouiTheme.isDark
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
    val headerFg = rememberHeaderForegroundColor()

    ZhiCouiPage(
        title = title,
        largeTitle = true,
        onBack = onBack,
        backContentDescription = stringResource(R.string.scr_back),
        actions = { ScopeRestartActionButton(iconTint = headerFg) },
        listState = excludedListState,
        bottomInnerPadding = bottomInnerPadding,
        imeAware = true,
    ) {
        item(key = "controls") {
            GlassGroup {
                Column(Modifier.padding(bottom = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    UnderlinedTextField(
                        value = search,
                        onValueChange = { search = it },
                        title = stringResource(R.string.art_search_apps),
                        dark = dark,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    if (settings.excludedPackages().isNotEmpty() || settings.allowedDefaultPackages().isNotEmpty()) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                            horizontalArrangement = Arrangement.End,
                        ) {
                            Button(
                                text = stringResource(R.string.art_excluded_reset),
                                onClick = { onSaveSettings(settings.withResetExclusions()) },
                                style = CouiButtonStyle.Secondary,
                                dark = dark,
                            )
                        }
                    }
                }
            }
        }
        if (visibleApps.isNotEmpty()) {
            item(key = "list") {
                GlassGroup {
                    visibleApps.forEachIndexed { idx, app ->
                        if (idx > 0) ZhiDivider()
                        val pos = resolveGroupPosition(idx, visibleApps.size)
                        androidx.compose.runtime.key(app.packageName) {
                            ZhiSwitchItem(
                                title = app.label,
                                summary = app.packageName,
                                checked = app.excluded,
                                position = pos,
                                onCheckedChange = { exclude ->
                                    onSaveSettings(settings.withPackageExcluded(app.packageName, exclude))
                                },
                            )
                        }
                    }
                }
            }
        }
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
    title: String,
    bottomInnerPadding: Dp,
    onBack: () -> Unit,
    onSignedIn: () -> Unit,
) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val dark = CouiTheme.isDark
    val scheme = CouiTheme.colorSchemeFor(dark)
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
    val headerFg = rememberHeaderForegroundColor()

    ZhiCouiPage(
        title = title,
        largeTitle = true,
        onBack = onBack,
        backContentDescription = stringResource(R.string.scr_back),
        actions = { ScopeRestartActionButton(iconTint = headerFg) },
        listState = qrListState,
        bottomInnerPadding = bottomInnerPadding,
    ) {
        item(key = "qr_card") {
            GlassGroup {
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
                    BasicText(
                        text = stringResource(statusRes),
                        style = TextStyle(
                            fontSize = 15.sp,
                            color = scheme.onSurface,
                        ),
                    )
                    if (expired) {
                        Button(
                            text = stringResource(R.string.art_qr_refresh),
                            onClick = { attempt++ },
                            style = CouiButtonStyle.Primary,
                            dark = dark,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DynamicArtworkBindingsContent(
    title: String,
    bottomInnerPadding: Dp,
    revision: Int,
    refreshNonce: Int,
    onBack: () -> Unit,
    onChanged: () -> Unit,
) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val coroutine = rememberCoroutineScope()
    val dark = CouiTheme.isDark
    val scheme = CouiTheme.colorSchemeFor(dark)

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
    var showDeleteDialog by remember { mutableStateOf(false) }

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
    val headerFg = rememberHeaderForegroundColor()

    ZhiCouiPage(
        title = title,
        largeTitle = true,
        onBack = onBack,
        backContentDescription = stringResource(R.string.scr_back),
        actions = { ScopeRestartActionButton(iconTint = headerFg) },
        listState = bindingsListState,
        bottomInnerPadding = bottomInnerPadding,
        imeAware = true,
    ) {
        item(key = "bind_form") {
            GlassGroup {
                Column(Modifier.padding(bottom = 14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    UnderlinedTextField(
                        value = localAlbum,
                        onValueChange = { localAlbum = it },
                        title = stringResource(R.string.art_local_album),
                        dark = dark,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    UnderlinedTextField(
                        value = localArtist,
                        onValueChange = { localArtist = it },
                        title = stringResource(R.string.art_local_artist),
                        dark = dark,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    if (neteaseEnabled) {
                        ZhiSegmentedControl(
                            labels = listOf(
                                stringResource(R.string.art_bind_source_apple),
                                stringResource(R.string.art_bind_source_netease),
                            ),
                            selectedIndex = sourceTab.coerceIn(0, 1),
                            onSelected = { idx ->
                                sourceTab = idx
                                candidates = emptyList()
                                searchedOnce = false
                            },
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                        )
                    } else if (sourceTab != 0) {
                        sourceTab = 0
                    }
                    UnderlinedTextField(
                        value = searchTerm,
                        onValueChange = { searchTerm = it },
                        title = stringResource(R.string.art_search_term),
                        dark = dark,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Button(
                            text = if (searching) stringResource(R.string.scr_loading) else stringResource(R.string.art_search_action),
                            onClick = ::triggerSearch,
                            enabled = !searching && !importing,
                            style = CouiButtonStyle.Primary,
                            dark = dark,
                            modifier = Modifier.weight(1f),
                        )
                        Button(
                            text = if (importing) {
                                stringResource(R.string.art_importing_progress, importProgress)
                            } else {
                                stringResource(R.string.art_import_local)
                            },
                            onClick = {
                                if (localAlbum.trim().isEmpty()) {
                                    Toast.makeText(
                                        context,
                                        resources.getString(R.string.art_err_local_album),
                                        Toast.LENGTH_SHORT,
                                    ).show()
                                } else {
                                    pickVideoLauncher.launch(arrayOf("video/*"))
                                }
                            },
                            enabled = !importing,
                            style = CouiButtonStyle.Secondary,
                            dark = dark,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    if (importing) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                            horizontalArrangement = Arrangement.End,
                        ) {
                            Button(
                                text = stringResource(R.string.art_cancel_import),
                                onClick = { cancelFlag.set(true) },
                                style = CouiButtonStyle.Secondary,
                                dark = dark,
                            )
                        }
                    }
                }
            }
        }

        if (searchedOnce) {
            item(key = "results_card") {
                GlassGroup {
                    if (candidates.isEmpty() && !searching) {
                        BasicText(
                            text = stringResource(R.string.art_no_results),
                            style = TextStyle(fontSize = 14.sp, color = scheme.onSurfaceVariant),
                            modifier = Modifier.padding(16.dp),
                        )
                    } else {
                        candidates.forEachIndexed { idx, candidate ->
                            if (idx > 0) ZhiDivider(startIndent = 76.dp)
                            val pos = resolveGroupPosition(idx, candidates.size)
                            CandidateRow(candidate = candidate, position = pos) {
                                if (localAlbum.trim().isEmpty()) {
                                    Toast.makeText(
                                        context,
                                        resources.getString(R.string.art_err_local_album),
                                        Toast.LENGTH_SHORT,
                                    ).show()
                                } else {
                                    coroutine.launch {
                                        val res = withContext(Dispatchers.IO) {
                                            runCatching {
                                                DynamicArtworkFacade.confirmAndBind(context, localAlbum, localArtist, candidate)
                                            }
                                        }
                                        res.onSuccess {
                                            Toast.makeText(
                                                context,
                                                resources.getString(R.string.art_bind_saved),
                                                Toast.LENGTH_SHORT,
                                            ).show()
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
            item(key = "recent_card") {
                GlassGroup(title = stringResource(R.string.art_recent_albums)) {
                    recents.forEachIndexed { idx, entry ->
                        if (idx > 0) ZhiDivider()
                        val pos = resolveGroupPosition(idx, recents.size + 1)
                        val labelRes = when (entry.outcome()) {
                            RecentOutcome.MATCHED -> R.string.art_outcome_matched
                            RecentOutcome.BOUND -> R.string.art_outcome_bound
                            RecentOutcome.NO_MOTION -> R.string.art_outcome_no_motion
                            RecentOutcome.UNMATCHED -> R.string.art_outcome_unmatched
                            RecentOutcome.EDITIONS -> R.string.art_outcome_editions
                            RecentOutcome.FAILED -> R.string.art_outcome_failed
                        }
                        ZhiNavItem(
                            title = entry.album(),
                            summary = listOf(entry.artist(), stringResource(labelRes))
                                .filter { it.isNotBlank() }.joinToString(" · "),
                            position = pos,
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
                    ZhiDivider()
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.End,
                    ) {
                        Button(
                            text = stringResource(R.string.art_clear_recent),
                            onClick = {
                                DynamicArtworkFacade.clearRecentAlbums(context)
                                onChanged()
                            },
                            style = CouiButtonStyle.Secondary,
                            dark = dark,
                        )
                    }
                }
            }
        }

        item(key = "saved_card") {
            GlassGroup(title = stringResource(R.string.art_saved_bindings)) {
                if (bindings.isEmpty()) {
                    BasicText(
                        text = stringResource(R.string.art_no_bindings),
                        style = TextStyle(fontSize = 14.sp, color = scheme.onSurfaceVariant),
                        modifier = Modifier.padding(16.dp),
                    )
                } else {
                    bindings.forEachIndexed { idx, binding ->
                        if (idx > 0) ZhiDivider(startIndent = 76.dp)
                        SavedBindingRow(
                            binding = binding,
                            position = resolveGroupPosition(idx, bindings.size),
                            onClick = {
                                pendingDelete = binding
                                showDeleteDialog = true
                            },
                        )
                    }
                }
            }
        }
    }

    val deleteTarget = pendingDelete
    ZhiDialog(
        visible = showDeleteDialog && deleteTarget != null,
        onDismissRequest = {
            showDeleteDialog = false
            pendingDelete = null
        },
        title = stringResource(R.string.scr_delete),
        message = deleteTarget?.let { stringResource(R.string.art_bind_delete_confirm, it.localAlbum()) },
        confirmText = stringResource(R.string.scr_confirm),
        destructiveConfirm = true,
        dismissText = stringResource(R.string.scr_cancel),
        onConfirm = {
            val target = deleteTarget
            showDeleteDialog = false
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

@Composable
private fun CandidateRow(
    candidate: SearchCandidate,
    position: GroupItemPosition,
    onClick: () -> Unit,
) {
    val context = LocalContext.current
    val dark = CouiTheme.isDark
    val scheme = CouiTheme.colorSchemeFor(dark)
    val source = remember { MutableInteractionSource() }
    val thumb by produceState<Bitmap?>(null, candidate.artworkUrl()) {
        value = if (candidate.artworkUrl().isBlank()) null else withContext(Dispatchers.IO) {
            DynamicArtworkFacade.loadUrlThumbnail(context, candidate.artworkUrl(), 120)
        }
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = groupItemMinHeight(position))
            .couiButtonFeedback(dark = dark, interactionSource = source, list = true)
            .clickable(interactionSource = source, indication = null, role = Role.Button, onClick = onClick)
            .padding(groupItemVerticalPadding(position)),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CoverThumbnail(thumb)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            BasicText(
                text = candidate.title(),
                style = TextStyle(
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Medium,
                    color = scheme.onSurface,
                ),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val sub = listOf(candidate.artist(), candidate.detail())
                .filter { it.isNotBlank() }.joinToString(" · ")
            if (sub.isNotBlank()) {
                BasicText(
                    text = sub,
                    style = TextStyle(
                        fontSize = 12.sp,
                        color = scheme.onSurfaceVariant,
                    ),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun SavedBindingRow(
    binding: AlbumBinding,
    position: GroupItemPosition,
    onClick: () -> Unit,
) {
    val context = LocalContext.current
    val dark = CouiTheme.isDark
    val scheme = CouiTheme.colorSchemeFor(dark)
    val source = remember { MutableInteractionSource() }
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
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = groupItemMinHeight(position))
            .couiButtonFeedback(dark = dark, interactionSource = source, list = true)
            .clickable(interactionSource = source, indication = null, role = Role.Button, onClick = onClick)
            .padding(groupItemVerticalPadding(position)),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CoverThumbnail(thumb)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            BasicText(
                text = binding.localAlbum(),
                style = TextStyle(
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Medium,
                    color = scheme.onSurface,
                ),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val subtitle = listOf(binding.title(), sourceLabel)
                .filter { it.isNotBlank() }.joinToString(" · ")
            BasicText(
                text = subtitle,
                style = TextStyle(
                    fontSize = 12.sp,
                    color = scheme.onSurfaceVariant,
                ),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun CoverThumbnail(bitmap: Bitmap?) {
    val scheme = CouiTheme.colorScheme
    Box(
        modifier = Modifier
            .size(48.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(scheme.surface.copy(alpha = 0.55f)),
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
