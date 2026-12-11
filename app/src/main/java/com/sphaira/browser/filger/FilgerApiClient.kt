package com.sphaira.browser.filger

import com.sphaira.browser.data.PrefsManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder

/**
 * Native REST API v1 client compatible 100% with furansugg/filger server.
 */
class FilgerApiClient(
    private val prefs: PrefsManager,
    private val clientProvider: () -> OkHttpClient,
) {
    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    private fun executeJson(
        path: String,
        method: String = "GET",
        body: JSONObject? = null,
        overrideUrl: String? = null,
        overrideToken: String? = null,
    ): JSONObject {
        val base = FilgerQuickConnect.normalizeServerUrl(overrideUrl ?: prefs.filgerServerUrl)
        val token = (overrideToken ?: prefs.filgerApiToken).trim()
        if (base.isEmpty()) error("URL server Filger belum diatur")
        if (token.isEmpty()) error("API Token Filger belum diatur")

        val reqBuilder = Request.Builder()
            .url("$base$path")
            .header("Authorization", "Bearer $token")
            .header("Accept", "application/json")

        when (method.uppercase()) {
            "POST" -> reqBuilder.post((body?.toString() ?: "{}").toRequestBody(jsonMediaType))
            "DELETE" -> reqBuilder.delete()
            else -> reqBuilder.get()
        }

        clientProvider().newCall(reqBuilder.build()).execute().use { resp ->
            val raw = resp.body?.string().orEmpty()
            val parsed = if (raw.trimStart().startsWith("{")) {
                runCatching { JSONObject(raw) }.getOrNull()
            } else null

            if (!resp.isSuccessful) {
                val errMsg = parsed?.optString("error", "").orEmpty().ifBlank { "HTTP ${resp.code}" }
                error(errMsg)
            }
            return parsed ?: JSONObject()
        }
    }

    suspend fun testConnection(
        serverUrl: String = prefs.filgerServerUrl,
        apiToken: String = prefs.filgerApiToken,
    ): Result<FilgerConnectionInfo> = withContext(Dispatchers.IO) {
        runCatching {
            val me = executeJson("/api/v1/auth/me", overrideUrl = serverUrl, overrideToken = apiToken)
            val mountsRes = executeJson("/api/v1/mounts", overrideUrl = serverUrl, overrideToken = apiToken)
            val statusRes = executeJson("/api/v1/downloads/status", overrideUrl = serverUrl, overrideToken = apiToken)

            val username = me.optJSONObject("user")?.optString("username", "user") ?: "user"
            val mountsArr = mountsRes.optJSONArray("mounts") ?: JSONArray()
            val mounts = mutableListOf<FilgerMount>()
            for (i in 0 until mountsArr.length()) {
                val m = mountsArr.optJSONObject(i) ?: continue
                val perms = m.optJSONObject("permissions")
                mounts.add(
                    FilgerMount(
                        id = m.optString("id"),
                        name = m.optString("name", m.optString("id")),
                        readOnly = m.optBoolean("readOnly", false),
                        canWrite = perms?.optBoolean("write", true) ?: true,
                    )
                )
            }

            val st = statusRes.optJSONObject("status") ?: JSONObject()
            val serverStatus = FilgerServerStatus(
                ytdlpReady = st.optBoolean("ytdlpReady", false),
                ytdlpVersion = st.optString("ytdlpVersion", ""),
                ffmpegReady = st.optBoolean("ffmpegReady", false),
                concurrentFragments = st.optInt("concurrentFragments", 8),
            )

            // Cache into prefs
            prefs.filgerServerUrl = FilgerQuickConnect.normalizeServerUrl(serverUrl)
            prefs.filgerApiToken = apiToken.trim()
            prefs.filgerCachedUser = username
            prefs.filgerCachedMountsJson = mountsArr.toString()
            prefs.filgerYtdlpReady = serverStatus.ytdlpReady
            prefs.filgerFfmpegReady = serverStatus.ffmpegReady

            val writable = mounts.filter { !it.readOnly && it.canWrite }
            if (prefs.filgerDefaultMount.isBlank() || writable.none { it.id == prefs.filgerDefaultMount }) {
                prefs.filgerDefaultMount = writable.firstOrNull()?.id.orEmpty()
            }

            FilgerConnectionInfo(username = username, mounts = mounts, status = serverStatus)
        }
    }

    fun getCachedMounts(): List<FilgerMount> {
        return try {
            val arr = JSONArray(prefs.filgerCachedMountsJson)
            (0 until arr.length()).mapNotNull { i ->
                val m = arr.optJSONObject(i) ?: return@mapNotNull null
                val perms = m.optJSONObject("permissions")
                FilgerMount(
                    id = m.optString("id"),
                    name = m.optString("name", m.optString("id")),
                    readOnly = m.optBoolean("readOnly", false),
                    canWrite = perms?.optBoolean("write", true) ?: true,
                )
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    suspend fun listDirectories(mount: String, dirPath: String = "/"): Result<List<FilgerDirNode>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val encMount = URLEncoder.encode(mount, "UTF-8")
                val encPath = URLEncoder.encode(dirPath.ifBlank { "/" }, "UTF-8")
                val res = executeJson("/api/v1/fs/tree?mount=$encMount&path=$encPath")
                val arr = res.optJSONArray("nodes") ?: JSONArray()
                (0 until arr.length()).mapNotNull { i ->
                    val n = arr.optJSONObject(i) ?: return@mapNotNull null
                    FilgerDirNode(name = n.optString("name"), path = n.optString("path"))
                }
            }
        }

    suspend fun probeUrl(url: String, headers: Map<String, String> = emptyMap()): Result<FilgerProbeResult> =
        withContext(Dispatchers.IO) {
            runCatching {
                val payload = JSONObject().apply {
                    put("url", url)
                    put("headers", JSONObject(headers))
                }
                val res = executeJson("/api/v1/downloads/probe", method = "POST", body = payload)
                val p = res.optJSONObject("probe") ?: error("Probe tidak mengembalikan metadata")
                val qArr = p.optJSONArray("qualities") ?: JSONArray()
                val qualities = (0 until qArr.length()).mapNotNull { i ->
                    val q = qArr.optJSONObject(i) ?: return@mapNotNull null
                    StreamVariant(
                        id = q.optString("id", "best"),
                        label = q.optString("label", q.optString("id", "Best")),
                        width = q.optInt("width", 0),
                        height = q.optInt("height", 0),
                        fps = q.optDouble("fps", 0.0),
                        bitrateBps = q.optLong("bitrateBps", 0L),
                        codec = q.optString("codec", ""),
                        audioCodec = q.optString("audioCodec", ""),
                        sizeBytes = q.optLong("sizeBytes", 0L),
                        url = q.optString("url", ""),
                    )
                }
                val sArr = p.optJSONArray("subtitles") ?: JSONArray()
                val subs = (0 until sArr.length()).mapNotNull { i ->
                    val s = sArr.optJSONObject(i) ?: return@mapNotNull null
                    FilgerProbeSubtitle(lang = s.optString("lang", "und"), auto = s.optBoolean("auto", false))
                }
                FilgerProbeResult(
                    title = p.optString("title", ""),
                    filename = p.optString("filename", ""),
                    engine = p.optString("engine", "auto"),
                    extractor = p.optString("extractor", ""),
                    width = p.optInt("width", 0),
                    height = p.optInt("height", 0),
                    fps = p.optDouble("fps", 0.0),
                    videoCodec = p.optString("videoCodec", ""),
                    audioCodec = p.optString("audioCodec", ""),
                    durationSec = p.optInt("durationSec", 0),
                    totalBytes = p.optLong("totalBytes", 0L),
                    qualities = qualities,
                    subtitles = subs,
                )
            }
        }

    suspend fun sendDownload(req: FilgerSendDownloadRequest): Result<String> =
        withContext(Dispatchers.IO) {
            runCatching {
                var mount = req.mount.ifBlank { prefs.filgerDefaultMount }
                if (mount.isBlank()) {
                    val info = testConnection().getOrThrow()
                    mount = info.mounts.firstOrNull { !it.readOnly && it.canWrite }?.id
                        ?: error("Tidak ada mount tulis tersedia di Filger")
                }

                val body = JSONObject().apply {
                    put("mount", mount)
                    put("targetDir", req.targetDir.ifBlank { "/" })
                    put("url", req.url)
                    put("engine", req.engine.ifBlank { "auto" })
                    put("filename", req.filename)
                    put("headers", JSONObject(req.headers))
                    if (req.quality.isNotBlank()) put("quality", req.quality)
                    if (req.audioOnly) put("audioOnly", true)
                    if (req.subtitleLangs.isNotBlank()) put("subtitleLangs", req.subtitleLangs)
                    if (req.subtitleAuto) put("subtitleAuto", true)
                    if (req.subtitleTargets.isNotEmpty()) {
                        val arr = JSONArray()
                        for (s in req.subtitleTargets) {
                            arr.put(
                                JSONObject().apply {
                                    put("lang", s.lang.ifBlank { "und" })
                                    put("url", s.url)
                                    put("ext", if (s.ext.startsWith(".")) s.ext else if (s.ext.isNotEmpty()) ".${s.ext}" else "")
                                }
                            )
                        }
                        put("subtitleTargets", arr)
                    }
                }
                val res = executeJson("/api/v1/downloads", method = "POST", body = body)
                res.optJSONObject("download")?.optString("filename", req.filename).orEmpty().ifBlank { req.url }
            }
        }

    suspend fun getQueue(): Result<List<FilgerDownloadTask>> = withContext(Dispatchers.IO) {
        runCatching {
            val res = executeJson("/api/v1/downloads")
            val arr = res.optJSONArray("downloads") ?: JSONArray()
            (0 until arr.length()).mapNotNull { i ->
                val d = arr.optJSONObject(i) ?: return@mapNotNull null
                FilgerDownloadTask(
                    id = d.optString("id"),
                    url = d.optString("url"),
                    filename = d.optString("filename", d.optString("url")),
                    status = d.optString("status", "queued"),
                    progress = d.optDouble("progress", 0.0),
                    speedBps = d.optLong("speedBps", 0L),
                    downloadedBytes = d.optLong("downloadedBytes", 0L),
                    totalBytes = d.optLong("totalBytes", 0L),
                    resumable = d.optBoolean("resumable", false),
                    error = d.optString("error", ""),
                )
            }
        }
    }

    suspend fun controlDownload(id: String, action: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val encId = URLEncoder.encode(id, "UTF-8")
            if (action == "delete") {
                executeJson("/api/v1/downloads/$encId", method = "DELETE")
            } else {
                val encAct = URLEncoder.encode(action, "UTF-8")
                executeJson("/api/v1/downloads/$encId/$encAct", method = "POST")
            }
            Unit
        }
    }
}
