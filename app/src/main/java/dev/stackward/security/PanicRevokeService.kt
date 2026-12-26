package dev.stackward.security

import dev.stackward.check.CheckResultStore
import dev.stackward.connection.ConnectionHealthRepository
import dev.stackward.connection.HostKeyPinStore
import dev.stackward.crypto.AgentKeyManager
import dev.stackward.crypto.OpenSshPublicKeyEncoder
import dev.stackward.onboarding.ServerProfileRepository
import dev.stackward.permissions.AuditEntry
import dev.stackward.permissions.AuditLogRepository
import dev.stackward.permissions.PermissionTier
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

data class PanicHostResult(val label: String, val removed: Boolean, val detail: String)

data class PanicRevokeResult(val hosts: List<PanicHostResult>, val auditExport: String) {
    val keyMayRemainOn: List<String> get() = hosts.filterNot { it.removed }.map { it.label }
}

/**
 * Removes this phone's keys on every target. Hosts first (in parallel), then jump hosts
 * (in parallel), so a jump host still accepts the key while the hosts behind it are handled.
 * The [timeoutMs] bound does not depend on a remote call cooperating with cancellation:
 * blocking SSH is left running on a detached scope after the wait ends.
 */
class PanicRevoker(
    private val remote: KeyRemote,
    private val timeoutMs: Long = PANIC_TIMEOUT_MS,
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
    /** Never throws (except CancellationException of the caller). Returns one result per target in target order. */
    suspend fun revoke(targets: List<KeyTarget>, markers: List<String>, alias: String): List<PanicHostResult> {
        if (targets.isEmpty()) return emptyList()
        val command = AuthorizedKeysCommands.revokeKeys(markers)
        val deadline = System.nanoTime() + timeoutMs * 1_000_000L
        val finished = ConcurrentHashMap<String, PanicHostResult>()
        val frozen = ConcurrentHashMap<String, PanicHostResult>()

        val hosts = targets.filterNot { it.isJumpHost }
        val jumps = targets.filter { it.isJumpHost }
        // One hanging host must not use up the jump hosts' turn: with jump hosts, the hosts get two thirds.
        val hostsDeadline = if (jumps.isEmpty()) deadline else System.nanoTime() + timeoutMs * 2 / 3 * 1_000_000L
        runPhase(hosts, command, alias, hostsDeadline, finished, frozen)
        if (remainingMs(deadline) > 0L) {
            runPhase(jumps, command, alias, deadline, finished, frozen)
        }

        return targets.map { target ->
            frozen[target.label] ?: PanicHostResult(target.label, removed = false, detail = "timeout")
        }
    }

    private suspend fun runPhase(
        targets: List<KeyTarget>,
        command: String,
        alias: String,
        deadline: Long,
        finished: ConcurrentHashMap<String, PanicHostResult>,
        frozen: ConcurrentHashMap<String, PanicHostResult>,
    ) {
        if (targets.isEmpty()) return
        val remaining = remainingMs(deadline)
        if (remaining <= 0L) return

        val scope = CoroutineScope(SupervisorJob() + dispatcher)
        try {
            val jobs = targets.map { target ->
                scope.launch {
                    val outcome = try {
                        remote.run(target, command, alias)
                        PanicHostResult(target.label, removed = true, detail = "removed")
                    } catch (cancel: CancellationException) {
                        throw cancel
                    } catch (error: Exception) {
                        PanicHostResult(
                            target.label,
                            removed = false,
                            detail = "failed: ${shortMessage(error)}",
                        )
                    }
                    finished[target.label] = outcome
                }
            }
            withTimeoutOrNull(remaining) { jobs.joinAll() }
            // Snapshot this phase only: a late write from a blocking call must not flip a timeout into success.
            for (target in targets) {
                finished[target.label]?.let { frozen[target.label] = it }
            }
        } catch (cancel: CancellationException) {
            throw cancel
        } finally {
            scope.cancel()
        }
    }

    private fun remainingMs(deadline: Long): Long {
        val leftNs = deadline - System.nanoTime()
        return if (leftNs <= 0L) 0L else leftNs / 1_000_000L
    }

    companion object {
        const val PANIC_TIMEOUT_MS = 30_000L
    }
}

