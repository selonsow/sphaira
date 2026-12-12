package com.sphaira.browser.ui

import android.graphics.Color
import android.os.Build
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog

/**
 * Configures every Sphaira BottomSheetDialog like a native iOS UISheetPresentationController:
 * - Cleanly docked to bottom with rounded top corners
 * - Handles keyboard (IME) insets cleanly on API 26-35 without double-padding or dark empty voids
 * - Dynamically adjusts tall scrollable sheets (e.g. Filger) so input fields remain visible above the keyboard
 */
object FloatingSheetHelper {

    fun showDetached(
        dialog: BottomSheetDialog,
        contentView: View,
        scrollableBody: View? = null,
        preferredScrollHeightDp: Int = 420,
    ) {
        val ctx = dialog.context
        val density = ctx.resources.displayMetrics.density
        val baseLeft = contentView.paddingLeft
        val baseTop = contentView.paddingTop
        val baseRight = contentView.paddingRight
        val baseBottom = contentView.paddingBottom

        val wrapper = FrameLayout(ctx).apply {
            setBackgroundColor(Color.TRANSPARENT)
            addView(
                contentView,
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ),
            )
        }

        ViewCompat.setOnApplyWindowInsetsListener(wrapper) { _, insets ->
            val sys = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
            val imeOpen = ime.bottom > 0

            // Apply IME lift to transparent wrapper (never to opaque contentView) so zero empty slab appears
            wrapper.setPadding(0, sys.top, 0, if (imeOpen) ime.bottom else 0)

            // Extend opaque sheet behind gesture bar only when keyboard is closed
            contentView.setPadding(
                baseLeft + sys.left,
                baseTop,
                baseRight + sys.right,
                if (imeOpen) baseBottom else baseBottom + sys.bottom,
            )

            if (scrollableBody != null) {
                val screenH = ctx.resources.displayMetrics.heightPixels
                val bottomOccupied = maxOf(sys.bottom, ime.bottom)
                val headerReserve = (156 * density).toInt()
                val available = (screenH - sys.top - bottomOccupied - headerReserve).coerceAtLeast((130 * density).toInt())
                val preferred = (preferredScrollHeightDp * density).toInt()
                val targetH = minOf(preferred, available)
                if (scrollableBody.layoutParams.height != targetH) {
                    scrollableBody.layoutParams = scrollableBody.layoutParams.apply {
                        height = targetH
                    }
                }
            }
            insets
        }

        dialog.setContentView(wrapper)
        dialog.window?.let { win ->
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                WindowCompat.setDecorFitsSystemWindows(win, false)
                win.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING)
            } else {
                @Suppress("DEPRECATION")
                win.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
            }
        }
        dialog.setOnShowListener {
            val sheet = dialog.findViewById<View>(com.google.android.material.R.id.design_bottom_sheet)
            sheet?.setBackgroundColor(Color.TRANSPARENT)
            dialog.behavior.apply {
                state = BottomSheetBehavior.STATE_EXPANDED
                skipCollapsed = true
                isFitToContents = true
            }
            ViewCompat.requestApplyInsets(wrapper)
        }
        dialog.show()
    }
}
