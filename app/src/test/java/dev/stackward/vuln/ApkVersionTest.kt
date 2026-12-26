package dev.stackward.vuln

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ApkVersionTest {

    private data class Case(val a: String, val b: String, val sign: Int)

    /** Vectors from apk-tools test/version.data plus the task examples. */
    private val cases = listOf(
        Case("1.2.3-r0", "1.2.3-r1", -1),
        Case("1.2.3_rc1", "1.2.3", -1),
        Case("1.2.3", "1.2.3_p1", -1),
        Case("1.2a", "1.2", 1),
        Case("3.1.4-r5", "3.1.10-r0", -1),
        Case("0.1.0_alpha", "0.1.0_alpha", 0),
        Case("0.1.0_alpha", "0.1.3_alpha", -1),
        Case("0.1.0_alpha2", "0.1.0_alpha", 1),
        Case("1.1", "1.1_alpha1", 1),
        Case("1.2.1", "1.2", 1),
        Case("1.3_alpha", "1.3_alpha2", -1),
        Case("2.3.0b-r1", "2.3.0b-r2", -1),
        Case("1.2.3-r1", "1.2.3", 1),
        Case("1.3-r0", "1.3.1-r0", -1),
        Case("1.3_pre1-r1", "1.3.2", -1),
        Case("1.0_p10-r0", "1.0_p9-r0", 1),
        Case("6.0_pre1", "6.0", -1),
        Case("6.0_p1", "6.0", 1),
        Case("2.31-r1", "2.31", 1),
        Case("1.0.0", "1.0.1", -1),
        Case("8.0.12", "8.0.9", 1),
        Case("1.02.07", "1.02.10-r1", -1),
        Case("2.5.1a-r1", "2.5.1-r8", 1),
        Case("0.1.0_alpha", "0.1.0_beta", -1),
        Case("0.1.0_beta", "0.1.0_pre", -1),
        Case("0.1.0_pre", "0.1.0_rc", -1),
        Case("0.1.0_rc", "0.1.0", -1),
        Case("0.1.0", "0.1.0_cvs", -1),
        Case("0.1.0_cvs", "0.1.0_svn", -1),
        Case("0.1.0_svn", "0.1.0_git", -1),
        Case("0.1.0_git", "0.1.0_hg", -1),
        Case("0.1.0_hg", "0.1.0_p", -1),
        Case("1.0_alpha", "1.0_alpha1", -1),
        Case("01", "1", 0),
        Case("1.01", "1.1", -1),
        Case("1." + "9".repeat(40), "1." + "8".repeat(40), 1),
        Case("1.2.3~abc123", "1.2.3~abc124", -1),
        Case("1.2.3-r0", "1.2.3-r0", 0),
    )

    @Test
    fun publishedApkVectors() {
        assertTrue("need at least 25 cases", cases.size >= 25)
        for (c in cases) {
            assertSign("apk ${c.a} vs ${c.b}", c.sign, ApkVersion.compare(c.a, c.b))
            assertAntisymmetric(c.a, c.b) { x, y -> ApkVersion.compare(x, y) }
        }
    }

    @Test
    fun versionSchemeDelegatesToApk() {
        assertSign("scheme", -1, VersionScheme.APK.compare("1.2.3-r0", "1.2.3-r1"))
        assertSign("scheme suffix", -1, VersionScheme.APK.compare("1.2.3_rc1", "1.2.3"))
    }

    @Test
    fun invalidInputFallsBackToStringCompareAndDoesNotThrow() {
        assertEquals("".compareTo("1.0").sign(), ApkVersion.compare("", "1.0"))
        assertEquals("1.0bc".compareTo("1.0").sign(), ApkVersion.compare("1.0bc", "1.0"))
        assertEquals("not-a-version".compareTo("1.2.3").sign(), ApkVersion.compare("not-a-version", "1.2.3"))
        ApkVersion.compare("@@@", "!!!")
        ApkVersion.compare("1.2.3", "")
    }
}
