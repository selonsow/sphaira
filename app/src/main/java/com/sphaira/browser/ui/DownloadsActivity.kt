package com.sphaira.browser.ui

import android.content.Intent
import android.net.Uri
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
import com.sphaira.browser.browser.UrlUtils
import com.sphaira.browser.data.LocalDownloadItem
import com.sphaira.browser.databinding.ActivityListScreenBinding
import com.sphaira.browser.databinding.ItemListRowBinding
import kotlinx.coroutines.launch

class DownloadsActivity : AppCompatActivity() {

    private lateinit var binding: ActivityListScreenBinding
    private lateinit var app: SphairaApp
    private lateinit var adapter: DownloadsAdapter

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        app = application as SphairaApp
        binding = ActivityListScreenBinding.inflate(layoutInflater)
        setContentView(binding.root)
        WindowInsetsHelper.applyStandardSystemInsets(this, binding.root)

        binding.tvListTitle.text = getString(R.string.downloads)
        binding.btnListBack.setOnClickListener { finish() }

        adapter = DownloadsAdapter(
            onOpen = { item -> openDownloadedFile(item) },
            onDelete = { item ->
                if (item.status == LocalDownloadItem.STATUS_RUNNING) {
                    app.downloadController.cancelDownload(item.id)
                } else {
                    lifecycleScope.launch {
                        app.repository.deleteDownload(item.id)
                        loadData()
                    }
                }
            },
        )
        binding.rvListItems.layoutManager = LinearLayoutManager(this)
        binding.rvListItems.adapter = adapter

        app.downloadController.onDownloadsUpdated = {
            runOnUiThread { loadData() }
        }
        loadData()
    }

    override fun onDestroy() {
        super.onDestroy()
        app.downloadController.onDownloadsUpdated = null
    }

    private fun loadData() {
        lifecycleScope.launch {
            val items = app.repository.getDownloads()
            adapter.submit(items)
            binding.tvListEmpty.visibility = if (items.isEmpty()) View.VISIBLE else View.GONE
            binding.tvListEmpty.text = getString(R.string.downloads_empty)
        }
    }

    private fun openDownloadedFile(item: LocalDownloadItem) {
        if (item.status != LocalDownloadItem.STATUS_DONE || item.fileUri.isBlank()) return
        runCatching {
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(Uri.parse(item.fileUri), item.mimeType)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            startActivity(intent)
        }.onFailure {
            Toast.makeText(this, getString(R.string.no_app_for_file), Toast.LENGTH_SHORT).show()
        }
    }

    private class DownloadsAdapter(
        private val onOpen: (LocalDownloadItem) -> Unit,
        private val onDelete: (LocalDownloadItem) -> Unit,
    ) : RecyclerView.Adapter<DownloadsAdapter.VH>() {
        private var items: List<LocalDownloadItem> = emptyList()

        fun submit(list: List<LocalDownloadItem>) {
            items = list
            notifyDataSetChanged()
        }

        class VH(val b: ItemListRowBinding) : RecyclerView.ViewHolder(b.root)

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH =
            VH(ItemListRowBinding.inflate(LayoutInflater.from(parent.context), parent, false))

        override fun getItemCount(): Int = items.size

        override fun onBindViewHolder(holder: VH, position: Int) {
            val item = items[position]
            holder.b.tvRowTitle.text = item.filename
            val sizeText = if (item.totalBytes > 0) {
                "${UrlUtils.formatBytes(item.downloadedBytes)} / ${UrlUtils.formatBytes(item.totalBytes)}"
            } else if (item.downloadedBytes > 0) {
                UrlUtils.formatBytes(item.downloadedBytes)
            } else {
                ""
            }
            holder.b.tvRowSubtitle.text = listOf(item.status.uppercase(), sizeText).filter { it.isNotBlank() }.joinToString(" · ")

            if (item.status == LocalDownloadItem.STATUS_RUNNING) {
                holder.b.pbRowProgress.visibility = View.VISIBLE
                holder.b.pbRowProgress.isIndeterminate = item.totalBytes <= 0
                holder.b.pbRowProgress.progress = item.progressPercent
            } else {
                holder.b.pbRowProgress.visibility = View.GONE
            }

            holder.b.btnRowDelete.visibility = View.VISIBLE
            holder.b.root.setOnClickListener { onOpen(item) }
            holder.b.btnRowDelete.setOnClickListener { onDelete(item) }
        }
    }
}
