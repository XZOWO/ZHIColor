// Copyright 2025 Kyant
// SPDX-License-Identifier: Apache-2.0
// Official AndroidLiquidGlass 1.0.6 catalog source; see ../UPSTREAM.md.
// ZHIColor adaptations are recorded in UPSTREAM.md.

package com.naivety.zhicolor.ui.components.navigation.kyant.components

import android.os.Build
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.EaseOut
import androidx.compose.animation.core.spring
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.fastCoerceIn
import androidx.compose.ui.util.fastRoundToInt
import androidx.compose.ui.util.lerp
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberCombinedBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.naivety.zhicolor.ui.components.contour.AppContourOverlayRenderer
import com.naivety.zhicolor.ui.components.contour.LocalAppContourHighlight
import com.naivety.zhicolor.ui.components.navigation.AppNavigationPolicy
import com.naivety.zhicolor.ui.components.navigation.kyant.utils.DampedDragAnimation
import com.naivety.zhicolor.ui.components.navigation.kyant.utils.InteractiveHighlight
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.effects.vibrancy
import com.kyant.backdrop.highlight.Highlight
import com.kyant.backdrop.shadow.InnerShadow
import com.kyant.backdrop.shadow.Shadow
import com.kyant.shapes.Capsule
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.sign

@Composable
fun LiquidBottomTabs(
    selectedTabIndex: () -> Int,
    onTabSelected: (index: Int) -> Unit,
    backdrop: Backdrop,
    tabsCount: Int,
    modifier: Modifier = Modifier,
    dark: Boolean = isSystemInDarkTheme(),
    accentColor: Color = if (!dark) Color(0xFF0088FF) else Color(0xFF0091FF),
    containerColor: Color = if (!dark) Color(0xFFFAFAFA).copy(0.4f) else Color(0xFF121212).copy(0.4f),
    shadowVisibilityProgress: Float = 1f,
    contentHeight: Dp = 64.dp,
    content: @Composable RowScope.() -> Unit
) {
    require(tabsCount > 0)
    val indicatorLightWeight = containerColor.luminance().coerceIn(0f, 1f)
    val indicatorSurfaceColor = lerp(Color.White.copy(0.1f), Color.Black.copy(0.1f), indicatorLightWeight)
    val currentOnTabSelected by rememberUpdatedState(onTabSelected)
    val indicatorHeight = (contentHeight - 8.dp).coerceAtLeast(1.dp)
    val contourState = LocalAppContourHighlight.current
    val barContourRenderer = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        remember { AppContourOverlayRenderer() }
    } else {
        null
    }
    val tabsBackdropContourRenderer = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        remember { AppContourOverlayRenderer() }
    } else {
        null
    }
    val indicatorContourRenderer = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        remember { AppContourOverlayRenderer() }
    } else {
        null
    }
    val contourActive = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
        contourState?.active == true &&
        barContourRenderer != null &&
        tabsBackdropContourRenderer != null &&
        indicatorContourRenderer != null

    val tabsBackdrop = rememberLayerBackdrop()

    BoxWithConstraints(
        modifier,
        contentAlignment = Alignment.CenterStart
    ) {
        val density = LocalDensity.current
        val tabWidth = with(density) {
            ((constraints.maxWidth.toFloat() - 8f.dp.toPx()) / tabsCount).coerceAtLeast(1f)
        }

        val offsetAnimation = remember { Animatable(0f) }
        val panelOffset by remember(density, constraints.maxWidth) {
            derivedStateOf {
                val fraction = (offsetAnimation.value / constraints.maxWidth.coerceAtLeast(1)).fastCoerceIn(-1f, 1f)
                with(density) {
                    4f.dp.toPx() * fraction.sign * EaseOut.transform(abs(fraction))
                }
            }
        }

        val isLtr = LocalLayoutDirection.current == LayoutDirection.Ltr
        val animationScope = rememberCoroutineScope()
        val dampedDragAnimation = remember(animationScope, tabWidth, isLtr, tabsCount, contentHeight) {
            DampedDragAnimation(
                animationScope = animationScope,
                initialValue = selectedTabIndex().coerceIn(0, tabsCount - 1).toFloat(),
                valueRange = 0f..(tabsCount - 1).toFloat(),
                visibilityThreshold = 0.001f,
                initialScale = 1f,
                pressedScale = (contentHeight.value + 14f) / indicatorHeight.value,
                onDragStarted = {},
                onDragStopped = {
                    val targetIndex = targetValue.fastRoundToInt().fastCoerceIn(0, tabsCount - 1)
                    animateToValue(targetIndex.toFloat())
                    currentOnTabSelected(targetIndex)
                    animationScope.launch {
                        offsetAnimation.animateTo(
                            0f,
                            spring(1f, 300f, 0.5f)
                        )
                    }
                },
                onDrag = { _, dragAmount ->
                    updateValue(
                        (targetValue + dragAmount.x / tabWidth * if (isLtr) 1f else -1f)
                            .fastCoerceIn(0f, (tabsCount - 1).toFloat())
                    )
                    animationScope.launch {
                        offsetAnimation.snapTo(offsetAnimation.value + dragAmount.x)
                    }
                },
                onDragCancelled = {
                    animateToValue(selectedTabIndex().coerceIn(0, tabsCount - 1).toFloat())
                    animationScope.launch {
                        offsetAnimation.animateTo(0f, spring(1f, 300f, 0.5f))
                    }
                },
            )
        }
        LaunchedEffect(selectedTabIndex, dampedDragAnimation) {
            snapshotFlow { selectedTabIndex().coerceIn(0, tabsCount - 1) }
                .collectLatest { index ->
                    if (!dampedDragAnimation.isDragging && dampedDragAnimation.targetValue != index.toFloat()) {
                        dampedDragAnimation.animateToValue(index.toFloat())
                    }
                }
        }

        val interactiveHighlight = remember(animationScope, dampedDragAnimation, isLtr, tabWidth) {
            InteractiveHighlight(
                animationScope = animationScope,
                position = { size, offset ->
                    Offset(
                        if (isLtr) (dampedDragAnimation.value + 0.5f) * tabWidth + panelOffset
                        else size.width - (dampedDragAnimation.value + 0.5f) * tabWidth + panelOffset,
                        size.height / 2f
                    )
                }
            )
        }

        Row(
            Modifier
                .graphicsLayer {
                    translationX = panelOffset
                }
                .drawBackdrop(
                    backdrop = backdrop,
                    shape = { Capsule() },
                    effects = {
                        vibrancy()
                        blur(8f.dp.toPx())
                        lens(24f.dp.toPx(), 24f.dp.toPx())
                    },
                    highlight = {
                        if (contourActive) Highlight.Default.copy(alpha = 0f) else Highlight.Default
                    },
                    shadow = { Shadow.Default.copy(alpha = 0.6f * shadowVisibilityProgress.coerceIn(0f, 1f)) },
                    layerBlock = {
                        val progress = dampedDragAnimation.pressProgress
                        val scale = lerp(1f, 1f + 16f.dp.toPx() / size.width, progress)
                        scaleX = scale
                        scaleY = scale
                    },
                    onDrawSurface = { drawRect(containerColor) }
                )
                .then(
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                        contourState?.active == true &&
                        barContourRenderer != null
                    ) {
                        Modifier.drawWithContent {
                            drawContent()
                            barContourRenderer.drawCapsuleGlow(
                                scope = this,
                                params = contourState.params,
                                style = contourState.style,
                                lineAlpha = if (dark) 0.56f else 0.85f,
                                innerGlowAlpha = if (dark) 0.24f else 0.36f,
                                lineWidthDp = 1.25f,
                            )
                        }
                    } else {
                        Modifier
                    },
                )
                .then(interactiveHighlight.modifier)
                .height(contentHeight)
                .fillMaxWidth()
                .padding(4f.dp),
            verticalAlignment = Alignment.CenterVertically,
            content = content
        )

        CompositionLocalProvider(
            LocalLiquidBottomTabScale provides {
                lerp(1f, 1.2f, dampedDragAnimation.pressProgress)
            }
        ) {
            Row(
                Modifier
                    .clearAndSetSemantics {}
                    .alpha(0f)
                    .layerBackdrop(tabsBackdrop)
                    .graphicsLayer {
                        translationX = panelOffset
                    }
                    .drawBackdrop(
                        backdrop = backdrop,
                        shape = { Capsule() },
                        effects = {
                            val progress = dampedDragAnimation.pressProgress
                            vibrancy()
                            blur(8f.dp.toPx())
                            lens(
                                24f.dp.toPx() * progress,
                                24f.dp.toPx() * progress
                            )
                        },
                        highlight = {
                            val progress = dampedDragAnimation.pressProgress
                            Highlight.Default.copy(alpha = if (contourActive) 0f else progress)
                        },
                        onDrawSurface = { drawRect(containerColor) }
                    )
                    .then(
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                            contourState?.active == true &&
                            tabsBackdropContourRenderer != null
                        ) {
                            Modifier.drawWithContent {
                                drawContent()
                                val glowAlpha = AppNavigationPolicy.computeLiquidTabContourAlpha(
                                    pressProgress = dampedDragAnimation.pressProgress,
                                    active = true,
                                )
                                if (glowAlpha > 0f) {
                                    tabsBackdropContourRenderer.drawCapsuleGlow(
                                        scope = this,
                                        params = contourState.params,
                                        style = contourState.style,
                                        lineAlpha = if (dark) 0.56f else 0.85f,
                                        innerGlowAlpha = if (dark) 0.24f else 0.36f,
                                        lineWidthDp = 1.25f,
                                        overallAlpha = glowAlpha,
                                    )
                                }
                            }
                        } else {
                            Modifier
                        },
                    )
                    .then(interactiveHighlight.modifier)
                    .height(indicatorHeight)
                    .fillMaxWidth()
                    .padding(horizontal = 4f.dp)
                    .graphicsLayer(colorFilter = ColorFilter.tint(accentColor)),
                verticalAlignment = Alignment.CenterVertically,
                content = content
            )
        }

        Box(
            Modifier
                .padding(horizontal = 4f.dp)
                .graphicsLayer {
                    translationX =
                        if (isLtr) dampedDragAnimation.value * tabWidth + panelOffset
                        else size.width - (dampedDragAnimation.value + 1f) * tabWidth + panelOffset
                }
                .then(interactiveHighlight.gestureModifier)
                .then(dampedDragAnimation.modifier)
                .drawBackdrop(
                    backdrop = rememberCombinedBackdrop(backdrop, tabsBackdrop),
                    shape = { Capsule() },
                    effects = {
                        val progress = dampedDragAnimation.pressProgress
                        lens(
                            10f.dp.toPx() * progress,
                            14f.dp.toPx() * progress,
                            chromaticAberration = true
                        )
                    },
                    highlight = {
                        val progress = dampedDragAnimation.pressProgress
                        Highlight.Default.copy(alpha = if (contourActive) 0f else progress)
                    },
                    shadow = {
                        val progress = dampedDragAnimation.pressProgress
                        Shadow(alpha = progress * shadowVisibilityProgress.coerceIn(0f, 1f))
                    },
                    innerShadow = {
                        val progress = dampedDragAnimation.pressProgress
                        InnerShadow(
                            radius = 8f.dp * progress,
                            alpha = progress
                        )
                    },
                    layerBlock = {
                        val (dragScaleX, dragScaleY) = AppNavigationPolicy.computeLiquidTabDragScale(
                            baseScaleX = dampedDragAnimation.scaleX,
                            baseScaleY = dampedDragAnimation.scaleY,
                            velocity = dampedDragAnimation.velocity,
                        )
                        scaleX = dragScaleX
                        scaleY = dragScaleY
                    },
                    onDrawSurface = {
                        val progress = dampedDragAnimation.pressProgress
                        drawRect(
                            indicatorSurfaceColor,
                            alpha = 1f - progress
                        )
                        drawRect(Color.Black.copy(alpha = 0.03f * progress))
                    }
                )
                .then(
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                        contourState?.active == true &&
                        indicatorContourRenderer != null
                    ) {
                        Modifier.drawWithContent {
                            drawContent()
                            val glowAlpha = AppNavigationPolicy.computeLiquidTabContourAlpha(
                                pressProgress = dampedDragAnimation.pressProgress,
                                active = true,
                            )
                            if (glowAlpha > 0f) {
                                indicatorContourRenderer.drawCapsuleGlow(
                                    scope = this,
                                    params = contourState.params,
                                    style = contourState.style,
                                    lineAlpha = if (dark) 0.58f else 0.86f,
                                    innerGlowAlpha = if (dark) 0.22f else 0.34f,
                                    lineWidthDp = 1.25f,
                                    overallAlpha = glowAlpha,
                                )
                            }
                        }
                    } else {
                        Modifier
                    },
                )
                .height(indicatorHeight)
                .fillMaxWidth(1f / tabsCount)
        )
    }
}
