package dev.stackward.security

import dev.stackward.crypto.AgentKeyManager
import dev.stackward.crypto.KeyLockedException
import dev.stackward.crypto.OpenSshPublicKeyEncoder
import dev.stackward.crypto.SoftwareKeyPasswordRequiredException
import dev.stackward.permissions.AuditEntry
import dev.stackward.permissions.PermissionTier
import kotlinx.coroutines.CancellationException

interface RotationKeys {
    fun activeAlias(): String
    fun inactiveAlias(): String
    /** Persists synchronously; throws when the write did not land. */
    fun setActiveAlias(alias: String)
    fun hasKeypair(alias: String): Boolean
    fun publicKeyLine(alias: String): String
    fun generate(alias: String, password: CharArray?)
    fun delete(alias: String)
}

class AgentRotationKeys(
    private val keys: AgentKeyManager,
    private val settings: SecuritySettingsRepository,
) : RotationKeys {
    override fun activeAlias(): String = settings.getActiveKeyAlias()
    override fun inactiveAlias(): String = settings.getInactiveKeyAlias()
    override fun setActiveAlias(alias: String) = settings.setActiveKeyAlias(alias)
    override fun hasKeypair(alias: String): Boolean = keys.hasKeypair(alias)
    override fun publicKeyLine(alias: String): String = keys.getPublicKeyOpenSSH(alias)
    override fun generate(alias: String, password: CharArray?) {
        keys.generateKeypair(alias, replaceExisting = false, password = password)
    }
    override fun delete(alias: String) = keys.deleteKeypair(alias)
}

fun interface KeyUnlocker {
    suspend fun ensureUnlocked(alias: String): Boolean
}

sealed interface RotationOutcome {
    /** New key active everywhere. [oldKeyStillOn]: hosts where removing the old entry failed or was cancelled. */
    data class Rotated(val newPublicKeyLine: String, val oldKeyStillOn: List<String>) : RotationOutcome
    /** Old key still active and valid everywhere. [failedHosts] labels; [cancelled] = user cancelled an unlock;
     *  [newKeyStillOn] = hosts where the rollback could not remove the new (already deleted) key line. */
    data class Aborted(
        val failedHosts: List<String>,
        val cancelled: Boolean,
        val newKeyStillOn: List<String>,
        val reason: String?,
    ) : RotationOutcome
}

/**
 * Rotates the agent SSH key on every jump host and host: push the new key, verify it,
 * switch the active alias, then remove the old key. The old key stays usable until
 * every target has accepted the new one.
 */
