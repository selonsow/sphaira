package com.sphaira.browser.ui

import android.content.Context
import android.graphics.Typeface
import android.text.TextUtils
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.webkit.CookieManager
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.ContextCompat
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.sphaira.browser.R
import com.sphaira.browser.SphairaApp
import com.sphaira.browser.browser.BrowserTab
import com.sphaira.browser.browser.UrlUtils
import com.sphaira.browser.databinding.SheetFilgerGrabberBinding
import com.sphaira.browser.filger.CapturedMediaItem
import com.sphaira.browser.filger.FilgerDownloadTask
import com.sphaira.browser.filger.FilgerMount
import com.sphaira.browser.filger.FilgerProbeResult
import com.sphaira.browser.filger.FilgerQuickConnect
import com.sphaira.browser.filger.FilgerSendDownloadRequest
import com.sphaira.browser.filger.SubtitleTarget
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class FilgerGrabberBottomSheet(
    private val context: Context,
    private val app: SphairaApp,
    private val scope: CoroutineScope,
    private val tab: BrowserTab,
    private val onRescanDom: () -> Unit,
    private val onOpenUrlInNewTab: (String) -> Unit,
) {
    private var activeTabIndex = 0
    private var queuePollJob: Job? = null
    private var writableMounts: List<FilgerMount> = emptyList()
    private val selectedSubIds = mutableSetOf<String>()
    private val expandedItemIds = mutableSetOf<String>()
    private val engines = listOf("auto", "yt-dlp", "http")

    fun show() {
        val dialog = BottomSheetDialog(context)
        val binding = SheetFilgerGrabberBinding.inflate(LayoutInflater.from(context))

        dialog.setOnDismissListener {
            queuePollJob?.cancel()
            queuePollJob = null
        }

        binding.etFilgerUrl.setText(app.prefs.filgerServerUrl)
        binding.etFilgerToken.setText(app.prefs.filgerApiToken)
        binding.etFilgerDir.setText(app.prefs.filgerDefaultDir)
        binding.cbFilgerCookies.isChecked = app.prefs.filgerIncludeCookies
        binding.swFilgerAutoSubs.isChecked = app.prefs.filgerAutoPairSubs
        binding.swFilgerFilterSegs.isChecked = app.prefs.filgerFilterSegments

        binding.cbFilgerCookies.setOnCheckedChangeListener { _, checked ->
            app.prefs.filgerIncludeCookies = checked
        }
        binding.swFilgerAutoSubs.setOnCheckedChangeListener { _, checked ->
            app.prefs.filgerAutoPairSubs = checked
        }
        binding.swFilgerFilterSegs.setOnCheckedChangeListener { _, checked ->
            app.prefs.filgerFilterSegments = checked
        }

        val engineAdapter = ArrayAdapter(context, android.R.layout.simple_spinner_item, engines).apply {
            setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        }
        binding.spFilgerEngine.adapter = engineAdapter

        updateHeaderStatus(binding)
        populateMountsSpinner(binding, app.filgerApi.getCachedMounts())
        renderCapturedMedia(binding)

        switchTab(binding, if (app.prefs.isFilgerConfigured) 0 else 2)

        binding.tabFilgerGrabber.setOnClickListener { switchTab(binding, 0) }
        binding.tabFilgerQueue.setOnClickListener { switchTab(binding, 1) }
        binding.tabFilgerSettings.setOnClickListener { switchTab(binding, 2) }

        binding.btnBrowseFilgerDirs.setOnClickListener {
            val mountId = currentSelectedMount(binding)
            if (mountId.isBlank()) {
                toast(context.getString(R.string.filger_connect_first))
                switchTab(binding, 2)
                return@setOnClickListener
            }
            val startPath = binding.etFilgerDir.text?.toString()?.trim().orEmpty().ifBlank { "/" }
            openDirectoryPicker(binding, mountId, startPath)
        }

        binding.btnFilgerSendPage.setOnClickListener {
            if (tab.isHome || !tab.url.startsWith("http")) {
                toast(context.getString(R.string.filger_open_page_first))
                return@setOnClickListener
            }
            sendToFilger(
                binding = binding,
                url = tab.url,
                filename = "",
                engine = selectedEngine(binding),
                quality = "",
                headers = buildPageHeaders(tab.url),
                includeSelectedSubs = true,
            )
        }

        binding.btnFilgerProbe.setOnClickListener {
            if (!app.prefs.isFilgerConfigured) {
                toast(context.getString(R.string.filger_connect_first))
                switchTab(binding, 2)
                return@setOnClickListener
            }
            if (tab.isHome || !tab.url.startsWith("http")) {
                toast(context.getString(R.string.filger_open_page_first))
                return@setOnClickListener
            }
            binding.btnFilgerProbe.text = context.getString(R.string.filger_probing)
            binding.btnFilgerProbe.isEnabled = false
            scope.launch {
                val res = app.filgerApi.probeUrl(tab.url, buildPageHeaders(tab.url))
                binding.btnFilgerProbe.text = context.getString(R.string.filger_probe)
                binding.btnFilgerProbe.isEnabled = true
                res.onSuccess { probe ->
                    renderProbeResult(binding, probe)
                }.onFailure { err ->
                    toast(err.message ?: context.getString(R.string.filger_probe_failed))
                }
            }
        }

        binding.btnFilgerRescan.setOnClickListener {
            onRescanDom()
            scope.launch {
                delay(450)
                renderCapturedMedia(binding)
            }
        }

        binding.btnOpenFilgerWeb.setOnClickListener {
            val url = app.prefs.filgerServerUrl
            if (url.isBlank()) {
                toast(context.getString(R.string.filger_url_missing))
                switchTab(binding, 2)
            } else {
                dialog.dismiss()
                onOpenUrlInNewTab(url)
            }
        }

        binding.btnApplyQuickConnect.setOnClickListener {
            val raw = binding.etQuickConnect.text?.toString().orEmpty()
            val cfg = FilgerQuickConnect.parse(raw)
            if (cfg == null) {
                toast(context.getString(R.string.filger_quick_connect_invalid))
                return@setOnClickListener
            }
            binding.etFilgerUrl.setText(cfg.url)
            binding.etFilgerToken.setText(cfg.token)
            if (cfg.mount.isNotBlank()) app.prefs.filgerDefaultMount = cfg.mount
            if (cfg.dir.isNotBlank()) {
                app.prefs.filgerDefaultDir = cfg.dir
                binding.etFilgerDir.setText(cfg.dir)
            }
            binding.etQuickConnect.setText("")
            testAndSaveConnection(binding)
        }

        binding.btnFilgerTestSave.setOnClickListener {
            testAndSaveConnection(binding)
        }

        if (app.prefs.isFilgerConfigured) {
            scope.launch {
                app.filgerApi.testConnection().onSuccess { info ->
                    updateHeaderStatus(binding)
                    populateMountsSpinner(binding, info.mounts)
                }
            }
        }

        FloatingSheetHelper.showDetached(
            dialog = dialog,
            contentView = binding.root,
            scrollableBody = binding.filgerScroll,
            preferredScrollHeightDp = 420,
        )
    }

    private fun switchTab(binding: SheetFilgerGrabberBinding, index: Int) {
        activeTabIndex = index
        val tabs = listOf(binding.tabFilgerGrabber, binding.tabFilgerQueue, binding.tabFilgerSettings)
        val views = listOf(binding.viewFilgerGrabber, binding.viewFilgerQueue, binding.viewFilgerSettings)
        val secColor = ContextCompat.getColor(context, R.color.sph_text_secondary)
        val activeColor = ContextCompat.getColor(context, R.color.sph_text_primary)

        tabs.forEachIndexed { i, tv ->
            if (i == index) {
                tv.setBackgroundResource(R.drawable.bg_ios_segmented_thumb)
                tv.setTextColor(activeColor)
            } else {
                tv.background = null
                tv.setTextColor(secColor)
            }
        }
        views.forEachIndexed { i, v ->
            v.visibility = if (i == index) View.VISIBLE else View.GONE
        }

        queuePollJob?.cancel()
        queuePollJob = null
        if (index == 0) {
            renderCapturedMedia(binding)
        } else if (index == 1) {
            startQueuePolling(binding)
        }
    }

    private fun updateHeaderStatus(binding: SheetFilgerGrabberBinding) {
        if (app.prefs.isFilgerConfigured) {
            val host = UrlUtils.displayHost(app.prefs.filgerServerUrl)
            val user = app.prefs.filgerCachedUser
            binding.tvFilgerConnStatus.text = if (user.isNotBlank()) "$user · $host" else host
            binding.tvFilgerConnStatus.setTextColor(ContextCompat.getColor(context, R.color.sph_ios_blue))
            binding.pillYtdlp.visibility = if (app.prefs.filgerYtdlpReady) View.VISIBLE else View.GONE
            binding.pillFfmpeg.visibility = if (app.prefs.filgerFfmpegReady) View.VISIBLE else View.GONE
        } else {
            binding.tvFilgerConnStatus.text = context.getString(R.string.filger_not_connected)
            binding.tvFilgerConnStatus.setTextColor(ContextCompat.getColor(context, R.color.sph_text_secondary))
            binding.pillYtdlp.visibility = View.GONE
            binding.pillFfmpeg.visibility = View.GONE
        }
    }

    private fun populateMountsSpinner(binding: SheetFilgerGrabberBinding, mounts: List<FilgerMount>) {
        writableMounts = mounts.filter { !it.readOnly && it.canWrite }
        val labels = if (writableMounts.isEmpty()) {
            listOf(context.getString(R.string.filger_default_mount))
        } else {
            writableMounts.map { it.name }
        }
        val adapter = ArrayAdapter(context, android.R.layout.simple_spinner_item, labels).apply {
            setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        }
        binding.spFilgerMount.adapter = adapter
        val savedIdx = writableMounts.indexOfFirst { it.id == app.prefs.filgerDefaultMount }
        if (savedIdx >= 0) binding.spFilgerMount.setSelection(savedIdx)

        binding.spFilgerMount.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, pos: Int, id: Long) {
                writableMounts.getOrNull(pos)?.let { app.prefs.filgerDefaultMount = it.id }
            }

            override fun onNothingSelected(parent: AdapterView<*>?) = Unit
        }
    }

    private fun currentSelectedMount(binding: SheetFilgerGrabberBinding): String {
        val idx = binding.spFilgerMount.selectedItemPosition
        return writableMounts.getOrNull(idx)?.id ?: app.prefs.filgerDefaultMount
    }

    private fun selectedEngine(binding: SheetFilgerGrabberBinding): String {
        return engines.getOrNull(binding.spFilgerEngine.selectedItemPosition) ?: "auto"
    }

    private fun openDirectoryPicker(binding: SheetFilgerGrabberBinding, mountId: String, path: String) {
        scope.launch {
            val res = app.filgerApi.listDirectories(mountId, path)
            res.onSuccess { nodes ->
                val entries = mutableListOf<Pair<String, String>>()
                entries.add(context.getString(R.string.filger_dir_select, path) to "__SELECT__")
                if (path != "/" && path.isNotBlank()) {
                    val parent = path.trimEnd('/').substringBeforeLast('/', "").ifBlank { "/" }
                    entries.add(context.getString(R.string.filger_dir_up, parent) to parent)
                }
                nodes.forEach { n -> entries.add("📁 ${n.name}" to n.path) }

                val opts = entries.map { (label, target) ->
                    SphairaDialog.ActionOption(
                        label = label,
                        accent = target == "__SELECT__",
                    ) {
                        if (target == "__SELECT__") {
                            binding.etFilgerDir.setText(path)
                            app.prefs.filgerDefaultDir = path
                        } else {
                            openDirectoryPicker(binding, mountId, target)
                        }
                    }
                }
                SphairaDialog.showActionList(
                    context = context,
                    title = path,
                    options = opts,
                )
            }.onFailure { err ->
                toast(err.message ?: context.getString(R.string.filger_dir_failed))
            }
        }
    }

    private fun renderProbeResult(binding: SheetFilgerGrabberBinding, probe: FilgerProbeResult) {
        binding.probeResultBox.visibility = View.VISIBLE
        binding.probeResultBox.removeAllViews()

        val titleTv = TextView(context).apply {
            text = probe.title.ifBlank { probe.filename.ifBlank { context.getString(R.string.filger_probe_result) } }
            setTextColor(ContextCompat.getColor(context, R.color.sph_text_primary))
            textSize = 13f
            setTypeface(null, Typeface.BOLD)
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
        }
        binding.probeResultBox.addView(titleTv)

        val metaParts = mutableListOf<String>()
        if (probe.extractor.isNotBlank()) metaParts.add(probe.extractor)
        if (probe.height > 0) metaParts.add("${probe.height}p")
        if (probe.durationSec > 0) metaParts.add(UrlUtils.formatDuration(probe.durationSec))
        if (probe.totalBytes > 0) metaParts.add(UrlUtils.formatBytes(probe.totalBytes))
        if (metaParts.isNotEmpty()) {
            val metaTv = TextView(context).apply {
                text = metaParts.joinToString(" · ")
                setTextColor(ContextCompat.getColor(context, R.color.sph_text_secondary))
                textSize = 11f
                setPadding(0, dp(3), 0, dp(8))
            }
            binding.probeResultBox.addView(metaTv)
        }

        val onSolid = ContextCompat.getColor(context, R.color.sph_accent_on_solid)
        for (q in probe.qualities.take(6)) {
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setBackgroundResource(R.drawable.bg_card)
                setPadding(dp(12), dp(8), dp(12), dp(8))
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                ).apply { topMargin = dp(6) }
            }
            val labelText = buildString {
                append(q.label.ifBlank { if (q.height > 0) "${q.height}p" else q.id })
                if (q.codec.isNotBlank()) append(" · ${q.codec}")
                if (q.sizeBytes > 0) append(" · ${UrlUtils.formatBytes(q.sizeBytes)}")
            }
            row.addView(
                TextView(context).apply {
                    text = labelText
                    setTextColor(ContextCompat.getColor(context, R.color.sph_text_primary))
                    textSize = 12f
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                }
            )
            val sendBtn = TextView(context).apply {
                text = context.getString(R.string.send)
                setTextColor(onSolid)
                textSize = 11f
                setTypeface(null, Typeface.BOLD)
                setBackgroundResource(R.drawable.bg_btn_inverted)
                setPadding(dp(14), dp(6), dp(14), dp(6))
                setOnClickListener {
                    sendToFilger(
                        binding = binding,
                        url = q.url.ifBlank { tab.url },
                        filename = probe.filename,
                        engine = probe.engine.ifBlank { selectedEngine(binding) },
                        quality = q.id,
                        headers = buildPageHeaders(tab.url),
                        includeSelectedSubs = true,
                    )
                }
            }
            row.addView(sendBtn)
            binding.probeResultBox.addView(row)
        }
    }

    private fun renderCapturedMedia(binding: SheetFilgerGrabberBinding) {
        val items = app.tabMediaStore.getItems(tab.id)
        val mediaItems = items.filter { it.category != "subtitle" }
        val subItems = items.filter { it.category == "subtitle" }

        if (app.prefs.filgerAutoPairSubs && selectedSubIds.isEmpty()) {
            subItems.forEach { selectedSubIds.add(it.id) }
        }

        binding.capturedMediaContainer.removeAllViews()
        if (mediaItems.isEmpty()) {
            binding.tvStreamsHeader.visibility = View.GONE
            val emptyTv = TextView(context).apply {
                text = context.getString(R.string.filger_empty_media)
                setTextColor(ContextCompat.getColor(context, R.color.sph_text_secondary))
                textSize = 12f
                gravity = Gravity.CENTER
                setPadding(dp(12), dp(24), dp(12), dp(24))
            }
            binding.capturedMediaContainer.addView(emptyTv)
        } else {
            binding.tvStreamsHeader.visibility = View.VISIBLE
            binding.tvStreamsHeader.text = context.getString(R.string.filger_streams_header, mediaItems.size)
            for (item in mediaItems) {
                binding.capturedMediaContainer.addView(buildMediaCard(binding, item))
            }
        }

        binding.capturedSubsContainer.removeAllViews()
        if (subItems.isEmpty()) {
            binding.tvSubsHeader.visibility = View.GONE
        } else {
            binding.tvSubsHeader.visibility = View.VISIBLE
            for (sub in subItems) {
                binding.capturedSubsContainer.addView(buildSubtitleRow(binding, sub))
            }
        }
    }

    private fun buildMediaCard(binding: SheetFilgerGrabberBinding, item: CapturedMediaItem): View {
        val onSolid = ContextCompat.getColor(context, R.color.sph_accent_on_solid)
        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(R.drawable.bg_card_elevated)
            setPadding(dp(14), dp(12), dp(14), dp(12))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { bottomMargin = dp(8) }
        }

        val topRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val badge = TextView(context).apply {
            text = item.format
            setTextColor(onSolid)
            textSize = 10f
            setTypeface(null, Typeface.BOLD)
            setBackgroundResource(R.drawable.bg_btn_inverted)
            setPadding(dp(8), dp(3), dp(8), dp(3))
        }
        topRow.addView(badge)

        if (item.quality.isNotBlank()) {
            val qBadge = TextView(context).apply {
                text = item.quality
                setTextColor(ContextCompat.getColor(context, R.color.sph_text_primary))
                textSize = 10f
                setTypeface(null, Typeface.BOLD)
                setBackgroundResource(R.drawable.bg_shield_pill)
                setPadding(dp(8), dp(3), dp(8), dp(3))
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                ).apply { marginStart = dp(6) }
            }
            topRow.addView(qBadge)
        }

        val metaRight = mutableListOf<String>()
        if (item.durationSec > 0) metaRight.add(UrlUtils.formatDuration(item.durationSec))
        val effectiveSize = if (item.size > 0) item.size else item.estSizeBytes
        if (effectiveSize > 0) metaRight.add(UrlUtils.formatBytes(effectiveSize))
        if (item.videoCodec.isNotBlank()) metaRight.add(item.videoCodec)

        topRow.addView(
            TextView(context).apply {
                text = metaRight.joinToString(" · ")
                setTextColor(ContextCompat.getColor(context, R.color.sph_text_muted))
                textSize = 10f
                gravity = Gravity.END
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
        )
        card.addView(topRow)

        val nameRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = dp(8) }
        }

        val titleCol = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        titleCol.addView(
            TextView(context).apply {
                text = item.suggestedName.ifBlank { item.filename.ifBlank { item.url } }
                setTextColor(ContextCompat.getColor(context, R.color.sph_text_primary))
                textSize = 13f
                setTypeface(null, Typeface.BOLD)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.MIDDLE
            }
        )
        titleCol.addView(
            TextView(context).apply {
                text = UrlUtils.displayHost(item.url)
                setTextColor(ContextCompat.getColor(context, R.color.sph_text_muted))
                textSize = 11f
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            }
        )
        nameRow.addView(titleCol)

        if (item.variants.size > 1) {
            val isExpanded = item.id in expandedItemIds
            val varBtn = TextView(context).apply {
                text = if (isExpanded) {
                    context.getString(R.string.filger_qualities_hide)
                } else {
                    context.getString(R.string.filger_qualities_more, item.variants.size)
                }
                setTextColor(ContextCompat.getColor(context, R.color.sph_text_secondary))
                textSize = 11f
                setPadding(dp(8), dp(6), dp(8), dp(6))
                setOnClickListener {
                    if (isExpanded) expandedItemIds.remove(item.id) else expandedItemIds.add(item.id)
                    renderCapturedMedia(binding)
                }
            }
            nameRow.addView(varBtn)
        }

        val sendBtn = TextView(context).apply {
            text = context.getString(R.string.send)
            setTextColor(onSolid)
            textSize = 11f
            setTypeface(null, Typeface.BOLD)
            setBackgroundResource(R.drawable.bg_btn_inverted)
            setPadding(dp(14), dp(6), dp(14), dp(6))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { marginStart = dp(6) }
            setOnClickListener {
                sendToFilger(
                    binding = binding,
                    url = item.url,
                    filename = item.suggestedName,
                    engine = if (selectedEngine(binding) == "auto") item.engine else selectedEngine(binding),
                    quality = "",
                    headers = mergeHeaders(item.headers, item.url),
                    includeSelectedSubs = true,
                )
            }
        }
        nameRow.addView(sendBtn)
        card.addView(nameRow)

        if (item.id in expandedItemIds && item.variants.isNotEmpty()) {
            for (v in item.variants.take(8)) {
                val vRow = LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setBackgroundResource(R.drawable.bg_card)
                    setPadding(dp(10), dp(6), dp(10), dp(6))
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                    ).apply { topMargin = dp(6) }
                }
                val vLabel = buildString {
                    append(v.label)
                    if (v.codec.isNotBlank()) append(" · ${v.codec}")
                    if (v.sizeBytes > 0) append(" · ~${UrlUtils.formatBytes(v.sizeBytes)}")
                }
                vRow.addView(
                    TextView(context).apply {
                        text = vLabel
                        setTextColor(ContextCompat.getColor(context, R.color.sph_text_primary))
                        textSize = 11f
                        layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                    }
                )
                vRow.addView(
                    TextView(context).apply {
                        text = context.getString(R.string.send)
                        setTextColor(ContextCompat.getColor(context, R.color.sph_text_primary))
                        textSize = 10f
                        setTypeface(null, Typeface.BOLD)
                        setBackgroundResource(R.drawable.bg_btn_outline)
                        setPadding(dp(12), dp(5), dp(12), dp(5))
                        setOnClickListener {
                            sendToFilger(
                                binding = binding,
                                url = v.url.ifBlank { item.url },
                                filename = item.suggestedName,
                                engine = item.engine,
                                quality = if (v.url.isBlank()) v.id else "",
                                headers = mergeHeaders(item.headers, v.url.ifBlank { item.url }),
                                includeSelectedSubs = true,
                            )
                        }
                    }
                )
                card.addView(vRow)
            }
        }
        return card
    }

    private fun buildSubtitleRow(binding: SheetFilgerGrabberBinding, sub: CapturedMediaItem): View {
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundResource(R.drawable.bg_card)
            setPadding(dp(10), dp(4), dp(10), dp(4))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { bottomMargin = dp(6) }
        }
        val cb = CheckBox(context).apply {
            isChecked = sub.id in selectedSubIds
            text = "${sub.lang.uppercase().ifBlank { "UND" }} · ${sub.format}"
            setTextColor(ContextCompat.getColor(context, R.color.sph_text_primary))
            textSize = 11f
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            setOnCheckedChangeListener { _, checked ->
                if (checked) selectedSubIds.add(sub.id) else selectedSubIds.remove(sub.id)
            }
        }
        row.addView(cb)

        row.addView(
            TextView(context).apply {
                text = context.getString(R.string.send)
                setTextColor(ContextCompat.getColor(context, R.color.sph_text_primary))
                textSize = 11f
                setTypeface(null, Typeface.BOLD)
                setPadding(dp(10), dp(4), dp(10), dp(4))
                setOnClickListener {
                    sendToFilger(
                        binding = binding,
                        url = sub.url,
                        filename = sub.suggestedName,
                        engine = "http",
                        quality = "",
                        headers = mergeHeaders(sub.headers, sub.url),
                        includeSelectedSubs = false,
                    )
                }
            }
        )
        return row
    }

    private fun sendToFilger(
        binding: SheetFilgerGrabberBinding,
        url: String,
        filename: String,
        engine: String,
        quality: String,
        headers: Map<String, String>,
        includeSelectedSubs: Boolean,
    ) {
        if (!app.prefs.isFilgerConfigured) {
            toast(context.getString(R.string.filger_connect_first))
            switchTab(binding, 2)
            return
        }
        val dir = binding.etFilgerDir.text?.toString()?.trim().orEmpty().ifBlank { "/" }
        app.prefs.filgerDefaultDir = dir

        val subs = if (includeSelectedSubs && app.prefs.filgerAutoPairSubs) {
            app.tabMediaStore.getItems(tab.id)
                .filter { it.category == "subtitle" && it.id in selectedSubIds }
                .map { SubtitleTarget(lang = it.lang.ifBlank { "und" }, url = it.url, ext = it.ext) }
        } else emptyList()

        val req = FilgerSendDownloadRequest(
            mount = currentSelectedMount(binding),
            targetDir = dir,
            url = url,
            engine = engine,
            filename = filename,
            quality = quality,
            subtitleTargets = subs,
            headers = headers,
        )

        scope.launch {
            val res = app.filgerApi.sendDownload(req)
            res.onSuccess { name ->
                toast(context.getString(R.string.filger_sent, name))
            }.onFailure { err ->
                toast(context.getString(R.string.filger_send_failed, err.message ?: ""))
            }
        }
    }

    private fun startQueuePolling(binding: SheetFilgerGrabberBinding) {
        if (!app.prefs.isFilgerConfigured) {
            binding.tvQueueSummary.text = context.getString(R.string.filger_queue_not_connected)
            binding.queueListContainer.removeAllViews()
            return
        }
        queuePollJob?.cancel()
        queuePollJob = scope.launch {
            while (isActive && activeTabIndex == 1) {
                val res = app.filgerApi.getQueue()
                res.onSuccess { tasks ->
                    renderQueue(binding, tasks)
                }.onFailure { err ->
                    binding.tvQueueSummary.text = err.message ?: context.getString(R.string.filger_queue_load_failed)
                }
                delay(2000L)
            }
        }
    }

    private fun renderQueue(binding: SheetFilgerGrabberBinding, tasks: List<FilgerDownloadTask>) {
        val active = tasks.count { it.status == "downloading" || it.status == "queued" || it.status == "merging" }
        binding.tvQueueSummary.text = context.getString(R.string.filger_queue_summary, tasks.size, active)
        binding.queueListContainer.removeAllViews()

        if (tasks.isEmpty()) {
            binding.queueListContainer.addView(
                TextView(context).apply {
                    text = context.getString(R.string.filger_queue_empty)
                    setTextColor(ContextCompat.getColor(context, R.color.sph_text_secondary))
                    textSize = 12f
                    gravity = Gravity.CENTER
                    setPadding(dp(12), dp(24), dp(12), dp(24))
                }
            )
            return
        }

        for (task in tasks.take(25)) {
            val card = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setBackgroundResource(R.drawable.bg_card_elevated)
                setPadding(dp(12), dp(10), dp(12), dp(10))
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                ).apply { bottomMargin = dp(8) }
            }

            card.addView(
                TextView(context).apply {
                    text = task.filename
                    setTextColor(ContextCompat.getColor(context, R.color.sph_text_primary))
                    textSize = 12f
                    setTypeface(null, Typeface.BOLD)
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.MIDDLE
                }
            )

            val pct = task.progress.toInt().coerceIn(0, 100)
            val stats = buildString {
                append(task.status.uppercase())
                append(" · $pct%")
                if (task.speedBps > 0) append(" · ${UrlUtils.formatSpeed(task.speedBps)}")
                if (task.totalBytes > 0) {
                    append(" · ${UrlUtils.formatBytes(task.downloadedBytes)} / ${UrlUtils.formatBytes(task.totalBytes)}")
                }
            }
            card.addView(
                TextView(context).apply {
                    text = stats
                    setTextColor(ContextCompat.getColor(context, R.color.sph_text_muted))
                    textSize = 10f
                    setPadding(0, dp(3), 0, dp(6))
                }
            )

            val pb = ProgressBar(context, null, android.R.attr.progressBarStyleHorizontal).apply {
                max = 100
                progress = pct
                progressTintList = ContextCompat.getColorStateList(context, R.color.sph_accent_solid)
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(4))
            }
            card.addView(pb)

            val actionsRow = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.END
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                ).apply { topMargin = dp(8) }
            }

            fun addAction(label: String, action: String, danger: Boolean = false) {
                actionsRow.addView(
                    TextView(context).apply {
                        text = label
                        setTextColor(
                            ContextCompat.getColor(
                                context,
                                if (danger) R.color.sph_status_danger else R.color.sph_text_primary,
                            )
                        )
                        textSize = 11f
                        setTypeface(null, Typeface.BOLD)
                        setBackgroundResource(R.drawable.bg_btn_outline)
                        setPadding(dp(12), dp(5), dp(12), dp(5))
                        layoutParams = LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.WRAP_CONTENT,
                            LinearLayout.LayoutParams.WRAP_CONTENT,
                        ).apply { marginStart = dp(6) }
                        setOnClickListener {
                            scope.launch {
                                app.filgerApi.controlDownload(task.id, action).onFailure {
                                    toast(it.message ?: context.getString(R.string.failed_prefix, ""))
                                }
                                app.filgerApi.getQueue().onSuccess { renderQueue(binding, it) }
                            }
                        }
                    }
                )
            }

            when (task.status.lowercase()) {
                "downloading", "queued" -> {
                    if (task.resumable) addAction(context.getString(R.string.filger_pause), "pause")
                    addAction(context.getString(R.string.cancel), "cancel", danger = true)
                }
                "paused" -> {
                    addAction(context.getString(R.string.filger_resume), "resume")
                    addAction(context.getString(R.string.cancel), "cancel", danger = true)
                }
                "failed", "canceled" -> {
                    addAction(context.getString(R.string.filger_retry), "retry")
                    addAction(context.getString(R.string.delete), "delete", danger = true)
                }
                else -> addAction(context.getString(R.string.delete), "delete", danger = true)
            }

            card.addView(actionsRow)
            binding.queueListContainer.addView(card)
        }
    }

    private fun testAndSaveConnection(binding: SheetFilgerGrabberBinding) {
        val url = binding.etFilgerUrl.text?.toString().orEmpty().trim()
        val token = binding.etFilgerToken.text?.toString().orEmpty().trim()
        if (url.isBlank() || token.isBlank()) {
            toast(context.getString(R.string.filger_fill_url_token))
            return
        }
        binding.btnFilgerTestSave.text = context.getString(R.string.filger_connecting)
        binding.btnFilgerTestSave.isEnabled = false
        scope.launch {
            val res = app.filgerApi.testConnection(url, token)
            binding.btnFilgerTestSave.text = context.getString(R.string.filger_test_save)
            binding.btnFilgerTestSave.isEnabled = true
            res.onSuccess { info ->
                updateHeaderStatus(binding)
                populateMountsSpinner(binding, info.mounts)
                toast(context.getString(R.string.filger_connected_as, info.username))
                switchTab(binding, 0)
            }.onFailure { err ->
                toast(context.getString(R.string.filger_connect_failed, err.message ?: ""))
            }
        }
    }

    private fun buildPageHeaders(url: String): Map<String, String> {
        val map = mutableMapOf<String, String>()
        if (tab.url.startsWith("http")) map["Referer"] = tab.url
        tab.webView?.settings?.userAgentString?.let { map["User-Agent"] = it }
        if (app.prefs.filgerIncludeCookies && !tab.isIncognito) {
            val ck = runCatching { CookieManager.getInstance().getCookie(url) }.getOrNull()
            if (!ck.isNullOrBlank()) map["Cookie"] = ck
        }
        return map
    }

    private fun mergeHeaders(base: Map<String, String>, url: String): Map<String, String> {
        val merged = LinkedHashMap<String, String>(base)
        if (!app.prefs.filgerIncludeCookies || tab.isIncognito) {
            merged.remove("Cookie")
        } else if (!merged.containsKey("Cookie")) {
            val ck = runCatching { CookieManager.getInstance().getCookie(url) }.getOrNull()
            if (!ck.isNullOrBlank()) merged["Cookie"] = ck
        }
        return merged
    }

    private fun dp(v: Int): Int = (v * context.resources.displayMetrics.density).toInt()

    private fun toast(msg: String) {
        Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
    }
}
