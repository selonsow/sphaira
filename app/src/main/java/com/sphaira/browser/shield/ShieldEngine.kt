package com.sphaira.browser.shield

import android.content.Context
import com.sphaira.browser.data.CustomCosmeticRule
import com.sphaira.browser.data.FilterSubscription
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.net.URI

/**
 * Lock-free Brave + uBlock Origin grade Shield Engine v2.
 *
 * - O(label_count) reversed-label DomainTrie for domain-anchored rules
 * - Token-indexed path rule lookup for fast wildcard/path matching across 50,000+ rules
 * - Navigation/Popup redirect guard (blocks ad/popunder redirects on click)
 * - Aggressive mode heuristics (1st-party ad URLs, stricter popunder & tracker blocking)
 * - Full Cosmetic CSS engine supporting global, per-domain, ~excluded domains, and :has()
 */
class ShieldEngine {
    class RuleSnapshot(
        val domainTrie: DomainTrie,
        val tokenIndexedPathRules: Map<String, List<NetworkFilterRule>>,
        val fallbackPathRules: List<NetworkFilterRule>,
        val globalCosmeticRules: List<CosmeticRule>,
        val domainCosmeticSelectors: Map<String, List<String>>,
        val domainCosmeticExceptions: Map<String, Set<String>>,
        val totalRules: Int,
    )

    @Volatile
    var snapshot: RuleSnapshot = emptySnapshot()
        private set

    fun totalActiveRules(): Int = snapshot.totalRules

    fun loadFromLineSequences(sequences: List<Sequence<String>>): Int {
        val trie = DomainTrie()
        val tokenIndex = HashMap<String, MutableList<NetworkFilterRule>>(1024)
        val fallbackPath = ArrayList<NetworkFilterRule>(128)
        val globalCosmeticMap = LinkedHashMap<String, CosmeticRule>(512)
        val domainCosmetic = HashMap<String, MutableList<String>>(512)
        val domainExceptions = HashMap<String, MutableSet<String>>(128)
        var pathRuleCount = 0
        var count = 0

        for (seq in sequences) {
            for (line in seq) {
                val parsed = FilterRuleParser.parseLine(line) ?: continue
                when (parsed) {
                    is ParsedRule.Network -> {
                        val r = parsed.rule
                        if (r.domain != null) {
                            trie.insert(r.domain, r)
                            count++
                        } else if (r.pathPattern != null && pathRuleCount < MAX_PATH_RULES) {
                            val token = extractIndexToken(r.pathPattern)
                            if (token != null) {
                                tokenIndex.getOrPut(token) { ArrayList(2) }.add(r)
                            } else {
                                fallbackPath.add(r)
                            }
                            pathRuleCount++
                            count++
                        }
                    }
                    is ParsedRule.Cosmetic -> {
                        val c = parsed.rule
                        if (c.isException) {
                            for (d in c.domains) {
                                domainExceptions.getOrPut(d) { HashSet() }.add(c.selector)
                            }
                        } else if (c.domains.isEmpty()) {
                            if (globalCosmeticMap.size < MAX_GLOBAL_COSMETIC && !globalCosmeticMap.containsKey(c.selector)) {
                                globalCosmeticMap[c.selector] = c
                                count++
                            }
                        } else {
                            for (d in c.domains) {
                                domainCosmetic.getOrPut(d) { ArrayList(2) }.add(c.selector)
                            }
                            count++
                        }
                    }
                }
            }
        }

        snapshot = RuleSnapshot(
            domainTrie = trie,
            tokenIndexedPathRules = tokenIndex,
            fallbackPathRules = fallbackPath,
            globalCosmeticRules = globalCosmeticMap.values.toList(),
            domainCosmeticSelectors = domainCosmetic,
            domainCosmeticExceptions = domainExceptions,
            totalRules = count,
        )
        return count
    }

