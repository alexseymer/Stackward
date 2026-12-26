package dev.stackward.vuln.feed

import com.google.gson.stream.JsonReader
import com.google.gson.stream.JsonToken
import java.io.InputStream
import java.io.InputStreamReader
import java.nio.charset.StandardCharsets

/**
 * Streams an uncompressed NVD JSON 2.0 feed.
 * For each CVE, emits at most one [ScoreRecord] per [ScoreOrigin], preferring
 * CVSS 3.1, then 3.0, then 4.0, then 2.0. Fields that are not scores are skipped.
 * When [wanted] is non-null, CVEs outside that set are not emitted.
 */
object NvdScoreParser {

    fun parse(input: InputStream, sink: (ScoreRecord) -> Unit, wanted: Set<String>? = null) {
        JsonReader(InputStreamReader(input, StandardCharsets.UTF_8)).use { reader ->
            reader.beginObject()
            while (reader.hasNext()) {
                when (reader.nextName()) {
                    "vulnerabilities" -> readVulnerabilities(reader, sink, wanted)
                    else -> reader.skipValue()
                }
            }
            reader.endObject()
        }
    }

    private fun readVulnerabilities(
        reader: JsonReader,
        sink: (ScoreRecord) -> Unit,
        wanted: Set<String>?,
    ) {
        reader.beginArray()
        while (reader.hasNext()) {
            readVulnerability(reader, sink, wanted)
        }
        reader.endArray()
    }

    private fun readVulnerability(reader: JsonReader, sink: (ScoreRecord) -> Unit, wanted: Set<String>?) {
        reader.beginObject()
        while (reader.hasNext()) {
            when (reader.nextName()) {
                "cve" -> readCve(reader, wanted).forEach(sink)
                else -> reader.skipValue()
            }
        }
        reader.endObject()
    }

    private fun readCve(reader: JsonReader, wanted: Set<String>?): List<ScoreRecord> {
        reader.beginObject()
        var id: String? = null
        var primary: Candidate? = null
        var secondary: Candidate? = null
        var skipRest = false
        while (reader.hasNext()) {
            val name = reader.nextName()
            if (skipRest) {
                reader.skipValue()
                continue
            }
            when (name) {
                "id" -> {
                    val text = nextStringOrNull(reader)
                    id = text
                    if (wanted != null && (text == null || text !in wanted)) skipRest = true
                }
                "metrics" -> {
                    val seenId = id
                    if (seenId != null && wanted != null && seenId !in wanted) {
                        reader.skipValue()
                    } else {
                        val picked = readMetrics(reader)
                        primary = picked.first
                        secondary = picked.second
                    }
                }
                else -> reader.skipValue()
            }
        }
        reader.endObject()
        val cveId = id ?: return emptyList()
        if (wanted != null && cveId !in wanted) return emptyList()
        val out = ArrayList<ScoreRecord>(2)
        primary?.let { out.add(it.toRecord(cveId)) }
        secondary?.let { out.add(it.toRecord(cveId)) }
        return out
    }

    private fun readMetrics(reader: JsonReader): Pair<Candidate?, Candidate?> {
        var primary: Candidate? = null
        var secondary: Candidate? = null
        reader.beginObject()
        while (reader.hasNext()) {
            val name = reader.nextName()
            val version = metricVersion(name)
            if (version == null) {
                reader.skipValue()
                continue
            }
            val rank = cvssVersionRank(version)
            reader.beginArray()
            while (reader.hasNext()) {
                val metric = readMetric(reader, version, rank) ?: continue
                when (metric.origin) {
                    ScoreOrigin.NVD_PRIMARY -> {
                        val current = primary
                        if (current == null || metric.rank > current.rank) primary = metric
                    }
                    ScoreOrigin.CNA_SECONDARY -> {
                        val current = secondary
                        if (current == null || metric.rank > current.rank) secondary = metric
                    }
                }
            }
            reader.endArray()
        }
        reader.endObject()
        return primary to secondary
    }

    private fun readMetric(reader: JsonReader, version: String, rank: Int): Candidate? {
        if (reader.peek() != JsonToken.BEGIN_OBJECT) {
            reader.skipValue()
            return null
        }
        reader.beginObject()
        var type: String? = null
        var score: Double? = null
        var vector: String? = null
        while (reader.hasNext()) {
            when (reader.nextName()) {
                "type" -> type = nextStringOrNull(reader)
                "cvssData" -> {
                    val data = readCvssData(reader)
                    score = data.first
                    vector = data.second
                }
                else -> reader.skipValue()
            }
        }
        reader.endObject()
        val origin = when (type) {
            "Primary" -> ScoreOrigin.NVD_PRIMARY
            "Secondary" -> ScoreOrigin.CNA_SECONDARY
            else -> null
        } ?: return null
        val baseScore = score ?: return null
        val vectorString = vector ?: return null
        if (vectorString.isEmpty()) return null
        return Candidate(version, baseScore, vectorString, origin, rank)
    }

    private fun readCvssData(reader: JsonReader): Pair<Double?, String?> {
        if (reader.peek() != JsonToken.BEGIN_OBJECT) {
            reader.skipValue()
            return null to null
        }
        reader.beginObject()
        var score: Double? = null
        var vector: String? = null
        while (reader.hasNext()) {
            when (reader.nextName()) {
                "baseScore" -> score = nextDoubleOrNull(reader)
                "vectorString" -> vector = nextStringOrNull(reader)
                else -> reader.skipValue()
            }
        }
        reader.endObject()
        return score to vector
    }

    private fun metricVersion(name: String): String? = when (name) {
        "cvssMetricV31" -> "3.1"
        "cvssMetricV30" -> "3.0"
        "cvssMetricV40" -> "4.0"
        "cvssMetricV2" -> "2.0"
        else -> null
    }

    private fun nextStringOrNull(reader: JsonReader): String? {
        return when (reader.peek()) {
            JsonToken.STRING, JsonToken.NUMBER -> reader.nextString()
            JsonToken.NULL -> {
                reader.nextNull()
                null
            }
            else -> {
                reader.skipValue()
                null
            }
        }
    }

    private fun nextDoubleOrNull(reader: JsonReader): Double? {
        return when (reader.peek()) {
            JsonToken.NUMBER, JsonToken.STRING -> reader.nextDouble()
            JsonToken.NULL -> {
                reader.nextNull()
                null
            }
            else -> {
                reader.skipValue()
                null
            }
        }
    }

    private data class Candidate(
        val version: String,
        val score: Double,
        val vector: String,
        val origin: ScoreOrigin,
        val rank: Int,
    ) {
        fun toRecord(cveId: String) = ScoreRecord(cveId, version, score, vector, origin)
    }
}
