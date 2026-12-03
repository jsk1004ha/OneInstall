package dev.junseo.oneinstall.ui

import android.graphics.Bitmap
import dev.junseo.oneinstall.packages.PackageAnalysis

enum class UiEngine { AUTO, SYSTEM, ADB }
enum class UiConnectionStatus { DISCONNECTED, DISCOVERING, PAIRING, CONNECTING, CONNECTED, ERROR }

data class UiSettings(
    val advancedMode: Boolean = false,
    val grantRuntimePermissions: Boolean = false,
    val bypassLowTargetSdkBlock: Boolean = false,
    val continueOnFailure: Boolean = true,
    val cleanupAfterInstall: Boolean = true,
)

data class UiPackage(
    val id: String,
    val label: String,
    val packageName: String,
    val versionName: String,
    /** Selected APK bytes; expansion data is counted separately in [obbBytes]. */
    val sizeBytes: Long,
    val splitCount: Int = 1,
    val minSdk: Int = 30,
    val targetSdk: Int = 0,
    val permissions: List<String> = emptyList(),
    val certificateSha256: String = "",
    val warnings: List<String> = emptyList(),
    val icon: Bitmap? = null,
    val obbCount: Int = 0,
    val obbBytes: Long = 0,
    val pendingData: Boolean = false,
    val analysis: PackageAnalysis? = null,
)

data class UiConnection(
    val status: UiConnectionStatus = UiConnectionStatus.DISCONNECTED,
    val paired: Boolean = false,
    val pairingPort: Int? = null,
    val connectionPort: Int? = null,
    val detail: String = "",
    val developerOptionsEnabled: Boolean = false,
    val wirelessDebuggingEnabled: Boolean = false,
)

data class UiProgress(
    val title: String,
    val detail: String = "",
    val fraction: Float? = null,
    val cancellable: Boolean = true,
)

data class UiResult(
    val success: Boolean,
    val title: String,
    val detail: String,
    val packageName: String? = null,
    val partial: Boolean = false,
    val retryPackageId: String? = null,
)

data class UiHistory(
    val id: String,
    val label: String,
    val packageName: String,
    val versionName: String,
    val timestampMillis: Long,
    val success: Boolean,
    val engine: UiEngine,
    val detail: String,
    val partial: Boolean = false,
)

data class UiState(
    val packages: List<UiPackage> = emptyList(),
    val engine: UiEngine = UiEngine.AUTO,
    val connection: UiConnection = UiConnection(),
    val importing: Boolean = false,
    val progress: UiProgress? = null,
    val result: UiResult? = null,
    val history: List<UiHistory> = emptyList(),
    val message: String? = null,
    val versionName: String = "0.2.1",
    val cacheBytes: Long = 0,
    val settings: UiSettings = UiSettings(),
    val diagnostics: String = "",
)

/** UI only: all device and package operations are delegated to the application controller. */
interface UiActions {
    fun pickFiles() {}
    fun selectEngine(engine: UiEngine) {}
    fun install() {}
    fun cancel() {}
    fun removePackage(id: String) {}
    fun dismissResult() {}
    fun openDeveloperOptions() {}
    fun openWirelessDebugging() {}
    fun startPairingNotification() {}
    fun discover() {}
    fun pair(port: Int?, code: String) {}
    fun connect(port: Int?) {}
    fun disconnect() {}
    fun forgetConnection() {}
    fun clearHistory() {}
    fun clearCache() {}
    fun consumeMessage() {}
    fun openApp(packageName: String) {}
    fun openLicenses() {}
    fun updateSettings(settings: UiSettings) {}
    fun exportDiagnostics() {}
    fun clearDiagnostics() {}
    fun retryData(packageId: String) {}
    fun movePackage(id: String, direction: Int) {}
}
