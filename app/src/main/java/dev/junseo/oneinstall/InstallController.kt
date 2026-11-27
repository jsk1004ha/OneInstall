package dev.junseo.oneinstall

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.graphics.drawable.toBitmap
import dev.junseo.oneinstall.adb.AdbApk
import dev.junseo.oneinstall.adb.AdbPhase
import dev.junseo.oneinstall.adb.LocalAdbEngine
import dev.junseo.oneinstall.packages.InstallErrors
import dev.junseo.oneinstall.packages.NativePackageInstaller
import dev.junseo.oneinstall.packages.PackageImporter
import dev.junseo.oneinstall.packages.PreparedPackage
import dev.junseo.oneinstall.ui.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import org.json.JSONObject
import java.util.UUID

class InstallController(private val context: Context) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val importer = PackageImporter(context)
    private val installer = NativePackageInstaller(context)
    val adb = LocalAdbEngine(context)
    private val history = HistoryStore(context)
    private val preferences = context.getSharedPreferences("install_preferences", Context.MODE_PRIVATE)
    private val pendingStore = context.getSharedPreferences("pending_installs", Context.MODE_PRIVATE)
    private val prepared = linkedMapOf<String, PreparedPackage>()
    private val mutableState = MutableStateFlow(UiState(
        history = history.read(), versionName = BuildConfig.VERSION_NAME,
        engine = runCatching { UiEngine.valueOf(preferences.getString("engine", UiEngine.SYSTEM.name)!!) }.getOrDefault(UiEngine.SYSTEM),
    ))
    val state: StateFlow<UiState> = mutableState.asStateFlow()
    private val mutableConfirmation = MutableStateFlow<Intent?>(null)
    val confirmation: StateFlow<Intent?> = mutableConfirmation.asStateFlow()
    private var job: Job? = null
    private var nativeOutcome: CompletableDeferred<NativeOutcome>? = null
    private var nativeSession: Int? = null
    private var currentToken: String? = null
    val busy get() = job?.isActive == true

    init {
        scope.launch {
            adb.state.collect { value ->
                mutableState.update { state -> state.copy(connection = state.connection.copy(
                    status = when (value.phase) {
                        AdbPhase.DISCOVERING -> UiConnectionStatus.DISCOVERING
                        AdbPhase.PAIRING -> UiConnectionStatus.PAIRING
                        AdbPhase.CONNECTING -> UiConnectionStatus.CONNECTING
                        AdbPhase.READY, AdbPhase.INSTALLING -> UiConnectionStatus.CONNECTED
                        AdbPhase.ERROR -> UiConnectionStatus.ERROR
                        else -> UiConnectionStatus.DISCONNECTED
                    }, paired = value.paired, pairingPort = value.pairingPort,
                    connectionPort = value.connectPort, detail = value.detail,
                )) }
            }
        }
        refreshDeviceState()
        scope.launch {
            val bytes = withContext(Dispatchers.IO) { importer.pruneOldCache(); importer.cacheBytes() }
            mutableState.update { it.copy(cacheBytes = bytes) }
        }
    }

    fun refreshDeviceState() {
        val developer = runCatching { Settings.Global.getInt(context.contentResolver, Settings.Global.DEVELOPMENT_SETTINGS_ENABLED, 0) == 1 }.getOrDefault(false)
        val wireless = runCatching { Settings.Global.getInt(context.contentResolver, "adb_wifi_enabled", 0) == 1 }.getOrDefault(false)
        mutableState.update { it.copy(connection = it.connection.copy(developerOptionsEnabled = developer, wirelessDebuggingEnabled = wireless)) }
    }

    /** Only one import/install/pair operation runs at a time; rapid duplicate taps cannot enqueue installs. */
    fun runTask(onFinished: () -> Unit, block: suspend CoroutineScope.() -> Unit) {
        if (busy) { message("진행 중인 작업이 끝나면 다시 시도해 주세요."); return }
        job = scope.launch {
            try { block() }
            catch (timeout: TimeoutCancellationException) {
                mutableState.update { it.copy(result = UiResult(false, "응답을 기다리지 못했어요", readable(timeout))) }
            }
            catch (cancelled: CancellationException) {
                mutableState.update { it.copy(message = "작업을 취소했어요.") }
                throw cancelled
            } catch (error: Exception) {
                mutableState.update { it.copy(result = UiResult(false, "완료하지 못했어요", readable(error))) }
            } finally {
                nativeSession = null; nativeOutcome = null; currentToken = null
                mutableConfirmation.value = null
                mutableState.update { it.copy(importing = false, progress = null) }
                onFinished()
            }
        }
    }

    suspend fun importFiles(uris: List<Uri>) {
        require(uris.size <= 20) { "한 번에 최대 20개 파일을 선택해 주세요." }
        mutableState.update { it.copy(importing = true, result = null) }
        val failures = mutableListOf<String>()
        for ((index, uri) in uris.withIndex()) {
            currentCoroutineContext().ensureActive()
            mutableState.update { it.copy(progress = UiProgress("파일을 확인하고 있어요", "${index + 1} / ${uris.size}", null)) }
            try {
                val pkg = importer.prepare(uri) { fraction ->
                    mutableState.update { it.copy(progress = UiProgress("파일을 확인하고 있어요", "${index + 1} / ${uris.size}", fraction.coerceIn(0f, 1f))) }
                }
                val previous = prepared.values.firstOrNull { it.packageName == pkg.packageName }
                if (previous != null) {
                    prepared.remove(previous.id)
                    withContext(Dispatchers.IO) { importer.cleanup(previous) }
                }
                prepared[pkg.id] = pkg
                updatePackages()
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (error: Exception) { failures += readable(error) }
        }
        if (failures.isNotEmpty()) mutableState.update { it.copy(result = UiResult(false, "확인할 수 없는 파일이 있어요", failures.distinct().joinToString("\n\n"))) }
    }

    suspend fun installSelected() {
        val selected = prepared.values.toList()
        require(selected.isNotEmpty()) { "설치할 APK를 먼저 선택해 주세요." }
        val engine = state.value.engine
        mutableState.update { it.copy(result = null) }
        if (engine == UiEngine.ADB) {
            mutableState.update { it.copy(progress = UiProgress("기기에 연결하고 있어요", "저장된 연결 정보를 확인해요")) }
            adb.connect().getOrThrow()
        }
        var completed = 0
        for ((index, pkg) in selected.withIndex()) {
            currentCoroutineContext().ensureActive()
            val subtitle = "${pkg.label} · ${index + 1}/${selected.size}"
            mutableState.update { it.copy(progress = UiProgress("설치 파일을 전달하고 있어요", subtitle, 0f)) }
            val outcome = try {
                if (engine == UiEngine.ADB) {
                    adb.install(pkg.parts.mapIndexed { n, part -> AdbApk(part.file, if (part.splitName == null) "base.apk" else "split_$n.apk") }) { count, total ->
                        mutableState.update { it.copy(progress = UiProgress(if (count >= total) "설치를 마무리하고 있어요" else "설치 파일을 전달하고 있어요", subtitle, if (total > 0) (count.toDouble() / total).toFloat().coerceIn(0f, 1f) else null)) }
                    }.getOrThrow()
                    NativeOutcome(true, "설치가 완료됐어요.")
                } else installNative(pkg, subtitle)
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (error: Exception) { NativeOutcome(false, readable(error)) }
            addHistory(pkg, engine, outcome)
            if (!outcome.success) {
                mutableState.update { it.copy(result = UiResult(false, "${pkg.label} 설치를 마치지 못했어요", outcome.detail)) }
                return
            }
            completed++
            prepared.remove(pkg.id)
            withContext(Dispatchers.IO) { importer.cleanup(pkg) }
            updatePackages()
        }
        mutableState.update { it.copy(result = UiResult(true, if (completed == 1) "설치를 완료했어요" else "${completed}개 앱을 설치했어요", if (completed == 1) "${selected.single().label}을 사용할 준비가 됐어요." else "선택한 앱의 설치가 모두 끝났어요.", selected.singleOrNull()?.packageName)) }
    }

    private suspend fun installNative(pkg: PreparedPackage, subtitle: String): NativeOutcome {
        val id = installer.prepare(pkg) { fraction ->
            mutableState.update { it.copy(progress = UiProgress("설치 파일을 전달하고 있어요", subtitle, fraction.coerceIn(0f, 1f))) }
        }
        nativeSession = id
        val token = UUID.randomUUID().toString()
        currentToken = token
        val wait = CompletableDeferred<NativeOutcome>()
        nativeOutcome = wait
        val meta = HistoryStore.toJson(UiHistory("native:$id:$token", pkg.label, pkg.packageName, pkg.versionName, System.currentTimeMillis(), false, UiEngine.SYSTEM, ""))
        pendingStore.edit().putString(token, meta.toString()).putInt("session:$token", id).apply()
        val callback = Intent(context, InstallResultReceiver::class.java).apply {
            action = "${context.packageName}.INSTALL_RESULT"; putExtra("request_token", token)
        }
        val pending = PendingIntent.getBroadcast(context, id, callback, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE)
        try {
            installer.commit(id, pending.intentSender)
            mutableState.update { it.copy(progress = UiProgress("설치 확인을 기다리고 있어요", "Android 화면에서 설치를 눌러 주세요.", null)) }
            return withTimeout(10 * 60 * 1000L) { wait.await() }
        } catch (error: Exception) {
            installer.abandon(id)
            pendingStore.edit().remove(token).remove("session:$token").apply()
            throw error
        } finally {
            nativeOutcome = null; nativeSession = null; currentToken = null
            mutableConfirmation.value = null
        }
    }

    fun handleNativeResult(intent: Intent) {
        val token = intent.getStringExtra("request_token") ?: return
        val serialized = pendingStore.getString(token, null) ?: return
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            @Suppress("DEPRECATION") val confirmationIntent = if (Build.VERSION.SDK_INT >= 33) intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java) else intent.getParcelableExtra(Intent.EXTRA_INTENT)
            if (confirmationIntent != null) {
                mutableConfirmation.value = confirmationIntent
                mutableState.update { it.copy(message = "Android의 설치 확인을 완료해 주세요.") }
                InstallWorkService.notifyConfirmation(context)
            }
            return
        }
        pendingStore.edit().remove(token).remove("session:$token").apply()
        val success = status == PackageInstaller.STATUS_SUCCESS
        val detail = if (success) "설치가 완료됐어요." else InstallErrors.describe(intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE).orEmpty(), status)
        if (token == currentToken && nativeOutcome != null) {
            nativeOutcome?.complete(NativeOutcome(success, detail))
        } else {
            val entry = runCatching { HistoryStore.fromJson(JSONObject(serialized)) }.getOrNull() ?: return
            val entries = history.add(entry.copy(success = success, detail = detail, timestampMillis = System.currentTimeMillis()))
            mutableState.update { it.copy(history = entries, result = UiResult(success, if (success) "설치를 완료했어요" else "설치를 마치지 못했어요", "${entry.label}\n$detail", if (success) entry.packageName else null)) }
            InstallWorkService.notifyResult(context, success, entry.label, detail)
        }
    }

    fun confirmationConsumed() { mutableConfirmation.value = null }
    fun confirmationFailed() {
        nativeSession?.let { installer.abandon(it) }
        nativeOutcome?.complete(NativeOutcome(false, "Android의 설치 확인 화면을 열지 못했어요. 앱을 다시 열고 시도해 주세요."))
        mutableConfirmation.value = null
    }

    suspend fun discoverPairing(timeout: Long = 90_000): Int? = adb.discoverPairing(timeout)

    suspend fun pair(port: Int?, code: String) {
        val actual = port ?: adb.state.value.pairingPort ?: adb.discoverPairing(12_000)
        require(actual != null) { "페어링 포트를 찾지 못했어요. 설정 화면의 포트 번호를 직접 입력해 주세요." }
        adb.pair(actual, code).getOrThrow()
        message("페어링을 완료했어요. 기기 연결을 확인할게요.")
        adb.connect().onFailure { message("페어링은 완료됐어요. 무선 디버깅 화면을 닫고 연결을 다시 눌러 주세요.") }
    }

    suspend fun connect(port: Int?) { adb.connect(port).getOrThrow() }
    fun disconnect() { if (!busy) adb.disconnect() else message("진행 중인 작업을 먼저 취소해 주세요.") }
    fun forgetConnection() { if (!busy) { adb.forget(); message("이 앱의 연결 정보를 지웠어요. 시스템에 남은 항목은 무선 디버깅에서 삭제할 수 있어요.") } }

    fun cancel() {
        job?.cancel()
        nativeSession?.let { installer.abandon(it) }
        adb.disconnect()
    }

    fun selectEngine(engine: UiEngine) {
        if (!busy) {
            preferences.edit().putString("engine", engine.name).apply()
            mutableState.update { it.copy(engine = engine) }
        }
    }
    fun dismissResult() { mutableState.update { it.copy(result = null) } }
    fun consumeMessage() { mutableState.update { it.copy(message = null) } }
    fun message(value: String) { mutableState.update { it.copy(message = value) } }

    fun removePackage(id: String) {
        if (busy) return
        val pkg = prepared.remove(id) ?: return
        scope.launch { withContext(Dispatchers.IO) { importer.cleanup(pkg) }; updatePackages() }
    }

    fun clearHistory() { history.clear(); mutableState.update { it.copy(history = emptyList()) } }
    fun clearCache() {
        if (busy) { message("작업이 끝나면 임시 파일을 비울 수 있어요."); return }
        runTask(onFinished = {}) {
            mutableState.update { it.copy(progress = UiProgress("임시 파일을 비우고 있어요", cancellable = false)) }
            withContext(Dispatchers.IO) { importer.clearCache() }
            prepared.clear()
            updatePackages(); message("임시 파일을 비웠어요.")
        }
    }

    private suspend fun updatePackages() {
        val packages = prepared.values.map { pkg -> UiPackage(
            id = pkg.id, label = pkg.label, packageName = pkg.packageName, versionName = pkg.versionName,
            sizeBytes = pkg.totalBytes, splitCount = pkg.parts.size, minSdk = pkg.minSdk, targetSdk = pkg.targetSdk,
            permissions = pkg.permissions, certificateSha256 = pkg.signerSha256.joinToString("\n"), warnings = pkg.warnings,
            icon = runCatching { pkg.icon?.toBitmap(96, 96) }.getOrNull(),
        ) }
        val bytes = withContext(Dispatchers.IO) { importer.cacheBytes() }
        mutableState.update { it.copy(packages = packages, cacheBytes = bytes) }
    }

    private fun addHistory(pkg: PreparedPackage, engine: UiEngine, outcome: NativeOutcome) {
        val entry = UiHistory(UUID.randomUUID().toString(), pkg.label, pkg.packageName, pkg.versionName, System.currentTimeMillis(), outcome.success, engine, outcome.detail)
        mutableState.update { it.copy(history = history.add(entry)) }
    }

    private fun readable(error: Throwable): String = when (error) {
        is TimeoutCancellationException -> "처리 시간이 길어졌어요. 설치 기록과 Android의 설치 상태를 확인해 주세요."
        else -> InstallErrors.describe(error.message ?: "알 수 없는 오류가 발생했어요.")
    }
    private data class NativeOutcome(val success: Boolean, val detail: String)
}
