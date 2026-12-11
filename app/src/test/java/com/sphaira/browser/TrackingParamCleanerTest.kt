package com.sphaira.browser

import com.sphaira.browser.shield.TrackingParamCleaner
import org.junit.Assert.assertEquals
import org.junit.Test

class TrackingParamCleanerTest {

    @Test
    fun stripsTrackingParamsAndPreservesRealQueryAndFragment() {
        val input = "https://example.com/article?id=42&utm_source=twitter&fbclid=abc123&page=2&gclid=xyz#section-3"
        val cleaned = TrackingParamCleaner.clean(input)
        assertEquals("https://example.com/article?id=42&page=2#section-3", cleaned)
    }

    @Test
    fun stripsAllParamsCleanlyWithoutTrailingQuestionMark() {
        val input = "https://example.com/watch?utm_medium=social&igshid=999#top"
        assertEquals("https://example.com/watch#top", TrackingParamCleaner.clean(input))
    }

    @Test
    fun leavesCleanUrlsUntouched() {
        val clean = "https://duckduckgo.com/?q=sphaira+browser&t=h_"
        assertEquals(clean, TrackingParamCleaner.clean(clean))
    }
}
