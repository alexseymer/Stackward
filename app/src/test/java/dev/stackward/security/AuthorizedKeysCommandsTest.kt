package dev.stackward.security

import java.io.File
import java.nio.file.Files
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test

/** Runs the real commands under `sh` with a throwaway HOME, so quoting and file handling are exercised. */
class AuthorizedKeysCommandsTest {

    private lateinit var home: File
    private val keyA = "ssh-ed25519 AAAAC3NzaC1lZDI1NTE5AAAAIAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA a@phone-one"
    private val keyB = "ssh-ed25519 AAAAC3NzaC1lZDI1NTE5AAAAIBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBB b@phone-two"
    private val markerA = "AAAAC3NzaC1lZDI1NTE5AAAAIAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA"
    private val markerB = "AAAAC3NzaC1lZDI1NTE5AAAAIBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBB"

    @Before
    fun setUp() {
        assumeTrue(File("/bin/sh").exists())
        home = Files.createTempDirectory("stackward-home").toFile()
    }

    private fun sh(command: String): String {
        val process = ProcessBuilder("sh", "-c", command)
            .redirectErrorStream(true)
            .apply { environment()["HOME"] = home.absolutePath }
            .start()
        val out = process.inputStream.bufferedReader().readText()
        assertTrue(process.waitFor(10, TimeUnit.SECONDS))
        assertEquals(out, 0, process.exitValue())
        return out.trim()
    }

    private fun authorizedKeys() = File(home, ".ssh/authorized_keys").readLines()

    @Test
    fun commandsNeverUseSudo() {
        listOf(
            AuthorizedKeysCommands.pushKey(keyA),
            AuthorizedKeysCommands.revokeKey("AAAA"),
            AuthorizedKeysCommands.revokeKeys(listOf("AAAA", "BBBB")),
        ).forEach { assertFalse(it, it.contains("sudo")) }
    }

    @Test
    fun pushKey_createsFileWithOwnerOnlyModeAndIsIdempotent() {
        assertEquals("key pushed", sh(AuthorizedKeysCommands.pushKey(keyA)))
        assertEquals("key already present", sh(AuthorizedKeysCommands.pushKey(keyA)))

        assertEquals(listOf(keyA), authorizedKeys())
        assertEquals("rw-------", java.nio.file.Files.getPosixFilePermissions(File(home, ".ssh/authorized_keys").toPath())
            .let { perms -> java.nio.file.attribute.PosixFilePermissions.toString(perms) })
    }

    @Test
    fun revokeKey_removesOnlyTheMatchingLine() {
        sh(AuthorizedKeysCommands.pushKey(keyA))
        sh(AuthorizedKeysCommands.pushKey(keyB))

        assertEquals("key revoked", sh(AuthorizedKeysCommands.revokeKey("a@phone-one")))

        assertEquals(listOf(keyB), authorizedKeys())
    }

    @Test
    fun revokeKey_canRemoveTheLastKeyAndToleratesMissingFile() {
        assertEquals("key revoked", sh(AuthorizedKeysCommands.revokeKey("whatever")))
        sh(AuthorizedKeysCommands.pushKey(keyA))
        sh(AuthorizedKeysCommands.revokeKey("a@phone-one"))
        assertEquals(emptyList<String>(), authorizedKeys())
    }

    @Test
    fun revokeKeys_removesOnlyOwnLines_keepsForeignLines() {
        val foreign = "ssh-ed25519 AAAAC3NzaC1lZDI1NTE5AAAAIFOREIGNFOREIGNforeignFOREIGN admin@laptop"
        val comment = "# keep this comment"
        File(home, ".ssh").mkdirs()
        File(home, ".ssh/authorized_keys").writeText(
            listOf(keyA, foreign, keyB, comment).joinToString("\n", postfix = "\n"),
        )

        assertEquals("key revoked", sh(AuthorizedKeysCommands.revokeKeys(listOf(markerA, markerB))))

        assertEquals(listOf(foreign, comment), authorizedKeys())
    }

    @Test
    fun revokeKeys_hostileMarkerIsQuoted() {
        val marker = "x'; touch \"${'$'}HOME/pwned\"; echo '"
        sh(AuthorizedKeysCommands.revokeKeys(listOf(marker)))
        assertFalse(File(home, "pwned").exists())
    }

    @Test
    fun revokeKeys_toleratesMissingFile() {
        assertEquals("key revoked", sh(AuthorizedKeysCommands.revokeKeys(listOf("whatever"))))
        assertFalse(File(home, ".ssh/authorized_keys").exists())
    }

    @Test
    fun hostileValuesStayInsideTheirArgument() {
        val marker = "x'; touch \"${'$'}HOME/pwned\"; echo '"
        sh(AuthorizedKeysCommands.revokeKey(marker))
        sh(AuthorizedKeysCommands.pushKey("ssh-ed25519 A'; touch \"${'$'}HOME/pwned2\"; echo '"))

        assertFalse(File(home, "pwned").exists())
        assertFalse(File(home, "pwned2").exists())
    }

    @Test
    fun revokeKeys_grepErrorLeavesFileUntouchedAndFails() {
        assumeTrue(System.getProperty("user.name") != "root") // root reads a mode-000 file anyway
        sh(AuthorizedKeysCommands.pushKey(keyA))
        sh(AuthorizedKeysCommands.pushKey(keyB))
        val file = File(home, ".ssh/authorized_keys")
        assertTrue(file.setReadable(false, false))

        val process = ProcessBuilder("sh", "-c", AuthorizedKeysCommands.revokeKeys(listOf("a@phone-one")))
            .redirectErrorStream(true)
            .apply { environment()["HOME"] = home.absolutePath }
            .start()
        val out = process.inputStream.bufferedReader().readText()
        assertTrue(process.waitFor(10, TimeUnit.SECONDS))

        assertTrue(file.setReadable(true, true))
        assertTrue(out, process.exitValue() != 0)
        assertFalse(out, out.contains("key revoked\n") || out.trim().endsWith("key revoked"))
        assertEquals(listOf(keyA, keyB), authorizedKeys())
        assertFalse(File(home, ".ssh/authorized_keys.tmp").exists())
    }

    @Test
    fun revokeKeys_rejectsMarkersThatWouldMatchEveryLine() {
        for (bad in listOf("", " ", "AAAA\nBBBB", "AAAA\r")) {
            val error = runCatching { AuthorizedKeysCommands.revokeKeys(listOf("AAAA", bad)) }.exceptionOrNull()
            assertTrue("accepted ${bad.length}-char marker", error is IllegalArgumentException)
        }
        assertTrue(runCatching { AuthorizedKeysCommands.pushKey("ssh-ed25519 AAAA\nssh-ed25519 BBBB") }.exceptionOrNull() is IllegalArgumentException)
    }
}
