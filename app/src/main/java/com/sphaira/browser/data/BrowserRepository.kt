package com.sphaira.browser.data

import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

class BrowserRepository(private val dbHelper: SphairaDatabaseHelper) {
    private val siteShieldCache = ConcurrentHashMap<String, SiteShieldConfig>()

    // --- Speed Dial ---
    suspend fun getSpeedDials(): List<SpeedDialItem> = withContext(Dispatchers.IO) {
        val list = mutableListOf<SpeedDialItem>()
        dbHelper.readableDatabase.rawQuery(
            "SELECT id, title, url, color_hex, sort_order FROM speed_dial ORDER BY sort_order ASC, id ASC",
            null
        ).use { c ->
            while (c.moveToNext()) {
                list.add(
                    SpeedDialItem(
                        id = c.getLong(0),
                        title = c.getString(1),
                        url = c.getString(2),
                        colorHex = c.getString(3),
                        sortOrder = c.getInt(4),
                    )
                )
            }
        }
        list
    }

    suspend fun addSpeedDial(title: String, url: String, colorHex: String = "#047857"): Long =
        withContext(Dispatchers.IO) {
            val cv = ContentValues().apply {
                put("title", title.trim())
                put("url", url.trim())
                put("color_hex", colorHex)
                put("sort_order", 100)
            }
            dbHelper.writableDatabase.insert("speed_dial", null, cv)
        }

    suspend fun deleteSpeedDial(id: Long) = withContext(Dispatchers.IO) {
        dbHelper.writableDatabase.delete("speed_dial", "id=?", arrayOf(id.toString()))
    }

    // --- Bookmarks ---
    suspend fun getBookmarks(query: String = ""): List<BookmarkItem> = withContext(Dispatchers.IO) {
        val list = mutableListOf<BookmarkItem>()
        val sql = if (query.isBlank()) {
            "SELECT id, title, url, folder, created_at FROM bookmarks ORDER BY created_at DESC"
        } else {
            "SELECT id, title, url, folder, created_at FROM bookmarks WHERE title LIKE ? OR url LIKE ? ORDER BY created_at DESC"
        }
        val args = if (query.isBlank()) null else arrayOf("%$query%", "%$query%")
        dbHelper.readableDatabase.rawQuery(sql, args).use { c ->
            while (c.moveToNext()) {
                list.add(BookmarkItem(c.getLong(0), c.getString(1), c.getString(2), c.getString(3), c.getLong(4)))
            }
        }
        list
    }

    suspend fun isBookmarked(url: String): Boolean = withContext(Dispatchers.IO) {
        dbHelper.readableDatabase.rawQuery(
            "SELECT 1 FROM bookmarks WHERE url=? LIMIT 1",
            arrayOf(url)
        ).use { it.moveToFirst() }
    }

