package dev.junseo.oneinstall.adb

import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

/** Executes the real bounded-write/publish scripts against a temporary host filesystem.
 * This checks transaction semantics, not Android FUSE/SELinux or a real wireless ADB transport.
 */
class AdbObbTransferScriptTest {
    private val token = "3d243c47-9bfd-41c1-bfcb-1ab2cb9da9d2"
    private val paths = AdbCommandPolicy.obbPaths(0, "com.example.game", "main.1.com.example.game.obb", token)

    private fun mapped(file: String, root: File): File = File(file.replace("/storage/emulated/0", root.absolutePath))
    private fun process(script: String, root: File): Process {
        assumeTrue("Host script test needs Linux utilities", System.getProperty("os.name").orEmpty().lowercase().contains("linux"))
        val mappedScript = script.replace("/storage/emulated/0", root.absolutePath)
        // GNU utilities implement the toybox flags used here; production still checks real toybox availability.
        return ProcessBuilder("sh", "-c", "toybox() { \"\$@\"; }\n$mappedScript").redirectErrorStream(true).start()
    }

    @Test(timeout = 10_000) fun exactLengthTransferFinishesWithoutClosingInputStream() {
        val root = Files.createTempDirectory("oneinstall-obb-stream-").toFile()
        try {
            mapped(paths.directory, root).mkdirs()
            val payload = ByteArray(65_553) { ((it * 17) % 251).toByte() }
            val child = process(AdbCommandPolicy.receiveScript(paths, payload.size.toLong()), root)
            try {
                child.outputStream.write(payload); child.outputStream.flush()
                // Deliberately retain stdin: wireless ADB uses the same stream for write and response.
                assertTrue("Receiver should consume exact length without waiting for EOF", child.waitFor(4, TimeUnit.SECONDS))
                assertEquals(0, child.exitValue())
                assertEquals(payload.size.toLong(), AdbCommandPolicy.receivedBytes(child.inputStream.bufferedReader().readText()))
                assertArrayEquals(payload, mapped(paths.temporary, root).readBytes())
            } finally { child.destroyForcibly(); child.outputStream.close() }
        } finally { root.deleteRecursively() }
    }

    @Test(timeout = 10_000) fun incorrectHashPreservesExistingTargetAndOtherFiles() {
        val root = Files.createTempDirectory("oneinstall-obb-failure-").toFile()
        try {
            mapped(paths.directory, root).mkdirs()
            val target = mapped(paths.target, root).apply { writeText("original") }
            val stage = mapped(paths.temporary, root).apply { writeText("replacement") }
            val unrelated = File(target.parentFile, "unrelated.obb").apply { writeText("keep") }
            val child = process(AdbCommandPolicy.publishScript(paths, stage.length(), "0".repeat(64)), root)
            assertTrue(child.waitFor(4, TimeUnit.SECONDS))
            assertNotEquals(0, child.exitValue())
            assertEquals("original", target.readText())
            assertEquals("replacement", stage.readText())
            assertEquals("keep", unrelated.readText())
        } finally { root.deleteRecursively() }
    }

    @Test(timeout = 10_000) fun verifiedPublishReplacesOnlyOneTargetAndRemovesOnlyItsStage() {
        val root = Files.createTempDirectory("oneinstall-obb-success-").toFile()
        try {
            mapped(paths.directory, root).mkdirs()
            val target = mapped(paths.target, root).apply { writeText("original") }
            val payload = "replacement".toByteArray()
            val stage = mapped(paths.temporary, root).apply { writeBytes(payload) }
            val unrelated = File(target.parentFile, "unrelated.obb").apply { writeText("keep") }
            val hash = MessageDigest.getInstance("SHA-256").digest(payload).joinToString("") { "%02x".format(it.toInt() and 0xff) }
            val child = process(AdbCommandPolicy.publishScript(paths, payload.size.toLong(), hash), root)
            assertTrue(child.waitFor(4, TimeUnit.SECONDS))
            assertEquals(0, child.exitValue())
            assertEquals("ONEINSTALL_OBB_READY", child.inputStream.bufferedReader().readText().trim())
            assertArrayEquals(payload, target.readBytes())
            assertFalse(stage.exists())
            assertEquals("keep", unrelated.readText())
        } finally { root.deleteRecursively() }
    }

    @Test(timeout = 10_000) fun checkpointOnlyMatchesAnUnchangedRegularFile() {
        val root = Files.createTempDirectory("oneinstall-obb-checkpoint-").toFile()
        try {
            mapped(paths.directory, root).mkdirs()
            val target = mapped(paths.target, root).apply { writeText("verified") }
            val expected = MessageDigest.getInstance("SHA-256").digest(target.readBytes())
                .joinToString("") { "%02x".format(it.toInt() and 0xff) }
            fun checkTarget(): String {
                val child = process(AdbCommandPolicy.verifiedTargetScript(paths, 8, expected), root)
                assertTrue(child.waitFor(4, TimeUnit.SECONDS))
                assertEquals(0, child.exitValue())
                return child.inputStream.bufferedReader().readText().trim()
            }
            assertEquals("ONEINSTALL_OBB_MATCH", checkTarget())
            target.writeText("tampered") // Same length, so the hash check must catch the change.
            assertEquals("ONEINSTALL_OBB_MISSING", checkTarget())
            target.delete()
            assertEquals("ONEINSTALL_OBB_MISSING", checkTarget())
            val other = File(target.parentFile, "other.obb").apply { writeText("verified") }
            Files.createSymbolicLink(target.toPath(), other.toPath())
            assertEquals("ONEINSTALL_OBB_MISSING", checkTarget())
            assertEquals("verified", other.readText())
        } finally { root.deleteRecursively() }
    }
}
