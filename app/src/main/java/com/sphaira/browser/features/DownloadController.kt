package com.sphaira.browser.features

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.webkit.URLUtil
import androidx.core.app.NotificationCompat
import androidx.core.content.FileProvider
import com.sphaira.browser.R
import com.sphaira.browser.data.BrowserRepository
import com.sphaira.browser.data.LocalDownloadItem
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream
import java.util.concurrent.ConcurrentHashMap

/**
 * DoH/Proxy-aware local download manager writing directly to MediaStore.Downloads (API 29+)
 * or public Downloads (API 26-28) without leaking DNS to Android's system DownloadManager.
 */
class DownloadController(
    private val context: Context,
    private val repository: BrowserRepository,
    private val clientProvider: () -> OkHttpClient,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val activeJobs = ConcurrentHashMap<Long, Job>()

    @Volatile
    var onDownloadsUpdated: (() -> Unit)? = null

    init {
        ensureNotificationChannel()
    }

    fun startDownload(
        url: String,
        userAgent: String? = null,
        contentDisposition: String? = null,
        mimeType: String? = null,
        cookies: String? = null,
        referer: String? = null,
    ) {
        val safeMime = mimeType?.substringBefore(';')?.trim().orEmpty().ifBlank { "application/octet-stream" }
        val guessed = runCatching { URLUtil.guessFileName(url, contentDisposition, safeMime) }
            .getOrDefault("download_${System.currentTimeMillis()}.bin")

        scope.launch {
            val id = repository.insertDownload(
                LocalDownloadItem(
                    url = url,
                    filename = guessed,
                    mimeType = safeMime,
                    status = LocalDownloadItem.STATUS_RUNNING,
                )
            )
            onDownloadsUpdated?.invoke()

            val job = launch {
                runDownload(id, url, guessed, safeMime, userAgent, cookies, referer)
            }
            activeJobs[id] = job
            job.invokeOnCompletion { activeJobs.remove(id) }
        }
    }

    fun cancelDownload(id: Long) {
        activeJobs.remove(id)?.cancel()
        scope.launch {
            repository.updateDownloadProgress(id, 0L, 0L, LocalDownloadItem.STATUS_CANCELED)
            cancelNotification(id)
            onDownloadsUpdated?.invoke()
        }
    }

    private suspend fun runDownload(
        id: Long,
        url: String,
        filename: String,
        mimeType: String,
        userAgent: String?,
        cookies: String?,
        referer: String?,
    ) {
        try {
            val req = Request.Builder().url(url).apply {
                if (!userAgent.isNullOrBlank()) header("User-Agent", userAgent)
                if (!cookies.isNullOrBlank()) header("Cookie", cookies)
                if (!referer.isNullOrBlank()) header("Referer", referer)
            }.build()

            clientProvider().newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) error("HTTP ${resp.code}")
                val body = resp.body ?: error("Empty body")
                val total = body.contentLength().coerceAtLeast(0L)
                val (uri, outStream) = openTargetOutput(filename, mimeType)

                var downloaded = 0L
                var lastEmit = 0L
                outStream.use { out ->
                    body.byteStream().use { inp ->
                        val buf = ByteArray(16 * 1024)
                        while (true) {
                            val n = inp.read(buf)
                            if (n <= 0) break
                            out.write(buf, 0, n)
                            downloaded += n
                            val now = System.currentTimeMillis()
                            if (now - lastEmit >= 350L) {
                                lastEmit = now
                                repository.updateDownloadProgress(id, downloaded, total, LocalDownloadItem.STATUS_RUNNING, uri.toString())
                                notifyProgress(id, filename, downloaded, total, done = false)
                                onDownloadsUpdated?.invoke()
                            }
                        }
                        out.flush()
                    }
                }
                repository.updateDownloadProgress(id, downloaded, maxOf(total, downloaded), LocalDownloadItem.STATUS_DONE, uri.toString())
                notifyProgress(id, filename, downloaded, maxOf(total, downloaded), done = true)
                onDownloadsUpdated?.invoke()
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            repository.updateDownloadProgress(id, 0L, 0L, LocalDownloadItem.STATUS_CANCELED)
            cancelNotification(id)
            onDownloadsUpdated?.invoke()
        } catch (_: Exception) {
            repository.updateDownloadProgress(id, 0L, 0L, LocalDownloadItem.STATUS_FAILED)
            cancelNotification(id)
            onDownloadsUpdated?.invoke()
        }
    }

    private fun openTargetOutput(filename: String, mimeType: String): Pair<Uri, OutputStream> {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val cv = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, filename)
                put(MediaStore.Downloads.MIME_TYPE, mimeType)
                put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/Sphaira")
            }
            val resolver = context.contentResolver
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv)
                ?: error("Cannot create MediaStore entry")
            val stream = resolver.openOutputStream(uri) ?: error("Cannot open MediaStore stream")
            return uri to stream
        } else {
            val dir = File(context.filesDir, "downloads").apply { mkdirs() }
            val file = File(dir, filename)
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            return uri to FileOutputStream(file)
        }
    }

    private fun ensureNotificationChannel() {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        val ch = NotificationChannel(CHANNEL_ID, "Unduhan Sphaira", NotificationManager.IMPORTANCE_LOW)
        nm.createNotificationChannel(ch)
    }

    private fun notifyProgress(id: Long, title: String, doneBytes: Long, totalBytes: Long, done: Boolean) {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        val builder = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_filger_grab)
            .setContentTitle(title)
            .setOnlyAlertOnce(true)
            .setOngoing(!done)
        if (done) {
            builder.setContentText("Unduhan selesai")
            builder.setProgress(0, 0, false)
        } else if (totalBytes > 0) {
            val pct = ((doneBytes * 100L) / totalBytes).toInt().coerceIn(0, 100)
            builder.setContentText("$pct%")
            builder.setProgress(100, pct, false)
        } else {
            builder.setContentText("Mengunduh...")
            builder.setProgress(0, 0, true)
        }
        runCatching { nm.notify(1000 + id.toInt(), builder.build()) }
    }

    private fun cancelNotification(id: Long) {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        nm.cancel(1000 + id.toInt())
    }

    companion object {
        private const val CHANNEL_ID = "sphaira_downloads"
    }
}
