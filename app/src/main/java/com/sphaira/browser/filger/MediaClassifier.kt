package com.sphaira.browser.filger

import java.net.URI
import java.net.URLDecoder

/**
 * Native Kotlin port of furansugg/filger/extension/src/background.js media & subtitle classifier.
 */
object MediaClassifier {
    private val YTDLP_FRIENDLY_HOSTS = listOf(
        "youtube.com", "youtu.be", "music.youtube.com",
        "bilibili.com", "bilibili.tv",
        "tiktok.com", "twitter.com", "x.com",
        "vimeo.com", "twitch.tv", "dailymotion.com",
        "facebook.com", "fb.watch", "instagram.com",
        "reddit.com", "soundcloud.com", "nicovideo.jp",
        "rumble.com", "odysee.com", "kick.com",
    )

    private val VIDEO_EXTS = setOf("mp4", "mkv", "webm", "mov", "m4v", "flv", "avi", "ogv", "ts")
    private val AUDIO_EXTS = setOf("mp3", "m4a", "flac", "ogg", "opus", "aac", "wav")
    private val SUB_EXTS = setOf("ass", "ssa", "vtt", "srt")
    private val SEGMENT_EXTS = setOf("m4s", "m4f", "cmfv", "cmfa", "f4f", "chk", "key")

    private val GENERIC_STEMS = setOf(
        "master", "index", "playlist", "manifest", "stream", "video", "media",
        "play", "chunklist", "prog_index", "dash", "hls", "main", "source",
        "file", "download", "get", "watch", "embed", "player", "v", "s",
    )

    private val KNOWN_LANGS = listOf(
        "indonesian" to "id", "bahasa" to "id", "indo" to "id", "ind" to "id", "id" to "id",
        "english" to "en", "eng" to "en", "en" to "en",
        "japanese" to "ja", "jpn" to "ja", "jap" to "ja", "ja" to "ja",
        "chinese" to "zh", "zho" to "zh", "chi" to "zh", "zh" to "zh",
        "korean" to "ko", "kor" to "ko", "ko" to "ko",
        "malay" to "ms", "msa" to "ms", "may" to "ms", "ms" to "ms",
        "spanish" to "es", "spa" to "es", "es" to "es",
        "french" to "fr", "fra" to "fr", "fre" to "fr", "fr" to "fr",
        "german" to "de", "deu" to "de", "ger" to "de", "de" to "de",
        "arabic" to "ar", "ara" to "ar", "ar" to "ar",
        "portuguese" to "pt", "por" to "pt", "pt" to "pt",
        "russian" to "ru", "rus" to "ru", "ru" to "ru",
        "vietnamese" to "vi", "vie" to "vi", "vi" to "vi",
        "thai" to "th", "tha" to "th", "th" to "th",
    )

    private val QUALITY_RE = Regex("(?:^|[^0-9a-z])(2160p|1440p|1080p|720p|540p|480p|360p|240p|4k|uhd|fhd|hd)(?:[^0-9a-z]|$)", RegexOption.IGNORE_CASE)
    private val DIM_RE = Regex("(?:^|[^0-9])(3840x2160|2560x1440|1920x1080|1280x720|854x480|640x360)(?:[^0-9]|$)", RegexOption.IGNORE_CASE)
    private val STORYBOARD_RE = Regex("(thumb|thumbnail|storyboard|sprite|trickplay|preview|bif|seek|chapters?)", RegexOption.IGNORE_CASE)
    private val CHUNK_PATH_RE = Regex("(^|[/_\\-.])(init|seg|segment|chunk|frag|fragment|part)[_\\-.]?\\d*\\.(mp4|m4v|m4a|webm)$", RegexOption.IGNORE_CASE)
    private val MASTER_RE = Regex("master|index|manifest|main|playlist", RegexOption.IGNORE_CASE)
    private val TITLE_SUFFIX_RE = Regex("\\s*[-|–—]\\s*(Watch Online|Streaming|YouTube|Bilibili|Episode|Sub Indo|Anime).*$", RegexOption.IGNORE_CASE)

    data class ClassifiedMedia(
        val category: String,
        val format: String,
        val ext: String,
        val mime: String,
        val size: Long,
        val filename: String,
        val lang: String,
        val quality: String,
        val engine: String,
    )

