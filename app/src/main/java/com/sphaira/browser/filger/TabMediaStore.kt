package com.sphaira.browser.filger

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * In-memory per-tab store of captured streams, videos, audio, and subtitles.
 * Never persisted to disk (respects Incognito & privacy).
 */
class TabMediaStore(
    private val httpClientProvider: () -> OkHttpClient,
    private val filgerServerUrlProvider: () -> String,
    private val filterSegmentsProvider: () -> Boolean,
) {
    private data class Bucket(
        var pageUrl: String = "",
        var pageTitle: String = "",
        val items: MutableList<CapturedMediaItem> = mutableListOf(),
    )

    private val buckets = ConcurrentHashMap<String, Bucket>()
    private val enrichInFlight = ConcurrentHashMap.newKeySet<String>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile
    var onTabMediaChanged: ((tabId: String, count: Int) -> Unit)? = null

    fun onPageNavigated(tabId: String, newUrl: String, title: String = "") {
        synchronized(buckets) {
            val prev = buckets[tabId]
            if (prev != null && prev.pageUrl.substringBefore('#') == newUrl.substringBefore('#')) {
                if (title.isNotBlank()) prev.pageTitle = title
                return
            }
            buckets[tabId] = Bucket(pageUrl = newUrl, pageTitle = title)
        }
        onTabMediaChanged?.invoke(tabId, 0)
    }

    fun updatePageTitle(tabId: String, title: String) {
        if (title.isBlank()) return
        synchronized(buckets) {
            val b = buckets[tabId] ?: return
            b.pageTitle = title
            for (i in b.items.indices) {
                val it = b.items[i]
                b.items[i] = it.copy(
                    suggestedName = MediaClassifier.suggestFilename(it.filename, it.ext, it.category, title)
                )
            }
        }
    }

    fun clearTab(tabId: String) {
        synchronized(buckets) {
            val b = buckets[tabId]
            if (b != null) b.items.clear()
        }
        onTabMediaChanged?.invoke(tabId, 0)
    }

    fun removeTab(tabId: String) {
        buckets.remove(tabId)
    }

    fun getItems(tabId: String): List<CapturedMediaItem> = synchronized(buckets) {
        buckets[tabId]?.items?.toList().orEmpty()
    }

    fun getCount(tabId: String): Int = synchronized(buckets) {
        buckets[tabId]?.items?.size ?: 0
    }

    fun captureIfMedia(
        tabId: String,
        url: String,
        contentType: String = "",
        contentLength: Long = 0L,
        contentRange: String = "",
        contentDisposition: String = "",
        headers: Map<String, String> = emptyMap(),
        source: String = "network",
        explicitCategory: String = "",
        explicitLang: String = "",
    ) {
        val classified = MediaClassifier.classify(
            rawUrl = url,
            contentType = contentType,
            contentLength = contentLength,
            contentRange = contentRange,
            contentDisposition = contentDisposition,
            filterSegments = filterSegmentsProvider(),
            filgerServerUrl = filgerServerUrlProvider(),
        ) ?: if (explicitCategory.isNotEmpty() && !MediaClassifier.isFilgerOwnUrl(url, filgerServerUrlProvider())) {
            val ext = if (explicitCategory == "subtitle") "vtt" else "mp4"
            MediaClassifier.ClassifiedMedia(
                category = explicitCategory,
                format = ext.uppercase(),
                ext = ext,
                mime = contentType,
                size = contentLength,
                filename = "",
                lang = explicitLang.ifEmpty { MediaClassifier.detectSubtitleLang(url, "") },
                quality = MediaClassifier.detectQualityHint(url),
                engine = "auto",
            )
        } else return

        val key = MediaClassifier.dedupeKey(url)
        var saved: CapturedMediaItem? = null
        var newCount = 0

        synchronized(buckets) {
            val bucket = buckets.getOrPut(tabId) { Bucket() }
            val existingIdx = bucket.items.indexOfFirst { it.key == key }
            val lang = if (explicitLang.isNotBlank() && (classified.lang.isBlank() || classified.lang == "und")) {
                explicitLang
            } else classified.lang

            val item = CapturedMediaItem(
                id = UUID.randomUUID().toString().take(10),
                key = key,
                url = url,
                category = classified.category,
                format = classified.format,
                ext = classified.ext,
                mime = classified.mime,
                size = classified.size,
                filename = classified.filename,
                suggestedName = MediaClassifier.suggestFilename(
                    classified.filename, classified.ext, classified.category, bucket.pageTitle
                ),
                lang = lang,
                quality = classified.quality,
                engine = classified.engine,
                headers = headers,
                source = source,
            )

            if (existingIdx >= 0) {
                val prev = bucket.items[existingIdx]
                saved = prev.copy(
                    size = maxOf(prev.size, item.size),
                    quality = item.quality.ifEmpty { prev.quality },
                    headers = prev.headers + item.headers,
                )
                bucket.items[existingIdx] = saved!!
            } else {
                bucket.items.add(0, item)
                if (bucket.items.size > MAX_ITEMS_PER_TAB) {
                    bucket.items.removeAt(bucket.items.lastIndex)
                }
                saved = item
            }
            newCount = bucket.items.size
        }

        onTabMediaChanged?.invoke(tabId, newCount)

        val target = saved
        if (target != null && target.category == "stream" && !target.manifestParsed) {
            enrichStreamAsync(tabId, target)
        }
    }

    private fun enrichStreamAsync(tabId: String, item: CapturedMediaItem) {
        if (!enrichInFlight.add(item.key)) return
        scope.launch {
            try {
                val reqBuilder = Request.Builder().url(item.url)
                item.headers["Referer"]?.let { reqBuilder.header("Referer", it) }
                item.headers["Origin"]?.let { reqBuilder.header("Origin", it) }
                item.headers["User-Agent"]?.let { reqBuilder.header("User-Agent", it) }
                item.headers["Cookie"]?.let { reqBuilder.header("Cookie", it) }

                val text = httpClientProvider().newCall(reqBuilder.build()).execute().use { resp ->
                    if (!resp.isSuccessful) return@launch
                    resp.body?.string()?.take(512 * 1024).orEmpty()
                }
                if (text.isBlank()) return@launch

                val parsed = if (item.format == "HLS" || text.contains("#EXTM3U")) {
                    ManifestMetadataParser.parseHls(text, item.url)
                } else {
                    ManifestMetadataParser.parseDash(text)
                }

                var durationSec = parsed.durationSec
                if (item.format == "HLS" && durationSec <= 0 && parsed.variants.isNotEmpty() && parsed.variants[0].url.isNotBlank()) {
                    runCatching {
                        val subReq = Request.Builder().url(parsed.variants[0].url).apply {
                            item.headers["Referer"]?.let { header("Referer", it) }
                            item.headers["User-Agent"]?.let { header("User-Agent", it) }
                        }.build()
                        httpClientProvider().newCall(subReq).execute().use { subResp ->
                            if (subResp.isSuccessful) {
                                val subTxt = subResp.body?.string()?.take(512 * 1024).orEmpty()
                                durationSec = ManifestMetadataParser.parseHls(subTxt, parsed.variants[0].url).durationSec
                            }
                        }
                    }
                }

                val enrichedVariants = parsed.variants.map { v ->
                    val sz = if (v.sizeBytes > 0) v.sizeBytes
                    else if (durationSec > 0 && v.bitrateBps > 0) (durationSec.toLong() * v.bitrateBps) / 8L else 0L
                    v.copy(sizeBytes = sz)
                }
                val top = enrichedVariants.firstOrNull()

                synchronized(buckets) {
                    val b = buckets[tabId] ?: return@launch
                    val idx = b.items.indexOfFirst { it.key == item.key }
                    if (idx >= 0) {
                        val cur = b.items[idx]
                        val qBadge = if (top != null && top.height > 0) {
                            "${if (top.height >= 2160) "4K" else "${top.height}p"}${if (top.fps >= 50) " · ${top.fps.toInt()}fps" else ""}"
                        } else cur.quality
                        b.items[idx] = cur.copy(
                            manifestParsed = true,
                            variants = enrichedVariants,
                            durationSec = if (durationSec > 0) durationSec else cur.durationSec,
                            width = top?.width ?: cur.width,
                            height = top?.height ?: cur.height,
                            fps = top?.fps ?: cur.fps,
                            bitrateBps = top?.bitrateBps ?: cur.bitrateBps,
                            videoCodec = top?.codec?.ifEmpty { cur.videoCodec } ?: cur.videoCodec,
                            audioCodec = top?.audioCodec?.ifEmpty { cur.audioCodec } ?: cur.audioCodec,
                            estSizeBytes = top?.sizeBytes ?: cur.estSizeBytes,
                            quality = qBadge,
                        )
                    }
                }
                onTabMediaChanged?.invoke(tabId, getCount(tabId))
            } catch (_: Exception) {
                // Ignore manifest CORS/header failures; server Probe handles protected manifests
            } finally {
                enrichInFlight.remove(item.key)
            }
        }
    }

    companion object {
        private const val MAX_ITEMS_PER_TAB = 80
    }
}
