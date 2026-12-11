package com.sphaira.browser.ui

import android.os.Bundle
import android.text.InputType
import android.view.View
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.sphaira.browser.SphairaApp
import com.sphaira.browser.data.DohProvider
import com.sphaira.browser.data.NetworkMode
import com.sphaira.browser.data.SearchEngine
import com.sphaira.browser.databinding.ActivitySettingsBinding
import kotlinx.coroutines.launch

class SettingsActivity : AppCompatActivity() {

    private lateinit var binding: ActivitySettingsBinding
    private lateinit var app: SphairaApp
    private var initializing = true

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
        val dohEntries = DohProvider.entries
        binding.spDohProvider.adapter = ArrayAdapter(
            this,
            android.R.layout.simple_spinner_item,
            dohEntries.map { it.label },
        ).apply {
            setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        }
        binding.spDohProvider.setSelection(dohEntries.indexOf(prefs.dohProvider).coerceAtLeast(0))
        binding.etCustomDohUrl.setText(prefs.customDohUrl)
        binding.etProxyHost.setText(prefs.proxyHost)
        binding.etProxyPort.setText(prefs.proxyPort.toString())
        binding.etProxyUser.setText(prefs.proxyUsername)
        binding.etProxyPass.setText(prefs.proxyPassword)

        fun updateModeVisibility(mode: NetworkMode) {
            binding.dohConfigBox.visibility = if (mode == NetworkMode.DOH) View.VISIBLE else View.GONE
            binding.proxyConfigBox.visibility =
                if (mode == NetworkMode.PROXY_HTTP || mode == NetworkMode.PROXY_SOCKS5) View.VISIBLE else View.GONE
            val selDoh = dohEntries.getOrElse(binding.spDohProvider.selectedItemPosition) { DohProvider.CLOUDFLARE }
            binding.etCustomDohUrl.visibility =
                if (mode == NetworkMode.DOH && selDoh == DohProvider.CUSTOM) View.VISIBLE else View.GONE
        }

        val initialCheckedId = when (prefs.networkMode) {
            NetworkMode.DIRECT -> binding.rbDirect.id
            NetworkMode.DOH -> binding.rbDoh.id
            NetworkMode.PROXY_HTTP -> binding.rbHttpProxy.id
            NetworkMode.PROXY_SOCKS5 -> binding.rbSocks5.id
        }
        binding.rgNetworkMode.check(initialCheckedId)
        updateModeVisibility(prefs.networkMode)

        binding.rgNetworkMode.setOnCheckedChangeListener { _, checkedId ->
            val mode = when (checkedId) {
                binding.rbDoh.id -> NetworkMode.DOH
                binding.rbHttpProxy.id -> NetworkMode.PROXY_HTTP
                binding.rbSocks5.id -> NetworkMode.PROXY_SOCKS5
                else -> NetworkMode.DIRECT
            }
            updateModeVisibility(mode)
            binding.btnTestNetwork.text = "Simpan & Uji Koneksi"
            if (!initializing) {
                saveNetworkFields(mode)
                app.proxyManager.applyCurrentConfig()
            }
        }

        binding.spDohProvider.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, pos: Int, id: Long) {
                val chosen = dohEntries.getOrElse(pos) { DohProvider.CLOUDFLARE }
                binding.etCustomDohUrl.visibility =
                    if (binding.rgNetworkMode.checkedRadioButtonId == binding.rbDoh.id && chosen == DohProvider.CUSTOM) {
                        View.VISIBLE
                    } else View.GONE
                if (!initializing) {
                    prefs.dohProvider = chosen
                    binding.btnTestNetwork.text = "Simpan & Uji Koneksi"
                    app.proxyManager.applyCurrentConfig()
                }
            }

            override fun onNothingSelected(parent: AdapterView<*>?) = Unit
        }

        binding.btnTestNetwork.setOnClickListener {
            val mode = when (binding.rgNetworkMode.checkedRadioButtonId) {
                binding.rbDoh.id -> NetworkMode.DOH
                binding.rbHttpProxy.id -> NetworkMode.PROXY_HTTP
                binding.rbSocks5.id -> NetworkMode.PROXY_SOCKS5
                else -> NetworkMode.DIRECT
            }
            saveNetworkFields(mode)
            binding.btnTestNetwork.text = "Menguji..."
            binding.btnTestNetwork.isEnabled = false

            app.proxyManager.applyCurrentConfig {
                lifecycleScope.launch {
                    val res = app.proxyManager.testConnection()
                    binding.btnTestNetwork.isEnabled = true
                    res.onSuccess { ms ->
                        binding.btnTestNetwork.text = "Terhubung · ${ms} ms"
                    }.onFailure { err ->
                        binding.btnTestNetwork.text = "Simpan & Uji Koneksi"
                        Toast.makeText(this@SettingsActivity, "Gagal: ${err.message}", Toast.LENGTH_LONG).show()
                    }
                }
            }
        }
    }

    private fun saveNetworkFields(mode: NetworkMode) {
        val prefs = app.prefs
        prefs.networkMode = mode
        prefs.dohProvider = DohProvider.entries.getOrElse(binding.spDohProvider.selectedItemPosition) { DohProvider.CLOUDFLARE }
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
        val input = EditText(this).apply {
            hint = "PIN 4-8 digit"
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD
        }
        AlertDialog.Builder(this)
            .setTitle("Atur PIN Incognito")
            .setView(input)
            .setPositiveButton("Simpan") { _, _ ->
                val pin = input.text?.toString()?.trim().orEmpty()
                if (pin.length >= 4) {
                    app.incognitoLockManager.setCustomPin(pin)
                    Toast.makeText(this, "PIN Incognito tersimpan", Toast.LENGTH_SHORT).show()
                } else {
                    Toast.makeText(this, "Minimal 4 digit", Toast.LENGTH_SHORT).show()
                }
            }
            .setNegativeButton("Nanti", null)
            .show()
    }

    private fun setupGeneralSection() {
        val prefs = app.prefs
        val engines = SearchEngine.entries
        binding.spSearchEngine.adapter = ArrayAdapter(
            this,
            android.R.layout.simple_spinner_item,
            engines.map { it.label },
        ).apply {
            setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        }
        binding.spSearchEngine.setSelection(engines.indexOf(prefs.searchEngine).coerceAtLeast(0))
        binding.spSearchEngine.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, pos: Int, id: Long) {
                if (!initializing) prefs.searchEngine = engines.getOrElse(pos) { SearchEngine.DUCKDUCKGO }
            }

            override fun onNothingSelected(parent: AdapterView<*>?) = Unit
        }

        val themeValues = listOf("dark", "light", "system")
        val themeLabels = listOf("OLED Gelap", "Terang", "Ikuti Sistem")
        binding.spThemeMode.adapter = ArrayAdapter(
            this,
            android.R.layout.simple_spinner_item,
            themeLabels,
        ).apply {
            setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        }
        binding.spThemeMode.setSelection(themeValues.indexOf(prefs.themeMode).coerceAtLeast(0))
        binding.spThemeMode.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, pos: Int, id: Long) {
                val chosen = themeValues.getOrElse(pos) { "dark" }
                if (!initializing && chosen != prefs.themeMode) {
                    prefs.themeMode = chosen
                    app.applyThemeMode(chosen)
                }
            }

            override fun onNothingSelected(parent: AdapterView<*>?) = Unit
        }

        binding.swSetForceDark.isChecked = prefs.forceDarkWeb
        binding.swSetForceDark.setOnCheckedChangeListener { _, v -> prefs.forceDarkWeb = v }
    }
}
