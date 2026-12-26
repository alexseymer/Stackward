package dev.stackward.vuln.inventory

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/** inventory.sh output that is not the JSON document PRD.md §5.5 defines. */
class InventoryParseException(message: String) : Exception(message)

object InventoryParser {

    /** Parses one inventory.sh document. Missing optional fields become empty values. */
    fun parse(json: String): Inventory {
        val trimmed = json.trim()
        if (trimmed.isEmpty()) {
            throw InventoryParseException("inventory JSON is empty")
        }
        val root = try {
            JSONObject(trimmed)
        } catch (error: JSONException) {
            throw InventoryParseException("inventory JSON is malformed: ${error.message}")
        }
        if (!root.has("packages") || root.isNull("packages")) {
            throw InventoryParseException("inventory JSON is missing the packages array")
        }
        val packages = try {
            root.getJSONArray("packages").toPackages()
        } catch (error: InventoryParseException) {
            throw error
        } catch (error: JSONException) {
            throw InventoryParseException("inventory JSON packages field is not an array: ${error.message}")
        }
        return Inventory(
            version = root.optInt("version", 0),
            timestamp = root.optString("timestamp", ""),
            hostname = root.optString("hostname", ""),
            os = root.optJSONObject("os").toOsInfo(),
            kernel = root.optJSONObject("kernel").toKernelInfo(),
            packageManager = PackageManager.fromWire(root.optString("package_manager", "")),
            packages = packages,
            coverage = root.optJSONObject("coverage").toStringMap(),
        )
    }

    /** Inverse of [parse]. Field names match inventory.sh so a stored document can be parsed again. */
    fun toJson(inv: Inventory): String = JSONObject().apply {
        put("version", inv.version)
        put("timestamp", inv.timestamp)
        put("hostname", inv.hostname)
        put(
            "os",
            JSONObject().apply {
                put("id", inv.os.id)
                put("version_id", inv.os.versionId)
                put("codename", inv.os.codename)
                put("id_like", inv.os.idLike)
            },
        )
        put(
            "kernel",
            JSONObject().apply {
                put("release", inv.kernel.release)
                put("package_version", inv.kernel.packageVersion)
            },
        )
        put("package_manager", inv.packageManager.toWire())
        put(
            "packages",
            JSONArray().apply {
                inv.packages.forEach { pkg ->
                    put(
                        JSONObject().apply {
                            put("name", pkg.name)
                            put("version", pkg.version)
                            put("source", pkg.source)
                            put("source_version", pkg.sourceVersion)
                            put("arch", pkg.arch)
                        },
                    )
                }
            },
        )
        put(
            "coverage",
            JSONObject().apply {
                inv.coverage.forEach { (key, value) -> put(key, value) }
            },
        )
    }.toString()

    private fun JSONArray.toPackages(): List<InstalledPackage> = buildList {
        for (index in 0 until length()) {
            val obj = try {
                getJSONObject(index)
            } catch (error: JSONException) {
                throw InventoryParseException(
                    "inventory package at index $index is not an object: ${error.message}",
                )
            }
            val name = obj.optString("name", "")
            val version = obj.optString("version", "")
            add(
                InstalledPackage(
                    name = name,
                    version = version,
                    source = obj.optString("source", "").ifBlank { name },
                    sourceVersion = obj.optString("source_version", "").ifBlank { version },
                    arch = obj.optString("arch", ""),
                ),
            )
        }
    }

    private fun JSONObject?.toOsInfo(): OsInfo {
        val os = this ?: return OsInfo("", "", "", "")
        return OsInfo(
            id = os.optString("id", ""),
            versionId = os.optString("version_id", ""),
            codename = os.optString("codename", ""),
            idLike = os.optString("id_like", ""),
        )
    }

    private fun JSONObject?.toKernelInfo(): KernelInfo {
        val kernel = this ?: return KernelInfo("", "")
        return KernelInfo(
            release = kernel.optString("release", ""),
            packageVersion = kernel.optString("package_version", ""),
        )
    }

    private fun JSONObject?.toStringMap(): Map<String, String> {
        val obj = this ?: return emptyMap()
        val map = linkedMapOf<String, String>()
        val keys = obj.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            map[key] = obj.optString(key, "")
        }
        return map
    }
}
