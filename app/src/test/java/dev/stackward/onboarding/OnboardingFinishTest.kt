package dev.stackward.onboarding

import dev.stackward.crypto.UnlockSessions
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.fail
import org.junit.Test

class OnboardingFinishTest {

    private val profile = ServerProfile(
        id = "p",
        host = "h",
        hostType = HostType.PLAIN_LINUX,
        hostKeyFingerprint = "fp",
    )

    @Test
    fun expiredWindow_guardPromptsAgain_andSetupContinues() = runBlocking {
        var now = 0L
        val sessions = UnlockSessions(60_000L) { now }
        var prompts = 0
        val guard = KeyUnlockGuard {
            if (!sessions.isBiometricOpen()) {
                prompts++
                sessions.markBiometric()
            }
            null
        }
        var installed = 0
        var saved = 0

        val result = finishOnboardingAfterAuthorizedKeys(
            unlockGuard = guard,
            verify = {
                now = 70_000L
                "stackward-agent"
            },
            detectHostType = { HostType.PLAIN_LINUX },
            buildProfile = { profile },
            installCheck = {
                installed++
                null
            },
            saveProfile = { saved++ },
        )

        assertEquals("stackward-agent", result.verificationOutput)
        assertEquals(2, prompts) // at the first guard (t=0) and after verify (t=70 s)
        assertEquals(1, installed)
        assertEquals(1, saved)
    }

    @Test
    fun cancelledSecondGuard_throwsAndNeverInstallsOrSaves() = runBlocking {
        var guardCalls = 0
        val guard = KeyUnlockGuard {
            guardCalls++
            if (guardCalls >= 2) "Fingerprint cancelled — nothing was checked" else null
        }
        var installed = false
        var saved = false
        var detected = false

        try {
            finishOnboardingAfterAuthorizedKeys(
                unlockGuard = guard,
                verify = { "stackward-agent" },
                detectHostType = {
                    detected = true
                    HostType.PLAIN_LINUX
                },
                buildProfile = { profile },
                installCheck = {
                    installed = true
                    null
                },
                saveProfile = { saved = true },
            )
            fail("expected UnlockCancelledException")
        } catch (error: UnlockCancelledException) {
            assertEquals("Fingerprint cancelled — nothing was checked", error.message)
        }

        assertEquals(2, guardCalls)
        assertFalse(detected)
        assertFalse(installed)
        assertFalse(saved)
    }
}
