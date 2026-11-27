package dev.junseo.oneinstall.adb

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class AdbKeyVaultDeviceTest {
    @Test fun encryptedIdentitySurvivesRecreationAndDetectsTampering() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val suffix = "-test-${UUID.randomUUID()}"
        val vault = AdbKeyVault(context, suffix)
        try {
            val first = vault.identity()
            val restored = AdbKeyVault(context, suffix).identity()
            assertArrayEquals(first.privateKey.encoded, restored.privateKey.encoded)
            assertArrayEquals(first.certificate.encoded, restored.certificate.encoded)
            val file = java.io.File(context.noBackupFilesDir, "adb-identity$suffix.enc")
            val ciphertext = file.readBytes()
            assertFalse("Private key must not be stored as plaintext", ciphertext.asList()
                .windowed(first.privateKey.encoded.size).any { it == first.privateKey.encoded.asList() })
            ciphertext[ciphertext.lastIndex] = (ciphertext.last().toInt() xor 1).toByte()
            file.writeBytes(ciphertext)
            var failed = false
            try { AdbKeyVault(context, suffix).identity() } catch (_: Exception) { failed = true }
            assertTrue("Tampered keys must not be silently replaced", failed)
        } finally { vault.clear() }
    }
}
