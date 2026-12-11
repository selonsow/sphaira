package com.sphaira.browser.browser

import android.os.Bundle
import android.webkit.WebView
import com.sphaira.browser.data.PrivacyCleaner
import com.sphaira.browser.filger.TabMediaStore
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

class BrowserTab(
    val id: String = UUID.randomUUID().toString().take(8),
    val isIncognito: Boolean = false,
) {
    var title: String = if (isIncognito) "Incognito" else "Tab Baru"
    var url: String = ""
    var isHome: Boolean = true
    var progress: Int = 0
    var isLoading: Boolean = false
    var desktopMode: Boolean = false
    var webView: WebView? = null
    var savedState: Bundle? = null

    val blockedCount = AtomicInteger(0)
    val blockedDomains = ConcurrentHashMap<String, AtomicInteger>()

    fun recordBlocked(host: String) {
        blockedCount.incrementAndGet()
        if (host.isNotBlank()) {
            blockedDomains.getOrPut(host) { AtomicInteger(0) }.incrementAndGet()
        }
    }

    fun resetPageStats() {
        blockedCount.set(0)
        blockedDomains.clear()
    }

    fun blockedDomainSummary(): List<Pair<String, Int>> =
        blockedDomains.entries
            .map { it.key to it.value.get() }
            .sortedByDescending { it.second }
            .take(12)

    fun hibernate() {
        val wv = webView ?: return
        val bundle = Bundle()
        runCatching { wv.saveState(bundle) }
        savedState = bundle
        destroyWebView()
    }

    fun destroyWebView() {
        val wv = webView ?: return
        webView = null
        runCatching {
            wv.stopLoading()
            (wv.parent as? android.view.ViewGroup)?.removeView(wv)
            wv.onPause()
            wv.destroy()
        }
    }
}

class TabManager(
    private val mediaStore: TabMediaStore,
    private val onLastIncognitoClosed: () -> Unit,
) {
    private val tabs = mutableListOf<BrowserTab>()
    var currentTabId: String? = null
        private set

    val activeTab: BrowserTab?
        get() = tabs.firstOrNull { it.id == currentTabId } ?: tabs.firstOrNull()

    fun getTabs(incognito: Boolean): List<BrowserTab> = tabs.filter { it.isIncognito == incognito }
    fun getAllTabs(): List<BrowserTab> = tabs.toList()
    fun hasIncognitoTabs(): Boolean = tabs.any { it.isIncognito }
    fun regularCount(): Int = tabs.count { !it.isIncognito }
    fun incognitoCount(): Int = tabs.count { it.isIncognito }

    fun createTab(incognito: Boolean = false, select: Boolean = true): BrowserTab {
        val tab = BrowserTab(isIncognito = incognito)
        tabs.add(tab)
        if (select) currentTabId = tab.id
        return tab
    }

    fun selectTab(tabId: String): BrowserTab? {
        val target = tabs.firstOrNull { it.id == tabId } ?: return null
        currentTabId = target.id
        return target
    }

    fun closeTab(tabId: String): BrowserTab {
        val idx = tabs.indexOfFirst { it.id == tabId }
        if (idx >= 0) {
            val removed = tabs.removeAt(idx)
            removed.destroyWebView()
            mediaStore.removeTab(removed.id)
            if (removed.isIncognito && !hasIncognitoTabs()) {
                PrivacyCleaner.wipeIncognitoProfile()
                onLastIncognitoClosed()
            }
            if (currentTabId == tabId) {
                val sameGroup = tabs.firstOrNull { it.isIncognito == removed.isIncognito }
                currentTabId = sameGroup?.id ?: tabs.lastOrNull()?.id
            }
        }
        return activeTab ?: createTab(incognito = false, select = true)
    }

    fun closeAllTabs(incognito: Boolean): BrowserTab {
        val toRemove = tabs.filter { it.isIncognito == incognito }
        for (t in toRemove) {
            t.destroyWebView()
            mediaStore.removeTab(t.id)
            tabs.remove(t)
        }
        if (incognito) {
            PrivacyCleaner.wipeIncognitoProfile()
            onLastIncognitoClosed()
        }
        val fallback = tabs.firstOrNull { !it.isIncognito } ?: createTab(incognito = false, select = true)
        currentTabId = fallback.id
        return fallback
    }

    fun hibernateBackgroundTabs() {
        val activeId = currentTabId
        for (t in tabs) {
            if (t.id != activeId && t.webView != null) {
                t.hibernate()
            }
        }
    }

    fun destroyAll() {
        for (t in tabs) {
            t.destroyWebView()
            mediaStore.removeTab(t.id)
        }
        tabs.clear()
        PrivacyCleaner.wipeIncognitoProfile()
    }
}
