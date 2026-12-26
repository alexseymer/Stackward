package dev.stackward.connection

import android.security.keystore.UserNotAuthenticatedException
import android.util.Log
import dev.stackward.crypto.AgentKeyManager
import dev.stackward.crypto.KeyLockedException
import dev.stackward.crypto.keyLockedIfKeystoreRejected
import dev.stackward.onboarding.ServerProfile
import dev.stackward.security.SecuritySettingsRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import com.hierynomus.sshj.key.KeyAlgorithm
import net.schmizz.sshj.DefaultConfig
import net.schmizz.sshj.SSHClient
import net.schmizz.sshj.common.Factory
import net.schmizz.sshj.connection.channel.direct.DirectConnection
import net.schmizz.sshj.connection.channel.direct.Session
import net.schmizz.sshj.signature.Signature
import net.schmizz.sshj.signature.SignatureECDSA
import net.schmizz.sshj.userauth.keyprovider.OpenSSHKeyFile
import net.schmizz.sshj.userauth.password.PasswordUtils
import java.io.StringReader
import java.security.PrivateKey
import java.security.PublicKey
import java.util.concurrent.TimeUnit

/**
 * SSH connection manager with TOFU host key pinning, jump-host support, and retries.
 */
class SshConnectionManager(
    private val keyManager: AgentKeyManager,
    private val pinStore: HostKeyPinStore,
    private val securitySettings: SecuritySettingsRepository,
    private val connectionHealth: ConnectionHealthRepository,
) {

    suspend fun execute(
        profile: ServerProfile,
        command: String,
        username: String = profile.username,
        keyAlias: String? = null,
    ): String = executeWithRetry(
        profile = profile,
        command = command,
        username = username,
        keyAlias = keyAlias,
    )

    suspend fun executeWithRetry(
        profile: ServerProfile,
        command: String,
        username: String = profile.username,
        keyAlias: String? = null,
        maxAttempts: Int = DEFAULT_RETRY_ATTEMPTS,
    ): String = withContext(Dispatchers.IO) {
        executeSshWithRetry(
            maxAttempts = maxAttempts,
            delayMs = { delay(it) },
            backoffDelayMs = ::sshBackoffDelayMs,
            isUserNotAuthenticated = { it is UserNotAuthenticatedException },
            onSuccess = { connectionHealth.recordSuccess(profile.id) },
            onFailure = { error -> connectionHealth.recordFailure(profile.id, error.message) },
            onAttemptFailed = { attempt, error ->
                Log.w(TAG, "SSH attempt ${attempt + 1}/$maxAttempts failed for ${profile.host}", error)
            },
        ) {
            executeCommand(
                profile = profile,
                command = command,
                username = username,
                keyAlias = keyAlias,
            ).outputOrThrow()
        }
    }

    suspend fun executeCommand(
        config: SshConnectionConfig,
        command: String,
        expectedFingerprint: String? = null,
        keyAlias: String? = null,
        jumpHost: String? = null,
        jumpHostPort: Int = 22,
        jumpHostKeyFingerprint: String? = null,
    ): SshCommandResult = withContext(Dispatchers.IO) {
        val resources = connect(
            config = config,
            expectedFingerprint = expectedFingerprint,
            keyAlias = keyAlias,
            jumpHost = jumpHost,
            jumpHostPort = jumpHostPort,
            jumpHostKeyFingerprint = jumpHostKeyFingerprint,
        )
        try {
            resources.target.startSession().use { session ->
                session.exec(command).use { stream ->
                    readCommandResult(stream)
                }
            }
        } finally {
            if (resources.target.isConnected) resources.target.disconnect()
            resources.tunnel?.close()
            if (resources.jump?.isConnected == true) resources.jump.disconnect()
        }
    }

    private suspend fun executeCommand(
        profile: ServerProfile,
        command: String,
        username: String,
        keyAlias: String?,
    ): SshCommandResult {
        return executeCommand(
            config = SshConnectionConfig(
                host = profile.host,
                port = profile.port,
                username = username,
                useAgentKey = true,
            ),
            command = command,
            expectedFingerprint = profile.hostKeyFingerprint,
            keyAlias = keyAlias,
            jumpHost = profile.jumpHost,
            jumpHostPort = profile.jumpHostPort,
            jumpHostKeyFingerprint = profile.jumpHostKeyFingerprint,
        )
    }

    /**
     * Installs [publicKeyOpenSsh] into the remote user's `~/.ssh/authorized_keys`
     * (home directory only — no root/sudo). Equivalent to a minimal ssh-copy-id.
     */
    suspend fun installAuthorizedKey(
        config: SshConnectionConfig,
        publicKeyOpenSsh: String,
        expectedFingerprint: String? = null,
        jumpHost: String? = null,
        jumpHostPort: Int = 22,
        jumpHostKeyFingerprint: String? = null,
    ): SshCommandResult {
        val keyLine = publicKeyOpenSsh.trim()
        require(keyLine.isNotEmpty()) { "Public key must not be empty" }
        require('\n' !in keyLine && '\r' !in keyLine) { "Public key must be a single line" }

        val quotedKey = shellSingleQuote(keyLine)
        val remoteScript = """
            set -euo pipefail
            umask 077
            mkdir -p "${'$'}HOME/.ssh"
            chmod 700 "${'$'}HOME/.ssh"
            touch "${'$'}HOME/.ssh/authorized_keys"
            chmod 600 "${'$'}HOME/.ssh/authorized_keys"
            if ! grep -qxF -- $quotedKey "${'$'}HOME/.ssh/authorized_keys"; then
              printf '%s\n' $quotedKey >> "${'$'}HOME/.ssh/authorized_keys"
            fi
            echo STACKWARD_KEY_INSTALLED=1
            whoami
        """.trimIndent()
        val command = "bash -c ${shellSingleQuote(remoteScript)}"

        return executeCommand(
            config = config,
            command = command,
            expectedFingerprint = expectedFingerprint,
            keyAlias = null,
            jumpHost = jumpHost,
            jumpHostPort = jumpHostPort,
            jumpHostKeyFingerprint = jumpHostKeyFingerprint,
        )
    }

    suspend fun installAuthorizedKey(
        config: SshConnectionConfig,
        publicKeyOpenSsh: String,
        jumpHost: String? = null,
        jumpHostPort: Int = 22,
        jumpHostKeyFingerprint: String? = null,
    ): SshCommandResult {
        val trimmedKey = publicKeyOpenSsh.trim()
        require(trimmedKey.isNotEmpty()) { "Public key required" }
        val quotedKey = shellSingleQuote(trimmedKey)
        val command = """
            set -e
            mkdir -p ~/.ssh && chmod 700 ~/.ssh
            touch ~/.ssh/authorized_keys && chmod 600 ~/.ssh/authorized_keys
            grep -Fqx $quotedKey ~/.ssh/authorized_keys || echo $quotedKey >> ~/.ssh/authorized_keys
            echo STACKWARD_KEY_INSTALLED=1
        """.trimIndent()
        return executeCommand(
            config = config,
            command = command,
            jumpHost = jumpHost,
            jumpHostPort = jumpHostPort,
            jumpHostKeyFingerprint = jumpHostKeyFingerprint,
        )
    }

    suspend fun verifyAgentConnection(
        host: String,
        port: Int,
        expectedFingerprint: String,
        username: String = AGENT_USERNAME,
        keyAlias: String? = null,
        jumpHost: String? = null,
        jumpHostPort: Int = 22,
        jumpHostKeyFingerprint: String? = null,
    ): SshCommandResult = executeCommand(
        config = SshConnectionConfig(
            host = host,
            port = port,
            username = username,
            useAgentKey = true,
        ),
        command = "whoami && id -Gn",
        expectedFingerprint = expectedFingerprint,
        keyAlias = keyAlias,
        jumpHost = jumpHost,
        jumpHostPort = jumpHostPort,
        jumpHostKeyFingerprint = jumpHostKeyFingerprint,
    )

    fun verifyHostKey(profile: ServerProfile, actualFingerprint: String): Boolean {
        return profile.hostKeyFingerprint == actualFingerprint
    }

    private fun connect(
        config: SshConnectionConfig,
        expectedFingerprint: String?,
        keyAlias: String?,
        jumpHost: String?,
        jumpHostPort: Int = 22,
        jumpHostKeyFingerprint: String? = null,
    ): ConnectedClients {
        val resolvedAlias = when {
            !config.useAgentKey -> null
            keyAlias != null -> keyAlias
            else -> securitySettings.getActiveKeyAlias()
        }

        return try {
            if (!jumpHost.isNullOrBlank()) {
                Log.i(TAG, "SSH connect ${config.username}@${config.host}:${config.port} via $jumpHost:$jumpHostPort")
                connectViaJumpHost(
                    config = config,
                    expectedFingerprint = expectedFingerprint,
                    keyAlias = resolvedAlias,
                    jumpHost = jumpHost,
                    jumpHostPort = jumpHostPort,
                    jumpHostKeyFingerprint = jumpHostKeyFingerprint,
                )
            } else {
                Log.i(TAG, "SSH connect ${config.username}@${config.host}:${config.port} direct")
                val target = connectDirect(
                    config = config,
                    expectedFingerprint = expectedFingerprint,
                    keyAlias = resolvedAlias,
                )
                ConnectedClients(target = target, jump = null, tunnel = null)
            }
        } catch (error: Exception) {
            Log.e(TAG, "SSH connect failed ${config.username}@${config.host}:${config.port}", error)
            throw error
        }
    }

    private fun connectViaJumpHost(
        config: SshConnectionConfig,
        expectedFingerprint: String?,
        keyAlias: String?,
        jumpHost: String,
        jumpHostPort: Int,
        jumpHostKeyFingerprint: String?,
    ): ConnectedClients {
        val jumpConfig = SshConnectionConfig(
            host = jumpHost,
            port = jumpHostPort,
            username = config.username,
            useAgentKey = config.useAgentKey,
            password = config.password,
            privateKeyPem = config.privateKeyPem,
            privateKeyPassphrase = config.privateKeyPassphrase,
        )
        val jumpClient = connectDirect(
            config = jumpConfig,
            expectedFingerprint = jumpHostKeyFingerprint,
            keyAlias = keyAlias,
        )
        val tunnel = jumpClient.newDirectConnection(config.host, config.port)
        val target = createSshClient()
        val verifier = TofuHostKeyVerifier(pinStore, config.host, config.port)
        target.addHostKeyVerifier(verifier)
        target.connectTimeout = CONNECT_TIMEOUT_MS.toInt()
        target.timeout = COMMAND_TIMEOUT_MS.toInt()
        target.connectVia(tunnel)

        expectedFingerprint?.let { expected ->
            val actual = verifier.lastFingerprint
                ?: throw SshException("Host key fingerprint missing after jump connect")
            if (actual != expected) {
                target.disconnect()
                jumpClient.disconnect()
                tunnel.close()
                throw SshException("Target host key mismatch during jump verification")
            }
        }

        authenticate(target, config, keyAlias)
        return ConnectedClients(target = target, jump = jumpClient, tunnel = tunnel)
    }

    private fun connectDirect(
        config: SshConnectionConfig,
        expectedFingerprint: String?,
        keyAlias: String?,
    ): SSHClient {
        val client = createSshClient()
        val verifier = TofuHostKeyVerifier(pinStore, config.host, config.port)
        client.addHostKeyVerifier(verifier)
        client.connectTimeout = CONNECT_TIMEOUT_MS.toInt()
        client.timeout = COMMAND_TIMEOUT_MS.toInt()
        client.connect(config.host, config.port)

        expectedFingerprint?.let { expected ->
            val actual = verifier.lastFingerprint
                ?: throw SshException("Host key fingerprint missing after connect")
            if (actual != expected) {
                client.disconnect()
                throw SshException("Host key mismatch during verification")
            }
        }

        authenticate(client, config, keyAlias)
        return client
    }

    private fun authenticate(
        client: SSHClient,
        config: SshConnectionConfig,
        keyAlias: String?,
    ) {
        val method = when {
            config.useAgentKey -> "agent-key"
            !config.privateKeyPem.isNullOrBlank() -> "private-key"
            !config.password.isNullOrBlank() -> "password"
            else -> "none"
        }
        Log.i(TAG, "SSH auth $method as ${config.username}@${config.host}")
        try {
            when {
                config.useAgentKey -> {
                    val alias = keyAlias ?: securitySettings.getActiveKeyAlias()
                    try {
                        val keyPair = keyManager.getKeyPair(alias)
                            ?: throw SshException("Agent SSH key not found on device ($alias)")
                        client.authPublickey(config.username, AgentSshKeyProvider(keyPair))
                    } catch (error: KeyLockedException) {
                        throw error
                    } catch (error: Exception) {
                        val locked = keyLockedIfKeystoreRejected(
                            error,
                            isUserNotAuthenticated = { it is UserNotAuthenticatedException },
                        )
                        if (locked != null) {
                            keyManager.endUnlock(alias)
                            throw locked
                        }
                        throw error
                    }
                }
                !config.privateKeyPem.isNullOrBlank() -> {
                    val keyProvider = OpenSSHKeyFile()
                    keyProvider.init(
                        StringReader(config.privateKeyPem),
                        PasswordUtils.createOneOff(config.privateKeyPassphrase?.toCharArray()),
                    )
                    client.authPublickey(config.username, keyProvider)
                }
                !config.password.isNullOrBlank() -> {
                    client.authPassword(config.username, config.password)
                }
                else -> throw SshException("No SSH authentication method configured")
            }
        } catch (error: Exception) {
            Log.e(TAG, "SSH auth failed ($method) ${config.username}@${config.host}", error)
            throw error
        }

        if (!client.isAuthenticated) {
            client.disconnect()
            throw SshException("SSH authentication failed for ${config.username}@${config.host}")
        }
    }

    private fun readCommandResult(stream: Session.Command): SshCommandResult {
        val stdout = stream.inputStream.bufferedReader().readText()
        val stderr = stream.errorStream.bufferedReader().readText()
        stream.join(COMMAND_TIMEOUT_MS, TimeUnit.MILLISECONDS)
        return SshCommandResult(
            stdout = stdout,
            stderr = stderr,
            exitStatus = stream.exitStatus ?: -1,
        )
    }

    private fun shellSingleQuote(value: String): String {
        return "'" + value.replace("'", "'\"'\"'") + "'"
    }

    private data class ConnectedClients(
        val target: SSHClient,
        val jump: SSHClient?,
        val tunnel: DirectConnection?,
    )

    private fun createSshClient(): SSHClient {
        val config = DefaultConfig().apply {
            keyAlgorithms = keyAlgorithms.map { factory ->
                if (factory.name == "ecdsa-sha2-nistp256") {
                    object : Factory.Named<KeyAlgorithm> {
                        override fun getName(): String = factory.name
                        override fun create(): KeyAlgorithm {
                            val delegate = factory.create()
                            return object : KeyAlgorithm by delegate {
                                override fun newSignature(): Signature = KeystoreFriendlyEcdsa256Signature()
                            }
                        }
                    }
                } else {
                    factory
                }
            }
        }
        return SSHClient(config)
    }

    companion object {
        private const val TAG = "Stackward"
        /** Default agent account username (recommended least-privilege identity). */
        const val AGENT_USERNAME = ServerProfile.DEFAULT_AGENT_USERNAME
        private const val CONNECT_TIMEOUT_MS = 15_000L
        private const val COMMAND_TIMEOUT_MS = 120_000L
        private const val DEFAULT_RETRY_ATTEMPTS = 3
    }
}