    suspend fun loadAllEnabled(context: Context, subscriptions: List<FilterSubscription>): Int =
        withContext(Dispatchers.IO) {
            val readers = mutableListOf<java.io.BufferedReader>()
            try {
                val coreEnabled = subscriptions.any { it.builtIn && it.enabled } || subscriptions.isEmpty()
                if (coreEnabled) {
                    runCatching {
                        readers.add(context.assets.open("filters/core_ads_trackers.txt").bufferedReader())
                    }
                    runCatching {
                        readers.add(context.assets.open("filters/core_cosmetic.txt").bufferedReader())
                    }
                }
                val filtersDir = File(context.filesDir, "filters")
                for (sub in subscriptions) {
                    if (!sub.enabled || sub.builtIn || sub.localFile.isBlank()) continue
                    val file = File(filtersDir, sub.localFile)
                    if (file.isFile && file.length() > 0) {
                        readers.add(file.bufferedReader())
                    }
                }
                loadFromLineSequences(readers.map { it.lineSequence() })
            } finally {
                readers.forEach { runCatching { it.close() } }
            }
        }

    data class BlockDecision(
        val blocked: Boolean,
        val redirectToken: String? = null,
    )

    fun evaluate(
        requestUrl: String,
        pageUrl: String,
        resourceType: ResourceType = ResourceType.OTHER,
        shieldsEnabled: Boolean = true,
        blockAds: Boolean = true,
        mode: ShieldMode = ShieldMode.STANDARD,
    ): BlockDecision {
        val blocked = shouldBlock(requestUrl, pageUrl, resourceType, shieldsEnabled, blockAds, mode)
        if (!blocked) return BlockDecision(false)
        val redirect = if (requestUrl.contains("imasdk.googleapis.com/js/sdkloader/ima3.js", ignoreCase = true)) {
            "google-ima3"
        } else null
        return BlockDecision(true, redirect)
    }

    fun shouldBlock(
        requestUrl: String,
        pageUrl: String,
        resourceType: ResourceType = ResourceType.OTHER,
        shieldsEnabled: Boolean = true,
        blockAds: Boolean = true,
        mode: ShieldMode = ShieldMode.STANDARD,
    ): Boolean {
        if (!shieldsEnabled || !blockAds) return false
        if (resourceType == ResourceType.MAIN_FRAME) return false
        if (!requestUrl.startsWith("http://") && !requestUrl.startsWith("https://")) return false

        val reqHost = extractHost(requestUrl)
        if (reqHost.isEmpty()) return false
        val pageHost = extractHost(pageUrl)
        val isThirdParty = pageHost.isNotEmpty() && !isSameSite(reqHost, pageHost)
        val urlLower = requestUrl.lowercase()

        val snap = snapshot
        val trieResult = snap.domainTrie.match(reqHost, urlLower, pageHost, isThirdParty, resourceType)
        if (trieResult == 1) return false
        if (trieResult == -1) return true

        // Check token-indexed path rules (O(url_tokens) instead of O(all_rules))
        val pathRes = matchPathRules(snap, urlLower, pageHost, isThirdParty, resourceType)
        if (pathRes == 1) return false
        if (pathRes == -1) return true

        // Brave-style Aggressive heuristics for uncatalogued 3rd-party/1st-party ad scripts & pixels
        if (mode == ShieldMode.AGGRESSIVE) {
            if (matchesAggressiveHeuristics(reqHost, urlLower, isThirdParty, resourceType)) {
                return true
            }
        }

        return false
    }

    /**
     * Checks whether a top-level navigation / click redirect / popup window targets a known
     * ad, popunder, or redirector network. Allows navigating directly if the user already
     * lives on the same site.
     */
    fun shouldBlockNavigation(
        targetUrl: String,
        currentPageUrl: String,
        shieldsEnabled: Boolean = true,
        blockPopups: Boolean = true,
        mode: ShieldMode = ShieldMode.STANDARD,
    ): Boolean {
        if (!shieldsEnabled || !blockPopups) return false
        if (!targetUrl.startsWith("http://") && !targetUrl.startsWith("https://")) return false

        val targetHost = extractHost(targetUrl)
        if (targetHost.isEmpty()) return false
        val currentHost = extractHost(currentPageUrl)
        if (currentHost.isNotEmpty() && isSameSite(targetHost, currentHost)) return false

        val urlLower = targetUrl.lowercase()
        val snap = snapshot

        // 1. Explicit $popup / $document rule match in DomainTrie
        val res = snap.domainTrie.match(
            requestHost = targetHost,
            fullUrlLower = urlLower,
            pageHost = currentHost,
            isThirdParty = true,
            resourceType = ResourceType.MAIN_FRAME,
        )
        if (res == 1) return false
        if (res == -1) return true

        // 2. When redirecting away from an active webpage to a known blocked ad domain
        if (currentHost.isNotEmpty() && snap.domainTrie.isSimpleBlockedDomain(targetHost, requirePopupFlag = false)) {
            return true
        }

        // 3. Aggressive mode: block obvious cross-site popunder redirect URLs
        if (mode == ShieldMode.AGGRESSIVE && currentHost.isNotEmpty()) {
            if (AGGRESSIVE_POPUP_URL_RE.containsMatchIn(urlLower)) return true
        }
        return false
    }

