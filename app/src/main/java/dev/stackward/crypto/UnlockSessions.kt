package dev.stackward.crypto

import java.security.KeyPair
import java.util.concurrent.ConcurrentHashMap

/**
 * Fixed unlock window: a fingerprint or password opens the key for [windowMs] from that moment.
 * Reading the key or checking the window never extends it. At `clock() == start + windowMs` the
 * window is closed.
 */
class UnlockSessions(
    private val windowMs: Long,
    private val clock: () -> Long,
) {
    private val softwareKeys = ConcurrentHashMap<String, Pair<KeyPair, Long>>()

    @Volatile
    private var biometricUntil = 0L

    fun markBiometric() {
        biometricUntil = clock() + windowMs
    }

    fun isBiometricOpen(): Boolean = clock() < biometricUntil

    fun putSoftwareKey(alias: String, keyPair: KeyPair) {
        softwareKeys[alias] = keyPair to (clock() + windowMs)
    }

    /** Returns the in-memory key, or null (and drops it) once the window has ended. */
    fun softwareKey(alias: String): KeyPair? {
        val entry = softwareKeys[alias] ?: return null
        if (clock() >= entry.second) {
            softwareKeys.remove(alias, entry)
            return null
        }
        return entry.first
    }

    /** Drops one software key without touching the biometric window (e.g. after delete). */
    fun removeSoftwareKey(alias: String) {
        softwareKeys.remove(alias)
    }

    /** Ends this alias's software window and the biometric window. */
    fun close(alias: String) {
        softwareKeys.remove(alias)
        biometricUntil = 0L
    }

    fun clear() {
        softwareKeys.clear()
        biometricUntil = 0L
    }
}
