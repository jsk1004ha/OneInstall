package dev.junseo.oneinstall.packages

import java.io.File
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ln

internal data class InspectedApk(
    val file: File,
    val manifest: ManifestIdentity,
    val signers: List<String>,
    val nativeAbis: Set<String>,
    val sourceName: String = file.name,
    val sizeBytes: Long = file.length(),
)

internal data class SplitSelection(val selected: List<InspectedApk>, val report: SplitSelectionReport)

/** Only recognized config dimensions are filtered; unknown dimensions stay included. */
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
    private val nonLanguageQualifiers = setOf("car", "desk", "watch", "land", "port", "night", "round")
    private val knownLanguages by lazy { Locale.getISOLanguages().toSet() }
    private fun isLanguageQualifier(qualifier: String?, deviceLanguages: Set<String>): Boolean {
        if (qualifier == null || !qualifier.matches(Regex("[a-z]{2,3}(-r[A-Z]{2})?"))) return false
        val code = qualifier.substringBefore('-')
        return code !in nonLanguageQualifiers && (code in knownLanguages || code in deviceLanguages)
    }

    private fun parent(part: InspectedApk): String = part.manifest.configForSplit
        ?: part.manifest.splitName?.substringBefore(".config.", "base") ?: "base"

    fun select(parts: List<InspectedApk>, supportedAbis: List<String>, densityDpi: Int,
               languageTags: List<String>): List<InspectedApk> = analyze(parts, supportedAbis, densityDpi, languageTags).selected

    fun analyze(parts: List<InspectedApk>, supportedAbis: List<String>, densityDpi: Int,
                languageTags: List<String>): SplitSelection {
        if (parts.isEmpty()) throw PackageImportException("압축 파일에 APK가 없어요.")
        val bases = parts.filter { it.manifest.splitName == null }
        if (bases.size != 1) throw PackageImportException(if (bases.isEmpty())
            "기본 APK가 없어요. base.apk와 분할 APK가 모두 들어 있는 파일을 골라 주세요."
        else "여러 기기용 기본 APK가 들어 있어요. 이 기기용으로 내보낸 APK 묶음이나 단일 APK를 골라 주세요.")
        val base = bases.single()
        val names = HashSet<String>()
        for (part in parts) {
            if (part.manifest.packageName != base.manifest.packageName || part.manifest.versionCode != base.manifest.versionCode)
                throw PackageImportException("서로 다른 앱 또는 버전의 APK가 섞여 있어요.")
            if (part.signers != base.signers) throw PackageImportException("분할 APK의 서명이 서로 달라요. 같은 배포본을 다시 받아 주세요.")
            if (!names.add(part.manifest.splitName ?: "<base>")) throw PackageImportException("같은 이름의 분할 APK가 여러 개예요.")
        }
        val selected = parts.toMutableSet()
        val reasons = parts.associateWith { part -> when {
            part.manifest.splitName == null -> "앱 실행에 필요한 기본 파일이에요."
            part.manifest.isFeatureSplit -> "앱 기능에 필요한 파일이라 포함해요."
            else -> "추가 분할 조건을 임의로 제외하지 않고 포함해요."
        } }.toMutableMap()
        val groups = parts.filter { it.manifest.splitName != null }.groupBy(::parent)
        val languageCodes = languageTags.map { it.substringBefore('-').lowercase() }.toSet() + "en"
        for (group in groups.values) {
            val densityParts = group.filter { qualifier(it) in densities }
            if (densityParts.isNotEmpty()) {
                val preferred = densityParts.minBy { part ->
                    val density = densities.getValue(qualifier(part)!!)
                    abs(ln(density.toDouble() / densityDpi.coerceAtLeast(1))) + if (density < densityDpi) 0.05 else 0.0
                }
                for (part in densityParts) {
                    if (part == preferred) reasons[part] = "화면 선명도에 가장 가까운 파일이에요 (${densities[qualifier(part)]} dpi)."
                    else { selected.remove(part); reasons[part] = "다른 화면 선명도용 파일이라 제외해요 (${densities[qualifier(part)]} dpi)." }
                }
            }
            for (part in group.filter { isLanguageQualifier(qualifier(it), languageCodes) }) {
                val language = qualifier(part)!!.substringBefore('-')
                if (language in languageCodes) reasons[part] = if (language == "en") "기본 언어로 사용할 수 있는 영어를 포함해요." else "기기에 설정된 언어를 포함해요 ($language)."
                else { selected.remove(part); reasons[part] = "기기에 설정되지 않은 언어라 제외해요 ($language)." }
            }
        }
        val abiGroups = groups.values.map { group -> group.filter { qualifier(it) in abis } }.filter { it.isNotEmpty() }
        val fixedNative = selected.filter { qualifier(it) !in abis && it.nativeAbis.isNotEmpty() }
        // One process has one ABI. Picking a different ABI independently in each feature is invalid.
        val preferredAbi = if (abiGroups.isNotEmpty() || fixedNative.isNotEmpty()) {
            supportedAbis.firstOrNull { abi ->
                fixedNative.all { abi in it.nativeAbis } && abiGroups.all { group -> group.any {
                    abis[qualifier(it)] == abi && (it.nativeAbis.isEmpty() || abi in it.nativeAbis)
                } }
            } ?: throw PackageImportException("기본 앱과 모든 기능이 함께 지원하는 CPU용 파일이 없어요. ${supportedAbis.firstOrNull() ?: "기기"}용 묶음을 골라 주세요.")
        } else null
        for (group in groups.values) {
            for (part in group.filter { qualifier(it) in abis }) {
                val included = abis[qualifier(part)] == preferredAbi && (part.nativeAbis.isEmpty() || preferredAbi in part.nativeAbis)
                if (included) reasons[part] = "모든 앱 기능에 맞는 CPU 파일이에요 ($preferredAbi)."
                else { selected.remove(part); reasons[part] = "다른 CPU용 파일이라 제외해요 (${abis[qualifier(part)]})." }
            }
        }
        val selectedNames = selected.mapNotNull { it.manifest.splitName }.toSet()
        val providedTypes = selected.flatMap { it.manifest.splitTypes }.toSet()
        for (part in selected) {
            val missingTypes = part.manifest.requiredSplitTypes - providedTypes
            if (missingTypes.isNotEmpty()) throw PackageImportException("필수 분할 APK 종류가 빠졌어요: ${missingTypes.joinToString()}")
            val missing = part.manifest.requiredSplits.filter { it !in selectedNames }
            if (missing.isNotEmpty()) throw PackageImportException("필수 분할 APK가 빠졌어요: ${missing.joinToString()}")
            val target = part.manifest.configForSplit
            if (target != null && target != "base" && target !in selectedNames)
                throw PackageImportException("분할 APK가 참조하는 기능이 빠졌어요: $target")
        }
        val sorted = selected.sortedWith(compareBy<InspectedApk> { it.manifest.splitName != null }.thenBy { it.manifest.splitName ?: "" })
        return SplitSelection(sorted, SplitSelectionReport(parts.map { part ->
            SplitDecision(part.sourceName, part.manifest.splitName, part.sizeBytes, part in selected, reasons.getValue(part))
        }, preferredAbi))
    }
}