    /**
     * Ultra-fast DNS-layer domain check used by DohResolver / LocalProxyServer.
     */
    fun shouldBlockDomainAtDns(host: String): Boolean {
        val clean = host.lowercase().trimEnd('.')
        if (clean.isEmpty()) return false
        return snapshot.domainTrie.isSimpleBlockedDomain(clean, requirePopupFlag = false)
    }

    fun getCosmeticCssForHost(host: String, customRules: List<CustomCosmeticRule> = emptyList()): String {
        val cleanHost = host.lowercase().trim()
        val snap = snapshot
        val selectors = LinkedHashSet<String>()

        val exceptions = collectHostValues(cleanHost, snap.domainCosmeticExceptions)
        for (rule in snap.globalCosmeticRules) {
            if (rule.selector in exceptions) continue
            if (rule.excludedDomains.isNotEmpty() && cleanHost.isNotEmpty() &&
                DomainTrie.matchesAnyDomain(cleanHost, rule.excludedDomains.toSet())
            ) {
                continue
            }
            selectors.add(rule.selector)
        }
        for (sel in collectHostListValues(cleanHost, snap.domainCosmeticSelectors)) {
            if (sel !in exceptions) selectors.add(sel)
        }
        for (rule in customRules) {
            if (rule.enabled && rule.selector.isNotBlank() &&
                (rule.host == "*" || cleanHost == rule.host || cleanHost.endsWith(".${rule.host}"))
            ) {
                selectors.add(rule.selector)
            }
        }
        if (selectors.isEmpty()) return ""
        return selectors.joinToString(",") +
            "{display:none!important;visibility:hidden!important;height:0!important;min-height:0!important;max-height:0!important;opacity:0!important;pointer-events:none!important;}"
    }

    private fun matchPathRules(
        snap: RuleSnapshot,
        urlLower: String,
        pageHost: String,
        isThirdParty: Boolean,
        resourceType: ResourceType,
    ): Int {
        var blocked = false
        val index = snap.tokenIndexedPathRules
        if (index.isNotEmpty()) {
            var i = 0
            val len = urlLower.length
            while (i < len) {
                while (i < len && !isTokenChar(urlLower[i])) i++
                val start = i
                while (i < len && isTokenChar(urlLower[i])) i++
                if (i - start >= 3) {
                    val tok = urlLower.substring(start, i)
                    val bucket = index[tok]
                    if (bucket != null) {
                        for (j in 0 until bucket.size) {
                            val r = bucket[j]
                            if (DomainTrie.matchesRule(r, urlLower, pageHost, isThirdParty, resourceType)) {
                                if (r.isImportant && !r.isException) return -1
                                if (r.isException) return 1
                                blocked = true
                            }
                        }
                    }
                }
            }
        }

        val fallback = snap.fallbackPathRules
        for (i in 0 until fallback.size) {
            val r = fallback[i]
            if (DomainTrie.matchesRule(r, urlLower, pageHost, isThirdParty, resourceType)) {
                if (r.isImportant && !r.isException) return -1
                if (r.isException) return 1
                blocked = true
            }
        }
        return if (blocked) -1 else 0
    }

    private fun matchesAggressiveHeuristics(
        reqHost: String,
        urlLower: String,
        isThirdParty: Boolean,
        resourceType: ResourceType,
    ): Boolean {
        if (resourceType == ResourceType.MEDIA || resourceType == ResourceType.FONT) return false
        if (isThirdParty && AD_SUBDOMAIN_RE.containsMatchIn(reqHost)) return true
        if (resourceType in setOf(ResourceType.SCRIPT, ResourceType.XHR, ResourceType.SUBDOCUMENT, ResourceType.IMAGE)) {
            if (AGGRESSIVE_PATH_RE.containsMatchIn(urlLower)) return true
        }
        return false
    }

