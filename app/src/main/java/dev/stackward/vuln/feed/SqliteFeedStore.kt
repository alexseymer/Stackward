package dev.stackward.vuln.feed

import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

/**
 * Feed tables on the phone. Not unit-tested on the JVM: Android's SQLite is not available there.
 * Queries bind every value. `IN` lists are chunked so a large package set stays under SQLite's variable cap.
 */
class SqliteFeedStore(context: Context, name: String = DB_NAME) :
    SQLiteOpenHelper(context, name, null, DB_VERSION),
    FeedStore {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE affected (
                cve_id TEXT NOT NULL,
                ecosystem TEXT NOT NULL,
                package_name TEXT NOT NULL,
                introduced TEXT,
                fixed TEXT,
                urgency TEXT,
                source_id TEXT NOT NULL,
                modified TEXT NOT NULL,
                PRIMARY KEY (source_id, ecosystem, package_name, cve_id)
            )
            """.trimIndent(),
        )
        db.execSQL("CREATE INDEX idx_affected_eco_pkg ON affected(ecosystem, package_name)")
        db.execSQL("CREATE INDEX idx_affected_cve ON affected(cve_id)")
        db.execSQL("CREATE INDEX idx_affected_source ON affected(source_id)")
        db.execSQL(
            """
            CREATE TABLE scores (
                cve_id TEXT NOT NULL,
                cvss_version TEXT NOT NULL,
                base_score REAL NOT NULL,
                vector TEXT NOT NULL,
                origin TEXT NOT NULL,
                PRIMARY KEY (cve_id, origin)
            )
            """.trimIndent(),
        )
        db.execSQL("CREATE INDEX idx_scores_cve ON scores(cve_id)")
        db.execSQL(
            """
            CREATE TABLE kev (
                cve_id TEXT PRIMARY KEY,
                date_added TEXT NOT NULL,
                ransomware INTEGER NOT NULL
            )
            """.trimIndent(),
        )
        db.execSQL(
            """
            CREATE TABLE meta (
                key TEXT PRIMARY KEY,
                value TEXT NOT NULL
            )
            """.trimIndent(),
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (newVersion <= oldVersion) return
        db.execSQL("DROP TABLE IF EXISTS affected")
        db.execSQL("DROP TABLE IF EXISTS scores")
        db.execSQL("DROP TABLE IF EXISTS kev")
        db.execSQL("DROP TABLE IF EXISTS meta")
        onCreate(db)
    }

    override fun upsertAffected(batch: List<AffectedRecord>) {
        if (batch.isEmpty()) return
        inTransaction { db ->
            val stmt = db.compileStatement(
                """
                INSERT OR REPLACE INTO affected
                    (cve_id, ecosystem, package_name, introduced, fixed, urgency, source_id, modified)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                """.trimIndent(),
            )
            try {
                for (record in batch) {
                    stmt.clearBindings()
                    stmt.bindString(1, record.cveId)
                    stmt.bindString(2, record.ecosystem)
                    stmt.bindString(3, record.packageName)
                    bindNullable(stmt, 4, record.introduced)
                    bindNullable(stmt, 5, record.fixed)
                    bindNullable(stmt, 6, record.urgency)
                    stmt.bindString(7, record.sourceId)
                    stmt.bindString(8, record.modified)
                    stmt.executeInsert()
                }
            } finally {
                stmt.close()
            }
        }
    }

    override fun deleteAffectedBySource(ids: Collection<String>) {
        if (ids.isEmpty()) return
        inTransaction { db ->
            for (chunk in ids.distinct().chunked(IN_CHUNK)) {
                val placeholders = placeholders(chunk.size)
                db.execSQL(
                    "DELETE FROM affected WHERE source_id IN ($placeholders)",
                    sqlArgs(chunk),
                )
            }
        }
    }

    override fun deleteAffectedBySourcePrefix(prefix: String) {
        val pattern = likePrefix(prefix)
        writableDatabase.delete("affected", "source_id LIKE ? ESCAPE '\\'", arrayOf(pattern))
    }

    override fun replaceKev(catalog: KevCatalog) {
        inTransaction { db ->
            db.delete("kev", null, null)
            val stmt = db.compileStatement(
                "INSERT OR REPLACE INTO kev (cve_id, date_added, ransomware) VALUES (?, ?, ?)",
            )
            try {
                for (entry in catalog.entries) {
                    if (entry.cveId.isEmpty()) continue
                    stmt.clearBindings()
                    stmt.bindString(1, entry.cveId)
                    stmt.bindString(2, entry.dateAdded)
                    stmt.bindLong(3, if (entry.ransomware) 1L else 0L)
                    stmt.executeInsert()
                }
            } finally {
                stmt.close()
            }
        }
    }

    override fun upsertScores(batch: List<ScoreRecord>) {
        if (batch.isEmpty()) return
        inTransaction { db ->
            val stmt = db.compileStatement(
                """
                INSERT OR REPLACE INTO scores
                    (cve_id, cvss_version, base_score, vector, origin)
                VALUES (?, ?, ?, ?, ?)
                """.trimIndent(),
            )
            try {
                for (record in batch) {
                    stmt.clearBindings()
                    stmt.bindString(1, record.cveId)
                    stmt.bindString(2, record.cvssVersion)
                    stmt.bindDouble(3, record.baseScore)
                    stmt.bindString(4, record.vector)
                    stmt.bindString(5, record.origin.name)
                    stmt.executeInsert()
                }
            } finally {
                stmt.close()
            }
        }
    }

    override fun getMeta(key: String): String? {
        readableDatabase.query(
            "meta",
            arrayOf("value"),
            "key = ?",
            arrayOf(key),
            null,
            null,
            null,
        ).use { cursor ->
            if (!cursor.moveToFirst()) return null
            return cursor.stringOrNull(0)
        }
    }

    override fun setMeta(key: String, value: String) {
        inTransaction { db ->
            val stmt = db.compileStatement("INSERT OR REPLACE INTO meta (key, value) VALUES (?, ?)")
            try {
                stmt.bindString(1, key)
                stmt.bindString(2, value)
                stmt.executeInsert()
            } finally {
                stmt.close()
            }
        }
    }

    override fun affectedFor(ecosystem: String, packageNames: Collection<String>): List<AffectedRecord> {
        if (packageNames.isEmpty()) return emptyList()
        val out = ArrayList<AffectedRecord>()
        val db = readableDatabase
        for (chunk in packageNames.distinct().chunked(IN_CHUNK)) {
            val placeholders = placeholders(chunk.size)
            val args = Array(chunk.size + 1) { index ->
                if (index == 0) ecosystem else chunk[index - 1]
            }
            db.query(
                "affected",
                AFFECTED_COLUMNS,
                "ecosystem = ? AND package_name IN ($placeholders)",
                args,
                null,
                null,
                null,
            ).use { cursor ->
                while (cursor.moveToNext()) out.add(readAffected(cursor))
            }
        }
        return out
    }

    override fun scoresFor(cveIds: Collection<String>): Map<String, List<ScoreRecord>> {
        if (cveIds.isEmpty()) return emptyMap()
        val grouped = LinkedHashMap<String, MutableList<ScoreRecord>>()
        val db = readableDatabase
        for (chunk in cveIds.distinct().chunked(IN_CHUNK)) {
            val placeholders = placeholders(chunk.size)
            db.query(
                "scores",
                SCORE_COLUMNS,
                "cve_id IN ($placeholders)",
                chunk.toTypedArray(),
                null,
                null,
                null,
            ).use { cursor ->
                while (cursor.moveToNext()) {
                    val record = readScore(cursor)
                    grouped.getOrPut(record.cveId) { ArrayList() }.add(record)
                }
            }
        }
        return grouped.mapValues { (_, rows) -> rows.toList() }
    }

    override fun kevFor(cveIds: Collection<String>): Map<String, KevEntry> {
        if (cveIds.isEmpty()) return emptyMap()
        val out = LinkedHashMap<String, KevEntry>()
        val db = readableDatabase
        for (chunk in cveIds.distinct().chunked(IN_CHUNK)) {
            val placeholders = placeholders(chunk.size)
            db.query(
                "kev",
                KEV_COLUMNS,
                "cve_id IN ($placeholders)",
                chunk.toTypedArray(),
                null,
                null,
                null,
            ).use { cursor ->
                while (cursor.moveToNext()) {
                    val entry = readKev(cursor)
                    out[entry.cveId] = entry
                }
            }
        }
        return out
    }

    private fun inTransaction(block: (SQLiteDatabase) -> Unit) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            block(db)
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    private fun readAffected(cursor: Cursor) = AffectedRecord(
        cveId = cursor.getString(0),
        ecosystem = cursor.getString(1),
        packageName = cursor.getString(2),
        introduced = cursor.stringOrNull(3),
        fixed = cursor.stringOrNull(4),
        urgency = cursor.stringOrNull(5),
        sourceId = cursor.getString(6),
        modified = cursor.getString(7),
    )

    private fun readScore(cursor: Cursor) = ScoreRecord(
        cveId = cursor.getString(0),
        cvssVersion = cursor.getString(1),
        baseScore = cursor.getDouble(2),
        vector = cursor.getString(3),
        origin = ScoreOrigin.valueOf(cursor.getString(4)),
    )

    private fun readKev(cursor: Cursor) = KevEntry(
        cveId = cursor.getString(0),
        dateAdded = cursor.getString(1),
        ransomware = cursor.getLong(2) != 0L,
    )

    private fun Cursor.stringOrNull(index: Int): String? =
        if (isNull(index)) null else getString(index)

    companion object {
        private const val DB_NAME = "stackward_feeds.db"
        private const val DB_VERSION = 1
        private const val IN_CHUNK = 400

        private val AFFECTED_COLUMNS = arrayOf(
            "cve_id",
            "ecosystem",
            "package_name",
            "introduced",
            "fixed",
            "urgency",
            "source_id",
            "modified",
        )
        private val SCORE_COLUMNS = arrayOf("cve_id", "cvss_version", "base_score", "vector", "origin")
        private val KEV_COLUMNS = arrayOf("cve_id", "date_added", "ransomware")

        private fun placeholders(count: Int): String = List(count) { "?" }.joinToString(",")

        private fun sqlArgs(values: List<String>): Array<Any?> = Array(values.size) { values[it] }

        private fun bindNullable(stmt: android.database.sqlite.SQLiteStatement, index: Int, value: String?) {
            if (value == null) stmt.bindNull(index) else stmt.bindString(index, value)
        }

        private fun likePrefix(prefix: String): String {
            val out = StringBuilder(prefix.length + 1)
            for (ch in prefix) {
                if (ch == '%' || ch == '_' || ch == '\\') out.append('\\')
                out.append(ch)
            }
            out.append('%')
            return out.toString()
        }
    }
}
