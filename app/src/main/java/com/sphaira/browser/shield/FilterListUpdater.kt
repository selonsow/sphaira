package com.sphaira.browser.shield

import android.content.Context
import com.sphaira.browser.data.BrowserRepository
import com.sphaira.browser.data.FilterSubscription
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File

class FilterListUpdater(
    private val context: Context,
    private val repository: BrowserRepository,
    private val shieldEngine: ShieldEngine,
    private val clientProvider: () -> OkHttpClient,
) {
    suspend fun updateSubscription(sub: FilterSubscription): Result<Int> = withContext(Dispatchers.IO) {
        if (sub.builtIn) {
            return@withContext Result.success(sub.ruleCount)
        }
        runCatching {
            val filtersDir = File(context.filesDir, "filters").apply { mkdirs() }
            val filename = sub.localFile.ifBlank { "filter_${sub.id}.txt" }
            val targetFile = File(filtersDir, filename)
            val tmpFile = File(filtersDir, "$filename.tmp")

            val req = Request.Builder()
                .url(sub.url)
                .header("User-Agent", "SphairaBrowser/2.0")
                .build()

            var parsedCount = 0
            clientProvider().newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) error("HTTP ${resp.code}")
                val body = resp.body ?: error("Empty response")
                tmpFile.bufferedWriter().use { out ->
                    body.charStream().buffered().useLines { lines ->
                        for (line in lines) {
                            val t = line.trim()
                            if (t.isEmpty() || t.startsWith("!") || t.startsWith("[")) continue
                            if (FilterRuleParser.parseLine(t) != null) {
                                out.write(t)
                                out.newLine()
                                parsedCount++
                            }
                        }
                    }
                }
            }
            if (!tmpFile.renameTo(targetFile)) {
                tmpFile.copyTo(targetFile, overwrite = true)
                tmpFile.delete()
            }
            repository.updateFilterMeta(sub.id, parsedCount, System.currentTimeMillis(), filename)
            parsedCount
        }
    }

    suspend fun updateAllEnabled(): Pair<Int, Int> = withContext(Dispatchers.IO) {
        val subs = repository.getFilterSubscriptions().filter { it.enabled && !it.builtIn }
        val results = coroutineScope {
            subs.map { sub -> async { updateSubscription(sub) } }.awaitAll()
        }
        val ok = results.count { it.isSuccess }
        val fail = results.size - ok
        val latest = repository.getFilterSubscriptions()
        shieldEngine.loadAllEnabled(context, latest)
        ok to fail
    }

    /**
     * Automatically fetches enabled filter subscriptions that have never been downloaded
     * or are older than maxAgeMs (default 24h), then hot-swaps ShieldEngine atomically.
     */
    suspend fun autoUpdateIfStale(maxAgeMs: Long = 24L * 60L * 60L * 1000L): Int = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val filtersDir = File(context.filesDir, "filters")
        val stale = repository.getFilterSubscriptions().filter { sub ->
            if (!sub.enabled || sub.builtIn) return@filter false
            val file = File(filtersDir, sub.localFile)
            !file.isFile || file.length() == 0L || (now - sub.lastUpdated) >= maxAgeMs
        }
        if (stale.isEmpty()) return@withContext 0

        val results = coroutineScope {
            stale.map { sub -> async { updateSubscription(sub) } }.awaitAll()
        }
        val okCount = results.count { it.isSuccess }
        if (okCount > 0) {
            val latest = repository.getFilterSubscriptions()
            shieldEngine.loadAllEnabled(context, latest)
        }
        okCount
    }
}
