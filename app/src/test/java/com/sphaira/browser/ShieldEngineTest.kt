package com.sphaira.browser

import com.sphaira.browser.data.CustomCosmeticRule
import com.sphaira.browser.shield.ResourceType
import com.sphaira.browser.shield.ShieldEngine
import com.sphaira.browser.shield.ShieldMode
import com.sphaira.browser.shield.ShieldSurrogates
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class ShieldEngineTest {

    @Test
    fun blocksTrackersWildcardsPopupsAndRespectsExceptions() {
        val engine = ShieldEngine()
        val rules = listOf(
            "||doubleclick.net^",
            "||analytics.example.com^\$third-party,script",
            "@@||allowed.doubleclick.net^",
            "||evil-override.doubleclick.net^\$important",
            "||popads.net^\$popup",
            "||/adserver/banner",
            "/banners/*_ads_banner*",
            "~exempt.org##.global-ad-banner",
            "news.id##.floating-promo",
            "news.id#@#.global-ad-banner",
        )
        val count = engine.loadFromLineSequences(listOf(rules.asSequence()))
        assertTrue(count >= 9)

        // Blocked subdomain via O(k) reversed-label DomainTrie
        assertTrue(
            engine.shouldBlock(
                requestUrl = "https://pubads.g.doubleclick.net/gampad/ads",
                pageUrl = "https://news.id/article/1",
                resourceType = ResourceType.SCRIPT,
            )
        )

        // Exception overrides parent domain block, while $important overrides exception
        assertFalse(
            engine.shouldBlock(
                requestUrl = "https://allowed.doubleclick.net/ok.js",
                pageUrl = "https://news.id/article/1",
                resourceType = ResourceType.SCRIPT,
            )
        )
        assertTrue(
            engine.shouldBlock(
                requestUrl = "https://evil-override.doubleclick.net/bad.js",
                pageUrl = "https://news.id/article/1",
                resourceType = ResourceType.SCRIPT,
            )
        )

        // Wildcard path pattern
        assertTrue(
            engine.shouldBlock(
                requestUrl = "https://site.test/banners/pr_advertising_ads_banner.png",
                pageUrl = "https://site.test/",
                resourceType = ResourceType.IMAGE,
            )
        )

        // Popup / redirect navigation guard blocks ad-domain redirects
        assertTrue(
            engine.shouldBlockNavigation(
                targetUrl = "https://go.popads.net/popunder?id=123",
                currentPageUrl = "https://streaming.example/",
            )
        )
        assertFalse(
            engine.shouldBlockNavigation(
                targetUrl = "https://streaming.example/episode-2",
                currentPageUrl = "https://streaming.example/episode-1",
            )
        )

        // Aggressive mode blocks heuristic ad subdomains & tracker paths
        assertTrue(
            engine.shouldBlock(
                requestUrl = "https://ads2.unknown-network.xyz/banner.js",
                pageUrl = "https://clean-blog.org/",
                resourceType = ResourceType.SCRIPT,
                mode = ShieldMode.AGGRESSIVE,
            )
        )

        // Cosmetic CSS respects ~excluded domains, domain rules, exceptions, and Element Picker
        val cssNews = engine.getCosmeticCssForHost(
            host = "m.news.id",
            customRules = listOf(CustomCosmeticRule(host = "news.id", selector = "#annoying-popup")),
        )
        assertTrue(cssNews.contains(".floating-promo"))
        assertTrue(cssNews.contains("#annoying-popup"))
        assertFalse(cssNews.contains(".global-ad-banner"))

        val cssExempt = engine.getCosmeticCssForHost("exempt.org")
        assertFalse(cssExempt.contains(".global-ad-banner"))
    }

    @Test
    fun offlineCorePackBlocksAllElevenAdblockTesterVectors() {
        val coreAds = File("src/main/assets/filters/core_ads_trackers.txt")
        val coreCosmetic = File("src/main/assets/filters/core_cosmetic.txt")
        assertTrue("Expected core_ads_trackers.txt to exist", coreAds.isFile)
        assertTrue("Expected core_cosmetic.txt to exist", coreCosmetic.isFile)

        val engine = ShieldEngine()
        val loaded = engine.loadFromLineSequences(
            listOf(coreAds.readLines().asSequence(), coreCosmetic.readLines().asSequence())
        )
        assertTrue("Expected >350 offline rules loaded, got $loaded", loaded > 350)

        val page = "https://adblock-tester.com/"
        val mustBlock = listOf(
            "https://ymatuhin.ru/ads/ads.js" to ResourceType.SCRIPT,
            "https://pagead2.googlesyndication.com/pagead/js/adsbygoogle.js" to ResourceType.SCRIPT,
            "https://an.yandex.ru/system/context.js" to ResourceType.SCRIPT,
            "https://www.googletagmanager.com/gtag/js?id=G-EPK7X69JWC" to ResourceType.SCRIPT,
            "https://static.hotjar.com/c/hotjar-1639117.js?sv=6" to ResourceType.SCRIPT,
            "https://mc.yandex.ru/metrika/tag.js" to ResourceType.SCRIPT,
            "https://mc.yandex.ru/watch/70659823" to ResourceType.IMAGE,
            "https://adblock-tester.com/banners/pr_advertising_ads_banner.swf?v=1" to ResourceType.OTHER,
            "https://adblock-tester.com/banners/pr_advertising_ads_banner.gif" to ResourceType.IMAGE,
            "https://adblock-tester.com/banners/pr_advertising_ads_banner.png" to ResourceType.IMAGE,
            "https://browser.sentry-cdn.com/7.81.1/bundle.tracing.replay.min.js" to ResourceType.SCRIPT,
            "https://js.sentry-cdn.com/98eefed2636036c3bdb8377b11ff28fe.min.js" to ResourceType.SCRIPT,
            "https://d2wy8f7a9ursnm.cloudfront.net/v4/bugsnag.min.js" to ResourceType.SCRIPT,
        )
        for ((url, type) in mustBlock) {
            assertTrue("Expected offline core pack to block $url", engine.shouldBlock(url, page, type))
        }

        // Legitimate first-party app script/style on adblock-tester.com must NOT be blocked
        assertFalse(engine.shouldBlock("https://adblock-tester.com/src.cd761dad.js", page, ResourceType.SCRIPT))
        assertFalse(engine.shouldBlock("https://adblock-tester.com/logo.c41e6f93.svg", page, ResourceType.IMAGE))

        // Verify cosmetic CSS hides ad blocks & obsolete Flash boxes
        val css = engine.getCosmeticCssForHost("adblock-tester.com")
        assertTrue(css.contains("[data-ads]"))
        assertTrue(css.contains("ins.adsbygoogle"))
        assertTrue(css.contains("[id^=\"yandex_rtb_\"]"))
        assertTrue(css.contains("application/x-shockwave-flash"))
        assertTrue(css.contains(".adsbox"))
        assertTrue(css.contains(".textads"))

        // Verify turtlecute.org & superadblocktest.com cross-category probes (Ads, Analytics, OEM, Social, Fingerprinting, Affiliates)
        val turtleAndSuperProbes = listOf(
            "https://adblock.turtlecute.org/js/widget/ads.js" to "https://adblock.turtlecute.org/",
            "https://adblock.turtlecute.org/js/pagead.js" to "https://adblock.turtlecute.org/",
            "https://adtago.s3.amazonaws.com/" to "https://superadblocktest.com/",
            "https://api.ad.xiaomi.com/" to "https://superadblocktest.com/",
            "https://samsungads.com/" to "https://superadblocktest.com/",
            "https://metrics.data.hicloud.com/" to "https://superadblocktest.com/",
            "https://iadsdk.apple.com/" to "https://superadblocktest.com/",
            "https://adsfs.oppomobile.com/" to "https://superadblocktest.com/",
            "https://bdapi-ads.realmemobile.com/" to "https://superadblocktest.com/",
            "https://fingerprintjs.com/" to "https://superadblocktest.com/",
            "https://static.cloudflareinsights.com/" to "https://superadblocktest.com/",
            "https://telemetry.microsoft.com/" to "https://superadblocktest.com/",
            "https://log.byteoversea.com/" to "https://superadblocktest.com/",
            "https://pixel.quora.com/" to "https://superadblocktest.com/",
            "https://click.linksynergy.com/" to "https://superadblocktest.com/",
            "https://s.youtube.com/api/stats/ads" to "https://superadblocktest.com/",
            "https://graph.facebook.com/tr" to "https://superadblocktest.com/",
        )
        for ((url, refPage) in turtleAndSuperProbes) {
            assertTrue("Expected offline core pack to block $url", engine.shouldBlock(url, refPage, ResourceType.XHR))
        }

        // First-party sites must NOT break (e.g. YouTube/Facebook/Instagram own APIs on their own origin)
        assertFalse(engine.shouldBlock("https://s.youtube.com/api/stats/watchtime", "https://m.youtube.com/watch?v=1", ResourceType.XHR))
        assertFalse(engine.shouldBlock("https://graph.facebook.com/v18.0/me", "https://m.facebook.com/", ResourceType.XHR))
        assertFalse(engine.shouldBlock("https://i.instagram.com/api/v1/feed/", "https://www.instagram.com/", ResourceType.XHR))
    }

    @Test
    fun resourceTypeInfersFromSecFetchDestAndSurrogatesBehaveProperly() {
        assertEquals(
            ResourceType.SCRIPT,
            ResourceType.infer("https://example.com/bundle", headers = mapOf("Sec-Fetch-Dest" to "script")),
        )
        assertEquals(
            ResourceType.SUBDOCUMENT,
            ResourceType.infer("https://example.com/embed", headers = mapOf("Sec-Fetch-Dest" to "iframe")),
        )

        // Default blocked response must be HTTP 403 + 0 bytes (triggers onerror cleanly)
        val hardBlock = ShieldSurrogates.resolvePayload("https://js.sentry-cdn.com/x.js", ResourceType.SCRIPT)
        assertEquals(403, hardBlock.statusCode)
        assertEquals(0, hardBlock.body.size)

        // Google IMA3 must return 200 OK JS stub so video players never stall
        val imaStub = ShieldSurrogates.resolvePayload(
            "https://imasdk.googleapis.com/js/sdkloader/ima3.js",
            ResourceType.SCRIPT,
        )
        assertEquals(200, imaStub.statusCode)
        assertTrue(String(imaStub.body).contains("AdDisplayContainer"))
    }

    @Test
    fun handlesFiftyThousandRulesQuickly() {
        val engine = ShieldEngine()
        val domainRules = (1..45_000).asSequence().map { "||tracker$it.adnet$it.example^" }
        val pathRules = (1..5_000).asSequence().map { "/promo_slot_$it/*.js" }
        engine.loadFromLineSequences(listOf(domainRules, pathRules))

        val t0 = System.nanoTime()
        repeat(1_000) { i ->
            engine.shouldBlock(
                requestUrl = "https://sub.tracker${(i % 200) + 1}.adnet${(i % 200) + 1}.example/p.js",
                pageUrl = "https://clean-news.org/",
                resourceType = ResourceType.SCRIPT,
            )
        }
        val elapsedMs = (System.nanoTime() - t0) / 1_000_000L
        assertTrue("Expected fast 50k-rule lookup (<350ms), took ${elapsedMs}ms", elapsedMs < 350L)
    }
}
