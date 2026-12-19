package com.naivety.zhicolor.ui.components.coui

import android.os.Build
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.isSpecified
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import com.itos.coui.backdrop.CouiBackdrop
import com.itos.coui.backdrop.ProvideCouiBackdrop
import com.itos.coui.backdrop.couiBackdrop
import com.itos.coui.backdrop.drawCouiBackdrop
import com.itos.coui.backdrop.rememberCouiBackdrop
import com.itos.coui.effect.couiButtonFeedback
import com.itos.coui.icons.CouiIcons
import com.itos.coui.layout.CouiPageDefaults
import com.itos.coui.layout.Divider
import com.itos.coui.layout.Footer
import com.itos.coui.layout.rememberCouiImeInsets
import com.itos.coui.scroll.couiVerticalScroll
import com.itos.coui.scroll.rememberCouiOverscrollEffect
import com.itos.coui.shape.CouiShape
import com.itos.coui.text.CouiTextKind
import com.itos.coui.text.Text as CouiText
import com.itos.coui.theme.CouiTheme
import com.itos.coui.theme.LocalCouiContentColor
import com.itos.coui.theme.LocalCouiTextStyle
import com.itos.coui.topappbar.CouiTopAppBarDefaults
import com.itos.coui.topappbar.CouiTopAppBarScrollBehavior
import com.itos.coui.topappbar.LargeTopAppBar
import com.itos.coui.topappbar.TopAppBar
import com.itos.coui.topappbar.TopAppBarButton
import com.itos.coui.topappbar.CouiTopAppBarButtonDefaults
import com.naivety.zhicolor.ui.components.background.LocalArtworkBackgroundActive
import com.naivety.zhicolor.ui.theme.LocalDarkFraction
import com.naivety.zhicolor.ui.theme.LocalEffectiveDark
import com.naivety.zhicolor.ui.theme.LocalHeaderContentDark
import com.naivety.zhicolor.ui.theme.rememberHeaderForegroundColor

internal val LocalBackgroundCouiBackdrop = staticCompositionLocalOf<CouiBackdrop?> { null }

private val LocalZhiInTopAppBar = staticCompositionLocalOf { false }

internal enum class GroupItemPosition {
    Single,
    First,
    Middle,
    Last,
}

internal fun resolveGroupPosition(index: Int, count: Int): GroupItemPosition = when {
    count <= 1 -> GroupItemPosition.Single
    index <= 0 -> GroupItemPosition.First
    index >= count - 1 -> GroupItemPosition.Last
    else -> GroupItemPosition.Middle
}

internal fun groupItemVerticalPadding(position: GroupItemPosition): PaddingValues = when (position) {
    GroupItemPosition.Single, GroupItemPosition.Middle -> PaddingValues(
        horizontal = CouiPageDefaults.rowPadding,
        vertical = CouiPageDefaults.contentPadding,
    )
    GroupItemPosition.First -> PaddingValues(
        start = CouiPageDefaults.rowPadding,
        top = CouiPageDefaults.contentPadding + 2.dp,
        end = CouiPageDefaults.rowPadding,
        bottom = CouiPageDefaults.contentPadding,
    )
    GroupItemPosition.Last -> PaddingValues(
        start = CouiPageDefaults.rowPadding,
        top = CouiPageDefaults.contentPadding,
        end = CouiPageDefaults.rowPadding,
        bottom = CouiPageDefaults.contentPadding + 2.dp,
    )
}

internal fun groupItemMinHeight(position: GroupItemPosition): Dp = when (position) {
    GroupItemPosition.Single, GroupItemPosition.Middle -> CouiPageDefaults.rowMinHeight
    GroupItemPosition.First, GroupItemPosition.Last -> CouiPageDefaults.rowMinHeight + 2.dp
}

@Composable
internal fun ZhiIcon(
    imageVector: ImageVector,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    tint: Color = Color.Unspecified,
) {
    val painter = rememberVectorPainter(imageVector)
    ZhiIcon(
        painter = painter,
        contentDescription = contentDescription,
        modifier = modifier,
        tint = tint,
    )
}

@Composable
internal fun ZhiIcon(
    painter: Painter,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    tint: Color = Color.Unspecified,
) {
    Image(
        painter = painter,
        contentDescription = contentDescription,
        modifier = modifier,
        colorFilter = if (tint.isSpecified) ColorFilter.tint(tint) else null,
    )
}

