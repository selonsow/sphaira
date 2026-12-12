package com.sphaira.browser.data

import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat

/**
 * Per-App Language helper supporting System Default + 5 built-in languages
 * via AndroidX AppCompatDelegate (API 26–35) & Android 13+ localeConfig.
 */
object AppLanguageManager {

    data class LanguageOption(
        val tag: String, // "" = system default
        val nativeLabel: String, // shown in native script so users can always recognize their own language
    )

    const val TAG_SYSTEM = ""

    val supportedTags: List<String> = listOf(TAG_SYSTEM, "en", "id", "ja", "zh-CN", "es")

    fun normalizeTag(raw: String?): String {
        val clean = raw?.trim().orEmpty()
        if (clean.isEmpty()) return TAG_SYSTEM
        val lower = clean.lowercase()
        return when {
            lower == "in" || lower == "id" || lower.startsWith("in-") || lower.startsWith("id-") -> "id"
            lower == "ja" || lower.startsWith("ja-") -> "ja"
            lower == "zh" || lower.startsWith("zh-") -> "zh-CN"
            lower == "es" || lower.startsWith("es-") -> "es"
            lower == "en" || lower.startsWith("en-") -> "en"
            else -> TAG_SYSTEM
        }
    }

    fun getCurrentTag(): String {
        val locales = AppCompatDelegate.getApplicationLocales()
        if (locales.isEmpty) return TAG_SYSTEM
        return normalizeTag(locales.toLanguageTags().substringBefore(','))
    }

    fun applyLanguage(tag: String) {
        val normalized = normalizeTag(tag)
        val locales = if (normalized.isEmpty()) {
            LocaleListCompat.getEmptyLocaleList()
        } else {
            LocaleListCompat.forLanguageTags(normalized)
        }
        AppCompatDelegate.setApplicationLocales(locales)
    }

    fun buildOptions(systemLabel: String): List<LanguageOption> = listOf(
        LanguageOption(TAG_SYSTEM, systemLabel),
        LanguageOption("en", "English"),
        LanguageOption("id", "Bahasa Indonesia"),
        LanguageOption("ja", "日本語"),
        LanguageOption("zh-CN", "简体中文"),
        LanguageOption("es", "Español"),
    )
}
