package dev.junseo.oneinstall.packages

/** Results describe checks actually performed, never a promise that an app will run. */
enum class CheckStatus { PASS, WARNING, UNKNOWN, BLOCKED }

data class CompatibilityCheck(
    val id: String,
    val title: String,
    val status: CheckStatus,
    val detail: String,
)

data class CompatibilityReport(
    val checks: List<CompatibilityCheck> = emptyList(),
    val estimatedInstallBytes: Long = 0,
    val availableBytes: Long = 0,
) {
    val hasBlockers: Boolean get() = checks.any { it.status == CheckStatus.BLOCKED }
    val warningCount: Int get() = checks.count { it.status == CheckStatus.WARNING }
}

data class SplitDecision(
    val name: String,
    val splitName: String?,
    val sizeBytes: Long,
    val selected: Boolean,
    val reason: String,
)

data class SplitSelectionReport(
    val decisions: List<SplitDecision> = emptyList(),
    val selectedAbi: String? = null,
) {
    val totalCount: Int get() = decisions.size
    val selectedCount: Int get() = decisions.count { it.selected }
    val totalBytes: Long get() = decisions.sumOf { it.sizeBytes }
    val selectedBytes: Long get() = decisions.filter { it.selected }.sumOf { it.sizeBytes }
    val savedBytes: Long get() = totalBytes - selectedBytes
}

data class PreparationReport(
    val sourceBytes: Long = 0,
    val sourceCopiedBytes: Long = 0,
    val extractedApkBytes: Long = 0,
    val avoidedApkBytes: Long = 0,
    val directSourceRead: Boolean = false,
    val bufferBytes: Int = 64 * 1024,
)

data class PackageAnalysis(
    val splits: SplitSelectionReport = SplitSelectionReport(),
    val compatibility: CompatibilityReport = CompatibilityReport(),
    val preparation: PreparationReport = PreparationReport(),
)
