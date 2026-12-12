package com.sphaira.browser.data

import org.junit.Assert.assertEquals
import org.junit.Test

class AppLanguageManagerTest {

    @Test
    fun normalizeTagMapsLegacyAndRegionalTagsCleanly() {
        assertEquals("", AppLanguageManager.normalizeTag(null))
        assertEquals("", AppLanguageManager.normalizeTag(""))
        assertEquals("id", AppLanguageManager.normalizeTag("in"))
        assertEquals("id", AppLanguageManager.normalizeTag("id-ID"))
        assertEquals("en", AppLanguageManager.normalizeTag("en-US"))
        assertEquals("ja", AppLanguageManager.normalizeTag("ja-JP"))
        assertEquals("zh-CN", AppLanguageManager.normalizeTag("zh-Hans-CN"))
        assertEquals("zh-CN", AppLanguageManager.normalizeTag("zh"))
        assertEquals("es", AppLanguageManager.normalizeTag("es-MX"))
        assertEquals("", AppLanguageManager.normalizeTag("fr-FR"))
    }

    @Test
    fun buildOptionsProvidesSystemDefaultPlusFiveLanguages() {
        val options = AppLanguageManager.buildOptions("Device Language")
        assertEquals(6, options.size)
        assertEquals(listOf("", "en", "id", "ja", "zh-CN", "es"), options.map { it.tag })
        assertEquals("Device Language", options.first().nativeLabel)
    }
}
