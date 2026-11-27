package dev.junseo.oneinstall.packages

import android.graphics.drawable.Drawable
import java.io.File

data class ApkPart(
    val file: File,
    val splitName: String? = null,
    val size: Long = file.length(),
)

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
)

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
)
