package com.sphaira.browser.features

import com.sphaira.browser.data.UserscriptItem

/**
 * Parses Greasemonkey/Tampermonkey ==UserScript== headers and evaluates @match/@include/@exclude patterns.
 */
object UserscriptEngine {
    data class ParsedUserscript(
        val name: String,
        val description: String,
        val matchPatterns: List<String>,
        val excludePatterns: List<String>,
        val runAt: String,
        val code: String,
    )

    fun parseMetadata(sourceCode: String, fallbackName: String = "Userscript"): ParsedUserscript {
        var name = fallbackName
        var desc = ""
        var runAt = "document-end"
        val matches = mutableListOf<String>()
        val excludes = mutableListOf<String>()

        var inHeader = false
        for (raw in sourceCode.lineSequence()) {
            val line = raw.trim()
            if (line.contains("==UserScript==")) {
                inHeader = true
                continue
            }
            if (line.contains("==/UserScript==")) {
                break
            }
            if (!inHeader) continue
            val m = Regex("^//\\s*@([\\w-]+)\\s+(.+)$").find(line) ?: continue
            val key = m.groupValues[1].lowercase()
            val value = m.groupValues[2].trim()
            when (key) {
                "name" -> name = value
                "description" -> desc = value
                "match", "include" -> matches.add(value)
                "exclude" -> excludes.add(value)
                "run-at" -> runAt = if (value.equals("document-start", true)) "document-start" else "document-end"
            }
        }
        if (matches.isEmpty()) matches.add("*://*/*")
        return ParsedUserscript(
            name = name,
            description = desc,
            matchPatterns = matches,
            excludePatterns = excludes,
            runAt = runAt,
            code = sourceCode,
        )
    }

    fun matchesUrl(script: UserscriptItem, url: String): Boolean {
        if (!script.enabled || url.isBlank()) return false
        val excludes = script.excludePatterns.split('\n', ',').map { it.trim() }.filter { it.isNotEmpty() }
        if (excludes.any { wildcardMatch(it, url) }) return false

        val matches = script.matchPatterns.split('\n', ',').map { it.trim() }.filter { it.isNotEmpty() }
        if (matches.isEmpty()) return false
        return matches.any { wildcardMatch(it, url) }
    }

    fun wildcardMatch(pattern: String, url: String): Boolean {
        if (pattern == "*" || pattern == "*://*/*") return true
        val escaped = buildString {
            append('^')
            for (ch in pattern) {
                when (ch) {
                    '*' -> append(".*")
                    '?' -> append("\\?")
                    '.', '+', '(', ')', '[', ']', '{', '}', '^', '$', '|', '\\' -> append('\\').append(ch)
                    else -> append(ch)
                }
            }
            append('$')
        }
        return runCatching { Regex(escaped, RegexOption.IGNORE_CASE).matches(url) }.getOrDefault(false)
    }
}
