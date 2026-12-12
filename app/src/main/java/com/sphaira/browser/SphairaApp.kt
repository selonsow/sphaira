package com.sphaira.browser

import android.app.Application
import androidx.appcompat.app.AppCompatDelegate
import com.sphaira.browser.browser.BrowserTab
import com.sphaira.browser.browser.TabManager
import com.sphaira.browser.data.BrowserRepository
import com.sphaira.browser.data.FaviconManager
import com.sphaira.browser.data.IncognitoLockManager
import com.sphaira.browser.data.PrefsManager
import com.sphaira.browser.data.SphairaDatabaseHelper
import com.sphaira.browser.features.DownloadController
import com.sphaira.browser.filger.FilgerApiClient
import com.sphaira.browser.filger.TabMediaStore
import com.sphaira.browser.network.WebViewProxyManager
import com.sphaira.browser.shield.FilterListUpdater
import com.sphaira.browser.shield.ShieldEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class SphairaApp : Application() {
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    lateinit var prefs: PrefsManager
        private set
    lateinit var dbHelper: SphairaDatabaseHelper
        private set
    lateinit var repository: BrowserRepository
        private set
    lateinit var shieldEngine: ShieldEngine
        private set
    lateinit var proxyManager: WebViewProxyManager
        private set
    lateinit var filterUpdater: FilterListUpdater
        private set
    lateinit var tabMediaStore: TabMediaStore
        private set
    lateinit var filgerApi: FilgerApiClient
        private set
    lateinit var downloadController: DownloadController
        private set
    lateinit var incognitoLockManager: IncognitoLockManager
        private set
    lateinit var faviconManager: FaviconManager
        private set
    lateinit var tabManager: TabManager
        private set

    var onShieldBlockedCallback: ((BrowserTab) -> Unit)? = null
    var onPickerSelectedCallback: ((host: String, selector: String) -> Unit)? = null

    override fun onCreate() {
        super.onCreate()
        prefs = PrefsManager(this)
        applyThemeMode(prefs.themeMode)

        dbHelper = SphairaDatabaseHelper(this)
        repository = BrowserRepository(dbHelper)
        shieldEngine = ShieldEngine()
        proxyManager = WebViewProxyManager(this, prefs)
        filterUpdater = FilterListUpdater(this, repository, shieldEngine) { proxyManager.buildOkHttpClient() }
        tabMediaStore = TabMediaStore(
            httpClientProvider = { proxyManager.buildOkHttpClient() },
            filgerServerUrlProvider = { prefs.filgerServerUrl },
            filterSegmentsProvider = { prefs.filgerFilterSegments },
        )
        filgerApi = FilgerApiClient(prefs) { proxyManager.buildOkHttpClient() }
        downloadController = DownloadController(this, repository) { proxyManager.buildOkHttpClient() }
        incognitoLockManager = IncognitoLockManager(prefs)
        faviconManager = FaviconManager(this) { proxyManager.buildOkHttpClient() }
        tabManager = TabManager(
            mediaStore = tabMediaStore,
            onLastIncognitoClosed = {
                incognitoLockManager.policy.onAllIncognitoTabsClosed()
            },
        )

        // Apply saved DoH/Proxy config and load built-in + cached filter lists off main thread,
        // then silently sync stale/missing community filter lists (EasyList/EasyPrivacy/AdGuard/uBO/ABPindo)
        proxyManager.applyCurrentConfig()
        appScope.launch(Dispatchers.IO) {
            val subs = repository.getFilterSubscriptions()
            shieldEngine.loadAllEnabled(this@SphairaApp, subs)
            runCatching { filterUpdater.autoUpdateIfStale() }
        }
    }

    fun applyThemeMode(mode: String) {
        val nightMode = when (mode) {
            "light" -> AppCompatDelegate.MODE_NIGHT_NO
            "system" -> AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM
            else -> AppCompatDelegate.MODE_NIGHT_YES
        }
        AppCompatDelegate.setDefaultNightMode(nightMode)
    }
}
