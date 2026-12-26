package dev.stackward.vuln.feed

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.ByteArrayInputStream

class HttpsFetcherTest {

    @Test
    fun rejectsNonHttpsAndNonAllowlistedHosts_withoutConnecting() {
        val rejected = listOf(
            "http://storage.googleapis.com/osv-vulnerabilities/Debian/all.zip",
            "https://example.com/osv-vulnerabilities/Debian/all.zip",
            "https://storage.googleapis.com.evil.com/osv-vulnerabilities/Debian/all.zip",
            "https://evil.example/storage.googleapis.com/all.zip",
            "https://user:pass@www.cisa.gov/sites/default/files/feeds/known_exploited_vulnerabilities.json",
            "https://nvd.nist.gov/feeds/json/cve/2.0/nvdcve-2.0-2024.json.gz?cve=CVE-2024-1",
            "https://127.0.0.1/latest",
            "https://169.254.169.254/latest",
            "file:///tmp/all.zip",
            "https://storage.googleapis.com:8443/osv-vulnerabilities/Debian/all.zip",
            "ftp://nvd.nist.gov/feeds/json/cve/2.0/nvdcve-2.0-2024.json.gz",
        )
        for (url in rejected) {
            assertThrows(url, IllegalArgumentException::class.java) {
                HttpsFetcher().open(url, 1024)
            }
        }
    }

    @Test
    fun allowlistedHttpsUrls_passValidation() {
        val allowed = listOf(
            "https://storage.googleapis.com/osv-vulnerabilities/Debian/all.zip",
            "https://storage.googleapis.com/osv-vulnerabilities/Debian/DEBIAN-CVE-2026-1.json",
            "https://www.cisa.gov/sites/default/files/feeds/known_exploited_vulnerabilities.json",
            "https://nvd.nist.gov/feeds/json/cve/2.0/nvdcve-2.0-2024.json.gz",
            "https://NVD.nist.gov/feeds/json/cve/2.0/nvdcve-2.0-modified.json.gz",
            "https://www.cisa.gov:443/sites/default/files/feeds/known_exploited_vulnerabilities.json",
        )
        for (url in allowed) {
            assertEquals(url, "https", HttpsFetcher.validateFeedUrl(url).scheme)
        }
    }
}

class LimitedInputStreamTest {

    @Test
    fun throwsOnceMoreThanMaxBytesAreRead() {
        val raw = ByteArrayInputStream(ByteArray(50))
        val limited = LimitedInputStream(raw, maxBytes = 20, closeDelegate = true)
        val buf = ByteArray(16)
        assertEquals(16, limited.read(buf))
        assertThrows(FeedLimitException::class.java) {
            limited.read(buf)
        }
    }
}
