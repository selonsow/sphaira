package com.sphaira.browser.data

import android.content.Context
import android.content.SharedPreferences

class PrefsManager(context: Context) {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences("sphaira_prefs", Context.MODE_PRIVATE)

    // Search
    var searchEngine: SearchEngine
        get() = SearchEngine.from(prefs.getString("search_engine", SearchEngine.DUCKDUCKGO.id))
        set(value) = prefs.edit().putString("search_engine", value.id).apply()

    var customSearchUrl: String
        get() = prefs.getString("custom_search_url", "") ?: ""
        set(value) = prefs.edit().putString("custom_search_url", value.trim()).apply()

    // Global Shields & Privacy
    var globalShieldsEnabled: Boolean
        get() = prefs.getBoolean("shields_enabled", true)
        set(value) = prefs.edit().putBoolean("shields_enabled", value).apply()

    var shieldMode: com.sphaira.browser.shield.ShieldMode
        get() = com.sphaira.browser.shield.ShieldMode.from(prefs.getString("shield_mode", "standard"))
        set(value) = prefs.edit().putString("shield_mode", value.value).apply()

    var blockAdsAndTrackers: Boolean
        get() = prefs.getBoolean("block_ads", true)
        set(value) = prefs.edit().putBoolean("block_ads", value).apply()

    var cosmeticFiltering: Boolean
        get() = prefs.getBoolean("cosmetic_filtering", true)
        set(value) = prefs.edit().putBoolean("cosmetic_filtering", value).apply()

    var blockPopups: Boolean
        get() = prefs.getBoolean("block_popups", true)
        set(value) = prefs.edit().putBoolean("block_popups", value).apply()

    var stripTrackingParams: Boolean
        get() = prefs.getBoolean("strip_tracking_params", true)
        set(value) = prefs.edit().putBoolean("strip_tracking_params", value).apply()

    var httpsOnly: Boolean
        get() = prefs.getBoolean("https_only", true)
        set(value) = prefs.edit().putBoolean("https_only", value).apply()

    var blockThirdPartyCookies: Boolean
        get() = prefs.getBoolean("block_3p_cookies", true)
        set(value) = prefs.edit().putBoolean("block_3p_cookies", value).apply()

    var antiFingerprinting: Boolean
        get() = prefs.getBoolean("anti_fingerprinting", true)
        set(value) = prefs.edit().putBoolean("anti_fingerprinting", value).apply()

    var blockWebRtc: Boolean
        get() = prefs.getBoolean("block_webrtc", true)
        set(value) = prefs.edit().putBoolean("block_webrtc", value).apply()

    var sendGpcHeader: Boolean
        get() = prefs.getBoolean("send_gpc", true)
        set(value) = prefs.edit().putBoolean("send_gpc", value).apply()

    var clearDataOnExit: Boolean
        get() = prefs.getBoolean("clear_on_exit", false)
        set(value) = prefs.edit().putBoolean("clear_on_exit", value).apply()

    // Incognito Lock & Recent Apps Privacy
    var lockIncognitoOnLeave: Boolean
        get() = prefs.getBoolean("lock_incognito", true)
        set(value) = prefs.edit().putBoolean("lock_incognito", value).apply()

    var secureIncognitoWindow: Boolean
        get() = prefs.getBoolean("secure_incognito_window", true)
        set(value) = prefs.edit().putBoolean("secure_incognito_window", value).apply()

    var incognitoPinHash: String
        get() = prefs.getString("incognito_pin_hash", "") ?: ""
        set(value) = prefs.edit().putString("incognito_pin_hash", value).apply()

    var incognitoPinSalt: String
        get() = prefs.getString("incognito_pin_salt", "") ?: ""
        set(value) = prefs.edit().putString("incognito_pin_salt", value).apply()

    // Network Freedom (DoH & Proxy)
    var networkMode: NetworkMode
        get() = NetworkMode.from(prefs.getString("network_mode", NetworkMode.DIRECT.value))
        set(value) = prefs.edit().putString("network_mode", value.value).apply()

    var dohProvider: DohProvider
        get() = DohProvider.from(prefs.getString("doh_provider", DohProvider.CLOUDFLARE.id))
        set(value) = prefs.edit().putString("doh_provider", value.id).apply()

