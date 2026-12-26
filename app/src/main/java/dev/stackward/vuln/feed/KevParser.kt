package dev.stackward.vuln.feed

import com.google.gson.stream.JsonReader
import com.google.gson.stream.JsonToken
import java.io.InputStream
import java.io.InputStreamReader
import java.nio.charset.StandardCharsets

/** Streams the CISA Known Exploited Vulnerabilities catalog. */
object KevParser {

    fun parse(input: InputStream): KevCatalog {
        JsonReader(InputStreamReader(input, StandardCharsets.UTF_8)).use { reader ->
            var catalogVersion = ""
            var dateReleased = ""
            val entries = ArrayList<KevEntry>()
            reader.beginObject()
            while (reader.hasNext()) {
                when (reader.nextName()) {
                    "catalogVersion" -> catalogVersion = nextText(reader)
                    "dateReleased" -> dateReleased = nextText(reader)
                    "vulnerabilities" -> readEntries(reader, entries)
                    else -> reader.skipValue()
                }
            }
            reader.endObject()
            return KevCatalog(catalogVersion, dateReleased, entries)
        }
    }

    private fun readEntries(reader: JsonReader, into: MutableList<KevEntry>) {
        reader.beginArray()
        while (reader.hasNext()) {
            val entry = readEntry(reader)
            if (entry.cveId.isNotEmpty()) into.add(entry)
        }
        reader.endArray()
    }

    private fun readEntry(reader: JsonReader): KevEntry {
        reader.beginObject()
        var cveId = ""
        var dateAdded = ""
        var ransomware = false
        while (reader.hasNext()) {
            when (reader.nextName()) {
                "cveID" -> cveId = nextText(reader)
                "dateAdded" -> dateAdded = nextText(reader)
                "knownRansomwareCampaignUse" -> {
                    ransomware = nextText(reader).equals("Known", ignoreCase = true)
                }
                else -> reader.skipValue()
            }
        }
        reader.endObject()
        return KevEntry(cveId, dateAdded, ransomware)
    }

    private fun nextText(reader: JsonReader): String {
        return when (reader.peek()) {
            JsonToken.STRING, JsonToken.NUMBER -> reader.nextString()
            JsonToken.NULL -> {
                reader.nextNull()
                ""
            }
            else -> {
                reader.skipValue()
                ""
            }
        }
    }
}
