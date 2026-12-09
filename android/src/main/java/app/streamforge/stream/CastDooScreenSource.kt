package app.streamforge.stream

import android.content.Context
import android.graphics.SurfaceTexture
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.projection.MediaProjection
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.view.Surface
import com.pedro.encoder.input.sources.MediaProjectionHandler
import com.pedro.encoder.input.sources.OrientationConfig
import com.pedro.encoder.input.sources.OrientationForced
import com.pedro.encoder.input.sources.video.VideoSource
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * MediaProjection source that keeps the VirtualDisplay and its SurfaceTexture
 * buffer in sync when the selected app changes orientation or window size.
 */
class CastDooScreenSource(
    context: Context,
    private val projection: MediaProjection,
    initialWidth: Int,
    initialHeight: Int,
    private val onCaptureResize: (Int, Int) -> Unit
) : VideoSource() {

    private val densityDpi = context.resources.displayMetrics.densityDpi
    private val resizeLock = Any()
    @Volatile private var captureWidth = even(initialWidth)
    @Volatile private var captureHeight = even(initialHeight)
    private var virtualDisplay: VirtualDisplay? = null
    private var outputSurface: Surface? = null
    private var callbackThread: HandlerThread? = null
    private val initialResize = CountDownLatch(1)

    init {
        MediaProjectionHandler.mediaProjection = projection
    }

    private val projectionCallback = object : MediaProjection.Callback() {
        override fun onCapturedContentResize(width: Int, height: Int) {
            if (width <= 0 || height <= 0) return
            resizeCapture(width, height)
            onCaptureResize(captureWidth, captureHeight)
            initialResize.countDown()
        }
    }

    override fun create(width: Int, height: Int, fps: Int, rotation: Int): Boolean {
        if (width % 2 != 0 || height % 2 != 0) {
            throw IllegalArgumentException("Video width and height must be divisible by 2")
        }
        return true
    }

    override fun start(surfaceTexture: SurfaceTexture) {
        this.surfaceTexture = surfaceTexture
        if (isRunning()) return

        surfaceTexture.setDefaultBufferSize(captureWidth, captureHeight)
        val surface = Surface(surfaceTexture)
        val existingDisplay = virtualDisplay
        if (existingDisplay != null) {
            // Reattach to the existing projection display. Android 14+ does not
            // allow creating a second VirtualDisplay from the same projection token.
            synchronized(resizeLock) {
                existingDisplay.resize(captureWidth, captureHeight, densityDpi)
                existingDisplay.setSurface(surface)
                outputSurface = surface
            }
            return
        }

        val thread = HandlerThread("CastDooScreenCapture").apply { start() }
        val handler = Handler(thread.looper)
        callbackThread = thread
        try {
            projection.registerCallback(projectionCallback, handler)
            val display = projection.createVirtualDisplay(
                "CastDooScreenCapture",
                captureWidth,
                captureHeight,
                densityDpi,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                surface,
                null,
                handler
            ) ?: throw IllegalStateException("Could not create screen capture display")

            synchronized(resizeLock) {
                virtualDisplay = display
                outputSurface = surface
                virtualDisplay?.resize(captureWidth, captureHeight, densityDpi)
            }

            // The callback is delivered on its own thread. Wait briefly for the
            // selected app's true dimensions before the first encoder frames.
            if (Build.VERSION.SDK_INT >= 34) {
                initialResize.await(450L, TimeUnit.MILLISECONDS)
            }
        } catch (error: Exception) {
            runCatching { projection.unregisterCallback(projectionCallback) }
            runCatching { surface.release() }
            thread.quitSafely()
            callbackThread = null
            throw error
        }
    }

    fun resizeCapture(width: Int, height: Int) {
        if (width <= 0 || height <= 0) return
        val nextWidth = even(width)
        val nextHeight = even(height)
        synchronized(resizeLock) {
            captureWidth = nextWidth
            captureHeight = nextHeight
            // Android requires resizing both the VirtualDisplay and producer buffer.
            runCatching { surfaceTexture?.setDefaultBufferSize(nextWidth, nextHeight) }
            runCatching { virtualDisplay?.resize(nextWidth, nextHeight, densityDpi) }
        }
    }

    override fun stop() {
        // Keep this projection's single VirtualDisplay alive but detach its
        // GL surface. A later preview/recording reuses it instead of creating
        // a forbidden second display with the same Android 14+ token.
        synchronized(resizeLock) {
            runCatching { virtualDisplay?.setSurface(null) }
            runCatching { outputSurface?.release() }
            outputSurface = null
        }
    }

    override fun release() {
        synchronized(resizeLock) {
            runCatching { virtualDisplay?.release() }
            virtualDisplay = null
            runCatching { outputSurface?.release() }
            outputSurface = null
        }
        runCatching { projection.unregisterCallback(projectionCallback) }
        callbackThread?.quitSafely()
        callbackThread = null
    }

    override fun isRunning(): Boolean = virtualDisplay != null && outputSurface != null

    override fun getOrientationConfig(): OrientationConfig {
        val isPortrait = (rotation == 90 || rotation == 270) != (height > width)
        return OrientationConfig(
            cameraOrientation = 0,
            isPortrait = isPortrait,
            forced = OrientationForced.NONE
        )
    }

    private fun even(value: Int): Int = value.coerceAtLeast(2) and 1.inv()
}
