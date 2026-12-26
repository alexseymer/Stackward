package dev.stackward.connection

import dev.stackward.crypto.KeyLockedException
import dev.stackward.crypto.keyLockedIfKeystoreRejected
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class SshRetryTest {

    private class FakeKeystoreReject : Exception("keystore refused to sign")

    @Test
    fun deepCauseChain_mapsToKeyLockedException() {
        val root = FakeKeystoreReject()
        val wrapped = Exception("ssh", Exception("auth", Exception("sign", root)))

        val locked = keyLockedIfKeystoreRejected(
            wrapped,
            isUserNotAuthenticated = { it is FakeKeystoreReject },
        )

        assertTrue(locked is KeyLockedException)
        assertEquals("SSH key is locked — confirm with fingerprint or password", locked!!.message)
        assertSame(wrapped, locked.cause)
    }

    @Test
    fun keystoreRejection_isNotRetried() = runBlocking {
        var attempts = 0
        var failures = 0
        try {
            executeSshWithRetry(
                maxAttempts = 3,
                delayMs = { },
                backoffDelayMs = ::sshBackoffDelayMs,
                isUserNotAuthenticated = { it is FakeKeystoreReject },
                onSuccess = { fail("success must not be recorded") },
                onFailure = { failures++ },
                onAttemptFailed = { _, _ -> },
            ) {
                attempts++
                throw Exception("auth failed", FakeKeystoreReject())
            }
            fail("expected KeyLockedException")
        } catch (error: KeyLockedException) {
            assertEquals("SSH key is locked — confirm with fingerprint or password", error.message)
        }
        assertEquals(1, attempts)
        assertEquals(0, failures)
    }

    @Test
    fun otherFailure_retriesUpToMaxAttempts() = runBlocking {
        var attempts = 0
        var failures = 0
        val delays = mutableListOf<Long>()
        try {
            executeSshWithRetry(
                maxAttempts = 3,
                delayMs = { delays += it },
                backoffDelayMs = ::sshBackoffDelayMs,
                isUserNotAuthenticated = { it is FakeKeystoreReject },
                onSuccess = { fail("success must not be recorded") },
                onFailure = { failures++ },
                onAttemptFailed = { _, _ -> },
            ) {
                attempts++
                throw SshException("connection reset")
            }
            fail("expected SshException")
        } catch (error: SshException) {
            assertEquals("connection reset", error.message)
        }
        assertEquals(3, attempts)
        assertEquals(3, failures)
        assertEquals(listOf(1_000L, 2_000L), delays)
    }
}