    private fun extractIndexToken(pattern: String): String? {
        var best: String? = null
        var i = 0
        val len = pattern.length
        while (i < len) {
            while (i < len && !isTokenChar(pattern[i])) i++
            val start = i
            while (i < len && isTokenChar(pattern[i])) i++
            val tokLen = i - start
            if (tokLen >= 3) {
                val tok = pattern.substring(start, i)
                if (tok !in GENERIC_TOKENS && (best == null || tok.length > best.length)) {
                    best = tok
                }
            }
        }
        return best
    }

    private fun isTokenChar(c: Char): Boolean = (c in 'a'..'z') || (c in '0'..'9')

    private fun collectHostValues(host: String, map: Map<String, Set<String>>): Set<String> {
        if (host.isEmpty() || map.isEmpty()) return emptySet()
        val out = HashSet<String>()
        var curr = host
        while (curr.isNotEmpty()) {
            map[curr]?.let { out.addAll(it) }
            val dot = curr.indexOf('.')
            if (dot < 0) break
            curr = curr.substring(dot + 1)
        }
        return out
    }

    private fun collectHostListValues(host: String, map: Map<String, List<String>>): List<String> {
        if (host.isEmpty() || map.isEmpty()) return emptyList()
        val out = ArrayList<String>()
        var curr = host
        while (curr.isNotEmpty()) {
            map[curr]?.let { out.addAll(it) }
            val dot = curr.indexOf('.')
            if (dot < 0) break
            curr = curr.substring(dot + 1)
        }
        return out
    }

    companion object {
        private const val MAX_PATH_RULES = 12_000
        private const val MAX_GLOBAL_COSMETIC = 4_000

        private val GENERIC_TOKENS = setOf("http", "https", "www", "com", "net", "org", "js", "php", "html", "cdn", "api", "static")
        private val AD_SUBDOMAIN_RE = Regex("^(ads|ad|adserver|adservice|adsystem|banner|banners|pop|popunder|pops|pixel|track|tracker|tracking|telemetry|metrics|analytics|beacon|prebid|hb)\\d*\\.")
        private val AGGRESSIVE_PATH_RE = Regex("(/adserver/|/pagead/|/popunder|/popads|/prebid|/doubleclick|/adsbygoogle|/adsense|/ad_banner|/banner_ads|/sponsored_ad|/tracking/pixel|/telemetry/collect|vast\\.xml|vpaid\\.js|/ima3\\.js|/gpt\\.js|/fbevents\\.js)")
        private val AGGRESSIVE_POPUP_URL_RE = Regex("(popunder|popads|clickadu|adsterra|highperformanceformat|profitabledisplaynetwork|exoclick|juicyads|hilltopads|propellerads|offer\\.php\\?|/afu\\.php|/redirect\\.php\\?.*ad)")

        fun emptySnapshot(): RuleSnapshot = RuleSnapshot(
            domainTrie = DomainTrie(),
            tokenIndexedPathRules = emptyMap(),
            fallbackPathRules = emptyList(),
            globalCosmeticRules = emptyList(),
            domainCosmeticSelectors = emptyMap(),
            domainCosmeticExceptions = emptyMap(),
            totalRules = 0,
        )

        fun extractHost(url: String): String {
            if (url.isBlank()) return ""
            return try {
                URI(url).host?.lowercase()?.trimEnd('.') ?: ""
            } catch (_: Exception) {
                val noScheme = url.substringAfter("://", "")
                if (noScheme.isEmpty()) "" else noScheme.substringBefore('/').substringBefore(':').lowercase()
            }
        }

        fun isSameSite(hostA: String, hostB: String): Boolean {
            if (hostA == hostB) return true
            return baseDomain(hostA) == baseDomain(hostB)
        }

        fun baseDomain(host: String): String {
            val parts = host.split('.')
            if (parts.size <= 2) return host
            val last = parts[parts.size - 1]
            val secondLast = parts[parts.size - 2]
            val isMultiPartTld = last.length == 2 && secondLast in setOf("co", "com", "org", "net", "ac", "go", "gov", "edu", "or", "id")
            return if (isMultiPartTld && parts.size >= 3) {
                "${parts[parts.size - 3]}.$secondLast.$last"
            } else {
                "$secondLast.$last"
            }
        }
    }
}
