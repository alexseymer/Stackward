package dev.stackward.vuln.feed

import org.json.JSONArray
import org.json.JSONObject

/**
 * Parses one OSV JSON document from the Debian export.
 * Only `DEBIAN-CVE-*` ids are imported; DSA, DLA and DTSA entries return an empty list.
 * CVE ids are taken from `upstream`, not `aliases`.
 */
object OsvDebianParser {

    fun parse(json: String, wantedEcosystems: Set<String>): List<AffectedRecord> {
        if (wantedEcosystems.isEmpty()) return emptyList()
        val root = JSONObject(json)
        val sourceId = root.optString("id", "")
        if (!sourceId.startsWith(DEBIAN_CVE_PREFIX)) return emptyList()
        val cveId = firstUpstreamCve(root.optJSONArray("upstream")) ?: return emptyList()
        val modified = root.optString("modified", "")
        // Withdrawn upstream: no longer a finding.
        if (root.optString("withdrawn", "").isNotEmpty()) return emptyList()
        val affected = root.optJSONArray("affected") ?: return emptyList()
        val out = ArrayList<AffectedRecord>()
        for (i in 0 until affected.length()) {
            val item = affected.optJSONObject(i) ?: continue
            val record = toRecord(item, cveId, sourceId, modified, wantedEcosystems) ?: continue
            out.add(record)
        }
        return out
    }

    private fun toRecord(
        item: JSONObject,
        cveId: String,
        sourceId: String,
        modified: String,
        wantedEcosystems: Set<String>,
    ): AffectedRecord? {
        val pkg = item.optJSONObject("package") ?: return null
        val ecosystem = pkg.optString("ecosystem", "")
        val packageName = pkg.optString("name", "")
        if (ecosystem.isEmpty() || packageName.isEmpty()) return null
        if (ecosystem !in wantedEcosystems) return null
        val bounds = firstAffectedBounds(item.optJSONArray("ranges")) ?: return null
        val urgency = urgencyOf(item)
        return AffectedRecord(
            cveId = cveId,
            ecosystem = ecosystem,
            packageName = packageName,
            introduced = bounds.introduced,
            fixed = bounds.fixed,
            urgency = urgency,
            sourceId = sourceId,
            modified = modified,
        )
    }

    private fun firstUpstreamCve(upstream: JSONArray?): String? {
        if (upstream == null) return null
        for (i in 0 until upstream.length()) {
            if (upstream.isNull(i)) continue
            val value = upstream.optString(i, "")
            if (value.startsWith("CVE-")) return value
        }
        return null
    }

    /**
     * Uses the first ECOSYSTEM range that is actually affected.
     * A `fixed` event of `"0"` means the package is not affected and that range is skipped.
     */
    private fun firstAffectedBounds(ranges: JSONArray?): Bounds? {
        if (ranges == null) return null
        for (i in 0 until ranges.length()) {
            val range = ranges.optJSONObject(i) ?: continue
            if (range.optString("type", "") != "ECOSYSTEM") continue
            val bounds = boundsOf(range.optJSONArray("events")) ?: continue
            return bounds
        }
        return null
    }

    private fun boundsOf(events: JSONArray?): Bounds? {
        if (events == null) return Bounds(null, null)
        var introduced: String? = null
        var fixed: String? = null
        for (i in 0 until events.length()) {
            val event = events.optJSONObject(i) ?: continue
            if (introduced == null && event.has("introduced") && !event.isNull("introduced")) {
                introduced = event.optString("introduced", "")
            }
            if (event.has("fixed") && !event.isNull("fixed")) {
                val value = event.optString("fixed", "")
                if (value == "0") return null
                fixed = value
            }
        }
        return Bounds(introduced, fixed)
    }

    private fun urgencyOf(item: JSONObject): String? {
        val specific = item.optJSONObject("ecosystem_specific") ?: return null
        if (!specific.has("urgency") || specific.isNull("urgency")) return null
        return specific.optString("urgency", "")
    }

    private data class Bounds(val introduced: String?, val fixed: String?)

    private const val DEBIAN_CVE_PREFIX = "DEBIAN-CVE-"
}