    var customDohUrl: String
        get() = prefs.getString("custom_doh_url", "") ?: ""
        set(value) = prefs.edit().putString("custom_doh_url", value.trim()).apply()

    var proxyHost: String
        get() = prefs.getString("proxy_host", "127.0.0.1") ?: "127.0.0.1"
        set(value) = prefs.edit().putString("proxy_host", value.trim()).apply()

    var proxyPort: Int
        get() = prefs.getInt("proxy_port", 9050)
        set(value) = prefs.edit().putInt("proxy_port", value).apply()

    var proxyUsername: String
        get() = prefs.getString("proxy_username", "") ?: ""
        set(value) = prefs.edit().putString("proxy_username", value).apply()

    var proxyPassword: String
        get() = prefs.getString("proxy_password", "") ?: ""
        set(value) = prefs.edit().putString("proxy_password", value).apply()

    // Appearance & Web
    var themeMode: String
        get() = prefs.getString("theme_mode", "dark") ?: "dark" // dark | light | system
        set(value) = prefs.edit().putString("theme_mode", value).apply()

    var forceDarkWeb: Boolean
        get() = prefs.getBoolean("force_dark_web", false)
        set(value) = prefs.edit().putBoolean("force_dark_web", value).apply()

    var autoHideCapsule: Boolean
        get() = prefs.getBoolean("auto_hide_capsule", true)
        set(value) = prefs.edit().putBoolean("auto_hide_capsule", value).apply()

    var textZoom: Int
        get() = prefs.getInt("text_zoom", 100)
        set(value) = prefs.edit().putInt("text_zoom", value.coerceIn(70, 160)).apply()

    // Lifetime blocked counter
    var totalBlockedCount: Long
        get() = prefs.getLong("total_blocked_count", 0L)
        set(value) = prefs.edit().putLong("total_blocked_count", value).apply()

    fun incrementBlockedCount(delta: Long = 1L) {
        totalBlockedCount = totalBlockedCount + delta
    }

    // Native Filger Media Grabber settings
    var filgerServerUrl: String
        get() = prefs.getString("filger_server_url", "") ?: ""
        set(value) = prefs.edit().putString("filger_server_url", value.trim().trimEnd('/')).apply()

    var filgerApiToken: String
        get() = prefs.getString("filger_api_token", "") ?: ""
        set(value) = prefs.edit().putString("filger_api_token", value.trim()).apply()

    var filgerDefaultMount: String
        get() = prefs.getString("filger_default_mount", "") ?: ""
        set(value) = prefs.edit().putString("filger_default_mount", value.trim()).apply()

    var filgerDefaultDir: String
        get() = prefs.getString("filger_default_dir", "/") ?: "/"
        set(value) = prefs.edit().putString("filger_default_dir", value.trim().ifEmpty { "/" }).apply()

    var filgerAutoPairSubs: Boolean
        get() = prefs.getBoolean("filger_auto_pair_subs", true)
        set(value) = prefs.edit().putBoolean("filger_auto_pair_subs", value).apply()

    var filgerIncludeCookies: Boolean
        get() = prefs.getBoolean("filger_include_cookies", false)
        set(value) = prefs.edit().putBoolean("filger_include_cookies", value).apply()

    var filgerFilterSegments: Boolean
        get() = prefs.getBoolean("filger_filter_segments", true)
        set(value) = prefs.edit().putBoolean("filger_filter_segments", value).apply()

    var filgerCachedUser: String
        get() = prefs.getString("filger_cached_user", "") ?: ""
        set(value) = prefs.edit().putString("filger_cached_user", value).apply()

    var filgerCachedMountsJson: String
        get() = prefs.getString("filger_cached_mounts_json", "[]") ?: "[]"
        set(value) = prefs.edit().putString("filger_cached_mounts_json", value).apply()

    var filgerYtdlpReady: Boolean
        get() = prefs.getBoolean("filger_ytdlp_ready", false)
        set(value) = prefs.edit().putBoolean("filger_ytdlp_ready", value).apply()

    var filgerFfmpegReady: Boolean
        get() = prefs.getBoolean("filger_ffmpeg_ready", false)
        set(value) = prefs.edit().putBoolean("filger_ffmpeg_ready", value).apply()

    val isFilgerConfigured: Boolean
        get() = filgerServerUrl.isNotBlank() && filgerApiToken.isNotBlank()
}
