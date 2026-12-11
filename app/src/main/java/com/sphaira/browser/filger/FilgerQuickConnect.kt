package com.sphaira.browser.filger

import org.json.JSONObject
import java.util.Base64

/**
 * Parses all 3 official Filger Quick-Connect formats:
 * 1. filger-connect:<base64url-json>
 * 2. raw JSON {"url":"...","token":"...","mount":"...","dir":"..."}
 * 3. https://server|flg_token
 */
object FilgerQuickConnect {
    fun parse(raw: String?): FilgerQuickConnectConfig? {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isEmpty()) return null

        if (trimmed.startsWith("filger-connect:")) {
            val b64 = trimmed.removePrefix("filger-connect:").trim()
            return try {
                val normalized = b64.replace('-', '+').replace('_', '/')
                val padded = when (normalized.length % 4) {
                    2 -> "$normalized=="
                    3 -> "$normalized="
                    else -> normalized
                }
                val json = String(Base64.getDecoder().decode(padded), Charsets.UTF_8)
                parseJson(json)
            } catch (_: Exception) {
                null
            }
        }

        if (trimmed.startsWith("{")) {
            return parseJson(trimmed)
        }

        val pipeIdx = trimmed.indexOf("|flg_")
        if (pipeIdx > 0) {
            val url = normalizeServerUrl(trimmed.substring(0, pipeIdx))
            val token = trimmed.substring(pipeIdx + 1).trim()
            if (url.isNotEmpty() && token.isNotEmpty()) {
                return FilgerQuickConnectConfig(url = url, token = token)
            }
        }
        return null
    }

    fun normalizeServerUrl(raw: String?): String {
        var u = raw?.trim().orEmpty()
        if (u.isEmpty()) return ""
        if (!u.startsWith("http://", ignoreCase = true) && !u.startsWith("https://", ignoreCase = true)) {
            u = "https://$u"
        }
        return u.trimEnd('/')
    }

    private fun parseJson(jsonStr: String): FilgerQuickConnectConfig? {
        return try {
            val obj = JSONObject(jsonStr)
            val url = normalizeServerUrl(obj.optString("url", ""))
            val token = obj.optString("token", "").trim()
            if (url.isEmpty() || token.isEmpty()) return null
            FilgerQuickConnectConfig(
                url = url,
                token = token,
                mount = obj.optString("mount", "").trim(),
                dir = obj.optString("dir", "/").trim().ifEmpty { "/" },
            )
        } catch (_: Exception) {
            null
        }
    }
}
