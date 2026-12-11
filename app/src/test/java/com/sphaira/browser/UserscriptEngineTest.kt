package com.sphaira.browser

import com.sphaira.browser.data.UserscriptItem
import com.sphaira.browser.features.UserscriptEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UserscriptEngineTest {

    @Test
    fun parsesHeaderAndEvaluatesMatchExcludeRules() {
        val src = """
            // ==UserScript==
            // @name         Clean News
            // @description  Removes sticky headers
            // @match        https://*.example.com/*
            // @exclude      https://admin.example.com/*
            // @run-at       document-start
            // ==/UserScript==
            console.log('ok');
        """.trimIndent()

        val parsed = UserscriptEngine.parseMetadata(src)
        assertEquals("Clean News", parsed.name)
        assertEquals("Removes sticky headers", parsed.description)
        assertEquals("document-start", parsed.runAt)
        assertEquals(listOf("https://*.example.com/*"), parsed.matchPatterns)
        assertEquals(listOf("https://admin.example.com/*"), parsed.excludePatterns)

        val item = UserscriptItem(
            name = parsed.name,
            matchPatterns = parsed.matchPatterns.joinToString("\n"),
            excludePatterns = parsed.excludePatterns.joinToString("\n"),
            runAt = parsed.runAt,
            code = parsed.code,
            enabled = true,
        )

        assertTrue(UserscriptEngine.matchesUrl(item, "https://news.example.com/story/1"))
        assertFalse(UserscriptEngine.matchesUrl(item, "https://admin.example.com/panel"))
        assertFalse(UserscriptEngine.matchesUrl(item, "https://other.org/"))
        assertFalse(UserscriptEngine.matchesUrl(item.copy(enabled = false), "https://news.example.com/story/1"))
    }
}
