package dev.junseo.oneinstall.adb

import android.content.Context
import android.os.Build
import android.os.SystemClock
import io.github.muntashirakon.adb.AdbConnection
import io.github.muntashirakon.adb.AdbPairingRequiredException
import io.github.muntashirakon.adb.PairingConnectionCtx
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.SocketTimeoutException
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Local-only wireless-debugging client. No daemon, tcpip mode, global settings edits or remote host input.
 * All privileged commands are fixed package-installer commands; user file names never enter a shell command.
 */
class LocalAdbEngine(context: Context) {
    private val app = context.applicationContext
    private val prefs = app.getSharedPreferences("local-adb", Context.MODE_PRIVATE)
    private val vault = AdbKeyVault(app)
    private val discovery = LocalAdbDiscovery(app)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val operationMutex = Mutex()
    private val mutableState = MutableStateFlow(AdbState(paired = prefs.getBoolean("paired", false)))
    val state: StateFlow<AdbState> = mutableState.asStateFlow()
    @Volatile private var connection: AdbConnection? = null
    @Volatile private var pairing: PairingConnectionCtx? = null
    @Volatile private var operation: Job? = null
    @Volatile private var closed = false
    private var idleJob: Job? = null

    /** Keep the pairing-code dialog visible while this searches (notification reply is supported by the app). */
    suspend fun discoverPairing(timeoutMs: Long = 12_000L): Int? {
        if (closed || state.value.phase in setOf(AdbPhase.PAIRING, AdbPhase.CONNECTING, AdbPhase.INSTALLING)) return null
        mutableState.update { it.copy(phase = AdbPhase.DISCOVERING, detail = "이 기기의 연결 코드를 찾고 있어요", pairingPort = null) }
        val port = discovery.port(pairing = true, timeoutMs.coerceIn(1_000L, 120_000L))
        mutableState.update { if (it.phase != AdbPhase.DISCOVERING) it else it.copy(
            phase = if (connection?.isConnectionEstablished == true) AdbPhase.READY else AdbPhase.OFFLINE,
            pairingPort = port,
            detail = if (port != null) "설정 화면의 6자리 코드를 입력해 주세요" else "포트를 찾지 못했어요. 설정에 표시된 포트를 직접 입력할 수 있어요",
        ) }
        return port
    }

    suspend fun discoverConnect(timeoutMs: Long = 8_000L): Int? =
        if (closed) null else discovery.port(pairing = false, timeoutMs.coerceIn(1_000L, 30_000L))

    suspend fun pair(port: Int, code: String): Result<Unit> = serialized {
        require(port in 1..65535) { "포트는 1~65535 사이 숫자예요" }
        require(code.matches(Regex("[0-9]{6}"))) { "6자리 숫자 코드를 입력해 주세요" }
        dropConnection()
        mutableState.update { it.copy(phase = AdbPhase.PAIRING, detail = "이 기기와 연결 정보를 교환하고 있어요", pairingPort = port) }
        val identity = vault.identity()
        val context = PairingConnectionCtx(LOCALHOST, port, code.toByteArray(Charsets.UTF_8),
            identity.privateKey, identity.certificate, "OneInstall")
        pairing = context
        try { runInterruptible { context.start() } }
        finally { pairing = null; context.close() }
        prefs.edit().putBoolean("paired", true).remove("connectPort").apply()
        mutableState.update { it.copy(phase = AdbPhase.OFFLINE, paired = true, pairingPort = null,
            detail = "기기 등록을 마쳤어요. 무선 디버깅 화면으로 돌아가 연결해 주세요") }
    }

    suspend fun connect(port: Int? = null): Result<Unit> = serialized {
        connectLocked(port)
        scheduleIdle()
    }

