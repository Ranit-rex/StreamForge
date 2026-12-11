package app.streamforge

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.app.ActivityManager
import android.os.Build
import android.os.Process
import android.util.Log
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Small private on-device diagnostic trail for startup and Party room failures.
 * Never records room tokens, auth tokens, email addresses, or request payloads.
 */
object CrashDiagnostics {
    private const val TAG = "CastDooDiagnostics"
    private const val FILE_NAME = "castdoo-diagnostics.log"
    private const val MAX_BYTES = 512 * 1024
    private val lock = Any()
    @Volatile private var installed = false

    fun install(context: Context) {
        if (installed) return
        synchronized(lock) {
            if (installed) return
            val app = context.applicationContext
            record(app, "APP", "crash_handler_installed sdk=" + Build.VERSION.SDK_INT + " device=" + Build.MANUFACTURER + "/" + Build.MODEL)
            capturePreviousExitReasons(app)
            val previous = Thread.getDefaultUncaughtExceptionHandler()
            Thread.setDefaultUncaughtExceptionHandler { thread, error ->
                record(app, "FATAL", "uncaught thread=" + thread.name, error)
                try { previous?.uncaughtException(thread, error) } catch (_: Throwable) { }
            }
            installed = true
        }
    }

    private fun capturePreviousExitReasons(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
        runCatching {
            val activityManager = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
            val exits = activityManager.getHistoricalProcessExitReasons(context.packageName, 0, 8)
            exits.forEach { exit ->
                val reason = when (exit.reason) {
                    1 -> "EXIT_SELF"
                    2 -> "SIGNALED"
                    3 -> "LOW_MEMORY"
                    4 -> "CRASH"
                    5 -> "CRASH_NATIVE"
                    6 -> "ANR"
                    7 -> "INITIALIZATION_FAILURE"
                    8 -> "PERMISSION_CHANGE"
                    9 -> "EXCESSIVE_RESOURCE_USAGE"
                    10 -> "USER_REQUESTED"
                    11 -> "USER_STOPPED"
                    12 -> "DEPENDENCY_DIED"
                    13 -> "OTHER"
                    else -> "UNKNOWN_" + exit.reason
                }
                record(context, "PREVIOUS_PROCESS_EXIT", "reason=$reason status=${exit.status} importance=${exit.importance} timestamp=${exit.timestamp} description=" + (exit.description ?: "none").take(1200))
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    val trace = runCatching { exit.traceInputStream?.use { it.readBytes().take(48_000).toByteArray() } }.getOrNull()
                    if (trace != null && trace.isNotEmpty()) {
                        val printable = trace.toString(Charsets.UTF_8).filter { it.code in 9..13 || it >= ' ' }
                        record(context, "PREVIOUS_PROCESS_TRACE", printable.take(12_000).ifBlank { "trace_bytes=${trace.size} binary_or_nontext_trace" })
                    }
                }
            }
        }.onFailure { record(context, "EXIT_REASON_CAPTURE_FAILED", it.javaClass.simpleName + ": " + (it.message ?: "")) }
    }

    fun event(context: Context, stage: String, detail: String = "") {
        record(context.applicationContext, stage, detail)
    }

    fun failure(context: Context, stage: String, error: Throwable) {
        record(context.applicationContext, stage, error.javaClass.name + ": " + (error.message ?: "no message"), error)
    }

    /**
     * Builds a shareable report from the app's private log and Android's historical
     * process-exit records. On Android 12+, native crash tombstones may be available
     * as protobuf bytes; export them as Base64 so the report remains lossless.
     */
    fun buildExportReport(context: Context): String {
        val app = context.applicationContext
        val out = StringBuilder()
        out.appendLine("CastDoo diagnostic export")
        out.appendLine("created_at=" + SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSSZ", Locale.US).format(Date()))
        out.appendLine("package=" + app.packageName)
        out.appendLine("version=" + runCatching {
            val info = app.packageManager.getPackageInfo(app.packageName, 0)
            val code = if (Build.VERSION.SDK_INT >= 28) info.longVersionCode else {
                @Suppress("DEPRECATION")
                info.versionCode.toLong()
            }
            info.versionName + " (" + code + ")"
        }.getOrDefault("unknown"))
        out.appendLine("device=" + Build.MANUFACTURER + "/" + Build.MODEL + " android_sdk=" + Build.VERSION.SDK_INT)
        out.appendLine()
        out.appendLine("=== APP DIAGNOSTIC LOG ===")
        val logFile = File(app.filesDir, FILE_NAME)
        out.appendLine(if (logFile.exists()) logFile.readText().takeLast(MAX_BYTES).ifBlank { "Log file is empty." } else "No app log file found.")
        out.appendLine()
        out.appendLine("=== ANDROID HISTORICAL PROCESS EXITS ===")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            runCatching {
                val manager = app.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
                val exits = manager.getHistoricalProcessExitReasons(app.packageName, 0, 12)
                if (exits.isEmpty()) out.appendLine("No historical process exit records available.")
                exits.forEachIndexed { index, exit ->
                    out.appendLine("-- exit #${index + 1} --")
                    out.appendLine("reason=${exit.reason} status=${exit.status} importance=${exit.importance}")
                    out.appendLine("timestamp=${exit.timestamp} pid=${exit.pid} process=${exit.processName}")
                    out.appendLine("description=${exit.description ?: "none"}")
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        val trace = runCatching { exit.traceInputStream?.use { it.readBytes().take(262144).toByteArray() } }.getOrNull()
                        if (trace != null && trace.isNotEmpty()) {
                            out.appendLine("native_or_anr_trace_encoding=base64")
                            out.appendLine("native_or_anr_trace_bytes=${trace.size}")
                            out.appendLine(android.util.Base64.encodeToString(trace, android.util.Base64.NO_WRAP))
                        } else {
                            out.appendLine("trace=not_available_from_android")
                        }
                    }
                }
            }.onFailure { out.appendLine("exit_history_error=${it.javaClass.simpleName}: ${it.message ?: "unknown"}") }
        } else {
            out.appendLine("Historical process-exit diagnostics require Android 11 or newer.")
        }
        out.appendLine()
        out.appendLine("Privacy: this export is generated locally. Review it before sharing; diagnostic log entries may contain device or technical metadata.")
        return out.toString()
    }

    fun copyToClipboard(context: Context) {
        val text = synchronized(lock) {
            val file = File(context.applicationContext.filesDir, FILE_NAME)
            if (file.exists()) file.readText().takeLast(120_000) else "No CastDoo diagnostics recorded yet."
        }
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("CastDoo diagnostics", text))
        event(context, "DIAGNOSTICS_COPIED", "bytes=" + text.length)
    }

    private fun record(context: Context, stage: String, detail: String, error: Throwable? = null) {
        val timestamp = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSSZ", Locale.US).format(Date())
        val safeDetail = detail.replace(Regex("(?i)(token|authorization|password|secret)=?[^\\s,;]+"), "$1=[redacted]")
        val stack = error?.stackTraceToString()?.take(18_000).orEmpty()
        val line = "$timestamp pid=${Process.myPid()} stage=$stage $safeDetail" +
            if (stack.isNotBlank()) "\n$stack" else ""
        Log.e(TAG, line)
        synchronized(lock) {
            runCatching {
                val file = File(context.filesDir, FILE_NAME)
                if (file.exists() && file.length() > MAX_BYTES) {
                    val old = file.readText().takeLast(MAX_BYTES / 2)
                    file.writeText(old)
                }
                file.appendText(line + "\n\n")
            }
        }
    }
}
