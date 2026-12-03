package dev.junseo.oneinstall

import android.content.Context
import android.os.Build
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

internal object DiagnosticSanitizer {
    fun clean(raw: String): String = raw
        .replace(Regex("-----BEGIN [^-]*PRIVATE KEY-----[\\s\\S]*?-----END [^-]*PRIVATE KEY-----"), "[private key removed]")
        .replace(Regex("(?i)(password|passphrase|token|secret|pairing[_ -]?code|페어링\\s*코드)\\s*[:=]\\s*[^\\s,;]+"), "$1=[redacted]")
        .replace(Regex("(?:content|file)://[^\\s\\]\"]+"), "[file URI]")
        .replace(Regex("(?:/storage/|/sdcard/|/data/(?:user|data)/)[^\\s\\]\"]+"), "[local path]")
        .take(6000)
}

/** Local diagnostic events only; never reads logcat, other apps, code input, or keys. */
internal class DiagnosticStore(context: Context) {
    private val prefs = context.getSharedPreferences("diagnostics", Context.MODE_PRIVATE)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(1))
    private val lines = ArrayDeque<String>()
    private val mutableText = MutableStateFlow(prefs.getString("events", "").orEmpty().takeLast(MAX_CHARS))
    val text = mutableText.asStateFlow()

    init { mutableText.value.lineSequence().filter(String::isNotBlank).take(MAX_LINES).forEach(lines::addLast) }

    fun record(event: String, detail: String = "", error: Throwable? = null) {
        val time = SimpleDateFormat("MM-dd HH:mm:ss", Locale.ROOT).format(Date())
        val raw = "$time [$event] $detail" + (error?.let { "\n${it.stackTraceToString()}" } ?: "")
        val safe = DiagnosticSanitizer.clean(raw)
        scope.launch {
            safe.lineSequence().forEach(lines::addLast)
            while (lines.size > MAX_LINES) lines.removeFirst()
            var result = lines.joinToString("\n")
            while (result.length > MAX_CHARS && lines.size > 1) { lines.removeFirst(); result = lines.joinToString("\n") }
            mutableText.value = result
            prefs.edit().putString("events", result).apply()
        }
    }

    fun clear() = scope.launch {
        lines.clear(); mutableText.value = ""; prefs.edit().remove("events").apply()
    }

    fun report(): String = buildString {
        appendLine("OneInstall ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
        appendLine("Android API ${Build.VERSION.SDK_INT}; ${Build.MANUFACTURER} ${Build.MODEL}")
        appendLine("ABI: ${Build.SUPPORTED_ABIS.joinToString()}")
        appendLine("기기 내부 설치 기록입니다. 파일 경로와 인증 정보는 기록하지 않아요.")
        appendLine()
        append(mutableText.value.ifBlank { "기록된 오류나 작업이 없어요." })
    }

    companion object { private const val MAX_LINES = 400; private const val MAX_CHARS = 96 * 1024 }
}