internal fun sshBackoffDelayMs(attempt: Int): Long =
    (1_000L shl attempt).coerceAtMost(30_000L)

/**
 * SSH retry loop without Android types. [KeyLockedException] and Keystore signing rejections
 * (via [isUserNotAuthenticated] on the cause chain) abort immediately with [KeyLockedException].
 */
internal suspend fun executeSshWithRetry(
    maxAttempts: Int,
    delayMs: suspend (Long) -> Unit,
    backoffDelayMs: (Int) -> Long,
    isUserNotAuthenticated: (Throwable) -> Boolean,
    onSuccess: () -> Unit,
    onFailure: (Exception) -> Unit,
    onAttemptFailed: (attempt: Int, error: Exception) -> Unit,
    block: suspend () -> String,
): String {
    var lastError: Exception? = null
    repeat(maxAttempts) { attempt ->
        try {
            val result = block()
            onSuccess()
            return result
        } catch (error: KeyLockedException) {
            throw error
        } catch (error: Exception) {
            val locked = keyLockedIfKeystoreRejected(error, isUserNotAuthenticated)
            if (locked != null) throw locked
            lastError = error
            onAttemptFailed(attempt, error)
            onFailure(error)
            if (attempt < maxAttempts - 1) {
                delayMs(backoffDelayMs(attempt))
            }
        }
    }
    throw lastError ?: SshException("SSH command failed after $maxAttempts attempts")
}

