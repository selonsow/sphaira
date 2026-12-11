package com.sphaira.browser.shield

/**
 * High-speed streaming parser for EasyList, EasyPrivacy, AdGuard Mobile, uBlock Origin,
 * ABPindo, OISD, and Hosts filter lists.
 * Supports:
 * - Domain anchors (||domain.com^), path wildcards (*), separator (^), exceptions (@@)
 * - Options: 3p/third-party, 1p/first-party, popup, document, important, redirect=,
 *   resource types + negated resource types (~script, ~image, etc.), domain=a|~b
 * - Modern cosmetic rules (##, #@#, ~domain##sel) including native Chromium :has() selectors
 */
object FilterRuleParser {
    private val DOMAIN_REGEX = Regex("^[a-z0-9][a-z0-9.-]*\\.[a-z]{2,}$")

    fun parseLine(rawLine: String): ParsedRule? {
        val line = rawLine.trim()
        if (line.isEmpty() || line.startsWith("!") || line.startsWith("[")) return null
        // Hosts comments (# ...), but preserve cosmetic rules (## / #@#, domain##...)
        if (line.startsWith("#") && !line.startsWith("##") && !line.startsWith("#@#")) return null

        // Skip scriptlet / extended non-CSS injection rules here (handled natively by shield_scriptlets.js)
        if (line.contains("##+js(") || line.contains("#%#") || line.contains("#$#") || line.contains("#?#")) {
            return null
        }

        // 1. Cosmetic rules (## or #@#, including ~domain##sel and CSS :has())
        val cosmeticExcIdx = line.indexOf("#@#")
        if (cosmeticExcIdx >= 0) {
            return parseCosmetic(line, cosmeticExcIdx, isException = true)
        }
        val cosmeticIdx = line.indexOf("##")
        if (cosmeticIdx >= 0) {
            return parseCosmetic(line, cosmeticIdx, isException = false)
        }

        // 2. Hosts format: "0.0.0.0 ads.example.com" or "127.0.0.1 tracker.net"
        if (line.startsWith("0.0.0.0 ") || line.startsWith("127.0.0.1 ") ||
            line.startsWith("0.0.0.0\t") || line.startsWith("127.0.0.1\t")
        ) {
            val parts = line.substringBefore('#').trim().split(Regex("\\s+"))
            if (parts.size >= 2) {
                val host = parts[1].lowercase()
                if (host != "localhost" && host != "localhost.localdomain" &&
                    host != "broadcasthost" && DOMAIN_REGEX.matches(host)
                ) {
                    return ParsedRule.Network(NetworkFilterRule(domain = host))
                }
            }
            return null
        }

        // 3. Plain domain line (OISD / AdGuard domain-only lists)
        if (!line.contains('/') && !line.contains('$') && !line.contains('*') &&
            !line.startsWith("|") && !line.startsWith("@")
        ) {
            val candidate = line.lowercase()
            if (DOMAIN_REGEX.matches(candidate)) {
                return ParsedRule.Network(NetworkFilterRule(domain = candidate))
            }
            return null
        }

        // 4. Adblock Plus / EasyList / AdGuard / uBO network rule
        var body = line
        var isException = false
        if (body.startsWith("@@")) {
            isException = true
            body = body.substring(2)
        }

        var isImportant = false
        var thirdParty = false
        var firstParty = false
        var popupOrDocument = false
        var redirectToken: String? = null
        val types = mutableSetOf<ResourceType>()
        val excludedTypes = mutableSetOf<ResourceType>()
        val includeDomains = mutableSetOf<String>()
        val excludeDomains = mutableSetOf<String>()

        val dollarIdx = body.lastIndexOf('$')
        if (dollarIdx > 0) {
            val optPart = body.substring(dollarIdx + 1)
            body = body.substring(0, dollarIdx)
            if (optPart.isNotEmpty()) {
                for (rawOpt in optPart.split(',')) {
                    val opt = rawOpt.trim().lowercase()
                    if (opt.isEmpty()) continue
                    when {
                        opt == "badfilter" || opt == "csp" || opt.startsWith("csp=") ||
                            opt == "generichide" || opt == "elemhide" || opt == "specifichide" ||
                            opt.startsWith("removeparam") || opt.startsWith("replace=") -> return null

                        opt == "important" -> isImportant = true
                        opt == "third-party" || opt == "3p" -> thirdParty = true
                        opt == "~third-party" || opt == "first-party" || opt == "1p" -> firstParty = true
                        opt == "popup" || opt == "document" || opt == "doc" || opt == "all" -> {
                            popupOrDocument = true
                            if (opt == "popup") types.add(ResourceType.POPUP)
                        }
                        opt == "script" -> types.add(ResourceType.SCRIPT)
                        opt == "~script" -> excludedTypes.add(ResourceType.SCRIPT)
                        opt == "image" -> types.add(ResourceType.IMAGE)
                        opt == "~image" -> excludedTypes.add(ResourceType.IMAGE)
                        opt == "stylesheet" || opt == "css" -> types.add(ResourceType.STYLESHEET)
                        opt == "~stylesheet" || opt == "~css" -> excludedTypes.add(ResourceType.STYLESHEET)
                        opt == "subdocument" || opt == "frame" -> types.add(ResourceType.SUBDOCUMENT)
                        opt == "~subdocument" || opt == "~frame" -> excludedTypes.add(ResourceType.SUBDOCUMENT)
                        opt == "xmlhttprequest" || opt == "xhr" || opt == "fetch" -> types.add(ResourceType.XHR)
                        opt == "~xmlhttprequest" || opt == "~xhr" -> excludedTypes.add(ResourceType.XHR)
                        opt == "font" -> types.add(ResourceType.FONT)
                        opt == "~font" -> excludedTypes.add(ResourceType.FONT)
                        opt == "media" -> types.add(ResourceType.MEDIA)
                        opt == "~media" -> excludedTypes.add(ResourceType.MEDIA)
                        opt == "other" || opt == "ping" || opt == "beacon" -> types.add(ResourceType.OTHER)
                        opt.startsWith("redirect=") -> redirectToken = opt.substring(9).trim()
                        opt.startsWith("redirect-rule=") -> redirectToken = opt.substring(14).trim()
                        opt.startsWith("domain=") -> {
                            opt.substring(7).split('|').forEach { d ->
                                val clean = d.trim()
                                if (clean.startsWith("~")) {
                                    val ex = clean.substring(1)
                                    if (ex.isNotEmpty()) excludeDomains.add(ex)
                                } else if (clean.isNotEmpty()) {
                                    includeDomains.add(clean)
                                }
                            }
                        }
                    }
                }
            }
        }

        // Skip raw regex filters (/.../) for predictable sub-millisecond mobile performance
        if (body.startsWith("/") && body.endsWith("/") && body.length > 2) return null

        // Domain-anchored rule: ||domain.com^ or ||domain.com/ads/*.js
        if (body.startsWith("||")) {
            val rest = body.substring(2)
            // Path-only shortcut rule like ||/adserver/
            if (rest.startsWith("/")) {
                val pat = normalizePattern(rest)
                return if (pat != null && pat.replace("*", "").replace("^", "").length >= 4) {
                    ParsedRule.Network(
                        NetworkFilterRule(
                            isException = isException,
                            isImportant = isImportant,
                            pathPattern = pat,
                            thirdPartyOnly = thirdParty,
                            firstPartyOnly = firstParty,
                            popupOrDocument = popupOrDocument,
                            resourceTypes = types,
                            excludedResourceTypes = excludedTypes,
                            includeDomains = includeDomains,
                            excludeDomains = excludeDomains,
                            redirectToken = redirectToken,
                        )
                    )
                } else null
            }

            val sepIdx = rest.indexOfFirst { it == '^' || it == '/' || it == '*' || it == '?' }
            val domainPart = (if (sepIdx >= 0) rest.substring(0, sepIdx) else rest).lowercase()
            if (!DOMAIN_REGEX.matches(domainPart)) return null

            val remainder = if (sepIdx >= 0) {
                val rawRem = rest.substring(sepIdx).trimStart('^')
                normalizePattern(rawRem)
            } else null

            return ParsedRule.Network(
                NetworkFilterRule(
                    isException = isException,
                    isImportant = isImportant,
                    domain = domainPart,
                    pathPattern = remainder,
                    thirdPartyOnly = thirdParty,
                    firstPartyOnly = firstParty,
                    popupOrDocument = popupOrDocument,
                    resourceTypes = types,
                    excludedResourceTypes = excludedTypes,
                    includeDomains = includeDomains,
                    excludeDomains = excludeDomains,
                    redirectToken = redirectToken,
                )
            )
        }

        // Generic URL path/wildcard pattern (require >= 6 literal chars to prevent false positives)
        val cleaned = normalizePattern(body)
        if (cleaned != null) {
            val literalLen = cleaned.count { it != '*' && it != '^' }
            if (literalLen >= 6) {
                return ParsedRule.Network(
                    NetworkFilterRule(
                        isException = isException,
                        isImportant = isImportant,
                        pathPattern = cleaned,
                        thirdPartyOnly = thirdParty,
                        firstPartyOnly = firstParty,
                        popupOrDocument = popupOrDocument,
                        resourceTypes = types,
                        excludedResourceTypes = excludedTypes,
                        includeDomains = includeDomains,
                        excludeDomains = excludeDomains,
                        redirectToken = redirectToken,
                    )
                )
            }
        }

        return null
    }

