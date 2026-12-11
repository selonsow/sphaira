package com.sphaira.browser.shield

/**
 * Memory-compact reversed-label Domain Trie for O(label_count) ad/tracker domain lookups.
 * Supports fast wildcard '*' and ABP separator '^' pattern matching + $important precedence.
 */
class DomainTrie {
    private class Node {
        var children: HashMap<String, Node>? = null
        var simpleBlock: Boolean = false
        var simpleImportantBlock: Boolean = false
        var simpleException: Boolean = false
        var simplePopupBlock: Boolean = false
        var rules: MutableList<NetworkFilterRule>? = null
    }

    private val root = Node()
    var ruleCount: Int = 0
        private set

    fun insert(domain: String, rule: NetworkFilterRule) {
        val clean = domain.trim().lowercase().trimEnd('.')
        if (clean.isEmpty()) return
        val labels = clean.split('.')
        var curr = root
        for (i in labels.size - 1 downTo 0) {
            val part = labels[i]
            if (part.isEmpty()) continue
            val map = curr.children ?: HashMap<String, Node>(2).also { curr.children = it }
            curr = map.getOrPut(part) { Node() }
        }
        ruleCount++

        val isSimple = rule.pathPattern == null &&
            !rule.thirdPartyOnly &&
            !rule.firstPartyOnly &&
            rule.resourceTypes.isEmpty() &&
            rule.excludedResourceTypes.isEmpty() &&
            rule.includeDomains.isEmpty() &&
            rule.excludeDomains.isEmpty() &&
            rule.redirectToken == null

        if (isSimple) {
            if (rule.isException) {
                curr.simpleException = true
            } else {
                curr.simpleBlock = true
                if (rule.isImportant) curr.simpleImportantBlock = true
                if (rule.popupOrDocument) curr.simplePopupBlock = true
            }
        } else {
            val list = curr.rules ?: ArrayList<NetworkFilterRule>(1).also { curr.rules = it }
            list.add(rule)
        }
    }

    /**
     * Evaluates host & parent domains against the trie.
     * Returns:
     *   1  => explicitly allowed (exception @@, unless overridden by $important)
     *  -1  => blocked
     *   0  => no match
     */
    fun match(
        requestHost: String,
        fullUrlLower: String,
        pageHost: String,
        isThirdParty: Boolean,
        resourceType: ResourceType,
    ): Int {
        if (requestHost.isEmpty()) return 0
        var curr = root
        var end = requestHost.length
        var blocked = false
        var allowed = false

        while (end > 0) {
            val dotIdx = requestHost.lastIndexOf('.', end - 1)
            val label = requestHost.substring(dotIdx + 1, end)
            val next = curr.children?.get(label) ?: break
            curr = next

            if (curr.simpleImportantBlock) return -1
            if (curr.simpleException) allowed = true
            if (curr.simpleBlock) {
                if (resourceType != ResourceType.MAIN_FRAME || curr.simplePopupBlock) {
                    blocked = true
                }
            }

            val extra = curr.rules
            if (extra != null) {
                for (i in 0 until extra.size) {
                    val r = extra[i]
                    if (matchesRule(r, fullUrlLower, pageHost, isThirdParty, resourceType)) {
                        if (r.isImportant && !r.isException) return -1
                        if (r.isException) allowed = true else blocked = true
                    }
                }
            }

            if (dotIdx <= 0) break
            end = dotIdx
        }

        if (allowed) return 1
        return if (blocked) -1 else 0
    }

    /**
     * Fast domain-only check for DNS / navigation popup blocking.
     */
    fun isSimpleBlockedDomain(host: String, requirePopupFlag: Boolean = false): Boolean {
        if (host.isEmpty()) return false
        var curr = root
        var end = host.length
        var blocked = false
        while (end > 0) {
            val dotIdx = host.lastIndexOf('.', end - 1)
            val label = host.substring(dotIdx + 1, end)
            val next = curr.children?.get(label) ?: break
            curr = next
            if (curr.simpleImportantBlock) return true
            if (curr.simpleException) return false
            if (requirePopupFlag) {
                if (curr.simplePopupBlock) blocked = true
            } else if (curr.simpleBlock) {
                blocked = true
            }
            if (dotIdx <= 0) break
            end = dotIdx
        }
        return blocked
    }