@Composable
internal fun ZhiTopBarIconButton(
    onClick: () -> Unit,
    contentDescription: String? = null,
    enabled: Boolean = true,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val dark = CouiTheme.isDark
    val inTopAppBar = LocalZhiInTopAppBar.current
    val fallbackBackdrop = LocalBackgroundCouiBackdrop.current
    if (Build.VERSION.SDK_INT >= 34 && inTopAppBar) {
        val descMod = if (contentDescription != null) {
            modifier.semantics { this.contentDescription = contentDescription }
        } else {
            modifier
        }
        TopAppBarButton(
            modifier = descMod,
            onClick = onClick,
            enabled = enabled,
            text = false,
            style = CouiTopAppBarButtonDefaults.style(dark = dark, themeTint = Color.Transparent),
            themeTint = Color.Transparent,
        ) {
            content()
        }
    } else if (Build.VERSION.SDK_INT >= 34 && fallbackBackdrop != null) {
        val descMod = if (contentDescription != null) {
            modifier.semantics { this.contentDescription = contentDescription }
        } else {
            modifier
        }
        TopAppBarButton(
            modifier = descMod,
            onClick = onClick,
            enabled = enabled,
            text = false,
            backdrop = fallbackBackdrop,
            style = CouiTopAppBarButtonDefaults.style(dark = dark, themeTint = Color.Transparent),
            themeTint = Color.Transparent,
        ) {
            content()
        }
    } else {
        val source = remember { MutableInteractionSource() }
        val shape = remember { CouiShape(999.dp, 2f) }
        val surfaceColor = if (dark) Color(0x33FFFFFF) else Color(0x22000000)
        Box(
            modifier = modifier
                .size(40.dp)
                .clip(shape)
                .background(surfaceColor)
                .couiButtonFeedback(dark = dark, interactionSource = source, enabled = enabled, list = false)
                .clickable(
                    interactionSource = source,
                    indication = null,
                    enabled = enabled,
                    role = Role.Button,
                    onClick = onClick,
                )
                .then(
                    if (contentDescription != null) {
                        Modifier.semantics { this.contentDescription = contentDescription }
                    } else {
                        Modifier
                    },
                ),
            contentAlignment = Alignment.Center,
        ) {
            content()
        }
    }
}

@Composable
internal fun ZhiCouiPage(
    title: String,
    modifier: Modifier = Modifier,
    largeTitle: Boolean = true,
    onBack: (() -> Unit)? = null,
    backContentDescription: String? = null,
    actions: @Composable RowScope.() -> Unit = {},
    listState: LazyListState = rememberLazyListState(),
    bottomInnerPadding: Dp = 0.dp,
    contentPaddingBottomExtra: Dp = 16.dp,
    imeAware: Boolean = false,
    floatingOverlay: @Composable BoxScope.(PaddingValues) -> Unit = {},
    content: LazyListScope.() -> Unit,
) {
    val scrollBehavior = if (largeTitle) {
        CouiTopAppBarDefaults.exitUntilCollapsedScrollBehavior(
            canScroll = { listState.canScrollForward || listState.canScrollBackward },
        )
    } else {
        null
    }
    ZhiCouiPageScaffold(
        title = title,
        modifier = modifier,
        largeTitle = largeTitle,
        onBack = onBack,
        backContentDescription = backContentDescription,
        actions = actions,
        scrollBehavior = scrollBehavior,
        bottomInnerPadding = bottomInnerPadding,
        contentPaddingBottomExtra = contentPaddingBottomExtra,
        imeAware = imeAware,
        floatingOverlay = floatingOverlay,
    ) { resolvedPadding ->
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = resolvedPadding,
            content = content,
        )
    }
}