    private fun normalizePattern(raw: String): String? {
        var s = raw.trim().trim('|').trim('*').lowercase()
        if (s.endsWith("^") && s.length == 1) return null
        if (s.isEmpty()) return null
        // Collapse repeated wildcards ** -> *
        while (s.contains("**")) s = s.replace("**", "*")
        return s.ifEmpty { null }
    }

    private fun parseCosmetic(line: String, sepIdx: Int, isException: Boolean): ParsedRule.Cosmetic? {
        val markerLen = if (isException) 3 else 2
        val domainPart = line.substring(0, sepIdx).trim()
        val selector = line.substring(sepIdx + markerLen).trim()
        if (selector.isEmpty() || selector.length > 260) return null
        // Allow native CSS :has(...) (supported by modern Chromium WebView), block unsafe/procedural tokens
        if (selector.contains('{') || selector.contains('}') ||
            selector.contains(":-abp-") || selector.contains(":has-text(") ||
            selector.contains(":xpath(") || selector.contains(":upward(") ||
            selector.contains(":style(") || selector.contains(":remove(") ||
            selector.contains(":matches-css(")
        ) {
            return null
        }

        val domains = mutableListOf<String>()
        val excluded = mutableListOf<String>()
        if (domainPart.isNotEmpty()) {
            domainPart.split(',').forEach { raw ->
                val d = raw.trim().lowercase()
                if (d.startsWith("~")) {
                    val ex = d.substring(1)
                    if (ex.isNotEmpty()) excluded.add(ex)
                } else if (d.isNotEmpty()) {
                    domains.add(d)
                }
            }
        }
        return ParsedRule.Cosmetic(
            CosmeticRule(
                isException = isException,
                domains = domains,
                excludedDomains = excluded,
                selector = selector,
            )
        )
    }
}
