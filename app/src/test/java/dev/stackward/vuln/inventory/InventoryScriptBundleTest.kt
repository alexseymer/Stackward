package dev.stackward.vuln.inventory

import java.util.Base64
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class InventoryScriptBundleTest {

    @Test
    fun versionOf_readsHeader() {
        assertEquals(7, InventoryScriptBundle.versionOf("#!/usr/bin/env bash\n# stackward-inventory-version: 7\necho hi\n"))
    }

    @Test
    fun versionOf_missingHeaderIsZero() {
        assertEquals(0, InventoryScriptBundle.versionOf("#!/usr/bin/env bash\necho hi\n"))
    }

    @Test
    fun installCommand_carriesScriptAsBase64AndDoesNotNeedRoot() {
        val script = "#!/bin/bash\n# stackward-inventory-version: 3\necho \"it's \$HOME\"\n"
        val command = InventoryScriptBundle.installCommand(script)

        val encoded = Regex("printf '%s' '([A-Za-z0-9+/=]+)'").find(command)!!.groupValues[1]
        assertEquals(script, String(Base64.getDecoder().decode(encoded), Charsets.UTF_8))
        assertTrue(command.endsWith("echo STACKWARD_INVENTORY_INSTALLED=3"))
        assertFalse(command.contains("sudo"))
        assertTrue(command.contains("chmod 700"))
        assertTrue(command.contains("umask 077"))
        assertTrue(command.contains("~/.stackward/inventory.sh"))
    }

    @Test
    fun installCommand_scriptTextNeverAppearsUnencodedInTheCommand() {
        val command = InventoryScriptBundle.installCommand("echo \"; rm -rf / #\"")
        assertFalse(command.contains("rm -rf"))
    }
}
