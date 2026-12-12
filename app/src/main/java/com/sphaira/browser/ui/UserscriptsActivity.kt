package com.sphaira.browser.ui

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.sphaira.browser.R
import com.sphaira.browser.SphairaApp
import com.sphaira.browser.data.UserscriptItem
import com.sphaira.browser.databinding.ActivityListScreenBinding
import com.sphaira.browser.databinding.ItemListRowBinding
import com.sphaira.browser.features.UserscriptEngine
import kotlinx.coroutines.launch

class UserscriptsActivity : AppCompatActivity() {

    private lateinit var binding: ActivityListScreenBinding
    private lateinit var app: SphairaApp
    private lateinit var adapter: UserscriptAdapter

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        app = application as SphairaApp
        binding = ActivityListScreenBinding.inflate(layoutInflater)
        setContentView(binding.root)
        WindowInsetsHelper.applyStandardSystemInsets(this, binding.root)

        binding.tvListTitle.text = getString(R.string.userscripts)
        binding.btnListBack.setOnClickListener { finish() }
        binding.btnListAction.visibility = View.VISIBLE
        binding.btnListAction.text = getString(R.string.userscripts_add)
        binding.btnListAction.setOnClickListener { showEditorDialog(null) }

        adapter = UserscriptAdapter(
            onEdit = { showEditorDialog(it) },
            onToggle = { item, enabled ->
                lifecycleScope.launch {
                    app.repository.setUserscriptEnabled(item.id, enabled)
                }
            },
            onDelete = { item ->
                lifecycleScope.launch {
                    app.repository.deleteUserscript(item.id)
                    loadData()
                }
            },
        )
        binding.rvListItems.layoutManager = LinearLayoutManager(this)
        binding.rvListItems.adapter = adapter
        loadData()
    }

    private fun loadData() {
        lifecycleScope.launch {
            val items = app.repository.getUserscripts()
            adapter.submit(items)
            binding.tvListEmpty.visibility = if (items.isEmpty()) View.VISIBLE else View.GONE
            binding.tvListEmpty.text = getString(R.string.userscripts_empty)
        }
    }

    private fun showEditorDialog(existing: UserscriptItem?) {
        val starter = existing?.code ?: """
            // ==UserScript==
            // @name         New Script
            // @match        *://*/*
            // @run-at       document-end
            // ==/UserScript==
            
            (function() {
              'use strict';
            })();
        """.trimIndent()

        SphairaDialog.showInputs(
            context = this,
            title = getString(if (existing == null) R.string.userscripts_new_title else R.string.userscripts_edit_title),
            fields = listOf(
                SphairaDialog.InputField(
                    hint = "// ==UserScript==",
                    initialValue = starter,
                    multiLine = true,
                    minLines = 10,
                    maxLines = 15,
                )
            ),
            positiveLabel = getString(R.string.save),
            onSubmit = { values ->
                val src = values.firstOrNull().orEmpty()
                if (src.isBlank()) {
                    Toast.makeText(this, getString(R.string.userscripts_code_empty), Toast.LENGTH_SHORT).show()
                    return@showInputs
                }
                val parsed = UserscriptEngine.parseMetadata(src, existing?.name ?: "Userscript")
                val item = UserscriptItem(
                    id = existing?.id ?: 0L,
                    name = parsed.name,
                    description = parsed.description,
                    matchPatterns = parsed.matchPatterns.joinToString("\n"),
                    excludePatterns = parsed.excludePatterns.joinToString("\n"),
                    runAt = parsed.runAt,
                    code = parsed.code,
                    enabled = existing?.enabled ?: true,
                )
                lifecycleScope.launch {
                    app.repository.saveUserscript(item)
                    loadData()
                }
            },
        )
    }

    private class UserscriptAdapter(
        private val onEdit: (UserscriptItem) -> Unit,
        private val onToggle: (UserscriptItem, Boolean) -> Unit,
        private val onDelete: (UserscriptItem) -> Unit,
    ) : RecyclerView.Adapter<UserscriptAdapter.VH>() {

        private var items: List<UserscriptItem> = emptyList()

        fun submit(list: List<UserscriptItem>) {
            items = list
            notifyDataSetChanged()
        }

        class VH(val b: ItemListRowBinding) : RecyclerView.ViewHolder(b.root)

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH =
            VH(ItemListRowBinding.inflate(LayoutInflater.from(parent.context), parent, false))

        override fun getItemCount(): Int = items.size

        override fun onBindViewHolder(holder: VH, position: Int) {
            val item = items[position]
            holder.b.swRowToggle.setOnCheckedChangeListener(null)
            holder.b.tvRowTitle.text = item.name
            holder.b.tvRowSubtitle.text = item.matchPatterns.replace('\n', ' ')
            holder.b.swRowToggle.visibility = View.VISIBLE
            holder.b.swRowToggle.isChecked = item.enabled
            holder.b.swRowToggle.setOnCheckedChangeListener { _, checked -> onToggle(item, checked) }
            holder.b.btnRowDelete.visibility = View.VISIBLE
            holder.b.btnRowDelete.setOnClickListener { onDelete(item) }
            holder.b.root.setOnClickListener { onEdit(item) }
        }
    }
}
