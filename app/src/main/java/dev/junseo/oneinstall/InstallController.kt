package dev.junseo.oneinstall

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.graphics.drawable.toBitmap
import dev.junseo.oneinstall.adb.AdbInstallOptions
import dev.junseo.oneinstall.adb.AdbObb
import dev.junseo.oneinstall.adb.AdbApk
import dev.junseo.oneinstall.adb.AdbPhase
import dev.junseo.oneinstall.adb.LocalAdbEngine
import dev.junseo.oneinstall.packages.InstallErrors
import dev.junseo.oneinstall.packages.NativePackageInstaller
import dev.junseo.oneinstall.packages.PackageImporter
import dev.junseo.oneinstall.packages.PreparedPackage
import dev.junseo.oneinstall.packages.CheckStatus
import dev.junseo.oneinstall.packages.CompatibilityAnalyzer
import dev.junseo.oneinstall.ui.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import org.json.JSONObject
import java.util.UUID
import java.security.MessageDigest

class InstallController(private val context: Context) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val importer = PackageImporter(context)
    private val installer = NativePackageInstaller(context)
    val adb = LocalAdbEngine(context)
    private val history = HistoryStore(context)
    private val preferences = InstallPreferences(context)
    private val diagnostics = DiagnosticStore(context)
    private val dataJournal = PendingDataStore(context)
    private val pendingData = mutableSetOf<String>()
    private val packageUiCache = mutableMapOf<String, UiPackage>()
    private var packageUiRevision = 0
    private val pendingStore = context.getSharedPreferences("pending_installs", Context.MODE_PRIVATE)
    private val prepared = linkedMapOf<String, PreparedPackage>()
    private val mutableState = MutableStateFlow(UiState(
        history = history.read(), versionName = BuildConfig.VERSION_NAME,
        engine = preferences.engine(), settings = preferences.read(),
    ))
    val state: StateFlow<UiState> = mutableState.asStateFlow()
    private val mutableConfirmation = MutableStateFlow<Intent?>(null)
    val confirmation: StateFlow<Intent?> = mutableConfirmation.asStateFlow()
    private var job: Job? = null
    private var nativeOutcome: CompletableDeferred<NativeOutcome>? = null
    private var nativeSession: Int? = null
    private var currentToken: String? = null
    private val restored = CompletableDeferred<Unit>()
    // A cancelled job can still be writing its recovery journal or releasing its session.
    val busy get() = job?.isCompleted == false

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
            diagnostics.text.collect { mutableState.update { s -> s.copy(diagnostics = if (s.settings.advancedMode) diagnostics.report() else "") } }
        }
        scope.launch {
            try {
                val recovered = withContext(Dispatchers.IO) { dataJournal.read() }
                recovered.forEach { prepared[it.id] = it; pendingData += it.id }
                val retained = pendingData.toSet()
                withContext(Dispatchers.IO) { importer.pruneOldCache(retainedIds = retained) }
                updatePackages()
                if (recovered.isNotEmpty()) message("추가 데이터 설치가 남아 있어요. 앱을 다시 설치하지 않고 마칠 수 있어요.")
            } finally { restored.complete(Unit) }
        }
    }

    fun refreshDeviceState() {
        val developer = runCatching { Settings.Global.getInt(context.contentResolver, Settings.Global.DEVELOPMENT_SETTINGS_ENABLED, 0) == 1 }.getOrDefault(false)
        val wireless = runCatching { Settings.Global.getInt(context.contentResolver, "adb_wifi_enabled", 0) == 1 }.getOrDefault(false)
        mutableState.update { it.copy(connection = it.connection.copy(developerOptionsEnabled = developer, wirelessDebuggingEnabled = wireless)) }
    }

    /** Only one import/install/pair operation runs at a time; rapid duplicate taps cannot enqueue installs. */
    fun runTask(onFinished: () -> Unit, block: suspend CoroutineScope.() -> Unit) {
        if (busy) { message("진행 중인 작업이 끝나면 다시 시도해 주세요."); onFinished(); return }
        job = scope.launch {
            try { restored.await(); block() }
            catch (timeout: TimeoutCancellationException) {
                diagnostics.record("TIMEOUT", error = timeout)
                mutableState.update { it.copy(result = UiResult(false, "응답을 기다리지 못했어요", readable(timeout))) }
            }
            catch (cancelled: CancellationException) {
                mutableState.update { it.copy(message = "작업을 취소했어요.") }
                throw cancelled
            } catch (error: Exception) {
                diagnostics.record("ERROR", error = error)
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
                    prepared.remove(previous.id); pendingData.remove(previous.id); packageUiCache.remove(previous.id)
                    withContext(Dispatchers.IO) { dataJournal.remove(previous.id); importer.cleanup(previous) }
                }
                prepared[pkg.id] = pkg
                diagnostics.record("PREPARED", "${pkg.packageName} v${pkg.versionCode}; APK=${pkg.parts.size}; OBB=${pkg.obbParts.size}; bytes=${pkg.totalInstallBytes}")
                updatePackages()
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (error: Exception) { failures += readable(error); diagnostics.record("IMPORT_FAILED", error = error) }
        }
        if (failures.isNotEmpty()) mutableState.update { it.copy(result = UiResult(false, "확인할 수 없는 파일이 있어요", failures.distinct().joinToString("\n\n"))) }
    }

    private fun engineFor(pkg: PreparedPackage): UiEngine = InstallPolicy.engine(
        state.value.engine, InstallPolicy.effective(state.value.settings, Build.VERSION.SDK_INT),
        pkg.requiresAdb, state.value.connection.status == UiConnectionStatus.CONNECTED,
    )

    fun needsSystemInstallPermission(): Boolean = prepared.values.any { it.id !in pendingData && engineFor(it) == UiEngine.SYSTEM }

    suspend fun installSelected() {
        val selected = prepared.values.toList()
        require(selected.isNotEmpty()) { "설치할 파일을 먼저 선택해 주세요." }
        mutableState.update { it.copy(result = null) }
        val settings = InstallPolicy.effective(state.value.settings, Build.VERSION.SDK_INT)
        var completed = 0
        var failed = 0
        var lastOutcome: NativeOutcome? = null
        var lastPackage: PreparedPackage? = null
        for ((index, pkg) in selected.withIndex()) {
            currentCoroutineContext().ensureActive()
            val engine = engineFor(pkg)
            val outcome = installOne(pkg, engine, settings, "${pkg.label} · ${index + 1}/${selected.size}")
            addHistory(pkg, engine, outcome)
            if (outcome.success) { completed++; finishPackage(pkg, settings.cleanupAfterInstall) }
            else { failed++; lastOutcome = outcome; lastPackage = pkg }
            updatePackages()
            if (!outcome.success && !settings.continueOnFailure) break
        }
        val bad = lastOutcome
        val pkg = lastPackage
        mutableState.update { it.copy(result = if (bad != null && pkg != null) {
            UiResult(false, if (bad.partial) "앱은 설치됐고 추가 데이터가 남았어요" else if (selected.size == 1) "설치를 마치지 못했어요" else "설치 결과를 확인해 주세요",
                (if (selected.size > 1) "${completed}개 완료 · ${failed}개 확인 필요\n\n" else "") + "${pkg.label}\n${bad.detail}",
                partial = bad.partial, retryPackageId = if (bad.partial) pkg.id else null)
        } else UiResult(true, if (completed == 1) "설치를 완료했어요" else "${completed}개 앱을 설치했어요",
            "선택한 앱의 설치가 모두 끝났어요.", selected.singleOrNull()?.packageName)) }
    }

    private suspend fun installOne(pkg: PreparedPackage, engine: UiEngine, settings: UiSettings, subtitle: String): NativeOutcome {
        var apkDone = pkg.id in pendingData
        var journalSaved = apkDone
        try {
            if (!apkDone) {
                val blockers = pkg.analysis?.compatibility?.checks.orEmpty().filter { it.status == CheckStatus.BLOCKED }
                check(blockers.isEmpty()) { blockers.joinToString("\n") { it.detail } }
                check(pkg.minSdk <= Build.VERSION.SDK_INT) { "이 앱은 현재 기기보다 높은 Android 버전이 필요해요." }
                // Space can change while files wait in the queue. Check it again before staging.
                val available = withContext(Dispatchers.IO) { CompatibilityAnalyzer.storageAvailableBytes(context) }
                if (available >= 0) check(available >= pkg.totalBytes) { "설치 파일을 전달할 저장 공간이 부족해요. 공간을 비운 뒤 다시 시도해 주세요." }
            }
            diagnostics.record(if (apkDone) "DATA_RETRY" else "INSTALL", "${pkg.packageName} v${pkg.versionCode}; engine=$engine; grantRuntime=${settings.grantRuntimePermissions}; lowTarget=${settings.bypassLowTargetSdkBlock}")
            if (engine == UiEngine.ADB) {
                updateProgress("설치를 준비하고 있어요", subtitle)
                adb.connect().getOrThrow()
                if (apkDone) verifyVisibleInstalledSigner(pkg)
                if (pkg.requiresAdb && !apkDone) adb.checkObbAccess(pkg.packageName, pkg.obbBytes).getOrThrow()
            }
            if (!apkDone) {
                val result = if (engine == UiEngine.ADB) {
                    adb.install(pkg.parts.mapIndexed { n, part -> AdbApk(part.file, if (part.splitName == null) "base.apk" else "split_$n.apk") },
                        AdbInstallOptions(settings.grantRuntimePermissions, settings.bypassLowTargetSdkBlock),
                        onCommitted = {
                            apkDone = true
                            if (pkg.requiresAdb) { dataJournal.save(pkg); journalSaved = true }
                        }) { count, total ->
                        updateProgress(if (count >= total) "앱 설치를 마무리하고 있어요" else "앱 파일을 전달하고 있어요", subtitle, ratio(count, total))
                    }.getOrThrow()
                    NativeOutcome(true, "설치가 완료됐어요.")
                } else installNative(pkg, subtitle)
                if (!result.success) return result
                apkDone = true
            }
            if (pkg.requiresAdb) {
                pendingData += pkg.id
                if (!journalSaved) withContext(NonCancellable + Dispatchers.IO) { dataJournal.save(pkg) }
                updatePackages()
                updateProgress("추가 데이터를 설치하고 있어요", subtitle, 0f)
                adb.installObb(pkg.packageName,
                    pkg.obbParts.map { AdbObb(it.archive, it.entryName, it.fileName, it.size, it.crc) },
                    expectedVersionCode = pkg.versionCode,
                    completedFiles = withContext(Dispatchers.IO) { dataJournal.completedObbs(pkg) },
                    onFileVerified = { fileName, sha256 ->
                        withContext(Dispatchers.IO) { dataJournal.markObbComplete(pkg, fileName, sha256) }
                        diagnostics.record("DATA_CHECKPOINT", "${pkg.packageName}; $fileName 완료")
                    }) { count, total ->
                    updateProgress("추가 데이터를 설치하고 있어요", subtitle, ratio(count, total))
                }.getOrThrow()
            }
            diagnostics.record("SUCCESS", "${pkg.packageName}; APK와 필요한 추가 데이터 완료")
            return NativeOutcome(true, if (pkg.requiresAdb) "앱과 추가 데이터 설치가 완료됐어요." else "설치가 완료됐어요.")
        } catch (cancelled: CancellationException) {
            if (apkDone && pkg.requiresAdb) {
                pendingData += pkg.id
                withContext(NonCancellable) { updatePackages() }
                val outcome = NativeOutcome(false, "추가 데이터 전송을 중단했어요. 데이터만 다시 설치할 수 있어요.", true)
                addHistory(pkg, engine, outcome)
                mutableState.update { it.copy(result = UiResult(false, "추가 데이터가 남아 있어요", outcome.detail, partial = true, retryPackageId = pkg.id)) }
            }
            throw cancelled
        } catch (error: Exception) {
            val partial = apkDone && pkg.requiresAdb
            if (partial) pendingData += pkg.id
            diagnostics.record(if (partial) "DATA_FAILED" else "INSTALL_FAILED", pkg.packageName, error)
            return NativeOutcome(false, readable(error) + if (partial) "\n앱은 설치되어 있어요. 추가 데이터만 재시도해 주세요." else "", partial)
        }
    }

    /** Visibility is limited on Android 11+; the ADB engine always checks package/version as well. */
    private suspend fun verifyVisibleInstalledSigner(pkg: PreparedPackage) = withContext(Dispatchers.IO) {
        val installed = try {
            @Suppress("DEPRECATION")
            context.packageManager.getPackageInfo(pkg.packageName, PackageManager.GET_SIGNING_CERTIFICATES)
        } catch (_: PackageManager.NameNotFoundException) { return@withContext }
        val signers = installed.signingInfo?.apkContentsSigners?.map { signature ->
            MessageDigest.getInstance("SHA-256").digest(signature.toByteArray()).joinToString(":") { "%02X".format(it) }
        }?.sorted() ?: return@withContext
        check(signers == pkg.signerSha256.sorted()) { "설치된 앱의 서명이 바뀌었어요. 원본 파일을 다시 선택해 주세요." }
    }

    suspend fun retryData(id: String) {
        val pkg = prepared[id] ?: throw IllegalArgumentException("원본 파일을 다시 선택해 주세요.")
        require(id in pendingData && pkg.requiresAdb) { "추가 데이터 설치가 남아 있지 않아요." }
        mutableState.update { it.copy(result = null) }
        val settings = InstallPolicy.effective(state.value.settings, Build.VERSION.SDK_INT)
        val result = installOne(pkg, UiEngine.ADB, settings, pkg.label)
        addHistory(pkg, UiEngine.ADB, result)
        if (result.success) finishPackage(pkg, settings.cleanupAfterInstall)
        updatePackages()
        mutableState.update { it.copy(result = UiResult(result.success, if (result.success) "추가 데이터 설치를 마쳤어요" else "추가 데이터를 확인해 주세요", result.detail,
            packageName = if (result.success) pkg.packageName else null, partial = result.partial, retryPackageId = if (result.partial) pkg.id else null)) }
    }

    private suspend fun finishPackage(pkg: PreparedPackage, cleanup: Boolean) = withContext(NonCancellable) {
        prepared.remove(pkg.id); pendingData.remove(pkg.id); packageUiCache.remove(pkg.id)
        withContext(Dispatchers.IO) { dataJournal.remove(pkg.id); if (cleanup) importer.cleanup(pkg) }
        updatePackages()
    }

    private suspend fun installNative(pkg: PreparedPackage, subtitle: String): NativeOutcome {
        check(context.packageManager.canRequestPackageInstalls()) { "설정에서 OneInstall의 ‘이 출처 허용’을 켜 주세요." }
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
        diagnostics.record("SYSTEM_RESULT", "status=$status; ${intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE).orEmpty()}")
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
        diagnostics.record("PAIRED", "기기 등록 완료")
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
        if (busy || !state.value.settings.advancedMode) return
        preferences.saveEngine(engine); mutableState.update { it.copy(engine = engine) }
    }
    fun updateSettings(settings: UiSettings) {
        if (busy) { message("작업이 끝나면 설정을 바꿀 수 있어요."); return }
        val effective = preferences.save(settings)
        mutableState.update { it.copy(settings = effective, engine = if (effective.advancedMode) it.engine else UiEngine.AUTO,
            diagnostics = if (effective.advancedMode) diagnostics.report() else "") }
    }
    fun clearDiagnostics() { if (state.value.settings.advancedMode) diagnostics.clear() }
    fun diagnosticReport(): String? = if (state.value.settings.advancedMode) diagnostics.report() else null
    fun dismissResult() { mutableState.update { it.copy(result = null) } }
    fun consumeMessage() { mutableState.update { it.copy(message = null) } }
    fun message(value: String) { mutableState.update { it.copy(message = value) } }

    fun removePackage(id: String) {
        if (busy) return
        val pkg = prepared.remove(id) ?: return
        pendingData.remove(id); packageUiCache.remove(id)
        scope.launch { withContext(Dispatchers.IO) { dataJournal.remove(id); importer.cleanup(pkg) }; updatePackages() }
    }

    fun movePackage(id: String, direction: Int) {
        if (busy || direction !in listOf(-1, 1)) return
        val list = prepared.values.toMutableList(); val index = list.indexOfFirst { it.id == id }
        if (index < 0 || index + direction !in list.indices) return
        java.util.Collections.swap(list, index, index + direction)
        prepared.clear(); list.forEach { prepared[it.id] = it }
        scope.launch { updatePackages() }
    }

    fun clearHistory() { history.clear(); mutableState.update { it.copy(history = emptyList()) } }
    fun clearCache() {
        if (busy) { message("작업이 끝나면 임시 파일을 비울 수 있어요."); return }
        runTask(onFinished = {}) {
            mutableState.update { it.copy(progress = UiProgress("임시 파일을 비우고 있어요", cancellable = false)) }
            withContext(Dispatchers.IO) { importer.clearCache(); dataJournal.clear() }
            prepared.clear(); pendingData.clear(); packageUiCache.clear()
            updatePackages(); message("임시 파일을 비웠어요.")
        }
    }

    private suspend fun updatePackages() {
        val revision = ++packageUiRevision
        val snapshot = prepared.values.toList()
        val pendingSnapshot = pendingData.toSet()
        val packages = snapshot.map { pkg ->
            val cached = packageUiCache[pkg.id] ?: withContext(Dispatchers.Default) {
                UiPackage(pkg.id, pkg.label, pkg.packageName, pkg.versionName, pkg.totalBytes,
                    splitCount = pkg.parts.size, minSdk = pkg.minSdk, targetSdk = pkg.targetSdk,
                    permissions = pkg.permissions, certificateSha256 = pkg.signerSha256.joinToString("\n"), warnings = pkg.warnings,
                    icon = runCatching { pkg.icon?.toBitmap(96, 96) }.getOrNull(), obbCount = pkg.obbParts.size, obbBytes = pkg.obbBytes,
                    analysis = pkg.analysis)
            }.also { packageUiCache[pkg.id] = it }
            cached.copy(pendingData = pkg.id in pendingSnapshot)
        }
        val bytes = withContext(Dispatchers.IO) { importer.cacheBytes() }
        if (revision == packageUiRevision && snapshot.map { it.id } == prepared.keys.toList())
            mutableState.update { it.copy(packages = packages, cacheBytes = bytes) }
    }

    private fun addHistory(pkg: PreparedPackage, engine: UiEngine, outcome: NativeOutcome) {
        val entry = UiHistory(UUID.randomUUID().toString(), pkg.label, pkg.packageName, pkg.versionName, System.currentTimeMillis(), outcome.success, engine, outcome.detail, partial = outcome.partial)
        mutableState.update { it.copy(history = history.add(entry)) }
    }

    private fun readable(error: Throwable): String = when (error) {
        is TimeoutCancellationException -> "처리 시간이 길어졌어요. 설치 기록과 Android의 설치 상태를 확인해 주세요."
        else -> InstallErrors.describe(error.message ?: "알 수 없는 오류가 발생했어요.")
    }
    private fun updateProgress(title: String, detail: String = "", fraction: Float? = null, cancellable: Boolean = true) {
        mutableState.update { it.copy(progress = UiProgress(title, detail, fraction?.coerceIn(0f, 1f), cancellable)) }
    }
    private fun ratio(done: Long, total: Long): Float? = if (total > 0) (done.toDouble() / total).toFloat().coerceIn(0f, 1f) else null
    private data class NativeOutcome(val success: Boolean, val detail: String, val partial: Boolean = false)
}
