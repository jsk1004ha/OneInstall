import java.io.File
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest

pluginManagement { repositories { google(); mavenCentral(); gradlePluginPortal() } }
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories { google(); mavenCentral() }
}
rootProject.name = "OneInstall"
include(":app")
include(":qa-target")

// Reassemble the original pinned libraries from Git-tracked binary parts.
fun fileSha256(file: File): String {
    val digest = MessageDigest.getInstance("SHA-256")
    file.inputStream().buffered().use { input ->
        val buffer = ByteArray(64 * 1024)
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            digest.update(buffer, 0, count)
        }
    }
    return digest.digest().joinToString("") { "%02x".format(it.toInt() and 0xff) }
}

fun restoreVendorLibrary(name: String, partCount: Int, expectedSha256: String) {
    val target = File(settingsDir, "app/libs/" + name)
    if (target.isFile && fileSha256(target) == expectedSha256) return
    target.parentFile.mkdirs()
    val temp = Files.createTempFile(target.parentFile.toPath(), name + ".", ".tmp")
    try {
        Files.newOutputStream(temp).buffered().use { output ->
            for (index in 0 until partCount) {
                val part = File(settingsDir, "tools/vendor-parts/" + name + "." + index.toString().padStart(3, '0') + ".part")
                require(part.isFile) { "Missing vendor library part: " + part.path }
                part.inputStream().buffered().use { it.copyTo(output) }
            }
        }
        require(fileSha256(temp.toFile()) == expectedSha256) { "Vendor library checksum mismatch: " + name }
        try {
            Files.move(temp, target.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
        } catch (_: AtomicMoveNotSupportedException) {
            Files.move(temp, target.toPath(), StandardCopyOption.REPLACE_EXISTING)
        }
    } finally {
        Files.deleteIfExists(temp)
    }
}

restoreVendorLibrary("conscrypt-android-2.5.3.aar", 5, "551ae4e301c571760d1791e647db6ed1dcb10d34dcae7aa12b67f220f2ce98d1")
restoreVendorLibrary("bcprov-jdk15to18-1.81.jar", 8, "0ef9c4d9536719aaa1c92a7c694d87981fa9d4d64dd9479cc322a08aebbc651e")
