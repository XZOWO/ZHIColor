package com.naivety.zhicolor.ui.components.navigation

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.changedToDownIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import kotlin.math.abs
import kotlin.math.hypot

internal enum class CardGestureLock {
    UNDECIDED,
    ALLOW_PARENT_VERTICAL_OR_CHILD,
    BLOCK_HORIZONTAL_PAGER,
}

object AppNavigationPolicy {
    val routes: List<String> = listOf("home", "tools", "lyrics", "about")

    fun selectedIndex(route: String): Int = routes.indexOf(route).coerceAtLeast(0)

    internal fun computeLiquidTabDragScale(
        baseScaleX: Float,
        baseScaleY: Float,
        velocity: Float,
    ): Pair<Float, Float> {
        val speed = abs(velocity) / 10f
        val sx = baseScaleX / (1f - (speed * 0.75f).coerceIn(0f, 0.2f))
        val sy = baseScaleY * (1f - (speed * 0.25f).coerceIn(0f, 0.2f))
        return sx to sy
    }

    internal fun computeLiquidTabContourAlpha(
        pressProgress: Float,
        active: Boolean,
    ): Float {
        if (!active || !pressProgress.isFinite() || pressProgress <= 0.01f) return 0f
        return pressProgress.coerceIn(0f, 1f)
    }

    fun isMainPagerUserScrollEnabled(
        modalActive: Boolean = false,
        childPageActive: Boolean = false,
        cardGestureLocked: Boolean = false,
    ): Boolean = !modalActive && !childPageActive && !cardGestureLocked

    internal fun shouldObserveCardGesture(consumedInInitialPass: Boolean): Boolean = !consumedInInitialPass

    internal fun classifyCardPointerDrag(
        totalDx: Float,
        totalDy: Float,
        touchSlopPx: Float,
        alreadyConsumedByChild: Boolean,
        allowVerticalParentScroll: Boolean = true,
    ): CardGestureLock {
        if (alreadyConsumedByChild) return CardGestureLock.ALLOW_PARENT_VERTICAL_OR_CHILD
        val slop = touchSlopPx.coerceAtLeast(1f)
        val absX = abs(totalDx)
        val absY = abs(totalDy)
        if (!allowVerticalParentScroll) {
            return if (absX >= slop * 0.5f || hypot(absX, absY) >= slop) {
                CardGestureLock.BLOCK_HORIZONTAL_PAGER
            } else {
                CardGestureLock.UNDECIDED
            }
        }
        if (absY >= slop && absY >= absX) {
            return CardGestureLock.ALLOW_PARENT_VERTICAL_OR_CHILD
        }
        if (absX >= slop && absX > absY) {
            return CardGestureLock.BLOCK_HORIZONTAL_PAGER
        }
        return CardGestureLock.UNDECIDED
    }
}

/**
 * Blocks horizontal drags starting on a card from reaching the parent HorizontalPager while
 * keeping vertical list scrolling (when [allowVerticalParentScroll] is true), child sliders/seekbars,
 * clickable controls, and card 3D press tilt intact.
 */
internal fun Modifier.blockHorizontalPagerSwipe(
    allowVerticalParentScroll: Boolean = true,
): Modifier = pointerInput(allowVerticalParentScroll) {
    awaitEachGesture {
        // Observe DOWN in Initial so we yield to an ancestor (e.g. mid-fling HorizontalPager),
        // without bailing out when a child ClickableNode/SeekBar consumes DOWN later in Main.
        val initialDown = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        if (!AppNavigationPolicy.shouldObserveCardGesture(consumedInInitialPass = initialDown.isConsumed)) {
            return@awaitEachGesture
        }
        val touchSlop = viewConfiguration.touchSlop
        var lockedToBlock = false
        var childOwned = false
        while (true) {
            val event = awaitPointerEvent(PointerEventPass.Main)
            if (lockedToBlock) {
                for (c in event.changes) {
                    if (!c.isConsumed) c.consume()
                }
                if (event.changes.none { it.pressed }) return@awaitEachGesture
                continue
            }
            val change = event.changes.firstOrNull { it.id == initialDown.id }
            if (change == null) {
                if (childOwned) {
                    for (c in event.changes) {
                        if (!c.isConsumed && abs(c.positionChange().x) > 0f) c.consume()
                    }
                }
                if (event.changes.none { it.pressed }) return@awaitEachGesture
                continue
            }
            if (change.changedToDownIgnoreConsumed()) continue
            if (!change.pressed) {
                if (childOwned) {
                    for (c in event.changes) {
                        if (!c.isConsumed && abs(c.positionChange().x) > 0f) c.consume()
                    }
                }
                if (event.changes.none { it.pressed }) return@awaitEachGesture
                continue
            }
            if (change.isConsumed) {
                // Keep guarding the rest of the pointer stream until all fingers lift so that a
                // child seekbar cancellation or large overshoot drag can never leak into HorizontalPager.
                childOwned = true
                continue
            }
            if (childOwned) {
                for (c in event.changes) {
                    if (!c.isConsumed && abs(c.positionChange().x) > 0f) c.consume()
                }
                continue
            }
            when (
                AppNavigationPolicy.classifyCardPointerDrag(
                    totalDx = change.position.x - initialDown.position.x,
                    totalDy = change.position.y - initialDown.position.y,
                    touchSlopPx = touchSlop,
                    alreadyConsumedByChild = false,
                    allowVerticalParentScroll = allowVerticalParentScroll,
                )
            ) {
                CardGestureLock.ALLOW_PARENT_VERTICAL_OR_CHILD -> return@awaitEachGesture
                CardGestureLock.BLOCK_HORIZONTAL_PAGER -> {
                    lockedToBlock = true
                    for (c in event.changes) {
                        if (!c.isConsumed) c.consume()
                    }
                }
                CardGestureLock.UNDECIDED -> Unit
            }
        }
    }
}
