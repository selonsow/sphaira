package com.sphaira.browser.data

import android.content.Context
import android.webkit.CookieManager
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewDatabase
import androidx.webkit.ProfileStore
import androidx.webkit.WebViewFeature

object PrivacyCleaner {
    const val INCOGNITO_PROFILE_NAME = "sphaira_incognito"

    suspend fun clearAllBrowsingData(
        context: Context,
        repository: BrowserRepository,
        activeWebViews: List<WebView> = emptyList(),
        clearHistory: Boolean = true,
        clearCookies: Boolean = true,
        clearCache: Boolean = true,
    ) {
        if (clearHistory) {
            repository.clearHistory()
        }
        if (clearCookies) {
            runCatching {
                val cm = CookieManager.getInstance()
                cm.removeAllCookies(null)
                cm.flush()
            }
            runCatching { WebStorage.getInstance().deleteAllData() }
            runCatching {
                val wdb = WebViewDatabase.getInstance(context)
                wdb.clearHttpAuthUsernamePassword()
            }
        }
        if (clearCache) {
            activeWebViews.forEach { wv ->
                runCatching { wv.clearCache(true) }
                runCatching { wv.clearFormData() }
                runCatching { wv.clearHistory() }
            }
        }
    }

    fun wipeIncognitoProfile() {
        runCatching {
            if (WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) {
                val store = ProfileStore.getInstance()
                val profile = store.getProfile(INCOGNITO_PROFILE_NAME)
                if (profile != null) {
                    runCatching {
                        profile.cookieManager.removeAllCookies(null)
                        profile.cookieManager.flush()
                    }
                    runCatching { profile.webStorage.deleteAllData() }
                    store.deleteProfile(INCOGNITO_PROFILE_NAME)
                }
            }
        }
    }
}
