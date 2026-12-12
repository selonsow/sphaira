package com.sphaira.browser.ui

import android.app.Dialog
import android.content.Context
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.ImageView
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.RecyclerView
import com.sphaira.browser.R
import com.sphaira.browser.browser.BrowserTab
import com.sphaira.browser.browser.TabGroupInfo
import com.sphaira.browser.browser.TabManager
import com.sphaira.browser.browser.UrlUtils
import com.sphaira.browser.data.FaviconManager
import com.sphaira.browser.databinding.ItemTabCardBinding
import com.sphaira.browser.databinding.ItemTabGroupCardBinding
import com.sphaira.browser.databinding.SheetTabsBinding
import kotlin.math.abs

/**
 * Full-Screen Safari Tab Overview with 2x2 Visual Tab Group Folder Cards:
 * - Regular Tabs grid displays both Single Tab previews and 2x2 Tab Group Folder cards side-by-side
 * - Tapping a 2x2 Group Folder card opens the floating TabGroupDialog popup right over the grid
 * - Private space stays strictly icon-only with zero tab count exposed
 * - Swipe left/right to dismiss single tabs; long-press single tabs to Move to Tab Group
 */
class TabSwitcherBottomSheet(
    private val context: Context,
    private val tabManager: TabManager,
    private val faviconManager: FaviconManager,
    private val isIncognitoLocked: Boolean,
    private val onSelectTab: (String) -> Unit,
    private val onCloseTab: (String) -> Unit,
    private val onNewTab: (incognito: Boolean, groupId: String?) -> Unit,
    private val onCloseAll: (space: TabSpace) -> Unit,
    private val onGroupsMutated: () -> Unit,
    private val onRequestIncognitoUnlock: () -> Unit,
) {
    private sealed class GridEntry {
        data class SingleTab(val tab: BrowserTab) : GridEntry()
        data class GroupFolder(val group: TabGroupInfo, val tabs: List<BrowserTab>) : GridEntry()
    }

    fun show() {
        val dialog = Dialog(context, android.R.style.Theme_DeviceDefault_NoActionBar)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val binding = SheetTabsBinding.inflate(LayoutInflater.from(context))
        dialog.setContentView(binding.root)

        dialog.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            setWindowAnimations(R.style.SphairaAnimTabOverview)
            @Suppress("DEPRECATION")
            statusBarColor = Color.TRANSPARENT
            @Suppress("DEPRECATION")
            navigationBarColor = Color.TRANSPARENT
        }

        val baseTopPad = binding.tabOverviewTopBar.paddingTop
        val baseBotPad = binding.tabOverviewBottomBar.paddingBottom
        val baseRvTop = binding.rvTabs.paddingTop
        val baseRvBot = binding.rvTabs.paddingBottom
        ViewCompat.setOnApplyWindowInsetsListener(binding.tabOverviewRoot) { _, insets ->
            val sys = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            binding.tabOverviewTopBar.setPadding(
                binding.tabOverviewTopBar.paddingLeft,
                baseTopPad + sys.top,
                binding.tabOverviewTopBar.paddingRight,
                binding.tabOverviewTopBar.paddingBottom,
            )
            binding.tabOverviewBottomBar.setPadding(
                binding.tabOverviewBottomBar.paddingLeft,
                binding.tabOverviewBottomBar.paddingTop,
                binding.tabOverviewBottomBar.paddingRight,
                baseBotPad + sys.bottom,
            )
            binding.rvTabs.setPadding(
                binding.rvTabs.paddingLeft,
                baseRvTop + sys.top,
                binding.rvTabs.paddingRight,
                baseRvBot + sys.bottom,
            )
            insets
        }

        var showingIncognito = tabManager.activeTab?.isIncognito == true && !isIncognitoLocked
        lateinit var refreshNow: (Boolean) -> Unit

        fun openGroupModal(groupId: String) {
            TabGroupDialog.show(
                context = context,
                tabManager = tabManager,
                faviconManager = faviconManager,
                groupId = groupId,
                onSelectTab = { tabId ->
                    dialog.dismiss()
                    onSelectTab(tabId)
                },
                onCloseTab = { tabId ->
                    onCloseTab(tabId)
                },
                onAddTabToGroup = { gid ->
                    dialog.dismiss()
                    onNewTab(false, gid)
                },
                onMutated = {
                    onGroupsMutated()
                    refreshNow(false)
                },
            )
        }

        fun openGroupsSheet() {
            val currentSpace: TabSpace = if (showingIncognito) TabSpace.Private else TabSpace.Regular
            SafariTabGroupsSheet.show(
                context = context,
                tabManager = tabManager,
                currentSpace = currentSpace,
                isIncognitoLocked = isIncognitoLocked,
                onSelectSpace = { space ->
                    when (space) {
                        is TabSpace.Regular -> {
                            val changed = showingIncognito
                            showingIncognito = false
                            refreshNow(changed)
                        }
                        is TabSpace.Private -> {
                            if (isIncognitoLocked && tabManager.hasIncognitoTabs()) {
                                dialog.dismiss()
                                onRequestIncognitoUnlock()
                            } else {
                                val changed = !showingIncognito
                                showingIncognito = true
                                refreshNow(changed)
                            }
                        }
                        is TabSpace.Group -> {
                            showingIncognito = false
                            refreshNow(false)
                            openGroupModal(space.groupId)
                        }
                    }
                },
                onCreateGroup = { name ->
                    val (group, _) = tabManager.createNamedTabGroup(name, selectNewTab = true)
                    onGroupsMutated()
                    showingIncognito = false
                    refreshNow(false)
                    openGroupModal(group.id)
                },
                onRenameGroup = { gid, newName ->
                    tabManager.renameTabGroup(gid, newName)
                    onGroupsMutated()
                    refreshNow(false)
                },
                onUngroup = { gid ->
                    tabManager.ungroupTabs(gid)
                    onGroupsMutated()
                    refreshNow(false)
                },
                onCloseGroup = { gid ->
                    tabManager.closeTabGroup(gid)
                    onGroupsMutated()
                    refreshNow(false)
                },
            )
        }

        fun showSingleTabMenu(tab: BrowserTab) {
            if (tab.isIncognito) return
            val opts = mutableListOf<SphairaDialog.ActionOption>()
            opts.add(
                SphairaDialog.ActionOption(context.getString(R.string.tab_group_move_to)) {
                    val moveOpts = mutableListOf<SphairaDialog.ActionOption>()
                    for (g in tabManager.getTabGroups(incognito = false)) {
                        val gTabs = tabManager.getTabsInGroup(g.id)
                        val gName = g.name.ifBlank { context.getString(R.string.tab_group_tab_count, gTabs.size) }
                        moveOpts.add(
                            SphairaDialog.ActionOption(gName) {
                                tabManager.moveTabToGroup(tab.id, g.id)
                                onGroupsMutated()
                                refreshNow(false)
                            }
                        )
                    }
                    moveOpts.add(
                        SphairaDialog.ActionOption(
                            label = "+ ${context.getString(R.string.tab_group_new)}",
                            accent = true,
                        ) {
                            SafariTabGroupsSheet.promptCreateGroup(context) { name ->
                                val (group, placeholder) = tabManager.createNamedTabGroup(name, selectNewTab = false)
                                tabManager.moveTabToGroup(tab.id, group.id)
                                tabManager.closeTab(placeholder.id)
                                onGroupsMutated()
                                refreshNow(false)
                            }
                        }
                    )
                    SphairaDialog.showActionList(
                        context = context,
                        title = context.getString(R.string.tab_group_move_to),
                        options = moveOpts,
                    )
                }
            )
            opts.add(
                SphairaDialog.ActionOption(
                    label = context.getString(R.string.close_tab_desc),
                    destructive = true,
                ) {
                    onCloseTab(tab.id)
                    refreshNow(false)
                }
            )
            SphairaDialog.showActionList(
                context = context,
                title = tab.title.ifBlank { UrlUtils.displayHost(tab.url).ifBlank { context.getString(R.string.tab_new_title) } },
                options = opts,
            )
        }

        val adapter = OverviewGridAdapter(
            faviconManager = faviconManager,
            onClickTab = { tabId ->
                dialog.dismiss()
                onSelectTab(tabId)
            },
            onLongClickTab = { tab -> showSingleTabMenu(tab) },
            onCloseTab = { tabId ->
                onCloseTab(tabId)
                if (showingIncognito && tabManager.getTabs(true).isEmpty()) {
                    showingIncognito = false
                }
                refreshNow(false)
            },
            onClickGroup = { groupId -> openGroupModal(groupId) },
            onMoreGroup = { group, tabs ->
                val title = group.name.ifBlank { context.getString(R.string.tab_group_tab_count, tabs.size) }
                SafariTabGroupsSheet.showGroupActions(
                    context = context,
                    groupId = group.id,
                    currentName = title,
                    onRename = { gid, newName ->
                        tabManager.renameTabGroup(gid, newName)
                        onGroupsMutated()
                        refreshNow(false)
                    },
                    onUngroup = { gid ->
                        tabManager.ungroupTabs(gid)
                        onGroupsMutated()
                        refreshNow(false)
                    },
                    onCloseGroup = { gid ->
                        tabManager.closeTabGroup(gid)
                        onGroupsMutated()
                        refreshNow(false)
                    },
                )
            },
        )

        binding.rvTabs.layoutManager = GridLayoutManager(context, 2)
        binding.rvTabs.adapter = adapter

        // Smooth swipe left/right to dismiss single tab cards (group folders protected from accidental swipe wipe)
        val swipeCallback = object : ItemTouchHelper.SimpleCallback(
            0,
            ItemTouchHelper.LEFT or ItemTouchHelper.RIGHT,
        ) {
            override fun getSwipeDirs(recyclerView: RecyclerView, viewHolder: RecyclerView.ViewHolder): Int {
                val entry = adapter.getEntryAt(viewHolder.bindingAdapterPosition)
                return if (entry is GridEntry.SingleTab) super.getSwipeDirs(recyclerView, viewHolder) else 0
            }

            override fun onMove(
                recyclerView: RecyclerView,
                viewHolder: RecyclerView.ViewHolder,
                target: RecyclerView.ViewHolder,
            ): Boolean = false

            override fun onSwiped(viewHolder: RecyclerView.ViewHolder, direction: Int) {
                val entry = adapter.getEntryAt(viewHolder.bindingAdapterPosition) as? GridEntry.SingleTab ?: return
                onCloseTab(entry.tab.id)
                if (showingIncognito && tabManager.getTabs(true).isEmpty()) {
                    showingIncognito = false
                }
                refreshNow(false)
            }

            override fun onChildDraw(
                c: Canvas,
                recyclerView: RecyclerView,
                viewHolder: RecyclerView.ViewHolder,
                dX: Float,
                dY: Float,
                actionState: Int,
                isCurrentlyActive: Boolean,
            ) {
                if (actionState == ItemTouchHelper.ACTION_STATE_SWIPE) {
                    val width = viewHolder.itemView.width.coerceAtLeast(1).toFloat()
                    val ratio = (abs(dX) / width).coerceIn(0f, 1f)
                    viewHolder.itemView.alpha = (1f - ratio * 0.85f).coerceIn(0.15f, 1f)
                    val scale = 1f - ratio * 0.06f
                    viewHolder.itemView.scaleX = scale
                    viewHolder.itemView.scaleY = scale
                }
                super.onChildDraw(c, recyclerView, viewHolder, dX, dY, actionState, isCurrentlyActive)
            }

            override fun clearView(recyclerView: RecyclerView, viewHolder: RecyclerView.ViewHolder) {
                super.clearView(recyclerView, viewHolder)
                viewHolder.itemView.alpha = 1f
                viewHolder.itemView.scaleX = 1f
                viewHolder.itemView.scaleY = 1f
            }
        }
        ItemTouchHelper(swipeCallback).attachToRecyclerView(binding.rvTabs)

        refreshNow = { animate ->
            refresh(dialog.window, binding, adapter, showingIncognito, animate)
        }

        binding.btnOpenTabGroups.setOnClickListener { openGroupsSheet() }
        binding.tabSpaceTitleRow.setOnClickListener { openGroupsSheet() }

        binding.btnTabGroupRegular.setOnClickListener {
            if (showingIncognito) {
                showingIncognito = false
                refreshNow(true)
            }
        }

        binding.btnTabGroupIncognito.setOnClickListener {
            if (isIncognitoLocked && tabManager.hasIncognitoTabs()) {
                dialog.dismiss()
                onRequestIncognitoUnlock()
                return@setOnClickListener
            }
            if (!showingIncognito) {
                showingIncognito = true
                refreshNow(true)
            }
        }

        binding.btnNewTab.setOnClickListener {
            dialog.dismiss()
            onNewTab(showingIncognito, null)
        }

        binding.btnTabOverviewDone.setOnClickListener { dialog.dismiss() }

        binding.btnCloseAllTabs.setOnClickListener {
            dialog.dismiss()
            onCloseAll(if (showingIncognito) TabSpace.Private else TabSpace.Regular)
        }

        refreshNow(false)
        dialog.show()
    }

    private fun buildGridEntries(showingIncognito: Boolean): List<GridEntry> {
        if (showingIncognito) {
            return tabManager.getTabs(incognito = true).map { GridEntry.SingleTab(it) }
        }
        val entries = mutableListOf<GridEntry>()
        val seenGroups = HashSet<String>()
        for (tab in tabManager.getTabs(incognito = false)) {
            val gid = tab.groupId
            if (gid != null) {
                if (seenGroups.add(gid)) {
                    val info = tabManager.getGroup(gid)
                    val gTabs = tabManager.getTabsInGroup(gid)
                    if (info != null && gTabs.isNotEmpty()) {
                        entries.add(GridEntry.GroupFolder(info, gTabs))
                    } else {
                        entries.add(GridEntry.SingleTab(tab))
                    }
                }
            } else {
                entries.add(GridEntry.SingleTab(tab))
            }
        }
        return entries
    }

    private fun refresh(
        window: Window?,
        binding: SheetTabsBinding,
        adapter: OverviewGridAdapter,
        showingIncognito: Boolean,
        animateCrossfade: Boolean,
    ) {
        val hasIncognito = tabManager.hasIncognitoTabs()

        binding.tabOverviewRoot.setBackgroundColor(
            ContextCompat.getColor(context, if (showingIncognito) R.color.sph_incognito_bg else R.color.sph_bg)
        )
        binding.tabOverviewBottomBar.setBackgroundColor(
            ContextCompat.getColor(context, if (showingIncognito) R.color.sph_safari_bar_private_bg else R.color.sph_safari_bar_bg)
        )
        window?.let { win ->
            val isNight = (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
            val darkBg = showingIncognito || isNight
            val controller = WindowCompat.getInsetsController(win, win.decorView)
            controller.isAppearanceLightStatusBars = !darkBg
            controller.isAppearanceLightNavigationBars = !darkBg
        }

        val actionTint = ContextCompat.getColor(context, if (showingIncognito) R.color.sph_incognito_text else R.color.sph_ios_blue)
        val titleTint = ContextCompat.getColor(context, if (showingIncognito) R.color.sph_incognito_text else R.color.sph_text_primary)
        val chevronTint = ContextCompat.getColor(context, if (showingIncognito) R.color.sph_incognito_muted else R.color.sph_text_secondary)

        binding.btnOpenTabGroups.imageTintList = ColorStateList.valueOf(actionTint)
        binding.btnNewTab.imageTintList = ColorStateList.valueOf(actionTint)
        binding.btnTabOverviewDone.setTextColor(actionTint)
        binding.tvTabOverviewTitle.setTextColor(titleTint)
        binding.ivTabTitleChevron.imageTintList = ColorStateList.valueOf(chevronTint)
        binding.btnGroupOptions.visibility = View.GONE
        binding.tabModeGlassPill.visibility = View.VISIBLE
        binding.tabActiveGroupPill.visibility = View.GONE

        // Private NEVER exposes a tab count
        binding.tvTabOverviewTitle.text = context.getString(
            if (showingIncognito) R.string.incognito else R.string.safari_tabs
        )
        binding.tvTabGroupRegularCount.text = tabManager.regularCount().toString()
        binding.ivTabGroupIncognitoLock.visibility =
            if (isIncognitoLocked && hasIncognito) View.VISIBLE else View.GONE

        val activeText = ContextCompat.getColor(context, if (showingIncognito) R.color.sph_incognito_text else R.color.sph_text_primary)
        val inactiveColor = ContextCompat.getColor(
            context,
            if (showingIncognito) R.color.sph_incognito_muted else R.color.sph_text_secondary,
        )

        if (showingIncognito) {
            binding.btnTabGroupRegular.background = null
            binding.ivTabGroupRegular.imageTintList = ColorStateList.valueOf(inactiveColor)
            binding.tvTabGroupRegularCount.setTextColor(inactiveColor)

            binding.btnTabGroupIncognito.setBackgroundResource(R.drawable.bg_ios_segmented_thumb)
            binding.ivTabGroupIncognito.imageTintList = ColorStateList.valueOf(Color.WHITE)
            binding.ivTabGroupIncognitoLock.imageTintList = ColorStateList.valueOf(Color.WHITE)
        } else {
            binding.btnTabGroupRegular.setBackgroundResource(R.drawable.bg_ios_segmented_thumb)
            binding.ivTabGroupRegular.imageTintList = ColorStateList.valueOf(activeText)
            binding.tvTabGroupRegularCount.setTextColor(activeText)

            binding.btnTabGroupIncognito.background = null
            binding.ivTabGroupIncognito.imageTintList = ColorStateList.valueOf(inactiveColor)
            binding.ivTabGroupIncognitoLock.imageTintList = ColorStateList.valueOf(inactiveColor)
        }

        val entries = buildGridEntries(showingIncognito)
        binding.btnCloseAllTabs.visibility = if (entries.isNotEmpty()) View.VISIBLE else View.GONE
        binding.tvTabsEmptyHint.visibility = if (entries.isEmpty()) View.VISIBLE else View.GONE
        adapter.submit(entries, tabManager.currentTabId)

        if (animateCrossfade) {
            binding.rvTabs.alpha = 0f
            binding.rvTabs.animate().alpha(1f).setDuration(170).setInterpolator(IosMotion.EASE_OUT).start()
        }
    }

    private class OverviewGridAdapter(
        private val faviconManager: FaviconManager,
        private val onClickTab: (String) -> Unit,
        private val onLongClickTab: (BrowserTab) -> Unit,
        private val onCloseTab: (String) -> Unit,
        private val onClickGroup: (String) -> Unit,
        private val onMoreGroup: (TabGroupInfo, List<BrowserTab>) -> Unit,
    ) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {

        private var entries: List<GridEntry> = emptyList()
        private var activeId: String? = null

        fun submit(newEntries: List<GridEntry>, activeTabId: String?) {
            entries = newEntries
            activeId = activeTabId
            notifyDataSetChanged()
        }

        fun getEntryAt(position: Int): GridEntry? = entries.getOrNull(position)

        override fun getItemViewType(position: Int): Int = when (entries[position]) {
            is GridEntry.SingleTab -> TYPE_SINGLE
            is GridEntry.GroupFolder -> TYPE_GROUP
        }

        class SingleVH(val b: ItemTabCardBinding) : RecyclerView.ViewHolder(b.root)
        class GroupVH(val b: ItemTabGroupCardBinding) : RecyclerView.ViewHolder(b.root)

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
            val inflater = LayoutInflater.from(parent.context)
            return if (viewType == TYPE_GROUP) {
                val b = ItemTabGroupCardBinding.inflate(inflater, parent, false)
                b.groupFolderBox.clipToOutline = true
                b.miniCell0.clipToOutline = true
                b.miniCell1.clipToOutline = true
                b.miniCell2.clipToOutline = true
                b.miniCell3.clipToOutline = true
                IosMotion.attachPressScale(b.groupFolderBox, 0.96f)
                GroupVH(b)
            } else {
                val b = ItemTabCardBinding.inflate(inflater, parent, false)
                b.tabPreviewBox.clipToOutline = true
                IosMotion.attachPressScale(b.tabPreviewBox, 0.96f)
                SingleVH(b)
            }
        }

        override fun getItemCount(): Int = entries.size

        override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
            when (val entry = entries[position]) {
                is GridEntry.SingleTab -> bindSingle(holder as SingleVH, entry.tab)
                is GridEntry.GroupFolder -> bindGroup(holder as GroupVH, entry.group, entry.tabs)
            }
        }

        private fun bindSingle(holder: SingleVH, tab: BrowserTab) {
            val ctx = holder.b.root.context
            val isActive = tab.id == activeId

            holder.itemView.alpha = 1f
            holder.itemView.scaleX = 1f
            holder.itemView.scaleY = 1f
            holder.b.tvTabGroupBadge.visibility = View.GONE

            holder.b.tvTabTitle.text = tab.title.ifBlank {
                if (!tab.isHome && tab.url.isNotBlank()) UrlUtils.displayHost(tab.url)
                else ctx.getString(if (tab.isIncognito) R.string.incognito else R.string.tab_new_title)
            }
            holder.b.tvTabTitle.setTextColor(
                ContextCompat.getColor(ctx, if (tab.isIncognito) R.color.sph_incognito_text else R.color.sph_text_primary)
            )

            bindTabIcon(holder.b.ivTabFavicon, tab)

            val bmp = tab.thumbnail
            if (!tab.isHome && bmp != null && !bmp.isRecycled) {
                holder.b.ivTabPreview.visibility = View.VISIBLE
                holder.b.tabPreviewEmpty.visibility = View.GONE
                holder.b.ivTabPreview.setImageBitmap(bmp)
            } else {
                holder.b.ivTabPreview.visibility = View.GONE
                holder.b.ivTabPreview.setImageDrawable(null)
                holder.b.tabPreviewEmpty.visibility = View.VISIBLE
                holder.b.tabPreviewBox.setBackgroundResource(
                    if (tab.isIncognito) R.drawable.bg_incognito_pill else R.drawable.bg_tab_preview_frame
                )
                if (tab.isIncognito) {
                    holder.b.ivTabEmptyIcon.setImageResource(R.drawable.ic_incognito)
                    holder.b.ivTabEmptyIcon.imageTintList = ColorStateList.valueOf(
                        ContextCompat.getColor(ctx, R.color.sph_incognito_muted)
                    )
                } else {
                    holder.b.ivTabEmptyIcon.setImageResource(R.drawable.ic_sphaira_brand)
                    holder.b.ivTabEmptyIcon.imageTintList = null
                }
                holder.b.tvTabUrl.text = if (tab.isHome || tab.url.isBlank()) {
                    ctx.getString(if (tab.isIncognito) R.string.tab_private_subtitle else R.string.tab_home_subtitle)
                } else {
                    UrlUtils.displayHost(tab.url).ifBlank { tab.url }
                }
                holder.b.tvTabUrl.setTextColor(
                    ContextCompat.getColor(ctx, if (tab.isIncognito) R.color.sph_incognito_muted else R.color.sph_text_muted)
                )
            }

            holder.b.vActiveRing.visibility = if (isActive) View.VISIBLE else View.GONE
            holder.b.tabPreviewBox.setOnClickListener { onClickTab(tab.id) }
            holder.b.root.setOnClickListener { onClickTab(tab.id) }
            holder.b.tabPreviewBox.setOnLongClickListener {
                onLongClickTab(tab)
                true
            }
            holder.b.btnCloseTab.setOnClickListener { onCloseTab(tab.id) }
        }

        private fun bindGroup(holder: GroupVH, group: TabGroupInfo, tabs: List<BrowserTab>) {
            val ctx = holder.b.root.context
            val hasActive = tabs.any { it.id == activeId }
            val countText = ctx.getString(R.string.tab_group_tab_count, tabs.size)
            val title = group.name.ifBlank { countText }

            holder.itemView.alpha = 1f
            holder.itemView.scaleX = 1f
            holder.itemView.scaleY = 1f
            holder.b.tvFolderHeaderTitle.text = title
            holder.b.tvFolderBottomTitle.text = if (group.name.isNotBlank()) "${group.name} · ${tabs.size}" else countText
            holder.b.vGroupActiveRing.visibility = if (hasActive) View.VISIBLE else View.GONE

            val cells = listOf(
                Triple(holder.b.miniCell0, holder.b.ivMiniThumb0, holder.b.ivMiniIcon0),
                Triple(holder.b.miniCell1, holder.b.ivMiniThumb1, holder.b.ivMiniIcon1),
                Triple(holder.b.miniCell2, holder.b.ivMiniThumb2, holder.b.ivMiniIcon2),
                Triple(holder.b.miniCell3, holder.b.ivMiniThumb3, holder.b.ivMiniIcon3),
            )
            holder.b.tvMiniOverflow.visibility = View.GONE

            val overflow = tabs.size > 4
            for (i in 0 until 4) {
                val (cell, thumbIv, iconIv) = cells[i]
                if (i == 3 && overflow) {
                    cell.alpha = 1f
                    thumbIv.visibility = View.GONE
                    iconIv.visibility = View.GONE
                    holder.b.tvMiniOverflow.visibility = View.VISIBLE
                    holder.b.tvMiniOverflow.text = "+${tabs.size - 3}"
                    continue
                }
                val tab = tabs.getOrNull(i)
                if (tab == null) {
                    cell.alpha = 0.35f
                    thumbIv.visibility = View.GONE
                    iconIv.visibility = View.GONE
                } else {
                    cell.alpha = 1f
                    val bmp = tab.thumbnail
                    if (!tab.isHome && bmp != null && !bmp.isRecycled) {
                        thumbIv.visibility = View.VISIBLE
                        thumbIv.setImageBitmap(bmp)
                        iconIv.visibility = View.GONE
                    } else {
                        thumbIv.visibility = View.GONE
                        thumbIv.setImageDrawable(null)
                        iconIv.visibility = View.VISIBLE
                        bindTabIcon(iconIv, tab)
                    }
                }
            }

            holder.b.groupFolderBox.setOnClickListener { onClickGroup(group.id) }
            holder.b.root.setOnClickListener { onClickGroup(group.id) }
            holder.b.btnFolderMore.setOnClickListener { onMoreGroup(group, tabs) }
        }

        private fun bindTabIcon(iv: ImageView, tab: BrowserTab) {
            val ctx = iv.context
            val builtIn = if (!tab.isHome) faviconManager.builtInDrawableForUrl(tab.url) else null
            val tabIcon = tab.favicon?.takeIf { !it.isRecycled }
                ?: if (!tab.isHome) faviconManager.getMemoryCached(tab.url) else null
            when {
                tab.isIncognito && tab.isHome -> {
                    iv.setImageResource(R.drawable.ic_incognito)
                    iv.imageTintList = ColorStateList.valueOf(ContextCompat.getColor(ctx, R.color.sph_incognito_muted))
                }
                tab.isHome -> {
                    iv.setImageResource(R.drawable.ic_sphaira_brand)
                    iv.imageTintList = null
                }
                builtIn != null -> {
                    iv.setImageResource(builtIn)
                    iv.imageTintList = null
                }
                tabIcon != null -> {
                    iv.setImageBitmap(tabIcon)
                    iv.imageTintList = null
                }
                else -> {
                    iv.setImageResource(R.drawable.ic_site_globe)
                    iv.imageTintList = null
                }
            }
        }

        companion object {
            private const val TYPE_SINGLE = 0
            private const val TYPE_GROUP = 1
        }
    }
}
