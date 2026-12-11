package com.sphaira.browser.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.RenderEffect
import android.graphics.Shader
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.webkit.CookieManager
import android.webkit.PermissionRequest
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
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
import com.sphaira.browser.browser.SphairaWebViewClient
import com.sphaira.browser.browser.SphairaWebViewFactory
import com.sphaira.browser.browser.TabManager
import com.sphaira.browser.browser.UrlUtils
import com.sphaira.browser.data.PrivacyCleaner
import com.sphaira.browser.data.SpeedDialItem
import com.sphaira.browser.databinding.ActivityMainBinding
import com.sphaira.browser.databinding.ItemSpeedDialBinding
import com.sphaira.browser.databinding.ItemSuggestionBinding
import com.sphaira.browser.filger.FilgerSendDownloadRequest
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
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        tabManager = TabManager(
            mediaStore = app.tabMediaStore,
            onLastIncognitoClosed = {
                app.incognitoLockManager.policy.onAllIncognitoTabsClosed()
            },
        )

        app.tabMediaStore.onTabMediaChanged = { tabId, count ->
            runOnUiThread {
                if (tabManager.activeTab?.id == tabId) {
                    updateFilgerBadge(count)
                }
            }
        }

        setupSpeedDial()
        setupOmniboxOverlay()
        setupBottomBar()
        setupFindBar()
        setupPickerBar()
        setupIncognitoLockOverlay()
        setupBackNavigation()
        setupWindowInsets()

        // Create initial regular tab & handle external VIEW intent if launched as Default Browser
        val initialTab = tabManager.createTab(incognito = false, select = true)
        renderActiveTab(initialTab)
        handleIncomingIntent(intent)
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
                val tab = tabManager.createTab(incognito = false, select = true)
                renderActiveTab(tab)
                loadUrlInActiveTab(url)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        refreshHomeStats()
        loadSpeedDials()
        tabManager.activeTab?.webView?.onResume()
        updatePrivacyAndLockState()
    }

    override fun onPause() {
        val active = tabManager.activeTab
        active?.webView?.onPause()
        // Enforce FLAG_SECURE / recents screenshot hiding before OS snapshots Recent Apps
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
        val webViews = tabManager.getAllTabs().mapNotNull { it.webView }
        val shouldClear = isFinishing && app.prefs.clearDataOnExit
        if (shouldClear) {
            app.appScope.launch {
                PrivacyCleaner.clearAllBrowsingData(
                    context = applicationContext,
                    repository = app.repository,
                    activeWebViews = webViews,
                )
            }
        }
        app.tabMediaStore.onTabMediaChanged = null
        tabManager.destroyAll()
        super.onDestroy()
    }

    // --- Setup UI Components ---

    private fun setupWindowInsets() {
        val baseBarLeft = binding.bottomBar.paddingLeft
        val baseBarTop = binding.bottomBar.paddingTop
        val baseBarRight = binding.bottomBar.paddingRight
        val baseBarBottom = binding.bottomBar.paddingBottom

        val baseOverlayLeft = binding.omniboxOverlay.paddingLeft
        val baseOverlayTop = binding.omniboxOverlay.paddingTop
        val baseOverlayRight = binding.omniboxOverlay.paddingRight
        val baseOverlayBottom = binding.omniboxOverlay.paddingBottom

        val baseLockLeft = binding.incognitoLockOverlay.paddingLeft
        val baseLockTop = binding.incognitoLockOverlay.paddingTop
        val baseLockRight = binding.incognitoLockOverlay.paddingRight
        val baseLockBottom = binding.incognitoLockOverlay.paddingBottom

        ViewCompat.setOnApplyWindowInsetsListener(binding.rootContainer) { _, windowInsets ->
            val sys = windowInsets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            val ime = windowInsets.getInsets(WindowInsetsCompat.Type.ime())
            val bottomInset = maxOf(sys.bottom, ime.bottom)

            // Pad top & sides of main browser column so status bar / notch never overlaps web pages
            binding.browserRoot.setPadding(sys.left, sys.top, sys.right, 0)

            // Extend bottom bar background cleanly behind gesture pill / nav bar while keeping controls clear
            binding.bottomBar.setPadding(
                baseBarLeft,
                baseBarTop,
                baseBarRight,
                baseBarBottom + bottomInset,
            )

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

    private fun setupSpeedDial() {
        speedDialAdapter = SpeedDialAdapter(
            onOpen = { item -> loadUrlInActiveTab(item.url) },
            onAdd = { showAddSpeedDialDialog() },
            onDelete = { item ->
                AlertDialog.Builder(this)
                    .setTitle("Hapus ${item.title}?")
                    .setPositiveButton("Hapus") { _, _ ->
                        lifecycleScope.launch {
                            app.repository.deleteSpeedDial(item.id)
                            loadSpeedDials()
                        }
                    }
                    .setNegativeButton("Batal", null)
                    .show()
            },
        )
        binding.rvSpeedDial.layoutManager = GridLayoutManager(this, 4)
        binding.rvSpeedDial.adapter = speedDialAdapter
        loadSpeedDials()
        refreshHomeStats()

        binding.btnHomeSearch.setOnClickListener { openOmniboxOverlay() }
        binding.btnIncognitoSearch.setOnClickListener { openOmniboxOverlay() }
    }

    private fun loadSpeedDials() {
        lifecycleScope.launch {
            speedDialAdapter.submit(app.repository.getSpeedDials())
        }
    }

    private fun refreshHomeStats() {
        val total = app.prefs.totalBlockedCount
        binding.tvHomeStats.text = "$total diblokir"
    }

    private fun showAddSpeedDialDialog() {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 24, 48, 8)
        }
        val etTitle = EditText(this).apply { hint = "Judul" }
        val etUrl = EditText(this).apply { hint = "https://..." }
        box.addView(etTitle)
        box.addView(etUrl)

        AlertDialog.Builder(this)
            .setTitle("Tambah Pintasan")
            .setView(box)
            .setPositiveButton("Simpan") { _, _ ->
                val title = etTitle.text?.toString()?.trim().orEmpty()
                val rawUrl = etUrl.text?.toString()?.trim().orEmpty()
                if (title.isNotBlank() && rawUrl.isNotBlank()) {
                    val normalized = UrlUtils.resolveOmniboxInput(rawUrl, app.prefs.searchEngine, preferHttps = true)
                    val palette = listOf("#047857", "#2563EB", "#6D28D9", "#B45309", "#0F766E", "#BE123C")
                    val color = palette[(title.hashCode() and 0x7fffffff) % palette.size]
                    lifecycleScope.launch {
                        app.repository.addSpeedDial(title, normalized, color)
                        loadSpeedDials()
                    }
                }
            }
            .setNegativeButton("Batal", null)
            .show()
    }

    private fun setupOmniboxOverlay() {
        suggestionAdapter = SuggestionAdapter { url ->
            closeOmniboxOverlay()
            loadUrlInActiveTab(url)
        }
        binding.rvSuggestions.layoutManager = LinearLayoutManager(this)
        binding.rvSuggestions.adapter = suggestionAdapter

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

    private fun openOmniboxOverlay() {
        val active = tabManager.activeTab
        val prefill = if (active != null && !active.isHome) active.url else ""
        binding.omniboxOverlay.visibility = View.VISIBLE
        binding.etOmniboxInput.setText(prefill)
        binding.etOmniboxInput.requestFocus()
        binding.etOmniboxInput.selectAll()
        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
        imm?.showSoftInput(binding.etOmniboxInput, InputMethodManager.SHOW_IMPLICIT)
        queryLocalSuggestions(prefill)
    }

    private fun closeOmniboxOverlay() {
        binding.omniboxOverlay.visibility = View.GONE
        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
        imm?.hideSoftInputFromWindow(binding.etOmniboxInput.windowToken, 0)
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
            suggestionAdapter.submit(bookmarks + history)
        }
    }

    private fun setupBottomBar() {
        binding.omniboxPill.setOnClickListener { openOmniboxOverlay() }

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

        binding.btnFilger.setOnClickListener {
            val tab = tabManager.activeTab ?: return@setOnClickListener
            FilgerGrabberBottomSheet(
                context = this,
                app = app,
                scope = lifecycleScope,
                tab = tab,
                onRescanDom = {
                    tab.webView?.evaluateJavascript("window.__sphairaScanDomMedia && window.__sphairaScanDomMedia();", null)
                },
                onOpenUrlInNewTab = { url ->
                    val newTab = tabManager.createTab(incognito = false, select = true)
                    renderActiveTab(newTab)
                    loadUrlInActiveTab(url)
                },
            ).show()
        }

        binding.btnTabs.setOnClickListener { openTabSwitcher() }
        binding.btnMenu.setOnClickListener { openMainMenu() }

        binding.btnNavBack.setOnClickListener {
            val tab = tabManager.activeTab ?: return@setOnClickListener
            val wv = tab.webView
            if (!tab.isHome && wv != null && wv.canGoBack()) {
                wv.goBack()
            } else if (!tab.isHome) {
                tab.isHome = true
                renderActiveTab(tab)
            }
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

        binding.btnNavHome.setOnClickListener {
            val tab = tabManager.activeTab ?: return@setOnClickListener
            stopElementPicker()
            closeFindBar()
            tab.isHome = true
            renderActiveTab(tab)
        }

        binding.btnNavReload.setOnClickListener {
            val tab = tabManager.activeTab ?: return@setOnClickListener
            val wv = tab.webView ?: return@setOnClickListener
            if (tab.isLoading) wv.stopLoading() else wv.reload()
        }

        binding.btnNavSettings.setOnClickListener {
            startActivity(Intent(this, SettingsActivity::class.java))
        }
    }

    private fun openTabSwitcher() {
        TabSwitcherBottomSheet(
            context = this,
            tabManager = tabManager,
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
            onNewTab = { incognito ->
                if (incognito && app.incognitoLockManager.policy.isLocked && tabManager.hasIncognitoTabs()) {
                    requestUnlockForIncognito {
                        val t = tabManager.createTab(incognito = true, select = true)
                        renderActiveTab(t)
                        updatePrivacyAndLockState()
                    }
                } else {
                    val t = tabManager.createTab(incognito = incognito, select = true)
                    renderActiveTab(t)
                    updatePrivacyAndLockState()
                }
            },
            onCloseAll = { incognito ->
                val next = tabManager.closeAllTabs(incognito)
                renderActiveTab(next)
                updatePrivacyAndLockState()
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
                isBookmarked = bookmarked,
                isDesktopMode = tab.desktopMode,
                isForceDark = forceDarkActive,
                canInteractWithPage = canInteract,
                onCopyUrl = { copyTextToClipboard(tab.url) },
                onAction = { action -> handleMenuAction(action, tab) },
            ).show()
        }
    }

    private fun handleMenuAction(action: MenuBottomSheet.MenuAction, tab: BrowserTab) {
        when (action) {
            MenuBottomSheet.MenuAction.TOGGLE_BOOKMARK -> {
                lifecycleScope.launch {
                    val saved = app.repository.toggleBookmark(tab.title, tab.url)
                    toast(if (saved) "Disimpan ke Bookmarks" else "Dihapus dari Bookmarks")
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
                    wv.reload()
                }
                toast(if (tab.desktopMode) "Mode Desktop aktif" else "Mode Mobile aktif")
            }
            MenuBottomSheet.MenuAction.TOGGLE_FORCE_DARK -> {
                app.prefs.forceDarkWeb = !app.prefs.forceDarkWeb
                tab.webView?.let { wv ->
                    SphairaWebViewFactory.applySettings(wv, tab, app.prefs)
                    wv.reload()
                }
                toast(if (app.prefs.forceDarkWeb) "Force Dark aktif" else "Force Dark nonaktif")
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
        AlertDialog.Builder(this)
            .setTitle("Hapus data penjelajahan?")
            .setMessage("Riwayat, cookie, dan cache akan dihapus permanen.")
            .setPositiveButton("Hapus") { _, _ ->
                lifecycleScope.launch {
                    val webViews = tabManager.getAllTabs().mapNotNull { it.webView }
                    PrivacyCleaner.clearAllBrowsingData(
                        context = applicationContext,
                        repository = app.repository,
                        activeWebViews = webViews,
                    )
                    toast("Data penjelajahan dihapus")
                }
            }
            .setNegativeButton("Batal", null)
            .show()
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
        binding.findBar.visibility = View.VISIBLE
        wv.setFindListener { activeOrdinal, count, _ ->
            binding.tvFindMatches.text = if (count > 0) "${activeOrdinal + 1}/$count" else "0/0"
        }
        binding.etFindQuery.requestFocus()
        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
        imm?.showSoftInput(binding.etFindQuery, InputMethodManager.SHOW_IMPLICIT)
    }

    private fun closeFindBar() {
        if (binding.findBar.visibility != View.VISIBLE) return
        binding.findBar.visibility = View.GONE
        binding.etFindQuery.setText("")
        binding.tvFindMatches.text = ""
        tabManager.activeTab?.webView?.clearMatches()
        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
        imm?.hideSoftInputFromWindow(binding.etFindQuery.windowToken, 0)
    }

    // --- Interactive Element Picker (Via-style) ---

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
                        toast("Elemen disembunyikan permanen")
                    }
                }
                binding.pickerBar.visibility = View.GONE
                pickerSelector = ""
            }
        }
        binding.btnPickerCancel.setOnClickListener { stopElementPicker() }
    }

    private fun startElementPicker() {
        val tab = tabManager.activeTab ?: return
        val wv = tab.webView ?: return
        if (tab.isHome || !tab.url.startsWith("http")) return
        pickerHost = UrlUtils.extractHost(tab.url)
        pickerSelector = ""
        binding.tvPickerSelector.visibility = View.GONE
        binding.pickerBar.visibility = View.VISIBLE
        val js = runCatching {
            assets.open("js/element_picker.js").bufferedReader().use { it.readText() }
        }.getOrDefault("")
        if (js.isNotBlank()) {
            wv.evaluateJavascript(js, null)
        }
    }

    private fun stopElementPicker() {
        if (binding.pickerBar.visibility != View.VISIBLE) return
        binding.pickerBar.visibility = View.GONE
        pickerSelector = ""
        tabManager.activeTab?.webView?.evaluateJavascript(
            "window.__sphairaPickerStop && window.__sphairaPickerStop();",
            null,
        )
    }

    // --- Incognito Lock & Recent Apps Blur/Masking ---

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
            binding.tvLockedTabCount.text = "${tabManager.incognitoCount()} tab privat"
            binding.incognitoLockOverlay.visibility = View.VISIBLE
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                binding.browserRoot.setRenderEffect(
                    RenderEffect.createBlurEffect(28f, 28f, Shader.TileMode.CLAMP)
                )
            }
        } else {
            binding.incognitoLockOverlay.visibility = View.GONE
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                binding.browserRoot.setRenderEffect(null)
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
        val input = EditText(this).apply {
            hint = "Masukkan PIN Incognito"
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD
        }
        AlertDialog.Builder(this)
            .setTitle("Buka Incognito")
            .setView(input)
            .setPositiveButton("Buka") { _, _ ->
                if (app.incognitoLockManager.verifyCustomPin(input.text?.toString().orEmpty())) {
                    onUnlocked()
                } else {
                    toast("PIN salah")
                }
            }
            .setNegativeButton("Batal", null)
            .show()
    }

    // --- Core Tab & WebView Rendering ---

    private fun renderActiveTab(tab: BrowserTab) {
        stopElementPicker()
        closeFindBar()
        binding.webViewContainer.removeAllViews()

        if (tab.isHome) {
            binding.webViewContainer.visibility = View.GONE
            binding.homeView.visibility = if (tab.isIncognito) View.GONE else View.VISIBLE
            binding.incognitoHomeView.visibility = if (tab.isIncognito) View.VISIBLE else View.GONE
            refreshHomeStats()
        } else {
            binding.homeView.visibility = View.GONE
            binding.incognitoHomeView.visibility = View.GONE
            binding.webViewContainer.visibility = View.VISIBLE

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
        updateFilgerBadge(app.tabMediaStore.getCount(tab.id))
        updatePrivacyAndLockState()
    }

    private fun ensureWebView(tab: BrowserTab): WebView {
        tab.webView?.let { return it }

        val wv = SphairaWebViewFactory.createWebView(
            context = this,
            tab = tab,
            prefs = app.prefs,
            repository = app.repository,
            shieldEngine = app.shieldEngine,
            mediaStore = app.tabMediaStore,
            onShieldBlocked = { blockedTab ->
                runOnUiThread {
                    if (tabManager.activeTab?.id == blockedTab.id) {
                        updateShieldBadge(blockedTab)
                    }
                }
            },
            onPickerSelected = { host, selector ->
                runOnUiThread {
                    pickerHost = host
                    pickerSelector = selector
                    binding.tvPickerSelector.visibility = View.VISIBLE
                    binding.tvPickerSelector.text = selector
                }
            },
        )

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
                        updateChromeForTab(tab)
                    }
                }

                override fun onPageFinished(tab: BrowserTab, url: String) {
                    if (tabManager.activeTab?.id == tab.id) {
                        updateChromeForTab(tab)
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
                    toast("Pop-up diblokir")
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
                }
            },
            onTitle = { title ->
                if (tabManager.activeTab?.id == tab.id) {
                    updateChromeForTab(tab)
                }
            },
            onPopupBlocked = { toast("Pop-up diblokir") },
            onOpenNewTab = { url ->
                val newTab = tabManager.createTab(incognito = tab.isIncognito, select = true)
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

        // Download Listener offering both DoH/Proxy Local Download AND Send to Filger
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

        // Long-press link / image context menu
        wv.setOnLongClickListener {
            val hit = wv.hitTestResult
            val extra = hit.extra
            if (!extra.isNullOrBlank() && extra.startsWith("http")) {
                showLinkContextMenu(extra, tab.isIncognito)
                true
            } else false
        }

        tab.savedState?.let {
            runCatching { wv.restoreState(it) }
            tab.savedState = null
        }
        tab.webView = wv
        return wv
    }

    private fun loadUrlInActiveTab(url: String) {
        val tab = tabManager.activeTab ?: tabManager.createTab(incognito = false, select = true)
        tab.isHome = false
        tab.url = url
        renderActiveTab(tab)
        val headers = if (app.prefs.sendGpcHeader) mapOf("Sec-GPC" to "1", "DNT" to "1") else emptyMap()
        tab.webView?.loadUrl(url, headers)
    }

    private fun updateChromeForTab(tab: BrowserTab) {
        val isInc = tab.isIncognito

        // Match top status bar background & system bar icon contrast to Regular vs Incognito
        binding.rootContainer.setBackgroundColor(
            ContextCompat.getColor(this, if (isInc) R.color.sph_incognito_bg else R.color.sph_bg)
        )
        WindowInsetsHelper.applySystemBarAppearance(
            this,
            darkBackground = isInc || WindowInsetsHelper.isNightMode(this),
        )

        // Bottom Bar Incognito vs Regular dynamic styling
        binding.bottomBar.setBackgroundColor(
            ContextCompat.getColor(this, if (isInc) R.color.sph_incognito_surface else R.color.sph_bar_bg)
        )
        binding.omniboxPill.setBackgroundResource(if (isInc) R.drawable.bg_incognito_pill else R.drawable.bg_pill)

        val primaryTextColor = ContextCompat.getColor(this, if (isInc) R.color.sph_incognito_text else R.color.sph_text_primary)
        val secondaryTextColor = ContextCompat.getColor(this, if (isInc) R.color.sph_incognito_muted else R.color.sph_text_secondary)

        if (tab.isHome || tab.url.isBlank()) {
            binding.ivLockIcon.visibility = View.GONE
            binding.tvUrlDisplay.text = getString(if (isInc) R.string.incognito_search_hint else R.string.search_hint)
            binding.tvUrlDisplay.setTextColor(secondaryTextColor)
        } else {
            val isHttps = tab.url.startsWith("https://", ignoreCase = true)
            binding.ivLockIcon.visibility = View.VISIBLE
            binding.ivLockIcon.setImageResource(if (isHttps) R.drawable.ic_lock else R.drawable.ic_lock_open)
            binding.ivLockIcon.imageTintList = ColorStateList.valueOf(
                ContextCompat.getColor(
                    this,
                    if (isHttps) (if (isInc) R.color.sph_incognito_muted else R.color.sph_emerald) else R.color.sph_warning,
                )
            )
            binding.tvUrlDisplay.text = UrlUtils.displayHost(tab.url).ifBlank { tab.url }
            binding.tvUrlDisplay.setTextColor(primaryTextColor)
        }

        // Tab count box
        val count = if (isInc) tabManager.incognitoCount() else tabManager.regularCount()
        binding.tvTabCount.text = count.coerceAtLeast(1).toString()
        binding.tvTabCount.setTextColor(primaryTextColor)

        // Nav strip state
        val canBack = !tab.isHome && (tab.webView?.canGoBack() == true || tab.url.isNotBlank())
        val canForward = (tab.isHome && tab.url.isNotBlank()) || (tab.webView?.canGoForward() == true)
        binding.btnNavBack.alpha = if (canBack) 1f else 0.35f
        binding.btnNavForward.alpha = if (canForward) 1f else 0.35f
        binding.btnNavReload.setImageResource(if (tab.isLoading) R.drawable.ic_close else R.drawable.ic_refresh)

        updateShieldBadge(tab)
    }

    private fun updateShieldBadge(tab: BrowserTab) {
        val host = UrlUtils.extractHost(tab.url)
        val siteCfg = app.repository.getSiteShieldSync(host, app.prefs)
        val count = tab.blockedCount.get()

        binding.ivShieldIcon.setImageResource(if (siteCfg.shieldsEnabled) R.drawable.ic_shield else R.drawable.ic_shield_off)
        val tintColor = when {
            !siteCfg.shieldsEnabled -> ContextCompat.getColor(this, R.color.sph_text_secondary)
            tab.isIncognito -> ContextCompat.getColor(this, R.color.sph_incognito_muted)
            else -> ContextCompat.getColor(this, R.color.sph_emerald)
        }
        binding.ivShieldIcon.imageTintList = ColorStateList.valueOf(tintColor)

        if (count > 0 && siteCfg.shieldsEnabled) {
            binding.tvShieldBadge.visibility = View.VISIBLE
            binding.tvShieldBadge.text = if (count > 99) "99+" else count.toString()
            binding.tvShieldBadge.setBackgroundResource(if (tab.isIncognito) R.drawable.bg_badge_violet else R.drawable.bg_badge_green)
        } else {
            binding.tvShieldBadge.visibility = View.GONE
        }
    }

    private fun updateFilgerBadge(count: Int) {
        if (count > 0) {
            binding.tvFilgerBadge.visibility = View.VISIBLE
            binding.tvFilgerBadge.text = if (count > 99) "99+" else count.toString()
            binding.ivFilgerIcon.imageTintList = ColorStateList.valueOf(ContextCompat.getColor(this, R.color.sph_filger_blue))
        } else {
            binding.tvFilgerBadge.visibility = View.GONE
            binding.ivFilgerIcon.imageTintList = ColorStateList.valueOf(ContextCompat.getColor(this, R.color.sph_text_secondary))
        }
    }

    // --- Dialogs & Context Menus ---

    private fun showDownloadChoiceDialog(
        url: String,
        userAgent: String?,
        contentDisposition: String?,
        mimeType: String?,
        cookies: String?,
        referer: String?,
    ) {
        val options = mutableListOf("Unduh Lokal (Perangkat)")
        if (app.prefs.isFilgerConfigured) options.add("Kirim ke Filger Server")
        options.add("Salin URL")

        AlertDialog.Builder(this)
            .setTitle("Unduh File")
            .setItems(options.toTypedArray()) { _, which ->
                when (options[which]) {
                    "Unduh Lokal (Perangkat)" -> {
                        app.downloadController.startDownload(url, userAgent, contentDisposition, mimeType, cookies, referer)
                        toast("Mengunduh...")
                    }
                    "Kirim ke Filger Server" -> {
                        sendDirectUrlToFilger(url, userAgent, cookies, referer)
                    }
                    "Salin URL" -> copyTextToClipboard(url)
                }
            }
            .show()
    }

    private fun showLinkContextMenu(url: String, isIncognito: Boolean) {
        val options = mutableListOf(
            "Buka di Tab Baru",
            "Buka di Incognito",
            "Salin URL",
            "Unduh Lokal",
        )
        if (app.prefs.isFilgerConfigured) options.add("Kirim ke Filger")

        AlertDialog.Builder(this)
            .setTitle(UrlUtils.displayHost(url).ifBlank { url })
            .setItems(options.toTypedArray()) { _, which ->
                when (options[which]) {
                    "Buka di Tab Baru" -> {
                        val t = tabManager.createTab(incognito = isIncognito, select = true)
                        renderActiveTab(t)
                        loadUrlInActiveTab(url)
                    }
                    "Buka di Incognito" -> {
                        val t = tabManager.createTab(incognito = true, select = true)
                        renderActiveTab(t)
                        loadUrlInActiveTab(url)
                    }
                    "Salin URL" -> copyTextToClipboard(url)
                    "Unduh Lokal" -> {
                        app.downloadController.startDownload(url = url, referer = tabManager.activeTab?.url)
                        toast("Mengunduh...")
                    }
                    "Kirim ke Filger" -> {
                        sendDirectUrlToFilger(url, tabManager.activeTab?.webView?.settings?.userAgentString, null, tabManager.activeTab?.url)
                    }
                }
            }
            .show()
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
            res.onSuccess { name -> toast("Terkirim ke Filger: $name") }
                .onFailure { err -> toast("Gagal kirim: ${err.message}") }
        }
    }

    private fun handleExternalScheme(url: String) {
        AlertDialog.Builder(this)
            .setTitle("Buka aplikasi eksternal?")
            .setMessage(url.take(120))
            .setPositiveButton("Buka") { _, _ ->
                runCatching {
                    val intent = Intent.parseUri(url, Intent.URI_INTENT_SCHEME)
                    intent.addCategory(Intent.CATEGORY_BROWSABLE)
                    intent.component = null
                    startActivity(intent)
                }.onFailure {
                    toast("Tidak ada aplikasi untuk tautan ini")
                }
            }
            .setNegativeButton("Batal", null)
            .show()
    }

    private fun showWebPermissionDialog(request: PermissionRequest) {
        val host = request.origin?.host ?: "Situs ini"
        AlertDialog.Builder(this)
            .setTitle("Izin Situs")
            .setMessage("$host meminta izin akses perangkat.")
            .setPositiveButton("Izinkan") { _, _ -> runCatching { request.grant(request.resources) } }
            .setNegativeButton("Tolak") { _, _ -> runCatching { request.deny() } }
            .show()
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

        // Clear references first to prevent re-entrant loops when onCustomViewHidden() calls back
        customView = null
        customViewCallback = null

        binding.fullscreenContainer.removeAllViews()
        binding.fullscreenContainer.visibility = View.GONE
        binding.browserRoot.visibility = View.VISIBLE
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
                    if (tab != null && !tab.isHome) {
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
        toast("URL disalin")
    }

    private fun toast(msg: String) {
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
    }

    // --- Inner Adapters ---

    private class SpeedDialAdapter(
        private val onOpen: (SpeedDialItem) -> Unit,
        private val onAdd: () -> Unit,
        private val onDelete: (SpeedDialItem) -> Unit,
    ) : RecyclerView.Adapter<SpeedDialAdapter.VH>() {

        private var items: List<SpeedDialItem> = emptyList()

        fun submit(list: List<SpeedDialItem>) {
            items = list
            notifyDataSetChanged()
        }

        class VH(val b: ItemSpeedDialBinding) : RecyclerView.ViewHolder(b.root)

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH =
            VH(ItemSpeedDialBinding.inflate(LayoutInflater.from(parent.context), parent, false))

        override fun getItemCount(): Int = items.size + 1

        override fun onBindViewHolder(holder: VH, position: Int) {
            val ctx = holder.b.root.context
            val density = ctx.resources.displayMetrics.density
            if (position == items.size) {
                val bg = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = 16f * density
                    setColor(ContextCompat.getColor(ctx, R.color.sph_surface_elevated))
                    setStroke((1f * density).toInt(), ContextCompat.getColor(ctx, R.color.sph_border))
                }
                holder.b.tvDialBadge.background = bg
                holder.b.tvDialBadge.text = "+"
                holder.b.tvDialBadge.setTextColor(ContextCompat.getColor(ctx, R.color.sph_text_secondary))
                holder.b.tvDialTitle.text = "Tambah"
                holder.b.root.setOnClickListener { onAdd() }
                holder.b.root.setOnLongClickListener(null)
            } else {
                val item = items[position]
                val parsedColor = runCatching { Color.parseColor(item.colorHex) }.getOrDefault(Color.parseColor("#047857"))
                val bg = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = 16f * density
                    setColor(parsedColor)
                }
                holder.b.tvDialBadge.background = bg
                holder.b.tvDialBadge.text = item.title.take(1).uppercase()
                holder.b.tvDialBadge.setTextColor(Color.WHITE)
                holder.b.tvDialTitle.text = item.title
                holder.b.root.setOnClickListener { onOpen(item) }
                holder.b.root.setOnLongClickListener {
                    onDelete(item)
                    true
                }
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
