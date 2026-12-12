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
import com.sphaira.browser.data.BookmarkItem
import com.sphaira.browser.databinding.ActivityListScreenBinding
import com.sphaira.browser.databinding.ItemListRowBinding
import kotlinx.coroutines.launch

class BookmarksActivity : AppCompatActivity() {

    private lateinit var binding: ActivityListScreenBinding
    private lateinit var app: SphairaApp
    private lateinit var adapter: BookmarkAdapter

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        app = application as SphairaApp
        binding = ActivityListScreenBinding.inflate(layoutInflater)
        setContentView(binding.root)
        WindowInsetsHelper.applyStandardSystemInsets(this, binding.root)

        binding.tvListTitle.text = getString(R.string.bookmarks)
        binding.btnListBack.setOnClickListener { finish() }

        adapter = BookmarkAdapter(
            onOpen = { item ->
                setResult(RESULT_OK, Intent().putExtra(MainActivity.EXTRA_OPEN_URL, item.url))
                finish()
            },
            onDelete = { item ->
                lifecycleScope.launch {
                    app.repository.deleteBookmark(item.id)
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
            val items = app.repository.getBookmarks()
            adapter.submit(items)
            binding.tvListEmpty.visibility = if (items.isEmpty()) View.VISIBLE else View.GONE
            binding.tvListEmpty.text = getString(R.string.bookmarks_empty)
        }
    }

    private class BookmarkAdapter(
        private val onOpen: (BookmarkItem) -> Unit,
        private val onDelete: (BookmarkItem) -> Unit,
    ) : RecyclerView.Adapter<BookmarkAdapter.VH>() {
        private var items: List<BookmarkItem> = emptyList()

        fun submit(list: List<BookmarkItem>) {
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
