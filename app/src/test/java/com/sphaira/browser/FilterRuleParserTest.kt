package com.sphaira.browser

import com.sphaira.browser.shield.FilterRuleParser
import com.sphaira.browser.shield.ParsedRule
import com.sphaira.browser.shield.ResourceType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FilterRuleParserTest {

    @Test
    fun ignoresCommentsAndMetadata() {
        assertNull(FilterRuleParser.parseLine(""))
        assertNull(FilterRuleParser.parseLine("! EasyList comment"))
        assertNull(FilterRuleParser.parseLine("[Adblock Plus 2.0]"))
        assertNull(FilterRuleParser.parseLine("# hosts comment"))
        assertNull(FilterRuleParser.parseLine("example.com##+js(abort-on-property-read, ad)"))
    }

    @Test
    fun parsesHostsFormatAndPlainDomains() {
        val h1 = FilterRuleParser.parseLine("0.0.0.0 ads.doubleclick.net") as ParsedRule.Network
        assertEquals("ads.doubleclick.net", h1.rule.domain)
        assertFalse(h1.rule.isException)

        val h2 = FilterRuleParser.parseLine("127.0.0.1 tracker.example.org # inline") as ParsedRule.Network
        assertEquals("tracker.example.org", h2.rule.domain)

        assertNull(FilterRuleParser.parseLine("127.0.0.1 localhost"))

        val plain = FilterRuleParser.parseLine("telemetry.adnet.io") as ParsedRule.Network
        assertEquals("telemetry.adnet.io", plain.rule.domain)
    }

    @Test
    fun parsesAbpWildcardsNegatedTypesPopupImportantAndRedirect() {
        val rule = FilterRuleParser.parseLine("||doubleclick.net/pagead/*.js^\$third-party,script,~image,important,domain=news.com|~exempt.com") as ParsedRule.Network
        assertEquals("doubleclick.net", rule.rule.domain)
        assertEquals("/pagead/*.js^", rule.rule.pathPattern)
        assertTrue(rule.rule.thirdPartyOnly)
        assertTrue(rule.rule.isImportant)
        assertTrue(ResourceType.SCRIPT in rule.rule.resourceTypes)
        assertTrue(ResourceType.IMAGE in rule.rule.excludedResourceTypes)
        assertTrue("news.com" in rule.rule.includeDomains)
        assertTrue("exempt.com" in rule.rule.excludeDomains)

        val popup = FilterRuleParser.parseLine("||popads.net^\$popup") as ParsedRule.Network
        assertTrue(popup.rule.popupOrDocument)
        assertTrue(ResourceType.POPUP in popup.rule.resourceTypes)

        val redir = FilterRuleParser.parseLine("||imasdk.googleapis.com/js/sdkloader/ima3.js^\$redirect=google-ima3") as ParsedRule.Network
        assertEquals("google-ima3", redir.rule.redirectToken)

        val exc = FilterRuleParser.parseLine("@@||cdn.safe-site.com^\$first-party") as ParsedRule.Network
        assertTrue(exc.rule.isException)
        assertTrue(exc.rule.firstPartyOnly)
        assertEquals("cdn.safe-site.com", exc.rule.domain)
    }

    @Test
    fun parsesCosmeticRulesIncludingNativeHasAndExclusions() {
        val global = FilterRuleParser.parseLine("##.sponsored-banner") as ParsedRule.Cosmetic
        assertFalse(global.rule.isException)
        assertTrue(global.rule.domains.isEmpty())
        assertEquals(".sponsored-banner", global.rule.selector)

        val domainSpecific = FilterRuleParser.parseLine("example.com,~safe.example.com##div#ad-slot") as ParsedRule.Cosmetic
        assertEquals(listOf("example.com"), domainSpecific.rule.domains)
        assertEquals(listOf("safe.example.com"), domainSpecific.rule.excludedDomains)

        // Native Chromium CSS :has() must now be supported!
        val modernHas = FilterRuleParser.parseLine("youtube.com##ytm-item-section-renderer:has(ytm-ad-slot-renderer)") as ParsedRule.Cosmetic
        assertNotNull(modernHas)
        assertEquals("ytm-item-section-renderer:has(ytm-ad-slot-renderer)", modernHas.rule.selector)

        val exc = FilterRuleParser.parseLine("example.com#@#.sponsored-banner") as ParsedRule.Cosmetic
        assertTrue(exc.rule.isException)

        // Non-CSS procedural / brace-injection selectors must still be skipped safely
        assertNull(FilterRuleParser.parseLine("##div:has-text(Sponsored)"))
        assertNull(FilterRuleParser.parseLine("##.ad{background:url(x)}"))
    }
}
