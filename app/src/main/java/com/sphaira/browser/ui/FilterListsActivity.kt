package com.sphaira.browser.ui

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.sphaira.browser.SphairaApp
import com.sphaira.browser.data.CustomCosmeticRule
import com.sphaira.browser.data.FilterSubscription
import com.sphaira.browser.databinding.ActivityListScreenBinding
import com.sphaira.browser.databinding.ItemListRowBinding
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class FilterListsActivity : AppCompatActivity() {

    private lateinit var binding: ActivityListScreenBinding
    private lateinit var app: SphairaApp
    private lateinit var adapter: FilterAdapter

    private sealed class Row {
        data class Sub(val item: FilterSubscription) : Row()
        data class CustomRule(val item: CustomCosmeticRule) : Row()
        data object AddFilterButton : Row()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        app = application as SphairaApp
        binding = ActivityListScreenBinding.inflate(layoutInflater)
        setContentView(binding.root)
        WindowInsetsHelper.applyStandardSystemInsets(this, binding.root)

        binding.tvListTitle.text = "Daftar Filter"
        binding.btnListBack.setOnClickListener { finish() }
        binding.btnListAction.visibility = View.VISIBLE
        binding.btnListAction.text = "Update"
        binding.btnListAction.setOnClickListener { updateAllFilters() }

        adapter = FilterAdapter(
            onToggleSub = { sub, enabled ->
                lifecycleScope.launch {
                    app.repository.setFilterEnabled(sub.id, enabled)
                    reloadEngine()
                    loadData()
                }
            },
            onDeleteSub = { sub ->
                lifecycleScope.launch {
                    app.repository.deleteFilterSubscription(sub.id)
                    reloadEngine()
                    loadData()
                }
            },
            onDeleteRule = { rule ->
                lifecycleScope.launch {
                    app.repository.deleteCustomCosmeticRule(rule.id)
                    loadData()
                }
            },
            onAddCustomFilter = { showAddFilterDialog() },
        )

        binding.rvListItems.layoutManager = LinearLayoutManager(this)
        binding.rvListItems.adapter = adapter
        loadData()
    }

    private fun loadData() {
        lifecycleScope.launch {
            val subs = app.repository.getFilterSubscriptions()
            val rules = app.repository.getCustomCosmeticRules()
            val rows = mutableListOf<Row>()
            subs.forEach { rows.add(Row.Sub(it)) }
            rows.add(Row.AddFilterButton)
            rules.forEach { rows.add(Row.CustomRule(it)) }
            adapter.submit(rows)
        }
    }

    private suspend fun reloadEngine() = withContext(Dispatchers.IO) {
        val subs = app.repository.getFilterSubscriptions()
        app.shieldEngine.loadAllEnabled(this@FilterListsActivity, subs)
    }

    private fun updateAllFilters() {
        binding.btnListAction.text = "Updating..."
        binding.btnListAction.isEnabled = false
        lifecycleScope.launch {
            val (ok, fail) = app.filterUpdater.updateAllEnabled()
            binding.btnListAction.text = "Update"
            binding.btnListAction.isEnabled = true
            Toast.makeText(
                this@FilterListsActivity,
                "Filter diperbarui ($ok ok${if (fail > 0) ", $fail gagal" else ""})",
                Toast.LENGTH_SHORT,
            ).show()
            loadData()
        }
    }

    private fun showAddFilterDialog() {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 24, 48, 8)
        }
        val etName = EditText(this).apply { hint = "Nama daftar filter" }
        val etUrl = EditText(this).apply { hint = "https://.../filter.txt" }
        box.addView(etName)
        box.addView(etUrl)

        AlertDialog.Builder(this)
            .setTitle("Tambah Filter URL")
            .setView(box)
            .setPositiveButton("Simpan") { _, _ ->
                val name = etName.text?.toString()?.trim().orEmpty()
                val url = etUrl.text?.toString()?.trim().orEmpty()
                if (name.isNotBlank() && url.startsWith("http")) {
                    lifecycleScope.launch {
                        app.repository.addCustomFilterSubscription(name, url)
                        loadData()
                        updateAllFilters()
                    }
                } else {
                    Toast.makeText(this, "Masukkan nama dan URL valid", Toast.LENGTH_SHORT).show()
                }
            }
            .setNegativeButton("Batal", null)
            .show()
    }

    private class FilterAdapter(
        private val onToggleSub: (FilterSubscription, Boolean) -> Unit,
        private val onDeleteSub: (FilterSubscription) -> Unit,
        private val onDeleteRule: (CustomCosmeticRule) -> Unit,
        private val onAddCustomFilter: () -> Unit,
    ) : RecyclerView.Adapter<FilterAdapter.VH>() {

        private var rows: List<Row> = emptyList()

        fun submit(list: List<Row>) {
            rows = list
            notifyDataSetChanged()
        }

        class VH(val b: ItemListRowBinding) : RecyclerView.ViewHolder(b.root)

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH =
            VH(ItemListRowBinding.inflate(LayoutInflater.from(parent.context), parent, false))

        override fun getItemCount(): Int = rows.size

        override fun onBindViewHolder(holder: VH, position: Int) {
            holder.b.swRowToggle.setOnCheckedChangeListener(null)
            holder.b.pbRowProgress.visibility = View.GONE
            when (val row = rows[position]) {
                is Row.Sub -> {
                    val sub = row.item
                    holder.b.tvRowTitle.text = sub.name
                    val meta = if (sub.builtIn) {
                        "Bawaan offline"
                    } else if (sub.ruleCount > 0) {
                        "${sub.ruleCount} aturan"
                    } else {
                        "Belum diunduh"
                    }
                    holder.b.tvRowSubtitle.text = meta
                    holder.b.swRowToggle.visibility = View.VISIBLE
                    holder.b.swRowToggle.isChecked = sub.enabled
                    holder.b.swRowToggle.setOnCheckedChangeListener { _, checked ->
                        onToggleSub(sub, checked)
                    }
                    holder.b.btnRowDelete.visibility = if (sub.builtIn) View.GONE else View.VISIBLE
                    holder.b.btnRowDelete.setOnClickListener { onDeleteSub(sub) }
                    holder.b.root.setOnClickListener(null)
                }
                is Row.AddFilterButton -> {
                    holder.b.tvRowTitle.text = "+ Tambah Daftar Filter (URL)"
                    holder.b.tvRowSubtitle.text = "Format AdBlock / EasyList / Hosts"
                    holder.b.swRowToggle.visibility = View.GONE
                    holder.b.btnRowDelete.visibility = View.GONE
                    holder.b.root.setOnClickListener { onAddCustomFilter() }
                }
                is Row.CustomRule -> {
                    val rule = row.item
                    holder.b.tvRowTitle.text = "Elemen: ${rule.host}"
                    holder.b.tvRowSubtitle.text = rule.selector
                    holder.b.swRowToggle.visibility = View.GONE
                    holder.b.btnRowDelete.visibility = View.VISIBLE
                    holder.b.btnRowDelete.setOnClickListener { onDeleteRule(rule) }
                    holder.b.root.setOnClickListener(null)
                }
            }
        }
    }
}
