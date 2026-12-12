package com.sphaira.browser

import com.sphaira.browser.browser.UrlUtils
import com.sphaira.browser.data.SearchEngine
import org.junit.Assert.assertEquals
import org.junit.Test

class UrlUtilsTest {

    @Test
    fun resolvesDomainsIpLocalhostAndSearchQueries() {
        assertEquals(
            "https://github.com/furansugg/filger",
            UrlUtils.resolveOmniboxInput("github.com/furansugg/filger", SearchEngine.DUCKDUCKGO, preferHttps = true),
        )
        assertEquals(
            "http://localhost:8080/api",
            UrlUtils.resolveOmniboxInput("localhost:8080/api", SearchEngine.DUCKDUCKGO, preferHttps = true),
        )
        assertEquals(
            "http://192.168.1.10:3000",
            UrlUtils.resolveOmniboxInput("192.168.1.10:3000", SearchEngine.DUCKDUCKGO, preferHttps = true),
        )
        assertEquals(
            "https://duckduckgo.com/?q=sphaira+browser",
            UrlUtils.resolveOmniboxInput("sphaira browser", SearchEngine.DUCKDUCKGO, preferHttps = true),
        )
    }

    @Test
    fun upgradesRemoteHttpToHttpsButSkipsLocalHosts() {
        assertEquals("https://example.com/a", UrlUtils.upgradeToHttpsIfAllowed("http://example.com/a", httpsOnly = true))
        assertEquals("http://127.0.0.1:8080/a", UrlUtils.upgradeToHttpsIfAllowed("http://127.0.0.1:8080/a", httpsOnly = true))
        assertEquals("http://192.168.0.5/a", UrlUtils.upgradeToHttpsIfAllowed("http://192.168.0.5/a", httpsOnly = true))
        assertEquals("http://example.com/a", UrlUtils.upgradeToHttpsIfAllowed("http://example.com/a", httpsOnly = false))
    }

    @Test
    fun formatsBytesAndDuration() {
        assertEquals("512 B", UrlUtils.formatBytes(512))
        assertEquals("1.5 MB", UrlUtils.formatBytes(1_572_864))
        assertEquals("03:45", UrlUtils.formatDuration(225))
        assertEquals("1:01:05", UrlUtils.formatDuration(3665))
    }

    @Test
    fun transformsMobileAndDesktopUrlsCleanly() {
        assertEquals(
            "https://www.youtube.com/watch?v=abc&app=desktop",
            UrlUtils.toDesktopUrl("https://m.youtube.com/watch?v=abc"),
        )
        assertEquals(
            "https://id.wikipedia.org/wiki/Indonesia",
            UrlUtils.toDesktopUrl("https://id.m.wikipedia.org/wiki/Indonesia"),
        )
        assertEquals(
            "https://www.tokopedia.com/search?q=hp",
            UrlUtils.toDesktopUrl("https://m.tokopedia.com/search?q=hp"),
        )
        assertEquals(
            "https://www.youtube.com/watch?v=abc",
            UrlUtils.toMobileUrl("https://www.youtube.com/watch?v=abc&app=desktop"),
        )
    }
}
