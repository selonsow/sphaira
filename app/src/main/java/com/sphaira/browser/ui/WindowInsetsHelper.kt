package com.sphaira.browser.ui

import android.app.Activity
import android.content.res.Configuration
import android.view.View
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat

object WindowInsetsHelper {

    fun isNightMode(activity: Activity): Boolean {
        val uiMode = activity.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
        return uiMode == Configuration.UI_MODE_NIGHT_YES
    }

    fun applySystemBarAppearance(activity: Activity, darkBackground: Boolean) {
        val controller = WindowCompat.getInsetsController(activity.window, activity.window.decorView)
        controller.isAppearanceLightStatusBars = !darkBackground
        controller.isAppearanceLightNavigationBars = !darkBackground
    }

    /**
     * Pads a root layout safely for Android 15+ enforced edge-to-edge (status bar,
     * display cutout / punch-hole, navigation bar, and software keyboard IME).
     */
    fun applyStandardSystemInsets(activity: Activity, rootView: View) {
        applySystemBarAppearance(activity, darkBackground = isNightMode(activity))
        val baseLeft = rootView.paddingLeft
        val baseTop = rootView.paddingTop
        val baseRight = rootView.paddingRight
        val baseBottom = rootView.paddingBottom

        ViewCompat.setOnApplyWindowInsetsListener(rootView) { v, windowInsets ->
            val sys = windowInsets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            val ime = windowInsets.getInsets(WindowInsetsCompat.Type.ime())
            v.setPadding(
                baseLeft + sys.left,
                baseTop + sys.top,
                baseRight + sys.right,
                baseBottom + maxOf(sys.bottom, ime.bottom),
            )
            windowInsets
        }
        ViewCompat.requestApplyInsets(rootView)
    }

    fun setFullscreenSystemBars(activity: Activity, fullscreen: Boolean) {
        val controller = WindowCompat.getInsetsController(activity.window, activity.window.decorView)
        if (fullscreen) {
            controller.systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller.hide(WindowInsetsCompat.Type.systemBars())
        } else {
            controller.show(WindowInsetsCompat.Type.systemBars())
        }
    }
}
