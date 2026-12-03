package dev.junseo.oneinstall.packages

import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Exercises Android APK parsing + real apksig verification on the installed test target. */
@RunWith(AndroidJUnit4::class)
class PackageImporterDeviceTest {
    private val context get() = ApplicationProvider.getApplicationContext<android.content.Context>()

    @Test fun installedApkIsImportedVerifiedAndCleaned() = runBlocking {
        val importer = PackageImporter(context)
        val ownApk = File(context.applicationInfo.sourceDir)
        val pkg = importer.prepare(Uri.fromFile(ownApk))
        try {
            assertEquals(context.packageName, pkg.packageName)
            assertTrue(pkg.signatureVerified)
            assertTrue(pkg.signerSha256.isNotEmpty())
            assertTrue(pkg.parts.all { it.file.isFile && it.size == it.file.length() })
            assertEquals(ownApk.length(), pkg.totalBytes)
            assertEquals(1, pkg.parts.size)
            assertNull(pkg.parts.single().splitName)
            assertTrue(pkg.permissions.contains("android.permission.REQUEST_INSTALL_PACKAGES"))
        } finally {
            importer.cleanup(pkg)
        }
        assertTrue(pkg.parts.none { it.file.exists() })
    }

    @Test fun apkContainerUsesActualBaseManifestAndSigner() = runBlocking {
        val outer = File(context.cacheDir, "test-oneinstall.apks")
        val ownApk = File(context.applicationInfo.sourceDir)
        ZipOutputStream(outer.outputStream()).use { zip ->
            zip.putNextEntry(ZipEntry("base.apk"))
            ownApk.inputStream().use { it.copyTo(zip) }
            zip.closeEntry()
        }
        val importer = PackageImporter(context)
        try {
            val pkg = importer.prepare(Uri.fromFile(outer))
            try {
                assertEquals(context.packageName, pkg.packageName)
                assertEquals("test-oneinstall.apks", pkg.sourceName)
                assertEquals(ownApk.length(), pkg.totalBytes)
                assertTrue(pkg.signatureVerified)
            } finally { importer.cleanup(pkg) }
        } finally { outer.delete() }
    }

    @Test fun missingDeclaredExpansionIsRejectedBeforeAnySession() = runBlocking {
        val outer = File(context.cacheDir, "test-expansion.xapk")
        ZipOutputStream(outer.outputStream()).use { zip ->
            zip.putNextEntry(ZipEntry("base.apk"))
            File(context.applicationInfo.sourceDir).inputStream().use { it.copyTo(zip) }
            zip.closeEntry()
            zip.putNextEntry(ZipEntry("manifest.json"))
            zip.write("""{"expansions":[{"file":"main.1.${context.packageName}.obb","install_path":"Android/obb/${context.packageName}/main.1.${context.packageName}.obb"}]}""".toByteArray())
            zip.closeEntry()
        }
        try {
            val before = context.packageManager.packageInstaller.mySessions.map { it.sessionId }.toSet()
            val error = runCatching { PackageImporter(context).prepare(Uri.fromFile(outer)) }.exceptionOrNull()
            assertTrue(error is PackageImportException)
            assertTrue(error?.message.orEmpty().contains("추가 데이터"))
            assertEquals(before, context.packageManager.packageInstaller.mySessions.map { it.sessionId }.toSet())
        } finally { outer.delete() }
    }

    @Test fun xapkVerifiesApkAndStreamsObbFromRetainedArchive() = runBlocking {
        val outer = File(context.cacheDir, "test-supported-expansion.xapk")
        val name = "main.1.${context.packageName}.obb"
        val data = ByteArray(4096) { (it * 17).toByte() }
        ZipOutputStream(outer.outputStream()).use { zip ->
            zip.putNextEntry(ZipEntry("base.apk"))
            File(context.applicationInfo.sourceDir).inputStream().use { it.copyTo(zip) }; zip.closeEntry()
            zip.putNextEntry(ZipEntry("Android/obb/${context.packageName}/$name"))
            zip.write(data); zip.closeEntry()
        }
        val importer = PackageImporter(context)
        try {
            val pkg = importer.prepare(Uri.fromFile(outer))
            val source = pkg.obbParts.single().archive
            try {
                assertTrue(pkg.signatureVerified)
                assertTrue(pkg.requiresAdb)
                assertEquals(data.size.toLong(), pkg.obbBytes)
                assertEquals(pkg.totalBytes + data.size, pkg.totalInstallBytes)
                assertEquals(name, pkg.obbParts.single().fileName)
                assertArrayEquals(data, pkg.obbParts.single().openInputStream().use { it.readBytes() })
                assertTrue(source.isFile)
                assertEquals(2, source.parentFile!!.listFiles()!!.count { it.isFile })
                importer.pruneOldCache(maxAgeMillis = -1, retainedIds = setOf(pkg.id))
                assertTrue(source.isFile)
            } finally { importer.cleanup(pkg) }
            assertFalse(source.exists())
        } finally { outer.delete() }
    }

