package com.sphaira.browser.ui

import android.content.Context
import android.graphics.Color
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.sphaira.browser.R
import com.sphaira.browser.browser.BrowserTab
import com.sphaira.browser.browser.TabManager
import com.sphaira.browser.browser.UrlUtils
import com.sphaira.browser.databinding.ItemTabCardBinding
import com.sphaira.browser.databinding.SheetTabsBinding

class TabSwitcherBottomSheet(
    private val context: Context,
    private val tabManager: TabManager,
    private val isIncognitoLocked: Boolean,
    private val onSelectTab: (String) -> Unit,
    private val onCloseTab: (String) -> Unit,
    private val onNewTab: (Boolean) -> Unit,
    private val onCloseAll: (Boolean) -> Unit,
    private val onRequestIncognitoUnlock: () -> Unit,
) {
    fun show() {
        val dialog = BottomSheetDialog(context)
        val binding = SheetTabsBinding.inflate(LayoutInflater.from(context))
        dialog.setContentView(binding.root)

        var showingIncognito = tabManager.activeTab?.isIncognito == true && !isIncognitoLocked
        val adapter = TabsAdapter(
            onClick = { tabId ->
                dialog.dismiss()
                onSelectTab(tabId)
            },
            onClose = { tabId ->
                onCloseTab(tabId)
                if (tabManager.getTabs(showingIncognito).isEmpty() && showingIncognito) {
                    showingIncognito = false
                }
                refresh(binding, showingIncognito)
            },
        )

        binding.rvTabs.layoutManager = GridLayoutManager(context, 2)
        binding.rvTabs.adapter = adapter

        fun updateUi() {
            refresh(binding, showingIncognito)
        }

        binding.btnTabGroupRegular.setOnClickListener {
            showingIncognito = false
            updateUi()
        }

        binding.btnTabGroupIncognito.setOnClickListener {
            if (isIncognitoLocked && tabManager.hasIncognitoTabs()) {
                dialog.dismiss()
                onRequestIncognitoUnlock()
                return@setOnClickListener
            }
            showingIncognito = true
            updateUi()
        }

        binding.btnNewTab.setOnClickListener {
            dialog.dismiss()
            onNewTab(false)
        }

        binding.btnNewIncognito.setOnClickListener {
            dialog.dismiss()
            onNewTab(true)
        }

        binding.btnCloseAllTabs.setOnClickListener {
            dialog.dismiss()
            onCloseAll(showingIncognito)
        }

        updateUi()
        dialog.show()
    }

    private fun refresh(binding: SheetTabsBinding, showingIncognito: Boolean) {
        val regCount = tabManager.regularCount()
        val incCount = tabManager.incognitoCount()
        binding.btnTabGroupRegular.text = "Tab Reguler ($regCount)"
        binding.btnTabGroupIncognito.text = if (isIncognitoLocked && incCount > 0) {
            "Incognito ($incCount) 🔒"
        } else {
            "Incognito ($incCount)"
        }

        if (showingIncognito) {
            binding.btnTabGroupRegular.background = null
            binding.btnTabGroupRegular.setTextColor(ContextCompat.getColor(context, R.color.sph_text_secondary))
            binding.btnTabGroupIncognito.setBackgroundResource(R.drawable.bg_btn_violet)
            binding.btnTabGroupIncognito.setTextColor(Color.WHITE)
        } else {
            binding.btnTabGroupRegular.setBackgroundResource(R.drawable.bg_btn_primary)
            binding.btnTabGroupRegular.setTextColor(Color.WHITE)
            binding.btnTabGroupIncognito.background = null
            binding.btnTabGroupIncognito.setTextColor(ContextCompat.getColor(context, R.color.sph_incognito_muted))
        }

        val items = tabManager.getTabs(showingIncognito)
        (binding.rvTabs.adapter as? TabsAdapter)?.submit(items, tabManager.currentTabId)
    }

    private class TabsAdapter(
        private val onClick: (String) -> Unit,
        private val onClose: (String) -> Unit,
    ) : RecyclerView.Adapter<TabsAdapter.VH>() {

        private var items: List<BrowserTab> = emptyList()
        private var activeId: String? = null

        fun submit(newItems: List<BrowserTab>, activeTabId: String?) {
            items = newItems
            activeId = activeTabId
            notifyDataSetChanged()
        }

        class VH(val b: ItemTabCardBinding) : RecyclerView.ViewHolder(b.root)

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
            val b = ItemTabCardBinding.inflate(LayoutInflater.from(parent.context), parent, false)
            return VH(b)
        }

        override fun getItemCount(): Int = items.size

        override fun onBindViewHolder(holder: VH, position: Int) {
            val tab = items[position]
            val ctx = holder.b.root.context
            val isActive = tab.id == activeId

            holder.b.tvTabTitle.text = tab.title.ifBlank { if (tab.isIncognito) "Incognito" else "Tab Baru" }
            holder.b.tvTabUrl.text = if (tab.isHome || tab.url.isBlank()) {
                if (tab.isIncognito) "Tab Privat" else "Beranda"
            } else {
                UrlUtils.displayHost(tab.url).ifBlank { tab.url }
            }

            if (tab.isIncognito) {
                holder.b.tabCardRoot.setBackgroundResource(R.drawable.bg_incognito_pill)
                holder.b.tvTabTitle.setTextColor(ContextCompat.getColor(ctx, R.color.sph_incognito_text))
                holder.b.tvTabUrl.setTextColor(ContextCompat.getColor(ctx, R.color.sph_incognito_muted))
            } else {
                holder.b.tabCardRoot.setBackgroundResource(if (isActive) R.drawable.bg_emerald_soft else R.drawable.bg_card)
                holder.b.tvTabTitle.setTextColor(ContextCompat.getColor(ctx, R.color.sph_text_primary))
                holder.b.tvTabUrl.setTextColor(ContextCompat.getColor(ctx, R.color.sph_text_secondary))
            }

            val blocked = tab.blockedCount.get()
            if (blocked > 0) {
                holder.b.tvTabShieldStat.visibility = View.VISIBLE
                holder.b.tvTabShieldStat.text = "$blocked diblokir"
            } else {
                holder.b.tvTabShieldStat.visibility = View.GONE
            }

            holder.b.tvTabActiveDot.visibility = if (isActive) View.VISIBLE else View.GONE
            holder.b.tvTabActiveDot.setTextColor(
                ContextCompat.getColor(ctx, if (tab.isIncognito) R.color.sph_incognito_muted else R.color.sph_emerald)
            )

            holder.b.root.setOnClickListener { onClick(tab.id) }
            holder.b.btnCloseTab.setOnClickListener { onClose(tab.id) }
        }
    }
}
