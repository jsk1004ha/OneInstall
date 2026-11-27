package dev.junseo.oneinstall.adb

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * Optional real-adbd test. The host must open Android's pairing dialog and supply its current code/port.
 * No device-debugging switches, trust databases, policy flags or verifier settings are edited by this test.
 *
 * Runner args: pairingPort, pairingCode, connectPort (optional), fixturePath (optional).
 * Without fixturePath, an instrumentation asset named qa-target.apk is used when present.
 * The fixture must be a disposable test app; installation is a real package-manager transaction.
 */
@RunWith(AndroidJUnit4::class)
class AdbIntegrationDeviceTest {
    @Test(timeout = 240_000L)
    fun realWirelessPairingStreamingInstallAndCachedReconnect() = runBlocking {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val args = InstrumentationRegistry.getArguments()
        val pairingPort = args.getString("pairingPort")?.toIntOrNull()
        val pairingCode = args.getString("pairingCode")
        assumeTrue("Supply the currently displayed pairing code and port to run real-adbd integration",
            pairingPort != null && pairingPort in 1..65535 && pairingCode?.matches(Regex("[0-9]{6}")) == true)
        val target = instrumentation.targetContext
        val explicitPath = args.getString("fixturePath")
        val fixture = if (explicitPath != null) File(explicitPath) else File(target.cacheDir, "qa-adb-fixture.apk").also { out ->
            runCatching { instrumentation.context.assets.open("qa-target.apk").use { input ->
                out.outputStream().use { input.copyTo(it) }
            } }
        }
        assumeTrue("Provide an app-readable fixturePath or qa-target.apk instrumentation asset", fixture.isFile && fixture.canRead())
        val engine = LocalAdbEngine(target)
        try {
            withTimeout(220_000L) {
                engine.pair(pairingPort!!, pairingCode!!).getOrThrow()
                assertTrue(engine.state.value.paired)
                engine.connect(args.getString("connectPort")?.toIntOrNull()).getOrThrow()
                assertEquals(AdbPhase.READY, engine.state.value.phase)
                var lastBytes = -1L
                var progressCalls = 0
                engine.install(listOf(AdbApk(fixture, "fixture.apk"))) { sent, total ->
                    assertTrue("Progress must be monotonic", sent >= lastBytes)
                    assertTrue(sent in 0..total)
                    lastBytes = sent
                    progressCalls++
                }.getOrThrow()
                assertTrue(progressCalls >= 2)
                assertEquals(fixture.length(), lastBytes)
                assertEquals(AdbPhase.READY, engine.state.value.phase)
                engine.disconnect()
                assertEquals(AdbPhase.OFFLINE, engine.state.value.phase)
                engine.connect().getOrThrow()
                assertEquals(AdbPhase.READY, engine.state.value.phase)
            }
        } finally {
            engine.close()
            if (explicitPath == null) fixture.delete()
        }
    }
}
