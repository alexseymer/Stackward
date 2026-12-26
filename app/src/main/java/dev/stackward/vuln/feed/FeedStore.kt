package dev.stackward.vuln.feed

/**
 * Local vulnerability feed tables. Public feed data only; not the encrypted host inventory.
 */
interface FeedStore {
    fun upsertAffected(batch: List<AffectedRecord>)
    fun deleteAffectedBySource(ids: Collection<String>)

    /** Deletes every affected row whose source id starts with [prefix]. Used by a Debian full reload. */
    fun deleteAffectedBySourcePrefix(prefix: String)
    fun replaceKev(catalog: KevCatalog)
    fun upsertScores(batch: List<ScoreRecord>)
    fun getMeta(key: String): String?
    fun setMeta(key: String, value: String)
    fun affectedFor(ecosystem: String, packageNames: Collection<String>): List<AffectedRecord>
    fun scoresFor(cveIds: Collection<String>): Map<String, List<ScoreRecord>>
    fun kevFor(cveIds: Collection<String>): Map<String, KevEntry>
}

/** Process-local store used by unit tests and by callers that do not have SQLite. */
class InMemoryFeedStore : FeedStore {
    private val lock = Any()
    private val affected = ArrayList<AffectedRecord>()
    private val scores = ArrayList<ScoreRecord>()
    private val kev = LinkedHashMap<String, KevEntry>()
    private val meta = HashMap<String, String>()

    override fun upsertAffected(batch: List<AffectedRecord>) = synchronized(lock) {
        for (record in batch) {
            affected.removeAll { sameAffected(it, record) }
            affected.add(record)
        }
    }

    override fun deleteAffectedBySource(ids: Collection<String>) {
        if (ids.isEmpty()) return
        synchronized(lock) {
            val drop = ids.toSet()
            affected.removeAll { it.sourceId in drop }
        }
    }

    override fun deleteAffectedBySourcePrefix(prefix: String) {
        synchronized(lock) {
            affected.removeAll { it.sourceId.startsWith(prefix) }
        }
    }

    override fun replaceKev(catalog: KevCatalog) = synchronized(lock) {
        kev.clear()
        for (entry in catalog.entries) {
            if (entry.cveId.isNotEmpty()) kev[entry.cveId] = entry
        }
    }

    override fun upsertScores(batch: List<ScoreRecord>) = synchronized(lock) {
        for (record in batch) {
            scores.removeAll { it.cveId == record.cveId && it.origin == record.origin }
            scores.add(record)
        }
    }

    override fun getMeta(key: String): String? = synchronized(lock) { meta[key] }

    override fun setMeta(key: String, value: String) = synchronized(lock) {
        meta[key] = value
    }

    override fun affectedFor(ecosystem: String, packageNames: Collection<String>): List<AffectedRecord> =
        synchronized(lock) {
            if (packageNames.isEmpty()) return emptyList()
            val names = packageNames.toSet()
            affected.filter { it.ecosystem == ecosystem && it.packageName in names }.toList()
        }

    override fun scoresFor(cveIds: Collection<String>): Map<String, List<ScoreRecord>> = synchronized(lock) {
        if (cveIds.isEmpty()) return emptyMap()
        val wanted = cveIds.toSet()
        scores.filter { it.cveId in wanted }
            .groupBy { it.cveId }
            .mapValues { (_, rows) -> rows.toList() }
    }

    override fun kevFor(cveIds: Collection<String>): Map<String, KevEntry> = synchronized(lock) {
        if (cveIds.isEmpty()) return emptyMap()
        val out = LinkedHashMap<String, KevEntry>()
        for (id in cveIds) {
            val entry = kev[id] ?: continue
            out[id] = entry
        }
        out
    }

    private fun sameAffected(left: AffectedRecord, right: AffectedRecord): Boolean =
        left.sourceId == right.sourceId &&
            left.ecosystem == right.ecosystem &&
            left.packageName == right.packageName &&
            left.cveId == right.cveId
}
