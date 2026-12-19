package app.streamforge.stream

import android.content.Context
import android.net.Uri
import java.io.BufferedWriter
import java.io.OutputStreamWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Temporary primary-owner-only diagnostics. Never records stream keys, tokens,
 * message bodies, captured pixels, or other private content.
 */
object CastDooDebugLog {
    private const val PREFS = "castdoo_debug_log"
    private const val FILE_NAME = "castdoo-debug.log"
    private const val MAX_BYTES = 20L * 1024L * 1024L
    private val lock = Any()
    private val formatter = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSSZ", Locale.US)

    private fun allowed(context: Context): Boolean =
        runCatching { app.streamforge.ui.castDooIsPrimaryOwner(context) }.getOrDefault(false)

    private fun logFile(context: Context) = java.io.File(context.filesDir, FILE_NAME)

    fun event(context: Context, name: String, details: String = "") {
        if (!allowed(context)) return
        synchronized(lock) {
            runCatching {
                val file = logFile(context)
                if (file.exists() && file.length() > MAX_BYTES) {
                    val previous = java.io.File(context.filesDir, "castdoo-debug-previous.log")
                    if (previous.exists()) previous.delete()
                    file.renameTo(previous)
                }
                file.appendText(
                    "${formatter.format(Date())} | event=${safe(name)} | thread=${Thread.currentThread().name} | ${details.replace('\n', ' ').take(6000)}\n",
                    Charsets.UTF_8
                )
            }
        }
    }

    fun error(context: Context, name: String, error: Throwable, details: String = "") {
        if (!allowed(context)) return
        val trace = error.stackTraceToString().take(12000)
        event(context, "ERROR:$name", "$details | type=${error.javaClass.name} | message=${safe(error.message.orEmpty())} | stack=$trace")
    }

    fun mark(context: Context, mark: String, snapshot: String) {
        event(context, "OWNER_MARK_$mark", snapshot)
    }

    fun export(context: Context, uri: Uri): Boolean {
        if (!allowed(context)) return false
        return runCatching {
            synchronized(lock) {
                context.contentResolver.openOutputStream(uri, "wt")?.bufferedWriter(Charsets.UTF_8)?.use { out ->
                    out.write("CastDoo diagnostic export\n")
                    out.write("Exported: ${formatter.format(Date())}\n")
                    out.write("Account: mranit66@gmail.com\n")
                    out.write("Sensitive stream keys, auth tokens and user content are intentionally excluded.\n\n")
                    val current = logFile(context)
                    val previous = java.io.File(context.filesDir, "castdoo-debug-previous.log")
                    if (previous.exists()) previous.forEachLine(Charsets.UTF_8) { out.append(it).append('\n') }
                    if (current.exists()) current.forEachLine(Charsets.UTF_8) { out.append(it).append('\n') }
                } ?: throw IllegalStateException("Could not create the log export")
            }
            true
        }.getOrDefault(false)
    }

    private fun safe(value: String): String = value.replace('\n', ' ').replace('\r', ' ').take(1000)
}
