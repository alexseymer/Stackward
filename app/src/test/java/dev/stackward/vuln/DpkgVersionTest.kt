package dev.stackward.vuln

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DpkgVersionTest {

    private data class Case(val a: String, val b: String, val sign: Int)

    /**
     * Published vectors from dpkg scripts/t/Dpkg_Version.t, lib/dpkg/t/t-version.c,
     * Debian policy examples, and the PRD scanner versions.
     *
     * dpkg treats a missing revision as "" and "0" as equal after verrevcmp
     * strips leading zeros, so "1.0" == "1.0-0".
     */
    private val cases = listOf(
        Case("1.0-1", "2.0-2", -1),
        Case("2.2~rc-4", "2.2-1", -1),
        Case("1.0000-1", "1.0-1", 0),
        Case("1", "0:1", 0),
        Case("0", "0:0-0", 0),
        Case("2:2.5", "1:7.5", 1),
        Case("0foo~1", "0foo", -1),
        Case("0foo~~", "0foo~", -1),
        Case("1~", "1", -1),
        Case("0foo-0", "0foo-01", -1),
        Case("0foo.bar", "0foobar", 1),
        Case("0foo.bar", "0foo0bar", 1),
        Case("1.09", "1.9", 0),
        Case("1.0.8+nmu1", "1.0.8", 1),
        Case("1:3.8.1-1", "3.8.GA-1", 1),
        Case("1a", "1000a", -1),
        Case("1.0~rc1", "1.0", -1),
        Case("1:0.9", "2.0", 1),
        Case("1.0-1", "1.0-1+deb12u1", -1),
        Case("3.0.15-1~deb12u1", "3.0.15-1~deb12u2", -1),
        Case("2.36-9+deb12u3", "2.36-9+deb12u10", -1),
        Case("1.0", "1.0-0", 0),
        Case("0:1.0", "1.0", 0),
        Case("3.0~rc1-1", "3.0-1", -1),
        Case("1.0", "1.0-0+b1", -1),
        Case("1.0", "1.0-0~", 1),
        Case("1.2.3", "1.2.3-0", 0),
        Case("009", "9", 0),
        Case("1.2.24", "1.2.3", 1),
        Case("5.10.0", "5.005", 1),
        Case("3a9.8", "3.10.2", -1),
        Case("3a9.8", "3~10", 1),
        Case("0:0-0-0", "0-0", 1),
        Case("1.18.36-0.17.35-18", "1.18.36-19", 1),
        Case("12345+that-really-is-some-ver-0", "12345+that-really-is-some-ver-10", -1),
        Case("1.0.1+gpl-1", "1.0.1-2", 1),
        Case(
            "1." + "9".repeat(80),
            "1." + "9".repeat(79) + "8",
            1,
        ),
        Case(
            "1." + "0".repeat(40) + "1",
            "1.1",
            0,
        ),
        Case("1.0", "1.0", 0),
    )

    @Test
    fun publishedAndPolicyVectors() {
        assertTrue("need at least 25 cases", cases.size >= 25)
        for (c in cases) {
            assertSign("dpkg ${c.a} vs ${c.b}", c.sign, DpkgVersion.compare(c.a, c.b))
            assertAntisymmetric(c.a, c.b) { x, y -> DpkgVersion.compare(x, y) }
        }
    }

    @Test
    fun versionSchemeDelegatesToDpkg() {
        assertSign("scheme", -1, VersionScheme.DPKG.compare("1.0~rc1", "1.0"))
        assertSign("scheme epoch", 1, VersionScheme.DPKG.compare("1:0.9", "2.0"))
    }

    @Test
    fun invalidInputFallsBackToStringCompareAndDoesNotThrow() {
        assertEquals("".compareTo("1.0").sign(), DpkgVersion.compare("", "1.0"))
        assertEquals("1.0-".compareTo("1.0").sign(), DpkgVersion.compare("1.0-", "1.0"))
        assertEquals(":1.0".compareTo("1.0").sign(), DpkgVersion.compare(":1.0", "1.0"))
        assertEquals("foo".compareTo("1.0").sign(), DpkgVersion.compare("foo", "1.0"))
        DpkgVersion.compare("@@@", "!!!")
        DpkgVersion.compare("1.0", "")
    }
}

internal fun assertSign(message: String, expected: Int, actual: Int) {
    assertEquals(message, expected.sign(), actual.sign())
}

internal fun assertAntisymmetric(a: String, b: String, compare: (String, String) -> Int) {
    val ab = compare(a, b).sign()
    val ba = compare(b, a).sign()
    assertEquals("antisymmetry $a vs $b", ab, -ba)
}