    fun isYtdlpFriendlyHost(rawUrl: String?): Boolean {
        if (rawUrl.isNullOrBlank()) return false
        val host = runCatching { URI(rawUrl).host?.lowercase().orEmpty() }.getOrDefault("")
        if (host.isEmpty()) return false
        return YTDLP_FRIENDLY_HOSTS.any { h -> host == h || host.endsWith(".$h") }
    }

    fun isFilgerOwnUrl(rawUrl: String?, filgerServerUrl: String?): Boolean {
        if (rawUrl.isNullOrBlank() || filgerServerUrl.isNullOrBlank()) return false
        return try {
            val u1 = URI(rawUrl)
            val u2 = URI(FilgerQuickConnect.normalizeServerUrl(filgerServerUrl))
            u1.scheme.equals(u2.scheme, true) &&
                u1.host.equals(u2.host, true) &&
                effectivePort(u1) == effectivePort(u2)
        } catch (_: Exception) {
            false
        }
    }

    private fun effectivePort(uri: URI): Int {
        if (uri.port > 0) return uri.port
        return if (uri.scheme.equals("https", true)) 443 else 80
    }

    fun classify(
        rawUrl: String,
        contentType: String = "",
        contentLength: Long = 0L,
        contentRange: String = "",
        contentDisposition: String = "",
        filterSegments: Boolean = true,
        filgerServerUrl: String = "",
    ): ClassifiedMedia? {
        if (!rawUrl.startsWith("http://", true) && !rawUrl.startsWith("https://", true)) return null
        if (isFilgerOwnUrl(rawUrl, filgerServerUrl)) return null

        val uri = try {
            URI(rawUrl)
        } catch (_: Exception) {
            return null
        }

        val mime = contentType.lowercase().substringBefore(';').trim()
        var size = contentLength
        if (contentRange.isNotBlank()) {
            val total = Regex("/(\\d+)$").find(contentRange)?.groupValues?.get(1)?.toLongOrNull() ?: 0L
            if (total > size) size = total
        }

        var (extStr, filename) = extractUrlExtension(uri)
        val cdName = parseContentDispositionFilename(contentDisposition)
        if (cdName.isNotEmpty()) {
            filename = cdName
            val dot = cdName.lastIndexOf('.')
            if (dot > 0) {
                extStr = cdName.substring(dot + 1).lowercase().replace(Regex("[^a-z0-9]"), "")
            }
        }

        // 1. Subtitles
        val isSubExt = extStr in SUB_EXTS
        val isSubMime = mime in setOf(
            "text/vtt", "text/x-ssa", "text/x-ass", "application/x-subrip", "text/srt", "application/x-ass"
        )
        if (isSubExt || isSubMime) {
            val resolvedExt = when {
                isSubExt -> extStr
                mime.contains("ssa") -> "ssa"
                mime.contains("ass") -> "ass"
                mime.contains("subrip") || mime.contains("srt") -> "srt"
                else -> "vtt"
            }
            if (resolvedExt == "vtt" && STORYBOARD_RE.containsMatchIn("$filename $rawUrl")) {
                return null
            }
            return ClassifiedMedia(
                category = "subtitle",
                format = resolvedExt.uppercase(),
                ext = resolvedExt,
                mime = mime.ifEmpty { "text/$resolvedExt" },
                size = size,
                filename = filename.ifEmpty { "subtitle.$resolvedExt" },
                lang = detectSubtitleLang(rawUrl, filename),
                quality = "",
                engine = "http",
            )
        }

        // 2. Streams (HLS & DASH)
        val isHls = extStr == "m3u8" || mime in setOf(
            "application/vnd.apple.mpegurl", "application/x-mpegurl", "audio/mpegurl", "audio/x-mpegurl"
        )
        val isDash = extStr == "mpd" || mime == "application/dash+xml"
        if (isHls || isDash) {
            val fmt = if (isHls) "HLS" else "DASH"
            val qHint = detectQualityHint(rawUrl)
            val isMaster = MASTER_RE.containsMatchIn(uri.rawPath.orEmpty()) && qHint.isEmpty()
            return ClassifiedMedia(
                category = "stream",
                format = fmt,
                ext = if (isHls) "m3u8" else "mpd",
                mime = mime.ifEmpty { if (isHls) "application/vnd.apple.mpegurl" else "application/dash+xml" },
                size = size,
                filename = filename.ifEmpty { if (isHls) "master.m3u8" else "manifest.mpd" },
                lang = "",
                quality = qHint.ifEmpty { if (isMaster) "Master" else "" },
                engine = "auto",
            )
        }

        // 3. Direct Videos
        val isVideoMime = mime.startsWith("video/")
        val isVideoExt = extStr in VIDEO_EXTS
        if (isVideoMime || isVideoExt) {
            if (filterSegments && isLikelyMediaSegment(uri, extStr, mime, size, contentRange)) return null
            if (size in 1 until (200 * 1024) && !isVideoExt) return null
            val resolvedExt = when {
                isVideoExt -> extStr
                mime.contains("webm") -> "webm"
                mime.contains("matroska") -> "mkv"
                mime.contains("quicktime") -> "mov"
                else -> "mp4"
            }
            return ClassifiedMedia(
                category = "video",
                format = resolvedExt.uppercase(),
                ext = resolvedExt,
                mime = mime.ifEmpty { "video/$resolvedExt" },
                size = size,
                filename = filename.ifEmpty { "video.$resolvedExt" },
                lang = "",
                quality = detectQualityHint(rawUrl),
                engine = "http",
            )
        }

        // 4. Direct Audio
        val isAudioMime = mime.startsWith("audio/")
        val isAudioExt = extStr in AUDIO_EXTS
        if (isAudioMime || isAudioExt) {
            if (filterSegments && isLikelyMediaSegment(uri, extStr, mime, size, contentRange)) return null
            if (size in 1 until (100 * 1024)) return null
            val resolvedExt = when {
                isAudioExt -> extStr
                mime.contains("mpeg") -> "mp3"
                mime.contains("ogg") -> "ogg"
                mime.contains("flac") -> "flac"
                mime.contains("wav") -> "wav"
                else -> "m4a"
            }
            return ClassifiedMedia(
                category = "audio",
                format = resolvedExt.uppercase(),
                ext = resolvedExt,
                mime = mime.ifEmpty { "audio/$resolvedExt" },
                size = size,
                filename = filename.ifEmpty { "audio.$resolvedExt" },
                lang = "",
                quality = "",
                engine = "http",
            )
        }

        return null
    }

