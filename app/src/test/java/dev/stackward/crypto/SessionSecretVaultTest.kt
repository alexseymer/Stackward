package dev.stackward.crypto

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SessionSecretVaultTest {

    @Test
    fun putGetAndHas_roundTrip() {
        val vault = SessionSecretVault()
        assertFalse(vault.has(SessionSecretVault.Slot.SSH_PASSWORD))

        vault.put(SessionSecretVault.Slot.SSH_PASSWORD, "secret")
        assertTrue(vault.has(SessionSecretVault.Slot.SSH_PASSWORD))
        assertEquals("secret", vault.get(SessionSecretVault.Slot.SSH_PASSWORD))
    }

    @Test
    fun clearSlot_removesSecret() {
        val vault = SessionSecretVault()
        vault.put(SessionSecretVault.Slot.PRIVATE_KEY_PEM, "-----BEGIN PRIVATE KEY-----")
        vault.clear(SessionSecretVault.Slot.PRIVATE_KEY_PEM)
        assertNull(vault.get(SessionSecretVault.Slot.PRIVATE_KEY_PEM))
    }

    @Test
    fun clear_wipesAllSlots() {
        val vault = SessionSecretVault()
        vault.put(SessionSecretVault.Slot.SSH_PASSWORD, "pw")
        vault.put(SessionSecretVault.Slot.PRIVATE_KEY_PASSPHRASE, "phrase")
        vault.clear()
        assertFalse(vault.has(SessionSecretVault.Slot.SSH_PASSWORD))
        assertFalse(vault.has(SessionSecretVault.Slot.PRIVATE_KEY_PASSPHRASE))
    }

    @Test
    fun putEmpty_clearsSlot() {
        val vault = SessionSecretVault()
        vault.put(SessionSecretVault.Slot.SSH_PASSWORD, "pw")
        vault.put(SessionSecretVault.Slot.SSH_PASSWORD, "")
        assertFalse(vault.has(SessionSecretVault.Slot.SSH_PASSWORD))
    }

    @Test
    fun tamperedEntry_isNotDecrypted() {
        val vault = SessionSecretVault()
        vault.put(SessionSecretVault.Slot.SSH_PASSWORD, "secret")
        val sealed = vault.sealedEntry(SessionSecretVault.Slot.SSH_PASSWORD)!!
        sealed[sealed.size - 1] = (sealed[sealed.size - 1].toInt() xor 0x01).toByte()
        assertNull(vault.get(SessionSecretVault.Slot.SSH_PASSWORD))
        assertFalse(vault.has(SessionSecretVault.Slot.SSH_PASSWORD))
    }

    @Test
    fun tamperedCiphertextByte_isNotDecrypted() {
        val vault = SessionSecretVault()
        vault.put(SessionSecretVault.Slot.PRIVATE_KEY_PEM, "-----BEGIN PRIVATE KEY-----")
        val sealed = vault.sealedEntry(SessionSecretVault.Slot.PRIVATE_KEY_PEM)!!
        sealed[12] = (sealed[12].toInt() xor 0x80).toByte() // first ciphertext byte after the 12-byte IV
        assertNull(vault.get(SessionSecretVault.Slot.PRIVATE_KEY_PEM))
    }

    @Test
    fun sameValue_getsAFreshIvEachTime() {
        val vault = SessionSecretVault()
        vault.put(SessionSecretVault.Slot.SSH_PASSWORD, "pw")
        val first = vault.sealedEntry(SessionSecretVault.Slot.SSH_PASSWORD)!!.copyOf()
        vault.put(SessionSecretVault.Slot.SSH_PASSWORD, "pw")
        val second = vault.sealedEntry(SessionSecretVault.Slot.SSH_PASSWORD)!!
        assertFalse(first.copyOfRange(0, 12).contentEquals(second.copyOfRange(0, 12)))
        assertEquals("pw", vault.get(SessionSecretVault.Slot.SSH_PASSWORD))
    }
}
