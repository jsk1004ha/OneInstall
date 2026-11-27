package dev.junseo.oneinstall.packages

import android.content.Context
import android.content.IntentSender
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.os.Build
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/** A commit only queues the install. Success must come from the supplied status receiver. */
class NativePackageInstaller(context: Context) {
    private val app = context.applicationContext
    private val installer get() = app.packageManager.packageInstaller

    suspend fun prepare(prepared: PreparedPackage, onProgress: (Float) -> Unit = {}): Int = withContext(Dispatchers.IO) {
        val progress = ProgressReporter(onProgress)
        progress.report(0f)
        check(prepared.parts.isNotEmpty()) { "설치할 APK가 없어요." }
        if (!app.packageManager.canRequestPackageInstalls())
            throw SecurityException("이 앱의 ‘알 수 없는 앱 설치’를 먼저 허용해 주세요.")
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(prepared.packageName)
            setAppLabel(prepared.label)
            setSize(prepared.totalBytes)
            setInstallReason(PackageManager.INSTALL_REASON_USER)
            if (Build.VERSION.SDK_INT >= 31) setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_REQUIRED)
            if (Build.VERSION.SDK_INT >= 33) setPackageSource(PackageInstaller.PACKAGE_SOURCE_LOCAL_FILE)
        }
        val sessionId = installer.createSession(params)
        try {
            val job = currentCoroutineContext()
            installer.openSession(sessionId).use { session ->
                var written = 0L
                val total = prepared.totalBytes.coerceAtLeast(1)
                for ((index, part) in prepared.parts.withIndex()) {
                    job.ensureActive()
                    if (part.file.length() != part.size) throw PackageImportException("준비된 APK 크기가 달라졌어요. 파일을 다시 선택해 주세요.")
                    val entryName = if (part.splitName == null) "base.apk" else "split_$index.apk"
                    val before = written
                    session.openWrite(entryName, 0, part.size).use { output ->
                        part.file.inputStream().use { input ->
                            written += ArchivePolicy.copyBounded(input, output, part.size, { job.ensureActive() }) { count ->
                                progress.report((before + count).toFloat() / total)
                            }
                        }
                        session.fsync(output)
                    }
                }
                session.setStagingProgress(1f)
            }
            progress.report(1f)
            sessionId
        } catch (error: Throwable) {
            runCatching { installer.abandonSession(sessionId) }
            throw error
        }
    }

    fun commit(sessionId: Int, statusReceiver: IntentSender) {
        try {
            installer.openSession(sessionId).use { it.commit(statusReceiver) }
        } catch (error: Throwable) {
            runCatching { installer.abandonSession(sessionId) }
            throw error
        }
    }

    fun abandon(sessionId: Int) { runCatching { installer.abandonSession(sessionId) } }
}
