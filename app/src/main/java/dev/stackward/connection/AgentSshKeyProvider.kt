package dev.stackward.connection

import net.schmizz.sshj.common.KeyType
import net.schmizz.sshj.userauth.keyprovider.KeyProvider
import java.security.PrivateKey
import java.security.PublicKey
import java.security.interfaces.ECPublicKey

/**
 * SSHJ [KeyProvider] backed by an Ed25519 or ECDSA P-256 [java.security.KeyPair].
 */
class AgentSshKeyProvider(
    private val keyPair: java.security.KeyPair,
) : KeyProvider {

    override fun getPrivate(): PrivateKey = keyPair.private

    override fun getPublic(): PublicKey = keyPair.public

    override fun getType(): KeyType = when (keyPair.public) {
        is ECPublicKey -> KeyType.ECDSA256
        else -> KeyType.ED25519
    }
}
