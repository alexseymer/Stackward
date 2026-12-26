package dev.stackward.vuln.feed

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class ModifiedIndexTest {

    @Test
    fun nullLastSync_requiresFullReload_andKeepsNewestTimestamp() {
        val lines = sequenceOf(
            "",
            "not-a-row",
            "2026-12-21T18:00:00Z,DEBIAN-CVE-2026-1",
            "2026-12-20T00:00:00Z,DEBIAN-CVE-2026-2",
        )
        val change = ModifiedIndex.changedSince(lines, null)

        assertTrue(change.requiresFullReload)
        assertTrue(change.ids.isEmpty())
        assertEquals(Instant.parse("2026-12-21T18:00:00Z"), change.newestTimestamp)
    }

    @Test
    fun stopsAtFirstTimestampNotAfterLastSync_andSkipsNonDebianIds() {
        val change = ModifiedIndex.changedSince(sampleLines(), Instant.parse("2026-12-21T17:01:38.812023957Z"))

        assertFalse(change.requiresFullReload)
        assertEquals(
            listOf("DEBIAN-CVE-2026-144450", "DEBIAN-CVE-2026-75893"),
            change.ids,
        )
        assertEquals(Instant.parse("2026-12-21T18:00:08.31187378Z"), change.newestTimestamp)
        assertTrue(change.ids.none { it.startsWith("DSA-") })
    }

    @Test
    fun timestampEqualToLastSync_isNotIncluded() {
        val change = ModifiedIndex.changedSince(sampleLines(), Instant.parse("2026-12-21T18:00:08.31187378Z"))

        assertFalse(change.requiresFullReload)
        assertTrue(change.ids.isEmpty())
        assertEquals(Instant.parse("2026-12-21T18:00:08.31187378Z"), change.newestTimestamp)
    }

    @Test
    fun sampleFile_ignoresDsaAndKeepsDebianIds() {
        val lines = vulnText("osv_debian_modified_id_sample.csv").lineSequence()
        val change = ModifiedIndex.changedSince(lines, Instant.EPOCH)

        assertFalse(change.requiresFullReload)
        assertFalse(change.ids.contains("DSA-6727-1"))
        assertEquals("DEBIAN-CVE-2026-144450", change.ids.first())
        assertTrue(change.ids.contains("DEBIAN-CVE-2026-95114"))
        assertTrue(change.ids.all { it.startsWith("DEBIAN-CVE-") })
        assertEquals(49, change.ids.size)
    }

    @Test
    fun nullLastSync_onSample_doesNotListIds() {
        val change = ModifiedIndex.changedSince(
            vulnText("osv_debian_modified_id_sample.csv").lineSequence(),
            null,
        )
        assertTrue(change.requiresFullReload)
        assertTrue(change.ids.isEmpty())
        assertEquals(Instant.parse("2026-12-21T18:00:08.31187378Z"), change.newestTimestamp)
    }

    @Test
    fun moreThanFiveThousandIds_requiresFullReload() {
        val start = Instant.parse("2026-06-01T00:00:00Z")
        val over = (0 until 5_001).asSequence().map { index ->
            "${start.minusSeconds(index.toLong())},DEBIAN-CVE-2024-$index"
        }
        val overChange = ModifiedIndex.changedSince(over, Instant.EPOCH)
        assertTrue(overChange.requiresFullReload)
        assertTrue(overChange.ids.isEmpty())
        assertEquals(start, overChange.newestTimestamp)

        val exact = (0 until 5_000).asSequence().map { index ->
            "${start.minusSeconds(index.toLong())},DEBIAN-CVE-2024-$index"
        }
        val exactChange = ModifiedIndex.changedSince(exact, Instant.EPOCH)
        assertFalse(exactChange.requiresFullReload)
        assertEquals(5_000, exactChange.ids.size)
    }

    @Test
    fun stopsEarly_soALaterNewerIdIsNotSeen() {
        val lines = sequenceOf(
            "2026-12-21T03:00:00Z,DEBIAN-CVE-2026-1",
            "2026-12-21T01:00:00Z,DEBIAN-CVE-2026-2",
            "2026-12-21T04:00:00Z,DEBIAN-CVE-2026-3",
        )
        val change = ModifiedIndex.changedSince(lines, Instant.parse("2026-12-21T02:00:00Z"))
        assertEquals(listOf("DEBIAN-CVE-2026-1"), change.ids)
    }

    @Test
    fun emptyInput_withCursor_isNotAFullReload() {
        val change = ModifiedIndex.changedSince(emptySequence(), Instant.EPOCH)
        assertFalse(change.requiresFullReload)
        assertNull(change.newestTimestamp)
        assertTrue(change.ids.isEmpty())
    }

    private fun sampleLines(): Sequence<String> = sequenceOf(
        "2026-12-21T18:00:08.31187378Z,DEBIAN-CVE-2026-144450",
        "2026-12-21T17:15:03.126316962Z,DSA-6727-1",
        "2026-12-21T17:01:39.038710779Z,DEBIAN-CVE-2026-75893",
        "2026-12-21T17:01:38.812023957Z,DEBIAN-CVE-2026-95114",
        "2026-12-21T17:00:00Z,DEBIAN-CVE-2026-1",
    )
}
