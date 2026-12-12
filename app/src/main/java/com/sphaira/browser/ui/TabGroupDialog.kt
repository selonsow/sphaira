package com.sphaira.browser.ui

import android.app.Dialog
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.Window
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.RecyclerView
import com.sphaira.browser.R
import com.sphaira.browser.browser.BrowserTab
import com.sphaira.browser.browser.TabManager
import com.sphaira.browser.browser.UrlUtils
import com.sphaira.browser.data.FaviconManager
import com.sphaira.browser.databinding.DialogTabGroupBinding
import com.sphaira.browser.databinding.ItemTabCardBinding
import kotlin.math.abs

/**
 * Floating Tab Group Grid Modal Popup:
 * Opens smoothly when tapping "^" in the bottom circular favicon strip OR tapping a 2x2 Group
 * Folder card inside Tab Overview. Displays live webpage previews strictly for the tabs inside
 * this group, with inline rename, add tab, swipe-to-close, ungroup, and close group actions.
 */
object TabGroupDialog {

    fun show(
        context: Context,
        tabManager: TabManager,
        faviconManager: FaviconManager,
        groupId: String,
        onSelectTab: (String) -> Unit,
        onCloseTab: (String) -> Unit,
        onAddTabToGroup: (String) -> Unit,
        onMutated: () -> Unit,
    ) {
        val dialog = Dialog(context)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val binding = DialogTabGroupBinding.inflate(LayoutInflater.from(context))
        dialog.setContentView(binding.root)

        dialog.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            setGravity(Gravity.CENTER)
            setDimAmount(0.55f)
            setWindowAnimations(R.style.SphairaAnimAlert)
        }

        // Cap modal height cleanly to ~76% of screen height so it always floats nicely
        val maxGridHeight = (context.resources.displayMetrics.heightPixels * 0.64f).toInt()
        binding.tabGroupModalCard.clipToOutline = true

        // Dismiss when tapping dimmed area outside the floating card
        binding.tabGroupModalScrim.setOnClickListener { dialog.dismiss() }
        binding.tabGroupModalCard.setOnClickListener { /* consume */ }

        lateinit var refresh: () -> Unit

        val adapter = GroupTabsAdapter(
            faviconManager = faviconManager,
            onClick = { tabId ->
                dialog.dismiss()
                onSelectTab(tabId)
            },
            onClose = { tabId ->
                onCloseTab(tabId)
                onMutated()
                refresh()
            },
        )

        binding.rvGroupTabs.layoutManager = GridLayoutManager(context, 2)
        binding.rvGroupTabs.adapter = adapter

        val swipeCallback = object : ItemTouchHelper.SimpleCallback(
            0,
            ItemTouchHelper.LEFT or ItemTouchHelper.RIGHT,
        ) {
            override fun onMove(
                recyclerView: RecyclerView,
                viewHolder: RecyclerView.ViewHolder,
                target: RecyclerView.ViewHolder,
            ): Boolean = false

            override fun onSwiped(viewHolder: RecyclerView.ViewHolder, direction: Int) {
                val tab = adapter.getItemAt(viewHolder.bindingAdapterPosition) ?: return
                onCloseTab(tab.id)
                onMutated()
                refresh()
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
                    val w = viewHolder.itemView.width.coerceAtLeast(1).toFloat()
                    viewHolder.itemView.alpha = (1f - abs(dX) / w * 0.85f).coerceIn(0.15f, 1f)
                }
                super.onChildDraw(c, recyclerView, viewHolder, dX, dY, actionState, isCurrentlyActive)
            }

