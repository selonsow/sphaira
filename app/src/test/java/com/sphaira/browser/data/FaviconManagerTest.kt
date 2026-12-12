package com.sphaira.browser.data

import com.sphaira.browser.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FaviconManagerTest {

    @Test
    fun builtInBrandIconsMatchDefaultSites() {
        assertEquals(R.drawable.ic_site_duckduckgo, FaviconManager.resolveBuiltInIconRes("https://duckduckgo.com"))
        assertEquals(R.drawable.ic_site_wikipedia, FaviconManager.resolveBuiltInIconRes("https://en.wikipedia.org"))
        assertEquals(R.drawable.ic_site_github, FaviconManager.resolveBuiltInIconRes("https://github.com/furansugg/filger"))
        assertEquals(R.drawable.ic_site_youtube, FaviconManager.resolveBuiltInIconRes("https://m.youtube.com/watch?v=123"))
        assertEquals(R.drawable.ic_site_brave, FaviconManager.resolveBuiltInIconRes("https://search.brave.com"))
        assertEquals(R.drawable.ic_site_adblock, FaviconManager.resolveBuiltInIconRes("https://d3ward.github.io/toolz/adblock"))
        assertEquals(R.drawable.ic_site_dns, FaviconManager.resolveBuiltInIconRes("https://1.1.1.1/help"))
        assertNull(FaviconManager.resolveBuiltInIconRes("https://example.org/news"))
    }

    @Test
    fun extractIconLinksPrioritizesAppleTouchIcon() {
        val html = """
            <html><head>
              <link rel="icon" href="/favicon.png" />
              <link rel="apple-touch-icon" sizes="180x180" href="/icons/apple-touch.png" />
              <link rel="icon" href="/logo.svg" />
            </head></html>
        """.trimIndent()

        val links = FaviconManager.extractIconLinks(html, "https://news.example.com/home")
        assertEquals(2, links.size)
        assertEquals("https://news.example.com/icons/apple-touch.png", links[0])
        assertEquals("https://news.example.com/favicon.png", links[1])
        assertTrue(links.none { it.endsWith(".svg") })
    }
}
