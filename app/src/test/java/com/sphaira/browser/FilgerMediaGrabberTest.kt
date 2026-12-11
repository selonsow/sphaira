package com.sphaira.browser

import com.sphaira.browser.filger.FilgerQuickConnect
import com.sphaira.browser.filger.ManifestMetadataParser
import com.sphaira.browser.filger.MediaClassifier
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64

class FilgerMediaGrabberTest {

    @Test
    fun parsesAllThreeQuickConnectFormats() {
        val rawJson = """{"url":"https://nas.example.com/","token":"flg_secret123","mount":"media","dir":"/Movies"}"""
        val b64 = Base64.getUrlEncoder().withoutPadding().encodeToString(rawJson.toByteArray())

        val c1 = FilgerQuickConnect.parse("filger-connect:$b64")
        assertNotNull(c1)
        assertEquals("https://nas.example.com", c1!!.url)
        assertEquals("flg_secret123", c1.token)
        assertEquals("media", c1.mount)
        assertEquals("/Movies", c1.dir)

        val c2 = FilgerQuickConnect.parse(rawJson)
        assertNotNull(c2)
        assertEquals("flg_secret123", c2!!.token)

        val c3 = FilgerQuickConnect.parse("nas.example.com:8080|flg_pipe456")
        assertNotNull(c3)
        assertEquals("https://nas.example.com:8080", c3!!.url)
        assertEquals("flg_pipe456", c3.token)
    }

    @Test
    fun classifiesStreamsVideosSubtitlesAndFiltersSegments() {
        val hls = MediaClassifier.classify("https://cdn.video.io/vod/master.m3u8")
        assertNotNull(hls)
        assertEquals("stream", hls!!.category)
        assertEquals("HLS", hls.format)
        assertEquals("Master", hls.quality)

        val dash = MediaClassifier.classify("https://cdn.video.io/vod/manifest.mpd")
        assertNotNull(dash)
        assertEquals("DASH", dash!!.format)

        val mp4 = MediaClassifier.classify("https://cdn.video.io/ep01_1080p.mp4", contentLength = 120_000_000L)
        assertNotNull(mp4)
        assertEquals("video", mp4!!.category)
        assertEquals("1080p", mp4.quality)

        val sub = MediaClassifier.classify("https://cdn.video.io/subs/episode_indonesian.ass")
        assertNotNull(sub)
        assertEquals("subtitle", sub!!.category)
        assertEquals("ASS", sub.format)
        assertEquals("id", sub.lang)

        // Segment & storyboard filtering
        assertNull(MediaClassifier.classify("https://cdn.video.io/seg_001.ts", contentLength = 500_000L))
        assertNull(MediaClassifier.classify("https://cdn.video.io/init_0.m4s", contentType = "video/iso.segment"))
        assertNull(MediaClassifier.classify("https://cdn.video.io/thumbnails_storyboard.vtt"))
        // Ignore Filger server's own URLs
        assertNull(MediaClassifier.classify("https://nas.example.com/files/movie.mp4", filgerServerUrl = "https://nas.example.com"))
    }

    @Test
    fun parsesHlsAndDashManifestVariantsAndCodecs() {
        val hlsManifest = """
            #EXTM3U
            #EXT-X-STREAM-INF:BANDWIDTH=6200000,RESOLUTION=1920x1080,FRAME-RATE=60.000,CODECS="avc1.64002a,mp4a.40.2"
            1080p/index.m3u8
            #EXT-X-STREAM-INF:BANDWIDTH=2400000,RESOLUTION=1280x720,CODECS="avc1.4d401f,mp4a.40.2"
            720p/index.m3u8
        """.trimIndent()

        val parsedHls = ManifestMetadataParser.parseHls(hlsManifest, "https://cdn.example.com/hls/master.m3u8")
        assertEquals(2, parsedHls.variants.size)
        assertEquals(1080, parsedHls.variants[0].height)
        assertEquals("H.264", parsedHls.variants[0].codec)
        assertEquals("AAC", parsedHls.variants[0].audioCodec)
        assertEquals("https://cdn.example.com/hls/1080p/index.m3u8", parsedHls.variants[0].url)
        assertTrue(parsedHls.variants[0].label.contains("60fps"))

        val dashManifest = """
            <MPD mediaPresentationDuration="PT24M10S">
              <Period>
                <AdaptationSet mimeType="video/mp4">
                  <Representation id="1" width="3840" height="2160" bandwidth="12000000" frameRate="60/1" codecs="hev1.1.6.L150.B0">
                  </Representation>
                  <Representation id="2" width="1280" height="720" bandwidth="2500000" codecs="vp09.00.31.08">
                  </Representation>
                </AdaptationSet>
              </Period>
            </MPD>
        """.trimIndent()

        val parsedDash = ManifestMetadataParser.parseDash(dashManifest)
        assertEquals(1450, parsedDash.durationSec)
        assertEquals(2, parsedDash.variants.size)
        assertEquals(2160, parsedDash.variants[0].height)
        assertEquals("HEVC", parsedDash.variants[0].codec)
        assertTrue(parsedDash.variants[0].sizeBytes > 0L)
        assertEquals("VP9", parsedDash.variants[1].codec)
    }
}