            override fun clearView(recyclerView: RecyclerView, viewHolder: RecyclerView.ViewHolder) {
                super.clearView(recyclerView, viewHolder)
                viewHolder.itemView.alpha = 1f
            }
        }
        ItemTouchHelper(swipeCallback).attachToRecyclerView(binding.rvGroupTabs)

        fun resolveGroupTitle(tabsCount: Int): String {
            val info = tabManager.getGroup(groupId)
            val custom = info?.name?.trim().orEmpty()
            return if (custom.isNotBlank()) custom else context.getString(R.string.tab_group_tab_count, tabsCount)
        }

        fun openRenameDialog() {
            val info = tabManager.getGroup(groupId) ?: return
            SphairaDialog.showInputs(
                context = context,
                title = context.getString(R.string.tab_group_rename),
                fields = listOf(
                    SphairaDialog.InputField(
                        hint = context.getString(R.string.tab_group_name_hint),
                        initialValue = info.name,
                    )
                ),
                positiveLabel = context.getString(R.string.save),
                onSubmit = { values ->
                    val newName = values.firstOrNull()?.trim().orEmpty()
                    if (newName.isNotBlank()) {
                        tabManager.renameTabGroup(groupId, newName)
                        onMutated()
                        refresh()
                    }
                },
            )
        }

        refresh = {
            val tabs = tabManager.getTabsInGroup(groupId)
            if (tabs.isEmpty() || tabManager.getGroup(groupId) == null) {
                dialog.dismiss()
            } else {
                binding.tvGroupModalTitle.text = resolveGroupTitle(tabs.size)
                adapter.submit(tabs, tabManager.currentTabId)
                // Keep RecyclerView constrained nicely when there are > 4 tabs
                val lp = binding.rvGroupTabs.layoutParams
                lp.height = if (tabs.size > 4) maxGridHeight else ViewGroup.LayoutParams.WRAP_CONTENT
                binding.rvGroupTabs.layoutParams = lp
            }
        }

        binding.btnGroupModalBack.setOnClickListener { dialog.dismiss() }
        binding.btnGroupModalTitleRow.setOnClickListener { openRenameDialog() }

        binding.btnGroupModalAdd.setOnClickListener {
            dialog.dismiss()
            onAddTabToGroup(groupId)
        }

        binding.btnGroupModalMore.setOnClickListener {
            val tabs = tabManager.getTabsInGroup(groupId)
            SafariTabGroupsSheet.showGroupActions(
                context = context,
                groupId = groupId,
                currentName = resolveGroupTitle(tabs.size),
                onRename = { gid, newName ->
                    tabManager.renameTabGroup(gid, newName)
                    onMutated()
                    refresh()
                },
                onUngroup = { gid ->
                    tabManager.ungroupTabs(gid)
                    onMutated()
                    dialog.dismiss()
                },
                onCloseGroup = { gid ->
                    tabManager.closeTabGroup(gid)
                    onMutated()
                    dialog.dismiss()
                },
            )
        }

        refresh()
        if (tabManager.getGroup(groupId) != null && tabManager.getTabsInGroup(groupId).isNotEmpty()) {
            dialog.show()
        }
    }

    private class GroupTabsAdapter(
        private val faviconManager: FaviconManager,
        private val onClick: (String) -> Unit,
        private val onClose: (String) -> Unit,
    ) : RecyclerView.Adapter<GroupTabsAdapter.VH>() {

        private var items: List<BrowserTab> = emptyList()
        private var activeId: String? = null

        fun submit(newItems: List<BrowserTab>, activeTabId: String?) {
            items = newItems
            activeId = activeTabId
            notifyDataSetChanged()
        }

        fun getItemAt(position: Int): BrowserTab? = items.getOrNull(position)

        class VH(val b: ItemTabCardBinding) : RecyclerView.ViewHolder(b.root)

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
            val b = ItemTabCardBinding.inflate(LayoutInflater.from(parent.context), parent, false)
            b.tabPreviewBox.clipToOutline = true
            // Slightly more compact card height inside the floating modal so 4 tabs fit cleanly at once
            val density = parent.context.resources.displayMetrics.density
            b.tabPreviewBox.layoutParams = b.tabPreviewBox.layoutParams.apply {
                height = (176 * density).toInt()
            }
            IosMotion.attachPressScale(b.tabPreviewBox, 0.96f)
            return VH(b)
        }

        override fun getItemCount(): Int = items.size

        override fun onBindViewHolder(holder: VH, position: Int) {
            val tab = items[position]
            val ctx = holder.b.root.context
            val isActive = tab.id == activeId

            holder.itemView.alpha = 1f
            holder.b.tvTabGroupBadge.visibility = View.GONE
            holder.b.tvTabTitle.text = tab.title.ifBlank {
                if (!tab.isHome && tab.url.isNotBlank()) UrlUtils.displayHost(tab.url)
                else ctx.getString(R.string.tab_new_title)
            }
            holder.b.tvTabTitle.setTextColor(ContextCompat.getColor(ctx, R.color.sph_text_primary))

            val builtIn = if (!tab.isHome) faviconManager.builtInDrawableForUrl(tab.url) else null
            val tabIcon = tab.favicon?.takeIf { !it.isRecycled }
                ?: if (!tab.isHome) faviconManager.getMemoryCached(tab.url) else null
            when {
                tab.isHome -> {
                    holder.b.ivTabFavicon.setImageResource(R.drawable.ic_sphaira_brand)
                    holder.b.ivTabFavicon.imageTintList = null
                }
                builtIn != null -> {
                    holder.b.ivTabFavicon.setImageResource(builtIn)
                    holder.b.ivTabFavicon.imageTintList = null
                }
                tabIcon != null -> {
                    holder.b.ivTabFavicon.setImageBitmap(tabIcon)
                    holder.b.ivTabFavicon.imageTintList = null
                }
                else -> {
                    holder.b.ivTabFavicon.setImageResource(R.drawable.ic_site_globe)
                    holder.b.ivTabFavicon.imageTintList = null
                }
            }

            val bmp = tab.thumbnail
            if (!tab.isHome && bmp != null && !bmp.isRecycled) {
                holder.b.ivTabPreview.visibility = View.VISIBLE
                holder.b.tabPreviewEmpty.visibility = View.GONE
                holder.b.ivTabPreview.setImageBitmap(bmp)
            } else {
                holder.b.ivTabPreview.visibility = View.GONE
                holder.b.ivTabPreview.setImageDrawable(null)
                holder.b.tabPreviewEmpty.visibility = View.VISIBLE
                holder.b.tabPreviewBox.setBackgroundResource(R.drawable.bg_tab_preview_frame)
                holder.b.ivTabEmptyIcon.setImageResource(R.drawable.ic_sphaira_brand)
                holder.b.ivTabEmptyIcon.imageTintList = null
                holder.b.tvTabUrl.text = if (tab.isHome || tab.url.isBlank()) {
                    ctx.getString(R.string.tab_home_subtitle)
                } else {
                    UrlUtils.displayHost(tab.url).ifBlank { tab.url }
                }
                holder.b.tvTabUrl.setTextColor(ContextCompat.getColor(ctx, R.color.sph_text_muted))
            }

            holder.b.vActiveRing.visibility = if (isActive) View.VISIBLE else View.GONE
            holder.b.tabPreviewBox.setOnClickListener { onClick(tab.id) }
            holder.b.root.setOnClickListener { onClick(tab.id) }
            holder.b.btnCloseTab.setOnClickListener { onClose(tab.id) }
        }
    }
}
