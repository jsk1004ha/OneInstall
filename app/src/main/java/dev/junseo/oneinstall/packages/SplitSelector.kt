package dev.junseo.oneinstall.packages

import java.io.File
import kotlin.math.abs
import kotlin.math.ln

internal data class InspectedApk(
    val file: File,
    val manifest: ManifestIdentity,
    val signers: List<String>,
    val nativeAbis: Set<String>,
)

/** Known config dimensions only; unfamiliar feature/config splits stay included. */
internal object SplitSelector {
    private val abis = mapOf(
        "arm64_v8a" to "arm64-v8a", "armeabi_v7a" to "armeabi-v7a", "armeabi" to "armeabi",
        "x86" to "x86", "x86_64" to "x86_64", "mips" to "mips", "mips64" to "mips64",
    )
    private val densities = mapOf("ldpi" to 120, "mdpi" to 160, "tvdpi" to 213, "hdpi" to 240,
        "xhdpi" to 320, "xxhdpi" to 480, "xxxhdpi" to 640)

    private fun qualifier(part: InspectedApk): String? {
        val split = part.manifest.splitName ?: return null
        return when {
            split.startsWith("config.") -> split.removePrefix("config.")
            ".config." in split -> split.substringAfterLast(".config.")
            else -> null
        }
    }

    private fun parent(part: InspectedApk): String = part.manifest.configForSplit
        ?: part.manifest.splitName?.substringBefore(".config.", "base") ?: "base"

    fun select(parts: List<InspectedApk>, supportedAbis: List<String>, densityDpi: Int,
               languageTags: List<String>): List<InspectedApk> {
        if (parts.isEmpty()) throw PackageImportException("압축 파일에 APK가 없어요.")
        val bases = parts.filter { it.manifest.splitName == null }
        if (bases.size != 1) {
            throw PackageImportException(if (bases.isEmpty()) "기본 APK가 없어요. base.apk와 분할 APK가 모두 들어 있는 파일을 골라 주세요."
            else "여러 기기용 기본 APK가 들어 있어요. 이 기기용으로 내보낸 APK 묶음이나 단일 APK를 골라 주세요.")
        }
        val base = bases.single()
        val seen = HashSet<String>()
        for (part in parts) {
            if (part.manifest.packageName != base.manifest.packageName || part.manifest.versionCode != base.manifest.versionCode)
                throw PackageImportException("서로 다른 앱 또는 버전의 APK가 섞여 있어요.")
            if (part.signers != base.signers) throw PackageImportException("분할 APK의 서명이 서로 달라요. 같은 배포본을 다시 받아 주세요.")
            val name = part.manifest.splitName ?: "<base>"
            if (!seen.add(name)) throw PackageImportException("같은 이름의 분할 APK가 여러 개예요. 이 기기용 APK 묶음을 골라 주세요.")
        }
        if (base.nativeAbis.isNotEmpty() && base.nativeAbis.none { it in supportedAbis })
            throw PackageImportException("이 APK는 기기의 CPU를 지원하지 않아요. ${supportedAbis.firstOrNull() ?: "기기"}용 파일을 골라 주세요.")

        val selected = parts.toMutableSet()
        val languageCodes = languageTags.map { it.substringBefore('-').lowercase() }.toSet() + "en"
        for ((_, group) in parts.filter { it.manifest.splitName != null }.groupBy(::parent)) {
            val abiParts = group.filter { qualifier(it) in abis }
            if (abiParts.isNotEmpty()) {
                val preferred = supportedAbis.firstOrNull { abi -> abiParts.any { abis[qualifier(it)] == abi } }
                    ?: throw PackageImportException("묶음에 이 기기 CPU용 분할 APK가 없어요.")
                selected.removeAll(abiParts.filter { abis[qualifier(it)] != preferred }.toSet())
            }
            val densityParts = group.filter { qualifier(it) in densities }
            if (densityParts.size > 1) {
                val preferred = densityParts.minBy { part ->
                    val density = densities.getValue(qualifier(part)!!)
                    abs(ln(density.toDouble() / densityDpi.coerceAtLeast(1))) + if (density < densityDpi) 0.05 else 0.0
                }
                selected.removeAll(densityParts.filter { it != preferred }.toSet())
            }
            // Only conventional language qualifiers are filtered. Unknown dimensions stay intact.
            val languageParts = group.filter { qualifier(it)?.matches(Regex("[a-z]{2,3}(-r[A-Z]{2})?")) == true }
            for (part in languageParts) {
                if (qualifier(part)!!.substringBefore('-') !in languageCodes) selected.remove(part)
            }
        }
        val selectedNames = selected.mapNotNull { it.manifest.splitName }.toSet()
        val providedTypes = selected.flatMap { it.manifest.splitTypes }.toSet()
        for (part in selected) {
            val missingTypes = part.manifest.requiredSplitTypes - providedTypes
            if (missingTypes.isNotEmpty())
                throw PackageImportException("필수 분할 APK 종류가 빠졌어요: ${missingTypes.joinToString()}")
            val missing = part.manifest.requiredSplits.filter { it !in selectedNames }
            if (missing.isNotEmpty()) throw PackageImportException("필수 분할 APK가 빠졌어요: ${missing.joinToString()}")
            val target = part.manifest.configForSplit
            if (target != null && target != "base" && target !in selectedNames)
                throw PackageImportException("분할 APK가 참조하는 기능이 빠졌어요: $target")
        }
        return selected.sortedWith(compareBy<InspectedApk> { it.manifest.splitName != null }.thenBy { it.manifest.splitName ?: "" })
    }
}
