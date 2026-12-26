package dev.stackward.security

import dev.stackward.crypto.KeyLockedException
import dev.stackward.crypto.OpenSshPublicKeyEncoder
import dev.stackward.onboarding.HostType
import dev.stackward.onboarding.ServerProfile
import dev.stackward.permissions.AuditEntry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class KeyRotationServiceTest {

    @Test
    fun threeHosts_oneBehindJump_allGetNewKey_noneKeepOld() = runBlocking {
        val world = World.threeHostsOneBehindJump()
        val outcome = world.rotate()

        val rotated = outcome as RotationOutcome.Rotated
        assertTrue(rotated.oldKeyStillOn.isEmpty())
        assertEquals(FakeKeys.ALT, world.keys.activeAlias())
        assertFalse(world.keys.hasKeypair(world.oldAlias))
        assertTrue(world.keys.hasKeypair(world.keys.activeAlias()))

        val newLine = world.keys.publicKeyLine(world.keys.activeAlias())
        for (target in world.targets) {
            val lines = world.host(target).authorizedKeys
            assertTrue(target.label, lines.contains(newLine))
            assertFalse(target.label, lines.contains(world.oldLine))
            assertTrue(target.label, world.remote.accepts(target, world.keys.activeAlias()))
        }

        val jumpPush = world.remote.pushOrder.indexOf(world.jump.label)
        val hostPush = world.remote.pushOrder.indexOf(world.hostC.label)
        assertTrue(jumpPush >= 0)
        assertTrue(hostPush >= 0)
        assertTrue(jumpPush < hostPush)
    }

    @Test
    fun unreachableHost_keepsOldKeyActive_andNamesHost() = runBlocking {
        val world = World.threeHostsOneBehindJump()
        world.remote.unreachable += world.hostB.label

        val outcome = world.rotate() as RotationOutcome.Aborted

        assertEquals(listOf(world.hostB.label), outcome.failedHosts)
        assertFalse(outcome.cancelled)
        assertEquals(world.oldAlias, world.keys.activeAlias())
        assertTrue(world.keys.hasKeypair(world.oldAlias))
        assertFalse(world.keys.hasKeypair(FakeKeys.ALT))
        for (target in world.targets) {
            assertTrue(target.label, world.host(target).authorizedKeys.contains(world.oldLine))
            assertTrue(target.label, world.remote.accepts(target, world.oldAlias))
        }
        assertEquals(listOf(world.oldLine), world.host(world.hostA).authorizedKeys)
        assertEquals(listOf(world.oldLine), world.host(world.hostC).authorizedKeys)
        assertEquals(listOf(world.oldLine), world.host(world.jump).authorizedKeys)
    }

    @Test
    fun failureAtEveryRemoteCall_leavesEveryHostReachableWithActiveKey() = runBlocking {
        val clean = World.threeHostsOneBehindJump()
        clean.rotate()
        val cleanCalls = clean.remote.calls
        assertTrue(cleanCalls > 0)

        for (n in 1..cleanCalls) {
            for (applyThenThrow in listOf(false, true)) {
                val world = World.threeHostsOneBehindJump()
                world.remote.failAt = n
                world.remote.applyThenThrow = applyThenThrow
                world.rotate()
                world.assertActiveKeyReachesEveryHost("call $n applyThenThrow=$applyThenThrow")
            }
        }
    }

    @Test
    fun cancelAtEveryUnlock_leavesEveryHostReachableWithActiveKey() = runBlocking {
        val clean = World.threeHostsOneBehindJump()
        clean.rotate()
        val cleanUnlocks = clean.unlocker.calls.size
        assertTrue(cleanUnlocks > 0)

        for (n in 1..cleanUnlocks) {
            val world = World.threeHostsOneBehindJump()
            world.unlocker.failAt = n
            world.rotate()
            world.assertActiveKeyReachesEveryHost("unlock $n")
        }
    }

    @Test
    fun lostResponseOnOldKeyRemoval_thenWindowExpires_hostStaysReachable() = runBlocking {
        val world = World.threeHostsOneBehindJump()
        world.remote.loseResponseOnRevokeOf = world.hostA.label to world.oldMarker
        world.remote.onLostResponse = { world.unlocker.failAll = true }

        val outcome = world.rotate() as RotationOutcome.Rotated

        assertEquals(FakeKeys.ALT, world.keys.activeAlias())
        assertTrue(world.remote.accepts(world.hostA, world.keys.activeAlias()))
        assertTrue(outcome.newPublicKeyLine, world.host(world.hostA).authorizedKeys.contains(outcome.newPublicKeyLine))
        world.assertActiveKeyReachesEveryHost("OFF-024")
    }

    @Test
    fun failedSwitchPersist_rollsBackToOldKey() = runBlocking {
        val world = World.threeHostsOneBehindJump()
        world.keys.failSetActiveTo = FakeKeys.ALT

        val outcome = world.rotate() as RotationOutcome.Aborted

        assertEquals(world.oldAlias, world.keys.activeAlias())
        assertFalse(world.keys.hasKeypair(FakeKeys.ALT))
        assertTrue(outcome.newKeyStillOn.isEmpty())
        for (target in world.targets) {
            assertEquals(target.label, listOf(world.oldLine), world.host(target).authorizedKeys)
        }
        world.assertActiveKeyReachesEveryHost("persist failure")
    }

    @Test
    fun failedLocalDeleteOfOldKey_stillReportsRotated() = runBlocking {
        val world = World.threeHostsOneBehindJump()
        world.keys.failDeleteOf = world.oldAlias

        val outcome = world.rotate()

        assertTrue(outcome is RotationOutcome.Rotated)
        assertEquals(FakeKeys.ALT, world.keys.activeAlias())
        world.assertActiveKeyReachesEveryHost("delete old failed")
    }

    @Test
    fun afterRotation_onboardingUsesActiveKey() = runBlocking {
        val world = World.threeHostsOneBehindJump()
        val before = world.keys.publicKeyLine(world.keys.activeAlias())

        world.rotate() as RotationOutcome.Rotated

        val active = world.keys.activeAlias()
        assertEquals(FakeKeys.ALT, active)
        val onboardingLine = world.keys.publicKeyLine(active)
        assertNotEquals(before, onboardingLine)
    }

    @Test
    fun keyLockedDuringStep_reasksAndRetriesOnce() = runBlocking {
        val world = World.threeHostsOneBehindJump()
        world.remote.lockOnce = true
        val unlocksBefore = 0

        val outcome = world.rotate()

        assertTrue(outcome is RotationOutcome.Rotated)
        assertTrue(world.unlocker.calls.size > unlocksBefore)
        assertTrue(world.remote.lockThrown)
        world.assertActiveKeyReachesEveryHost("key locked retry")
    }

    @Test
    fun auditEntry_hasOneLinePerTarget() = runBlocking {
        val world = World.threeHostsOneBehindJump()
        world.rotate()

        assertEquals(1, world.audit.size)
        val entry = world.audit.single()
        assertEquals("rotate_ssh_key", entry.command)
        val lines = entry.output!!.lines().filter { it.isNotBlank() }
        for (target in world.targets) {
            assertTrue(target.label, lines.any { it.startsWith("${target.label} ") })
        }
        assertEquals(
            world.targets.size,
            lines.count { line -> world.targets.any { line.startsWith("${it.label} ") } },
        )
        assertTrue(lines.any { it.contains(world.oldMarker) })
    }

    private class World(
        profiles: List<ServerProfile>,
        val keys: FakeKeys,
        private val hosts: MutableMap<Triple<String, Int, String>, FakeHost>,
    ) {
        val targets = KeyTargets.from(profiles)
        val oldAlias = keys.activeAlias()
        val oldLine = keys.publicKeyLine(oldAlias)
        val oldMarker = OpenSshPublicKeyEncoder.keyMarker(oldLine)
        val audit = mutableListOf<AuditEntry>()
        val unlocker = FakeUnlocker()
        val remote = FakeRemote(keys, hosts, oldLine)
        val service = KeyRotationService(keys, remote, { audit += it }, clock = { 1L })

        val hostA get() = targets.first { it.host == "a.example" }
        val hostB get() = targets.first { it.host == "b.example" }
        val hostC get() = targets.first { it.host == "c.example" }
        val jump get() = targets.first { it.host == "jump.example" }

        fun host(target: KeyTarget) = hosts.getValue(Triple(target.host, target.port, target.username))

        suspend fun rotate() = service.rotate(targets, null, unlocker.unlocker)

        fun assertActiveKeyReachesEveryHost(context: String) {
            val active = keys.activeAlias()
            assertTrue("$context: active key missing on phone", keys.hasKeypair(active))
            for (target in targets) {
                assertTrue("$context: ${target.label}", remote.accepts(target, active))
            }
        }

        companion object {
            fun threeHostsOneBehindJump(): World {
                val keys = FakeKeys()
                val oldLine = keys.publicKeyLine(keys.activeAlias())
                val profiles = listOf(
                    profile("a", "a.example"),
                    profile("b", "b.example"),
                    profile("c", "c.example", jumpHost = "jump.example", jumpHostKeyFingerprint = "SHA256:jump"),
                )
                val hosts = mutableMapOf<Triple<String, Int, String>, FakeHost>()
                for (target in KeyTargets.from(profiles)) {
                    hosts[Triple(target.host, target.port, target.username)] = FakeHost(mutableListOf(oldLine))
                }
                return World(profiles, keys, hosts)
            }

            private fun profile(
                id: String,
                host: String,
                jumpHost: String? = null,
                jumpHostKeyFingerprint: String? = null,
            ) = ServerProfile(
                id = id,
                host = host,
                username = "agent",
                hostType = HostType.PLAIN_LINUX,
                hostKeyFingerprint = "SHA256:$host",
                jumpHost = jumpHost,
                jumpHostKeyFingerprint = jumpHostKeyFingerprint,
            )
        }
    }

    private class FakeHost(val authorizedKeys: MutableList<String>)

    private class FakeKeys : RotationKeys {
        private val lines = mutableMapOf<String, String>()
        private var active = ALIAS
        private var generated = 0
        val knownLines = mutableListOf<String>()

        init {
            val old = "ssh-ed25519 AAAAoldkeymarker0001 stackward-agent"
            lines[ALIAS] = old
            knownLines += old
        }

        override fun activeAlias(): String = active
        override fun inactiveAlias(): String = if (active == ALIAS) ALT else ALIAS
        /** Like a failed SharedPreferences.commit(): the in-memory value changes, then the write reports failure. */
        var failSetActiveTo: String? = null
        var failDeleteOf: String? = null

        override fun setActiveAlias(alias: String) {
            active = alias
            if (alias == failSetActiveTo) throw IllegalStateException("Failed to persist active key alias")
        }
        override fun hasKeypair(alias: String): Boolean = lines.containsKey(alias)
        override fun publicKeyLine(alias: String): String =
            lines[alias] ?: throw IllegalStateException("No keypair found for alias: $alias")
        override fun generate(alias: String, password: CharArray?) {
            generated += 1
            val line = "ssh-ed25519 AAAAnewkeymarker${generated.toString().padStart(4, '0')} stackward-agent"
            lines[alias] = line
            knownLines += line
        }
        override fun delete(alias: String) {
            if (alias == failDeleteOf) throw IllegalStateException("keystore busy")
            lines.remove(alias)
        }

        companion object {
            const val ALIAS = "stackward-agent-ssh"
            const val ALT = "stackward-agent-ssh-alt"
        }
    }

    private class FakeUnlocker {
        val calls = mutableListOf<String>()
        var failAt: Int? = null
        var failAll = false
        val unlocker = KeyUnlocker { alias ->
            calls += alias
            when {
                failAll -> false
                failAt != null && calls.size == failAt -> false
                else -> true
            }
        }
    }

    private class FakeRemote(
        private val keys: FakeKeys,
        private val hosts: Map<Triple<String, Int, String>, FakeHost>,
        oldLine: String,
    ) : KeyRemote {
        var calls = 0
        var failAt: Int? = null
        var applyThenThrow = false
        var lockOnce = false
        var lockThrown = false
        val unreachable = mutableSetOf<String>()
        val pushOrder = mutableListOf<String>()
        var loseResponseOnRevokeOf: Pair<String, String>? = null
        var onLostResponse: (() -> Unit)? = null
        private val rememberedLines = mutableListOf(oldLine)

        fun accepts(target: KeyTarget, alias: String): Boolean {
            if (!keys.hasKeypair(alias)) return false
            val line = keys.publicKeyLine(alias)
            if (!hostOf(target).authorizedKeys.contains(line)) return false
            val jumpHost = target.jumpHost?.trim()?.takeIf { it.isNotEmpty() } ?: return true
            val jump = hosts[Triple(jumpHost, target.jumpHostPort, target.username)] ?: return false
            return jump.authorizedKeys.contains(line)
        }

        override suspend fun run(target: KeyTarget, command: String, alias: String): String {
            beginCall(target, alias)
            apply(target, command)
            maybeLoseRevoke(target, command)
            maybeThrowAfterApply()
            return "ok"
        }

        override suspend fun verify(target: KeyTarget, alias: String): Boolean {
            beginCall(target, alias)
            maybeThrowAfterApply()
            return accepts(target, alias)
        }

        private fun beginCall(target: KeyTarget, alias: String) {
            calls += 1
            if (target.label in unreachable) {
                throw IllegalStateException("unreachable ${target.label}")
            }
            if (lockOnce && !lockThrown) {
                lockThrown = true
                throw KeyLockedException()
            }
            if (failAt == calls && !applyThenThrow) {
                throw IllegalStateException("injected failure at call $calls")
            }
            if (!accepts(target, alias)) {
                throw IllegalStateException("${target.label} rejected alias $alias")
            }
        }

        private fun apply(target: KeyTarget, command: String) {
            rememberCurrentLines()
            val host = hostOf(target)
            for (line in rememberedLines.distinct()) {
                if (command == AuthorizedKeysCommands.pushKey(line)) {
                    if (!host.authorizedKeys.contains(line)) host.authorizedKeys += line
                    pushOrder += target.label
                    return
                }
                val marker = OpenSshPublicKeyEncoder.keyMarker(line)
                if (command == AuthorizedKeysCommands.revokeKey(marker)) {
                    host.authorizedKeys.removeAll { it.contains(marker) }
                    return
                }
            }
        }

        private fun rememberCurrentLines() {
            for (alias in listOf(FakeKeys.ALIAS, FakeKeys.ALT)) {
                if (keys.hasKeypair(alias)) {
                    val line = keys.publicKeyLine(alias)
                    if (line !in rememberedLines) rememberedLines += line
                }
            }
            for (line in keys.knownLines) {
                if (line !in rememberedLines) rememberedLines += line
            }
        }

        private fun maybeLoseRevoke(target: KeyTarget, command: String) {
            val spec = loseResponseOnRevokeOf ?: return
            if (target.label == spec.first && command == AuthorizedKeysCommands.revokeKey(spec.second)) {
                onLostResponse?.invoke()
                throw IllegalStateException("lost response on ${target.label}")
            }
        }

        private fun maybeThrowAfterApply() {
            if (failAt == calls && applyThenThrow) {
                throw IllegalStateException("lost response at call $calls")
            }
        }

        private fun hostOf(target: KeyTarget) =
            hosts.getValue(Triple(target.host, target.port, target.username))
    }
}
