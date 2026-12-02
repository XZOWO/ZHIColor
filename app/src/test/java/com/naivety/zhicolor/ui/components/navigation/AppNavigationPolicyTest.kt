package com.naivety.zhicolor.ui.components.navigation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppNavigationPolicyTest {
    @Test
    fun routeOrderMatchesTheFourMainPagerPages() {
        assertEquals(listOf("home", "tools", "lyrics", "about"), AppNavigationPolicy.routes)
        AppNavigationPolicy.routes.forEachIndexed { page, route ->
            assertEquals(page, AppNavigationPolicy.selectedIndex(route))
        }
    }

    @Test
    fun unknownOrEmptyRouteSelectsTheHomePage() {
        listOf("", "missing", "HOME", "home/detail").forEach { route ->
            val index = AppNavigationPolicy.selectedIndex(route)
            assertEquals("home", AppNavigationPolicy.routes[index])
        }
    }

    @Test
    fun mainPagerSwipeRequiresNoActiveModalOrChildPage() {
        assertTrue(AppNavigationPolicy.isMainPagerUserScrollEnabled(modalActive = false, childPageActive = false))
        assertFalse(AppNavigationPolicy.isMainPagerUserScrollEnabled(modalActive = true, childPageActive = false))
        assertFalse(AppNavigationPolicy.isMainPagerUserScrollEnabled(modalActive = false, childPageActive = true))
        assertFalse(AppNavigationPolicy.isMainPagerUserScrollEnabled(modalActive = true, childPageActive = true))
        assertFalse(
            AppNavigationPolicy.isMainPagerUserScrollEnabled(
                modalActive = false,
                childPageActive = false,
                cardGestureLocked = true,
            ),
        )
    }

    @Test
    fun cardPointerClassifierBlocksAllDirectionsWhenVerticalParentScrollDisabled() {
        val slop = 24f
        assertEquals(
            CardGestureLock.BLOCK_HORIZONTAL_PAGER,
            AppNavigationPolicy.classifyCardPointerDrag(
                totalDx = 12f,
                totalDy = -40f,
                touchSlopPx = slop,
                alreadyConsumedByChild = false,
                allowVerticalParentScroll = false,
            ),
        )
        assertEquals(
            CardGestureLock.BLOCK_HORIZONTAL_PAGER,
            AppNavigationPolicy.classifyCardPointerDrag(
                totalDx = -48f,
                totalDy = 6f,
                touchSlopPx = slop,
                alreadyConsumedByChild = false,
                allowVerticalParentScroll = false,
            ),
        )
        assertEquals(
            CardGestureLock.ALLOW_PARENT_VERTICAL_OR_CHILD,
            AppNavigationPolicy.classifyCardPointerDrag(
                totalDx = -48f,
                totalDy = 6f,
                touchSlopPx = slop,
                alreadyConsumedByChild = true,
                allowVerticalParentScroll = false,
            ),
        )
    }

    @Test
    fun cardGestureObservationIgnoresChildMainPassDownConsumptionButYieldsToInitialPass() {
        assertTrue(AppNavigationPolicy.shouldObserveCardGesture(consumedInInitialPass = false))
        assertFalse(AppNavigationPolicy.shouldObserveCardGesture(consumedInInitialPass = true))
    }

    @Test
    fun cardPointerClassifierBlocksHorizontalDragAndAllowsVerticalOrConsumedGestures() {
        val slop = 24f
        assertEquals(
            CardGestureLock.UNDECIDED,
            AppNavigationPolicy.classifyCardPointerDrag(12f, 8f, slop, alreadyConsumedByChild = false),
        )
        assertEquals(
            CardGestureLock.BLOCK_HORIZONTAL_PAGER,
            AppNavigationPolicy.classifyCardPointerDrag(-slop, 10f, slop, alreadyConsumedByChild = false),
        )
        assertEquals(
            CardGestureLock.BLOCK_HORIZONTAL_PAGER,
            AppNavigationPolicy.classifyCardPointerDrag(-40f, 10f, slop, alreadyConsumedByChild = false),
        )
        assertEquals(
            CardGestureLock.ALLOW_PARENT_VERTICAL_OR_CHILD,
            AppNavigationPolicy.classifyCardPointerDrag(12f, -slop, slop, alreadyConsumedByChild = false),
        )
        assertEquals(
            CardGestureLock.ALLOW_PARENT_VERTICAL_OR_CHILD,
            AppNavigationPolicy.classifyCardPointerDrag(12f, -38f, slop, alreadyConsumedByChild = false),
        )
        assertEquals(
            CardGestureLock.ALLOW_PARENT_VERTICAL_OR_CHILD,
            AppNavigationPolicy.classifyCardPointerDrag(60f, 0f, slop, alreadyConsumedByChild = true),
        )
    }
}