    suspend fun toggleBookmark(title: String, url: String): Boolean = withContext(Dispatchers.IO) {
        if (isBookmarked(url)) {
            dbHelper.writableDatabase.delete("bookmarks", "url=?", arrayOf(url))
            false
        } else {
            val cv = ContentValues().apply {
                put("title", title.ifBlank { url })
                put("url", url)
                put("folder", "")
                put("created_at", System.currentTimeMillis())
            }
            dbHelper.writableDatabase.insertWithOnConflict("bookmarks", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
            true
        }
    }

    suspend fun deleteBookmark(id: Long) = withContext(Dispatchers.IO) {
        dbHelper.writableDatabase.delete("bookmarks", "id=?", arrayOf(id.toString()))
    }

    // --- History ---
    suspend fun addHistory(title: String, url: String) = withContext(Dispatchers.IO) {
        if (url.isBlank() || url.startsWith("about:") || url.startsWith("data:")) return@withContext
        val cv = ContentValues().apply {
            put("title", title.ifBlank { url })
            put("url", url)
            put("visited_at", System.currentTimeMillis())
        }
        dbHelper.writableDatabase.insert("history", null, cv)
    }

    suspend fun getHistory(query: String = "", limit: Int = 200): List<HistoryItem> =
        withContext(Dispatchers.IO) {
            val list = mutableListOf<HistoryItem>()
            val sql = if (query.isBlank()) {
                "SELECT id, title, url, visited_at FROM history ORDER BY visited_at DESC LIMIT $limit"
            } else {
                "SELECT id, title, url, visited_at FROM history WHERE title LIKE ? OR url LIKE ? ORDER BY visited_at DESC LIMIT $limit"
            }
            val args = if (query.isBlank()) null else arrayOf("%$query%", "%$query%")
            dbHelper.readableDatabase.rawQuery(sql, args).use { c ->
                while (c.moveToNext()) {
                    list.add(HistoryItem(c.getLong(0), c.getString(1), c.getString(2), c.getLong(3)))
                }
            }
            list
        }

    suspend fun deleteHistoryItem(id: Long) = withContext(Dispatchers.IO) {
        dbHelper.writableDatabase.delete("history", "id=?", arrayOf(id.toString()))
    }

    suspend fun clearHistory() = withContext(Dispatchers.IO) {
        dbHelper.writableDatabase.delete("history", null, null)
    }

    // --- Per-Site Shields ---
    fun getSiteShieldSync(host: String, defaultPrefs: PrefsManager): SiteShieldConfig {
        val key = host.lowercase()
        if (key.isBlank()) {
            return SiteShieldConfig(
                host = "",
                shieldsEnabled = defaultPrefs.globalShieldsEnabled,
                blockAds = defaultPrefs.blockAdsAndTrackers,
                blockPopups = defaultPrefs.blockPopups,
                httpsOnly = defaultPrefs.httpsOnly,
            )
        }
        siteShieldCache[key]?.let { return it }
        dbHelper.readableDatabase.rawQuery(
            "SELECT shields_enabled, block_ads, block_popups, block_scripts, https_only, desktop_mode, force_dark FROM site_shields WHERE host=?",
            arrayOf(key)
        ).use { c ->
            if (c.moveToFirst()) {
                val cfg = SiteShieldConfig(
                    host = key,
                    shieldsEnabled = c.getInt(0) == 1,
                    blockAds = c.getInt(1) == 1,
                    blockPopups = c.getInt(2) == 1,
                    blockScripts = c.getInt(3) == 1,
                    httpsOnly = c.getInt(4) == 1,
                    desktopMode = c.getInt(5) == 1,
                    forceDark = if (c.isNull(6)) null else c.getInt(6) == 1,
                )
                siteShieldCache[key] = cfg
                return cfg
            }
        }
        return SiteShieldConfig(
            host = key,
            shieldsEnabled = defaultPrefs.globalShieldsEnabled,
            blockAds = defaultPrefs.blockAdsAndTrackers,
            blockPopups = defaultPrefs.blockPopups,
            blockScripts = false,
            httpsOnly = defaultPrefs.httpsOnly,
            desktopMode = false,
            forceDark = null,
        )
    }

    suspend fun saveSiteShield(cfg: SiteShieldConfig) = withContext(Dispatchers.IO) {
        val key = cfg.host.lowercase()
        if (key.isBlank()) return@withContext
        val normalized = cfg.copy(host = key)
        siteShieldCache[key] = normalized
        val cv = ContentValues().apply {
            put("host", key)
            put("shields_enabled", if (normalized.shieldsEnabled) 1 else 0)
            put("block_ads", if (normalized.blockAds) 1 else 0)
            put("block_popups", if (normalized.blockPopups) 1 else 0)
            put("block_scripts", if (normalized.blockScripts) 1 else 0)
            put("https_only", if (normalized.httpsOnly) 1 else 0)
            put("desktop_mode", if (normalized.desktopMode) 1 else 0)
            if (normalized.forceDark == null) putNull("force_dark") else put("force_dark", if (normalized.forceDark) 1 else 0)
        }
        dbHelper.writableDatabase.insertWithOnConflict("site_shields", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
    }

    // --- Custom Cosmetic Rules (Element Picker) ---
    suspend fun getCustomCosmeticRules(host: String? = null): List<CustomCosmeticRule> =
        withContext(Dispatchers.IO) {
            val list = mutableListOf<CustomCosmeticRule>()
            val sql = if (host.isNullOrBlank()) {
                "SELECT id, host, selector, enabled, created_at FROM custom_cosmetic_rules ORDER BY created_at DESC"
            } else {
                "SELECT id, host, selector, enabled, created_at FROM custom_cosmetic_rules WHERE enabled=1 AND (host=? OR host='*') ORDER BY created_at DESC"
            }
            val args = if (host.isNullOrBlank()) null else arrayOf(host.lowercase())
            dbHelper.readableDatabase.rawQuery(sql, args).use { c ->
                while (c.moveToNext()) {
                    list.add(
                        CustomCosmeticRule(
                            id = c.getLong(0),
                            host = c.getString(1),
                            selector = c.getString(2),
                            enabled = c.getInt(3) == 1,
                            createdAt = c.getLong(4),
                        )
                    )
                }
            }
            list
        }

    suspend fun addCustomCosmeticRule(host: String, selector: String): Long =
        withContext(Dispatchers.IO) {
            val cv = ContentValues().apply {
                put("host", host.lowercase().trim())
                put("selector", selector.trim())
                put("enabled", 1)
                put("created_at", System.currentTimeMillis())
            }
            dbHelper.writableDatabase.insert("custom_cosmetic_rules", null, cv)
        }

    suspend fun deleteCustomCosmeticRule(id: Long) = withContext(Dispatchers.IO) {
        dbHelper.writableDatabase.delete("custom_cosmetic_rules", "id=?", arrayOf(id.toString()))
    }

    // --- Filter Subscriptions ---
    suspend fun getFilterSubscriptions(): List<FilterSubscription> = withContext(Dispatchers.IO) {
        val list = mutableListOf<FilterSubscription>()
        dbHelper.readableDatabase.rawQuery(
            "SELECT id, name, url, enabled, rule_count, last_updated, local_file, built_in FROM filter_subscriptions ORDER BY built_in DESC, id ASC",
            null
        ).use { c ->
            while (c.moveToNext()) {
                list.add(
                    FilterSubscription(
                        id = c.getLong(0),
                        name = c.getString(1),
                        url = c.getString(2),
                        enabled = c.getInt(3) == 1,
                        ruleCount = c.getInt(4),
                        lastUpdated = c.getLong(5),
                        localFile = c.getString(6),
                        builtIn = c.getInt(7) == 1,
                    )
                )
            }
        }
        list
    }

    suspend fun setFilterEnabled(id: Long, enabled: Boolean) = withContext(Dispatchers.IO) {
        val cv = ContentValues().apply { put("enabled", if (enabled) 1 else 0) }
        dbHelper.writableDatabase.update("filter_subscriptions", cv, "id=?", arrayOf(id.toString()))
    }

    suspend fun updateFilterMeta(id: Long, ruleCount: Int, lastUpdated: Long, localFile: String) =
        withContext(Dispatchers.IO) {
            val cv = ContentValues().apply {
                put("rule_count", ruleCount)
                put("last_updated", lastUpdated)
                put("local_file", localFile)
            }
            dbHelper.writableDatabase.update("filter_subscriptions", cv, "id=?", arrayOf(id.toString()))
        }

    suspend fun addCustomFilterSubscription(name: String, url: String): Long =
        withContext(Dispatchers.IO) {
            val fileSlug = "custom_${System.currentTimeMillis()}.txt"
            val cv = ContentValues().apply {
                put("name", name.trim())
                put("url", url.trim())
                put("enabled", 1)
                put("rule_count", 0)
                put("last_updated", 0L)
                put("local_file", fileSlug)
                put("built_in", 0)
            }
            dbHelper.writableDatabase.insertWithOnConflict("filter_subscriptions", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
        }

    suspend fun deleteFilterSubscription(id: Long) = withContext(Dispatchers.IO) {
        dbHelper.writableDatabase.delete("filter_subscriptions", "id=? AND built_in=0", arrayOf(id.toString()))
    }

    // --- Userscripts ---
    suspend fun getUserscripts(): List<UserscriptItem> = withContext(Dispatchers.IO) {
        val list = mutableListOf<UserscriptItem>()
        dbHelper.readableDatabase.rawQuery(
            "SELECT id, name, description, match_patterns, exclude_patterns, run_at, code, enabled, updated_at FROM userscripts ORDER BY updated_at DESC",
            null
        ).use { c ->
            while (c.moveToNext()) {
                list.add(
                    UserscriptItem(
                        id = c.getLong(0),
                        name = c.getString(1),
                        description = c.getString(2),
                        matchPatterns = c.getString(3),
                        excludePatterns = c.getString(4),
                        runAt = c.getString(5),
                        code = c.getString(6),
                        enabled = c.getInt(7) == 1,
                        updatedAt = c.getLong(8),
                    )
                )
            }
        }
        list
    }

    suspend fun saveUserscript(item: UserscriptItem): Long = withContext(Dispatchers.IO) {
        val cv = ContentValues().apply {
            put("name", item.name)
            put("description", item.description)
            put("match_patterns", item.matchPatterns)
            put("exclude_patterns", item.excludePatterns)
            put("run_at", item.runAt)
            put("code", item.code)
            put("enabled", if (item.enabled) 1 else 0)
            put("updated_at", System.currentTimeMillis())
        }
        if (item.id > 0) {
            dbHelper.writableDatabase.update("userscripts", cv, "id=?", arrayOf(item.id.toString()))
            item.id
        } else {
            dbHelper.writableDatabase.insert("userscripts", null, cv)
        }
    }

    suspend fun setUserscriptEnabled(id: Long, enabled: Boolean) = withContext(Dispatchers.IO) {
        val cv = ContentValues().apply { put("enabled", if (enabled) 1 else 0) }
        dbHelper.writableDatabase.update("userscripts", cv, "id=?", arrayOf(id.toString()))
    }

    suspend fun deleteUserscript(id: Long) = withContext(Dispatchers.IO) {
        dbHelper.writableDatabase.delete("userscripts", "id=?", arrayOf(id.toString()))
    }

    // --- Local Downloads ---
    suspend fun insertDownload(item: LocalDownloadItem): Long = withContext(Dispatchers.IO) {
        val cv = ContentValues().apply {
            put("url", item.url)
            put("filename", item.filename)
            put("mime_type", item.mimeType)
            put("total_bytes", item.totalBytes)
            put("downloaded_bytes", item.downloadedBytes)
            put("status", item.status)
            put("file_uri", item.fileUri)
            put("created_at", item.createdAt)
        }
        dbHelper.writableDatabase.insert("downloads", null, cv)
    }

    suspend fun updateDownloadProgress(
        id: Long,
        downloadedBytes: Long,
        totalBytes: Long,
        status: String,
        fileUri: String? = null,
    ) = withContext(Dispatchers.IO) {
        val cv = ContentValues().apply {
            put("downloaded_bytes", downloadedBytes)
            put("total_bytes", totalBytes)
            put("status", status)
            if (fileUri != null) put("file_uri", fileUri)
        }
        dbHelper.writableDatabase.update("downloads", cv, "id=?", arrayOf(id.toString()))
    }

    suspend fun getDownloads(): List<LocalDownloadItem> = withContext(Dispatchers.IO) {
        val list = mutableListOf<LocalDownloadItem>()
        dbHelper.readableDatabase.rawQuery(
            "SELECT id, url, filename, mime_type, total_bytes, downloaded_bytes, status, file_uri, created_at FROM downloads ORDER BY created_at DESC",
            null
        ).use { c ->
            while (c.moveToNext()) {
                list.add(
                    LocalDownloadItem(
                        id = c.getLong(0),
                        url = c.getString(1),
                        filename = c.getString(2),
                        mimeType = c.getString(3),
                        totalBytes = c.getLong(4),
                        downloadedBytes = c.getLong(5),
                        status = c.getString(6),
                        fileUri = c.getString(7),
                        createdAt = c.getLong(8),
                    )
                )
            }
        }
        list
    }

    suspend fun deleteDownload(id: Long) = withContext(Dispatchers.IO) {
        dbHelper.writableDatabase.delete("downloads", "id=?", arrayOf(id.toString()))
    }
}
