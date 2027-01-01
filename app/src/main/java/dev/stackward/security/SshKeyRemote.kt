package dev.stackward.security

import dev.stackward.connection.SshConnectionConfig
import dev.stackward.connection.SshConnectionManager
import dev.stackward.connection.SshException
import dev.stackward.crypto.KeyLockedException

/** What rotation and revoke need from SSH. An interface so the flows are testable without Android and without SSH. */
interface KeyRemote {
    /** Runs [command] on [target] authenticating with [alias]; returns stdout. Throws on connection failure or non-zero exit. One attempt, no retry. */
    suspend fun run(target: KeyTarget, command: String, alias: String): String
    /** True when [target] accepts [alias] (runs `whoami`, stdout must contain target.username). Throws or returns false otherwise. */
    suspend fun verify(target: KeyTarget, alias: String): Boolean
}

class SshKeyRemote(private val ssh: SshConnectionManager) : KeyRemote {

    override suspend fun run(target: KeyTarget, command: String, alias: String): String {
        val result = ssh.executeCommand(
            config = SshConnectionConfig(
                host = target.host,
                port = target.port,
                username = target.username,
                useAgentKey = true,
            ),
            command = command,
            expectedFingerprint = target.hostKeyFingerprint,
            keyAlias = alias,
            jumpHost = target.jumpHost,
            jumpHostPort = target.jumpHostPort,
            jumpHostKeyFingerprint = target.jumpHostKeyFingerprint,
        )
        if (!result.isSuccess) {
            val detail = result.stderr.ifBlank { result.stdout }.ifBlank { "exit ${result.exitStatus}" }
            throw SshException("Remote command failed (${result.exitStatus}): $detail")
        }
        return result.stdout
    }

    override suspend fun verify(target: KeyTarget, alias: String): Boolean {
        val stdout = try {
            run(target, "whoami", alias)
        } catch (error: KeyLockedException) {
            throw error
        } catch (_: Exception) {
            return false
        }
        return stdout.lineSequence().any { it.trim() == target.username }
    }
}
