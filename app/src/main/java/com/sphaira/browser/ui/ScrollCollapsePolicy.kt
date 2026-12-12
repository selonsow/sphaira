package com.sphaira.browser.ui

/**
 * Pure hysteresis & anti-flicker policy for auto-collapsing the bottom Safari dock on WebView scroll.
 *
 * Eliminates bottom-of-page visual flicker by:
 * 1. Suppressing scroll callbacks while the dock animation is running or right after a WebView
 *    viewport height resize (ignoring Chromium's upward scrollY clamp when WebView grows taller).
 * 2. Requiring enough total scrollable slack so collapsing never collapses maxScroll near zero.
 * 3. Blocking new collapses when the user is already at or suddenly hits the bottom edge of content.
 */
class ScrollCollapsePolicy(
    private val collapseThresholdPx: Int,
    private val expandThresholdPx: Int,
    private val topExpandZonePx: Int,
    private val bottomGuardMarginPx: Int,
    private val minExtraSlackPx: Int,
    private val cooldownMs: Long = 320L,
    private val resizeSuppressMs: Long = 450L,
) {
    enum class Action {
        NONE,
        COLLAPSE,
        EXPAND,
    }

    private var deltaAccumulator: Int = 0
    private var lastTransitionMs: Long = Long.MIN_VALUE / 4
    private var lastResizeMs: Long = Long.MIN_VALUE / 4

    fun reset() {
        deltaAccumulator = 0
    }

    fun markTransition(nowMs: Long) {
        lastTransitionMs = nowMs
        deltaAccumulator = 0
    }

    fun markViewportResized(nowMs: Long) {
        lastResizeMs = nowMs
        deltaAccumulator = 0
    }

    fun onScroll(
        scrollY: Int,
        oldScrollY: Int,
        maxScrollY: Int,
        dockDeltaPx: Int,
        isCollapsed: Boolean,
        isAnimating: Boolean,
        canScrollDown: Boolean,
        nowMs: Long,
    ): Action {
        if (isAnimating) {
            deltaAccumulator = 0
            return Action.NONE
        }
        if (nowMs - lastResizeMs < resizeSuppressMs || nowMs - lastTransitionMs < cooldownMs) {
            deltaAccumulator = 0
            return Action.NONE
        }

        val dy = scrollY - oldScrollY
        val effectiveMaxScroll = maxOf(maxScrollY, scrollY).coerceAtLeast(0)
        val safeDockDelta = dockDeltaPx.coerceAtLeast(0)

        // Page is no longer scrollable (e.g. dynamic DOM shrink) -> safely expand
        if (effectiveMaxScroll <= topExpandZonePx) {
            deltaAccumulator = 0
            if (isCollapsed) {
                lastTransitionMs = nowMs
                return Action.EXPAND
            }
            return Action.NONE
        }

        // Reached top of page -> expand when scrolling upward or resting at top
        if (scrollY <= topExpandZonePx) {
            deltaAccumulator = 0
            if (isCollapsed && dy <= 0) {
                lastTransitionMs = nowMs
                return Action.EXPAND
            }
            return Action.NONE
        }

        if (dy == 0) return Action.NONE

        if ((dy > 0 && deltaAccumulator < 0) || (dy < 0 && deltaAccumulator > 0)) {
            deltaAccumulator = 0
        }
        deltaAccumulator += dy

        if (!isCollapsed) {
            val minScrollableHeight = (safeDockDelta * 2) + minExtraSlackPx
            val remainingScroll = (effectiveMaxScroll - scrollY).coerceAtLeast(0)
            val bottomGuard = safeDockDelta + bottomGuardMarginPx

            if (deltaAccumulator >= collapseThresholdPx) {
                deltaAccumulator = 0
                if (canScrollDown && effectiveMaxScroll >= minScrollableHeight && remainingScroll > bottomGuard) {
                    lastTransitionMs = nowMs
                    return Action.COLLAPSE
                }
            }
        } else {
            if (deltaAccumulator <= -expandThresholdPx) {
                deltaAccumulator = 0
                lastTransitionMs = nowMs
                return Action.EXPAND
            }
        }

        return Action.NONE
    }
}
