package app.streamforge.stream

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri

/**
 * Owns one hardware decoder on its own thread and plays the clip in real time.
 * The scene compositor only reads the newest published frame, so decode speed
 * is independent of how often the overlay is redrawn.
 */
internal class HardwareVideoPlayer(
    private val context: Context,
    private val uri: Uri,
    @Volatile var loop: Boolean,
    private val onInfo: (durationMs: Long, fps: Int) -> Unit,
    private val onFrame: (Bitmap) -> Unit,
    private val onFailed: () -> Unit
) {
    @Volatile private var running = true
    private val thread = Thread({ run() }, "castdoo-hw-video").apply { isDaemon = true }

    fun start() = thread.start()

    private fun run() {
        var decoder: HardwareVideoFrameDecoder? = null
        try {
            decoder = HardwareVideoFrameDecoder(context, uri)
            onInfo(decoder.durationMs, decoder.frameRate)
            decoder.runPaced({ running }, { loop }, onFrame)
        } catch (_: InterruptedException) {
            // Closed while sleeping on the frame clock.
        } catch (_: Exception) {
            if (running) onFailed()
        } finally {
            runCatching { decoder?.close() }
        }
    }

    fun close() {
        running = false
        thread.interrupt()
    }
}