@Composable
internal fun ZhiCouiScrollPage(
    title: String,
    modifier: Modifier = Modifier,
    largeTitle: Boolean = true,
    onBack: (() -> Unit)? = null,
    backContentDescription: String? = null,
    actions: @Composable RowScope.() -> Unit = {},
    scrollState: ScrollState = rememberScrollState(),
    bottomInnerPadding: Dp = 0.dp,
    contentPaddingBottomExtra: Dp = 16.dp,
    imeAware: Boolean = false,
    floatingOverlay: @Composable BoxScope.(PaddingValues) -> Unit = {},
    content: @Composable ColumnScope.() -> Unit,
) {
    val scrollBehavior = if (largeTitle) {
        CouiTopAppBarDefaults.exitUntilCollapsedScrollBehavior(
            canScroll = { scrollState.maxValue > 0 },
        )
    } else {
        null
    }
    val overscrollEffect = rememberCouiOverscrollEffect()
    ZhiCouiPageScaffold(
        title = title,
        modifier = modifier,
        largeTitle = largeTitle,
        onBack = onBack,
        backContentDescription = backContentDescription,
        actions = actions,
        scrollBehavior = scrollBehavior,
        bottomInnerPadding = bottomInnerPadding,
        contentPaddingBottomExtra = contentPaddingBottomExtra,
        imeAware = imeAware,
        floatingOverlay = floatingOverlay,
    ) { resolvedPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .couiVerticalScroll(state = scrollState, overscrollEffect = overscrollEffect)
                .padding(resolvedPadding),
            content = content,
        )
    }
}

