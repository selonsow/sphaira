package com.sphaira.browser.ui

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.Typeface
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.sphaira.browser.R
import com.sphaira.browser.browser.UrlUtils
import com.sphaira.browser.data.FaviconManager
import com.sphaira.browser.databinding.SheetMenuBinding

/**
 * Authentic iPhone Safari Share & Page Action Sheet:
 * - Page Header with real favicon, title, domain & circular × dismiss button
 * - Quick 4-action horizontal bar (Copy · Share · Bookmark · Filger)
 * - Clean borderless iOS Inset Grouped Action Lists with 0.5dp hairlines & SF icons
 */
class MenuBottomSheet(
    private val context: Context,
    private val pageTitle: String,
    private val pageUrl: String,
    private val pageFavicon: Bitmap?,
    private val faviconManager: FaviconManager,
    private val isBookmarked: Boolean,
    private val isDesktopMode: Boolean,
    private val isForceDark: Boolean,
    private val canInteractWithPage: Boolean,
    private val onCopyLink: () -> Unit,
    private val onShare: () -> Unit,
    private val onOpenFilger: () -> Unit,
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

    private data class GroupRow(
        val action: MenuAction,
        val label: String,
        val iconRes: Int,
        val active: Boolean = false,
        val danger: Boolean = false,
        val enabled: Boolean = true,
    )

    fun show() {
        val dialog = BottomSheetDialog(context)
        val binding = SheetMenuBinding.inflate(LayoutInflater.from(context))
        val density = context.resources.displayMetrics.density
        val dp = { v: Int -> (v * density).toInt() }

        // Header with real site icon
        binding.menuSiteIconBox.clipToOutline = true
        binding.tvMenuPageTitle.text = pageTitle.ifBlank { context.getString(R.string.brand_wordmark) }
        val domain = if (canInteractWithPage) UrlUtils.displayHost(pageUrl).ifBlank { pageUrl } else ""
        binding.tvMenuPageDomain.text = domain
        binding.tvMenuPageDomain.visibility = if (domain.isNotBlank()) View.VISIBLE else View.GONE

        val builtIn = if (canInteractWithPage) faviconManager.builtInDrawableForUrl(pageUrl) else null
        val iconBmp = pageFavicon?.takeIf { !it.isRecycled } ?: if (canInteractWithPage) faviconManager.getMemoryCached(pageUrl) else null
        when {
            !canInteractWithPage -> {
                binding.ivMenuSiteIcon.setPadding(dp(7), dp(7), dp(7), dp(7))
                binding.ivMenuSiteIcon.setImageResource(R.drawable.ic_sphaira_brand)
            }
            builtIn != null -> {
                binding.ivMenuSiteIcon.setPadding(dp(7), dp(7), dp(7), dp(7))
                binding.ivMenuSiteIcon.setImageResource(builtIn)
            }
            iconBmp != null -> {
                binding.ivMenuSiteIcon.setPadding(dp(4), dp(4), dp(4), dp(4))
                binding.ivMenuSiteIcon.setImageBitmap(iconBmp)
            }
            else -> {
                binding.ivMenuSiteIcon.setPadding(dp(8), dp(8), dp(8), dp(8))
                binding.ivMenuSiteIcon.setImageResource(R.drawable.ic_site_globe)
            }
        }

        binding.btnMenuDismiss.setOnClickListener { dialog.dismiss() }

        // Quick 4-button top row
        listOf(binding.btnQuickCopy, binding.btnQuickShare, binding.btnQuickBookmark, binding.btnQuickFilger)
            .forEach { IosMotion.attachPressScale(it, 0.94f) }

        binding.btnQuickCopy.isEnabled = canInteractWithPage
        binding.btnQuickCopy.alpha = if (canInteractWithPage) 1f else 0.35f
        binding.btnQuickCopy.setOnClickListener {
            dialog.dismiss()
            onCopyLink()
        }

        binding.btnQuickShare.isEnabled = canInteractWithPage
        binding.btnQuickShare.alpha = if (canInteractWithPage) 1f else 0.35f
        binding.btnQuickShare.setOnClickListener {
            dialog.dismiss()
            onShare()
        }

        binding.btnQuickBookmark.isEnabled = canInteractWithPage
        binding.btnQuickBookmark.alpha = if (canInteractWithPage) 1f else 0.35f
        binding.tvQuickBookmark.text = context.getString(if (isBookmarked) R.string.menu_saved else R.string.menu_save)
        val bmTint = ContextCompat.getColor(context, if (isBookmarked) R.color.sph_ios_blue else R.color.sph_text_primary)
        binding.ivQuickBookmark.imageTintList = ColorStateList.valueOf(bmTint)
        binding.tvQuickBookmark.setTextColor(bmTint)
        binding.btnQuickBookmark.setOnClickListener {
            dialog.dismiss()
            onAction(MenuAction.TOGGLE_BOOKMARK)
        }

        binding.btnQuickFilger.setOnClickListener {
            dialog.dismiss()
            onOpenFilger()
        }

        // Authentic iOS Inset Grouped Action List
        val groups = listOf(
            listOf(
                GroupRow(MenuAction.FIND_IN_PAGE, context.getString(R.string.menu_find), R.drawable.ic_search, enabled = canInteractWithPage),
                GroupRow(MenuAction.TOGGLE_DESKTOP, context.getString(R.string.menu_desktop), R.drawable.ic_desktop, active = isDesktopMode, enabled = canInteractWithPage),
                GroupRow(MenuAction.READER_MODE, context.getString(R.string.menu_reader), R.drawable.ic_reader_mode, enabled = canInteractWithPage),
                GroupRow(MenuAction.TOGGLE_FORCE_DARK, context.getString(R.string.menu_dark), R.drawable.ic_dark_mode, active = isForceDark),
                GroupRow(MenuAction.ELEMENT_PICKER, context.getString(R.string.picker_short), R.drawable.ic_element_picker, enabled = canInteractWithPage),
            ),
            listOf(
                GroupRow(MenuAction.BOOKMARKS, context.getString(R.string.bookmarks), R.drawable.ic_ios_book),
                GroupRow(MenuAction.HISTORY, context.getString(R.string.history), R.drawable.ic_history),
                GroupRow(MenuAction.DOWNLOADS, context.getString(R.string.downloads), R.drawable.ic_filger_grab),
                GroupRow(MenuAction.USERSCRIPTS, context.getString(R.string.userscripts), R.drawable.ic_userscript),
            ),
            listOf(
                GroupRow(MenuAction.SETTINGS, context.getString(R.string.settings), R.drawable.ic_settings),
                GroupRow(MenuAction.CLEAR_DATA, context.getString(R.string.menu_clear), R.drawable.ic_clear_data, danger = true),
            ),
        )

        val primaryColor = ContextCompat.getColor(context, R.color.sph_text_primary)
        val iosBlue = ContextCompat.getColor(context, R.color.sph_ios_blue)
        val dangerColor = ContextCompat.getColor(context, R.color.sph_status_danger)
        val hairlineColor = ContextCompat.getColor(context, R.color.sph_hairline)

        binding.menuGroupsContainer.removeAllViews()
        groups.forEachIndexed { gIdx, rows ->
            val card = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setBackgroundResource(R.drawable.bg_card_elevated)
                clipToOutline = true
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                ).apply {
                    if (gIdx > 0) topMargin = dp(12)
                }
            }

            rows.forEachIndexed { rIdx, row ->
                if (rIdx > 0) {
                    card.addView(
                        View(context).apply {
                            setBackgroundColor(hairlineColor)
                            layoutParams = LinearLayout.LayoutParams(
                                LinearLayout.LayoutParams.MATCH_PARENT,
                                maxOf(1, (0.5f * density).toInt()),
                            ).apply { marginStart = dp(16) }
                        }
                    )
                }

                val tint = when {
                    row.danger -> dangerColor
                    row.active -> iosBlue
                    else -> primaryColor
                }

                val rowView = LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setBackgroundResource(R.drawable.bg_ios_row_ripple)
                    setPadding(dp(16), dp(13), dp(16), dp(13))
                    isEnabled = row.enabled
                    alpha = if (row.enabled) 1f else 0.35f
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                    )
                    setOnClickListener {
                        if (row.enabled) {
                            dialog.dismiss()
                            onAction(row.action)
                        }
                    }
                }

                rowView.addView(
                    TextView(context).apply {
                        text = row.label
                        textSize = 15f
                        setTextColor(tint)
                        setTypeface(null, if (row.active) Typeface.BOLD else Typeface.NORMAL)
                        layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                    }
                )

                rowView.addView(
                    ImageView(context).apply {
                        setImageResource(row.iconRes)
                        imageTintList = ColorStateList.valueOf(tint)
                        layoutParams = LinearLayout.LayoutParams(dp(19), dp(19))
                    }
                )

                card.addView(rowView)
            }

            binding.menuGroupsContainer.addView(card)
        }

        FloatingSheetHelper.showDetached(dialog, binding.root)
    }
}
