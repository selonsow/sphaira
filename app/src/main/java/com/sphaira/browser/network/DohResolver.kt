package com.sphaira.browser.network

import com.sphaira.browser.data.DohProvider
import okhttp3.Dns
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.net.InetAddress
import java.net.UnknownHostException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * RFC 8484 DNS-over-HTTPS resolver using HTTP/2 connection pooling and hardcoded Bootstrap IPs
 * so the DoH endpoint itself never touches ISP/system DNS.
 */
class DohResolver(
    private val endpointUrl: String,
    private val bootstrapHost: String = "",
    private val bootstrapIps: List<String> = emptyList(),
) : Dns {

    private data class CacheEntry(val addresses: List<InetAddress>, val expiresAtMs: Long)

    private val cache = ConcurrentHashMap<String, CacheEntry>()

    private val dohHttpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(6, TimeUnit.SECONDS)
        .readTimeout(6, TimeUnit.SECONDS)
        .writeTimeout(6, TimeUnit.SECONDS)
        .dns(object : Dns {
            override fun lookup(hostname: String): List<InetAddress> {
                if (bootstrapHost.isNotBlank() &&
                    hostname.equals(bootstrapHost, ignoreCase = true) &&
                    bootstrapIps.isNotEmpty()
                ) {
                    return bootstrapIps.mapNotNull { runCatching { InetAddress.getByName(it) }.getOrNull() }
                }
                return Dns.SYSTEM.lookup(hostname)
            }
        })
        .build()

    override fun lookup(hostname: String): List<InetAddress> {
        val clean = hostname.trim().lowercase()
        if (clean.isEmpty()) throw UnknownHostException("Empty host")

        // Numeric IP literals resolve immediately without network query
        if (isIpLiteral(clean)) {
            return listOf(InetAddress.getByName(clean))
        }
        if (clean == "localhost") {
            return listOf(InetAddress.getLoopbackAddress())
        }

        val now = System.currentTimeMillis()
        cache[clean]?.let { entry ->
            if (entry.expiresAtMs > now && entry.addresses.isNotEmpty()) {
                return entry.addresses
            }
        }

        val aResult = queryType(clean, DnsWireCodec.TYPE_A)
        val combined = if (aResult.addresses.isNotEmpty()) {
            aResult
        } else {
            queryType(clean, DnsWireCodec.TYPE_AAAA)
        }

        if (combined.addresses.isEmpty()) {
            throw UnknownHostException("DoH could not resolve $clean")
        }

        if (cache.size > 512) cache.clear()
        cache[clean] = CacheEntry(combined.addresses, now + combined.minTtlSeconds * 1000L)
        return combined.addresses
    }

    private fun queryType(hostname: String, qType: Int): DnsWireCodec.DnsAnswer {
        val wireQuery = DnsWireCodec.encodeQuery(hostname, qType)
        val req = Request.Builder()
            .url(endpointUrl)
            .header("Accept", DNS_MESSAGE_MIME)
            .post(wireQuery.toRequestBody(DNS_MESSAGE_MEDIA_TYPE))
            .build()

        return try {
            dohHttpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return DnsWireCodec.DnsAnswer(emptyList(), 30L)
                val bytes = resp.body?.bytes() ?: return DnsWireCodec.DnsAnswer(emptyList(), 30L)
                DnsWireCodec.decodeResponse(bytes)
            }
        } catch (_: Exception) {
            DnsWireCodec.DnsAnswer(emptyList(), 30L)
        }
    }

    fun clearCache() = cache.clear()

    companion object {
        private const val DNS_MESSAGE_MIME = "application/dns-message"
        private val DNS_MESSAGE_MEDIA_TYPE = DNS_MESSAGE_MIME.toMediaType()

        fun fromProvider(provider: DohProvider, customUrl: String = ""): DohResolver {
            return if (provider == DohProvider.CUSTOM && customUrl.startsWith("https://")) {
                DohResolver(endpointUrl = customUrl)
            } else {
                DohResolver(
                    endpointUrl = provider.endpointUrl,
                    bootstrapHost = provider.hostname,
                    bootstrapIps = provider.bootstrapIps,
                )
            }
        }

        fun isIpLiteral(host: String): Boolean {
            if (host.contains(':')) return true // IPv6
            val parts = host.split('.')
            if (parts.size != 4) return false
            return parts.all { p -> p.toIntOrNull()?.let { it in 0..255 } == true }
        }
    }
}
