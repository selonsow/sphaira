package com.sphaira.browser.filger

import java.net.URI
import kotlin.math.roundToInt

/**
 * Lightweight HLS (.m3u8) & DASH (.mpd) quality, codec, duration, and estimated-size parser.
 */
object ManifestMetadataParser {
    data class ParsedManifest(
        val variants: List<StreamVariant>,
        val durationSec: Int,
    )

    fun parseHls(text: String, baseUrl: String): ParsedManifest {
        val variants = mutableListOf<StreamVariant>()
        var durationSec = 0.0
        var pending: StreamVariant? = null
        val attrRe = Regex("([A-Z0-9-]+)=(\"([^\"]*)\"|([^,]*))")

        for (rawLine in text.lineSequence()) {
            val line = rawLine.trim()
            if (line.isEmpty()) continue

            if (line.startsWith("#EXTINF:")) {
                val v = line.removePrefix("#EXTINF:").substringBefore(',').toDoubleOrNull() ?: 0.0
                if (v > 0) durationSec += v
                continue
            }

            if (line.startsWith("#EXT-X-STREAM-INF:")) {
                val attrStr = line.removePrefix("#EXT-X-STREAM-INF:")
                val attrs = HashMap<String, String>()
                for (m in attrRe.findAll(attrStr)) {
                    val key = m.groupValues[1]
                    val value = if (m.groupValues[3].isNotEmpty()) m.groupValues[3] else m.groupValues[4]
                    attrs[key] = value
                }
                var width = 0
                var height = 0
                val res = attrs["RESOLUTION"].orEmpty().lowercase()
                if (res.contains('x')) {
                    width = res.substringBefore('x').toIntOrNull() ?: 0
                    height = res.substringAfter('x').toIntOrNull() ?: 0
                }
                val bitrate = (attrs["AVERAGE-BANDWIDTH"] ?: attrs["BANDWIDTH"])?.toLongOrNull() ?: 0L
                val fps = parseFrameRate(attrs["FRAME-RATE"].orEmpty())
                val (vCodec, aCodec) = parseCodecPair(attrs["CODECS"].orEmpty())
                val label = when {
                    height > 0 -> "${if (height >= 2160) "4K 2160p" else "${height}p"}${if (fps >= 50) " · ${fps.roundToInt()}fps" else ""}"
                    bitrate > 0 -> String.format("%.1f Mbps", bitrate / 1_000_000.0)
                    else -> "Stream"
                }
                pending = StreamVariant(
                    id = if (height > 0) "${height}p" else "v${variants.size + 1}",
                    label = label,
                    width = width,
                    height = height,
                    fps = fps,
                    bitrateBps = bitrate,
                    codec = vCodec,
                    audioCodec = aCodec,
                )
                continue
            }

            if (line.startsWith("#")) continue
            if (pending != null) {
                val resolvedUrl = resolveRelative(baseUrl, line)
                variants.add(pending.copy(url = resolvedUrl))
                pending = null
            }
        }

        val sorted = variants.sortedWith(compareByDescending<StreamVariant> { it.height }.thenByDescending { it.bitrateBps })
        val deduped = mutableListOf<StreamVariant>()
        val seen = HashSet<String>()
        for (v in sorted) {
            val k = "${v.height}-${(v.bitrateBps / 150_000L)}-${v.codec}"
            if (seen.add(k)) deduped.add(v)
        }
        return ParsedManifest(deduped, durationSec.roundToInt())
    }

