package com.sphaira.browser.browser

import android.content.Context
import android.webkit.WebView

/**
 * Thin WebView subclass exposing exact Chromium vertical scroll geometry and viewport height
 * resize callbacks so the Safari bottom dock collapses and expands without bottom-of-page flicker.
 */
class SphairaWebView(context: Context) : WebView(context) {

    var onViewportHeightChanged: ((oldHeight: Int, newHeight: Int) -> Unit)? = null

    val maxVerticalScrollPx: Int
        get() = (computeVerticalScrollRange() - computeVerticalScrollExtent()).coerceAtLeast(0)

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (oldh > 0 && h != oldh) {
            onViewportHeightChanged?.invoke(oldh, h)
        }
    }
}
