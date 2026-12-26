package dev.stackward.security

import dev.stackward.crypto.KeyLockedException
import dev.stackward.onboarding.HostType
import dev.stackward.onboarding.ServerProfile
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PanicRevokerTest {

    private val markers = listOf("marker-a", "marker-b")
    private val alias = "stackward-agent-ssh"
    private val revokeCommand = AuthorizedKeysCommands.revokeKeys(markers)

    @Test
    fun reachesAllTargets_hostsBeforeJumpHosts() = runBlocking {
        val targets = KeyTargets.from(threeHostsOneBehindJump())
        val remote = RecordingRemote()
        val results = PanicRevoker(remote, timeoutMs = 5_000L).revoke(targets, markers, alias)

        assertEquals(targets.map { it.label }, results.map { it.label })
        assertTrue(results.all { it.removed })
        for (target in targets) {
            val calls = remote.calls.filter { it.label == target.label }
            assertEquals(target.label, 1, calls.size)
            assertEquals(revokeCommand, calls.single().command)
            assertEquals(alias, calls.single().alias)
        }

        val jump = targets.single { it.isJumpHost }
        val jumpStart = remote.calls.single { it.label == jump.label }.startedAt
        val hostStarts = remote.calls.filter { call ->
            targets.any { it.label == call.label && !it.isJumpHost }
        }.map { it.startedAt }
        assertTrue(hostStarts.isNotEmpty())
        assertTrue(hostStarts.all { it <= jumpStart })
        assertEquals(3, hostStarts.size)
    }

    @Test
    fun unreachableAndHangingHosts_finishWithinTimeout_andAreNamed() = runBlocking {
        val targets = listOf(
            target("ok.example"),
            target("throw.example"),
            target("block.example"),
            target("hang.example"),
        )
        val remote = RecordingRemote().apply {
            throwOn += "agent@throw.example:22"
            blockOn += "agent@block.example:22"
            hangOn += "agent@hang.example:22"
        }
        val started = System.currentTimeMillis()
        val results = PanicRevoker(remote, timeoutMs = 300L).revoke(targets, markers, alias)
        val elapsed = System.currentTimeMillis() - started

        assertTrue("revoke took ${elapsed}ms", elapsed < 2_000L)
        assertEquals(targets.map { it.label }, results.map { it.label })
        assertTrue(results.single { it.label == "agent@ok.example:22" }.removed)
        for (label in listOf("agent@throw.example:22", "agent@block.example:22", "agent@hang.example:22")) {
            val result = results.single { it.label == label }
            assertFalse(label, result.removed)
        }
    }

    @Test
    fun hangingHost_doesNotStarveTheJumpHost() = runBlocking {
        val targets = KeyTargets.from(threeHostsOneBehindJump())
        val jump = targets.single { it.isJumpHost }
        val remote = RecordingRemote().apply { blockOn += "agent@a.example:22" }

        val started = System.currentTimeMillis()
        val results = PanicRevoker(remote, timeoutMs = 600L).revoke(targets, markers, alias)
        val elapsed = System.currentTimeMillis() - started

        assertTrue("revoke took ${elapsed}ms", elapsed < 2_000L)
        assertTrue(results.single { it.label == jump.label }.removed)
        assertFalse(results.single { it.label == "agent@a.example:22" }.removed)
    }

    @Test
    fun defaultTimeout_isThirtySeconds() {
        assertEquals(30_000L, PanicRevoker.PANIC_TIMEOUT_MS)
    }

    @Test
    fun keyLocked_countsAsFailed_noThrow() = runBlocking {
        val targets = listOf(target("locked.example"), target("ok.example"))
        val remote = RecordingRemote().apply { lockOn += "agent@locked.example:22" }

        val results = PanicRevoker(remote, timeoutMs = 5_000L).revoke(targets, markers, alias)

        val locked = results.single { it.label == "agent@locked.example:22" }
        assertFalse(locked.removed)
        assertTrue(locked.detail.startsWith("failed:"))
        assertTrue(results.single { it.label == "agent@ok.example:22" }.removed)
    }

    @Test
    fun runPanic_wipeAfterRevoke_evenWhenRevokeThrows() = runBlocking {
        val order = mutableListOf<String>()
        try {
            runPanic(
                revoke = {
                    order += "revoke"
                    error("boom")
                },
                audit = { order += "audit" },
                export = {
                    order += "export"
                    "json"
                },
                wipe = { order += "wipe" },
            )
        } catch (_: IllegalStateException) {
        }
        assertEquals(listOf("revoke", "wipe"), order)
    }

    @Test
    fun runPanic_wipeAfterFailures_auditBeforeExport() = runBlocking {
        val order = mutableListOf<String>()
        val hosts = listOf(
            PanicHostResult("agent@a.example:22", removed = false, detail = "failed: down"),
            PanicHostResult("agent@b.example:22", removed = true, detail = "removed"),
        )
        val result = runPanic(
            revoke = {
                order += "revoke"
                hosts
            },
            audit = { order += "audit" },
            export = {
                order += "export"
                "exported"
            },
            wipe = { order += "wipe" },
        )
        assertEquals(listOf("revoke", "audit", "export", "wipe"), order)
        assertEquals("exported", result.auditExport)
        assertEquals(listOf("agent@a.example:22"), result.keyMayRemainOn)
        assertEquals(hosts, result.hosts)
    }

    private fun threeHostsOneBehindJump() = listOf(
        profile("a", "a.example"),
        profile("b", "b.example"),
        profile("c", "c.example", jumpHost = "jump.example"),
    )

    private fun profile(
        id: String,
        host: String,
        jumpHost: String? = null,
    ) = ServerProfile(
        id = id,
        host = host,
        username = "agent",
        hostType = HostType.PLAIN_LINUX,
        hostKeyFingerprint = "SHA256:$host",
        jumpHost = jumpHost,
        jumpHostKeyFingerprint = jumpHost?.let { "SHA256:$it" },
    )

    private fun target(host: String) = KeyTarget(
        host = host,
        port = 22,
        username = "agent",
        hostKeyFingerprint = "SHA256:$host",
    )

    private data class Call(
        val label: String,
        val command: String,
        val alias: String,
        val startedAt: Long,
    )

    private class RecordingRemote : KeyRemote {
        val calls = CopyOnWriteArrayList<Call>()
        val throwOn = mutableSetOf<String>()
        val blockOn = mutableSetOf<String>()
        val hangOn = mutableSetOf<String>()
        val lockOn = mutableSetOf<String>()

        override suspend fun run(target: KeyTarget, command: String, alias: String): String {
            calls += Call(target.label, command, alias, System.nanoTime())
            when (target.label) {
                in lockOn -> throw KeyLockedException()
                in throwOn -> throw IllegalStateException("unreachable ${target.label}")
                in blockOn -> Thread.sleep(10_000)
                in hangOn -> awaitCancellation()
            }
            return "key revoked"
        }

        override suspend fun verify(target: KeyTarget, alias: String): Boolean = true
    }
}
