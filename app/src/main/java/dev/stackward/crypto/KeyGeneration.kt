package dev.stackward.crypto

import dev.stackward.security.AppUnlock
import java.security.KeyPair

/**
 * Generates an agent keypair, prompting for a sealing password when the Keystore path is
 * unavailable or fails (common on Pixel even when biometrics are enrolled).
 */
suspend fun AgentKeyManager.generateKeypairWithPasswordPrompt(
    unlock: AppUnlock,
    replaceExisting: Boolean = true,
    alias: String = AgentKeyManager.KEY_ALIAS,
): KeyPair? {
    var password: CharArray? = if (needsPasswordForNewKey()) {
        unlock.askNewPassword()
    } else {
        null
    }
    if (needsPasswordForNewKey() && password == null) return null

    while (true) {
        try {
            return generateKeypair(alias = alias, replaceExisting = replaceExisting, password = password)
        } catch (_: SoftwareKeyPasswordRequiredException) {
            password?.fill('\u0000')
            password = unlock.askNewPassword() ?: return null
        }
    }
}