package dev.stackward.vuln.inventory

import dev.stackward.check.RemoteCommandExecutor
import dev.stackward.onboarding.ServerProfile

/** Outcome of one inventory.sh run against a host. */
sealed class InventoryRunResult {
    data class Success(val inventory: Inventory) : InventoryRunResult()
    data class Failure(val message: String) : InventoryRunResult()

    /** The key needs a fresh fingerprint/password; the host itself was not reached, so this is not a host failure. */
    data object Locked : InventoryRunResult()
}

/** Runs inventory.sh; an interface so [dev.stackward.vuln.VulnService] is unit-testable. */
interface InventoryRunning {
    suspend fun run(profile: ServerProfile): InventoryRunResult
    suspend fun install(profile: ServerProfile): String?
}

/**
 * Runs `~/.stackward/inventory.sh` on a profile's host over the existing SSH layer, and keeps the
 * host copy current: when the script is missing, or reports an older `version` than the one
 * bundled in the app, the bundled copy is installed (home directory only) and the inventory re-run.
 */
class InventoryRunner(
    private val executor: RemoteCommandExecutor,
    private val bundle: InventoryScriptSource,
) : InventoryRunning {

    override suspend fun run(profile: ServerProfile): InventoryRunResult {
        val first = runOnce(profile)
        if (first is InventoryRunResult.Locked) return first
        val needsInstall = when (first) {
            is InventoryRunResult.Success -> first.inventory.version < bundle.version
            is InventoryRunResult.Failure -> first.message.contains("No such file", ignoreCase = true)
            is InventoryRunResult.Locked -> false
        }
        if (!needsInstall) return first

        val installError = install(profile)
        if (installError != null) {
            // An older script that still works beats failing outright; a missing one cannot.
            return if (first is InventoryRunResult.Success) first else InventoryRunResult.Failure(installError)
        }
        return runOnce(profile)
    }

    /** Installs the bundled script; returns null on success, else a human-readable reason. */
    override suspend fun install(profile: ServerProfile): String? = try {
        val output = executor.execute(profile, bundle.installCommand())
        if (output.contains("STACKWARD_INVENTORY_INSTALLED=")) null
        else "inventory.sh install gave unexpected output: ${output.take(200)}"
    } catch (error: Exception) {
        "Could not install inventory.sh into ~/.stackward (${error.message ?: "SSH failed"})."
    }

    private suspend fun runOnce(profile: ServerProfile): InventoryRunResult {
        return try {
            val output = executor.execute(profile, COMMAND)
            InventoryRunResult.Success(InventoryParser.parse(output))
        } catch (_: dev.stackward.crypto.KeyLockedException) {
            InventoryRunResult.Locked
        } catch (error: InventoryParseException) {
            InventoryRunResult.Failure(error.message ?: "inventory.sh returned malformed JSON")
        } catch (error: Exception) {
            InventoryRunResult.Failure(error.message ?: "SSH command failed")
        }
    }

    companion object {
        private const val COMMAND = "bash ~/.stackward/inventory.sh"
    }
}
