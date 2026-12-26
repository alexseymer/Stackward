package dev.stackward.crypto

import java.security.KeyPairGenerator
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UnlockSessionsTest {

    private fun dummyPair() = KeyPairGenerator.getInstance("EC").generateKeyPair()

    @Test
    fun biometricWindow_openAt50s_closedAt60s_evenAfterUseAt50s() {
        var now = 0L
        val sessions = UnlockSessions(60_000L) { now }

        sessions.markBiometric()
        now = 50_000L
        assertTrue(sessions.isBiometricOpen())
        now = 60_000L
        assertFalse(sessions.isBiometricOpen())
    }

    @Test
    fun passwordKey_presentAt50s_goneAt60s_evenAfterReadAt50s() {
        var now = 0L
        val sessions = UnlockSessions(60_000L) { now }
        val pair = dummyPair()

        sessions.putSoftwareKey("alias", pair)
        now = 50_000L
        assertNotNull(sessions.softwareKey("alias"))
        now = 60_000L
        assertNull(sessions.softwareKey("alias"))
    }

    @Test
    fun close_endsAliasAndBiometricWindow() {
        var now = 0L
        val sessions = UnlockSessions(60_000L) { now }
        sessions.markBiometric()
        sessions.putSoftwareKey("alias", dummyPair())
        sessions.putSoftwareKey("other", dummyPair())

        sessions.close("alias")

        assertFalse(sessions.isBiometricOpen())
        assertNull(sessions.softwareKey("alias"))
        assertNotNull(sessions.softwareKey("other"))
    }

    @Test
    fun clear_endsEveryWindow() {
        var now = 0L
        val sessions = UnlockSessions(60_000L) { now }
        sessions.markBiometric()
        sessions.putSoftwareKey("alias", dummyPair())

        sessions.clear()

        assertFalse(sessions.isBiometricOpen())
        assertNull(sessions.softwareKey("alias"))
    }
}
