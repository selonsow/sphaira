package com.sphaira.browser.browser

import com.sphaira.browser.filger.TabMediaStore
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TabManagerGroupTest {

    private fun newManager(): TabManager {
        val store = TabMediaStore(
            httpClientProvider = { OkHttpClient() },
            filgerServerUrlProvider = { "" },
            filterSegmentsProvider = { true },
        )
        return TabManager(mediaStore = store, onLastIncognitoClosed = {})
    }

    @Test
    fun createTabInGroupSharesGroupIdAndInsertsAdjacentToParent() {
        val tm = newManager()
        val t1 = tm.createTab(incognito = false, select = true)
        val t2 = tm.createTab(incognito = false, select = false)

        val child = tm.createTabInGroup(t1, select = false)
        assertNotNull(t1.groupId)
        assertEquals(t1.groupId, child.groupId)
        assertEquals(t1.id, tm.currentTabId)

        val ordered = tm.getTabs(incognito = false)
        assertEquals(listOf(t1.id, child.id, t2.id), ordered.map { it.id })
        assertEquals(2, tm.getGroupTabs(t1).size)
        assertEquals(1, tm.getGroupNumber(t1.groupId!!, incognito = false))
    }

    @Test
    fun closingTabDissolvesSingleTabOrphanGroupAndSelectsGroupSibling() {
        val tm = newManager()
        val parent = tm.createTab(incognito = false, select = true)
        val child1 = tm.createTabInGroup(parent, select = true)
        val child2 = tm.createTabInGroup(parent, select = false)
        val other = tm.createTab(incognito = false, select = false)

        // Closing active child1 should jump to a sibling in the same group
        val next = tm.closeTab(child1.id)
        assertEquals(parent.groupId, next.groupId)
        assertEquals(2, tm.getGroupTabs(parent).size)

        // Closing child2 leaves only parent -> orphan auto-group dissolved
        tm.closeTab(child2.id)
        assertNull(parent.groupId)
        assertTrue(tm.getTabGroups().isEmpty())
        assertEquals(listOf(parent.id, other.id), tm.getTabs(incognito = false).map { it.id })
    }

    @Test
    fun namedSafariTabGroupsSupportRenameMoveUngroupAndClose() {
        val tm = newManager()
        val regTab = tm.createTab(incognito = false, select = true)
        val (workGroup, workTab) = tm.createNamedTabGroup("Work", selectNewTab = true)

        assertEquals("Work", workGroup.name)
        assertEquals(workTab.id, tm.currentTabId)
        assertEquals(1, tm.getTabsInGroup(workGroup.id).size)
        assertEquals(1, tm.getUngroupedRegularTabs().size)

        // Rename & move a regular tab into the named group
        assertTrue(tm.renameTabGroup(workGroup.id, "Research"))
        assertEquals("Research", tm.getGroupDisplayName(workGroup.id) { "Group $it" })

        tm.moveTabToGroup(regTab.id, workGroup.id)
        assertEquals(2, tm.getTabsInGroup(workGroup.id).size)
        assertEquals(0, tm.getUngroupedRegularTabs().size)

        // Closing one tab in an explicit named group keeps the named group intact
        tm.closeTab(workTab.id)
        assertEquals(1, tm.getTabsInGroup(workGroup.id).size)
        assertEquals(1, tm.getTabGroups().size)

        // Ungrouping returns tabs to Regular without closing them
        tm.ungroupTabs(workGroup.id)
        assertTrue(tm.getTabGroups().isEmpty())
        assertEquals(1, tm.getUngroupedRegularTabs().size)
        assertNull(regTab.groupId)
    }

    @Test
    fun closingChildTabReturnsDirectlyToParentTab() {
        val tm = newManager()
        val first = tm.createTab(incognito = false, select = true)
        val parent = tm.createTab(incognito = false, select = true)
        val child = tm.createTab(incognito = false, select = true, parentTabId = parent.id)

        assertEquals(parent.id, child.parentTabId)
        assertEquals(child.id, tm.currentTabId)

        val returned = tm.closeTab(child.id)
        assertEquals(parent.id, returned.id)
        assertEquals(listOf(first.id, parent.id), tm.getAllTabs().map { it.id })
    }
}
