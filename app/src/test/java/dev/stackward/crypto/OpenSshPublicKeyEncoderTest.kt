package dev.stackward.crypto

import dev.stackward.connection.AgentSshKeyProvider
import net.schmizz.sshj.common.Buffer
import net.schmizz.sshj.common.KeyType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.KeyPairGenerator
import java.security.interfaces.ECPublicKey
import java.security.spec.ECGenParameterSpec
import java.util.Base64

class OpenSshPublicKeyEncoderTest {

    @Test
    fun `encodes ECDSA P-256 public key in OpenSSH format`() {
        val generator = KeyPairGenerator.getInstance("EC")
        generator.initialize(ECGenParameterSpec("secp256r1"))
        val pair = generator.generateKeyPair()

        val line = OpenSshPublicKeyEncoder.encode(pair.public, "test-comment")
        val parts = line.split(" ")
        assertEquals(3, parts.size)
        assertEquals("ecdsa-sha2-nistp256", parts[0])
        assertEquals("test-comment", parts[2])

        val decoded = Base64.getDecoder().decode(parts[1])
        val buffer = Buffer.PlainBuffer(decoded)
        assertEquals("ecdsa-sha2-nistp256", buffer.readString())
        assertEquals("nistp256", buffer.readString())
        val point = buffer.readBytes()
        assertEquals(65, point.size)
        assertEquals(0x04.toByte(), point[0])
        assertEquals(0, buffer.available())

        val readBuf = Buffer.PlainBuffer(decoded)
        assertEquals("ecdsa-sha2-nistp256", readBuf.readString())
        val parsed = KeyType.ECDSA256.readPubKeyFromBuffer(readBuf)
        assertTrue(parsed is ECPublicKey)
        assertEquals((pair.public as ECPublicKey).w, (parsed as ECPublicKey).w)
    }

    @Test
    fun `encodes Ed25519 public key in OpenSSH format`() {
        val pair = KeyPairGenerator.getInstance("Ed25519").generateKeyPair()

        val line = OpenSshPublicKeyEncoder.encode(pair.public, "ed-comment")
        val parts = line.split(" ")
        assertEquals(3, parts.size)
        assertEquals("ssh-ed25519", parts[0])
        assertEquals("ed-comment", parts[2])

        val decoded = Base64.getDecoder().decode(parts[1])
        val readBuf = Buffer.PlainBuffer(decoded)
        assertEquals("ssh-ed25519", readBuf.readString())
        val parsed = KeyType.ED25519.readPubKeyFromBuffer(readBuf)
        assertEquals(pair.public, parsed)
    }

    @Test
    fun `AgentSshKeyProvider selects KeyType from public key`() {
        val ecGen = KeyPairGenerator.getInstance("EC").apply {
            initialize(ECGenParameterSpec("secp256r1"))
        }
        val ecPair = ecGen.generateKeyPair()
        assertEquals(KeyType.ECDSA256, AgentSshKeyProvider(ecPair).type)

        val edPair = KeyPairGenerator.getInstance("Ed25519").generateKeyPair()
        assertEquals(KeyType.ED25519, AgentSshKeyProvider(edPair).type)
    }
}
