package dev.junseo.oneinstall

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.junseo.oneinstall.packages.ApkPart
import dev.junseo.oneinstall.packages.ObbPart
import dev.junseo.oneinstall.packages.PreparedPackage
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class PendingDataStoreDeviceTest {
    @Test fun verifiedFileCheckpointSurvivesStoreRecreationAndRejectsAnotherVersion() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val id = UUID.randomUUID().toString()
        val work = File(context.cacheDir, "install-imports/$id").apply { mkdirs() }
        val apk = File(work, "base.apk").apply { writeText("fixture") }
        val archive = File(work, "source.apk").apply { writeText("retained source") }
        val name = "main.1.dev.junseo.fixture.obb"
        val pkg = PreparedPackage(id, "fixture.xapk", "Fixture", "dev.junseo.fixture", "1", 1, 30, 36,
            apk.length(), listOf(ApkPart(apk)), emptyList(), listOf("fixture-signer"), emptyList(),
            obbParts = listOf(ObbPart(archive, name, name, 12, 42)))
        val first = PendingDataStore(context)
        try {
            first.save(pkg)
            first.markObbComplete(pkg, name, "a".repeat(64))
            val recreated = PendingDataStore(context)
            val restored = recreated.read().single { it.id == id }
            assertEquals(mapOf(name to "a".repeat(64)), recreated.completedObbs(restored))
            assertTrue(recreated.completedObbs(restored.copy(versionCode = 2)).isEmpty())
            assertTrue(runCatching { recreated.markObbComplete(restored.copy(versionCode = 2), name, "b".repeat(64)) }.isFailure)
            assertTrue(runCatching { recreated.markObbComplete(restored, "foreign.obb", "b".repeat(64)) }.isFailure)
            assertEquals(mapOf(name to "a".repeat(64)), recreated.completedObbs(restored))
            recreated.remove(id)
            assertTrue(PendingDataStore(context).completedObbs(pkg).isEmpty())
        } finally { first.remove(id); work.deleteRecursively() }
    }
}
