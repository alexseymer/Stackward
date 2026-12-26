package dev.stackward.vuln

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RpmVersionTest {

    private data class Case(val a: String, val b: String, val sign: Int)

    /** Vectors from rpm tests/rpmvercmp.at plus EVR cases from the task. */
    private val cases = listOf(
        Case("1.0", "1.0", 0),
        Case("1.0", "2.0", -1),
        Case("2.0.1", "2.0.1", 0),
        Case("2.0", "2.0.1", -1),
        Case("2.0.1a", "2.0.1", 1),
        Case("5.5p1", "5.5p2", -1),
        Case("5.5p1", "5.5p10", -1),
        Case("10xyz", "10.1xyz", -1),
        Case("xyz10", "xyz10.1", -1),
        Case("xyz.4", "8", -1),
        Case("xyz.4", "2", -1),
        Case("5.5p2", "5.6p1", -1),
        Case("5.6p1", "6.5p1", -1),
        Case("6.0.rc1", "6.0", 1),
        Case("10b2", "10a1", 1),
        Case("1.0a", "1.0aa", -1),
        Case("10.0001", "10.1", 0),
        Case("10.0001", "10.0039", -1),
        Case("4.999.9", "5.0", -1),
        Case("20101121", "20101122", -1),
        Case("2.0", "2_0", 0),
        Case("a+", "a_", 0),
        Case("+", "_", 0),
        Case("1.0~rc1", "1.0", -1),
        Case("1.0~rc1", "1.0~rc2", -1),
        Case("1.0~rc1~git123", "1.0~rc1", -1),
        Case("1.0^", "1.0", 1),
        Case("1.0^git1", "1.0", 1),
        Case("1.0^git1", "1.0^git2", -1),
        Case("1.0^git1", "1.01", -1),
        Case("1.0^20160101", "1.0.1", -1),
        Case("1.0^20160102", "1.0^20160101^git1", 1),
        Case("1.0~rc1^git1", "1.0~rc1", 1),
        Case("1.0^git1", "1.0^git1~pre", 1),
        Case("1.0a", "1.0.1", -1),
        Case("2:1.0-1", "1:9.9-1", 1),
        Case("1.0-1.el9", "1.0-1.el9_4", -1),
        Case("0:1.0-1", "1.0-1", 0),
        Case("1.0", "1.0-5", 0),
        Case("1." + "9".repeat(80), "1." + "9".repeat(79) + "8", 1),
    )

    @Test
    fun publishedRpmvercmpAndEvrVectors() {
        assertTrue("need at least 25 cases", cases.size >= 25)
        for (c in cases) {
            assertSign("rpm ${c.a} vs ${c.b}", c.sign, RpmVersion.compare(c.a, c.b))
            assertAntisymmetric(c.a, c.b) { x, y -> RpmVersion.compare(x, y) }
        }
    }

    @Test
    fun versionSchemeDelegatesToRpm() {
        assertSign("scheme", -1, VersionScheme.RPM.compare("1.0~rc1", "1.0"))
        assertSign("scheme caret", 1, VersionScheme.RPM.compare("1.0^", "1.0"))
    }

    @Test
    fun invalidInputFallsBackToStringCompareAndDoesNotThrow() {
        assertEquals("".compareTo("1.0").sign(), RpmVersion.compare("", "1.0"))
        assertEquals(":1.0".compareTo("1.0").sign(), RpmVersion.compare(":1.0", "1.0"))
        assertEquals("1.0-".compareTo("1.0").sign(), RpmVersion.compare("1.0-", "1.0"))
        RpmVersion.compare("@@@", "!!!")
        RpmVersion.compare("1.0", "")
    }
}
