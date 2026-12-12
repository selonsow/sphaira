package com.sphaira.browser.browser

import android.annotation.SuppressLint
import android.content.Context
import android.content.MutableContextWrapper
import android.webkit.CookieManager
import android.webkit.WebSettings
import android.webkit.WebView
import androidx.core.content.ContextCompat
import androidx.webkit.ProfileStore
import androidx.webkit.UserAgentMetadata
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.sphaira.browser.R
import com.sphaira.browser.data.BrowserRepository
import com.sphaira.browser.data.PrefsManager
import com.sphaira.browser.data.PrivacyCleaner
import com.sphaira.browser.filger.TabMediaStore
import com.sphaira.browser.shield.ShieldEngine
import org.json.JSONObject

object SphairaWebViewFactory {
    private const val DESKTOP_UA =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/133.0.0.0 Safari/537.36"

    @Volatile
    private var defaultMobileUaMetadata: UserAgentMetadata? = null

    private fun buildDesktopUaMetadata(): UserAgentMetadata =
        UserAgentMetadata.Builder()
            .setMobile(false)
            .setPlatform("Windows")
            .setPlatformVersion("15.0.0")
            .setArchitecture("x86")
            .setBitness(64)
            .setModel("")
            .setWow64(false)
            .build()

    @SuppressLint("SetJavaScriptEnabled")
    fun createWebView(
        context: Context,
        tab: BrowserTab,
        prefs: PrefsManager,
        repository: BrowserRepository,
        shieldEngine: ShieldEngine,
        mediaStore: TabMediaStore,
        onShieldBlocked: (BrowserTab) -> Unit,
        onPickerSelected: (host: String, selector: String) -> Unit,
    ): WebView {
        val wv = SphairaWebView(MutableContextWrapper(context))
        wv.setBackgroundColor(ContextCompat.getColor(context, R.color.sph_surface))

        // True Incognito isolation via AndroidX WebKit Multi-Profile API when supported
        if (tab.isIncognito && WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) {
            runCatching {
                ProfileStore.getInstance().getOrCreateProfile(PrivacyCleaner.INCOGNITO_PROFILE_NAME)
                WebViewCompat.setProfile(wv, PrivacyCleaner.INCOGNITO_PROFILE_NAME)
            }
        }

        applySettings(wv, tab, prefs)
        wv.addJavascriptInterface(
            ShieldJsBridge(tab, prefs, repository, shieldEngine, onShieldBlocked),
            "__sphairaShieldBridge",
        )
        attachDocumentStartBridges(context, wv, tab, prefs, mediaStore, onPickerSelected)
        return wv
    }

    @SuppressLint("SetJavaScriptEnabled")
    fun applySettings(wv: WebView, tab: BrowserTab, prefs: PrefsManager, blockScripts: Boolean = false) {
        val s = wv.settings
        s.javaScriptEnabled = !blockScripts
        s.domStorageEnabled = !tab.isIncognito || WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)
        s.databaseEnabled = !tab.isIncognito
        s.allowFileAccess = false
        s.allowContentAccess = false
        s.mediaPlaybackRequiresUserGesture = true
        s.javaScriptCanOpenWindowsAutomatically = !prefs.blockPopups
        s.setSupportMultipleWindows(true)
        s.builtInZoomControls = true
        s.displayZoomControls = false
        s.useWideViewPort = true
        s.loadWithOverviewMode = true
        s.textZoom = prefs.textZoom
        s.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
        s.cacheMode = if (tab.isIncognito && !WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) {
            WebSettings.LOAD_NO_CACHE
        } else {
            WebSettings.LOAD_DEFAULT
        }
        s.userAgentString = if (tab.desktopMode) DESKTOP_UA else WebSettings.getDefaultUserAgent(wv.context)
        wv.setInitialScale(0)

        // Real Desktop Client Hints (Sec-CH-UA-Mobile: ?0, Sec-CH-UA-Platform: "Windows")
        if (WebViewFeature.isFeatureSupported(WebViewFeature.USER_AGENT_METADATA)) {
            runCatching {
                if (defaultMobileUaMetadata == null) {
                    defaultMobileUaMetadata = WebSettingsCompat.getUserAgentMetadata(s)
                }
                if (tab.desktopMode) {
                    WebSettingsCompat.setUserAgentMetadata(s, buildDesktopUaMetadata())
                } else {
                    defaultMobileUaMetadata?.let { WebSettingsCompat.setUserAgentMetadata(s, it) }
                }
            }
        }

        // Third-party cookie guard
        runCatching {
            val cm = if (tab.isIncognito && WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) {
                WebViewCompat.getProfile(wv).cookieManager
            } else {
                CookieManager.getInstance()
            }
            cm.setAcceptCookie(true)
            cm.setAcceptThirdPartyCookies(wv, !prefs.blockThirdPartyCookies)
        }

