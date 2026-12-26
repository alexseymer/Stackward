package dev.stackward.vuln.inventory

import dev.stackward.check.RemoteCommandExecutor
import dev.stackward.connection.SshException
import dev.stackward.crypto.KeyLockedException
import dev.stackward.onboarding.HostType
import dev.stackward.onboarding.ServerProfile
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class InventoryRunnerTest {

    private val profile = ServerProfile(id = "p", host = "h", hostType = HostType.PLAIN_LINUX, hostKeyFingerprint = "fp")

    private class Source(override val version: Int) : InventoryScriptSource {
        override fun installCommand() = "INSTALL"
    }

    private fun json(version: Int) =
        """{"version":$version,"timestamp":"t","hostname":"h","os":{"id":"debian","version_id":"13","codename":"trixie","id_like":""},"kernel":{"release":"6.1","package_version":""},"package_manager":"dpkg","packages":[],"coverage":{"packages":"ok"}}"""

    private class FakeHost(
        var responses: MutableList<() -> String>,
        var installResponse: () -> String = { "STACKWARD_INVENTORY_INSTALLED=2" },
    ) {
        val commands = mutableListOf<String>()
        val executor = RemoteCommandExecutor { _, command ->
            commands += command
            if (command == "INSTALL") installResponse() else responses.removeFirst()()
        }
    }

    private fun run(host: FakeHost, bundleVersion: Int = 2) =
        runBlocking { InventoryRunner(host.executor, Source(bundleVersion)).run(profile) }

    @Test
    fun currentScript_runsOnceWithoutInstalling() {
        val host = FakeHost(mutableListOf({ json(2) }))
        val result = run(host)

        assertTrue(result is InventoryRunResult.Success)
        assertEquals(1, host.commands.size)
    }

    @Test
    fun missingScript_isInstalledThenRerun() {
        val host = FakeHost(
            mutableListOf(
                { throw SshException("bash: /home/a/.stackward/inventory.sh: No such file or directory") },
                { json(2) },
            ),
        )
        val result = run(host)

        assertTrue(result is InventoryRunResult.Success)
        assertEquals(
            listOf("bash ~/.stackward/inventory.sh", "INSTALL", "bash ~/.stackward/inventory.sh"),
            host.commands,
        )
    }

    @Test
    fun olderScript_isRefreshedThenRerun() {
        val host = FakeHost(mutableListOf({ json(1) }, { json(2) }))
        val result = run(host) as InventoryRunResult.Success

        assertEquals(2, result.inventory.version)
        assertEquals(3, host.commands.size)
    }

    @Test
    fun installFailure_withWorkingOlderScript_keepsTheOlderResult() {
        val host = FakeHost(mutableListOf({ json(1) }), installResponse = { throw SshException("read-only file system") })
        val result = run(host)

        assertTrue(result is InventoryRunResult.Success)
        assertEquals(1, (result as InventoryRunResult.Success).inventory.version)
    }

    @Test
    fun malformedOutput_isAFailureNotAnInstall() {
        val host = FakeHost(mutableListOf({ "not json" }))
        assertTrue(run(host) is InventoryRunResult.Failure)
        assertEquals(1, host.commands.size)
    }

    @Test
    fun lockedKey_isLockedNotAHostFailure() {
        val host = FakeHost(mutableListOf({ throw KeyLockedException() }))
        assertTrue(run(host) is InventoryRunResult.Locked)
        assertEquals(1, host.commands.size)
    }
}
