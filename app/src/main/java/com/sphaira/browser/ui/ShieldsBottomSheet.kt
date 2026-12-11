package com.sphaira.browser.ui

import android.content.Context
import android.graphics.Color
import android.view.LayoutInflater
import androidx.core.content.ContextCompat
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.sphaira.browser.R
import com.sphaira.browser.SphairaApp
import com.sphaira.browser.browser.BrowserTab
import com.sphaira.browser.browser.UrlUtils
import com.sphaira.browser.data.SiteShieldConfig
import com.sphaira.browser.databinding.SheetShieldsBinding
import com.sphaira.browser.shield.ShieldMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

class ShieldsBottomSheet(
    private val context: Context,
    private val app: SphairaApp,
    private val scope: CoroutineScope,
    private val tab: BrowserTab,
    private val onConfigChanged: () -> Unit,
    private val onLaunchElementPicker: () -> Unit,
    private val onOpenFilterLists: () -> Unit,
) {
    fun show() {
        val dialog = BottomSheetDialog(context)
        val binding = SheetShieldsBinding.inflate(LayoutInflater.from(context))
        dialog.setContentView(binding.root)

        val host = UrlUtils.extractHost(tab.url)
        val isGlobal = host.isBlank()
        var currentCfg: SiteShieldConfig = app.repository.getSiteShieldSync(host, app.prefs)

        binding.tvShieldHost.text = if (isGlobal) "Pengaturan Global" else host
        binding.tvBlockedCount.text = tab.blockedCount.get().toString()

        val summary = tab.blockedDomainSummary().take(4)
        binding.tvBlockedDomains.text = if (summary.isEmpty()) {
            "${app.shieldEngine.totalActiveRules()} aturan aktif"
        } else {
            summary.joinToString("\n") { "${it.first} (${it.second})" }
        }

        fun syncModePills() {
            val isAggr = app.prefs.shieldMode == ShieldMode.AGGRESSIVE
            val secColor = ContextCompat.getColor(context, R.color.sph_text_secondary)
            if (isAggr) {
                binding.btnShieldModeStandard.background = null
                binding.btnShieldModeStandard.setTextColor(secColor)
                binding.btnShieldModeAggressive.setBackgroundResource(R.drawable.bg_btn_danger)
                binding.btnShieldModeAggressive.setTextColor(Color.WHITE)
            } else {
                binding.btnShieldModeStandard.setBackgroundResource(R.drawable.bg_btn_primary)
                binding.btnShieldModeStandard.setTextColor(Color.WHITE)
                binding.btnShieldModeAggressive.background = null
                binding.btnShieldModeAggressive.setTextColor(secColor)
            }
        }
        syncModePills()

        binding.btnShieldModeStandard.setOnClickListener {
            if (app.prefs.shieldMode != ShieldMode.STANDARD) {
                app.prefs.shieldMode = ShieldMode.STANDARD
                syncModePills()
                onConfigChanged()
            }
        }
        binding.btnShieldModeAggressive.setOnClickListener {
            if (app.prefs.shieldMode != ShieldMode.AGGRESSIVE) {
                app.prefs.shieldMode = ShieldMode.AGGRESSIVE
                syncModePills()
                onConfigChanged()
            }
        }

        var bindingUi = true
        fun syncToggleState() {
            bindingUi = true
            binding.swShieldMaster.isChecked = currentCfg.shieldsEnabled
            binding.swBlockAds.isChecked = currentCfg.blockAds
            binding.swBlockPopups.isChecked = currentCfg.blockPopups
            binding.swHttpsOnly.isChecked = currentCfg.httpsOnly
            binding.swBlockJs.isChecked = currentCfg.blockScripts
            binding.swAntiFp.isChecked = app.prefs.antiFingerprinting

            val active = currentCfg.shieldsEnabled
            binding.shieldTogglesGroup.alpha = if (active) 1f else 0.45f
            binding.swBlockAds.isEnabled = active
            binding.swBlockPopups.isEnabled = active
            binding.swHttpsOnly.isEnabled = active
            binding.swBlockJs.isEnabled = active && !isGlobal
            binding.swAntiFp.isEnabled = active
            bindingUi = false
        }

        fun persist(updated: SiteShieldConfig) {
            currentCfg = updated
            if (isGlobal) {
                app.prefs.globalShieldsEnabled = updated.shieldsEnabled
                app.prefs.blockAdsAndTrackers = updated.blockAds
                app.prefs.blockPopups = updated.blockPopups
                app.prefs.httpsOnly = updated.httpsOnly
                onConfigChanged()
            } else {
                scope.launch {
                    app.repository.saveSiteShield(updated)
                    onConfigChanged()
                }
            }
        }

        syncToggleState()

        binding.swShieldMaster.setOnCheckedChangeListener { _, checked ->
            if (bindingUi) return@setOnCheckedChangeListener
            persist(currentCfg.copy(shieldsEnabled = checked))
            syncToggleState()
        }
        binding.swBlockAds.setOnCheckedChangeListener { _, checked ->
            if (bindingUi) return@setOnCheckedChangeListener
            persist(currentCfg.copy(blockAds = checked))
        }
        binding.swBlockPopups.setOnCheckedChangeListener { _, checked ->
            if (bindingUi) return@setOnCheckedChangeListener
            persist(currentCfg.copy(blockPopups = checked))
        }
        binding.swHttpsOnly.setOnCheckedChangeListener { _, checked ->
            if (bindingUi) return@setOnCheckedChangeListener
            persist(currentCfg.copy(httpsOnly = checked))
        }
        binding.swBlockJs.setOnCheckedChangeListener { _, checked ->
            if (bindingUi) return@setOnCheckedChangeListener
            persist(currentCfg.copy(blockScripts = checked))
        }
        binding.swAntiFp.setOnCheckedChangeListener { _, checked ->
            if (bindingUi) return@setOnCheckedChangeListener
            app.prefs.antiFingerprinting = checked
            onConfigChanged()
        }

        binding.btnShieldPicker.isEnabled = !tab.isHome && tab.url.startsWith("http")
        binding.btnShieldPicker.alpha = if (binding.btnShieldPicker.isEnabled) 1f else 0.45f
        binding.btnShieldPicker.setOnClickListener {
            dialog.dismiss()
            onLaunchElementPicker()
        }

        binding.btnShieldFilters.setOnClickListener {
            dialog.dismiss()
            onOpenFilterLists()
        }

        dialog.show()
    }
}