    @Test fun storedBundleSelectsBeforeExtractingAndReadsSourceDirectly() = runBlocking {
        assertSelectiveExtraction(stored = true)
    }

    @Test fun deflatedBundleSelectsBeforeExtractingAndReadsSourceDirectly() = runBlocking {
        assertSelectiveExtraction(stored = false)
    }

    @Test fun nonSeekableProviderFallsBackToOwnedCopy() = runBlocking {
        val importer = PackageImporter(context)
        val pkg = importer.prepare(Uri.parse("content://dev.junseo.oneinstall.test.pipe-import/base.apk"))
        try {
            assertEquals("dev.junseo.oneinstall.fixture", pkg.packageName)
            val preparation = requireNotNull(pkg.analysis).preparation
            assertFalse(preparation.directSourceRead)
            assertEquals(pkg.totalBytes, preparation.sourceCopiedBytes)
            assertTrue(pkg.parts.single().file.isFile)
            assertTrue(pkg.signatureVerified)
        } finally { importer.cleanup(pkg) }
    }

    private suspend fun assertSelectiveExtraction(stored: Boolean) {
        val assets = InstrumentationRegistry.getInstrumentation().context.assets
        val names = listOf("base.apk", "config.arm64_v8a.apk", "config.armeabi_v7a.apk", "config.x86_64.apk", "config.x86.apk")
        val outer = File(context.cacheDir, "test-selective-${if (stored) "stored" else "deflated"}.apks")
        var originalBytes = 0L
        ZipOutputStream(outer.outputStream()).use { zip ->
            names.forEach { name ->
                val bytes = assets.open("split-fixture/$name").use { it.readBytes() }
                originalBytes += bytes.size
                zip.putNextEntry(ZipEntry(name).apply { if (stored) {
                    method = ZipEntry.STORED; size = bytes.size.toLong(); compressedSize = size
                    crc = CRC32().apply { update(bytes) }.value
                } })
                zip.write(bytes); zip.closeEntry()
            }
        }
        val importer = PackageImporter(context)
        try {
            val pkg = importer.prepare(Uri.fromFile(outer))
            try {
                val analysis = requireNotNull(pkg.analysis)
                assertEquals("dev.junseo.oneinstall.fixture", pkg.packageName)
                assertEquals(5, analysis.splits.totalCount)
                assertEquals(2, analysis.splits.selectedCount)
                assertEquals(2, pkg.parts.size)
                assertEquals(originalBytes - pkg.totalBytes, analysis.splits.savedBytes)
                assertEquals(analysis.splits.savedBytes, analysis.preparation.avoidedApkBytes)
                assertEquals(pkg.totalBytes, analysis.preparation.extractedApkBytes)
                assertEquals(0L, analysis.preparation.sourceCopiedBytes)
                assertTrue(analysis.preparation.directSourceRead)
                assertEquals(2, pkg.parts.first().file.parentFile!!.listFiles()!!.count { it.isFile })
                assertTrue(pkg.signatureVerified)
                assertTrue(analysis.splits.decisions.all { it.reason.isNotBlank() })
                assertTrue(analysis.compatibility.checks.isNotEmpty())
            } finally { importer.cleanup(pkg) }
            assertTrue(outer.exists())
        } finally { outer.delete() }
    }

    @Test fun fakeApkIsRejectedWithoutAnInstallSession() = runBlocking {
        val file = File(context.cacheDir, "test-invalid.apk").apply { writeText("not an APK") }
        try {
            val before = context.packageManager.packageInstaller.mySessions.map { it.sessionId }.toSet()
            val error = runCatching { PackageImporter(context).prepare(Uri.fromFile(file)) }.exceptionOrNull()
            assertTrue(error is PackageImportException)
            assertEquals(before, context.packageManager.packageInstaller.mySessions.map { it.sessionId }.toSet())
        } finally { file.delete() }
    }
}
