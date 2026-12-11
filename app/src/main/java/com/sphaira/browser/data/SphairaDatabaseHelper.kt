package com.sphaira.browser.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

class SphairaDatabaseHelper(context: Context) :
    SQLiteOpenHelper(context.applicationContext, DB_NAME, null, DB_VERSION) {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE bookmarks (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                title TEXT NOT NULL,
                url TEXT NOT NULL UNIQUE,
                folder TEXT NOT NULL DEFAULT '',
                created_at INTEGER NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX idx_bookmarks_url ON bookmarks(url)")

        db.execSQL(
            """
            CREATE TABLE speed_dial (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                title TEXT NOT NULL,
                url TEXT NOT NULL,
                color_hex TEXT NOT NULL,
                sort_order INTEGER NOT NULL DEFAULT 0
            )
            """.trimIndent()
        )

        db.execSQL(
            """
            CREATE TABLE history (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                title TEXT NOT NULL,
                url TEXT NOT NULL,
                visited_at INTEGER NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX idx_history_visited ON history(visited_at DESC)")

        db.execSQL(
            """
            CREATE TABLE site_shields (
                host TEXT PRIMARY KEY,
                shields_enabled INTEGER NOT NULL DEFAULT 1,
                block_ads INTEGER NOT NULL DEFAULT 1,
                block_popups INTEGER NOT NULL DEFAULT 1,
                block_scripts INTEGER NOT NULL DEFAULT 0,
                https_only INTEGER NOT NULL DEFAULT 1,
                desktop_mode INTEGER NOT NULL DEFAULT 0,
                force_dark INTEGER
            )
            """.trimIndent()
        )

        db.execSQL(
            """
            CREATE TABLE custom_cosmetic_rules (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                host TEXT NOT NULL,
                selector TEXT NOT NULL,
                enabled INTEGER NOT NULL DEFAULT 1,
                created_at INTEGER NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX idx_cosmetic_host ON custom_cosmetic_rules(host)")

        db.execSQL(
            """
            CREATE TABLE filter_subscriptions (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                name TEXT NOT NULL,
                url TEXT NOT NULL UNIQUE,
                enabled INTEGER NOT NULL DEFAULT 1,
                rule_count INTEGER NOT NULL DEFAULT 0,
                last_updated INTEGER NOT NULL DEFAULT 0,
                local_file TEXT NOT NULL DEFAULT '',
                built_in INTEGER NOT NULL DEFAULT 0
            )
            """.trimIndent()
        )

        db.execSQL(
            """
            CREATE TABLE userscripts (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                name TEXT NOT NULL,
                description TEXT NOT NULL DEFAULT '',
                match_patterns TEXT NOT NULL DEFAULT '*://*/*',
                exclude_patterns TEXT NOT NULL DEFAULT '',
                run_at TEXT NOT NULL DEFAULT 'document-end',
                code TEXT NOT NULL,
                enabled INTEGER NOT NULL DEFAULT 1,
                updated_at INTEGER NOT NULL
            )
            """.trimIndent()
        )

        db.execSQL(
            """
            CREATE TABLE downloads (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                url TEXT NOT NULL,
                filename TEXT NOT NULL,
                mime_type TEXT NOT NULL,
                total_bytes INTEGER NOT NULL DEFAULT 0,
                downloaded_bytes INTEGER NOT NULL DEFAULT 0,
                status TEXT NOT NULL,
                file_uri TEXT NOT NULL DEFAULT '',
                created_at INTEGER NOT NULL
            )
            """.trimIndent()
        )

        seedDefaults(db)
    }

    private fun seedDefaults(db: SQLiteDatabase) {
        val defaultDials = listOf(
            Triple("DuckDuckGo", "https://duckduckgo.com", "#C2410C"),
            Triple("Wikipedia", "https://en.wikipedia.org", "#2563EB"),
            Triple("GitHub", "https://github.com", "#27272A"),
            Triple("YouTube", "https://m.youtube.com", "#DC2626"),
            Triple("Brave Search", "https://search.brave.com", "#EA580C"),
            Triple("Adblock Test", "https://d3ward.github.io/toolz/adblock", "#047857"),
            Triple("DNS Leak", "https://1.1.1.1/help", "#6D28D9"),
        )
        defaultDials.forEachIndexed { idx, (title, url, color) ->
            val cv = ContentValues().apply {
                put("title", title)
                put("url", url)
                put("color_hex", color)
                put("sort_order", idx)
            }
            db.insert("speed_dial", null, cv)
        }

        val defaultFilters = listOf<Array<Any>>(
            arrayOf("Sphaira Core + Anti-Adblock", "asset://filters/core_ads_trackers.txt", 1, 650, "core_ads_trackers.txt", 1),
            arrayOf("AdGuard Mobile Ads", "https://filters.adtidy.org/extension/ublock/filters/11.txt", 1, 0, "adguard_mobile.txt", 0),
            arrayOf("AdGuard Tracking Protection", "https://filters.adtidy.org/extension/ublock/filters/3.txt", 1, 0, "adguard_tracking.txt", 0),
            arrayOf("EasyList", "https://easylist.to/easylist/easylist.txt", 1, 0, "easylist.txt", 0),
            arrayOf("EasyPrivacy", "https://easylist.to/easylist/easyprivacy.txt", 1, 0, "easyprivacy.txt", 0),
            arrayOf("uBlock Origin Filters", "https://ublockorigin.github.io/uAssets/filters/filters.txt", 1, 0, "ubo_filters.txt", 0),
            arrayOf("ABPindo (Indonesia)", "https://raw.githubusercontent.com/ABPindo/indonesianadblockrules/master/subscriptions/abpindo.txt", 1, 0, "abpindo.txt", 0),
            arrayOf("Peter Lowe's Ad & Tracker List", "https://pgl.yoyo.org/adservers/serverlist.php?hostformat=adblockplus&showintro=1&mimetype=plaintext", 1, 0, "peter_lowe.txt", 0),
            arrayOf("OISD Small", "https://small.oisd.nl/", 1, 0, "oisd_small.txt", 0),
            arrayOf("Fanboy Annoyances", "https://secure.fanboy.co.nz/fanboy-annoyance.txt", 0, 0, "fanboy_annoyance.txt", 0),
        )
        defaultFilters.forEach { row ->
            val cv = ContentValues().apply {
                put("name", row[0] as String)
                put("url", row[1] as String)
                put("enabled", row[2] as Int)
                put("rule_count", row[3] as Int)
                put("last_updated", 0L)
                put("local_file", row[4] as String)
                put("built_in", row[5] as Int)
            }
            db.insert("filter_subscriptions", null, cv)
        }
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) {
            // Enable core Brave/uBO-grade filter lists on existing installs and add uBO, ABPindo, Peter Lowe
            db.execSQL("UPDATE filter_subscriptions SET enabled=1 WHERE local_file IN ('adguard_mobile.txt','easylist.txt','easyprivacy.txt')")
            db.execSQL("UPDATE filter_subscriptions SET name='Sphaira Core + Anti-Adblock', rule_count=450 WHERE built_in=1")
            val added = listOf(
                Triple("uBlock Origin Filters", "https://ublockorigin.github.io/uAssets/filters/filters.txt", "ubo_filters.txt"),
                Triple("ABPindo (Indonesia)", "https://raw.githubusercontent.com/ABPindo/indonesianadblockrules/master/subscriptions/abpindo.txt", "abpindo.txt"),
                Triple("Peter Lowe's Ad & Tracker List", "https://pgl.yoyo.org/adservers/serverlist.php?hostformat=adblockplus&showintro=1&mimetype=plaintext", "peter_lowe.txt"),
            )
            added.forEach { (name, url, localFile) ->
                val cv = ContentValues().apply {
                    put("name", name)
                    put("url", url)
                    put("enabled", 1)
                    put("rule_count", 0)
                    put("last_updated", 0L)
                    put("local_file", localFile)
                    put("built_in", 0)
                }
                db.insertWithOnConflict("filter_subscriptions", null, cv, SQLiteDatabase.CONFLICT_IGNORE)
            }
        }
        if (oldVersion < 3) {
            db.execSQL("UPDATE filter_subscriptions SET enabled=1 WHERE local_file='oisd_small.txt'")
            db.execSQL("UPDATE filter_subscriptions SET rule_count=650 WHERE built_in=1")
            val cv = ContentValues().apply {
                put("name", "AdGuard Tracking Protection")
                put("url", "https://filters.adtidy.org/extension/ublock/filters/3.txt")
                put("enabled", 1)
                put("rule_count", 0)
                put("last_updated", 0L)
                put("local_file", "adguard_tracking.txt")
                put("built_in", 0)
            }
            db.insertWithOnConflict("filter_subscriptions", null, cv, SQLiteDatabase.CONFLICT_IGNORE)
        }
    }

    companion object {
        private const val DB_NAME = "sphaira.db"
        private const val DB_VERSION = 3
    }
}
