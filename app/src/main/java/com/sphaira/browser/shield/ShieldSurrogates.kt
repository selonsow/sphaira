package com.sphaira.browser.shield

import android.webkit.WebResourceResponse
import java.io.ByteArrayInputStream

/**
 * Builds WebResourceResponse objects for blocked requests:
 * - Default: HTTP 403 + 0-byte body (matches Brave/uBO ERR_BLOCKED_BY_CLIENT semantics so
 *   script.onerror, img.onerror, and fetch !ok trigger cleanly without false "loaded" signals).
 * - Selective Surrogates: Only for explicit $redirect= filter rules or Google IMA video ad SDK
 *   (imasdk.googleapis.com/js/sdkloader/ima3.js) so HTML5 video players never stall waiting for ads.
 */
object ShieldSurrogates {
    // 1x1 transparent GIF (35 bytes) — used ONLY when a filter rule explicitly requests $redirect=1x1.gif
    private val TRANSPARENT_1X1_GIF = byteArrayOf(
        0x47, 0x49, 0x46, 0x38, 0x39, 0x61, 0x01, 0x00, 0x01, 0x00, 0x80.toByte(), 0x00, 0x00,
        0x00, 0x00, 0x00, 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0x21, 0xF9.toByte(),
        0x04, 0x01, 0x00, 0x00, 0x00, 0x00, 0x2C, 0x00, 0x00, 0x00, 0x00, 0x01, 0x00,
        0x01, 0x00, 0x00, 0x02, 0x01, 0x44, 0x00, 0x3B,
    )

    // Lightweight Google IMA3 stub so streaming players fire CONTENT_RESUME_REQUESTED immediately
    private val IMA3_STUB_JS = """
        (function(){
          var g=window.google=window.google||{};
          var noop=function(){};
          var Evt=function(t){this.type=t;};
          g.ima={
            VERSION:'3.0',
            AdDisplayContainer:function(){this.initialize=noop;this.destroy=noop;},
            AdsRequest:function(){},
            AdsRenderingSettings:function(){},
            AdsLoader:function(){
              var l={};
              this.addEventListener=function(t,fn){(l[t]=l[t]||[]).push(fn);};
              this.removeEventListener=noop;
              this.contentComplete=noop;
              this.getSettings=function(){return{setVpaidMode:noop,setLocale:noop,setAutoPlayAdBreaks:noop,setDisableCustomPlaybackForIOS10Plus:noop};};
              this.requestAds=function(){
                setTimeout(function(){
                  (l.adError||[]).forEach(function(fn){try{fn({getError:function(){return{getMessage:function(){return'Blocked';},getErrorCode:function(){return 303;}};}});}catch(e){}});
                },0);
              };
            },
            AdErrorEvent:{Type:{AD_ERROR:'adError'}},
            AdsManagerLoadedEvent:{Type:{ADS_MANAGER_LOADED:'adsManagerLoaded'}},
            AdEvent:{Type:{CONTENT_RESUME_REQUESTED:'contentResumeRequested',ALL_ADS_COMPLETED:'allAdsCompleted',COMPLETE:'complete',LOADED:'loaded'}},
            ImaSdkSettings:{VpaidMode:{DISABLED:0,ENABLED:1,INSECURE:2}},
            settings:{setVpaidMode:noop,setLocale:noop,setAutoPlayAdBreaks:noop}
          };
        })();
    """.trimIndent().toByteArray(Charsets.UTF_8)

    private val NOOP_JS = "/* Sphaira Shield */\n(function(){})();".toByteArray(Charsets.UTF_8)
    private val NOOP_CSS = "/* Sphaira Shield */".toByteArray(Charsets.UTF_8)
    private val EMPTY_HTML = "<!doctype html><html><head></head><body></body></html>".toByteArray(Charsets.UTF_8)

    data class SurrogatePayload(
        val mimeType: String,
        val statusCode: Int,
        val reasonPhrase: String,
        val body: ByteArray,
    )

    fun resolvePayload(url: String, resourceType: ResourceType, redirectToken: String? = null): SurrogatePayload {
        val lowerUrl = url.lowercase()
        val tok = redirectToken?.lowercase().orEmpty()

        // Google IMA video ad SDK needs a stub so video players resume main content immediately
        if (lowerUrl.contains("imasdk.googleapis.com/js/sdkloader/ima3.js") || tok.contains("ima3")) {
            return SurrogatePayload("application/javascript", 200, "OK", IMA3_STUB_JS)
        }

        // Explicit uBO/AdGuard $redirect= surrogates
        if (tok.isNotEmpty()) {
            return when {
                tok.contains("noopjs") || tok.contains("noop.js") || tok.endsWith(".js") ->
                    SurrogatePayload("application/javascript", 200, "OK", NOOP_JS)
                tok.contains("noopcss") || tok.endsWith(".css") ->
                    SurrogatePayload("text/css", 200, "OK", NOOP_CSS)
                tok.contains("1x1") || tok.contains("gif") || tok.contains("2x2") ->
                    SurrogatePayload("image/gif", 200, "OK", TRANSPARENT_1X1_GIF)
                tok.contains("noopframe") || tok.contains("html") ->
                    SurrogatePayload("text/html", 200, "OK", EMPTY_HTML)
                else -> hardBlockPayload()
            }
        }

        // Default: authentic hard network block (HTTP 403 + 0-byte body)
        return hardBlockPayload()
    }

    fun buildResponse(url: String, resourceType: ResourceType, redirectToken: String? = null): WebResourceResponse {
        val payload = resolvePayload(url, resourceType, redirectToken)
        val headers = LinkedHashMap<String, String>().apply {
            put("X-Sphaira-Shield", if (payload.statusCode == 200) "surrogate" else "blocked")
            put("Cache-Control", "no-store, max-age=0")
            if (payload.statusCode == 200) {
                put("Access-Control-Allow-Origin", "*")
            }
        }
        return WebResourceResponse(
            payload.mimeType,
            "utf-8",
            payload.statusCode,
            payload.reasonPhrase,
            headers,
            ByteArrayInputStream(payload.body),
        )
    }

    private fun hardBlockPayload(): SurrogatePayload =
        SurrogatePayload("text/plain", 403, "Blocked by Sphaira Shield", ByteArray(0))
}
