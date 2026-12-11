package com.sphaira.browser.shield

import java.net.URI

/**
 * Strips known ad/analytics tracking query parameters (Brave-style URL cleaning)
 * while preserving legitimate query parameters and #fragments.
 */
object TrackingParamCleaner {
    private val TRACKING_KEYS = setOf(
        "fbclid", "gclid", "dclid", "gbraid", "wbraid", "msclkid", "yclid", "ttclid",
        "igshid", "igsh", "mc_cid", "mc_eid", "_hsenc", "_hsmi", "mkt_tok", "vero_id",
        "oly_anon_id", "oly_enc_id", "__s", "s_cid", "ref_src", "ref_url",
        "spm", "scm", "si", "feature", "yclid", "wickedid", "rb_clickid",
        "twclid", "li_fat_id", "epik", "pp", "pk_campaign", "pk_kwd", "pk_source",
        "mtm_campaign", "mtm_source", "mtm_medium", "mtm_kwd", "mtm_content",
        "hsa_acc", "hsa_cam", "hsa_grp", "hsa_ad", "hsa_src", "hsa_tgt", "hsa_kw", "hsa_mt", "hsa_net", "hsa_ver",
    )

    fun clean(rawUrl: String): String {
        if (!rawUrl.startsWith("http://") && !rawUrl.startsWith("https://")) return rawUrl
        val qIdx = rawUrl.indexOf('?')
        if (qIdx < 0) return rawUrl

        val hashIdx = rawUrl.indexOf('#', qIdx)
        val base = rawUrl.substring(0, qIdx)
        val query = if (hashIdx >= 0) rawUrl.substring(qIdx + 1, hashIdx) else rawUrl.substring(qIdx + 1)
        val fragment = if (hashIdx >= 0) rawUrl.substring(hashIdx) else ""
        if (query.isEmpty()) return rawUrl

        val kept = ArrayList<String>()
        var changed = false
        for (pair in query.split('&')) {
            if (pair.isEmpty()) continue
            val key = pair.substringBefore('=').lowercase()
            if (isTrackingKey(key)) {
                changed = true
            } else {
                kept.add(pair)
            }
        }
        if (!changed) return rawUrl
        return if (kept.isEmpty()) {
            base + fragment
        } else {
            "$base?${kept.joinToString("&")}$fragment"
        }
    }

    private fun isTrackingKey(key: String): Boolean {
        if (key.startsWith("utm_")) return true
        if (key.startsWith("ga_")) return true
        return key in TRACKING_KEYS
    }
}
