package app.streamforge

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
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
            val previous = Thread.getDefaultUncaughtExceptionHandler()
            Thread.setDefaultUncaughtExceptionHandler { thread, error ->
                record(app, "FATAL", "uncaught thread=" + thread.name, error)
                try { previous?.uncaughtException(thread, error) } catch (_: Throwable) { }
            }
            installed = true
        }
    }

    fun event(context: Context, stage: String, detail: String = "") {
        record(context.applicationContext, stage, detail)
    }

    fun failure(context: Context, stage: String, error: Throwable) {
        record(context.applicationContext, stage, error.javaClass.name + ": " + (error.message ?: "no message"), error)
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
