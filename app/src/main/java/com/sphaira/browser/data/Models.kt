package com.sphaira.browser.data

data class BookmarkItem(
    val id: Long = 0,
    val title: String,
    val url: String,
    val folder: String = "",
    val createdAt: Long = System.currentTimeMillis(),
)

data class SpeedDialItem(
    val id: Long = 0,
    val title: String,
    val url: String,
    val colorHex: String = "#047857",
    val sortOrder: Int = 0,
)

data class HistoryItem(
    val id: Long = 0,
    val title: String,
    val url: String,
    val visitedAt: Long = System.currentTimeMillis(),
)

data class SiteShieldConfig(
    val host: String,
    val shieldsEnabled: Boolean = true,
    val blockAds: Boolean = true,
    val blockPopups: Boolean = true,
    val blockScripts: Boolean = false,
    val httpsOnly: Boolean = true,
    val desktopMode: Boolean = false,
    val forceDark: Boolean? = null,
)

data class CustomCosmeticRule(
    val id: Long = 0,
    val host: String,
    val selector: String,
    val enabled: Boolean = true,
    val createdAt: Long = System.currentTimeMillis(),
)

data class FilterSubscription(
    val id: Long = 0,
    val name: String,
    val url: String,
    val enabled: Boolean = true,
    val ruleCount: Int = 0,
    val lastUpdated: Long = 0,
    val localFile: String = "",
    val builtIn: Boolean = false,
)

data class UserscriptItem(
    val id: Long = 0,
    val name: String,
    val description: String = "",
    val matchPatterns: String = "*://*/*",
    val excludePatterns: String = "",
    val runAt: String = "document-end",
    val code: String,
    val enabled: Boolean = true,
    val updatedAt: Long = System.currentTimeMillis(),
)

data class LocalDownloadItem(
    val id: Long = 0,
    val url: String,
    val filename: String,
    val mimeType: String = "application/octet-stream",
    val totalBytes: Long = 0,
    val downloadedBytes: Long = 0,
    val status: String = STATUS_RUNNING,
    val fileUri: String = "",
    val createdAt: Long = System.currentTimeMillis(),
) {
    val progressPercent: Int
        get() = if (totalBytes > 0) ((downloadedBytes * 100L) / totalBytes).toInt().coerceIn(0, 100) else 0

    companion object {
        const val STATUS_RUNNING = "running"
        const val STATUS_DONE = "done"
        const val STATUS_FAILED = "failed"
        const val STATUS_CANCELED = "canceled"
    }
}

enum class NetworkMode(val value: String) {
    DIRECT("direct"),
    DOH("doh"),
    PROXY_HTTP("http"),
    PROXY_SOCKS5("socks5");

    companion object {
        fun from(raw: String?): NetworkMode = entries.firstOrNull { it.value == raw } ?: DIRECT
    }
}

enum class SearchEngine(val id: String, val label: String, val queryUrlTemplate: String) {
    DUCKDUCKGO("ddg", "DuckDuckGo", "https://duckduckgo.com/?q=%s"),
    BRAVE("brave", "Brave Search", "https://search.brave.com/search?q=%s"),
    STARTPAGE("startpage", "Startpage", "https://www.startpage.com/sp/search?query=%s"),
    QWANT("qwant", "Qwant", "https://www.qwant.com/?q=%s"),
    GOOGLE("google", "Google", "https://www.google.com/search?q=%s");

    companion object {
        fun from(id: String?): SearchEngine = entries.firstOrNull { it.id == id } ?: DUCKDUCKGO
    }
}

enum class DohProvider(
    val id: String,
    val label: String,
    val endpointUrl: String,
    val hostname: String,
    val bootstrapIps: List<String>,
) {
    CLOUDFLARE(
        "cloudflare",
        "Cloudflare 1.1.1.1",
        "https://cloudflare-dns.com/dns-query",
        "cloudflare-dns.com",
        listOf("1.1.1.1", "1.0.0.1"),
    ),
    ADGUARD(
        "adguard",
        "AdGuard DNS",
        "https://dns.adguard-dns.com/dns-query",
        "dns.adguard-dns.com",
        listOf("94.140.14.14", "94.140.15.15"),
    ),
    QUAD9(
        "quad9",
        "Quad9 9.9.9.9",
        "https://dns.quad9.net/dns-query",
        "dns.quad9.net",
        listOf("9.9.9.9", "149.112.112.112"),
    ),
    MULLVAD(
        "mullvad",
        "Mullvad DNS",
        "https://dns.mullvad.net/dns-query",
        "dns.mullvad.net",
        listOf("194.242.2.2"),
    ),
    GOOGLE(
        "google",
        "Google 8.8.8.8",
        "https://dns.google/dns-query",
        "dns.google",
        listOf("8.8.8.8", "8.8.4.4"),
    ),
    CUSTOM(
        "custom",
        "Custom DoH",
        "",
        "",
        emptyList(),
    );

    companion object {
        fun from(id: String?): DohProvider = entries.firstOrNull { it.id == id } ?: CLOUDFLARE
    }
}
