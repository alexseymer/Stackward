package dev.stackward.vuln.inventory

import android.content.Context
import java.util.Base64

/**
 * The `inventory.sh` that ships inside the APK (`assets/inventory.sh`) and the
 * command that installs it into the agent user's home. Installing touches only
 * `~/.stackward/` — no root, no sudo.
 */
/** What the runner needs from the bundled script (an interface so the runner is unit-testable). */
interface InventoryScriptSource {
    val version: Int
    fun installCommand(): String
}

class InventoryScriptBundle(context: Context) : InventoryScriptSource {

    private val appContext = context.applicationContext

    val text: String by lazy {
        appContext.assets.open(ASSET_NAME).bufferedReader().use { it.readText() }
    }

    override val version: Int get() = versionOf(text)

    override fun installCommand(): String = installCommand(text)

    companion object {
        const val ASSET_NAME = "inventory.sh"
        private val VERSION_LINE =
            Regex("^# stackward-inventory-version:\\s*(\\d+)\\s*$", RegexOption.MULTILINE)

        /** The `# stackward-inventory-version: N` header, or 0 when absent. */
        fun versionOf(scriptText: String): Int =
            VERSION_LINE.find(scriptText)?.groupValues?.get(1)?.toIntOrNull() ?: 0

        /**
         * Writes the script atomically (temp file + mv) with owner-only permissions. The content
         * travels base64-encoded inside single quotes, so it is never interpreted by the shell.
         * Output ends with `STACKWARD_INVENTORY_INSTALLED=<version>` on success.
         */
        fun installCommand(scriptText: String): String {
            val encoded = Base64.getEncoder().encodeToString(scriptText.toByteArray(Charsets.UTF_8))
            return "umask 077 && mkdir -p ~/.stackward && chmod 700 ~/.stackward && " +
                "printf '%s' '$encoded' | base64 -d > ~/.stackward/inventory.sh.tmp && " +
                "chmod 700 ~/.stackward/inventory.sh.tmp && mv ~/.stackward/inventory.sh.tmp ~/.stackward/inventory.sh && " +
                "echo STACKWARD_INVENTORY_INSTALLED=${versionOf(scriptText)}"
        }
    }
}
