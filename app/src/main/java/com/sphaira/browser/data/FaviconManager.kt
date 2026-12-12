package com.sphaira.browser.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import com.sphaira.browser.R
import com.sphaira.browser.browser.UrlUtils
import java.io.File
import java.io.FileOutputStream
import java.net.URI
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * Privacy-respecting local favicon & apple-touch-icon manager.
 * - Uses crisp built-in brand vector drawables for default/popular sites (instant offline).
 * - Caches real favicons captured from WebView or fetched directly from the origin site
 *   (zero third-party favicon proxy leakage).
 */
class FaviconManager(
    context: Context,
    private val httpClientProvider: () -> OkHttpClient,
) {
    private val cacheDir = File(context.applicationContext.cacheDir, "favicons").apply { mkdirs() }
    private val memCache = object : LruCache<String, Bitmap>(48) {}
    private val failedHosts = ConcurrentHashMap<String, Long>()

    fun builtInDrawableForUrl(url: String): Int? = resolveBuiltInIconRes(url)

    fun getMemoryCached(url: String): Bitmap? {
        val host = normalizeHost(url) ?: return null
        return memCache.get(host)?.takeIf { !it.isRecycled }
    }

    fun saveCapturedIcon(url: String, icon: Bitmap?, incognito: Boolean) {
        if (icon == null || icon.isRecycled) return
        val host = normalizeHost(url) ?: return
        val scaled = scaleIcon(icon)
        memCache.put(host, scaled)
        if (!incognito) {
            runCatching { writeDiskCache(host, scaled) }
        }
    }

    suspend fun loadOrFetch(url: String): Bitmap? = withContext(Dispatchers.IO) {
        val host = normalizeHost(url) ?: return@withContext null

        memCache.get(host)?.takeIf { !it.isRecycled }?.let { return@withContext it }

        readDiskCache(host)?.let { bmp ->
            memCache.put(host, bmp)
            return@withContext bmp
        }

        val lastFail = failedHosts[host]
        if (lastFail != null && System.currentTimeMillis() - lastFail < FAIL_COOLDOWN_MS) {
            return@withContext null
        }

        val fetched = fetchFromOrigin(url, host)
        if (fetched != null) {
            val scaled = scaleIcon(fetched)
            if (scaled !== fetched) fetched.recycle()
            memCache.put(host, scaled)
            runCatching { writeDiskCache(host, scaled) }
            failedHosts.remove(host)
            scaled
        } else {
            failedHosts[host] = System.currentTimeMillis()
            null
        }
    }

    private fun fetchFromOrigin(rawUrl: String, host: String): Bitmap? {
        val client = httpClientProvider().newBuilder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(6, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()

        val origin = buildOrigin(rawUrl, host)
        val candidates = LinkedHashSet<String>()

        // 1. Sniff first ~24KB of HTML for apple-touch-icon / icon link tags
        runCatching {
            val req = Request.Builder()
                .url(origin)
                .header("User-Agent", SAFARI_UA)
                .header("Accept", "text/html,*/*;q=0.5")
                .build()
            client.newCall(req).execute().use { resp ->
                if (resp.isSuccessful) {
                    val body = resp.body?.source()?.let { src ->
                        src.request(24_576)
                        src.buffer.clone().readUtf8(minOf(src.buffer.size, 24_576L))
                    }.orEmpty()
                    extractIconLinks(body, resp.request.url.toString()).forEach { candidates.add(it) }
                }
            }
        }

        // 2. Standard Safari / Web root fallbacks
        candidates.add("$origin/apple-touch-icon.png")
        candidates.add("$origin/apple-touch-icon-precomposed.png")
        candidates.add("$origin/favicon.ico")

        for (iconUrl in candidates.take(6)) {
            val bmp = downloadBitmap(client, iconUrl)
            if (bmp != null) return bmp
        }
        return null
    }

    private fun downloadBitmap(client: OkHttpClient, iconUrl: String): Bitmap? = runCatching {
        val req = Request.Builder()
            .url(iconUrl)
            .header("User-Agent", SAFARI_UA)
            .header("Accept", "image/png,image/webp,image/jpeg,image/x-icon,image/*;q=0.8")
            .build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return@use null
            val bytes = resp.body?.bytes() ?: return@use null
            if (bytes.size < 32 || bytes.size > 512 * 1024) return@use null
            val opts = BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.ARGB_8888 }
            val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts) ?: return@use null
            if (bmp.width < 12 || bmp.height < 12) {
                bmp.recycle()
                null
            } else {
                bmp
            }
        }
    }.getOrNull()

    private fun readDiskCache(host: String): Bitmap? = runCatching {
        val f = cacheFile(host)
        if (!f.exists() || f.length() == 0L) return null
        BitmapFactory.decodeFile(f.absolutePath)?.takeIf { it.width >= 12 && it.height >= 12 }
    }.getOrNull()

    private fun writeDiskCache(host: String, bitmap: Bitmap) {
        val f = cacheFile(host)
        FileOutputStream(f).use { out ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 92, out)
        }
    }

    private fun cacheFile(host: String): File {
        val digest = MessageDigest.getInstance("SHA-256").digest(host.toByteArray())
        val hex = digest.take(10).joinToString("") { "%02x".format(it) }
        return File(cacheDir, "$hex.png")
    }

    private fun scaleIcon(src: Bitmap): Bitmap {
        val maxSide = 128
        if (src.width <= maxSide && src.height <= maxSide) {
            return src.copy(Bitmap.Config.ARGB_8888, false) ?: src
        }
        val ratio = maxSide.toFloat() / maxOf(src.width, src.height).toFloat()
        val w = (src.width * ratio).toInt().coerceAtLeast(16)
        val h = (src.height * ratio).toInt().coerceAtLeast(16)
        return Bitmap.createScaledBitmap(src, w, h, true)
    }

    private fun normalizeHost(url: String): String? {
        val host = UrlUtils.extractHost(url).lowercase().removePrefix("www.")
        return host.ifBlank { null }
    }

    private fun buildOrigin(rawUrl: String, host: String): String = runCatching {
        val u = URI(rawUrl)
        val scheme = if (u.scheme == "http") "http" else "https"
        val port = if (u.port > 0) ":${u.port}" else ""
        "$scheme://${u.host ?: host}$port"
    }.getOrDefault("https://$host")

    companion object {
        private const val FAIL_COOLDOWN_MS = 10 * 60 * 1000L
        private const val SAFARI_UA =
            "Mozilla/5.0 (iPhone; CPU iPhone OS 18_0 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/18.0 Mobile/15E148 Safari/604.1"

        private val LINK_TAG_REGEX = Regex("<link\\b[^>]*>", RegexOption.IGNORE_CASE)
        private val REL_ATTR_REGEX = Regex("rel\\s*=\\s*[\"']([^\"']+)[\"']", RegexOption.IGNORE_CASE)
        private val HREF_ATTR_REGEX = Regex("href\\s*=\\s*[\"']([^\"']+)[\"']", RegexOption.IGNORE_CASE)

        fun resolveBuiltInIconRes(url: String): Int? {
            val lower = url.lowercase()
            val host = UrlUtils.extractHost(lower).removePrefix("www.")
            return when {
                host == "duckduckgo.com" || host.endsWith(".duckduckgo.com") -> R.drawable.ic_site_duckduckgo
                host == "wikipedia.org" || host.endsWith(".wikipedia.org") -> R.drawable.ic_site_wikipedia
                host == "d3ward.github.io" || lower.contains("adblock") -> R.drawable.ic_site_adblock
                host == "github.com" || host.endsWith(".github.com") -> R.drawable.ic_site_github
                host == "youtube.com" || host.endsWith(".youtube.com") || host == "youtu.be" -> R.drawable.ic_site_youtube
                host == "brave.com" || host.endsWith(".brave.com") -> R.drawable.ic_site_brave
                host == "1.1.1.1" || host == "one.one.one.one" || host.contains("dnsleak") -> R.drawable.ic_site_dns
                else -> null
            }
        }

        internal fun extractIconLinks(html: String, baseUrl: String): List<String> {
            val touchIcons = mutableListOf<String>()
            val standardIcons = mutableListOf<String>()
            for (match in LINK_TAG_REGEX.findAll(html)) {
                val tag = match.value
                val rel = REL_ATTR_REGEX.find(tag)?.groupValues?.getOrNull(1)?.lowercase() ?: continue
                if (!rel.contains("icon")) continue
                val href = HREF_ATTR_REGEX.find(tag)?.groupValues?.getOrNull(1)?.trim() ?: continue
                if (href.isBlank() || href.startsWith("data:") || href.endsWith(".svg", true)) continue
                val resolved = runCatching { URI(baseUrl).resolve(href).toString() }.getOrNull() ?: continue
                if (!resolved.startsWith("http://") && !resolved.startsWith("https://")) continue
                if (rel.contains("apple-touch-icon")) {
                    touchIcons.add(resolved)
                } else {
                    standardIcons.add(resolved)
                }
            }
            return touchIcons + standardIcons
        }
    }
}