class KeyRotationService(
    private val keys: RotationKeys,
    private val remote: KeyRemote,
    private val audit: (AuditEntry) -> Unit,
    private val clock: () -> Long = System::currentTimeMillis,
) {

    suspend fun rotate(
        targets: List<KeyTarget>,
        newKeyPassword: CharArray?,
        unlocker: KeyUnlocker,
    ): RotationOutcome {
        require(targets.isNotEmpty()) { "No hosts to rotate" }
        val old = keys.activeAlias()
        val new = keys.inactiveAlias()
        require(keys.hasKeypair(old)) { "No active SSH key found on device" }

        val progress = targets.associate { it.label to TargetProgress() }

        if (keys.hasKeypair(new)) {
            keys.delete(new)
        }
        try {
            keys.generate(new, newKeyPassword)
        } catch (error: SoftwareKeyPasswordRequiredException) {
            runCatching { keys.delete(new) }
            throw error
        } catch (error: Exception) {
            runCatching { keys.delete(new) }
            return abort(
                targets = targets,
                progress = progress,
                oldMarker = markerOrNull(old),
                failedHosts = emptyList(),
                cancelled = false,
                newKeyStillOn = emptyList(),
                reason = error.message,
            )
        }

        val oldLine = keys.publicKeyLine(old)
        val newLine = keys.publicKeyLine(new)
        val oldMarker = OpenSshPublicKeyEncoder.keyMarker(oldLine)
        val newMarker = OpenSshPublicKeyEncoder.keyMarker(newLine)
        require(newMarker != oldMarker) { "New key marker must differ from the old key marker" }

        val pushed = mutableListOf<KeyTarget>()
        val failedHosts = mutableListOf<String>()
        var cancelled = false

        for (target in targets) {
            val pushStep = withKey(old, unlocker) {
                if (pushed.none { it.label == target.label }) pushed += target
                remote.run(target, AuthorizedKeysCommands.pushKey(newLine), old)
            }
            when (pushStep) {
                is KeyStep.Cancelled -> {
                    cancelled = true
                    progress.getValue(target.label).push = "failed"
                    break
                }
                is KeyStep.Failed -> {
                    progress.getValue(target.label).push = "failed"
                    failedHosts += target.label
                    continue
                }
                is KeyStep.Ok -> progress.getValue(target.label).push = "ok"
            }

            val verifyStep = withKey(new, unlocker) { remote.verify(target, new) }
            when (verifyStep) {
                is KeyStep.Cancelled -> {
                    cancelled = true
                    progress.getValue(target.label).verify = "failed"
                    break
                }
                is KeyStep.Failed -> {
                    progress.getValue(target.label).verify = "failed"
                    failedHosts += target.label
                }
                is KeyStep.Ok -> {
                    if (verifyStep.value) {
                        progress.getValue(target.label).verify = "ok"
                    } else {
                        progress.getValue(target.label).verify = "failed"
                        failedHosts += target.label
                    }
                }
            }
        }

        if (failedHosts.isNotEmpty() || cancelled) {
            val newKeyStillOn = rollback(pushed, old, newMarker, unlocker, skipPrompts = cancelled)
            runCatching { keys.delete(new) }
            return abort(
                targets = targets,
                progress = progress,
                oldMarker = oldMarker,
                failedHosts = failedHosts,
                cancelled = cancelled,
                newKeyStillOn = newKeyStillOn,
                reason = null,
            )
        }

        try {
            keys.setActiveAlias(new)
        } catch (error: Exception) {
            // A failed commit() may still have changed the in-memory value: point it back at the old key.
            runCatching { keys.setActiveAlias(old) }
            val newKeyStillOn = rollback(pushed, old, newMarker, unlocker)
            runCatching { keys.delete(new) }
            return abort(
                targets = targets,
                progress = progress,
                oldMarker = oldMarker,
                failedHosts = emptyList(),
                cancelled = false,
                newKeyStillOn = newKeyStillOn,
                reason = error.message,
            )
        }

        val oldKeyStillOn = mutableListOf<String>()
        var stopRemovingOld = false
        for (target in targets.asReversed()) {
            if (stopRemovingOld) {
                oldKeyStillOn += target.label
                continue
            }
            val removeStep = withKey(new, unlocker) {
                remote.run(target, AuthorizedKeysCommands.revokeKey(oldMarker), new)
            }
            when (removeStep) {
                is KeyStep.Ok -> progress.getValue(target.label).oldRemoved = "ok"
                is KeyStep.Cancelled -> {
                    progress.getValue(target.label).oldRemoved = "failed"
                    oldKeyStillOn += target.label
                    stopRemovingOld = true
                }
                is KeyStep.Failed -> {
                    progress.getValue(target.label).oldRemoved = "failed"
                    oldKeyStillOn += target.label
                }
            }
        }

        runCatching { keys.delete(old) } // the rotation is valid either way
        writeAudit(
            targets = targets,
            progress = progress,
            oldMarker = oldMarker,
            completed = true,
        )
        return RotationOutcome.Rotated(newPublicKeyLine = newLine, oldKeyStillOn = oldKeyStillOn)
    }

    private suspend fun rollback(
        pushed: List<KeyTarget>,
        old: String,
        newMarker: String,
        unlocker: KeyUnlocker,
        skipPrompts: Boolean = false,
    ): List<String> {
        val stillOn = mutableListOf<String>()
        var stop = skipPrompts
        for (target in pushed.asReversed()) {
            if (stop) {
                stillOn += target.label
                continue
            }
            val step = withKey(old, unlocker) {
                remote.run(target, AuthorizedKeysCommands.revokeKey(newMarker), old)
            }
            when (step) {
                is KeyStep.Ok -> Unit
                is KeyStep.Cancelled -> {
                    stillOn += target.label
                    stop = true
                }
                is KeyStep.Failed -> stillOn += target.label
            }
        }
        return stillOn
    }

    private suspend fun <T> withKey(
        alias: String,
        unlocker: KeyUnlocker,
        block: suspend () -> T,
    ): KeyStep<T> {
        if (!unlocker.ensureUnlocked(alias)) return KeyStep.Cancelled
        return try {
            KeyStep.Ok(block())
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (locked: KeyLockedException) {
            // The window ran out between the check and the use: ask once more, retry once.
            if (!unlocker.ensureUnlocked(alias)) return KeyStep.Cancelled
            try {
                KeyStep.Ok(block())
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (error: Exception) {
                KeyStep.Failed(error)
            }
        } catch (error: Exception) {
            KeyStep.Failed(error)
        }
    }

    private fun abort(
        targets: List<KeyTarget>,
        progress: Map<String, TargetProgress>,
        oldMarker: String?,
        failedHosts: List<String>,
        cancelled: Boolean,
        newKeyStillOn: List<String>,
        reason: String?,
    ): RotationOutcome.Aborted {
        writeAudit(
            targets = targets,
            progress = progress,
            oldMarker = oldMarker,
            completed = false,
        )
        return RotationOutcome.Aborted(
            failedHosts = failedHosts,
            cancelled = cancelled,
            newKeyStillOn = newKeyStillOn,
            reason = reason,
        )
    }

    private fun writeAudit(
        targets: List<KeyTarget>,
        progress: Map<String, TargetProgress>,
        oldMarker: String?,
        completed: Boolean,
    ) {
        val output = buildString {
            for (target in targets) {
                val step = progress.getValue(target.label)
                append(target.label)
                append(" push=")
                append(step.push)
                append(" verify=")
                append(step.verify)
                append(" old_removed=")
                append(step.oldRemoved)
                append('\n')
            }
            append("old_marker=")
            append(oldMarker ?: "unknown")
        }
        audit(
            AuditEntry(
                timestamp = clock(),
                tier = PermissionTier.BOUNDARY_CHANGE,
                command = "rotate_ssh_key",
                approved = true,
                output = output,
                reason = if (completed) "SSH key rotation completed" else "SSH key rotation aborted",
            ),
        )
    }

    private fun markerOrNull(alias: String): String? =
        runCatching { OpenSshPublicKeyEncoder.keyMarker(keys.publicKeyLine(alias)) }.getOrNull()

    private class TargetProgress {
        var push: String = "skipped"
        var verify: String = "skipped"
        var oldRemoved: String = "skipped"
    }

    private sealed interface KeyStep<out T> {
        data class Ok<T>(val value: T) : KeyStep<T>
        data object Cancelled : KeyStep<Nothing>
        data class Failed(val error: Exception) : KeyStep<Nothing>
    }
}
