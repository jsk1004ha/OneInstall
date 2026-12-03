package dev.junseo.oneinstall

import android.Manifest
import android.content.Intent
import android.content.ClipData
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import dev.junseo.oneinstall.ui.OneInstallApp
import dev.junseo.oneinstall.ui.UiActions
import dev.junseo.oneinstall.ui.UiEngine
import dev.junseo.oneinstall.ui.UiSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    private val controller get() = (application as OneInstallApplication).controller
    private var continueInstallAfterPermission = false

    private val files = registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) import(uris)
    }
    private val diagnosticFile = registerForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
        val report = controller.diagnosticReport()
        if (uri != null && report != null) lifecycleScope.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                    contentResolver.openOutputStream(uri)?.bufferedWriter()?.use { it.write(report) }
                        ?: error("파일을 저장할 수 없어요.")
                }
            }.onSuccess { controller.message("로그 파일을 저장했어요.") }
                .onFailure { controller.message("로그를 저장하지 못했어요. 다른 위치를 선택해 주세요.") }
        }
    }
    private val notifications = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) startNotificationPairing()
        else controller.message("알림 없이도 연결 화면의 ‘직접 입력’으로 페어링할 수 있어요.")
    }
    private val installPermission = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if (continueInstallAfterPermission && packageManager.canRequestPackageInstalls()) work(InstallWorkService.INSTALL)
        else if (continueInstallAfterPermission) controller.message("일반 설치에는 ‘이 출처 허용’ 설정이 필요해요.")
        continueInstallAfterPermission = false
    }
    private val confirmationLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        controller.refreshDeviceState()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        continueInstallAfterPermission = savedInstanceState?.getBoolean("continue_install") ?: false
        setContent {
            val state = controller.state.collectAsStateWithLifecycle()
            OneInstallApp(state.value, actions)
        }
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.RESUMED) {
                controller.confirmation.collect { intent ->
                    if (intent != null) {
                        runCatching { confirmationLauncher.launch(intent) }
                            .onSuccess { controller.confirmationConsumed() }
                            .onFailure { controller.confirmationFailed() }
                    }
                }
            }
        }
        if (savedInstanceState == null) handleIncoming(intent)
    }

    override fun onResume() { super.onResume(); controller.refreshDeviceState() }
    override fun onSaveInstanceState(outState: Bundle) { outState.putBoolean("continue_install", continueInstallAfterPermission); super.onSaveInstanceState(outState) }
    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); setIntent(intent); handleIncoming(intent) }

    private fun handleIncoming(intent: Intent?) {
        if (intent == null) return
        val uris = mutableListOf<Uri>()
        when (intent.action) {
            Intent.ACTION_VIEW -> intent.data?.let(uris::add)
            Intent.ACTION_SEND -> {
                @Suppress("DEPRECATION") val uri: Uri? = if (Build.VERSION.SDK_INT >= 33) intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java) else intent.getParcelableExtra(Intent.EXTRA_STREAM)
                uri?.let(uris::add)
            }
            Intent.ACTION_SEND_MULTIPLE -> {
                @Suppress("DEPRECATION") val values = if (Build.VERSION.SDK_INT >= 33) intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java) else intent.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM)
                values?.let(uris::addAll)
            }
        }
        if (uris.isEmpty() && intent.action in listOf(Intent.ACTION_SEND, Intent.ACTION_SEND_MULTIPLE)) {
            intent.clipData?.let { clip -> for (index in 0 until clip.itemCount) clip.getItemAt(index).uri?.let(uris::add) }
        }
        val allowed = uris.distinct().filter { it.scheme == "content" || it.scheme == "file" }
        if (allowed.isNotEmpty()) import(allowed)
    }

    private fun import(uris: List<Uri>) {
        if (controller.busy) { controller.message("진행 중인 작업이 끝나면 파일을 선택해 주세요."); return }
        work(InstallWorkService.IMPORT) {
            putParcelableArrayListExtra("uris", ArrayList(uris))
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            clipData = ClipData.newRawUri("설치 파일", uris.first()).also { clip ->
                uris.drop(1).forEach { clip.addItem(ClipData.Item(it)) }
            }
        }
    }

    private fun work(action: String, extra: Intent.() -> Unit = {}) {
        runCatching {
            ContextCompat.startForegroundService(this, Intent(this, InstallWorkService::class.java).setAction(action).apply(extra))
        }.onFailure { controller.message(it.message ?: "작업을 시작하지 못했어요.") }
    }

    private fun openSettings(action: String, fallback: String = Settings.ACTION_SETTINGS) {
        try { startActivity(Intent(action)) }
        catch (_: Exception) { runCatching { startActivity(Intent(fallback)) }.onFailure { controller.message("설정 앱에서 개발자 옵션을 열어 주세요.") } }
    }

    private fun startNotificationPairing() {
        work(InstallWorkService.START_PAIRING)
        openSettings("android.settings.WIRELESS_DEBUGGING_SETTINGS", Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)
    }

    private val actions = object : UiActions {
        override fun pickFiles() { files.launch(arrayOf("*/*")) }
        override fun selectEngine(engine: UiEngine) = controller.selectEngine(engine)
        override fun install() {
            if (controller.needsSystemInstallPermission() && !packageManager.canRequestPackageInstalls()) {
                continueInstallAfterPermission = true
                runCatching { installPermission.launch(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:$packageName"))) }
                    .onFailure { continueInstallAfterPermission = false; controller.message("설정 → 알 수 없는 앱 설치에서 OneInstall을 허용해 주세요.") }
            } else work(InstallWorkService.INSTALL)
        }
        override fun cancel() { work(InstallWorkService.CANCEL) }
        override fun removePackage(id: String) = controller.removePackage(id)
        override fun dismissResult() = controller.dismissResult()
        override fun openDeveloperOptions() {
            if (controller.state.value.connection.developerOptionsEnabled) openSettings(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)
            else openSettings(Settings.ACTION_DEVICE_INFO_SETTINGS)
        }
        override fun openWirelessDebugging() = openSettings("android.settings.WIRELESS_DEBUGGING_SETTINGS", Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)
        override fun startPairingNotification() {
            if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(this@MainActivity, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
                notifications.launch(Manifest.permission.POST_NOTIFICATIONS)
            else startNotificationPairing()
        }
        override fun discover() = work(InstallWorkService.START_PAIRING)
        override fun pair(port: Int?, code: String) = work(InstallWorkService.PAIR) { putExtra("code", code); port?.let { putExtra("port", it) } }
        override fun connect(port: Int?) = work(InstallWorkService.CONNECT) { port?.let { putExtra("port", it) } }
        override fun disconnect() = controller.disconnect()
        override fun forgetConnection() = controller.forgetConnection()
        override fun clearHistory() = controller.clearHistory()
        override fun clearCache() = controller.clearCache()
        override fun updateSettings(settings: UiSettings) = controller.updateSettings(settings)
        override fun clearDiagnostics() = controller.clearDiagnostics()
        override fun exportDiagnostics() {
            if (controller.diagnosticReport() != null) diagnosticFile.launch("OneInstall-0.2.0-diagnostics.txt")
        }
        override fun retryData(packageId: String) = work(InstallWorkService.RETRY_DATA) { putExtra("package_id", packageId) }
        override fun movePackage(id: String, direction: Int) = controller.movePackage(id, direction)
        override fun consumeMessage() = controller.consumeMessage()
        override fun openLicenses() { startActivity(Intent(this@MainActivity, LicenseActivity::class.java)) }
        override fun openApp(packageName: String) {
            runCatching {
                if (Build.VERSION.SDK_INT >= 33) startIntentSender(packageManager.getLaunchIntentSenderForPackage(packageName), null, 0, 0, 0)
                else {
                    val launch = packageManager.getLaunchIntentForPackage(packageName)
                        ?: throw IllegalStateException("이 앱에는 직접 여는 화면이 없어요.")
                    startActivity(launch)
                }
            }.onFailure { controller.message("앱을 열 수 없어요. 앱 목록에서 직접 실행해 주세요.") }
        }
    }
}