    fun parseDash(text: String): ParsedManifest {
        val durMatch = Regex("mediaPresentationDuration=\"([^\"]+)\"", RegexOption.IGNORE_CASE).find(text)
        val durationSec = durMatch?.let { parseIsoDurationSec(it.groupValues[1]).roundToInt() } ?: 0
        val variants = mutableListOf<StreamVariant>()
        val seen = HashSet<String>()

        val repRe = Regex("<Representation\\b([^>]+)>", RegexOption.IGNORE_CASE)
        for (m in repRe.findAll(text)) {
            val attrs = m.groupValues[1]
            fun attr(name: String): String =
                Regex("$name=\"([^\"]*)\"", RegexOption.IGNORE_CASE).find(attrs)?.groupValues?.get(1).orEmpty()

            val height = attr("height").toIntOrNull() ?: 0
            val width = attr("width").toIntOrNull() ?: 0
            if (height <= 0) continue
            val bitrate = attr("bandwidth").toLongOrNull() ?: 0L
            val fps = parseFrameRate(attr("frameRate"))
            val (vCodec, aCodec) = parseCodecPair(attr("codecs"))
            val k = "$height-${bitrate / 150_000L}-$vCodec"
            if (!seen.add(k)) continue

            val estSize = if (durationSec > 0 && bitrate > 0) (durationSec.toLong() * bitrate) / 8L else 0L
            variants.add(
                StreamVariant(
                    id = "${height}p",
                    label = "${if (height >= 2160) "4K 2160p" else "${height}p"}${if (fps >= 50) " · ${fps.roundToInt()}fps" else ""}",
                    width = width,
                    height = height,
                    fps = fps,
                    bitrateBps = bitrate,
                    codec = vCodec,
                    audioCodec = aCodec,
                    sizeBytes = estSize,
                )
            )
        }
        val sorted = variants.sortedWith(compareByDescending<StreamVariant> { it.height }.thenByDescending { it.bitrateBps })
        return ParsedManifest(sorted, durationSec)
    }

    fun friendlyCodecName(raw: String): String {
        val s = raw.trim().lowercase()
        if (s.isEmpty() || s == "none") return ""
        return when {
            s.startsWith("avc1") || s.startsWith("h264") || s.contains("avc") -> "H.264"
            s.startsWith("hev1") || s.startsWith("hvc1") || s.startsWith("hevc") || s.contains("h265") -> "HEVC"
            s.startsWith("vp09") || s.startsWith("vp9") -> "VP9"
            s.startsWith("vp08") || s.startsWith("vp8") -> "VP8"
            s.startsWith("av01") || s.startsWith("av1") -> "AV1"
            s.startsWith("mp4a") || s.startsWith("aac") -> "AAC"
            s.startsWith("opus") -> "Opus"
            s.startsWith("vorbis") -> "Vorbis"
            s.startsWith("mp3") -> "MP3"
            s.startsWith("ac-3") || s.startsWith("ec-3") || s.startsWith("ac3") -> "AC3"
            else -> s.substringBefore('.').uppercase()
        }
    }

    fun parseCodecPair(codecsAttr: String): Pair<String, String> {
        var v = ""
        var a = ""
        for (part in codecsAttr.split(',')) {
            val name = friendlyCodecName(part)
            if (name.isEmpty()) continue
            if (name in setOf("H.264", "HEVC", "VP9", "VP8", "AV1") && v.isEmpty()) v = name
            else if (name in setOf("AAC", "Opus", "Vorbis", "MP3", "AC3") && a.isEmpty()) a = name
        }
        return v to a
    }

    fun parseIsoDurationSec(iso: String): Double {
        val m = Regex("PT(?:(\\d+(?:\\.\\d+)?)H)?(?:(\\d+(?:\\.\\d+)?)M)?(?:(\\d+(?:\\.\\d+)?)S)?", RegexOption.IGNORE_CASE).find(iso)
            ?: return 0.0
        val h = m.groupValues[1].toDoubleOrNull() ?: 0.0
        val min = m.groupValues[2].toDoubleOrNull() ?: 0.0
        val s = m.groupValues[3].toDoubleOrNull() ?: 0.0
        return h * 3600.0 + min * 60.0 + s
    }

    fun parseFrameRate(raw: String): Double {
        val s = raw.trim()
        if (s.isEmpty()) return 0.0
        if (s.contains('/')) {
            val a = s.substringBefore('/').toDoubleOrNull() ?: 0.0
            val b = s.substringAfter('/').toDoubleOrNull() ?: 0.0
            if (a > 0 && b > 0 && a / b <= 240) return ((a / b) * 100.0).roundToInt() / 100.0
            return 0.0
        }
        val n = s.toDoubleOrNull() ?: 0.0
        return if (n > 0 && n <= 240) (n * 100.0).roundToInt() / 100.0 else 0.0
    }

    private fun resolveRelative(baseUrl: String, relative: String): String {
        return try {
            URI(baseUrl).resolve(relative).toString()
        } catch (_: Exception) {
            relative
        }
    }
}