@Composable
private fun ZhiCouiPageScaffold(
    title: String,
    modifier: Modifier,
    largeTitle: Boolean,
    onBack: (() -> Unit)?,
    backContentDescription: String?,
    actions: @Composable RowScope.() -> Unit,
    scrollBehavior: CouiTopAppBarScrollBehavior?,
    bottomInnerPadding: Dp,
    contentPaddingBottomExtra: Dp,
    imeAware: Boolean,
    floatingOverlay: @Composable BoxScope.(PaddingValues) -> Unit,
    bodyContent: @Composable (PaddingValues) -> Unit,
) {
    val density = LocalDensity.current
    val bgBackdrop = LocalBackgroundCouiBackdrop.current
    val artworkActive = LocalArtworkBackgroundActive.current && bgBackdrop != null
    val pageBackdrop = rememberCouiBackdrop(parent = bgBackdrop, diagnosticName = "zhicolor-page")
    val headerDark = if (LocalArtworkBackgroundActive.current) {
        LocalHeaderContentDark.current
    } else {
        LocalEffectiveDark.current
    }
    val headerFg = rememberHeaderForegroundColor()
    val useCouiBlur = Build.VERSION.SDK_INT >= 33
    val topBarColors = CouiTopAppBarDefaults.colors(
        backgroundColor = Color.Transparent,
        titleColor = headerFg,
        navigationIconColor = headerFg,
        actionIconColor = headerFg,
        dark = headerDark,
    )
    val safeHorizontal = WindowInsets.systemBars.union(WindowInsets.displayCutout)
        .only(WindowInsetsSides.Horizontal)
    val navBottom = WindowInsets.navigationBars.union(WindowInsets.displayCutout)
        .asPaddingValues()
        .calculateBottomPadding()
    val imeBottom = if (imeAware) {
        rememberCouiImeInsets().asPaddingValues().calculateBottomPadding()
    } else {
        0.dp
    }
    val resolvedBottom = maxOf(
        navBottom + bottomInnerPadding + contentPaddingBottomExtra,
        imeBottom + 16.dp,
    )
    val basePaddingState = remember { ZhiPagePadding() }
    val resolvedContentPadding = if (scrollBehavior != null) {
        remember(scrollBehavior.state, basePaddingState, density) {
            scrollBehavior.state.contentPadding(basePaddingState, density)
        }
    } else {
        basePaddingState
    }

    val navIcon: @Composable () -> Unit = {
        if (onBack != null) {
            ZhiTopBarIconButton(
                onClick = onBack,
                contentDescription = backContentDescription,
            ) {
                ZhiIcon(
                    imageVector = CouiIcons.Outlined.Back,
                    contentDescription = backContentDescription,
                    tint = headerFg,
                    modifier = Modifier.size(22.dp),
                )
            }
        }
    }

    val topBarSlot: @Composable () -> Unit = {
        CompositionLocalProvider(LocalZhiInTopAppBar provides true) {
            ProvideCouiBackdrop(pageBackdrop) {
                if (largeTitle) {
                    LargeTopAppBar(
                        title = {
                            BasicText(
                                text = title,
                                style = LocalCouiTextStyle.current,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                        navigationIcon = navIcon,
                        actions = actions,
                        scrollBehavior = scrollBehavior,
                        dark = headerDark,
                        colors = topBarColors,
                        backdrop = pageBackdrop,
                        useCouiBlur = useCouiBlur,
                    )
                } else {
                    TopAppBar(
                        title = {
                            BasicText(
                                text = title,
                                style = LocalCouiTextStyle.current,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                        navigationIcon = navIcon,
                        actions = actions,
                        dark = headerDark,
                        colors = topBarColors,
                        backdrop = pageBackdrop,
                        useCouiBlur = useCouiBlur,
                    )
                }
            }
        }
    }

    val rootModifier = modifier
        .fillMaxSize()
        .then(
            if (scrollBehavior != null) {
                Modifier.nestedScroll(scrollBehavior.nestedScrollConnection)
            } else {
                Modifier
            },
        )
        .windowInsetsPadding(safeHorizontal)

    val fallbackBg = CouiTheme.colorScheme.background
    SubcomposeLayout(modifier = rootModifier) { constraints ->
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val topPlaceables = subcompose(PageSlot.TopBar, topBarSlot).map { it.measure(loose) }
        val topHeightPx = topPlaceables.maxOfOrNull { it.height } ?: 0
        basePaddingState.value = PaddingValues(
            top = topHeightPx.toDp(),
            bottom = resolvedBottom,
        )
        val bodyPlaceables = subcompose(PageSlot.Body) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .couiBackdrop(pageBackdrop)
                    .then(if (artworkActive) Modifier else Modifier.background(fallbackBg)),
            ) {
                bodyContent(resolvedContentPadding)
            }
        }.map { it.measure(loose) }
        val overlayPlaceables = subcompose(PageSlot.Overlay) {
            Box(Modifier.fillMaxSize()) {
                floatingOverlay(resolvedContentPadding)
            }
        }.map { it.measure(loose) }

        layout(constraints.maxWidth, constraints.maxHeight) {
            bodyPlaceables.forEach { it.placeRelative(0, 0) }
            topPlaceables.forEach { it.placeRelative(0, 0) }
            overlayPlaceables.forEach { it.placeRelative(0, 0) }
        }
    }
}

private enum class PageSlot {
    TopBar,
    Body,
    Overlay,
}

@Stable
private class ZhiPagePadding : PaddingValues {
    var value by mutableStateOf<PaddingValues>(PaddingValues())

    override fun calculateLeftPadding(layoutDirection: LayoutDirection) =
        value.calculateLeftPadding(layoutDirection)

    override fun calculateTopPadding() = value.calculateTopPadding()

    override fun calculateRightPadding(layoutDirection: LayoutDirection) =
        value.calculateRightPadding(layoutDirection)

    override fun calculateBottomPadding() = value.calculateBottomPadding()
}

/**
 * Layer 1 (ordinary uniform frosted blur): uses COUI smooth corners and grouping geometry,
 * uniform 26.dp backdrop blur with NO lens refraction, and adaptive translucent surface tint.
 */
@Composable
internal fun GlassGroup(
    modifier: Modifier = Modifier,
    title: String? = null,
    footer: String? = null,
    headerActions: @Composable RowScope.() -> Unit = {},
    insideSheet: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    val bgBackdrop = LocalBackgroundCouiBackdrop.current
    val artworkActive = LocalArtworkBackgroundActive.current
    val darkFraction = LocalDarkFraction.current
    val dark = CouiTheme.isDark
    val scheme = CouiTheme.colorScheme
    val secondaryTextColor = if (artworkActive) {
        lerp(Color(0xA814161A), Color(0xBDF5F7FA), darkFraction)
    } else {
        scheme.onSurfaceVariant
    }
    val topSpacing = if (title.isNullOrEmpty()) {
        CouiPageDefaults.groupSpacing
    } else {
        CouiPageDefaults.categoryTopSpacing
    }

    val cardModifier = if (!insideSheet && bgBackdrop != null) {
        val surfaceTint = if (artworkActive) {
            lerp(
                Color(0xFFFFFFFF).copy(alpha = 0.62f),
                Color(0xFF141820).copy(alpha = 0.44f),
                darkFraction,
            )
        } else {
            lerp(
                Color(0xFFFFFFFF).copy(alpha = 0.86f),
                Color(0xFF1E222A).copy(alpha = 0.78f),
                darkFraction,
            )
        }
        val rimColor = Color.White.copy(alpha = 0.50f + (0.16f - 0.50f) * darkFraction)
        Modifier
            .padding(horizontal = CouiPageDefaults.horizontalMargin)
            .fillMaxWidth()
            .drawCouiBackdrop(
                backdrop = bgBackdrop,
                shape = { CouiPageDefaults.shape },
                effects = { blur(26.dp.toPx()) },
                onDrawSurface = {
                    drawRect(surfaceTint)
                    val outline = CouiPageDefaults.shape.createOutline(size, layoutDirection, this)
                    drawOutline(
                        outline = outline,
                        color = rimColor,
                        style = Stroke(width = 0.85.dp.toPx()),
                    )
                },
            )
    } else {
        val sheetFill = if (dark) Color(0x1CFFFFFF) else Color(0x10000000)
        val sheetRim = if (dark) Color(0x1EFFFFFF) else Color(0x12000000)
        Modifier
            .padding(horizontal = CouiPageDefaults.horizontalMargin)
            .fillMaxWidth()
            .clip(CouiPageDefaults.shape)
            .background(sheetFill)
            .drawBehind {
                val outline = CouiPageDefaults.shape.createOutline(size, layoutDirection, this)
                drawOutline(
                    outline = outline,
                    color = sheetRim,
                    style = Stroke(width = 0.75.dp.toPx()),
                )
            }
    }

    Column(modifier = modifier.fillMaxWidth().padding(top = topSpacing)) {
        if (!title.isNullOrEmpty()) {
            Row(
                modifier = Modifier
                    .padding(horizontal = 32.dp, vertical = 8.dp)
                    .heightIn(min = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CouiText(
                    text = title,
                    kind = CouiTextKind.GroupTitle,
                    color = secondaryTextColor,
                    modifier = Modifier.weight(1f).semantics { heading() },
                    textAlign = TextAlign.Start,
                )
                headerActions()
            }
        }
        Column(modifier = cardModifier) {
            CompositionLocalProvider(LocalCouiContentColor provides scheme.onSurface) {
                content()
            }
        }
        if (!footer.isNullOrEmpty()) {
            Footer(text = footer, color = secondaryTextColor)
        }
    }
}

@Composable
internal fun ZhiDivider(
    modifier: Modifier = Modifier,
    startIndent: Dp = CouiPageDefaults.rowPadding,
    endIndent: Dp = CouiPageDefaults.rowPadding,
    hasLeadingIcon: Boolean = false,
) {
    val resolvedStart = if (hasLeadingIcon) {
        CouiPageDefaults.rowPadding + CouiPageDefaults.iconSize + CouiPageDefaults.iconSpacing
    } else {
        startIndent
    }
    val dividerColor = if (CouiTheme.isDark) {
        Color.White.copy(alpha = 0.10f)
    } else {
        Color.Black.copy(alpha = 0.08f)
    }
    Divider(
        modifier = modifier,
        startIndent = resolvedStart,
        endIndent = endIndent,
        color = dividerColor,
    )
}

@Composable
internal fun ZhiLoadingSpinner(
    modifier: Modifier = Modifier.size(20.dp),
    color: Color = CouiTheme.colorScheme.controlAccent,
    strokeWidth: Dp = 2.2.dp,
) {
    var angle by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(Unit) {
        var lastNs = 0L
        while (true) {
            withFrameNanos { now ->
                if (lastNs != 0L) {
                    val dt = (now - lastNs) / 1_000_000_000f
                    angle = (angle + dt * 360f) % 360f
                }
                lastNs = now
            }
        }
    }
    Canvas(modifier = modifier) {
        val strokePx = strokeWidth.toPx()
        val inset = strokePx / 2f
        val arcSize = Size(size.width - strokePx, size.height - strokePx)
        drawArc(
            color = color.copy(alpha = 0.18f),
            startAngle = 0f,
            sweepAngle = 360f,
            useCenter = false,
            topLeft = Offset(inset, inset),
            size = arcSize,
            style = Stroke(width = strokePx, cap = StrokeCap.Round),
        )
        drawArc(
            color = color,
            startAngle = angle,
            sweepAngle = 250f,
            useCenter = false,
            topLeft = Offset(inset, inset),
            size = arcSize,
            style = Stroke(width = strokePx, cap = StrokeCap.Round),
        )
    }
}
