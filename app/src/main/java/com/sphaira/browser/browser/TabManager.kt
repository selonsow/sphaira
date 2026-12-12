package com.sphaira.browser.browser

import android.graphics.Bitmap
import android.os.Bundle
import android.webkit.WebView
import com.sphaira.browser.data.PrivacyCleaner
import com.sphaira.browser.filger.TabMediaStore
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

data class TabGroupInfo(
    val id: String,
    var name: String,
    val isIncognito: Boolean = false,
    var isExplicit: Boolean = false,
)

class BrowserTab(
    val id: String = UUID.randomUUID().toString().take(8),
    val isIncognito: Boolean = false,
    var groupId: String? = null,
    var parentTabId: String? = null,
) {
    var title: String = ""
    var url: String = ""
    var isHome: Boolean = true
    var progress: Int = 0
    var isLoading: Boolean = false
    var desktopMode: Boolean = false
    var webView: WebView? = null
    var savedState: Bundle? = null
    var favicon: Bitmap? = null
    var thumbnail: Bitmap? = null
        private set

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

    fun updateThumbnail(bitmap: Bitmap?) {
        val prev = thumbnail
        if (prev === bitmap) return
        thumbnail = bitmap
        if (prev != null && !prev.isRecycled) {
            prev.recycle()
        }
    }

    fun recycleThumbnail() {
        val prev = thumbnail
        thumbnail = null
        if (prev != null && !prev.isRecycled) {
            prev.recycle()
        }
    }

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
    private val groups = LinkedHashMap<String, TabGroupInfo>()
    private var nextGroupSeq = 1

    var currentTabId: String? = null
        private set

    val activeTab: BrowserTab?
        get() = tabs.firstOrNull { it.id == currentTabId } ?: tabs.firstOrNull()

    fun getTabs(incognito: Boolean): List<BrowserTab> = tabs.filter { it.isIncognito == incognito }
    fun getUngroupedRegularTabs(): List<BrowserTab> = tabs.filter { !it.isIncognito && it.groupId == null }
    fun getTabsInGroup(groupId: String): List<BrowserTab> = tabs.filter { it.groupId == groupId }
    fun getAllTabs(): List<BrowserTab> = tabs.toList()
    fun hasTab(tabId: String): Boolean = tabs.any { it.id == tabId }
    fun hasIncognitoTabs(): Boolean = tabs.any { it.isIncognito }
    fun regularCount(): Int = tabs.count { !it.isIncognito }
    fun ungroupedRegularCount(): Int = tabs.count { !it.isIncognito && it.groupId == null }
    fun incognitoCount(): Int = tabs.count { it.isIncognito }

    fun getTabGroups(incognito: Boolean = false): List<TabGroupInfo> =
        groups.values.filter { it.isIncognito == incognito }

    fun getGroup(groupId: String): TabGroupInfo? = groups[groupId]

    fun getGroupDisplayName(groupId: String, defaultFormatter: (Int) -> String): String {
        val info = groups[groupId]
        if (info != null && info.name.isNotBlank()) return info.name
        return defaultFormatter(getGroupNumber(groupId, info?.isIncognito ?: false))
    }

    fun createTab(
        incognito: Boolean = false,
        select: Boolean = true,
        groupId: String? = null,
        parentTabId: String? = null,
    ): BrowserTab {
        val validGroupId = if (groupId != null && groups.containsKey(groupId)) groupId else null
        val tab = BrowserTab(
            isIncognito = incognito,
            groupId = validGroupId,
            parentTabId = parentTabId,
        )
        if (validGroupId != null) {
            val lastIdx = tabs.indexOfLast { it.groupId == validGroupId && it.isIncognito == incognito }
            if (lastIdx >= 0 && lastIdx + 1 <= tabs.size) {
                tabs.add(lastIdx + 1, tab)
            } else {
                tabs.add(tab)
            }
        } else {
            tabs.add(tab)
        }
        if (select) currentTabId = tab.id
        return tab
    }

    /**
     * Creates a named Safari Tab Group (explicitly created by the user) with an initial tab.
     */
    fun createNamedTabGroup(name: String, selectNewTab: Boolean = true): Pair<TabGroupInfo, BrowserTab> {
        val gid = UUID.randomUUID().toString().take(8)
        val trimmed = name.trim()
        val info = TabGroupInfo(
            id = gid,
            name = trimmed,
            isIncognito = false,
            isExplicit = true,
        )
        groups[gid] = info
        nextGroupSeq++
        val tab = createTab(incognito = false, select = selectNewTab, groupId = gid)
        return info to tab
    }

    fun renameTabGroup(groupId: String, newName: String): Boolean {
        val info = groups[groupId] ?: return false
        val trimmed = newName.trim()
        if (trimmed.isBlank()) return false
        info.name = trimmed
        info.isExplicit = true
        return true
    }

    fun moveTabToGroup(tabId: String, targetGroupId: String?) {
        val tab = tabs.firstOrNull { it.id == tabId } ?: return
        if (tab.isIncognito) return
        val oldGroupId = tab.groupId
        if (oldGroupId == targetGroupId) return
        if (targetGroupId != null && !groups.containsKey(targetGroupId)) return

        tab.groupId = targetGroupId
        if (oldGroupId != null) {
            cleanupGroupIfNeeded(oldGroupId, incognito = false)
        }
    }

    /**
     * Dissolves a group and moves all its tabs back to Regular Tabs without closing them.
     */
    fun ungroupTabs(groupId: String) {
        tabs.filter { it.groupId == groupId }.forEach { it.groupId = null }
        groups.remove(groupId)
    }

    /**
     * Closes every tab inside [groupId] and removes the group itself.
     */
    fun closeTabGroup(groupId: String): BrowserTab {
        val toRemove = tabs.filter { it.groupId == groupId }
        val wasActiveInGroup = toRemove.any { it.id == currentTabId }
        for (t in toRemove) {
            t.destroyWebView()
            t.recycleThumbnail()
            mediaStore.removeTab(t.id)
            tabs.remove(t)
        }
        groups.remove(groupId)
        if (wasActiveInGroup || activeTab == null) {
            val fallback = tabs.firstOrNull { !it.isIncognito } ?: createTab(incognito = false, select = true)
            currentTabId = fallback.id
        }
        return activeTab ?: createTab(incognito = false, select = true)
    }

    /**
     * Opens a new tab grouped together with [parentTab], assigning a shared groupId
     * if [parentTab] was not yet part of a group, and placing it next to the group's tabs.
     */
    fun createTabInGroup(
        parentTab: BrowserTab,
        select: Boolean = false,
        defaultName: String = "",
    ): BrowserTab {
        val gid = parentTab.groupId ?: UUID.randomUUID().toString().take(8).also { newId ->
            parentTab.groupId = newId
            groups[newId] = TabGroupInfo(
                id = newId,
                name = defaultName.trim(),
                isIncognito = parentTab.isIncognito,
                isExplicit = false,
            )
            nextGroupSeq++
        }
        if (!groups.containsKey(gid)) {
            groups[gid] = TabGroupInfo(
                id = gid,
                name = defaultName.trim(),
                isIncognito = parentTab.isIncognito,
                isExplicit = false,
            )
        }
        val child = BrowserTab(
            isIncognito = parentTab.isIncognito,
            groupId = gid,
            parentTabId = parentTab.id,
        )
        val lastGroupIdx = tabs.indexOfLast { it.groupId == gid && it.isIncognito == parentTab.isIncognito }
        if (lastGroupIdx >= 0 && lastGroupIdx + 1 <= tabs.size) {
            tabs.add(lastGroupIdx + 1, child)
        } else {
            tabs.add(child)
        }
        if (select) currentTabId = child.id
        return child
    }

    fun getGroupTabs(tab: BrowserTab): List<BrowserTab> {
        val gid = tab.groupId ?: return listOf(tab)
        return tabs.filter { it.isIncognito == tab.isIncognito && it.groupId == gid }
    }

    fun getGroupNumber(groupId: String, incognito: Boolean): Int {
        val orderedGroups = groups.values
            .filter { it.isIncognito == incognito }
            .map { it.id }
            .ifEmpty {
                tabs.filter { it.isIncognito == incognito && it.groupId != null }
                    .mapNotNull { it.groupId }
                    .distinct()
            }
        val idx = orderedGroups.indexOf(groupId)
        return if (idx >= 0) idx + 1 else 1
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
            val removedGroupId = removed.groupId
            removed.destroyWebView()
            removed.recycleThumbnail()
            mediaStore.removeTab(removed.id)

            if (removedGroupId != null) {
                cleanupGroupIfNeeded(removedGroupId, removed.isIncognito)
            }

            if (removed.isIncognito && !hasIncognitoTabs()) {
                PrivacyCleaner.wipeIncognitoProfile()
                onLastIncognitoClosed()
            }
            if (currentTabId == tabId) {
                val parentTab = removed.parentTabId?.let { pid ->
                    tabs.firstOrNull { it.id == pid }
                }
                val sameTabGroup = if (removedGroupId != null) {
                    tabs.firstOrNull { it.isIncognito == removed.isIncognito && it.groupId == removedGroupId }
                } else null
                val sameMode = tabs.firstOrNull { it.isIncognito == removed.isIncognito }
                currentTabId = parentTab?.id ?: sameTabGroup?.id ?: sameMode?.id ?: tabs.lastOrNull()?.id
            }
        }
        return activeTab ?: createTab(incognito = false, select = true)
    }

    fun closeAllUngroupedRegular(): BrowserTab {
        val toRemove = tabs.filter { !it.isIncognito && it.groupId == null }
        for (t in toRemove) {
            t.destroyWebView()
            t.recycleThumbnail()
            mediaStore.removeTab(t.id)
            tabs.remove(t)
        }
        val fallback = tabs.firstOrNull { !it.isIncognito } ?: createTab(incognito = false, select = true)
        currentTabId = fallback.id
        return fallback
    }

    fun closeAllTabs(incognito: Boolean): BrowserTab {
        val toRemove = tabs.filter { it.isIncognito == incognito }
        for (t in toRemove) {
            t.destroyWebView()
            t.recycleThumbnail()
            mediaStore.removeTab(t.id)
            tabs.remove(t)
        }
        val groupIdsToRemove = groups.values.filter { it.isIncognito == incognito }.map { it.id }
        groupIdsToRemove.forEach { groups.remove(it) }
        if (incognito) {
            PrivacyCleaner.wipeIncognitoProfile()
            onLastIncognitoClosed()
        }
        val fallback = tabs.firstOrNull { !it.isIncognito } ?: createTab(incognito = false, select = true)
        currentTabId = fallback.id
        return fallback
    }

    private fun cleanupGroupIfNeeded(groupId: String, incognito: Boolean) {
        val remaining = tabs.filter { it.groupId == groupId && it.isIncognito == incognito }
        val info = groups[groupId]
        when {
            remaining.isEmpty() -> groups.remove(groupId)
            remaining.size == 1 && (info == null || !info.isExplicit) -> {
                // Auto-created link groups dissolve back to regular tab when only 1 tab remains
                remaining[0].groupId = null
                groups.remove(groupId)
            }
        }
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
            t.recycleThumbnail()
            mediaStore.removeTab(t.id)
        }
        tabs.clear()
        groups.clear()
        PrivacyCleaner.wipeIncognitoProfile()
    }
}