    companion object {
        fun matchesRule(
            rule: NetworkFilterRule,
            fullUrlLower: String,
            pageHost: String,
            isThirdParty: Boolean,
            resourceType: ResourceType,
        ): Boolean {
            if (resourceType == ResourceType.MAIN_FRAME && !rule.popupOrDocument && !rule.isException) {
                return false
            }
            if (rule.thirdPartyOnly && !isThirdParty) return false
            if (rule.firstPartyOnly && isThirdParty) return false
            if (rule.resourceTypes.isNotEmpty()) {
                // Allow POPUP rules to match MAIN_FRAME navigation redirects as well
                val matchesPopupNav = resourceType == ResourceType.MAIN_FRAME &&
                    ResourceType.POPUP in rule.resourceTypes
                if (resourceType !in rule.resourceTypes && !matchesPopupNav) return false
            }
            if (rule.excludedResourceTypes.isNotEmpty() && resourceType in rule.excludedResourceTypes) {
                return false
            }
            if (rule.pathPattern != null && !matchesWildcardPattern(fullUrlLower, rule.pathPattern)) {
                return false
            }
            if (rule.includeDomains.isNotEmpty()) {
                if (pageHost.isEmpty() || !matchesAnyDomain(pageHost, rule.includeDomains)) return false
            }
            if (rule.excludeDomains.isNotEmpty() && pageHost.isNotEmpty()) {
                if (matchesAnyDomain(pageHost, rule.excludeDomains)) return false
            }
            return true
        }

        /**
         * Linear-time AdBlock wildcard '*' & separator '^' matcher (immune to regex ReDoS).
         */
        fun matchesWildcardPattern(text: String, pattern: String): Boolean {
            if (!pattern.contains('*') && !pattern.contains('^')) {
                return text.contains(pattern)
            }
            val segments = pattern.split('*').filter { it.isNotEmpty() }
            if (segments.isEmpty()) return true
            var searchFrom = 0
            for (seg in segments) {
                val found = indexOfSegmentWithCaret(text, seg, searchFrom)
                if (found < 0) return false
                searchFrom = found + seg.length
            }
            return true
        }

        private fun indexOfSegmentWithCaret(text: String, seg: String, startOffset: Int): Int {
            if (!seg.contains('^')) {
                return text.indexOf(seg, startOffset)
            }
            val maxStart = text.length - seg.length
            for (i in startOffset..maxStart) {
                var ok = true
                for (j in 0 until seg.length) {
                    val pc = seg[j]
                    val tc = text[i + j]
                    if (pc == '^') {
                        if (!isSeparatorChar(tc)) {
                            ok = false
                            break
                        }
                    } else if (pc != tc) {
                        ok = false
                        break
                    }
                }
                if (ok) return i
            }
            // Handle trailing '^' matching end of string
            if (seg.endsWith('^')) {
                val prefix = seg.dropLast(1)
                if (text.length >= startOffset + prefix.length &&
                    text.endsWith(prefix) &&
                    indexOfSegmentWithCaret(text, prefix, text.length - prefix.length) >= startOffset
                ) {
                    return text.length - prefix.length
                }
            }
            return -1
        }

        private fun isSeparatorChar(c: Char): Boolean {
            return !(c in 'a'..'z' || c in '0'..'9' || c == '_' || c == '-' || c == '.' || c == '%')
        }

        fun matchesAnyDomain(host: String, set: Set<String>): Boolean {
            for (d in set) {
                if (host == d || host.endsWith(".$d")) return true
            }
            return false
        }
    }
}
