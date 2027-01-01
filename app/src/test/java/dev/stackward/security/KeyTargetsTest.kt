package dev.stackward.security

import dev.stackward.onboarding.HostType
import dev.stackward.onboarding.ServerProfile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class KeyTargetsTest {

    @Test
    fun jumpHostsComeFirstInFirstSeenOrder() {
        val targets = KeyTargets.from(
            listOf(
                profile(id = "a", host = "a.example"),
                profile(id = "c", host = "c.example", jumpHost = "jump.example", jumpHostKeyFingerprint = "fp-jump"),
                profile(id = "b", host = "b.example", jumpHost = "other-jump.example"),
            ),
        )

        assertEquals(
            listOf("agent@jump.example:22", "agent@other-jump.example:22", "agent@a.example:22", "agent@c.example:22", "agent@b.example:22"),
            targets.map { it.label },
        )
        assertTrue(targets[0].isJumpHost)
        assertTrue(targets[1].isJumpHost)
        assertFalse(targets[2].isJumpHost)
    }

    @Test
    fun dedupByHostPortAndUsername() {
        val targets = KeyTargets.from(
            listOf(
                profile(id = "a1", host = "a.example", username = "agent"),
                profile(id = "a2", host = "a.example", username = "agent"),
                profile(id = "a3", host = "a.example", port = 2222, username = "agent"),
                profile(id = "a4", host = "a.example", username = "other"),
            ),
        )

        assertEquals(
            listOf("agent@a.example:22", "agent@a.example:2222", "other@a.example:22"),
            targets.map { it.label },
        )
    }

    @Test
    fun blankJumpHostIsIgnored() {
        val targets = KeyTargets.from(
            listOf(
                profile(id = "a", host = "a.example", jumpHost = "   "),
                profile(id = "b", host = "b.example", jumpHost = ""),
                profile(id = "c", host = "c.example", jumpHost = null),
            ),
        )

        assertEquals(listOf("agent@a.example:22", "agent@b.example:22", "agent@c.example:22"), targets.map { it.label })
        assertTrue(targets.none { it.isJumpHost })
    }

    @Test
    fun jumpTargetUsesProfileUsernameAndJumpFingerprint() {
        val targets = KeyTargets.from(
            listOf(
                profile(
                    id = "c",
                    host = "c.example",
                    username = "ops",
                    jumpHost = " jump.example ",
                    jumpHostPort = 2200,
                    jumpHostKeyFingerprint = "SHA256:jump",
                    hostKeyFingerprint = "SHA256:c",
                ),
            ),
        )

        val jump = targets.single { it.isJumpHost }
        assertEquals("jump.example", jump.host)
        assertEquals(2200, jump.port)
        assertEquals("ops", jump.username)
        assertEquals("SHA256:jump", jump.hostKeyFingerprint)
        assertNull(jump.jumpHost)
        assertEquals("ops@jump.example:2200", jump.label)

        val host = targets.single { !it.isJumpHost }
        assertEquals("c.example", host.host)
        assertEquals("ops", host.username)
        assertEquals("SHA256:c", host.hostKeyFingerprint)
        assertEquals(" jump.example ", host.jumpHost)
        assertEquals(2200, host.jumpHostPort)
        assertEquals("SHA256:jump", host.jumpHostKeyFingerprint)
    }

    @Test
    fun jumpHostThatEqualsAConfiguredHostIsKeptOnceAsJumpHost() {
        val targets = KeyTargets.from(
            listOf(
                profile(id = "jump-as-host", host = "jump.example", username = "agent"),
                profile(id = "c", host = "c.example", username = "agent", jumpHost = "jump.example"),
            ),
        )

        assertEquals(listOf("agent@jump.example:22", "agent@c.example:22"), targets.map { it.label })
        assertTrue(targets[0].isJumpHost)
        assertFalse(targets[1].isJumpHost)
    }

    private fun profile(
        id: String,
        host: String,
        port: Int = 22,
        username: String = "agent",
        hostKeyFingerprint: String = "SHA256:$host",
        jumpHost: String? = null,
        jumpHostPort: Int = 22,
        jumpHostKeyFingerprint: String? = null,
    ) = ServerProfile(
        id = id,
        host = host,
        port = port,
        username = username,
        hostType = HostType.PLAIN_LINUX,
        hostKeyFingerprint = hostKeyFingerprint,
        jumpHost = jumpHost,
        jumpHostPort = jumpHostPort,
        jumpHostKeyFingerprint = jumpHostKeyFingerprint,
    )
}