    fun isLikelyMediaSegment(
        uri: URI,
        extStr: String,
        mime: String,
        contentLength: Long,
        contentRange: String,
    ): Boolean {
        val host = uri.host?.lowercase().orEmpty()
        val path = uri.rawPath?.lowercase().orEmpty()
        if (host.endsWith("googlevideo.com") && path.contains("videoplayback")) return true
        if (extStr in SEGMENT_EXTS || mime == "video/iso.segment") return true
        if (extStr == "ts" || mime == "video/mp2t") {
            if (contentLength <= 0 || contentLength < 15L * 1024L * 1024L) return true
        }
        if (CHUNK_PATH_RE.containsMatchIn(path)) return true
        val query = uri.rawQuery.orEmpty().lowercase()
        if ((query.contains("range=") || query.contains("bytestart=") || query.contains("sq=")) &&
            contentLength in 1 until (2L * 1024L * 1024L)
        ) {
            return true
        }
        if (contentRange.isNotBlank()) {
            val total = Regex("/(\\d+)$").find(contentRange)?.groupValues?.get(1)?.toLongOrNull() ?: 0L
            if (total in 1 until (256L * 1024L)) return true
        }
        return false
    }

    fun detectQualityHint(urlStr: String): String {
        val m = QUALITY_RE.find(urlStr)
        if (m != null) {
            return m.groupValues[1].uppercase().replace("P", "p")
        }
        val dim = DIM_RE.find(urlStr)
        if (dim != null) {
            return "${dim.groupValues[1].substringAfter('x')}p"
        }
        return ""
    }

    fun detectSubtitleLang(urlStr: String, filename: String): String {
        val query = runCatching { URI(urlStr).rawQuery.orEmpty() }.getOrDefault("")
        if (query.isNotEmpty()) {
            for (pair in query.split('&')) {
                val k = pair.substringBefore('=').lowercase()
                if (k in setOf("lang", "language", "srclang", "locale", "l")) {
                    val v = decodeSafe(pair.substringAfter('=', "")).trim().lowercase()
                    if (v.isNotEmpty() && v.length <= 16) {
                        for ((tok, code) in KNOWN_LANGS) {
                            if (v == tok || v.startsWith("$tok-") || v.startsWith("${tok}_")) return code
                        }
                        return v.replace(Regex("[^a-z0-9-]"), "").take(8)
                    }
                }
            }
        }
        val tokens = "$filename $urlStr".lowercase().split(Regex("[^a-z0-9]+")).filter { it.isNotEmpty() }
        for (i in tokens.size - 1 downTo 0) {
            val tok = tokens[i]
            if (tok in SUB_EXTS) continue
            for ((match, code) in KNOWN_LANGS) {
                if (tok == match) return code
            }
        }
        return "und"
    }

