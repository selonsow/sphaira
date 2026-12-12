package com.sphaira.browser.ui

import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.sphaira.browser.R
import com.sphaira.browser.SphairaApp
import com.sphaira.browser.data.HistoryItem
import com.sphaira.browser.databinding.ActivityListScreenBinding
import com.sphaira.browser.databinding.ItemListRowBinding
import kotlinx.coroutines.launch

class HistoryActivity : AppCompatActivity() {

    private lateinit var binding: ActivityListScreenBinding
    private lateinit var app: SphairaApp
    private lateinit var adapter: HistoryAdapter

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        app = application as SphairaApp
        binding = ActivityListScreenBinding.inflate(layoutInflater)
        setContentView(binding.root)
        WindowInsetsHelper.applyStandardSystemInsets(this, binding.root)

        binding.tvListTitle.text = getString(R.string.history)
        binding.btnListBack.setOnClickListener { finish() }
        binding.btnListAction.visibility = View.VISIBLE
        binding.btnListAction.text = getString(R.string.delete)
        binding.btnListAction.setOnClickListener {
            SphairaDialog.showConfirm(
                context = this,
                title = getString(R.string.history_clear_confirm),
                positiveLabel = getString(R.string.delete),
                destructive = true,
                onConfirm = {
                    lifecycleScope.launch {
                        app.repository.clearHistory()
                        loadData()
                    }
                },
            )
        }

        adapter = HistoryAdapter(
            onOpen = { item ->
                setResult(RESULT_OK, Intent().putExtra(MainActivity.EXTRA_OPEN_URL, item.url))
                finish()
            },
            onDelete = { item ->
                lifecycleScope.launch {
                    app.repository.deleteHistoryItem(item.id)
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
            val items = app.repository.getHistory()
            adapter.submit(items)
            binding.tvListEmpty.visibility = if (items.isEmpty()) View.VISIBLE else View.GONE
            binding.tvListEmpty.text = getString(R.string.history_empty)
        }
    }

    private class HistoryAdapter(
        private val onOpen: (HistoryItem) -> Unit,
        private val onDelete: (HistoryItem) -> Unit,
    ) : RecyclerView.Adapter<HistoryAdapter.VH>() {
        private var items: List<HistoryItem> = emptyList()

        fun submit(list: List<HistoryItem>) {
            items = list
            notifyDataSetChanged()
        }

        class VH(val b: ItemListRowBinding) : RecyclerView.ViewHolder(b.root)

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH =
            VH(ItemListRowBinding.inflate(LayoutInflater.from(parent.context), parent, false))

        override fun getItemCount(): Int = items.size

        override fun onBindViewHolder(holder: VH, position: Int) {
            val item = items[position]
            holder.b.tvRowTitle.text = item.title
            holder.b.tvRowSubtitle.text = item.url
            holder.b.btnRowDelete.visibility = View.VISIBLE
            holder.b.root.setOnClickListener { onOpen(item) }
            holder.b.btnRowDelete.setOnClickListener { onDelete(item) }
        }
    }
}
