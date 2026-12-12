package com.sphaira.browser.ui

import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.MutableContextWrapper
import android.content.pm.ActivityInfo
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import android.text.Editable
import android.text.InputType
import android.text.TextUtils
import android.text.TextWatcher
import android.view.GestureDetector
import android.view.Gravity
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.ImageView
import androidx.lifecycle.LifecycleCoroutineScope
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.webkit.CookieManager
import android.webkit.PermissionRequest
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.sphaira.browser.R
import com.sphaira.browser.SphairaApp
import com.sphaira.browser.browser.BrowserTab
import com.sphaira.browser.browser.SphairaWebChromeClient
import com.sphaira.browser.browser.SphairaWebView
import com.sphaira.browser.browser.SphairaWebViewClient
import com.sphaira.browser.browser.SphairaWebViewFactory
import com.sphaira.browser.browser.TabManager
import com.sphaira.browser.browser.UrlUtils
import com.sphaira.browser.data.FaviconManager
import com.sphaira.browser.data.NetworkMode
import com.sphaira.browser.data.PrivacyCleaner
import com.sphaira.browser.data.SearchEngine
import com.sphaira.browser.data.SpeedDialItem
import com.sphaira.browser.databinding.ActivityMainBinding
import com.sphaira.browser.databinding.ItemSpeedDialBinding
import com.sphaira.browser.databinding.ItemSuggestionBinding
import com.sphaira.browser.filger.FilgerSendDownloadRequest
import java.net.URLEncoder
import java.text.NumberFormat
import kotlin.math.abs
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var app: SphairaApp
    private lateinit var tabManager: TabManager
    private lateinit var speedDialAdapter: SpeedDialAdapter
    private lateinit var suggestionAdapter: SuggestionAdapter

    private var suggestionJob: Job? = null
    private var filePathCallback: ValueCallback<Array<Uri>>? = null
    private var customView: View? = null
    private var customViewCallback: WebChromeClient.CustomViewCallback? = null
    private var pickerHost: String = ""
    private var pickerSelector: String = ""
    private var isCapsuleCollapsed: Boolean = false
    private var isDockAnimating: Boolean = false
    private var dockAnimGeneration: Int = 0
    private lateinit var scrollCollapsePolicy: ScrollCollapsePolicy
    private var appliedThemePref: String = ""

    private val openUrlLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { res ->
        val url = res.data?.getStringExtra(EXTRA_OPEN_URL)
        if (res.resultCode == RESULT_OK && !url.isNullOrBlank()) {
            loadUrlInActiveTab(url)
        }
    }

    private val fileChooserLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { res ->
        val cb = filePathCallback
        filePathCallback = null
        if (cb == null) return@registerForActivityResult
        val uris = WebChromeClient.FileChooserParams.parseResult(res.resultCode, res.data)
        cb.onReceiveValue(uris)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        app = application as SphairaApp
        appliedThemePref = app.prefs.themeMode
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        tabManager = app.tabManager

        val density = resources.displayMetrics.density
        scrollCollapsePolicy = ScrollCollapsePolicy(
            collapseThresholdPx = (24 * density).toInt().coerceAtLeast(1),
            expandThresholdPx = (18 * density).toInt().coerceAtLeast(1),
            topExpandZonePx = (6 * density).toInt().coerceAtLeast(1),
            bottomGuardMarginPx = (28 * density).toInt().coerceAtLeast(1),
            minExtraSlackPx = (64 * density).toInt().coerceAtLeast(1),
        )

        app.tabMediaStore.onTabMediaChanged = { tabId, count ->
            runOnUiThread {
                if (tabManager.activeTab?.id == tabId) {
                    updateFilgerChip(count)
                }
            }
        }
        app.onShieldBlockedCallback = { blockedTab ->
            runOnUiThread {
                if (tabManager.activeTab?.id == blockedTab.id) {
                    updateShieldBadge(blockedTab)
                }
            }
        }
        app.onPickerSelectedCallback = { host, selector ->
            runOnUiThread {
                pickerHost = host
                pickerSelector = selector
                binding.pickerRuleCard.visibility = View.VISIBLE
                binding.tvPickerSelector.text = "$host##$selector"
            }
        }

        setupSwipeRefresh()
        setupSpeedDial()
        setupOmniboxOverlay()
        setupLiquidGlassBar()
        setupFindBar()
        setupPickerBar()
        setupIncognitoLockOverlay()
        setupBackNavigation()
        setupWindowInsets()

        val initialTab = tabManager.activeTab ?: tabManager.createTab(incognito = false, select = true)
        renderActiveTab(initialTab)
        if (savedInstanceState == null) {
            handleIncomingIntent(intent)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingIntent(intent)
    }

    private fun handleIncomingIntent(intent: Intent?) {
        if (intent?.action == Intent.ACTION_VIEW) {
            val url = intent.dataString
            if (!url.isNullOrBlank() && (url.startsWith("http://") || url.startsWith("https://"))) {
                captureActiveTabThumbnail()
                val parentId = tabManager.activeTab?.id
                val tab = tabManager.createTab(incognito = false, select = true, parentTabId = parentId)
                renderActiveTab(tab)
                loadUrlInActiveTab(url)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        if (app.prefs.themeMode != appliedThemePref) {
            recreate()
            return
        }
        refreshHomeStats()
        loadSpeedDials()
        tabManager.activeTab?.webView?.onResume()
        if (!app.prefs.autoHideCapsule && isCapsuleCollapsed) {
            setCapsuleCollapsed(false, immediate = true)
        }
        updatePrivacyAndLockState()
    }

    override fun onPause() {
        val active = tabManager.activeTab
        active?.webView?.onPause()
        val shouldProtect = active?.isIncognito == true ||
            (tabManager.hasIncognitoTabs() && app.incognitoLockManager.policy.isLocked)
        app.incognitoLockManager.applyWindowPrivacy(this, shouldProtect)
        super.onPause()
    }

    override fun onStop() {
        super.onStop()
        app.incognitoLockManager.policy.onAppBackgrounded(tabManager.hasIncognitoTabs())
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= TRIM_MEMORY_BACKGROUND) {
            tabManager.hibernateBackgroundTabs()
        }
    }

    override fun onDestroy() {
        binding.webViewContainer.removeAllViews()
        binding.fullscreenContainer.removeAllViews()
        app.tabMediaStore.onTabMediaChanged = null
        app.onShieldBlockedCallback = null
        app.onPickerSelectedCallback = null

        if (isFinishing) {
            val webViews = tabManager.getAllTabs().mapNotNull { it.webView }
            if (app.prefs.clearDataOnExit) {
                app.appScope.launch {
                    PrivacyCleaner.clearAllBrowsingData(
                        context = applicationContext,
                        repository = app.repository,
                        activeWebViews = webViews,
                    )
                }
            }
            tabManager.destroyAll()
        } else {
            // Detach baseContext and Activity listeners cleanly to prevent leaking old Activity during theme/language recreation
            tabManager.getAllTabs().mapNotNull { it.webView }.forEach { wv ->
                (wv as? SphairaWebView)?.onViewportHeightChanged = null
                wv.setOnScrollChangeListener(null)
                (wv.context as? MutableContextWrapper)?.baseContext = applicationContext
            }
        }
        super.onDestroy()
    }

    // --- Pull-to-Refresh (Strictly at top of webpage, scrollY == 0) ---

    private fun setupSwipeRefresh() {
        binding.swipeRefreshWeb.setProgressBackgroundColorSchemeColor(
            ContextCompat.getColor(this, R.color.sph_surface)
        )
        binding.swipeRefreshWeb.setColorSchemeColors(
            ContextCompat.getColor(this, R.color.sph_ios_blue)
        )

        binding.swipeRefreshWeb.setOnChildScrollUpCallback { _, _ ->
            val tab = tabManager.activeTab
            val wv = tab?.webView
            val pickerVisible = binding.pickerBar.visibility == View.VISIBLE
            tab == null || tab.isHome || wv == null || wv.scrollY > 0 || pickerVisible
        }

        binding.swipeRefreshWeb.setOnRefreshListener {
            val tab = tabManager.activeTab
            val wv = tab?.webView
            if (tab != null && !tab.isHome && wv != null) {
                wv.reload()
                lifecycleScope.launch {
                    delay(4500)
                    if (binding.swipeRefreshWeb.isRefreshing) {
                        binding.swipeRefreshWeb.isRefreshing = false
                    }
                }
            } else {
                binding.swipeRefreshWeb.isRefreshing = false
            }
        }
    }

    // --- Window Insets (Android 15 Edge-to-Edge Safe) ---

    private fun setupWindowInsets() {
        val baseExpLeft = binding.safariExpandedChrome.paddingLeft
        val baseExpTop = binding.safariExpandedChrome.paddingTop
        val baseExpRight = binding.safariExpandedChrome.paddingRight
        val baseExpBottom = binding.safariExpandedChrome.paddingBottom

        val baseCompactLeft = binding.compactCapsule.paddingLeft
        val baseCompactTop = binding.compactCapsule.paddingTop
        val baseCompactRight = binding.compactCapsule.paddingRight
        val baseCompactBottom = binding.compactCapsule.paddingBottom

        val baseOverlayLeft = binding.omniboxOverlay.paddingLeft
        val baseOverlayTop = binding.omniboxOverlay.paddingTop
        val baseOverlayRight = binding.omniboxOverlay.paddingRight
        val baseOverlayBottom = binding.omniboxOverlay.paddingBottom

        val baseLockLeft = binding.incognitoLockOverlay.paddingLeft
        val baseLockTop = binding.incognitoLockOverlay.paddingTop
        val baseLockRight = binding.incognitoLockOverlay.paddingRight
        val baseLockBottom = binding.incognitoLockOverlay.paddingBottom

        val dockLayoutWatcher = View.OnLayoutChangeListener { _, _, top, _, bottom, _, oldTop, _, oldBottom ->
            if (!isDockAnimating && (bottom - top) != (oldBottom - oldTop)) {
                syncContentBottomMargin()
            }
        }
        binding.safariExpandedChrome.addOnLayoutChangeListener(dockLayoutWatcher)
        binding.compactCapsule.addOnLayoutChangeListener(dockLayoutWatcher)

        ViewCompat.setOnApplyWindowInsetsListener(binding.rootContainer) { _, windowInsets ->
            val sys = windowInsets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            val ime = windowInsets.getInsets(WindowInsetsCompat.Type.ime())
            val bottomInset = maxOf(sys.bottom, ime.bottom)

            binding.browserRoot.setPadding(sys.left, sys.top, sys.right, 0)

            // Extend frosted Safari bottom bar seamlessly behind gesture nav bar & IME like real iPhone Safari
            binding.safariExpandedChrome.setPadding(
                baseExpLeft,
                baseExpTop,
                baseExpRight,
                baseExpBottom + bottomInset,
            )
            binding.compactCapsule.setPadding(
                baseCompactLeft,
                baseCompactTop,
                baseCompactRight,
                baseCompactBottom + bottomInset,
            )
            if (!isDockAnimating) {
                syncContentBottomMargin()
            }

            binding.omniboxOverlay.setPadding(
                baseOverlayLeft + sys.left,
                baseOverlayTop + sys.top,
                baseOverlayRight + sys.right,
                baseOverlayBottom + bottomInset,
            )

            binding.incognitoLockOverlay.setPadding(
                baseLockLeft + sys.left,
                baseLockTop + sys.top,
                baseLockRight + sys.right,
                baseLockBottom + sys.bottom,
            )

            windowInsets
        }
        ViewCompat.requestApplyInsets(binding.rootContainer)
    }

    // --- Safari Start Page (Favorites with Real Site Icons + Privacy Report) ---

    private fun setupSpeedDial() {
        speedDialAdapter = SpeedDialAdapter(
            faviconManager = app.faviconManager,
            scope = lifecycleScope,
            onOpen = { item -> loadUrlInActiveTab(item.url) },
            onAdd = { showAddSpeedDialDialog() },
            onDelete = { item ->
                SphairaDialog.showConfirm(
                    context = this,
                    title = getString(R.string.delete_shortcut_title, item.title),
                    positiveLabel = getString(R.string.delete),
                    destructive = true,
                    onConfirm = {
                        lifecycleScope.launch {
                            app.repository.deleteSpeedDial(item.id)
                            loadSpeedDials()
                        }
                    },
                )
            },
        )
        binding.rvSpeedDial.layoutManager = GridLayoutManager(this, 4)
        binding.rvSpeedDial.adapter = speedDialAdapter
        loadSpeedDials()
        refreshHomeStats()

        IosMotion.attachPressScale(binding.homeStatusPill, 0.97f)
        binding.homeStatusPill.setOnClickListener {
            startActivity(Intent(this, SettingsActivity::class.java))
        }
        IosMotion.attachPressScale(binding.btnCloseAllPrivateHome, 0.95f)
        binding.btnCloseAllPrivateHome.setOnClickListener {
            val next = tabManager.closeAllTabs(incognito = true)
            renderActiveTab(next)
            updatePrivacyAndLockState()
        }
    }

    private fun loadSpeedDials() {
        lifecycleScope.launch {
            speedDialAdapter.submit(app.repository.getSpeedDials())
        }
    }

    private fun refreshHomeStats() {
        binding.tvHomeStatsCount.text = NumberFormat.getIntegerInstance().format(app.prefs.totalBlockedCount)
        binding.tvHomeStats.text = when (app.prefs.networkMode) {
            NetworkMode.DOH -> getString(R.string.safari_privacy_doh_sub)
            NetworkMode.PROXY_HTTP, NetworkMode.PROXY_SOCKS5 -> getString(R.string.safari_privacy_proxy_sub)
            NetworkMode.DIRECT -> getString(R.string.safari_privacy_sub)
        }
    }

    private fun showAddSpeedDialDialog() {
        SphairaDialog.showInputs(
            context = this,
            title = getString(R.string.add_shortcut_title),
            fields = listOf(
                SphairaDialog.InputField(hint = getString(R.string.shortcut_title_hint)),
                SphairaDialog.InputField(
                    hint = getString(R.string.shortcut_url_hint),
                    inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI,
                ),
            ),
            positiveLabel = getString(R.string.save),
            onSubmit = { values ->
                val title = values.getOrNull(0)?.trim().orEmpty()
                val rawUrl = values.getOrNull(1)?.trim().orEmpty()
                if (title.isNotBlank() && rawUrl.isNotBlank()) {
                    val normalized = UrlUtils.resolveOmniboxInput(rawUrl, app.prefs.searchEngine, preferHttps = true)
                    lifecycleScope.launch {
                        app.repository.addSpeedDial(title, normalized, "#0A84FF")
                        loadSpeedDials()
                    }
                }
            },
        )
    }

    // --- Safari Address Focus Overlay ---

    private fun setupOmniboxOverlay() {
        suggestionAdapter = SuggestionAdapter { url ->
            closeOmniboxOverlay()
            loadUrlInActiveTab(url)
        }
        binding.rvSuggestions.layoutManager = LinearLayoutManager(this)
        binding.rvSuggestions.adapter = suggestionAdapter

        binding.btnOmniboxCopy.setOnClickListener {
            val url = tabManager.activeTab?.url.orEmpty()
            copyTextToClipboard(url)
            closeOmniboxOverlay()
        }
        binding.btnOmniboxShare.setOnClickListener {
            val tab = tabManager.activeTab ?: return@setOnClickListener
            closeOmniboxOverlay()
            shareCurrentPage(tab)
        }
        binding.btnOmniboxEdit.setOnClickListener {
            val url = tabManager.activeTab?.url.orEmpty()
            binding.etOmniboxInput.setText(url)
            binding.etOmniboxInput.setSelection(url.length)
            binding.etOmniboxInput.requestFocus()
        }

        binding.chipEngineDdg.setOnClickListener { searchWithQuickEngine("https://duckduckgo.com/?q=%s") }
        binding.chipEngineBrave.setOnClickListener { searchWithQuickEngine("https://search.brave.com/search?q=%s") }
        binding.chipEngineGithub.setOnClickListener { searchWithQuickEngine("https://github.com/search?q=%s") }
        binding.chipEngineYoutube.setOnClickListener { searchWithQuickEngine("https://m.youtube.com/results?search_query=%s") }

        binding.btnOmniboxCancel.setOnClickListener { closeOmniboxOverlay() }
        binding.btnOmniboxClear.setOnClickListener {
            if (binding.etOmniboxInput.text.isNullOrEmpty()) {
                closeOmniboxOverlay()
            } else {
                binding.etOmniboxInput.setText("")
            }
        }

        binding.etOmniboxInput.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) {
                queryLocalSuggestions(s?.toString().orEmpty())
            }
        })

        binding.etOmniboxInput.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_GO || actionId == EditorInfo.IME_ACTION_SEARCH || actionId == EditorInfo.IME_ACTION_DONE) {
                val input = binding.etOmniboxInput.text?.toString().orEmpty()
                if (input.isNotBlank()) {
                    val resolved = UrlUtils.resolveOmniboxInput(
                        rawInput = input,
                        searchEngine = app.prefs.searchEngine,
                        customSearchUrl = app.prefs.customSearchUrl,
                        preferHttps = app.prefs.httpsOnly,
                    )
                    closeOmniboxOverlay()
                    loadUrlInActiveTab(resolved)
                }
                true
            } else false
        }
    }

    private fun searchWithQuickEngine(template: String) {
        val raw = binding.etOmniboxInput.text?.toString()?.trim().orEmpty()
        val url = if (raw.isBlank()) {
            template.substringBefore("?").substringBefore("search")
        } else {
            val encoded = URLEncoder.encode(raw, "UTF-8")
            template.replace("%s", encoded)
        }
        closeOmniboxOverlay()
        loadUrlInActiveTab(url)
    }

    private fun openOmniboxOverlay() {
        val active = tabManager.activeTab
        val hasPage = active != null && !active.isHome && active.url.startsWith("http")
        if (hasPage) {
            binding.omniboxCurrentPageCard.visibility = View.VISIBLE
            binding.tvOmniboxCurrentTitle.text = active!!.title.ifBlank { UrlUtils.displayHost(active.url) }
            binding.tvOmniboxCurrentUrl.text = active.url
        } else {
            binding.omniboxCurrentPageCard.visibility = View.GONE
        }

        val activeEng = app.prefs.searchEngine
        styleEngineChip(binding.chipEngineDdg, activeEng == SearchEngine.DUCKDUCKGO)
        styleEngineChip(binding.chipEngineBrave, activeEng == SearchEngine.BRAVE)
        styleEngineChip(binding.chipEngineGithub, false)
        styleEngineChip(binding.chipEngineYoutube, false)

        val prefill = if (hasPage) active!!.url else ""
        IosMotion.showSmoothOverlay(binding.omniboxOverlay, slideY = 24f, duration = 210L)
        binding.etOmniboxInput.hint = getString(
            if (active?.isIncognito == true) R.string.incognito_search_hint else R.string.search_hint
        )
        binding.etOmniboxInput.setText(prefill)
        binding.etOmniboxInput.requestFocus()
        binding.etOmniboxInput.selectAll()
        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
        imm?.showSoftInput(binding.etOmniboxInput, InputMethodManager.SHOW_IMPLICIT)
        queryLocalSuggestions(prefill)
    }

    private fun styleEngineChip(chip: TextView, active: Boolean) {
        if (active) {
            chip.setBackgroundResource(R.drawable.bg_btn_inverted)
            chip.setTextColor(ContextCompat.getColor(this, R.color.sph_accent_on_solid))
        } else {
            chip.setBackgroundResource(R.drawable.bg_btn_outline)
            chip.setTextColor(ContextCompat.getColor(this, R.color.sph_text_primary))
        }
    }

    private fun closeOmniboxOverlay() {
        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
        imm?.hideSoftInputFromWindow(binding.etOmniboxInput.windowToken, 0)
        IosMotion.hideSmoothOverlay(binding.omniboxOverlay, slideY = 20f, duration = 160L)
    }

    private fun queryLocalSuggestions(query: String) {
        suggestionJob?.cancel()
        suggestionJob = lifecycleScope.launch {
            delay(80)
            val q = query.trim()
            val bookmarks = app.repository.getBookmarks(q).take(5)
                .map { SuggestionRow(it.title, it.url, isBookmark = true) }
            val history = app.repository.getHistory(q, limit = 10)
                .distinctBy { it.url }
                .filter { h -> bookmarks.none { it.url == h.url } }
                .take(8)
                .map { SuggestionRow(it.title, it.url, isBookmark = false) }
            val combined = bookmarks + history
            binding.tvOmniboxSuggestionsLabel.visibility = if (combined.isEmpty()) View.GONE else View.VISIBLE
            suggestionAdapter.submit(combined)
        }
    }

    // --- Authentic iPhone Safari Bottom Bar + Gestures + Smooth Auto-Collapse ---

    @SuppressLint("ClickableViewAccessibility")
    private fun setupLiquidGlassBar() {
        val gestureDetector = GestureDetector(
            this,
            object : GestureDetector.SimpleOnGestureListener() {
                override fun onFling(
                    e1: MotionEvent?,
                    e2: MotionEvent,
                    velocityX: Float,
                    velocityY: Float,
                ): Boolean {
                    if (e1 == null) return false
                    val dx = e2.x - e1.x
                    val dy = e2.y - e1.y
                    // Iconic iPhone Safari Swipe-UP on Address Bar -> Full-Screen Tab Overview
                    if (abs(dy) > abs(dx) && dy < -52 && velocityY < -180) {
                        openTabSwitcher()
                        return true
                    }
                    // Iconic iPhone Safari Swipe Left/Right on Address Bar -> Adjacent Tab
                    if (abs(dx) > abs(dy) && abs(dx) > 64 && abs(velocityX) > 200) {
                        switchAdjacentTab(if (dx < 0) 1 else -1)
                        return true
                    }
                    return false
                }
            },
        )

        binding.omniboxPill.setOnTouchListener { _, event ->
            gestureDetector.onTouchEvent(event)
            false
        }
        binding.omniboxPill.setOnClickListener { openOmniboxOverlay() }
        binding.compactCapsule.setOnClickListener { setCapsuleCollapsed(false) }

        // Left inside address bar: Shields / Site Privacy Settings
        binding.btnShield.setOnClickListener {
            val tab = tabManager.activeTab ?: return@setOnClickListener
            ShieldsBottomSheet(
                context = this,
                app = app,
                scope = lifecycleScope,
                tab = tab,
                onConfigChanged = {
                    updateChromeForTab(tab)
                    if (!tab.isHome) tab.webView?.reload()
                },
                onLaunchElementPicker = { startElementPicker() },
                onOpenFilterLists = { startActivity(Intent(this, FilterListsActivity::class.java)) },
            ).show()
        }

        // Right inside address bar: Reload / Stop
        binding.btnPillReload.setOnClickListener {
            val tab = tabManager.activeTab ?: return@setOnClickListener
            if (!tab.isHome) {
                val wv = tab.webView ?: return@setOnClickListener
                if (tab.isLoading) wv.stopLoading() else wv.reload()
            }
        }

        // Iconic 5-Icon iPhone Safari Bottom Toolbar: ‹  ›  ↑  📖  ⧉
        binding.btnNavBack.setOnClickListener {
            val tab = tabManager.activeTab ?: return@setOnClickListener
            if (!tab.isHome) {
                val wv = tab.webView
                if (wv != null && wv.canGoBack()) {
                    wv.goBack()
                } else {
                    captureActiveTabThumbnail()
                    tab.isHome = true
                    renderActiveTab(tab)
                }
            }
        }
        binding.btnNavBack.setOnLongClickListener {
            openUrlLauncher.launch(Intent(this, HistoryActivity::class.java))
            true
        }

        binding.btnNavForward.setOnClickListener {
            val tab = tabManager.activeTab ?: return@setOnClickListener
            val wv = tab.webView
            if (tab.isHome && wv != null && tab.url.isNotBlank()) {
                tab.isHome = false
                renderActiveTab(tab)
            } else if (wv != null && wv.canGoForward()) {
                wv.goForward()
            }
        }

        binding.btnNavShare.setOnClickListener { openMainMenu() }

        binding.btnNavBookmarks.setOnClickListener {
            openUrlLauncher.launch(Intent(this, BookmarksActivity::class.java))
        }
        binding.btnNavBookmarks.setOnLongClickListener {
            openUrlLauncher.launch(Intent(this, HistoryActivity::class.java))
            true
        }

        binding.btnNavTabs.setOnClickListener { openTabSwitcher() }
        binding.btnNavTabs.setOnLongClickListener {
            captureActiveTabThumbnail()
            val cur = tabManager.activeTab
            val newTab = tabManager.createTab(
                incognito = cur?.isIncognito == true,
                select = true,
                groupId = cur?.groupId,
            )
            renderActiveTab(newTab)
            true
        }

        // Circular Favicon Tab Group Strip Controls (^ Expand Popup · + Add Tab)
        binding.btnGroupExpand.setOnClickListener { openActiveTabGroupModal() }
        binding.btnGroupAddTab.setOnClickListener {
            val active = tabManager.activeTab ?: return@setOnClickListener
            captureActiveTabThumbnail()
            val newGrouped = tabManager.createTabInGroup(active, select = true)
            renderActiveTab(newGrouped)
        }

        IosMotion.attachPressScale(binding.btnFilgerChip, 0.94f)
        binding.btnFilgerChip.setOnClickListener { openFilgerSheet() }
    }

    private fun switchAdjacentTab(direction: Int) {
        val active = tabManager.activeTab ?: return
        val spaceTabs = when {
            active.isIncognito -> tabManager.getTabs(incognito = true)
            active.groupId != null -> tabManager.getTabsInGroup(active.groupId!!)
            else -> tabManager.getUngroupedRegularTabs()
        }
        if (spaceTabs.size <= 1) return
        val idx = spaceTabs.indexOfFirst { it.id == active.id }
        if (idx < 0) return
        captureActiveTabThumbnail()
        val target = spaceTabs[(idx + direction + spaceTabs.size) % spaceTabs.size]
        tabManager.selectTab(target.id)
        renderActiveTab(target)
        // Subtle Safari horizontal address pill slide cue
        val startOffset = if (direction > 0) 32f else -32f
        binding.floatingCapsule.translationX = startOffset
        binding.floatingCapsule.animate()
            .translationX(0f)
            .setDuration(200)
            .setInterpolator(IosMotion.EASE_OUT)
            .start()
    }

    private fun measureDockHeight(view: View): Int {
        if (view.visibility == View.VISIBLE && view.height > 0 && !view.isLayoutRequested) {
            return view.height
        }
        val parentWidth = binding.browserRoot.width.takeIf { it > 0 }
            ?: resources.displayMetrics.widthPixels
        val widthSpec = View.MeasureSpec.makeMeasureSpec(parentWidth, View.MeasureSpec.EXACTLY)
        val heightSpec = View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        view.measure(widthSpec, heightSpec)
        return view.measuredHeight
    }

    private fun currentDockDeltaPx(): Int {
        val expandedH = measureDockHeight(binding.safariExpandedChrome)
        val compactH = measureDockHeight(binding.compactCapsule)
        val fallback = (74 * resources.displayMetrics.density).toInt()
        return (expandedH - compactH).takeIf { it > 0 } ?: fallback
    }

    private fun syncContentBottomMargin(targetHeightPx: Int? = null) {
        val desired = (targetHeightPx ?: if (isCapsuleCollapsed) {
            measureDockHeight(binding.compactCapsule)
        } else {
            measureDockHeight(binding.safariExpandedChrome)
        }).coerceAtLeast(0)
        val lp = binding.contentFrame.layoutParams as? FrameLayout.LayoutParams ?: return
        if (lp.bottomMargin != desired) {
            lp.bottomMargin = desired
            binding.contentFrame.layoutParams = lp
            scrollCollapsePolicy.markViewportResized(SystemClock.uptimeMillis())
        }
    }

    private fun setCapsuleCollapsed(collapsed: Boolean, immediate: Boolean = false) {
        val active = tabManager.activeTab
        val allowCollapse = collapsed && app.prefs.autoHideCapsule && active != null && !active.isHome &&
            binding.pickerBar.visibility != View.VISIBLE
        if (isCapsuleCollapsed == allowCollapse && !isDockAnimating && !immediate) return

        dockAnimGeneration++
        val gen = dockAnimGeneration
        binding.safariExpandedChrome.animate().cancel()
        binding.compactCapsuleContent.animate().cancel()
        binding.btnFilgerChip.animate().cancel()

        val stateChanged = isCapsuleCollapsed != allowCollapse
        isCapsuleCollapsed = allowCollapse
        if (stateChanged || immediate) {
            scrollCollapsePolicy.markTransition(SystemClock.uptimeMillis())
        }

        if (immediate) {
            isDockAnimating = false
            if (allowCollapse) {
                binding.safariExpandedChrome.visibility = View.GONE
                binding.safariExpandedChrome.alpha = 1f
                binding.safariExpandedChrome.translationY = 0f
                binding.compactCapsule.visibility = View.VISIBLE
                binding.compactCapsuleContent.alpha = 1f
                binding.compactCapsuleContent.translationY = 0f
                binding.btnFilgerChip.visibility = View.GONE
            } else {
                binding.compactCapsule.visibility = View.GONE
                binding.compactCapsuleContent.alpha = 1f
                binding.compactCapsuleContent.translationY = 0f
                binding.safariExpandedChrome.visibility = View.VISIBLE
                binding.safariExpandedChrome.alpha = 1f
                binding.safariExpandedChrome.translationY = 0f
                if (active != null) {
                    renderTabGroupStrip(active)
                    if (app.tabMediaStore.getCount(active.id) > 0 && !active.isHome) {
                        binding.btnFilgerChip.visibility = View.VISIBLE
                        binding.btnFilgerChip.alpha = 1f
                    }
                }
            }
            syncContentBottomMargin()
            return
        }

        val density = resources.displayMetrics.density
        if (allowCollapse) {
            isDockAnimating = true
            val expandedH = measureDockHeight(binding.safariExpandedChrome)
            binding.compactCapsule.visibility = View.VISIBLE
            val compactH = measureDockHeight(binding.compactCapsule)
            val slideDistance = (expandedH - compactH).coerceAtLeast((48 * density).toInt()).toFloat()

            // Resize WebView once up-front while opaque safariExpandedChrome masks the newly revealed strip
            syncContentBottomMargin(compactH)

            binding.compactCapsuleContent.alpha = 0f
            binding.compactCapsuleContent.translationY = 4f * density
            binding.compactCapsuleContent.animate()
                .alpha(1f)
                .translationY(0f)
                .setStartDelay(55L)
                .setDuration(145L)
                .setInterpolator(IosMotion.EASE_OUT)
                .start()

            binding.safariExpandedChrome.visibility = View.VISIBLE
            binding.safariExpandedChrome.animate()
                .translationY(slideDistance)
                .alpha(0f)
                .setStartDelay(0L)
                .setDuration(195L)
                .setInterpolator(IosMotion.EASE_OUT)
                .withEndAction {
                    if (gen != dockAnimGeneration) return@withEndAction
                    binding.safariExpandedChrome.visibility = View.GONE
                    binding.safariExpandedChrome.translationY = 0f
                    binding.safariExpandedChrome.alpha = 1f
                    isDockAnimating = false
                    syncContentBottomMargin()
                }
                .start()

            if (binding.btnFilgerChip.visibility == View.VISIBLE) {
                binding.btnFilgerChip.animate()
                    .alpha(0f)
                    .setDuration(130L)
                    .withEndAction {
                        if (gen == dockAnimGeneration && isCapsuleCollapsed) {
                            binding.btnFilgerChip.visibility = View.GONE
                        }
                    }
                    .start()
            }
        } else {
            isDockAnimating = true
            if (active != null) {
                renderTabGroupStrip(active)
            }
            val wasExpandedVisible = binding.safariExpandedChrome.visibility == View.VISIBLE
            binding.safariExpandedChrome.visibility = View.VISIBLE
            val expandedH = measureDockHeight(binding.safariExpandedChrome)
            val compactH = measureDockHeight(binding.compactCapsule)
            val slideDistance = (expandedH - compactH).coerceAtLeast((48 * density).toInt()).toFloat()

            if (!wasExpandedVisible) {
                binding.safariExpandedChrome.translationY = slideDistance
                binding.safariExpandedChrome.alpha = 0f
            }

            binding.compactCapsuleContent.animate()
                .alpha(0f)
                .setStartDelay(0L)
                .setDuration(90L)
                .setInterpolator(IosMotion.EASE_OUT)
                .start()

            binding.safariExpandedChrome.animate()
                .translationY(0f)
                .alpha(1f)
                .setStartDelay(0L)
                .setDuration(210L)
                .setInterpolator(IosMotion.EASE_OUT)
                .withEndAction {
                    if (gen != dockAnimGeneration) return@withEndAction
                    binding.compactCapsule.visibility = View.GONE
                    binding.compactCapsuleContent.alpha = 1f
                    binding.compactCapsuleContent.translationY = 0f
                    isDockAnimating = false
                    // Resize WebView once after opaque safariExpandedChrome settles cleanly in place
                    syncContentBottomMargin()
                }
                .start()

            if (active != null && app.tabMediaStore.getCount(active.id) > 0 && !active.isHome) {
                binding.btnFilgerChip.visibility = View.VISIBLE
                binding.btnFilgerChip.alpha = 0f
                binding.btnFilgerChip.animate()
                    .alpha(1f)
                    .setDuration(180L)
                    .setInterpolator(IosMotion.EASE_OUT)
                    .start()
            }
        }
    }

    private fun renderTabGroupStrip(activeTab: BrowserTab) {
        val gid = activeTab.groupId
        val groupInfo = if (gid != null) tabManager.getGroup(gid) else null
        val groupTabs = if (gid != null) tabManager.getTabsInGroup(gid) else emptyList()
        val shouldShow = gid != null && (groupTabs.size >= 2 || groupInfo?.isExplicit == true)
        if (!shouldShow) {
            binding.tabGroupStrip.visibility = View.GONE
            return
        }

        val density = resources.displayMetrics.density
        val dp = { v: Int -> (v * density).toInt() }
        val primaryTint = ContextCompat.getColor(
            this,
            if (activeTab.isIncognito) R.color.sph_incognito_text else R.color.sph_text_primary,
        )
        binding.btnGroupExpand.imageTintList = ColorStateList.valueOf(primaryTint)
        binding.btnGroupAddTab.imageTintList = ColorStateList.valueOf(primaryTint)

        binding.tabGroupChipsRow.removeAllViews()
        for (t in groupTabs) {
            val isCurrent = t.id == activeTab.id

            // Exact Screenshot 2 Circular Favicon Slot:
            // Active = crisp iOS Blue circular ring + small corner × badge; Inactive = clean circular favicon bubble
            val slot = FrameLayout(this).apply {
                clipChildren = false
                clipToPadding = false
                layoutParams = LinearLayout.LayoutParams(dp(38), dp(38)).apply {
                    marginEnd = dp(8)
                }
            }

            val circleSize = if (isCurrent) dp(34) else dp(30)
            val circle = FrameLayout(this).apply {
                setBackgroundResource(if (isCurrent) R.drawable.bg_group_circle_active else R.drawable.bg_group_circle_idle)
                clipToOutline = true
                layoutParams = FrameLayout.LayoutParams(circleSize, circleSize, Gravity.CENTER)
                setOnClickListener {
                    if (isCurrent) {
                        openActiveTabGroupModal()
                    } else {
                        captureActiveTabThumbnail()
                        tabManager.selectTab(t.id)
                        renderActiveTab(t)
                    }
                }
            }

            val iconIv = ImageView(this).apply {
                scaleType = ImageView.ScaleType.FIT_CENTER
                layoutParams = FrameLayout.LayoutParams(dp(18), dp(18), Gravity.CENTER)
            }
            bindTabStripFavicon(iconIv, t)
            circle.addView(iconIv)
            slot.addView(circle)

            if (isCurrent) {
                val closeHitBox = FrameLayout(this).apply {
                    layoutParams = FrameLayout.LayoutParams(dp(20), dp(20), Gravity.TOP or Gravity.END)
                    setOnClickListener {
                        val next = tabManager.closeTab(t.id)
                        renderActiveTab(next)
                        updatePrivacyAndLockState()
                    }
                }
                val closeBadge = ImageView(this).apply {
                    setImageResource(R.drawable.ic_close)
                    imageTintList = ColorStateList.valueOf(android.graphics.Color.WHITE)
                    setBackgroundResource(R.drawable.bg_group_circle_close)
                    scaleType = ImageView.ScaleType.CENTER_INSIDE
                    setPadding(dp(3), dp(3), dp(3), dp(3))
                    layoutParams = FrameLayout.LayoutParams(dp(15), dp(15), Gravity.TOP or Gravity.END)
                }
                closeHitBox.addView(closeBadge)
                slot.addView(closeHitBox)
            }

            IosMotion.attachPressScale(circle, 0.90f)
            binding.tabGroupChipsRow.addView(slot)
        }

        binding.tabGroupStrip.visibility = View.VISIBLE
    }

    private fun bindTabStripFavicon(iv: ImageView, tab: BrowserTab) {
        val builtIn = if (!tab.isHome) app.faviconManager.builtInDrawableForUrl(tab.url) else null
        val bmp = tab.favicon?.takeIf { !it.isRecycled }
            ?: if (!tab.isHome) app.faviconManager.getMemoryCached(tab.url) else null
        when {
            tab.isIncognito && tab.isHome -> {
                iv.setImageResource(R.drawable.ic_incognito)
                iv.imageTintList = ColorStateList.valueOf(ContextCompat.getColor(this, R.color.sph_incognito_muted))
            }
            tab.isHome -> {
                iv.setImageResource(R.drawable.ic_sphaira_brand)
                iv.imageTintList = null
            }
            builtIn != null -> {
                iv.setImageResource(builtIn)
                iv.imageTintList = null
            }
            bmp != null -> {
                iv.setImageBitmap(bmp)
                iv.imageTintList = null
            }
            else -> {
                iv.setImageResource(R.drawable.ic_site_globe)
                iv.imageTintList = null
            }
        }
    }

    private fun openActiveTabGroupModal() {
        val gid = tabManager.activeTab?.groupId ?: return
        captureActiveTabThumbnail()
        TabGroupDialog.show(
            context = this,
            tabManager = tabManager,
            faviconManager = app.faviconManager,
            groupId = gid,
            onSelectTab = { tabId ->
                val target = tabManager.selectTab(tabId) ?: return@show
                renderActiveTab(target)
                updatePrivacyAndLockState()
            },
            onCloseTab = { tabId ->
                val next = tabManager.closeTab(tabId)
                renderActiveTab(next)
                updatePrivacyAndLockState()
            },
            onAddTabToGroup = { targetGid ->
                captureActiveTabThumbnail()
                val t = tabManager.createTab(incognito = false, select = true, groupId = targetGid)
                renderActiveTab(t)
                updatePrivacyAndLockState()
            },
            onMutated = {
                tabManager.activeTab?.let { renderActiveTab(it) }
                updatePrivacyAndLockState()
            },
        )
    }

    private fun openFilgerSheet() {
        val tab = tabManager.activeTab ?: return
        FilgerGrabberBottomSheet(
            context = this,
            app = app,
            scope = lifecycleScope,
            tab = tab,
            onRescanDom = {
                tab.webView?.evaluateJavascript("window.__sphairaScanDomMedia && window.__sphairaScanDomMedia();", null)
            },
            onOpenUrlInNewTab = { url ->
                captureActiveTabThumbnail()
                val newTab = tabManager.createTab(incognito = false, select = true, parentTabId = tab.id)
                renderActiveTab(newTab)
                loadUrlInActiveTab(url)
            },
        ).show()
    }

    private fun openTabSwitcher() {
        captureActiveTabThumbnail()
        TabSwitcherBottomSheet(
            context = this,
            tabManager = tabManager,
            faviconManager = app.faviconManager,
            isIncognitoLocked = app.incognitoLockManager.policy.isLocked,
            onSelectTab = { tabId ->
                val target = tabManager.selectTab(tabId) ?: return@TabSwitcherBottomSheet
                renderActiveTab(target)
                updatePrivacyAndLockState()
            },
            onCloseTab = { tabId ->
                val next = tabManager.closeTab(tabId)
                renderActiveTab(next)
                updatePrivacyAndLockState()
            },
            onNewTab = { incognito, groupId ->
                if (incognito && app.incognitoLockManager.policy.isLocked && tabManager.hasIncognitoTabs()) {
                    requestUnlockForIncognito {
                        val t = tabManager.createTab(incognito = true, select = true)
                        renderActiveTab(t)
                        updatePrivacyAndLockState()
                    }
                } else {
                    val t = tabManager.createTab(incognito = incognito, select = true, groupId = groupId)
                    renderActiveTab(t)
                    updatePrivacyAndLockState()
                }
            },
            onCloseAll = { space ->
                val next = when (space) {
                    is TabSpace.Private -> tabManager.closeAllTabs(incognito = true)
                    is TabSpace.Regular -> tabManager.closeAllTabs(incognito = false)
                    is TabSpace.Group -> tabManager.closeTabGroup(space.groupId)
                }
                renderActiveTab(next)
                updatePrivacyAndLockState()
            },
            onGroupsMutated = {
                tabManager.activeTab?.let {
                    renderActiveTab(it)
                }
            },
            onRequestIncognitoUnlock = {
                requestUnlockForIncognito {
                    val firstInc = tabManager.getTabs(incognito = true).firstOrNull()
                    if (firstInc != null) {
                        tabManager.selectTab(firstInc.id)
                        renderActiveTab(firstInc)
                    }
                    updatePrivacyAndLockState()
                }
            },
        ).show()
    }

    private fun openMainMenu() {
        val tab = tabManager.activeTab ?: return
        val canInteract = !tab.isHome && tab.url.startsWith("http")

        lifecycleScope.launch {
            val bookmarked = canInteract && app.repository.isBookmarked(tab.url)
            val host = UrlUtils.extractHost(tab.url)
            val siteCfg = app.repository.getSiteShieldSync(host, app.prefs)
            val forceDarkActive = siteCfg.forceDark ?: app.prefs.forceDarkWeb

            MenuBottomSheet(
                context = this@MainActivity,
                pageTitle = if (canInteract) tab.title.ifBlank { UrlUtils.displayHost(tab.url) } else getString(R.string.brand_wordmark),
                pageUrl = if (canInteract) tab.url else "",
                pageFavicon = if (canInteract) tab.favicon else null,
                faviconManager = app.faviconManager,
                isBookmarked = bookmarked,
                isDesktopMode = tab.desktopMode,
                isForceDark = forceDarkActive,
                canInteractWithPage = canInteract,
                onCopyLink = { copyTextToClipboard(tab.url) },
                onShare = { shareCurrentPage(tab) },
                onOpenFilger = { openFilgerSheet() },
                onAction = { action -> handleMenuAction(action, tab) },
            ).show()
        }
    }

    private fun shareCurrentPage(tab: BrowserTab) {
        if (tab.isHome || !tab.url.startsWith("http")) return
        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, tab.title)
            putExtra(Intent.EXTRA_TEXT, tab.url)
        }
        startActivity(Intent.createChooser(shareIntent, getString(R.string.share)))
    }

    private fun handleMenuAction(action: MenuBottomSheet.MenuAction, tab: BrowserTab) {
        when (action) {
            MenuBottomSheet.MenuAction.TOGGLE_BOOKMARK -> {
                lifecycleScope.launch {
                    val saved = app.repository.toggleBookmark(tab.title, tab.url)
                    toast(getString(if (saved) R.string.bookmark_added else R.string.bookmark_removed))
                }
            }
            MenuBottomSheet.MenuAction.BOOKMARKS -> {
                openUrlLauncher.launch(Intent(this, BookmarksActivity::class.java))
            }
            MenuBottomSheet.MenuAction.HISTORY -> {
                openUrlLauncher.launch(Intent(this, HistoryActivity::class.java))
            }
            MenuBottomSheet.MenuAction.DOWNLOADS -> {
                startActivity(Intent(this, DownloadsActivity::class.java))
            }
            MenuBottomSheet.MenuAction.FIND_IN_PAGE -> openFindBar()
            MenuBottomSheet.MenuAction.TOGGLE_DESKTOP -> {
                tab.desktopMode = !tab.desktopMode
                tab.webView?.let { wv ->
                    SphairaWebViewFactory.applySettings(wv, tab, app.prefs)
                    val targetUrl = if (tab.desktopMode) {
                        UrlUtils.toDesktopUrl(tab.url)
                    } else {
                        UrlUtils.toMobileUrl(tab.url)
                    }
                    val headers = mutableMapOf("Cache-Control" to "no-cache")
                    if (app.prefs.sendGpcHeader) {
                        headers["Sec-GPC"] = "1"
                        headers["DNT"] = "1"
                    }
                    if (targetUrl.startsWith("http")) {
                        tab.url = targetUrl
                        wv.loadUrl(targetUrl, headers)
                    } else {
                        wv.reload()
                    }
                }
                toast(getString(if (tab.desktopMode) R.string.desktop_mode_on else R.string.mobile_mode_on))
            }
            MenuBottomSheet.MenuAction.TOGGLE_FORCE_DARK -> {
                app.prefs.forceDarkWeb = !app.prefs.forceDarkWeb
                tab.webView?.let { wv ->
                    SphairaWebViewFactory.applySettings(wv, tab, app.prefs)
                    wv.reload()
                }
                toast(getString(if (app.prefs.forceDarkWeb) R.string.force_dark_on else R.string.force_dark_off))
            }
            MenuBottomSheet.MenuAction.READER_MODE -> toggleReaderMode(tab)
            MenuBottomSheet.MenuAction.USERSCRIPTS -> {
                startActivity(Intent(this, UserscriptsActivity::class.java))
            }
            MenuBottomSheet.MenuAction.ELEMENT_PICKER -> startElementPicker()
            MenuBottomSheet.MenuAction.CLEAR_DATA -> showClearDataDialog()
            MenuBottomSheet.MenuAction.SETTINGS -> {
                startActivity(Intent(this, SettingsActivity::class.java))
            }
        }
    }

    private fun toggleReaderMode(tab: BrowserTab) {
        val wv = tab.webView ?: return
        val js = runCatching {
            assets.open("js/reader_mode.js").bufferedReader().use { it.readText() }
        }.getOrDefault("")
        if (js.isNotBlank()) {
            wv.evaluateJavascript(js, null)
        }
    }

    private fun showClearDataDialog() {
        SphairaDialog.showConfirm(
            context = this,
            title = getString(R.string.clear_data_title),
            message = getString(R.string.clear_data_msg),
            positiveLabel = getString(R.string.delete),
            destructive = true,
            onConfirm = {
                lifecycleScope.launch {
                    val webViews = tabManager.getAllTabs().mapNotNull { it.webView }
                    PrivacyCleaner.clearAllBrowsingData(
                        context = applicationContext,
                        repository = app.repository,
                        activeWebViews = webViews,
                    )
                    toast(getString(R.string.clear_data_done))
                }
            },
        )
    }

    // --- Find in Page ---

    private fun setupFindBar() {
        binding.etFindQuery.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) {
                val q = s?.toString().orEmpty()
                val wv = tabManager.activeTab?.webView ?: return
                if (q.isBlank()) {
                    wv.clearMatches()
                    binding.tvFindMatches.text = ""
                } else {
                    wv.findAllAsync(q)
                }
            }
        })
        binding.btnFindPrev.setOnClickListener { tabManager.activeTab?.webView?.findNext(false) }
        binding.btnFindNext.setOnClickListener { tabManager.activeTab?.webView?.findNext(true) }
        binding.btnFindClose.setOnClickListener { closeFindBar() }
    }

    private fun openFindBar() {
        val wv = tabManager.activeTab?.webView ?: return
        IosMotion.showSmoothOverlay(binding.findBar, slideY = -18f, duration = 180L)
        wv.setFindListener { activeOrdinal, count, _ ->
            binding.tvFindMatches.text = if (count > 0) "${activeOrdinal + 1}/$count" else "0/0"
        }
        binding.etFindQuery.requestFocus()
        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
        imm?.showSoftInput(binding.etFindQuery, InputMethodManager.SHOW_IMPLICIT)
    }

    private fun closeFindBar() {
        if (binding.findBar.visibility != View.VISIBLE) return
        IosMotion.hideSmoothOverlay(binding.findBar, slideY = -16f, duration = 150L)
        binding.etFindQuery.setText("")
        binding.tvFindMatches.text = ""
        tabManager.activeTab?.webView?.clearMatches()
        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
        imm?.hideSoftInputFromWindow(binding.etFindQuery.windowToken, 0)
    }

    // --- Interactive Element Picker ---

    private fun setupPickerBar() {
        binding.btnPickerParent.setOnClickListener {
            tabManager.activeTab?.webView?.evaluateJavascript(
                "window.__sphairaPickerParent && window.__sphairaPickerParent();",
                null,
            )
        }
        binding.btnPickerHide.setOnClickListener {
            val wv = tabManager.activeTab?.webView ?: return@setOnClickListener
            val host = pickerHost.ifBlank { UrlUtils.extractHost(tabManager.activeTab?.url) }
            val sel = pickerSelector
            wv.evaluateJavascript("window.__sphairaPickerHide && window.__sphairaPickerHide();") {
                if (host.isNotBlank() && sel.isNotBlank()) {
                    lifecycleScope.launch {
                        app.repository.addCustomCosmeticRule(host, sel)
                        toast(getString(R.string.element_hidden_permanently))
                    }
                }
                binding.pickerBar.visibility = View.GONE
                binding.pickerRuleCard.visibility = View.GONE
                pickerSelector = ""
            }
        }
        binding.btnPickerCancel.setOnClickListener { stopElementPicker() }
    }

    private fun startElementPicker() {
        val tab = tabManager.activeTab ?: return
        val wv = tab.webView ?: return
        if (tab.isHome || !tab.url.startsWith("http")) return
        setCapsuleCollapsed(false, immediate = true)
        pickerHost = UrlUtils.extractHost(tab.url)
        pickerSelector = ""
        binding.pickerRuleCard.visibility = View.GONE
        IosMotion.showSmoothOverlay(binding.pickerBar, slideY = -18f, duration = 180L)
        val js = runCatching {
            assets.open("js/element_picker.js").bufferedReader().use { it.readText() }
        }.getOrDefault("")
        if (js.isNotBlank()) {
            wv.evaluateJavascript(js, null)
        }
    }

    private fun stopElementPicker() {
        if (binding.pickerBar.visibility != View.VISIBLE) return
        IosMotion.hideSmoothOverlay(binding.pickerBar, slideY = -16f, duration = 150L)
        binding.pickerRuleCard.visibility = View.GONE
        pickerSelector = ""
        tabManager.activeTab?.webView?.evaluateJavascript(
            "window.__sphairaPickerStop && window.__sphairaPickerStop();",
            null,
        )
    }

    // --- Solid Opaque Private Lock Screen (Zero Content Bleed) ---

    private fun setupIncognitoLockOverlay() {
        binding.btnUnlockIncognito.setOnClickListener {
            requestUnlockForIncognito {
                updatePrivacyAndLockState()
            }
        }
        binding.btnWipeIncognito.setOnClickListener {
            val next = tabManager.closeAllTabs(incognito = true)
            renderActiveTab(next)
            updatePrivacyAndLockState()
        }
        binding.btnBackToRegular.setOnClickListener {
            val reg = tabManager.getTabs(incognito = false).firstOrNull()
                ?: tabManager.createTab(incognito = false, select = true)
            tabManager.selectTab(reg.id)
            renderActiveTab(reg)
            updatePrivacyAndLockState()
        }
    }

    private fun updatePrivacyAndLockState() {
        val active = tabManager.activeTab
        val viewingIncognito = active?.isIncognito == true
        val showLock = app.incognitoLockManager.policy.shouldShowLockOverlay(
            isViewingIncognito = viewingIncognito,
            hasIncognitoTabs = tabManager.hasIncognitoTabs(),
        )

        app.incognitoLockManager.applyWindowPrivacy(this, viewingIncognito || showLock)

        if (showLock) {
            binding.tvLockedTabCount.text = getString(R.string.locked_tab_count)
            binding.incognitoLockOverlay.visibility = View.VISIBLE
            binding.browserRoot.visibility = View.INVISIBLE
        } else {
            binding.incognitoLockOverlay.visibility = View.GONE
            if (customView == null) {
                binding.browserRoot.visibility = View.VISIBLE
            }
        }
    }

    private fun requestUnlockForIncognito(onUnlocked: () -> Unit) {
        app.incognitoLockManager.authenticate(
            activity = this,
            onSuccess = { onUnlocked() },
            onFallbackPinNeeded = { showPinUnlockDialog(onUnlocked) },
            onError = { err -> toast(err) },
        )
    }

    private fun showPinUnlockDialog(onUnlocked: () -> Unit) {
        SphairaDialog.showInputs(
            context = this,
            title = getString(R.string.biometric_prompt_title),
            fields = listOf(
                SphairaDialog.InputField(
                    hint = getString(R.string.pin_unlock_hint),
                    inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD,
                )
            ),
            positiveLabel = getString(R.string.open),
            onSubmit = { values ->
                val pin = values.firstOrNull().orEmpty()
                if (app.incognitoLockManager.verifyCustomPin(pin)) {
                    onUnlocked()
                } else {
                    toast(getString(R.string.pin_wrong))
                }
            },
        )
    }

    // --- Live Webpage Thumbnail Capture ---

    private fun captureActiveTabThumbnail() {
        val tab = tabManager.activeTab ?: return
        captureTabThumbnail(tab)
    }

    private fun captureTabThumbnail(tab: BrowserTab) {
        if (tab.isHome) return
        val wv = tab.webView ?: return
        val w = wv.width
        val h = wv.height
        if (w <= 0 || h <= 0) return

        runCatching {
            val targetW = 320
            val scale = targetW.toFloat() / w.toFloat()
            val targetH = (h * scale).toInt().coerceIn(220, 460)
            val bmp = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.RGB_565)
            val canvas = Canvas(bmp)
            canvas.scale(scale, scale)
            canvas.translate(-wv.scrollX.toFloat(), -wv.scrollY.toFloat())
            wv.draw(canvas)
            tab.updateThumbnail(bmp)
        }
    }

    // --- Core Tab & WebView Rendering ---

    private fun renderActiveTab(tab: BrowserTab) {
        stopElementPicker()
        closeFindBar()
        setCapsuleCollapsed(false, immediate = true)
        scrollCollapsePolicy.reset()
        binding.swipeRefreshWeb.isRefreshing = false
        binding.webViewContainer.removeAllViews()

        if (tab.isHome) {
            binding.swipeRefreshWeb.visibility = View.GONE
            binding.swipeRefreshWeb.isEnabled = false
            binding.homeView.visibility = if (tab.isIncognito) View.GONE else View.VISIBLE
            binding.incognitoHomeView.visibility = if (tab.isIncognito) View.VISIBLE else View.GONE
            refreshHomeStats()
        } else {
            binding.homeView.visibility = View.GONE
            binding.incognitoHomeView.visibility = View.GONE
            binding.swipeRefreshWeb.visibility = View.VISIBLE
            binding.swipeRefreshWeb.isEnabled = true

            val wv = ensureWebView(tab)
            (wv.parent as? ViewGroup)?.removeView(wv)
            binding.webViewContainer.addView(
                wv,
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT,
                ),
            )
            wv.onResume()
        }

        updateChromeForTab(tab)
        renderTabGroupStrip(tab)
        syncContentBottomMargin()
        updateFilgerChip(if (tab.isHome) 0 else app.tabMediaStore.getCount(tab.id))
        updatePrivacyAndLockState()
    }

    private fun ensureWebView(tab: BrowserTab): WebView {
        val existing = tab.webView
        val wv = if (existing != null) {
            (existing.context as? MutableContextWrapper)?.baseContext = this
            existing.setBackgroundColor(ContextCompat.getColor(this, R.color.sph_surface))
            existing
        } else {
            SphairaWebViewFactory.createWebView(
                context = this,
                tab = tab,
                prefs = app.prefs,
                repository = app.repository,
                shieldEngine = app.shieldEngine,
                mediaStore = app.tabMediaStore,
                onShieldBlocked = { blockedTab -> app.onShieldBlockedCallback?.invoke(blockedTab) },
                onPickerSelected = { host, selector -> app.onPickerSelectedCallback?.invoke(host, selector) },
            ).also { created ->
                tab.savedState?.let {
                    runCatching { created.restoreState(it) }
                    tab.savedState = null
                }
                tab.webView = created
            }
        }

        (wv as? SphairaWebView)?.onViewportHeightChanged = { _, _ ->
            if (tabManager.activeTab?.id == tab.id) {
                scrollCollapsePolicy.markViewportResized(SystemClock.uptimeMillis())
            }
        }

        // Always bind fresh Activity listeners (ensures clean callbacks after theme/language recreation)
        wv.setOnScrollChangeListener { _, _, scrollY, _, oldScrollY ->
            if (tabManager.activeTab?.id != tab.id) return@setOnScrollChangeListener
            if (!app.prefs.autoHideCapsule || tab.isHome) return@setOnScrollChangeListener
            val maxScroll = (wv as? SphairaWebView)?.maxVerticalScrollPx
                ?: ((wv.contentHeight * resources.displayMetrics.density).toInt() - wv.height).coerceAtLeast(0)
            val action = scrollCollapsePolicy.onScroll(
                scrollY = scrollY,
                oldScrollY = oldScrollY,
                maxScrollY = maxScroll,
                dockDeltaPx = currentDockDeltaPx(),
                isCollapsed = isCapsuleCollapsed,
                isAnimating = isDockAnimating,
                canScrollDown = wv.canScrollVertically(1),
                nowMs = SystemClock.uptimeMillis(),
            )
            when (action) {
                ScrollCollapsePolicy.Action.COLLAPSE -> setCapsuleCollapsed(true)
                ScrollCollapsePolicy.Action.EXPAND -> setCapsuleCollapsed(false)
                ScrollCollapsePolicy.Action.NONE -> Unit
            }
        }

        wv.webViewClient = SphairaWebViewClient(
            context = this,
            tab = tab,
            prefs = app.prefs,
            repository = app.repository,
            shieldEngine = app.shieldEngine,
            mediaStore = app.tabMediaStore,
            scope = lifecycleScope,
            callbacks = object : SphairaWebViewClient.BrowserCallbacks {
                override fun onPageStarted(tab: BrowserTab, url: String) {
                    if (tabManager.activeTab?.id == tab.id) {
                        setCapsuleCollapsed(false, immediate = true)
                        updateChromeForTab(tab)
                        renderTabGroupStrip(tab)
                        syncContentBottomMargin()
                    }
                }

                override fun onPageFinished(tab: BrowserTab, url: String) {
                    if (tabManager.activeTab?.id == tab.id) {
                        binding.swipeRefreshWeb.isRefreshing = false
                        updateChromeForTab(tab)
                        renderTabGroupStrip(tab)
                        lifecycleScope.launch {
                            delay(350)
                            if (tabManager.activeTab?.id == tab.id && !tab.isHome) {
                                captureTabThumbnail(tab)
                            }
                        }
                    } else if (tab.groupId != null && tab.groupId == tabManager.activeTab?.groupId) {
                        tabManager.activeTab?.let { renderTabGroupStrip(it) }
                    }
                }

                override fun onBlockedCountChanged(tab: BrowserTab) {
                    if (tabManager.activeTab?.id == tab.id) {
                        updateShieldBadge(tab)
                    }
                }

                override fun onExternalSchemeRequested(url: String) {
                    handleExternalScheme(url)
                }

                override fun onPopupBlocked(url: String) {
                    toast(getString(R.string.popup_blocked))
                }
            },
        )

        wv.webChromeClient = SphairaWebChromeClient(
            tab = tab,
            prefs = app.prefs,
            repository = app.repository,
            shieldEngine = app.shieldEngine,
            onProgress = { pct ->
                if (tabManager.activeTab?.id == tab.id) {
                    binding.progressBar.visibility = if (pct in 1..99) View.VISIBLE else View.GONE
                    binding.progressBar.progress = pct
                    if (pct >= 90 && binding.swipeRefreshWeb.isRefreshing) {
                        binding.swipeRefreshWeb.isRefreshing = false
                    }
                }
            },
            onTitle = {
                if (tabManager.activeTab?.id == tab.id) {
                    updateChromeForTab(tab)
                    renderTabGroupStrip(tab)
                } else if (tab.groupId != null && tab.groupId == tabManager.activeTab?.groupId) {
                    tabManager.activeTab?.let { renderTabGroupStrip(it) }
                }
            },
            onIcon = { bmp ->
                app.faviconManager.saveCapturedIcon(tab.url, bmp, tab.isIncognito)
                val cur = tabManager.activeTab
                if (cur != null && (cur.id == tab.id || (cur.groupId != null && cur.groupId == tab.groupId))) {
                    renderTabGroupStrip(cur)
                }
            },
            onPopupBlocked = { toast(getString(R.string.popup_blocked)) },
            onOpenNewTab = { url ->
                captureActiveTabThumbnail()
                val newTab = tabManager.createTab(
                    incognito = tab.isIncognito,
                    select = true,
                    groupId = tab.groupId,
                    parentTabId = tab.id,
                )
                renderActiveTab(newTab)
                loadUrlInActiveTab(url)
            },
            onFileChooser = { cb, params ->
                filePathCallback?.onReceiveValue(null)
                filePathCallback = cb
                runCatching {
                    fileChooserLauncher.launch(params.createIntent())
                    true
                }.getOrElse {
                    filePathCallback = null
                    false
                }
            },
            onEnterFullscreen = { view, cb -> showCustomFullscreenView(view, cb) },
            onExitFullscreen = { hideCustomFullscreenView() },
            onPermissionPrompt = { req -> showWebPermissionDialog(req) },
        )

        wv.setDownloadListener { url, userAgent, contentDisposition, mimeType, _ ->
            val cookies = if (!tab.isIncognito) {
                runCatching { CookieManager.getInstance().getCookie(url) }.getOrNull()
            } else null
            showDownloadChoiceDialog(
                url = url,
                userAgent = userAgent,
                contentDisposition = contentDisposition,
                mimeType = mimeType,
                cookies = cookies,
                referer = tab.url,
            )
        }

        wv.setOnLongClickListener {
            val hit = wv.hitTestResult
            val extra = hit.extra
            if (!extra.isNullOrBlank() && extra.startsWith("http")) {
                showLinkContextMenu(extra, tab.isIncognito)
                true
            } else false
        }

        return wv
    }

    private fun loadUrlInActiveTab(url: String) {
        val tab = tabManager.activeTab ?: tabManager.createTab(incognito = false, select = true)
        val effectiveUrl = if (tab.desktopMode) UrlUtils.toDesktopUrl(url) else url
        tab.isHome = false
        tab.url = effectiveUrl
        renderActiveTab(tab)
        val headers = if (app.prefs.sendGpcHeader) mapOf("Sec-GPC" to "1", "DNT" to "1") else emptyMap()
        tab.webView?.loadUrl(effectiveUrl, headers)
    }

    private fun openUrlInGroupTab(url: String) {
        val parent = tabManager.activeTab ?: return
        val child = tabManager.createTabInGroup(parent, select = false)
        child.isHome = false
        child.url = url
        child.title = UrlUtils.displayHost(url).ifBlank { url }
        val wv = ensureWebView(child)
        val headers = if (app.prefs.sendGpcHeader) mapOf("Sec-GPC" to "1", "DNT" to "1") else emptyMap()
        wv.loadUrl(url, headers)

        updateChromeForTab(parent)
        renderTabGroupStrip(parent)
        toast(getString(R.string.opened_in_group))
    }

    private fun updateChromeForTab(tab: BrowserTab) {
        val isInc = tab.isIncognito
        val isHome = tab.isHome || tab.url.isBlank()

        binding.rootContainer.setBackgroundColor(
            ContextCompat.getColor(this, if (isInc) R.color.sph_incognito_bg else R.color.sph_bg)
        )
        WindowInsetsHelper.applySystemBarAppearance(
            this,
            darkBackground = isInc || WindowInsetsHelper.isNightMode(this),
        )

        // Authentic iPhone Safari frosted bottom bar & floating address bar styling
        val dockBg = ContextCompat.getColor(
            this,
            if (isInc) R.color.sph_safari_bar_private_bg else R.color.sph_safari_bar_bg,
        )
        binding.safariExpandedChrome.setBackgroundColor(dockBg)
        binding.compactCapsule.setBackgroundColor(dockBg)
        binding.floatingCapsule.setBackgroundResource(
            if (isInc) R.drawable.bg_safari_address_bar_private else R.drawable.bg_safari_address_bar
        )

        val primaryColor = ContextCompat.getColor(this, if (isInc) R.color.sph_incognito_text else R.color.sph_text_primary)
        val secondaryColor = ContextCompat.getColor(this, if (isInc) R.color.sph_incognito_muted else R.color.sph_text_secondary)
        val iosBlue = ContextCompat.getColor(this, if (isInc) R.color.sph_incognito_text else R.color.sph_ios_blue)

        // 5-Icon Safari Toolbar States (‹  ›  ↑  📖  ⧉)
        val canGoBack = !isHome
        val canGoForward = (isHome && tab.url.isNotBlank() && tab.webView != null) || (tab.webView?.canGoForward() == true)

        binding.btnNavBack.isEnabled = canGoBack
        binding.btnNavBack.alpha = if (canGoBack) 1f else 0.28f
        binding.btnNavBack.imageTintList = ColorStateList.valueOf(iosBlue)

        binding.btnNavForward.isEnabled = canGoForward
        binding.btnNavForward.alpha = if (canGoForward) 1f else 0.28f
        binding.btnNavForward.imageTintList = ColorStateList.valueOf(iosBlue)

        binding.btnNavShare.imageTintList = ColorStateList.valueOf(iosBlue)
        binding.btnNavBookmarks.imageTintList = ColorStateList.valueOf(iosBlue)
        binding.btnNavTabs.imageTintList = ColorStateList.valueOf(iosBlue)

        if (isHome) {
            binding.ivLockIcon.visibility = View.GONE
            binding.tvUrlDisplay.text = getString(if (isInc) R.string.incognito_search_hint else R.string.search_hint)
            binding.tvUrlDisplay.setTextColor(secondaryColor)
            binding.tvUrlDisplay.setTypeface(null, Typeface.NORMAL)

            binding.btnPillReload.visibility = View.INVISIBLE
            binding.btnPillReload.isEnabled = false
            binding.tvCompactUrl.text = getString(R.string.brand_wordmark)
        } else {
            val isHttps = tab.url.startsWith("https://", ignoreCase = true)
            binding.ivLockIcon.visibility = View.VISIBLE
            binding.ivLockIcon.setImageResource(if (isHttps) R.drawable.ic_lock else R.drawable.ic_lock_open)
            binding.ivLockIcon.imageTintList = ColorStateList.valueOf(
                if (isHttps) secondaryColor else ContextCompat.getColor(this, R.color.sph_status_warn)
            )
            binding.ivCompactLock.setImageResource(if (isHttps) R.drawable.ic_lock else R.drawable.ic_lock_open)
            binding.ivCompactLock.imageTintList = ColorStateList.valueOf(
                if (isHttps) secondaryColor else ContextCompat.getColor(this, R.color.sph_status_warn)
            )

            val host = UrlUtils.displayHost(tab.url).ifBlank { tab.url }
            binding.tvUrlDisplay.text = host
            binding.tvUrlDisplay.setTextColor(primaryColor)
            binding.tvUrlDisplay.setTypeface(null, Typeface.BOLD)
            binding.tvCompactUrl.text = host
            binding.tvCompactUrl.setTextColor(primaryColor)

            binding.btnPillReload.visibility = View.VISIBLE
            binding.btnPillReload.isEnabled = true
            binding.btnPillReload.setImageResource(if (tab.isLoading) R.drawable.ic_close else R.drawable.ic_refresh)
            binding.btnPillReload.imageTintList = ColorStateList.valueOf(primaryColor)
        }

        updateShieldBadge(tab)
    }

    private fun updateShieldBadge(tab: BrowserTab) {
        val isInc = tab.isIncognito
        if (isInc) {
            binding.btnShield.setImageResource(R.drawable.ic_incognito)
            binding.btnShield.imageTintList = ColorStateList.valueOf(
                ContextCompat.getColor(this, R.color.sph_incognito_text)
            )
            return
        }

        val host = UrlUtils.extractHost(tab.url)
        val siteCfg = app.repository.getSiteShieldSync(host, app.prefs)
        binding.btnShield.setImageResource(if (siteCfg.shieldsEnabled) R.drawable.ic_shield else R.drawable.ic_shield_off)
        val tintColor = ContextCompat.getColor(
            this,
            if (siteCfg.shieldsEnabled) R.color.sph_ios_blue else R.color.sph_text_muted,
        )
        binding.btnShield.imageTintList = ColorStateList.valueOf(tintColor)
    }

    private fun updateFilgerChip(count: Int) {
        val active = tabManager.activeTab
        if (count > 0 && active != null && !active.isHome && !isCapsuleCollapsed) {
            binding.tvFilgerChipCount.text = getString(R.string.filger_chip_count, count)
            if (binding.btnFilgerChip.visibility != View.VISIBLE) {
                binding.btnFilgerChip.alpha = 0f
                binding.btnFilgerChip.visibility = View.VISIBLE
                binding.btnFilgerChip.animate().alpha(1f).setDuration(180).start()
            }
        } else {
            binding.btnFilgerChip.visibility = View.GONE
        }
    }

    // --- Custom Liquid Glass Dialogs & Context Menus ---

    private fun showDownloadChoiceDialog(
        url: String,
        userAgent: String?,
        contentDisposition: String?,
        mimeType: String?,
        cookies: String?,
        referer: String?,
    ) {
        val options = mutableListOf(
            SphairaDialog.ActionOption(getString(R.string.download_local_device), accent = true) {
                app.downloadController.startDownload(url, userAgent, contentDisposition, mimeType, cookies, referer)
                toast(getString(R.string.downloading_toast))
            }
        )
        if (app.prefs.isFilgerConfigured) {
            options.add(
                SphairaDialog.ActionOption(getString(R.string.send_to_filger_server)) {
                    sendDirectUrlToFilger(url, userAgent, cookies, referer)
                }
            )
        }
        options.add(
            SphairaDialog.ActionOption(getString(R.string.copy_url)) {
                copyTextToClipboard(url)
            }
        )

        SphairaDialog.showActionList(
            context = this,
            title = getString(R.string.download_file_title),
            subtitle = UrlUtils.displayHost(url).ifBlank { url },
            options = options,
        )
    }

    private fun showLinkContextMenu(url: String, isIncognito: Boolean) {
        val options = mutableListOf(
            SphairaDialog.ActionOption(getString(R.string.open_in_new_tab_group), accent = true) {
                openUrlInGroupTab(url)
            },
            SphairaDialog.ActionOption(getString(R.string.open_in_new_tab)) {
                captureActiveTabThumbnail()
                val parentId = tabManager.activeTab?.id
                val t = tabManager.createTab(incognito = isIncognito, select = true, parentTabId = parentId)
                renderActiveTab(t)
                loadUrlInActiveTab(url)
            },
            SphairaDialog.ActionOption(getString(R.string.open_in_private)) {
                captureActiveTabThumbnail()
                val parentId = tabManager.activeTab?.id
                val t = tabManager.createTab(incognito = true, select = true, parentTabId = parentId)
                renderActiveTab(t)
                loadUrlInActiveTab(url)
            },
            SphairaDialog.ActionOption(getString(R.string.copy_url)) {
                copyTextToClipboard(url)
            },
            SphairaDialog.ActionOption(getString(R.string.download_local_short)) {
                app.downloadController.startDownload(url = url, referer = tabManager.activeTab?.url)
                toast(getString(R.string.downloading_toast))
            },
        )
        if (app.prefs.isFilgerConfigured) {
            options.add(
                SphairaDialog.ActionOption(getString(R.string.send_to_filger_short)) {
                    sendDirectUrlToFilger(
                        url,
                        tabManager.activeTab?.webView?.settings?.userAgentString,
                        null,
                        tabManager.activeTab?.url,
                    )
                }
            )
        }

        SphairaDialog.showActionList(
            context = this,
            title = UrlUtils.displayHost(url).ifBlank { url },
            subtitle = url,
            options = options,
        )
    }

    private fun sendDirectUrlToFilger(url: String, userAgent: String?, cookies: String?, referer: String?) {
        val headers = mutableMapOf<String, String>()
        if (!userAgent.isNullOrBlank()) headers["User-Agent"] = userAgent
        if (!referer.isNullOrBlank() && referer.startsWith("http")) headers["Referer"] = referer
        if (app.prefs.filgerIncludeCookies && !cookies.isNullOrBlank()) headers["Cookie"] = cookies

        lifecycleScope.launch {
            val res = app.filgerApi.sendDownload(
                FilgerSendDownloadRequest(
                    mount = app.prefs.filgerDefaultMount,
                    targetDir = app.prefs.filgerDefaultDir,
                    url = url,
                    headers = headers,
                )
            )
            res.onSuccess { name -> toast(getString(R.string.filger_sent, name)) }
                .onFailure { err -> toast(getString(R.string.filger_send_failed, err.message ?: "")) }
        }
    }

    private fun handleExternalScheme(url: String) {
        SphairaDialog.showConfirm(
            context = this,
            title = getString(R.string.external_app_title),
            message = url.take(120),
            positiveLabel = getString(R.string.open),
            onConfirm = {
                runCatching {
                    val intent = Intent.parseUri(url, Intent.URI_INTENT_SCHEME)
                    intent.addCategory(Intent.CATEGORY_BROWSABLE)
                    intent.component = null
                    startActivity(intent)
                }.onFailure {
                    toast(getString(R.string.no_app_for_link))
                }
            },
        )
    }

    private fun showWebPermissionDialog(request: PermissionRequest) {
        val host = request.origin?.host ?: getString(R.string.site_permission_this_site)
        SphairaDialog.showConfirm(
            context = this,
            title = getString(R.string.site_permission_title),
            message = getString(R.string.site_permission_msg, host),
            positiveLabel = getString(R.string.allow),
            negativeLabel = getString(R.string.deny),
            onConfirm = { runCatching { request.grant(request.resources) } },
            onCancel = { runCatching { request.deny() } },
        )
    }

    private fun showCustomFullscreenView(view: View, callback: WebChromeClient.CustomViewCallback) {
        if (customView != null) {
            hideCustomFullscreenView()
        }
        (view.parent as? ViewGroup)?.removeView(view)
        customView = view
        customViewCallback = callback
        binding.fullscreenContainer.removeAllViews()
        binding.fullscreenContainer.addView(
            view,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            ),
        )
        binding.fullscreenContainer.visibility = View.VISIBLE
        binding.browserRoot.visibility = View.GONE
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR
        WindowInsetsHelper.setFullscreenSystemBars(this, fullscreen = true)
    }

    private fun hideCustomFullscreenView() {
        val prevView = customView
        val prevCallback = customViewCallback
        if (prevView == null && prevCallback == null) return

        customView = null
        customViewCallback = null

        binding.fullscreenContainer.removeAllViews()
        binding.fullscreenContainer.visibility = View.GONE
        if (binding.incognitoLockOverlay.visibility != View.VISIBLE) {
            binding.browserRoot.visibility = View.VISIBLE
        }
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        WindowInsetsHelper.setFullscreenSystemBars(this, fullscreen = false)
        runCatching { prevCallback?.onCustomViewHidden() }
    }

    private fun setupBackNavigation() {
        onBackPressedDispatcher.addCallback(
            this,
            object : OnBackPressedCallback(true) {
                override fun handleOnBackPressed() {
                    if (customView != null) {
                        hideCustomFullscreenView()
                        return
                    }
                    if (binding.omniboxOverlay.visibility == View.VISIBLE) {
                        closeOmniboxOverlay()
                        return
                    }
                    if (binding.pickerBar.visibility == View.VISIBLE) {
                        stopElementPicker()
                        return
                    }
                    if (binding.findBar.visibility == View.VISIBLE) {
                        closeFindBar()
                        return
                    }
                    val tab = tabManager.activeTab
                    val wv = tab?.webView
                    if (tab != null && !tab.isHome && wv != null && wv.canGoBack()) {
                        wv.goBack()
                        return
                    }
                    // System Back on a child tab opened from a link closes that tab and returns to its parent tab
                    if (tab != null && !tab.isHome && tab.parentTabId != null && tabManager.getAllTabs().size > 1) {
                        val next = tabManager.closeTab(tab.id)
                        renderActiveTab(next)
                        updatePrivacyAndLockState()
                        return
                    }
                    if (tab != null && !tab.isHome) {
                        captureActiveTabThumbnail()
                        tab.isHome = true
                        renderActiveTab(tab)
                        return
                    }
                    isEnabled = false
                    onBackPressedDispatcher.onBackPressed()
                }
            },
        )
    }

    private fun copyTextToClipboard(text: String) {
        if (text.isBlank()) return
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
        cm.setPrimaryClip(ClipData.newPlainText("URL", text))
        toast(getString(R.string.url_copied))
    }

    private fun toast(msg: String) {
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
    }

    // --- Inner Adapters ---

    private class SpeedDialAdapter(
        private val faviconManager: FaviconManager,
        private val scope: LifecycleCoroutineScope,
        private val onOpen: (SpeedDialItem) -> Unit,
        private val onAdd: () -> Unit,
        private val onDelete: (SpeedDialItem) -> Unit,
    ) : RecyclerView.Adapter<SpeedDialAdapter.VH>() {

        private var items: List<SpeedDialItem> = emptyList()

        fun submit(list: List<SpeedDialItem>) {
            items = list
            notifyDataSetChanged()
        }

        class VH(val b: ItemSpeedDialBinding) : RecyclerView.ViewHolder(b.root) {
            var iconJob: Job? = null
            var boundUrl: String = ""
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
            val b = ItemSpeedDialBinding.inflate(LayoutInflater.from(parent.context), parent, false)
            b.favTileBox.clipToOutline = true
            IosMotion.attachPressScale(b.favTileBox, 0.92f)
            return VH(b)
        }

        override fun getItemCount(): Int = items.size + 1

        override fun onBindViewHolder(holder: VH, position: Int) {
            holder.iconJob?.cancel()
            val ctx = holder.b.root.context
            val density = ctx.resources.displayMetrics.density
            val iconView = holder.b.ivDialIcon

            if (position == items.size) {
                holder.boundUrl = ""
                val pad = (18 * density).toInt()
                iconView.setPadding(pad, pad, pad, pad)
                iconView.scaleType = ImageView.ScaleType.FIT_CENTER
                iconView.setImageResource(R.drawable.ic_plus)
                iconView.imageTintList = ColorStateList.valueOf(ContextCompat.getColor(ctx, R.color.sph_ios_blue))
                holder.b.tvDialTitle.text = ctx.getString(R.string.add)
                holder.b.tvDialTitle.setTextColor(ContextCompat.getColor(ctx, R.color.sph_text_secondary))
                holder.b.root.setOnClickListener { onAdd() }
                holder.b.root.setOnLongClickListener(null)
            } else {
                val item = items[position]
                holder.boundUrl = item.url
                holder.b.tvDialTitle.text = item.title
                holder.b.tvDialTitle.setTextColor(ContextCompat.getColor(ctx, R.color.sph_text_primary))

                val builtIn = faviconManager.builtInDrawableForUrl(item.url)
                val cached = faviconManager.getMemoryCached(item.url)

                when {
                    builtIn != null -> {
                        val pad = (12 * density).toInt()
                        iconView.setPadding(pad, pad, pad, pad)
                        iconView.scaleType = ImageView.ScaleType.FIT_CENTER
                        iconView.imageTintList = null
                        iconView.setImageResource(builtIn)
                    }
                    cached != null -> {
                        bindFaviconBitmap(iconView, cached, density, animate = false)
                    }
                    else -> {
                        // Clean globe vector placeholder (NEVER text initials) while fetching real favicon
                        val pad = (15 * density).toInt()
                        iconView.setPadding(pad, pad, pad, pad)
                        iconView.scaleType = ImageView.ScaleType.FIT_CENTER
                        iconView.imageTintList = null
                        iconView.setImageResource(R.drawable.ic_site_globe)

                        holder.iconJob = scope.launch {
                            val bmp = faviconManager.loadOrFetch(item.url)
                            if (bmp != null && holder.boundUrl == item.url) {
                                bindFaviconBitmap(iconView, bmp, density, animate = true)
                            }
                        }
                    }
                }

                holder.b.root.setOnClickListener { onOpen(item) }
                holder.b.root.setOnLongClickListener {
                    onDelete(item)
                    true
                }
            }
        }

        private fun bindFaviconBitmap(
            iconView: ImageView,
            bitmap: Bitmap,
            density: Float,
            animate: Boolean,
        ) {
            iconView.imageTintList = null
            // Large apple-touch-icons look best edge-to-edge; smaller favicons get clean centered padding
            if (bitmap.width >= 64 && bitmap.height >= 64) {
                iconView.setPadding(0, 0, 0, 0)
                iconView.scaleType = ImageView.ScaleType.CENTER_CROP
            } else {
                val pad = (13 * density).toInt()
                iconView.setPadding(pad, pad, pad, pad)
                iconView.scaleType = ImageView.ScaleType.FIT_CENTER
            }
            if (animate) {
                iconView.alpha = 0f
                iconView.setImageBitmap(bitmap)
                iconView.animate().alpha(1f).setDuration(180).setInterpolator(IosMotion.EASE_OUT).start()
            } else {
                iconView.alpha = 1f
                iconView.setImageBitmap(bitmap)
            }
        }
    }

    private data class SuggestionRow(
        val title: String,
        val url: String,
        val isBookmark: Boolean,
    )

    private class SuggestionAdapter(
        private val onClick: (String) -> Unit,
    ) : RecyclerView.Adapter<SuggestionAdapter.VH>() {

        private var items: List<SuggestionRow> = emptyList()

        fun submit(list: List<SuggestionRow>) {
            items = list
            notifyDataSetChanged()
        }

        class VH(val b: ItemSuggestionBinding) : RecyclerView.ViewHolder(b.root)

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH =
            VH(ItemSuggestionBinding.inflate(LayoutInflater.from(parent.context), parent, false))

        override fun getItemCount(): Int = items.size

        override fun onBindViewHolder(holder: VH, position: Int) {
            val item = items[position]
            holder.b.ivSugIcon.setImageResource(if (item.isBookmark) R.drawable.ic_bookmark else R.drawable.ic_history)
            holder.b.tvSugTitle.text = item.title
            holder.b.tvSugUrl.text = item.url
            holder.b.root.setOnClickListener { onClick(item.url) }
        }
    }

    companion object {
        const val EXTRA_OPEN_URL = "open_url"
    }
}
