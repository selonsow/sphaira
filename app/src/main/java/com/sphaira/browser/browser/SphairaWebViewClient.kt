package com.sphaira.browser.browser

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.view.View
import android.webkit.CookieManager
import android.webkit.GeolocationPermissions
import android.webkit.PermissionRequest
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import com.sphaira.browser.data.BrowserRepository
import com.sphaira.browser.data.PrefsManager
import com.sphaira.browser.features.UserscriptEngine
import com.sphaira.browser.filger.TabMediaStore
import com.sphaira.browser.shield.ResourceType
import com.sphaira.browser.shield.ShieldEngine
import com.sphaira.browser.shield.ShieldSurrogates
import com.sphaira.browser.shield.TrackingParamCleaner
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class SphairaWebViewClient(
    private val context: Context,
    private val tab: BrowserTab,
    private val prefs: PrefsManager,
    private val repository: BrowserRepository,
    private val shieldEngine: ShieldEngine,
    private val mediaStore: TabMediaStore,
    private val scope: CoroutineScope,
    private val callbacks: BrowserCallbacks,
) : WebViewClient() {

    interface BrowserCallbacks {
        fun onPageStarted(tab: BrowserTab, url: String)
        fun onPageFinished(tab: BrowserTab, url: String)
        fun onBlockedCountChanged(tab: BrowserTab)
        fun onExternalSchemeRequested(url: String)
        fun onPopupBlocked(url: String)
    }

    private val httpFallbackHosts = HashSet<String>()

    // Tracked directly on IO thread during shouldInterceptRequest(isMainFrame=true)
    // to eliminate the preload race condition before onPageStarted runs on Main thread.
    @Volatile
    private var currentMainFrameUrl: String = tab.url

    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
        val rawUrl = request.url?.toString() ?: return false
        val scheme = request.url?.scheme?.lowercase().orEmpty()

        // Guard non-HTTP(S) external app schemes (intent://, market://, tel:, mailto:)
        if (scheme !in setOf("http", "https", "about", "data", "javascript")) {
            callbacks.onExternalSchemeRequested(rawUrl)
            return true
        }

        // Clean tracking query parameters (utm_*, fbclid, gclid, etc.)
        var targetUrl = if (prefs.stripTrackingParams) TrackingParamCleaner.clean(rawUrl) else rawUrl

        val activePageUrl = currentMainFrameUrl.ifBlank { tab.url }
        val activeHost = UrlUtils.extractHost(activePageUrl)
        val activeSiteCfg = repository.getSiteShieldSync(activeHost, prefs)

        // Block popunder / ad-domain forced redirects even on user clicks
        if (request.isForMainFrame &&
            shieldEngine.shouldBlockNavigation(
                targetUrl = targetUrl,
                currentPageUrl = activePageUrl,
                shieldsEnabled = activeSiteCfg.shieldsEnabled,
                blockPopups = activeSiteCfg.blockPopups,
                mode = prefs.shieldMode,
            )
        ) {
            val blockedHost = UrlUtils.extractHost(targetUrl)
            tab.recordBlocked(blockedHost)
            prefs.incrementBlockedCount(1L)
            scope.launch(Dispatchers.Main) {
                callbacks.onBlockedCountChanged(tab)
                callbacks.onPopupBlocked(targetUrl)
            }
            return true
        }

        // HTTPS-Only upgrade unless host previously failed HTTPS
        val host = UrlUtils.extractHost(targetUrl)
        val siteCfg = repository.getSiteShieldSync(host, prefs)
        val enforceHttps = siteCfg.shieldsEnabled && siteCfg.httpsOnly && host !in httpFallbackHosts
        targetUrl = UrlUtils.upgradeToHttpsIfAllowed(targetUrl, enforceHttps)

        // When Desktop Mode is active, prevent redirects back to mobile subdomains (m.youtube.com, *.m.wikipedia.org)
        if (request.isForMainFrame && tab.desktopMode) {
            targetUrl = UrlUtils.toDesktopUrl(targetUrl)
        }

        if (targetUrl != rawUrl) {
            val extraHeaders = if (prefs.sendGpcHeader) mapOf("Sec-GPC" to "1", "DNT" to "1") else emptyMap()
            view.loadUrl(targetUrl, extraHeaders)
            return true
        }
        return false
    }

    override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
        val reqUrl = request.url?.toString() ?: return null
        val isMain = request.isForMainFrame

        if (isMain) {
            currentMainFrameUrl = reqUrl
            return null
        }

        val referer = request.requestHeaders.entries
            .firstOrNull { it.key.equals("Referer", true) }?.value.orEmpty()
        val pageUrl = currentMainFrameUrl.ifBlank { tab.url }.ifBlank { referer }
        val pageHost = UrlUtils.extractHost(pageUrl)
        val siteCfg = repository.getSiteShieldSync(pageHost, prefs)

        if (siteCfg.shieldsEnabled && siteCfg.blockAds) {
            val resType = ResourceType.infer(reqUrl, isMainFrame = false, headers = request.requestHeaders)
            val decision = shieldEngine.evaluate(
                requestUrl = reqUrl,
                pageUrl = pageUrl,
                resourceType = resType,
                shieldsEnabled = siteCfg.shieldsEnabled,
                blockAds = siteCfg.blockAds,
                mode = prefs.shieldMode,
            )
            if (decision.blocked) {
                val blockedHost = UrlUtils.extractHost(reqUrl)
                tab.recordBlocked(blockedHost)
                prefs.incrementBlockedCount(1L)
                scope.launch(Dispatchers.Main) {
                    callbacks.onBlockedCountChanged(tab)
                }
                return ShieldSurrogates.buildResponse(reqUrl, resType, decision.redirectToken)
            }
        }

        // Passive Native Filger Media Sniffer (never blocks or alters playback)
        if (request.method.equals("GET", ignoreCase = true)) {
            val reqHeaders = mutableMapOf<String, String>()
            request.requestHeaders.forEach { (k, v) ->
                if (k.equals("Referer", true) || k.equals("Origin", true) ||
                    k.equals("User-Agent", true) || k.equals("Accept-Language", true)
                ) {
                    reqHeaders[k] = v
                }
            }
            if (!reqHeaders.containsKey("Referer") && pageUrl.startsWith("http")) {
                reqHeaders["Referer"] = pageUrl
            }
            if (!tab.isIncognito) {
                val ck = runCatching { CookieManager.getInstance().getCookie(reqUrl) }.getOrNull()
                if (!ck.isNullOrBlank()) reqHeaders["Cookie"] = ck
            }
            mediaStore.captureIfMedia(
                tabId = tab.id,
                url = reqUrl,
                headers = reqHeaders,
                source = "network",
            )
        }

        return null
    }

    override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) {
        super.onPageStarted(view, url, favicon)
        currentMainFrameUrl = url
        tab.url = url
        tab.isHome = false
        tab.isLoading = true
        tab.resetPageStats()
        mediaStore.onPageNavigated(tab.id, url, tab.title)

        val host = UrlUtils.extractHost(url)
        val siteCfg = repository.getSiteShieldSync(host, prefs)
        SphairaWebViewFactory.applySettings(view, tab, prefs, blockScripts = siteCfg.shieldsEnabled && siteCfg.blockScripts)
        callbacks.onPageStarted(tab, url)

        // Early Desktop Mode viewport & navigator override
        if (tab.desktopMode) {
            injectDesktopModeScript(view)
        }

        // Early cosmetic injection to prevent ad flicker before page finishes loading
        if (siteCfg.shieldsEnabled && prefs.cosmeticFiltering) {
            scope.launch {
                val customRules = repository.getCustomCosmeticRules(host)
                val css = shieldEngine.getCosmeticCssForHost(host, customRules)
                if (css.isNotBlank()) injectStyle(view, "__sphaira_cosmetic", css)
            }
        }
    }

    override fun onPageFinished(view: WebView, url: String) {
        super.onPageFinished(view, url)
        currentMainFrameUrl = url
        tab.url = url
        tab.isLoading = false
        tab.progress = 100
        if (!view.title.isNullOrBlank()) {
            tab.title = view.title!!
            mediaStore.updatePageTitle(tab.id, tab.title)
        }
        callbacks.onPageFinished(tab, url)

        // Save regular browsing history only (never Incognito)
        if (!tab.isIncognito && url.startsWith("http")) {
            scope.launch { repository.addHistory(tab.title, url) }
        }

        // Inject Cosmetic CSS (Shields + Element Picker) + Desktop Mode viewport + Userscripts + Force Dark CSS fallback
        if (tab.desktopMode) {
            injectDesktopModeScript(view)
        }
        val host = UrlUtils.extractHost(url)
        scope.launch {
            val siteCfg = repository.getSiteShieldSync(host, prefs)
            if (siteCfg.shieldsEnabled && prefs.cosmeticFiltering) {
                val customRules = repository.getCustomCosmeticRules(host)
                val css = shieldEngine.getCosmeticCssForHost(host, customRules)
                if (css.isNotBlank()) {
                    injectStyle(view, "__sphaira_cosmetic", css)
                }
            }
            val shouldForceDark = siteCfg.forceDark ?: prefs.forceDarkWeb
            if (shouldForceDark) {
                val darkCss = withContext(Dispatchers.IO) {
                    runCatching { context.assets.open("js/force_dark.css").bufferedReader().use { it.readText() } }
                        .getOrDefault("")
                }
                if (darkCss.isNotBlank()) injectStyle(view, "__sphaira_dark", darkCss)
            }
            val scripts = repository.getUserscripts()
            for (us in scripts) {
                if (UserscriptEngine.matchesUrl(us, url)) {
                    withContext(Dispatchers.Main) {
                        view.evaluateJavascript(us.code, null)
                    }
                }
            }
        }
    }

    private fun injectDesktopModeScript(view: WebView) {
        scope.launch {
            val js = withContext(Dispatchers.IO) {
                runCatching { context.assets.open("js/desktop_mode.js").bufferedReader().use { it.readText() } }
                    .getOrDefault("")
            }
            if (js.isNotBlank()) {
                withContext(Dispatchers.Main) {
                    view.evaluateJavascript(js, null)
                }
            }
        }
    }

    private suspend fun injectStyle(view: WebView, styleId: String, css: String) {
        val escaped = css.replace("\\", "\\\\").replace("'", "\\'").replace("\n", " ")
        val js = "(function(){var s=document.getElementById('$styleId');if(!s){s=document.createElement('style');s.id='$styleId';(document.head||document.documentElement).appendChild(s);}s.textContent='$escaped';})();"
        withContext(Dispatchers.Main) {
            view.evaluateJavascript(js, null)
        }
    }
}

