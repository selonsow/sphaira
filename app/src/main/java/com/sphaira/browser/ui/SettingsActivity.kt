package com.sphaira.browser.ui

import android.os.Bundle
import android.text.InputType
import android.view.View
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.sphaira.browser.R
import com.sphaira.browser.SphairaApp
import com.sphaira.browser.data.AppLanguageManager
import com.sphaira.browser.data.DohProvider
import com.sphaira.browser.data.NetworkMode
import com.sphaira.browser.data.SearchEngine
import com.sphaira.browser.databinding.ActivitySettingsBinding
import kotlinx.coroutines.launch

class SettingsActivity : AppCompatActivity() {

    private lateinit var binding: ActivitySettingsBinding
    private lateinit var app: SphairaApp
    private var initializing = true
    private var selectedNetworkMode: NetworkMode = NetworkMode.DIRECT
    private var selectedDohProvider: DohProvider = DohProvider.CLOUDFLARE

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        app = application as SphairaApp
        binding = ActivitySettingsBinding.inflate(layoutInflater)
        setContentView(binding.root)
        WindowInsetsHelper.applyStandardSystemInsets(this, binding.root)

        binding.btnSettingsBack.setOnClickListener { finish() }

        setupNetworkSection()
        setupPrivacySection()
        setupGeneralSection()
        initializing = false
    }

    private fun setupNetworkSection() {
        val prefs = app.prefs
        selectedDohProvider = prefs.dohProvider
        binding.tvDohProviderValue.text = selectedDohProvider.label
        binding.etCustomDohUrl.setText(prefs.customDohUrl)
        binding.etProxyHost.setText(prefs.proxyHost)
        binding.etProxyPort.setText(prefs.proxyPort.toString())
        binding.etProxyUser.setText(prefs.proxyUsername)
        binding.etProxyPass.setText(prefs.proxyPassword)

        fun renderNetworkMode(mode: NetworkMode, applyNow: Boolean) {
            selectedNetworkMode = mode
            val activeColor = ContextCompat.getColor(this, R.color.sph_text_primary)
            val secColor = ContextCompat.getColor(this, R.color.sph_text_secondary)
            val pairs = listOf(
                binding.btnModeDirect to NetworkMode.DIRECT,
                binding.btnModeDoh to NetworkMode.DOH,
                binding.btnModeHttp to NetworkMode.PROXY_HTTP,
                binding.btnModeSocks5 to NetworkMode.PROXY_SOCKS5,
            )
            pairs.forEach { (btn, m) ->
                if (m == mode) {
                    btn.setBackgroundResource(R.drawable.bg_ios_segmented_thumb)
                    btn.setTextColor(activeColor)
                } else {
                    btn.background = null
                    btn.setTextColor(secColor)
                }
            }

            binding.dohConfigBox.visibility = if (mode == NetworkMode.DOH) View.VISIBLE else View.GONE
            binding.proxyConfigBox.visibility =
                if (mode == NetworkMode.PROXY_HTTP || mode == NetworkMode.PROXY_SOCKS5) View.VISIBLE else View.GONE
            binding.etCustomDohUrl.visibility =
                if (mode == NetworkMode.DOH && selectedDohProvider == DohProvider.CUSTOM) View.VISIBLE else View.GONE

            if (applyNow && !initializing) {
                binding.netStatusRow.visibility = View.GONE
                saveNetworkFields(mode)
                app.proxyManager.applyCurrentConfig()
            }
        }

        renderNetworkMode(prefs.networkMode, applyNow = false)

        binding.btnModeDirect.setOnClickListener { renderNetworkMode(NetworkMode.DIRECT, applyNow = true) }
        binding.btnModeDoh.setOnClickListener { renderNetworkMode(NetworkMode.DOH, applyNow = true) }
        binding.btnModeHttp.setOnClickListener { renderNetworkMode(NetworkMode.PROXY_HTTP, applyNow = true) }
        binding.btnModeSocks5.setOnClickListener { renderNetworkMode(NetworkMode.PROXY_SOCKS5, applyNow = true) }

        binding.rowDohProvider.setOnClickListener {
            val options = DohProvider.entries.map { provider ->
                SphairaDialog.ActionOption(
                    label = provider.label,
                    accent = provider == selectedDohProvider,
                ) {
                    selectedDohProvider = provider
                    binding.tvDohProviderValue.text = provider.label
                    binding.etCustomDohUrl.visibility =
                        if (selectedNetworkMode == NetworkMode.DOH && provider == DohProvider.CUSTOM) View.VISIBLE else View.GONE
                    prefs.dohProvider = provider
                    binding.netStatusRow.visibility = View.GONE
                    app.proxyManager.applyCurrentConfig()
                }
            }
            SphairaDialog.showActionList(
                context = this,
                title = getString(R.string.settings_doh_provider),
                options = options,
            )
        }

        binding.btnTestNetwork.setOnClickListener {
            saveNetworkFields(selectedNetworkMode)
            binding.btnTestNetwork.text = getString(R.string.settings_testing)
            binding.btnTestNetwork.isEnabled = false
            binding.netStatusRow.visibility = View.GONE

            app.proxyManager.applyCurrentConfig {
                lifecycleScope.launch {
                    val res = app.proxyManager.testConnection()
                    binding.btnTestNetwork.text = getString(R.string.settings_save_test)
                    binding.btnTestNetwork.isEnabled = true
                    res.onSuccess { ms ->
                        binding.netStatusRow.visibility = View.VISIBLE
                        binding.tvNetStatus.text = getString(R.string.settings_connected_ms, ms)
                    }.onFailure { err ->
                        binding.netStatusRow.visibility = View.GONE
                        Toast.makeText(
                            this@SettingsActivity,
                            getString(R.string.failed_prefix, err.message ?: ""),
                            Toast.LENGTH_LONG,
                        ).show()
                    }
                }
            }
        }
    }

    private fun saveNetworkFields(mode: NetworkMode) {
        val prefs = app.prefs
        prefs.networkMode = mode
        prefs.dohProvider = selectedDohProvider
        prefs.customDohUrl = binding.etCustomDohUrl.text?.toString().orEmpty()
        prefs.proxyHost = binding.etProxyHost.text?.toString().orEmpty().ifBlank { "127.0.0.1" }
        prefs.proxyPort = binding.etProxyPort.text?.toString()?.toIntOrNull()?.coerceIn(1, 65535) ?: 9050
        prefs.proxyUsername = binding.etProxyUser.text?.toString().orEmpty()
        prefs.proxyPassword = binding.etProxyPass.text?.toString().orEmpty()
    }

    private fun setupPrivacySection() {
        val prefs = app.prefs
        binding.swSetHttps.isChecked = prefs.httpsOnly
        binding.swSetStripParams.isChecked = prefs.stripTrackingParams
        binding.swSet3pCookies.isChecked = prefs.blockThirdPartyCookies
        binding.swSetAntiFp.isChecked = prefs.antiFingerprinting
        binding.swSetLockIncognito.isChecked = prefs.lockIncognitoOnLeave
        binding.swSetSecureIncognito.isChecked = prefs.secureIncognitoWindow
        binding.swSetClearExit.isChecked = prefs.clearDataOnExit

        binding.swSetHttps.setOnCheckedChangeListener { _, v -> prefs.httpsOnly = v }
        binding.swSetStripParams.setOnCheckedChangeListener { _, v -> prefs.stripTrackingParams = v }
        binding.swSet3pCookies.setOnCheckedChangeListener { _, v -> prefs.blockThirdPartyCookies = v }
        binding.swSetAntiFp.setOnCheckedChangeListener { _, v ->
            prefs.antiFingerprinting = v
            prefs.blockWebRtc = v
        }
        binding.swSetLockIncognito.setOnCheckedChangeListener { _, v ->
            prefs.lockIncognitoOnLeave = v
            if (v && !initializing &&
                !app.incognitoLockManager.canUseSystemBiometricOrDeviceCredential(this) &&
                prefs.incognitoPinHash.isBlank()
            ) {
                promptSetFallbackPin()
            }
        }
        binding.swSetSecureIncognito.setOnCheckedChangeListener { _, v -> prefs.secureIncognitoWindow = v }
        binding.swSetClearExit.setOnCheckedChangeListener { _, v -> prefs.clearDataOnExit = v }
    }

    private fun promptSetFallbackPin() {
        SphairaDialog.showInputs(
            context = this,
            title = getString(R.string.pin_setup_title),
            fields = listOf(
                SphairaDialog.InputField(
                    hint = getString(R.string.pin_setup_hint),
                    inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD,
                )
            ),
            positiveLabel = getString(R.string.save),
            negativeLabel = getString(R.string.later),
            onSubmit = { values ->
                val pin = values.firstOrNull()?.trim().orEmpty()
                if (pin.length >= 4) {
                    app.incognitoLockManager.setCustomPin(pin)
                    Toast.makeText(this, getString(R.string.pin_saved), Toast.LENGTH_SHORT).show()
                } else {
                    Toast.makeText(this, getString(R.string.pin_min_digits), Toast.LENGTH_SHORT).show()
                }
            },
        )
    }

    private fun setupGeneralSection() {
        val prefs = app.prefs

        // Language Picker (Custom Monochrome Dialog)
        val langOptions = AppLanguageManager.buildOptions(getString(R.string.language_system))
        val currentLangTag = AppLanguageManager.getCurrentTag()
        val currentLangLabel = langOptions.firstOrNull { it.tag == currentLangTag }?.nativeLabel
            ?: getString(R.string.language_system)
        binding.tvLanguageValue.text = currentLangLabel
        binding.rowLanguage.setOnClickListener {
            val activeTag = AppLanguageManager.getCurrentTag()
            val opts = langOptions.map { lang ->
                SphairaDialog.ActionOption(
                    label = lang.nativeLabel,
                    accent = lang.tag == activeTag,
                ) {
                    if (lang.tag != AppLanguageManager.getCurrentTag()) {
                        AppLanguageManager.applyLanguage(lang.tag)
                    }
                }
            }
            SphairaDialog.showActionList(
                context = this,
                title = getString(R.string.settings_language),
                options = opts,
            )
        }

        // Theme Picker (Custom Monochrome Dialog)
        val themes = listOf(
            "dark" to getString(R.string.theme_oled_dark),
            "light" to getString(R.string.theme_alabaster_light),
            "system" to getString(R.string.theme_system),
        )
        fun updateThemeLabel() {
            val lbl = themes.firstOrNull { it.first == prefs.themeMode }?.second ?: getString(R.string.theme_oled_dark)
            binding.tvThemeValue.text = lbl
        }
        updateThemeLabel()
        binding.rowThemeMode.setOnClickListener {
            val opts = themes.map { (value, label) ->
                SphairaDialog.ActionOption(
                    label = label,
                    accent = value == prefs.themeMode,
                ) {
                    if (value != prefs.themeMode) {
                        prefs.themeMode = value
                        updateThemeLabel()
                        app.applyThemeMode(value)
                        recreate()
                    }
                }
            }
            SphairaDialog.showActionList(
                context = this,
                title = getString(R.string.settings_theme),
                options = opts,
            )
        }

        // Search Engine Picker (Custom Monochrome Dialog)
        fun updateSearchLabel() {
            binding.tvSearchEngineValue.text = prefs.searchEngine.label
        }
        updateSearchLabel()
        binding.rowSearchEngine.setOnClickListener {
            val opts = SearchEngine.entries.map { eng ->
                SphairaDialog.ActionOption(
                    label = eng.label,
                    accent = eng == prefs.searchEngine,
                ) {
                    prefs.searchEngine = eng
                    updateSearchLabel()
                }
            }
            SphairaDialog.showActionList(
                context = this,
                title = getString(R.string.settings_search_engine),
                options = opts,
            )
        }

        binding.swSetAutoHideCapsule.isChecked = prefs.autoHideCapsule
        binding.swSetAutoHideCapsule.setOnCheckedChangeListener { _, v -> prefs.autoHideCapsule = v }

        binding.swSetForceDark.isChecked = prefs.forceDarkWeb
        binding.swSetForceDark.setOnCheckedChangeListener { _, v -> prefs.forceDarkWeb = v }
    }
}