internal fun shortMessage(error: Throwable): String {
    val raw = error.message?.lineSequence()?.firstOrNull()?.trim().orEmpty()
    val text = raw.ifBlank { error.javaClass.simpleName }
    return if (text.length <= 120) text else text.take(120)
}

internal fun panicAuditOutput(hosts: List<PanicHostResult>): String =
    hosts.joinToString("\n") { result -> "${result.label} ${result.detail}" }

/**
 * Runs remote revoke, then audit, then export, and always wipes afterwards.
 * Wipe also runs when [revoke] throws.
 */
suspend fun runPanic(
    revoke: suspend () -> List<PanicHostResult>,
    audit: (List<PanicHostResult>) -> Unit,
    export: () -> String,
    wipe: () -> Unit,
): PanicRevokeResult {
    try {
        val hosts = revoke()
        audit(hosts)
        return PanicRevokeResult(hosts = hosts, auditExport = export())
    } finally {
        wipe()
    }
}

/**
 * Emergency revoke: remove this phone's Stackward keys on every host and jump host,
 * then wipe local credentials. The phone is wiped even when a host fails or a remote
 * call throws.
 */
class PanicRevokeService(
    private val remote: KeyRemote,
    private val keyManager: AgentKeyManager,
    private val securitySettings: SecuritySettingsRepository,
    private val profileRepository: ServerProfileRepository,
    private val pinStore: HostKeyPinStore,
    private val auditLog: AuditLogRepository,
    private val connectionHealth: ConnectionHealthRepository,
    private val checkResultStore: CheckResultStore,
    private val revoker: PanicRevoker = PanicRevoker(remote),
) {

    suspend fun revoke(): PanicRevokeResult {
        return runPanic(
            revoke = { revokeOnHosts() },
            audit = { hosts ->
                auditLog.append(
                    AuditEntry(
                        timestamp = System.currentTimeMillis(),
                        tier = PermissionTier.BOUNDARY_CHANGE,
                        command = "panic_revoke",
                        approved = true,
                        output = panicAuditOutput(hosts),
                        reason = "Emergency revoke",
                    ),
                )
            },
            export = { auditLog.exportJson() },
            wipe = { wipeLocalState() },
        )
    }

    private suspend fun revokeOnHosts(): List<PanicHostResult> {
        val targets = KeyTargets.from(profileRepository.loadAll())
        val markers = phoneKeyMarkers()
        if (markers.isEmpty()) {
            return targets.map { target ->
                PanicHostResult(target.label, removed = false, detail = "failed: no key on phone")
            }
        }
        return revoker.revoke(targets, markers, securitySettings.getActiveKeyAlias())
    }

    private fun phoneKeyMarkers(): List<String> {
        val markers = mutableListOf<String>()
        for (alias in listOf(AgentKeyManager.KEY_ALIAS, AgentKeyManager.KEY_ALIAS_ALT)) {
            val marker = runCatching {
                OpenSshPublicKeyEncoder.keyMarker(keyManager.getPublicKeyOpenSSH(alias))
            }.getOrNull()
            if (!marker.isNullOrBlank()) markers += marker
        }
        return markers.distinct()
    }

    fun wipeLocalState() {
        // Read profiles before clearAll() wipes them — per-host check.sh state is keyed by profile id and have no other way to enumerate.
        val profiles = profileRepository.loadAll()
        profiles.forEach { profile ->
            checkResultStore.clear(profile.id)
        }

        keyManager.lock()
        keyManager.deleteKeypair(AgentKeyManager.KEY_ALIAS)
        keyManager.deleteKeypair(AgentKeyManager.KEY_ALIAS_ALT)
        profileRepository.clearAll()
        pinStore.clearAll()
        connectionHealth.clearAll()
        securitySettings.clear()
        auditLog.clear()
    }
}
