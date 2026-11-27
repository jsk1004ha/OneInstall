package dev.junseo.oneinstall.packages

import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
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

    @Test fun expansionDataIsRejectedBeforePartialInstall() = runBlocking {
        val outer = File(context.cacheDir, "test-expansion.xapk")
        ZipOutputStream(outer.outputStream()).use { zip ->
            zip.putNextEntry(ZipEntry("manifest.json"))
            zip.write("""{"expansions":[{"file":"main.1.example.obb"}]}""".toByteArray())
            zip.closeEntry()
        }
        try {
            val error = runCatching { PackageImporter(context).prepare(Uri.fromFile(outer)) }.exceptionOrNull()
            assertTrue(error is PackageImportException)
            assertTrue(error?.message.orEmpty().contains("OBB"))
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
