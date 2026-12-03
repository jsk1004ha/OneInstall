package dev.junseo.oneinstall.packages

import android.graphics.drawable.Drawable
import java.io.File
import java.io.InputStream

data class ApkPart(
    val file: File,
    val splitName: String? = null,
    val size: Long = file.length(),
)

/** OBB stays compressed in the private source archive until it is streamed to the device. */
data class ObbPart(
    val archive: File,
    val entryName: String,
    val fileName: String,
    val size: Long,
    val crc: Long = -1,
) {
    fun openInputStream(): InputStream = ObbArchiveStream.open(this)
}

/** Files are private, temporary copies owned by [PackageImporter]. */
data class PreparedPackage(
    val id: String,
    val sourceName: String,
    val label: String,
    val packageName: String,
    val versionName: String,
    val versionCode: Long,
    val minSdk: Int,
    val targetSdk: Int,
    val totalBytes: Long,
    val parts: List<ApkPart>,
    val permissions: List<String>,
    val signerSha256: List<String>,
    val warnings: List<String>,
    val icon: Drawable? = null,
    val installedVersion: String? = null,
    val signatureVerified: Boolean = true,
    val obbParts: List<ObbPart> = emptyList(),
    val analysis: PackageAnalysis? = null,
) {
    val obbBytes: Long get() = obbParts.sumOf { it.size }
    val totalInstallBytes: Long get() = totalBytes + obbBytes
    val requiresAdb: Boolean get() = obbParts.isNotEmpty()
}

class PackageImportException(message: String, cause: Throwable? = null) : Exception(message, cause)

/** Parsed identity; never used as a substitute for Android's install-time checks. */
internal data class ManifestIdentity(
    val packageName: String,
    val splitName: String?,
    val versionCode: Long,
    val versionName: String?,
    val minSdk: Int,
    val targetSdk: Int,
    val configForSplit: String?,
    val isFeatureSplit: Boolean,
    val requiredSplits: List<String>,
    val permissions: List<String>,
    val servicePermissions: List<String>,
    val requiredSplitTypes: Set<String> = emptySet(),
    val splitTypes: Set<String> = emptySet(),
    val requiredFeatures: List<ManifestFeature> = emptyList(),
    val minSdkCodename: String? = null,
    val targetSdkCodename: String? = null,
)

/** Manifest-declared features, including optional declarations and unnamed GLES requirements. */
internal data class ManifestFeature(
    val name: String?,
    val version: Int = 0,
    val required: Boolean = true,
    val glEsVersion: Int = 0,
)
