package dev.junseo.oneinstall

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.RemoteInput
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import dev.junseo.oneinstall.adb.AdbPhase
import dev.junseo.oneinstall.ui.UiEngine
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/** Visible only while importing, installing, reconnecting, or the short pairing flow is open. */
class InstallWorkService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val controller get() = (application as OneInstallApplication).controller
    private var pairingJob: Job? = null
    private var notificationJob: Job? = null
    private var generation = 0
    private var foregroundStarted = false

    override fun onCreate() {
        super.onCreate()
        ensureChannel(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent == null) { stopSelf(startId); return START_NOT_STICKY }
        if (intent.action == CANCEL) {
            generation++; pairingJob?.cancel(); controller.cancel(); stopForeground(STOP_FOREGROUND_REMOVE); stopSelf()
            return START_NOT_STICKY
        }
        if (controller.busy) {
            controller.message("진행 중인 작업이 끝나면 다시 시도해 주세요.")
            if (!foregroundStarted) stopSelfResult(startId)
            return START_NOT_STICKY
        }
        val currentGeneration = ++generation
        pairingJob?.cancel(); pairingJob = null; notificationJob?.cancel()
        val pairingFlow = intent.action == START_PAIRING || intent.action == PAIR || intent.action == CONNECT
        val serviceType = if (pairingFlow) ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
            else ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
        ServiceCompat.startForeground(this, WORK_NOTIFICATION, baseNotification(this, "준비하고 있어요", "잠시만 기다려 주세요.").build(), serviceType)
        foregroundStarted = true
        when (intent.action) {
            START_PAIRING -> {
                notificationJob = scope.launch {
                    controller.adb.state.map { it.pairingPort }.distinctUntilChanged().collectLatest { port -> showPairing(port) }
                }
                pairingJob = scope.launch {
                    try {
                        showPairing(null)
                        controller.discoverPairing(90_000)
                        delay(90_000)
                        controller.message("연결 코드 입력 시간이 끝났어요. 연결 화면에서 다시 시작할 수 있어요.")
                    } finally {
                        if (generation == currentGeneration) {
                            notificationJob?.cancel()
                            stopForeground(STOP_FOREGROUND_REMOVE)
                            stopSelf()
                        }
                    }
                }
            }
            PAIR -> {
                pairingJob?.cancel(); pairingJob = null; notificationJob?.cancel()
                val code = RemoteInput.getResultsFromIntent(intent)?.getCharSequence(REPLY_KEY)?.toString()
                    ?: intent.getStringExtra("code").orEmpty()
                val port = intent.getIntExtra("port", 0).takeIf { it in 1..65535 }
                runWork(startId) { controller.pair(port, code) }
            }
            CONNECT -> {
                pairingJob?.cancel(); pairingJob = null; notificationJob?.cancel()
                val port = intent.getIntExtra("port", 0).takeIf { it in 1..65535 }
                runWork(startId) { controller.connect(port) }
            }
            IMPORT -> {
                @Suppress("DEPRECATION") val uris = if (Build.VERSION.SDK_INT >= 33) intent.getParcelableArrayListExtra("uris", Uri::class.java) else intent.getParcelableArrayListExtra<Uri>("uris")
                runWork(startId) { controller.importFiles(uris.orEmpty()) }
            }
            INSTALL -> runWork(startId) { controller.installSelected() }
            RETRY_DATA -> {
                val packageId = intent.getStringExtra("package_id").orEmpty()
                runWork(startId) { controller.retryData(packageId) }
            }
            else -> { stopForeground(STOP_FOREGROUND_REMOVE); stopSelfResult(startId) }
        }
        return START_NOT_STICKY
    }

    private fun runWork(startId: Int, block: suspend () -> Unit) {
        notificationJob?.cancel()
        notificationJob = scope.launch {
            controller.state.map { state ->
                Triple(state.progress?.title ?: when (state.connection.status.name) {
                    "PAIRING" -> "기기를 등록하고 있어요"
                    "CONNECTING", "DISCOVERING" -> "기기에 연결하고 있어요"
                    else -> "작업하고 있어요"
                }, state.progress?.detail ?: state.connection.detail, state.progress?.fraction)
            }.distinctUntilChanged().collectLatest { (title, text, fraction) ->
                val notification = baseNotification(this@InstallWorkService, title, text)
                if (fraction != null) notification.setProgress(100, (fraction * 100).toInt(), false)
                else notification.setProgress(0, 0, true)
                (getSystemService(NOTIFICATION_SERVICE) as NotificationManager).notify(WORK_NOTIFICATION, notification.build())
                delay(200)
            }
        }
        controller.runTask(onFinished = {
            notificationJob?.cancel()
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }) { block() }
    }

    private fun showPairing(port: Int?) {
        val remoteInput = RemoteInput.Builder(REPLY_KEY).setLabel("6자리 페어링 코드").build()
        val reply = PendingIntent.getService(this, 102, Intent(this, InstallWorkService::class.java).setAction(PAIR), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE)
        val action = NotificationCompat.Action.Builder(R.drawable.ic_notification, "코드 입력", reply)
            .addRemoteInput(remoteInput).setAllowGeneratedReplies(false).build()
        val notification = baseNotification(this, "설정 화면에서 코드를 입력해 주세요", if (port == null) "‘페어링 코드로 기기 페어링’을 열고 아래에서 코드를 입력해요." else "기기를 찾았어요. 설정에 표시된 6자리 코드를 입력해요.")
            .setProgress(0, 0, false).addAction(action)
            .setStyle(NotificationCompat.BigTextStyle().bigText("무선 디버깅 → 페어링 코드로 기기 페어링을 열어 주세요. 화면을 닫지 않고 알림의 ‘코드 입력’에 6자리 숫자를 적으면 연결돼요."))
            .build()
        (getSystemService(NOTIFICATION_SERVICE) as NotificationManager).notify(WORK_NOTIFICATION, notification)
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        controller.cancel(); pairingJob?.cancel(); stopForeground(STOP_FOREGROUND_REMOVE); stopSelf(startId)
    }
    override fun onDestroy() {
        notificationJob?.cancel(); pairingJob?.cancel(); scope.cancel()
        super.onDestroy()
    }
    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val IMPORT = "oneinstall.IMPORT"
        const val INSTALL = "oneinstall.INSTALL"
        const val RETRY_DATA = "oneinstall.RETRY_DATA"
        const val START_PAIRING = "oneinstall.START_PAIRING"
        const val PAIR = "oneinstall.PAIR"
        const val CONNECT = "oneinstall.CONNECT"
        const val CANCEL = "oneinstall.CANCEL"
        const val REPLY_KEY = "pairing_code"
        private const val CHANNEL = "oneinstall_work"
        private const val WORK_NOTIFICATION = 4101

        private fun ensureChannel(context: Context) {
            context.getSystemService(NotificationManager::class.java).createNotificationChannel(
                NotificationChannel(CHANNEL, "설치 및 연결", NotificationManager.IMPORTANCE_LOW).apply { description = "설치 진행 상황과 연결 코드 입력" }
            )
        }

        private fun openApp(context: Context) = PendingIntent.getActivity(context, 101, Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

        private fun baseNotification(context: Context, title: String, body: String) = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification).setContentTitle(title).setContentText(body)
            .setContentIntent(openApp(context)).setOnlyAlertOnce(true).setOngoing(true)
            .setColor(0xFF6D4AFF.toInt()).setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .addAction(0, "취소", PendingIntent.getService(context, 103, Intent(context, InstallWorkService::class.java).setAction(CANCEL), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))

        fun notifyConfirmation(context: Context) {
            ensureChannel(context)
            if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
            runCatching {
                NotificationManagerCompat.from(context).notify(WORK_NOTIFICATION, baseNotification(context, "설치 확인이 필요해요", "눌러서 Android의 설치 확인을 완료해 주세요.").build())
            }
        }

        fun notifyResult(context: Context, success: Boolean, label: String, detail: String) {
            ensureChannel(context)
            if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
            runCatching {
                NotificationManagerCompat.from(context).notify(4102, NotificationCompat.Builder(context, CHANNEL)
                    .setSmallIcon(R.drawable.ic_notification).setContentTitle(if (success) "$label 설치 완료" else "$label 설치 결과")
                    .setContentText(detail).setContentIntent(openApp(context)).setAutoCancel(true).build())
            }
        }
    }
}