    /** Uses one PackageManager session and sequential writes over a reused, authenticated TLS transport. */
    suspend fun install(parts: List<AdbApk>, onProgress: (Long, Long) -> Unit = { _, _ -> }): Result<String> = serialized {
        require(parts.isNotEmpty() && parts.size <= 256) { "설치할 APK를 선택해 주세요" }
        parts.forEach { require(it.file.isFile && it.file.length() > 0L) { "APK 파일이 없거나 비어 있어요" } }
        val total = parts.fold(0L) { sum, apk -> Math.addExact(sum, apk.file.length()) }
        require(total <= 8L * 1024 * 1024 * 1024) { "한 번에 설치할 수 있는 크기는 8GB까지예요" }
        connectLocked(null)
        idleJob?.cancel()
        val adb = connection ?: throw IOException("연결이 끊어졌어요")
        mutableState.update { it.copy(phase = AdbPhase.INSTALLING, detail = "앱을 설치하고 있어요") }
        var session: Int? = null
        var committed = false
        val timedOut = AtomicBoolean(false)
        val deadline = scope.launch {
            delay(10 * 60_000L)
            timedOut.set(true)
            runCatching { adb.close() }
        }
        try {
            val created = command(adb, "cmd package install-create -r --user current -S $total")
            session = parseSessionId(created) ?: throw IOException(explainInstallFailure(created))
            // Persist the exact session we own before streaming, for cleanup after process death.
            prefs.edit().putInt("pendingSession", session).commit()
            var sent = 0L
            var lastProgressAt = 0L
            onProgress(0L, total)
            val buffer = ByteArray(64 * 1024)
            parts.forEachIndexed { index, part ->
                currentCoroutineContext().ensureActive()
                val stream = adb.open("exec:cmd package install-write -S ${part.file.length()} $session part$index.apk -")
                try {
                    val output = stream.openOutputStream()
                    part.file.inputStream().use { input ->
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            val count = input.read(buffer)
                            if (count < 0) break
                            runInterruptible { output.write(buffer, 0, count) }
                            sent += count
                            val now = SystemClock.elapsedRealtime()
                            if (sent == total || now - lastProgressAt >= 100L) {
                                onProgress(sent, total)
                                lastProgressAt = now
                            }
                        }
                    }
                    output.flush()
                    // -S supplies exact EOF length. Do not close output: that closes the ADB stream too early.
                    val response = runInterruptible { readResponse(stream.openInputStream()) }
                    if (!response.trimStart().startsWith("Success")) throw IOException(explainInstallFailure(response))
                } finally { runCatching { stream.close() } }
            }
            currentCoroutineContext().ensureActive()
            mutableState.update { it.copy(detail = "Android에서 앱을 확인하고 있어요") }
            val response = command(adb, "cmd package install-commit $session")
            if (!response.trimStart().startsWith("Success")) throw IOException(explainInstallFailure(response))
            committed = true
            prefs.edit().remove("pendingSession").apply()
            mutableState.update { it.copy(phase = AdbPhase.READY, detail = "설치를 마쳤어요") }
            onProgress(total, total)
            "설치를 마쳤어요"
        } catch (error: Throwable) {
            if (timedOut.get()) throw IOException("설치 응답 시간이 초과됐어요. 연결 상태와 저장 공간을 확인해 주세요", error)
            throw error
        } finally {
            deadline.cancel()
            if (!committed && session != null) {
                withContext(NonCancellable + Dispatchers.IO) {
                    // If disconnected, leave the exact ID for the next successful connection to abandon.
                    if (adb.isConnected && adb.isConnectionEstablished) runCatching {
                        command(adb, "cmd package install-abandon $session")
                        prefs.edit().remove("pendingSession").apply()
                    }
                }
            }
            scheduleIdle()
        }
    }

    /** Interrupts current work and releases discovery, pairing sockets and transport. */
    fun cancel() = disconnect()

    fun disconnect() {
        idleJob?.cancel()
        discovery.stop()
        pairing?.cancel()
        operation?.cancel(CancellationException("사용자가 연결을 종료했어요"))
        val old = connection
        connection = null
        scope.launch { runCatching { old?.close() } }
        mutableState.update { it.copy(phase = AdbPhase.OFFLINE, detail = "필요할 때 다시 연결해요", pairingPort = null, connectPort = null) }
    }

    /** Clears the app's key; revocation of the registered device itself remains in Android Settings. */
    fun forget() {
        disconnect()
        scope.launch {
            operationMutex.withLock {
                // Preserve a pending session ID so it can be abandoned after registering again.
                val pending = prefs.getInt("pendingSession", -1)
                prefs.edit().clear().apply()
                if (pending >= 0) prefs.edit().putInt("pendingSession", pending).apply()
                vault.clear()
                mutableState.value = AdbState(detail = "연결 정보를 지웠어요. 다시 등록해 주세요")
            }
        }
    }

    fun close() {
        closed = true
        disconnect()
        scope.launch { operationMutex.withLock { dropConnection() }; scope.cancel() }
    }

    private suspend fun connectLocked(explicitPort: Int?) {
        if (connection?.let { it.isConnected && it.isConnectionEstablished && it.isTls } == true) return
        mutableState.update { it.copy(phase = AdbPhase.CONNECTING, detail = "이 기기에 연결하고 있어요") }
        explicitPort?.let { require(it in 1..65535) { "올바른 연결 포트를 입력해 주세요" } }
        val cached = prefs.getInt("connectPort", -1).takeIf { it in 1..65535 }
        var lastError: Throwable? = null
        val candidates = linkedSetOf<Int>()
        explicitPort?.let { candidates.add(it) } ?: cached?.let { candidates.add(it) }
        for (candidate in candidates) {
            try { openConnection(candidate); return }
            catch (cancel: CancellationException) { throw cancel }
            catch (failure: Exception) { lastError = failure; dropConnection() }
        }
        if (explicitPort == null) {
            val found = discovery.port(pairing = false, timeoutMs = 8_000L)
            if (found != null && found !in candidates) {
                try { openConnection(found); return }
                catch (cancel: CancellationException) { throw cancel }
                catch (failure: Exception) { lastError = failure; dropConnection() }
            }
        }
        throw IOException(if (lastError is AdbPairingRequiredException) "기기 등록이 만료됐어요. 6자리 코드로 다시 등록해 주세요"
            else "무선 디버깅이 켜져 있는지 확인해 주세요. 자동으로 찾지 못하면 설정의 연결 포트를 입력해 주세요", lastError)
    }

    private suspend fun openConnection(port: Int) {
        currentCoroutineContext().ensureActive()
        val identity = vault.identity()
        val adb = runInterruptible {
            AdbConnection.Builder(LOCALHOST, port).setApi(Build.VERSION.SDK_INT)
                .setDeviceName("OneInstall").setPrivateKey(identity.privateKey).setCertificate(identity.certificate).build().also { connection = it }
        }
        val ready = runInterruptible { adb.connect(5_000, TimeUnit.MILLISECONDS, true) }
        if (!ready || !adb.isTls) throw IOException("인증된 무선 디버깅 연결을 확인할 수 없어요")
        currentCoroutineContext().ensureActive()
        prefs.edit().putInt("connectPort", port).putBoolean("paired", true).apply()
        // Cleanup only our explicitly recorded failed/stale session; never enumerate or touch other installers.
        val pending = prefs.getInt("pendingSession", -1)
        if (pending >= 0) {
            runCatching { command(adb, "cmd package install-abandon $pending") }
                .onSuccess { prefs.edit().remove("pendingSession").apply() }
        }
        mutableState.update { it.copy(phase = AdbPhase.READY, detail = "연결됐어요", connectPort = port, paired = true) }
    }

    private suspend fun command(adb: AdbConnection, command: String): String = runInterruptible {
        adb.open("exec:$command").use { stream -> readResponse(stream.openInputStream()) }
    }

    private fun readResponse(input: java.io.InputStream): String {
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(4096)
        while (true) {
            val n = input.read(buffer)
            if (n < 0) break
            if (output.size() + n > 65_536) throw IOException("설치 응답이 예상보다 길어요")
            output.write(buffer, 0, n)
        }
        return output.toString(Charsets.UTF_8.name()).trim()
    }

    private suspend fun <T> serialized(block: suspend () -> T): Result<T> = withContext(Dispatchers.IO) {
        operationMutex.withLock {
            if (closed) return@withLock Result.failure(IOException("연결 관리자가 종료됐어요"))
            operation = currentCoroutineContext()[Job]
            discovery.stop()
            idleJob?.cancel()
            try { Result.success(block()) }
            catch (cancel: CancellationException) {
                dropConnection()
                mutableState.update { it.copy(phase = AdbPhase.OFFLINE, detail = "작업을 취소했어요") }
                throw cancel
            } catch (error: Exception) {
                val message = when (error) {
                    is SocketTimeoutException -> "연결 시간이 초과됐어요. 코드와 포트를 다시 확인해 주세요"
                    else -> if (state.value.phase == AdbPhase.PAIRING)
                        "연결 코드를 확인하지 못했어요. 설정의 페어링 창을 연 채 새 6자리 코드와 페어링 포트로 다시 시도해 주세요"
                    else error.message ?: "연결하지 못했어요. 무선 디버깅 설정을 확인해 주세요"
                }
                mutableState.update { it.copy(phase = AdbPhase.ERROR, detail = message) }
                scheduleIdle()
                Result.failure(IOException(message, error))
            } finally { operation = null }
        }
    }

    private fun dropConnection() {
        val old = connection; connection = null
        runCatching { old?.close() }
    }

    private fun scheduleIdle() {
        idleJob?.cancel()
        if (connection == null || closed) return
        idleJob = scope.launch {
            delay(30_000L)
            operationMutex.withLock {
                dropConnection()
                mutableState.update { it.copy(phase = AdbPhase.OFFLINE, detail = "필요할 때 다시 연결해요", connectPort = null) }
            }
        }
    }

    companion object {
        private const val LOCALHOST = "127.0.0.1"
        internal fun parseSessionId(output: String): Int? =
            Regex("Success: created install session \\[(\\d+)\\]").find(output)?.groupValues?.get(1)?.toIntOrNull()

        fun explainInstallFailure(raw: String): String {
            val message = raw.trim().take(1800)
            val hint = when {
                "INSTALL_FAILED_UPDATE_INCOMPATIBLE" in raw || "INSTALL_PARSE_FAILED_INCONSISTENT_CERTIFICATES" in raw ->
                    "기존 앱과 서명이 달라요. 같은 개발자가 서명한 업데이트인지 확인해 주세요."
                "INSTALL_FAILED_VERSION_DOWNGRADE" in raw -> "설치된 앱보다 이전 버전이에요. 더 최신 APK를 선택해 주세요."
                "INSTALL_FAILED_INSUFFICIENT_STORAGE" in raw -> "저장 공간이 부족해요. 공간을 확보한 뒤 다시 시도해 주세요."
                "INSTALL_FAILED_NO_MATCHING_ABIS" in raw -> "이 기기의 CPU를 지원하지 않는 APK예요."
                "INSTALL_FAILED_MISSING_SPLIT" in raw -> "함께 설치해야 할 분할 APK가 빠졌어요. 전체 묶음을 선택해 주세요."
                "INSTALL_FAILED_OLDER_SDK" in raw -> "이 APK에는 더 최신 Android가 필요해요."
                "INSTALL_FAILED_USER_RESTRICTED" in raw || "VERIFICATION" in raw || "blocked" in raw.lowercase() ->
                    "Android의 설치 정책에서 차단했어요. 표시된 시스템 안내를 확인해 주세요."
                else -> "Android에서 설치를 완료하지 못했어요."
            }
            return if (message.isBlank()) hint else "$hint\n$message"
        }
    }
}
