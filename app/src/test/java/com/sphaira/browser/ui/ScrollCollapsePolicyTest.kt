package com.sphaira.browser.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class ScrollCollapsePolicyTest {

    private fun newPolicy(): ScrollCollapsePolicy = ScrollCollapsePolicy(
        collapseThresholdPx = 72,
        expandThresholdPx = 54,
        topExpandZonePx = 18,
        bottomGuardMarginPx = 84,
        minExtraSlackPx = 192,
        cooldownMs = 320L,
        resizeSuppressMs = 450L,
    )

    @Test
    fun midPageDownwardScroll_collapsesCleanly() {
        val policy = newPolicy()
        val first = policy.onScroll(
            scrollY = 40,
            oldScrollY = 0,
            maxScrollY = 4000,
            dockDeltaPx = 220,
            isCollapsed = false,
            isAnimating = false,
            canScrollDown = true,
            nowMs = 1000L,
        )
        assertEquals(ScrollCollapsePolicy.Action.NONE, first)

        val second = policy.onScroll(
            scrollY = 100,
            oldScrollY = 40,
            maxScrollY = 4000,
            dockDeltaPx = 220,
            isCollapsed = false,
            isAnimating = false,
            canScrollDown = true,
            nowMs = 1016L,
        )
        assertEquals(ScrollCollapsePolicy.Action.COLLAPSE, second)
    }

    @Test
    fun shortPage_neverCollapsesToAvoidOscillationLoop() {
        val policy = newPolicy()
        // dockDelta=220 => minScrollableHeight = 440 + 192 = 632; page only has 450px scroll range
        val action = policy.onScroll(
            scrollY = 180,
            oldScrollY = 0,
            maxScrollY = 450,
            dockDeltaPx = 220,
            isCollapsed = false,
            isAnimating = false,
            canScrollDown = true,
            nowMs = 1000L,
        )
        assertEquals(ScrollCollapsePolicy.Action.NONE, action)
    }

    @Test
    fun suddenArrivalAtBottomEdge_doesNotStartCollapse() {
        val policy = newPolicy()
        // Long page (4000px), but user is already within bottomGuard (220 + 84 = 304px) of bottom
        val nearBottom = policy.onScroll(
            scrollY = 3850,
            oldScrollY = 3700,
            maxScrollY = 4000,
            dockDeltaPx = 220,
            isCollapsed = false,
            isAnimating = false,
            canScrollDown = true,
            nowMs = 1000L,
        )
        assertEquals(ScrollCollapsePolicy.Action.NONE, nearBottom)

        // Exact bottom edge (canScrollDown = false)
        val atBottom = policy.onScroll(
            scrollY = 4000,
            oldScrollY = 3850,
            maxScrollY = 4000,
            dockDeltaPx = 220,
            isCollapsed = false,
            isAnimating = false,
            canScrollDown = false,
            nowMs = 1050L,
        )
        assertEquals(ScrollCollapsePolicy.Action.NONE, atBottom)
    }

    @Test
    fun viewportResizeClampBounce_isSuppressedAfterCollapse() {
        val policy = newPolicy()
        // Trigger collapse at t=1000
        val collapse = policy.onScroll(
            scrollY = 300,
            oldScrollY = 200,
            maxScrollY = 4000,
            dockDeltaPx = 220,
            isCollapsed = false,
            isAnimating = false,
            canScrollDown = true,
            nowMs = 1000L,
        )
        assertEquals(ScrollCollapsePolicy.Action.COLLAPSE, collapse)

        // WebView resizes taller at t=1016
        policy.markViewportResized(1016L)

        // Chromium clamps scrollY upward by -220px at t=1280 (past old 320ms start window, within resizeSuppressMs)
        val clampCallback = policy.onScroll(
            scrollY = 3560,
            oldScrollY = 3780,
            maxScrollY = 3780,
            dockDeltaPx = 220,
            isCollapsed = true,
            isAnimating = false,
            canScrollDown = false,
            nowMs = 1280L,
        )
        assertEquals(ScrollCollapsePolicy.Action.NONE, clampCallback)

        // Later genuine user upward scroll at t=1600 expands cleanly
        val userUp = policy.onScroll(
            scrollY = 3480,
            oldScrollY = 3560,
            maxScrollY = 3780,
            dockDeltaPx = 220,
            isCollapsed = true,
            isAnimating = false,
            canScrollDown = true,
            nowMs = 1600L,
        )
        assertEquals(ScrollCollapsePolicy.Action.EXPAND, userUp)
    }

    @Test
    fun callbacksDuringAnimation_areIgnored() {
        val policy = newPolicy()
        val action = policy.onScroll(
            scrollY = 0,
            oldScrollY = 200,
            maxScrollY = 4000,
            dockDeltaPx = 220,
            isCollapsed = true,
            isAnimating = true,
            canScrollDown = true,
            nowMs = 2000L,
        )
        assertEquals(ScrollCollapsePolicy.Action.NONE, action)
    }

    @Test
    fun reachingTopOrNonScrollableDomShrink_expandsSafely() {
        val policy = newPolicy()
        val atTop = policy.onScroll(
            scrollY = 8,
            oldScrollY = 40,
            maxScrollY = 3000,
            dockDeltaPx = 220,
            isCollapsed = true,
            isAnimating = false,
            canScrollDown = true,
            nowMs = 2000L,
        )
        assertEquals(ScrollCollapsePolicy.Action.EXPAND, atTop)

        val domShrink = policy.onScroll(
            scrollY = 0,
            oldScrollY = 0,
            maxScrollY = 0,
            dockDeltaPx = 220,
            isCollapsed = true,
            isAnimating = false,
            canScrollDown = false,
            nowMs = 3000L,
        )
        assertEquals(ScrollCollapsePolicy.Action.EXPAND, domShrink)
    }

    @Test
    fun transientZeroMaxScrollWhileScrolledDown_doesNotFalselyExpand() {
        val policy = newPolicy()
        val action = policy.onScroll(
            scrollY = 900,
            oldScrollY = 880,
            maxScrollY = 0,
            dockDeltaPx = 220,
            isCollapsed = true,
            isAnimating = false,
            canScrollDown = false,
            nowMs = 2000L,
        )
        assertEquals(ScrollCollapsePolicy.Action.NONE, action)
    }
}
