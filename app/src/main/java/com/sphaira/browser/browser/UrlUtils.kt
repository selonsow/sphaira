package com.sphaira.browser.browser

import com.sphaira.browser.data.SearchEngine
import java.net.URI
import java.net.URLEncoder

object UrlUtils {
    private val IPV4_RE = Regex("^(\\d{1,3}\\.){3}\\d{1,3}(:\\d+)?(/.*)?$")
    private val DOMAIN_LIKE_RE = Regex("^[a-zA-Z0-9]([a-zA-Z0-9-]{0,61}[a-zA-Z0-9])?(\\.[a-zA-Z0-9-]+)+(:\\d+)?(/.*)?$")

    fun resolveOmniboxInput(
        rawInput: String,
        searchEngine: SearchEngine,
        customSearchUrl: String = "",
        preferHttps: Boolean = true,
    ): String {
        val input = rawInput.trim()
        if (input.isEmpty()) return ""

        val lower = input.lowercase()
        if (lower.startsWith("http://") || lower.startsWith("https://") ||
            lower.startsWith("about:") || lower.startsWith("file:")
        ) {
            return if (preferHttps && lower.startsWith("http://") && !isLocalHostUrl(input)) {
                "https://" + input.substring(7)
            } else input
        }

        // Localhost or raw IPv4
        if (lower.startsWith("localhost") && (lower == "localhost" || lower.startsWith("localhost:") || lower.startsWith("localhost/"))) {
            return "http://$input"
        }
        if (IPV4_RE.matches(input)) {
            return "http://$input"
        }

        // Domain-like input without whitespace
        if (!input.contains(' ') && DOMAIN_LIKE_RE.matches(input)) {
            val scheme = if (preferHttps) "https://" else "http://"
            return scheme + input
        }

        // Otherwise build search query URL
        val encoded = URLEncoder.encode(input, "UTF-8")
        val template = if (customSearchUrl.contains("%s")) customSearchUrl else searchEngine.queryUrlTemplate
        return template.replace("%s", encoded)
    }

    fun upgradeToHttpsIfAllowed(url: String, httpsOnly: Boolean): String {
        if (!httpsOnly) return url
        if (!url.startsWith("http://", ignoreCase = true)) return url
        if (isLocalHostUrl(url)) return url
        return "https://" + url.substring(7)
    }

    fun isLocalHostUrl(url: String): Boolean {
        val host = extractHost(url)
        return host == "localhost" ||
            host == "127.0.0.1" ||
            host == "::1" ||
            host.startsWith("192.168.") ||
            host.startsWith("10.") ||
            host.endsWith(".local") ||
            host.endsWith(".arpa")
    }

    fun extractHost(url: String?): String {
        if (url.isNullOrBlank()) return ""
        return try {
            URI(url).host?.lowercase()?.trimEnd('.') ?: ""
        } catch (_: Exception) {
            url.substringAfter("://", "").substringBefore('/').substringBefore(':').lowercase()
        }
    }

    fun displayHost(url: String?): String {
        val h = extractHost(url)
        return h.removePrefix("www.")
    }

    fun formatBytes(bytes: Long): String {
        if (bytes <= 0L) return "0 B"
        val units = arrayOf("B", "KB", "MB", "GB", "TB")
        var v = bytes.toDouble()
        var idx = 0
        while (v >= 1024.0 && idx < units.lastIndex) {
            v /= 1024.0
            idx++
        }
        return if (idx <= 1) "${v.toInt()} ${units[idx]}" else String.format("%.1f %s", v, units[idx])
    }

    fun formatSpeed(bps: Long): String {
        if (bps <= 0L) return ""
        return "${formatBytes(bps)}/s"
    }

    fun formatDuration(sec: Int): String {
        if (sec <= 0) return ""
        val h = sec / 3600
        val m = (sec % 3600) / 60
        val s = sec % 60
        return if (h > 0) String.format("%d:%02d:%02d", h, m, s) else String.format("%02d:%02d", m, s)
    }
}
