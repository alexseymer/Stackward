package dev.stackward.vuln.feed

import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URI
import java.net.URISyntaxException
import javax.net.ssl.HttpsURLConnection

/**
 * Opens a feed URL. The stream throws [FeedLimitException] once more than [maxBytes] are read.
 * Implementations must not put caller data into the query string.
 */
interface Fetcher {
    fun open(url: String, maxBytes: Long): InputStream
}

/**
 * HTTPS fetcher for the public vulnerability feeds.
 * Hosts are an exact allowlist. Redirects are followed by hand, at most three, and only
 * when the target is also on that allowlist. Certificate checks stay on the JVM default.
 */
class HttpsFetcher : Fetcher {

    override fun open(url: String, maxBytes: Long): InputStream {
        if (maxBytes < 0L) throw IllegalArgumentException("maxBytes must be >= 0")
        var current = validateFeedUrl(url)
        var redirects = 0
        while (true) {
            val conn = connect(current)
            val code = try {
                conn.responseCode
            } catch (error: IOException) {
                conn.disconnect()
                throw error
            }
            if (code == HttpURLConnection.HTTP_MOVED_PERM ||
                code == HttpURLConnection.HTTP_MOVED_TEMP ||
                code == HttpURLConnection.HTTP_SEE_OTHER ||
                code == 307 ||
                code == 308
            ) {
                val location = conn.getHeaderField("Location")
                conn.disconnect()
                if (location.isNullOrBlank()) throw IOException("redirect without Location")
                redirects++
                if (redirects > MAX_REDIRECTS) throw IOException("too many redirects")
                current = redirectTarget(current, location)
                continue
            }
            if (code != HttpURLConnection.HTTP_OK) {
                conn.disconnect()
                throw IOException("feed download failed: HTTP $code")
            }
            return LimitedInputStream(conn.inputStream, maxBytes, closeDelegate = true) {
                conn.disconnect()
            }
        }
    }

    private fun connect(uri: URI): HttpsURLConnection {
        val connection = uri.toURL().openConnection()
        if (connection !is HttpsURLConnection) {
            if (connection is HttpURLConnection) connection.disconnect()
            throw IOException("feed url did not open an https connection")
        }
        connection.requestMethod = "GET"
        connection.instanceFollowRedirects = false
        connection.connectTimeout = CONNECT_TIMEOUT_MS
        connection.readTimeout = READ_TIMEOUT_MS
        connection.useCaches = false
        connection.setRequestProperty("User-Agent", USER_AGENT)
        return connection
    }

    private fun redirectTarget(current: URI, location: String): URI {
        val resolved = try {
            current.resolve(location.trim())
        } catch (_: IllegalArgumentException) {
            throw IOException("redirect target rejected")
        }
        return try {
            validateFeedUrl(resolved.toString())
        } catch (_: IllegalArgumentException) {
            throw IOException("redirect target rejected")
        }
    }

    companion object {
        const val USER_AGENT = "Stackward"
        const val CONNECT_TIMEOUT_MS = 15_000
        const val READ_TIMEOUT_MS = 60_000
        const val MAX_REDIRECTS = 3

        val ALLOWED_HOSTS: Set<String> = setOf(
            "storage.googleapis.com",
            "www.cisa.gov",
            "nvd.nist.gov",
        )

        /** Rejects non-HTTPS and non-allowlisted URLs before any connection is opened. */
        fun validateFeedUrl(url: String): URI {
            val uri = try {
                URI(url)
            } catch (_: URISyntaxException) {
                throw IllegalArgumentException("feed url is invalid")
            }
            if (!uri.isAbsolute || !uri.scheme.equals("https", ignoreCase = true)) {
                throw IllegalArgumentException("feed url must be https")
            }
            if (!uri.userInfo.isNullOrEmpty()) {
                throw IllegalArgumentException("feed url must not contain user info")
            }
            if (!uri.rawQuery.isNullOrEmpty()) {
                throw IllegalArgumentException("feed url must not contain a query")
            }
            if (!uri.rawFragment.isNullOrEmpty()) {
                throw IllegalArgumentException("feed url must not contain a fragment")
            }
            val host = uri.host?.lowercase(java.util.Locale.US)
                ?: throw IllegalArgumentException("feed url is missing a host")
            if (host !in ALLOWED_HOSTS) {
                throw IllegalArgumentException("feed host is not allowlisted")
            }
            if (uri.port != -1 && uri.port != 443) {
                throw IllegalArgumentException("feed url port is not allowed")
            }
            return uri
        }
    }
}

/** Public feed URLs. Paths are fixed; ids and years are checked before they are inserted. */
object FeedEndpoints {
    const val DEBIAN_MODIFIED_CSV =
        "https://storage.googleapis.com/osv-vulnerabilities/Debian/modified_id.csv"
    const val DEBIAN_ALL_ZIP =
        "https://storage.googleapis.com/osv-vulnerabilities/Debian/all.zip"
    const val KEV =
        "https://www.cisa.gov/sites/default/files/feeds/known_exploited_vulnerabilities.json"
    const val NVD_MODIFIED =
        "https://nvd.nist.gov/feeds/json/cve/2.0/nvdcve-2.0-modified.json.gz"

    private val debianId = Regex("^DEBIAN-CVE-[A-Za-z0-9][A-Za-z0-9._-]{0,200}$")

    fun isSafeDebianId(id: String): Boolean = debianId.matches(id)

    fun debianEntry(id: String): String {
        if (!isSafeDebianId(id)) throw IllegalArgumentException("rejected debian feed id")
        return "https://storage.googleapis.com/osv-vulnerabilities/Debian/$id.json"
    }

    fun nvdYear(year: Int): String {
        if (year !in NvdYears.FIRST_FILE_YEAR..NvdYears.LAST_FILE_YEAR) throw IllegalArgumentException("rejected nvd year")
        return "https://nvd.nist.gov/feeds/json/cve/2.0/nvdcve-2.0-$year.json.gz"
    }
}
