package dev.junseo.oneinstall.packages

import android.app.ActivityManager
import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import android.os.StatFs
import kotlinx.coroutines.CancellationException
import java.security.MessageDigest
import java.util.zip.ZipFile

/** Invoke on an IO worker only, after SplitSelector and ApkVerifier have validated selected APKs. */
internal object CompatibilityAnalyzer {
    fun analyze(
        context: Context,
        selected: List<InspectedApk>,
        installed: PackageInfo?,
        apkBytes: Long,
        obbBytes: Long,
        availableBytes: Long = storageAvailableBytes(context),
        checkActive: () -> Unit = {},
    ): CompatibilityReport {
        require(selected.isNotEmpty()) { "분석할 APK가 없어요." }
        val base = selected.single { it.manifest.splitName == null }
        val pm = context.packageManager
        val manifests = selected.map { it.manifest }
        val requiredSdk = manifests.maxOf { it.minSdk }
        val checks = arrayListOf(
            CompatibilityPolicy.minimumSdk(requiredSdk, Build.VERSION.SDK_INT, manifests.firstNotNullOfOrNull { it.minSdkCodename }),
            CompatibilityPolicy.targetSdk(base.manifest.targetSdk, Build.VERSION.SDK_INT, base.manifest.targetSdkCodename),
            CompatibilityPolicy.abi(selected.map { it.nativeAbis }, Build.SUPPORTED_ABIS.toList()),
            CompatibilityCheck("splits", "분할 파일 구성", CheckStatus.PASS,
                if (selected.size == 1) "하나의 APK로 구성된 앱이에요. 선언된 필수 분할 누락이 없어요."
                else "선택한 ${selected.size}개 파일의 앱 이름·버전·필수 분할 연결을 확인했어요."),
        )
        // Signers are populated only from the successful cryptographic verifier in PackageImporter.
        checks += when {
            selected.any { it.signers.isEmpty() } -> CompatibilityCheck("signature", "설치 파일 서명", CheckStatus.UNKNOWN,
                "APK 서명 검증이 완료되지 않았어요.")
            selected.any { it.signers.toSet() != base.signers.toSet() } -> CompatibilityCheck("signature", "설치 파일 서명", CheckStatus.BLOCKED,
                "함께 설치할 APK의 서명이 서로 달라요.")
            else -> CompatibilityCheck("signature", "설치 파일 서명", CheckStatus.PASS,
                "선택한 ${selected.size}개 APK의 서명과 파일 무결성을 확인했어요. 앱의 안전성을 보증하는 검사는 아니에요.")
        }
        val deviceGlEs = runCatching {
            context.getSystemService(ActivityManager::class.java)?.deviceConfigurationInfo?.reqGlEsVersion
        }.getOrNull()
        checks += CompatibilityPolicy.features(manifests.flatMap { it.requiredFeatures }, deviceGlEs) { name, version ->
            runCatching { pm.hasSystemFeature(name, version) }.getOrNull()
        }
        checks += CompatibilityPolicy.installedVersion(base.manifest.versionCode, installed?.longVersionCode)
        val installedSigners = runCatching {
            installed?.signingInfo?.apkContentsSigners?.map { sha256(it.toByteArray()) }?.toSet()
        }.getOrNull()
        val incomingHistory = if (installedSigners != null && installedSigners != base.signers.toSet()) {
            runCatching {
                @Suppress("DEPRECATION")
                val info = pm.getPackageArchiveInfo(base.file.absolutePath, PackageManager.GET_SIGNING_CERTIFICATES)
                val signing = info?.signingInfo
                val current = signing?.apkContentsSigners?.map { sha256(it.toByteArray()) }?.toSet()
                // Bind the platform's parsed history to the actual verified current certificate set.
                if (signing != null && !signing.hasMultipleSigners() && current == base.signers.toSet())
                    signing.signingCertificateHistory?.map { sha256(it.toByteArray()) }?.toSet().orEmpty()
                else emptySet()
            }.getOrDefault(emptySet())
        } else emptySet()
        checks += CompatibilityPolicy.updateSignatures(base.signers.toSet(), installedSigners, incomingHistory)
        var nativeBytes = 0L
        var nativeEstimateComplete = true
        for (part in selected) {
            checkActive()
            val bytes = try {
                ZipFile(part.file).use { zip ->
                    var total = 0L
                    val entries = zip.entries()
                    while (entries.hasMoreElements()) {
                        checkActive()
                        val entry = entries.nextElement()
                        if (!entry.isDirectory && entry.name.startsWith("lib/") && entry.name.endsWith(".so"))
                            total = CompatibilityPolicy.saturatingSum(total, entry.size)
                    }
                    total
                }
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                null
            }
            if (bytes == null) nativeEstimateComplete = false
            else nativeBytes = CompatibilityPolicy.saturatingSum(nativeBytes, bytes)
        }
        val estimated = CompatibilityPolicy.estimateInstallBytes(apkBytes, obbBytes, nativeBytes)
        val storage = CompatibilityPolicy.storage(estimated, availableBytes)
        checks += if (nativeEstimateComplete) storage else storage.copy(
            status = if (storage.status == CheckStatus.PASS) CheckStatus.UNKNOWN else storage.status,
            detail = storage.detail + " 일부 네이티브 파일의 설치 용량은 계산하지 못했어요.")
        return CompatibilityReport(checks, estimated, availableBytes)
    }

    /** Current free bytes, not a promise that cache reclamation will preserve our prepared APKs. */
    fun storageAvailableBytes(context: Context): Long = runCatching {
        StatFs(context.cacheDir.absolutePath).availableBytes
    }.getOrDefault(-1L)

    private fun sha256(bytes: ByteArray): String = MessageDigest.getInstance("SHA-256").digest(bytes)
        .joinToString(":") { "%02X".format(it) }
}
