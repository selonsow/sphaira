package com.sphaira.browser.network

import android.content.Context
import androidx.core.content.ContextCompat
import androidx.webkit.ProxyConfig
import androidx.webkit.ProxyController
import androidx.webkit.WebViewFeature
import com.sphaira.browser.data.NetworkMode
import com.sphaira.browser.data.PrefsManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.InetSocketAddress
import java.net.Proxy
import java.util.concurrent.TimeUnit

/**
 * Coordinates LocalProxyServer + AndroidX WebKit ProxyController + DoH/Proxy-aware OkHttpClient.
 */
class WebViewProxyManager(
    private val context: Context,
    private val prefs: PrefsManager,
) {
    private var localProxyServer: LocalProxyServer? = null
    @Volatile
    private var activeDohResolver: DohResolver? = null

    fun applyCurrentConfig(onApplied: (() -> Unit)? = null) {
        val mode = prefs.networkMode
        if (mode == NetworkMode.DIRECT) {
            stopProxy()
            clearWebViewProxy(onApplied)
            return
        }

        val connector = buildConnector(mode)
        val server = localProxyServer?.also { it.connector = connector }
            ?: LocalProxyServer(connector).also { localProxyServer = it }
        val localPort = server.start()

        if (WebViewFeature.isFeatureSupported(WebViewFeature.PROXY_OVERRIDE)) {
            val proxyRule = "http://127.0.0.1:$localPort"
            val config = ProxyConfig.Builder()
                .addProxyRule(proxyRule, ProxyConfig.MATCH_ALL_SCHEMES)
                .addBypassRule("localhost")
                .addBypassRule("127.0.0.1")
                .addBypassRule("[::1]")
                .build()
            ProxyController.getInstance().setProxyOverride(
                config,
                ContextCompat.getMainExecutor(context),
            ) {
                onApplied?.invoke()
            }
        } else {
            onApplied?.invoke()
        }
    }

    private fun buildConnector(mode: NetworkMode): OutboundConnector {
        return when (mode) {
            NetworkMode.DOH -> {
                val doh = DohResolver.fromProvider(prefs.dohProvider, prefs.customDohUrl)
                activeDohResolver = doh
                DohDirectConnector { host -> doh.lookup(host) }
            }
            NetworkMode.PROXY_HTTP -> {
                activeDohResolver = null
                HttpUpstreamConnector(
                    proxyHost = prefs.proxyHost,
                    proxyPort = prefs.proxyPort,
                    username = prefs.proxyUsername,
                    password = prefs.proxyPassword,
                )
            }
            NetworkMode.PROXY_SOCKS5 -> {
                activeDohResolver = null
                Socks5UpstreamConnector(
                    proxyHost = prefs.proxyHost,
                    proxyPort = prefs.proxyPort,
                    username = prefs.proxyUsername,
                    password = prefs.proxyPassword,
                )
            }
            NetworkMode.DIRECT -> DohDirectConnector { java.net.InetAddress.getAllByName(it).toList() }
        }
    }

    private fun clearWebViewProxy(onCleared: (() -> Unit)?) {
        if (WebViewFeature.isFeatureSupported(WebViewFeature.PROXY_OVERRIDE)) {
            ProxyController.getInstance().clearProxyOverride(
                ContextCompat.getMainExecutor(context),
            ) {
                onCleared?.invoke()
            }
        } else {
            onCleared?.invoke()
        }
    }

    fun stopProxy() {
        localProxyServer?.stop()
        localProxyServer = null
        activeDohResolver = null
    }

    /**
     * Returns an OkHttpClient that honors the active DoH or Local Proxy config
     * (used by DownloadController, FilterListUpdater, ManifestMetadataParser, FilgerApiClient).
     */
    fun buildOkHttpClient(bypassLocalProxy: Boolean = false): OkHttpClient {
        val builder = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(25, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)

        if (!bypassLocalProxy) {
            when (prefs.networkMode) {
                NetworkMode.DOH -> {
                    val doh = activeDohResolver ?: DohResolver.fromProvider(prefs.dohProvider, prefs.customDohUrl)
                    builder.dns(doh)
                }
                NetworkMode.PROXY_HTTP, NetworkMode.PROXY_SOCKS5 -> {
                    val p = localProxyServer?.port ?: -1
                    if (p > 0) {
                        builder.proxy(Proxy(Proxy.Type.HTTP, InetSocketAddress("127.0.0.1", p)))
                    }
                }
                NetworkMode.DIRECT -> Unit
            }
        }
        return builder.build()
    }

    suspend fun testConnection(): Result<Long> = withContext(Dispatchers.IO) {
        runCatching {
            if (prefs.networkMode == NetworkMode.DOH &&
                prefs.dohProvider == com.sphaira.browser.data.DohProvider.CUSTOM &&
                !prefs.customDohUrl.startsWith("https://", ignoreCase = true)
            ) {
                error("URL Custom DoH harus diawali https://")
            }

            val t0 = System.currentTimeMillis()
            // Exercise the exact LocalProxyServer tunnel (127.0.0.1:port) when DoH or Proxy mode is active
            val client = if (prefs.networkMode != NetworkMode.DIRECT) {
                val p = localProxyServer?.port ?: -1
                if (p <= 0) error("Local proxy server belum berjalan")
                OkHttpClient.Builder()
                    .connectTimeout(12, TimeUnit.SECONDS)
                    .readTimeout(15, TimeUnit.SECONDS)
                    .proxy(Proxy(Proxy.Type.HTTP, InetSocketAddress("127.0.0.1", p)))
                    .build()
            } else {
                buildOkHttpClient(bypassLocalProxy = true)
            }
            val endpoints = listOf(
                "https://cp.cloudflare.com/generate_204",
                "https://connectivitycheck.gstatic.com/generate_204",
            )
            var lastErr: Exception? = null
            for (url in endpoints) {
                try {
                    val req = Request.Builder()
                        .url(url)
                        .get()
                        .header("Cache-Control", "no-store")
                        .build()
                    client.newCall(req).execute().use { resp ->
                        if (resp.code in 200..399) {
                            return@runCatching (System.currentTimeMillis() - t0).coerceAtLeast(1L)
                        }
                        lastErr = IllegalStateException("HTTP ${resp.code}")
                    }
                } catch (e: Exception) {
                    lastErr = e
                }
            }
            throw lastErr ?: IllegalStateException("Koneksi gagal")
        }
    }
}
