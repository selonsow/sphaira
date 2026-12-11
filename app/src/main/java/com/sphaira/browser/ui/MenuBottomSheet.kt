package com.sphaira.browser.ui

import android.content.Context
import android.content.res.ColorStateList
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.sphaira.browser.R
import com.sphaira.browser.databinding.ItemMenuTileBinding
import com.sphaira.browser.databinding.SheetMenuBinding

class MenuBottomSheet(
    private val context: Context,
    private val isBookmarked: Boolean,
    private val isDesktopMode: Boolean,
    private val isForceDark: Boolean,
    private val canInteractWithPage: Boolean,
    private val onCopyUrl: () -> Unit,
    private val onAction: (MenuAction) -> Unit,
) {
    enum class MenuAction {
        TOGGLE_BOOKMARK,
        BOOKMARKS,
        HISTORY,
        DOWNLOADS,
        FIND_IN_PAGE,
        TOGGLE_DESKTOP,
        TOGGLE_FORCE_DARK,
        READER_MODE,
        USERSCRIPTS,
        ELEMENT_PICKER,
        CLEAR_DATA,
        SETTINGS,
    }

    private data class Tile(
        val action: MenuAction,
        val label: String,
        val iconRes: Int,
        val active: Boolean = false,
        val enabled: Boolean = true,
    )

    fun show() {
        val dialog = BottomSheetDialog(context)
        val binding = SheetMenuBinding.inflate(LayoutInflater.from(context))
        dialog.setContentView(binding.root)

        binding.btnMenuCopyUrl.isEnabled = canInteractWithPage
        binding.btnMenuCopyUrl.alpha = if (canInteractWithPage) 1f else 0.45f
        binding.btnMenuCopyUrl.setOnClickListener {
            dialog.dismiss()
            onCopyUrl()
        }

        val tiles = listOf(
            Tile(MenuAction.TOGGLE_BOOKMARK, if (isBookmarked) "Tersimpan" else "Simpan", R.drawable.ic_bookmark, active = isBookmarked, enabled = canInteractWithPage),
            Tile(MenuAction.BOOKMARKS, "Bookmarks", R.drawable.ic_bookmark),
            Tile(MenuAction.HISTORY, "Riwayat", R.drawable.ic_history),
            Tile(MenuAction.DOWNLOADS, "Downloads", R.drawable.ic_filger_grab),
            Tile(MenuAction.FIND_IN_PAGE, "Cari Teks", R.drawable.ic_search, enabled = canInteractWithPage),
            Tile(MenuAction.TOGGLE_DESKTOP, "Desktop", R.drawable.ic_desktop, active = isDesktopMode, enabled = canInteractWithPage),
            Tile(MenuAction.TOGGLE_FORCE_DARK, "Force Dark", R.drawable.ic_dark_mode, active = isForceDark),
            Tile(MenuAction.READER_MODE, "Mode Baca", R.drawable.ic_reader_mode, enabled = canInteractWithPage),
            Tile(MenuAction.USERSCRIPTS, "Userscripts", R.drawable.ic_userscript),
            Tile(MenuAction.ELEMENT_PICKER, "Pilih Elemen", R.drawable.ic_element_picker, enabled = canInteractWithPage),
            Tile(MenuAction.CLEAR_DATA, "Hapus Data", R.drawable.ic_clear_data),
            Tile(MenuAction.SETTINGS, "Pengaturan", R.drawable.ic_settings),
        )

        binding.rvMenuGrid.layoutManager = GridLayoutManager(context, 4)
        binding.rvMenuGrid.adapter = TileAdapter(tiles) { action ->
            dialog.dismiss()
            onAction(action)
        }

        dialog.show()
    }

    private class TileAdapter(
        private val items: List<Tile>,
        private val onClick: (MenuAction) -> Unit,
    ) : RecyclerView.Adapter<TileAdapter.VH>() {

        class VH(val b: ItemMenuTileBinding) : RecyclerView.ViewHolder(b.root)

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
            val b = ItemMenuTileBinding.inflate(LayoutInflater.from(parent.context), parent, false)
            return VH(b)
        }

        override fun getItemCount(): Int = items.size

        override fun onBindViewHolder(holder: VH, position: Int) {
            val item = items[position]
            val ctx = holder.b.root.context

            holder.b.ivTileIcon.setImageResource(item.iconRes)
            holder.b.tvTileLabel.text = item.label
            holder.b.root.alpha = if (item.enabled) 1f else 0.4f
            holder.b.root.isEnabled = item.enabled

            if (item.active) {
                holder.b.tileIconBg.setBackgroundResource(R.drawable.bg_emerald_soft)
                holder.b.ivTileIcon.imageTintList = ColorStateList.valueOf(ContextCompat.getColor(ctx, R.color.sph_emerald))
                holder.b.tvTileLabel.setTextColor(ContextCompat.getColor(ctx, R.color.sph_emerald))
            } else {
                holder.b.tileIconBg.setBackgroundResource(R.drawable.bg_card_elevated)
                holder.b.ivTileIcon.imageTintList = ColorStateList.valueOf(ContextCompat.getColor(ctx, R.color.sph_text_primary))
                holder.b.tvTileLabel.setTextColor(ContextCompat.getColor(ctx, R.color.sph_text_secondary))
            }

            holder.b.root.setOnClickListener {
                if (item.enabled) onClick(item.action)
            }
        }
    }
}
