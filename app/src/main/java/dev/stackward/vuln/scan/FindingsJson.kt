package dev.stackward.vuln.scan

import dev.stackward.vuln.severity.Severity
import dev.stackward.vuln.severity.SeverityBand
import dev.stackward.vuln.severity.SeveritySource
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/** Stored scan JSON that is not a schema-1 findings document. */
class FindingsParseException(message: String) : Exception(message)

/** Lossless JSON for [ScanResult] (schema 1). Unknown notices are skipped; unknown bands become [SeverityBand.UNSCORED]. */
object FindingsJson {

    const val SCHEMA = 1

    fun toJson(result: ScanResult): String = JSONObject().apply {
        put("schema", SCHEMA)
        put("status", result.status.name)
        putNullable("reason", result.reason)
        putNullable("ecosystem", result.ecosystem)
        put("findings", JSONArray().apply { result.findings.forEach { put(findingToJson(it)) } })
        put(
            "countsByBand",
            JSONObject().apply {
                for (band in SeverityBand.entries) {
                    put(band.name, result.countsByBand[band] ?: 0)
                }
            },
        )
        put("kevCount", result.kevCount)
        put("notCoveredPackages", JSONArray().apply { result.notCoveredPackages.forEach { put(it) } })
        put("notices", JSONArray().apply { result.notices.forEach { put(it.name) } })
        put("inventoryTakenAt", result.inventoryTakenAt)
        putNullable("feedAsOf", result.feedAsOf)
        put("scannedAt", result.scannedAt)
    }.toString()

    fun fromJson(json: String): ScanResult {
        val trimmed = json.trim()
        if (trimmed.isEmpty()) {
            throw FindingsParseException("findings JSON is empty")
        }
        val root = try {
            JSONObject(trimmed)
        } catch (error: JSONException) {
            throw FindingsParseException("findings JSON is malformed: ${error.message}")
        }
        try {
            val schema = root.optInt("schema", -1)
            if (schema != SCHEMA) {
                throw FindingsParseException("findings JSON schema is not $SCHEMA")
            }
            val status = parseStatus(root.optString("status", ""))
            val findings = readFindings(root.optJSONArray("findings"))
            return ScanResult(
                status = status,
                reason = root.optNullableString("reason"),
                ecosystem = root.optNullableString("ecosystem"),
                findings = findings,
                countsByBand = readCounts(root.optJSONObject("countsByBand"), findings),
                kevCount = if (root.has("kevCount")) root.getInt("kevCount") else findings.count { it.kev },
                notCoveredPackages = readStringList(root.optJSONArray("notCoveredPackages")),
                notices = readNotices(root.optJSONArray("notices")),
                inventoryTakenAt = root.getLong("inventoryTakenAt"),
                feedAsOf = root.optNullableString("feedAsOf"),
                scannedAt = root.getLong("scannedAt"),
            )
        } catch (error: FindingsParseException) {
            throw error
        } catch (error: JSONException) {
            throw FindingsParseException("findings JSON is malformed: ${error.message}")
        } catch (error: IllegalArgumentException) {
            throw FindingsParseException("findings JSON is malformed: ${error.message}")
        }
    }

    private fun findingToJson(finding: Finding): JSONObject = JSONObject().apply {
        put("cveId", finding.cveId)
        put("sourcePackage", finding.sourcePackage)
        put("binaryPackages", JSONArray().apply { finding.binaryPackages.forEach { put(it) } })
        put("installedVersion", finding.installedVersion)
        putNullable("fixedVersion", finding.fixedVersion)
        put("severity", severityToJson(finding.severity))
        put("kev", finding.kev)
        putNullable("kevDateAdded", finding.kevDateAdded)
        put("ransomware", finding.ransomware)
        putNullable("urgency", finding.urgency)
        put("advice", finding.advice)
        put("isKernel", finding.isKernel)
    }

    private fun severityToJson(severity: Severity): JSONObject = JSONObject().apply {
        put("band", severity.band.name)
        if (severity.score != null) put("score", severity.score) else put("score", JSONObject.NULL)
        putNullable("cvssVersion", severity.cvssVersion)
        put("source", severity.source.name)
        putNullable("label", severity.label)
    }