        // Algorithmic darkening (modern Android 13+ WebView)
        if (WebViewFeature.isFeatureSupported(WebViewFeature.ALGORITHMIC_DARKENING)) {
            runCatching {
                WebSettingsCompat.setAlgorithmicDarkeningAllowed(s, prefs.forceDarkWeb)
            }
        }
    }

    private fun attachDocumentStartBridges(
        context: Context,
        wv: WebView,
        tab: BrowserTab,
        prefs: PrefsManager,
        mediaStore: TabMediaStore,
        onPickerSelected: (host: String, selector: String) -> Unit,
    ) {
        // Secure WebMessageListener for Native Filger Media Sniffer (fetch/XHR/DOM)
        if (WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)) {
            runCatching {
                WebViewCompat.addWebMessageListener(
                    wv,
                    "sphairaMedia",
                    setOf("*"),
                ) { _, message, sourceOrigin, _, _ ->
                    val raw = message.data ?: return@addWebMessageListener
                    runCatching {
                        val obj = JSONObject(raw)
                        val url = obj.optString("url", "")
                        if (url.isBlank()) return@runCatching
                        val headers = mutableMapOf<String, String>()
                        val ref = obj.optString("referer", "").ifBlank { sourceOrigin.toString() }
                        if (ref.startsWith("http")) headers["Referer"] = ref
                        headers["User-Agent"] = wv.settings.userAgentString.orEmpty()
                        if (!tab.isIncognito) {
                            val ck = runCatching { CookieManager.getInstance().getCookie(url) }.getOrNull()
                            if (!ck.isNullOrBlank()) headers["Cookie"] = ck
                        }
                        mediaStore.captureIfMedia(
                            tabId = tab.id,
                            url = url,
                            contentType = obj.optString("contentType", ""),
                            contentLength = obj.optString("contentLength", "").toLongOrNull() ?: 0L,
                            contentRange = obj.optString("contentRange", ""),
                            contentDisposition = obj.optString("contentDisposition", ""),
                            headers = headers,
                            source = obj.optString("source", "js"),
                            explicitCategory = obj.optString("category", ""),
                            explicitLang = obj.optString("lang", ""),
                        )
                    }
                }
            }

            // Secure WebMessageListener for Via-style Element Picker
            runCatching {
                WebViewCompat.addWebMessageListener(
                    wv,
                    "sphairaPicker",
                    setOf("*"),
                ) { _, message, _, _, _ ->
                    val raw = message.data ?: return@addWebMessageListener
                    runCatching {
                        val obj = JSONObject(raw)
                        if (obj.optString("type") == "SELECTED") {
                            val sel = obj.optString("selector", "")
                            val host = obj.optString("host", "")
                            if (sel.isNotBlank() && host.isNotBlank()) {
                                onPickerSelected(host, sel)
                            }
                        }
                    }
                }
            }
        }

        // Inject Privacy Shield + Shield Scriptlets v2 + Media Sniffer at document_start across all frames
        if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
            val isAggressive = prefs.shieldMode == com.sphaira.browser.shield.ShieldMode.AGGRESSIVE
            val shieldCfg =
                "window.__sphairaShieldConfig={shieldsEnabled:${prefs.globalShieldsEnabled},blockAds:${prefs.blockAdsAndTrackers},antiFingerprint:${prefs.antiFingerprinting},blockWebRtc:${prefs.blockWebRtc},blockPopups:${prefs.blockPopups},blockBeacon:${prefs.blockAdsAndTrackers},aggressive:$isAggressive};"
            val privacyJs = runCatching {
                context.assets.open("js/privacy_shield.js").bufferedReader().use { it.readText() }
            }.getOrDefault("")
            val scriptletsJs = runCatching {
                context.assets.open("js/shield_scriptlets.js").bufferedReader().use { it.readText() }
            }.getOrDefault("")
            val snifferJs = runCatching {
                context.assets.open("js/media_sniffer.js").bufferedReader().use { it.readText() }
            }.getOrDefault("")
            val desktopJs = runCatching {
                context.assets.open("js/desktop_mode.js").bufferedReader().use { it.readText() }
            }.getOrDefault("")

            val combinedShield = buildString {
                append(shieldCfg).append('\n')
                if (privacyJs.isNotBlank()) append(privacyJs).append('\n')
                if (scriptletsJs.isNotBlank()) append(scriptletsJs)
            }
            if (combinedShield.isNotBlank()) {
                runCatching { WebViewCompat.addDocumentStartJavaScript(wv, combinedShield, setOf("*")) }
            }
            if (snifferJs.isNotBlank()) {
                runCatching { WebViewCompat.addDocumentStartJavaScript(wv, snifferJs, setOf("*")) }
            }
            if (desktopJs.isNotBlank()) {
                runCatching { WebViewCompat.addDocumentStartJavaScript(wv, desktopJs, setOf("*")) }
            }
        }
    }
}
