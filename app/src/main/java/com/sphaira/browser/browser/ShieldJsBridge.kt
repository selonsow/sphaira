package com.sphaira.browser.browser

import android.webkit.JavascriptInterface
import com.sphaira.browser.data.BrowserRepository
import com.sphaira.browser.data.PrefsManager
import com.sphaira.browser.shield.ResourceType
import com.sphaira.browser.shield.ShieldEngine

/**
 * Read-only synchronous bridge exposed to document_start shield_scriptlets.js so blocked
 * fetch() (including mode: "no-cors"), XMLHttpRequest, and sendBeacon() calls reject
 * immediately with TypeError("Failed to fetch") — matching Brave/uBlock Origin's
 * net::ERR_BLOCKED_BY_CLIENT behavior even within Android WebView's API limitations.
 */
class ShieldJsBridge(
    private val tab: BrowserTab,
    private val prefs: PrefsManager,
    private val repository: BrowserRepository,
    private val shieldEngine: ShieldEngine,
    private val onBlocked: (BrowserTab) -> Unit,
) {
    @JavascriptInterface
    fun isDesktopMode(): Boolean = tab.desktopMode

    @JavascriptInterface
    fun shouldBlockUrl(targetUrl: String?, pageUrl: String?, resourceHint: String?): Boolean {
        val reqUrl = targetUrl?.trim().orEmpty()
        if (!reqUrl.startsWith("http://") && !reqUrl.startsWith("https://")) return false

        val effectivePage = pageUrl?.trim().orEmpty().ifBlank { tab.url }
        val pageHost = UrlUtils.extractHost(effectivePage)
        val siteCfg = repository.getSiteShieldSync(pageHost, prefs)
        if (!siteCfg.shieldsEnabled || !siteCfg.blockAds) return false

        val resType = when (resourceHint?.lowercase()) {
            "script" -> ResourceType.SCRIPT
            "image" -> ResourceType.IMAGE
            "xhr", "fetch" -> ResourceType.XHR
            else -> ResourceType.inferFromUrl(reqUrl, isMainFrame = false)
        }

        val blocked = shieldEngine.shouldBlock(
            requestUrl = reqUrl,
            pageUrl = effectivePage,
            resourceType = resType,
            shieldsEnabled = siteCfg.shieldsEnabled,
            blockAds = siteCfg.blockAds,
            mode = prefs.shieldMode,
        )
        if (blocked) {
            tab.recordBlocked(UrlUtils.extractHost(reqUrl))
            prefs.incrementBlockedCount(1L)
            onBlocked(tab)
        }
        return blocked
    }
}