/**
 * Uses JCA's default provider selection for ECDSA P-256 signing so AndroidKeyStore private keys
 * are signed by AndroidKeyStore instead of being forced onto BouncyCastle.
 */
private class KeystoreFriendlyEcdsa256Signature : Signature {
    private val delegate = SignatureECDSA("SHA256withECDSA", "ecdsa-sha2-nistp256")
    private val jcaSignature: java.security.Signature =
        java.security.Signature.getInstance("SHA256withECDSA")
    private var verifying = false

    override fun getSignatureName(): String = delegate.signatureName

    override fun initVerify(publicKey: PublicKey) {
        verifying = true
        delegate.initVerify(publicKey)
    }

    override fun initSign(privateKey: PrivateKey) {
        verifying = false
        jcaSignature.initSign(privateKey)
    }

    override fun update(H: ByteArray) {
        if (verifying) delegate.update(H) else jcaSignature.update(H)
    }

    override fun update(H: ByteArray, off: Int, len: Int) {
        if (verifying) delegate.update(H, off, len) else jcaSignature.update(H, off, len)
    }

    override fun sign(): ByteArray = jcaSignature.sign()

    override fun encode(sig: ByteArray): ByteArray = delegate.encode(sig)

    override fun verify(sig: ByteArray): Boolean = delegate.verify(sig)
}

private inline fun <T> SSHClient.use(block: (SSHClient) -> T): T {
    try {
        return block(this)
    } finally {
        if (isConnected) {
            disconnect()
        }
    }
}

private inline fun <T> Session.use(block: (Session) -> T): T {
    try {
        return block(this)
    } finally {
        close()
    }
}

private inline fun <T> Session.Command.use(block: (Session.Command) -> T): T {
    try {
        return block(this)
    } finally {
        close()
    }
}