    fun suggestFilename(urlFilename: String, extStr: String, category: String, tabTitle: String): String {
        val cleanUrlName = sanitizeFilenameBase(urlFilename)
        val dot = cleanUrlName.lastIndexOf('.')
        val stem = if (dot > 0) cleanUrlName.substring(0, dot) else cleanUrlName
        val stemLower = stem.lowercase()
        val isGeneric = stem.length < 3 ||
            stemLower in GENERIC_STEMS ||
            Regex("^[0-9a-f]{16,}$", RegexOption.IGNORE_CASE).matches(stem) ||
            (Regex("^[a-z0-9_-]{24,}$", RegexOption.IGNORE_CASE).matches(stem) && !stem.contains(' '))

        val targetExt = when {
            category == "stream" -> "mp4"
            extStr.isNotEmpty() -> extStr
            category == "audio" -> "m4a"
            category == "subtitle" -> "vtt"
            else -> "mp4"
        }

        if (!isGeneric && cleanUrlName.isNotEmpty()) {
            return if (category == "stream") "$stem.mp4" else if (dot > 0) cleanUrlName else "$cleanUrlName.$targetExt"
        }
        if (tabTitle.isNotBlank()) {
            val cleanTitle = sanitizeFilenameBase(tabTitle.replace(TITLE_SUFFIX_RE, "").trim().ifEmpty { tabTitle })
            if (cleanTitle.length >= 2) return "$cleanTitle.$targetExt"
        }
        return cleanUrlName.ifEmpty { "media.$targetExt" }
    }

    fun dedupeKey(rawUrl: String): String {
        return try {
            val noFrag = rawUrl.substringBefore('#')
            if (!noFrag.contains("range=")) return noFrag
            val base = noFrag.substringBefore('?')
            val kept = noFrag.substringAfter('?').split('&').filterNot { it.startsWith("range=") }
            if (kept.isEmpty()) base else "$base?${kept.joinToString("&")}"
        } catch (_: Exception) {
            rawUrl
        }
    }

    private fun extractUrlExtension(uri: URI): Pair<String, String> {
        val path = uri.rawPath.orEmpty()
        val last = decodeSafe(path.substringAfterLast('/'))
        val dot = last.lastIndexOf('.')
        if (dot > 0 && dot < last.length - 1) {
            val ext = last.substring(dot + 1).lowercase().replace(Regex("[^a-z0-9]"), "")
            if (ext.length in 2..5) return ext to last
        }
        val query = uri.rawQuery.orEmpty()
        if (query.isNotEmpty()) {
            for (pair in query.split('&')) {
                val k = pair.substringBefore('=').lowercase()
                if (k in setOf("filename", "file", "name", "title", "f", "sub", "subtitle")) {
                    val v = decodeSafe(pair.substringAfter('=', ""))
                    val qDot = v.lastIndexOf('.')
                    if (qDot > 0 && qDot < v.length - 1) {
                        val ext = v.substring(qDot + 1).lowercase().replace(Regex("[^a-z0-9]"), "")
                        if (ext.length in 2..5) return ext to v
                    }
                }
            }
        }
        return "" to last
    }

    private fun parseContentDispositionFilename(cd: String): String {
        if (cd.isBlank()) return ""
        val utf8 = Regex("filename\\*\\s*=\\s*UTF-8''([^;]+)", RegexOption.IGNORE_CASE).find(cd)
        if (utf8 != null) return decodeSafe(utf8.groupValues[1].trim().trim('"', '\''))
        val basic = Regex("filename\\s*=\\s*(\"?)([^\";]+)\\1", RegexOption.IGNORE_CASE).find(cd)
        return basic?.groupValues?.get(2)?.trim().orEmpty()
    }

    private fun sanitizeFilenameBase(name: String): String =
        name.replace(Regex("[<>:\"/\\\\|?*\\x00-\\x1F]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
            .take(120)

    private fun decodeSafe(s: String): String =
        runCatching { URLDecoder.decode(s, "UTF-8") }.getOrDefault(s)
}