class SphairaWebChromeClient(
    private val tab: BrowserTab,
    private val prefs: PrefsManager,
    private val repository: BrowserRepository,
    private val shieldEngine: ShieldEngine,
    private val onProgress: (Int) -> Unit,
    private val onTitle: (String) -> Unit,
    private val onIcon: (Bitmap) -> Unit = {},
    private val onPopupBlocked: (String) -> Unit,
    private val onOpenNewTab: (String) -> Unit,
    private val onFileChooser: (ValueCallback<Array<Uri>>, WebChromeClient.FileChooserParams) -> Boolean,
    private val onEnterFullscreen: (View, CustomViewCallback) -> Unit,
    private val onExitFullscreen: () -> Unit,
    private val onPermissionPrompt: (PermissionRequest) -> Unit,
) : WebChromeClient() {

    override fun onProgressChanged(view: WebView?, newProgress: Int) {
        tab.progress = newProgress
        onProgress(newProgress)
    }

    override fun onReceivedTitle(view: WebView?, title: String?) {
        if (!title.isNullOrBlank()) {
            tab.title = title
            onTitle(title)
        }
    }

    override fun onReceivedIcon(view: WebView?, icon: Bitmap?) {
        if (icon != null && !icon.isRecycled) {
            tab.favicon = icon
            onIcon(icon)
        }
    }

    override fun onCreateWindow(
        view: WebView?,
        isDialog: Boolean,
        isUserGesture: Boolean,
        resultMsg: android.os.Message?,
    ): Boolean {
        val host = UrlUtils.extractHost(tab.url)
        val siteCfg = repository.getSiteShieldSync(host, prefs)
        val hitTestUrl = view?.hitTestResult?.extra.orEmpty()
        if (siteCfg.shieldsEnabled && siteCfg.blockPopups) {
            if (!isUserGesture) {
                onPopupBlocked(hitTestUrl)
                return false
            }
            if (hitTestUrl.startsWith("http") &&
                shieldEngine.shouldBlockNavigation(hitTestUrl, tab.url, true, true, prefs.shieldMode)
            ) {
                tab.recordBlocked(UrlUtils.extractHost(hitTestUrl))
                prefs.incrementBlockedCount(1L)
                onPopupBlocked(hitTestUrl)
                return false
            }
        }
        if (hitTestUrl.startsWith("http")) {
            onOpenNewTab(hitTestUrl)
            return false
        }
        onPopupBlocked(hitTestUrl)
        return false
    }

    override fun onShowFileChooser(
        webView: WebView?,
        filePathCallback: ValueCallback<Array<Uri>>?,
        fileChooserParams: FileChooserParams?,
    ): Boolean {
        if (filePathCallback == null || fileChooserParams == null) return false
        return onFileChooser(filePathCallback, fileChooserParams)
    }

    override fun onShowCustomView(view: View?, callback: CustomViewCallback?) {
        if (view != null && callback != null) {
            onEnterFullscreen.invoke(view, callback)
        }
    }

    override fun onHideCustomView() {
        onExitFullscreen.invoke()
    }

    override fun onPermissionRequest(request: PermissionRequest?) {
        if (request != null) onPermissionPrompt(request)
    }

    override fun onGeolocationPermissionsShowPrompt(origin: String?, callback: GeolocationPermissions.Callback?) {
        // Privacy default: deny geolocation unless explicitly granted
        callback?.invoke(origin, false, false)
    }
}