    private fun readFindings(array: JSONArray?): List<Finding> {
        if (array == null) return emptyList()
        val out = ArrayList<Finding>(array.length())
        for (i in 0 until array.length()) {
            val obj = array.optJSONObject(i)
                ?: throw FindingsParseException("finding at index $i is not an object")
            out.add(readFinding(obj, i))
        }
        return out
    }

    private fun readFinding(obj: JSONObject, index: Int): Finding {
        val cveId = obj.optString("cveId", "")
        if (cveId.isEmpty()) {
            throw FindingsParseException("finding at index $index is missing cveId")
        }
        val sourcePackage = obj.optString("sourcePackage", "")
        val installedVersion = obj.optString("installedVersion", "")
        val fixedVersion = obj.optNullableString("fixedVersion")
        val binaries = readStringList(obj.optJSONArray("binaryPackages")).sorted()
        return Finding(
            cveId = cveId,
            sourcePackage = sourcePackage,
            binaryPackages = binaries,
            installedVersion = installedVersion,
            fixedVersion = fixedVersion,
            severity = readSeverity(obj.optJSONObject("severity")),
            kev = obj.optBoolean("kev", false),
            kevDateAdded = obj.optNullableString("kevDateAdded"),
            ransomware = obj.optBoolean("ransomware", false),
            urgency = obj.optNullableString("urgency"),
            advice = obj.optString("advice", Finding.adviceFor(sourcePackage, fixedVersion)),
            isKernel = obj.optBoolean("isKernel", false),
        )
    }

    private fun readSeverity(obj: JSONObject?): Severity {
        if (obj == null) {
            return Severity(
                band = SeverityBand.UNSCORED,
                score = null,
                cvssVersion = null,
                source = SeveritySource.NONE,
                label = null,
            )
        }
        val band = parseBand(obj.optString("band", ""))
        val score = if (!obj.has("score") || obj.isNull("score")) null else obj.getDouble("score")
        val source = parseSource(obj.optString("source", ""))
        return Severity(
            band = band,
            score = score,
            cvssVersion = obj.optNullableString("cvssVersion"),
            source = source,
            label = obj.optNullableString("label"),
        )
    }

    private fun readCounts(obj: JSONObject?, findings: List<Finding>): Map<SeverityBand, Int> {
        if (obj == null) return ScanResult.countsOf(findings)
        val counts = ScanResult.emptyCounts().toMutableMap()
        val keys = obj.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            val band = parseBand(key)
            counts[band] = (counts[band] ?: 0) + obj.optInt(key, 0)
        }
        return counts
    }

    private fun readNotices(array: JSONArray?): Set<ScanNotice> {
        if (array == null) return emptySet()
        val out = LinkedHashSet<ScanNotice>()
        for (i in 0 until array.length()) {
            val raw = array.optString(i, "")
            val notice = ScanNotice.entries.find { it.name == raw } ?: continue
            out.add(notice)
        }
        return out
    }

    private fun readStringList(array: JSONArray?): List<String> {
        if (array == null) return emptyList()
        val out = ArrayList<String>(array.length())
        for (i in 0 until array.length()) {
            out.add(array.optString(i, ""))
        }
        return out
    }

    private fun parseStatus(raw: String): ScanStatus =
        ScanStatus.entries.find { it.name == raw }
            ?: throw FindingsParseException("unknown scan status: $raw")

    private fun parseBand(raw: String): SeverityBand =
        SeverityBand.entries.find { it.name == raw } ?: SeverityBand.UNSCORED

    private fun parseSource(raw: String): SeveritySource =
        SeveritySource.entries.find { it.name == raw } ?: SeveritySource.NONE

    private fun JSONObject.putNullable(key: String, value: String?) {
        if (value == null) put(key, JSONObject.NULL) else put(key, value)
    }

    private fun JSONObject.optNullableString(key: String): String? {
        if (!has(key) || isNull(key)) return null
        val value = optString(key, "")
        return value
    }
}
