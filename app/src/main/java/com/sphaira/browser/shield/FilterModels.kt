package com.sphaira.browser.shield

enum class ShieldMode(val value: String) {
    STANDARD("standard"),
    AGGRESSIVE("aggressive");

    companion object {
        fun from(raw: String?): ShieldMode = if (raw == AGGRESSIVE.value) AGGRESSIVE else STANDARD
    }
}

enum class ResourceType {
    MAIN_FRAME,
    SCRIPT,
    IMAGE,
    STYLESHEET,
    SUBDOCUMENT,
    XHR,
    FONT,
    MEDIA,
    POPUP,
    OTHER;

    companion object {
        /**
         * High-accuracy resource type classifier leveraging Chromium WebView's Sec-Fetch-Dest
         * header first, then Accept header and URL extension fallback.
         */
        fun infer(
            url: String,
            isMainFrame: Boolean = false,
            headers: Map<String, String> = emptyMap(),
        ): ResourceType {
            if (isMainFrame) return MAIN_FRAME

            val fetchDest = headers.entries.firstOrNull { it.key.equals("Sec-Fetch-Dest", true) }
                ?.value?.lowercase().orEmpty()
            when (fetchDest) {
                "script", "worker", "serviceworker", "sharedworker" -> return SCRIPT
                "image" -> return IMAGE
                "style" -> return STYLESHEET
                "iframe", "frame", "object", "embed" -> return SUBDOCUMENT
                "font" -> return FONT
                "audio", "video", "track" -> return MEDIA
                "empty" -> return XHR
                "document" -> return MAIN_FRAME
            }

            val accept = headers.entries.firstOrNull { it.key.equals("Accept", true) }?.value.orEmpty()
            return inferFromUrl(url, isMainFrame = false, acceptHeader = accept)
        }

        fun inferFromUrl(url: String, isMainFrame: Boolean = false, acceptHeader: String = ""): ResourceType {
            if (isMainFrame) return MAIN_FRAME
            val path = url.substringBefore('?').substringBefore('#').lowercase()
            return when {
                path.endsWith(".js") || path.endsWith(".mjs") -> SCRIPT
                path.endsWith(".css") -> STYLESHEET
                path.endsWith(".png") || path.endsWith(".jpg") || path.endsWith(".jpeg") ||
                    path.endsWith(".gif") || path.endsWith(".webp") || path.endsWith(".svg") ||
                    path.endsWith(".ico") || path.endsWith(".avif") -> IMAGE
                path.endsWith(".woff") || path.endsWith(".woff2") || path.endsWith(".ttf") || path.endsWith(".otf") -> FONT
                path.endsWith(".mp4") || path.endsWith(".m3u8") || path.endsWith(".mpd") ||
                    path.endsWith(".webm") || path.endsWith(".mp3") || path.endsWith(".m4a") -> MEDIA
                acceptHeader.contains("text/css", ignoreCase = true) -> STYLESHEET
                acceptHeader.contains("image/", ignoreCase = true) -> IMAGE
                acceptHeader.contains("text/html", ignoreCase = true) -> SUBDOCUMENT
                acceptHeader.contains("application/json", ignoreCase = true) -> XHR
                else -> OTHER
            }
        }
    }
}

data class NetworkFilterRule(
    val isException: Boolean = false,
    val isImportant: Boolean = false,
    val domain: String? = null,
    val pathPattern: String? = null, // Supports '*' wildcards and '^' separators
    val thirdPartyOnly: Boolean = false,
    val firstPartyOnly: Boolean = false,
    val popupOrDocument: Boolean = false,
    val resourceTypes: Set<ResourceType> = emptySet(),
    val excludedResourceTypes: Set<ResourceType> = emptySet(),
    val includeDomains: Set<String> = emptySet(),
    val excludeDomains: Set<String> = emptySet(),
    val redirectToken: String? = null,
) {
    // Convenience alias kept for binary/test readability
    val pathSubstring: String?
        get() = pathPattern
}

data class CosmeticRule(
    val isException: Boolean = false,
    val domains: List<String> = emptyList(), // empty => global selector
    val excludedDomains: List<String> = emptyList(),
    val selector: String,
)

sealed class ParsedRule {
    data class Network(val rule: NetworkFilterRule) : ParsedRule()
    data class Cosmetic(val rule: CosmeticRule) : ParsedRule()
}
