package app.streamforge.stream

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaCodec
import android.media.MediaCodecList
import android.os.Build
import android.os.SystemClock
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import java.nio.ByteBuffer

/**
 * Sequential MediaCodec video decoder for scene overlays.
 *
 * Unlike MediaMetadataRetriever.getFrameAtTime(), this keeps the codec and
 * extractor running between frames. Android selects the platform decoder
 * (hardware decoder where the device exposes one for the source format).
 */
internal class HardwareVideoFrameDecoder(
    context: Context,
    uri: Uri
) : AutoCloseable {
    private val extractor = MediaExtractor()
    private val decoder: MediaCodec
    private val trackIndex: Int
    val durationMs: Long
    val frameRate: Int
    @Volatile var lastFramePresentationTimeUs: Long = -1L
        private set
    private var inputEnded = false
    private var outputEnded = false
    private var closed = false
    private var maxOutWidth = 960f
    private var maxOutHeight = 540f

    init {
        extractor.setDataSource(context, uri, null)
        trackIndex = (0 until extractor.trackCount).firstOrNull { index ->
            extractor.getTrackFormat(index).getString(MediaFormat.KEY_MIME)?.startsWith("video/") == true
        } ?: throw IllegalArgumentException("No video track")
        val format = extractor.getTrackFormat(trackIndex)
        val mime = format.getString(MediaFormat.KEY_MIME) ?: throw IllegalArgumentException("Missing video MIME")
        durationMs = (if (format.containsKey(MediaFormat.KEY_DURATION)) format.getLong(MediaFormat.KEY_DURATION) / 1000L else 0L)
            .coerceAtLeast(1L)
        frameRate = (if (format.containsKey(MediaFormat.KEY_FRAME_RATE)) format.getInteger(MediaFormat.KEY_FRAME_RATE) else 30)
            .coerceIn(5, 60)
        // Heavier CPU conversion budget for 60 fps sources so decode keeps real-time pace.
        if (frameRate > 30) { maxOutWidth = 640f; maxOutHeight = 360f }
        extractor.selectTrack(trackIndex)
        // Request flexible YUV output so frames can be composited into the
        // existing scene bitmap without a CPU seek/decode for every timestamp.
        format.setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.COLOR_FORMAT_YUV420_FLEXIBLE)
        // We convert decoded frames to Bitmaps via Image planes, so only select
        // codecs that explicitly advertise flexible YUV output. Picking the
        // first hardware decoder by MIME alone can select a surface-only codec:
        // it may start successfully but never provide advancing output Images.
        val compatibleDecoders = MediaCodecList(MediaCodecList.ALL_CODECS).codecInfos
            .filter { info ->
                if (info.isEncoder || info.supportedTypes.none { it.equals(mime, ignoreCase = true) }) {
                    false
                } else {
                    runCatching {
                        info.getCapabilitiesForType(mime).colorFormats
                            .contains(MediaCodecInfo.COLOR_FORMAT_YUV420_FLEXIBLE)
                    }.getOrDefault(false)
                }
            }
        val selectedDecoder = compatibleDecoders.firstOrNull { info ->
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) info.isHardwareAccelerated
            else !info.name.startsWith("OMX.google.", ignoreCase = true) &&
                !info.name.startsWith("c2.android.", ignoreCase = true)
        } ?: compatibleDecoders.firstOrNull()
            ?: throw IllegalStateException("No decoder supports flexible YUV output for this video")
        decoder = MediaCodec.createByCodecName(selectedDecoder.name)
        decoder.configure(format, null, null, 0)
        decoder.start()
    }

    @Synchronized
    fun nextFrame(loop: Boolean): Bitmap? {
        if (closed || outputEnded) return null
        val info = MediaCodec.BufferInfo()
        repeat(8) {
            if (!inputEnded) {
                val inputIndex = decoder.dequeueInputBuffer(0)
                if (inputIndex >= 0) {
                    val input = decoder.getInputBuffer(inputIndex) ?: return@repeat
                    input.clear()
                    val sampleSize = extractor.readSampleData(input, 0)
                    if (sampleSize < 0) {
                        decoder.queueInputBuffer(inputIndex, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                        inputEnded = true
                    } else {
                        decoder.queueInputBuffer(inputIndex, 0, sampleSize, extractor.sampleTime.coerceAtLeast(0L), 0)
                        extractor.advance()
                    }
                }
            }

            val outputIndex = decoder.dequeueOutputBuffer(info, 0)
            if (outputIndex >= 0) {
                var bitmap: Bitmap? = null
                if (info.size > 0 && (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) == 0) {
                    runCatching { decoder.getOutputImage(outputIndex)?.use { bitmap = imageToBitmap(it) } }
                }
                decoder.releaseOutputBuffer(outputIndex, false)
                if (bitmap != null) {
                    lastFramePresentationTimeUs = info.presentationTimeUs
                    return bitmap
                }
                if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                    if (!loop) {
                        outputEnded = true
                        return null
                    }
                    restartAtBeginning()
                }
            } else if (outputIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED ||
                outputIndex == MediaCodec.INFO_OUTPUT_BUFFERS_CHANGED ||
                outputIndex == MediaCodec.INFO_TRY_AGAIN_LATER) {
                if (inputEnded && outputIndex == MediaCodec.INFO_TRY_AGAIN_LATER) {
                    // Allow the codec another short drain cycle on the next pass.
                }
            }
        }
        return null
    }


    /**
     * Real-time playback loop. Frames are released on the wall clock using their
     * presentation timestamps, so the clip plays at its true speed no matter how
     * often the scene compositor redraws. Late frames are dropped without the
     * expensive YUV->Bitmap conversion so playback never drifts into slow motion.
     * Runs on the caller's (dedicated) thread until [isRunning] returns false.
     */
    fun runPaced(isRunning: () -> Boolean, loop: () -> Boolean, onFrame: (Bitmap) -> Unit) {
        val info = MediaCodec.BufferInfo()
        val frameDurationMs = (1000L / frameRate.coerceAtLeast(1)).coerceAtLeast(1L)
        var baseWall = -1L
        var basePtsUs = 0L
        var lastOutputAt = SystemClock.uptimeMillis()
        var lastPublishedAt = 0L
        var restarts = 0
        while (isRunning() && !closed) {
            var fed = 0
            while (!inputEnded && fed < 4) {
                val inputIndex = decoder.dequeueInputBuffer(0)
                if (inputIndex < 0) break
                val input = decoder.getInputBuffer(inputIndex) ?: break
                input.clear()
                val size = extractor.readSampleData(input, 0)
                if (size < 0) {
                    decoder.queueInputBuffer(inputIndex, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                    inputEnded = true
                } else {
                    decoder.queueInputBuffer(inputIndex, 0, size, extractor.sampleTime.coerceAtLeast(0L), 0)
                    extractor.advance()
                }
                fed++
            }
            val index = decoder.dequeueOutputBuffer(info, 10_000L)
            if (index < 0) {
                if (index == MediaCodec.INFO_TRY_AGAIN_LATER && SystemClock.uptimeMillis() - lastOutputAt > 3000L) {
                    if (restarts++ >= 3) throw IllegalStateException("Hardware decoder stopped producing frames")
                    restartAtBeginning()
                    baseWall = -1L
                    lastOutputAt = SystemClock.uptimeMillis()
                }
                continue
            }
            lastOutputAt = SystemClock.uptimeMillis()
            if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                decoder.releaseOutputBuffer(index, false)
                if (loop()) {
                    restartAtBeginning()
                    baseWall = -1L
                    continue
                }
                // Not looping: hold the last frame until the layer is removed.
                while (isRunning() && !closed) Thread.sleep(100L)
                return
            }
            val ptsUs = info.presentationTimeUs
            var now = SystemClock.uptimeMillis()
            if (baseWall < 0L) { baseWall = now; basePtsUs = ptsUs }
            var due = baseWall + (ptsUs - basePtsUs) / 1000L
            if (due - now > 250L || now - due > 1000L) {
                // Timestamp jump or long stall: re-anchor instead of fast-forwarding.
                baseWall = now - (ptsUs - basePtsUs) / 1000L
                due = now
            }
            if (due > now) {
                Thread.sleep(due - now)
                now = SystemClock.uptimeMillis()
            }
            val lateMs = now - due
            var bitmap: Bitmap? = null
            if (info.size > 0 && (lateMs <= frameDurationMs * 2 || now - lastPublishedAt > 100L)) {
                runCatching { decoder.getOutputImage(index)?.use { bitmap = imageToBitmap(it) } }
            }
            decoder.releaseOutputBuffer(index, false)
            bitmap?.let {
                lastPublishedAt = now
                restarts = 0
                onFrame(it)
            }
        }
    }

    /** Restart this same selected hardware codec without changing the source format. */
    @Synchronized
    fun restartPlayback() {
        if (closed) return
        // MediaCodec enters the Flushed state after flush(). In synchronous
        // dequeue mode it must be started again before input/output buffers
        // can flow; otherwise playback can remain frozen on the first frame.
        runCatching {
            decoder.flush()
            decoder.start()
        }
        extractor.seekTo(0L, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
        inputEnded = false
        outputEnded = false
        lastFramePresentationTimeUs = -1L
    }

    private fun restartAtBeginning() {
        // MediaCodec must be started again after flush() before dequeue calls
        // can resume. Without this, looping clips can freeze on their final frame.
        runCatching {
            decoder.flush()
            decoder.start()
        }
        extractor.seekTo(0L, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
        inputEnded = false
        outputEnded = false
        lastFramePresentationTimeUs = -1L
    }

    private fun imageToBitmap(image: android.media.Image): Bitmap {
        val width = image.width
        val height = image.height
        val planes = image.planes
        require(planes.size >= 3) { "Decoder did not return YUV image" }
        val yPlane = planes[0]
        val uPlane = planes[1]
        val vPlane = planes[2]
        val yBuffer = yPlane.buffer
        val uBuffer = uPlane.buffer
        val vBuffer = vPlane.buffer
        val yRow = yPlane.rowStride
        val uRow = uPlane.rowStride
        val vRow = vPlane.rowStride
        val uPixel = uPlane.pixelStride
        val vPixel = vPlane.pixelStride

        // Scene overlays are composited into a preview-sized layer, not shown
        // full-screen as a source clip. Convert directly to a bounded bitmap so
        // 4K clips do not allocate and walk 8 million pixels on every frame.
        val scale = minOf(1f, maxOutWidth / width.coerceAtLeast(1), maxOutHeight / height.coerceAtLeast(1))
        val outWidth = (width * scale).toInt().coerceAtLeast(1)
        val outHeight = (height * scale).toInt().coerceAtLeast(1)
        val pixels = IntArray(outWidth * outHeight)
        var out = 0
        for (row in 0 until outHeight) {
            val sourceY = (row * height / outHeight).coerceIn(0, height - 1)
            val yRowOffset = sourceY * yRow
            val uvRowU = (sourceY / 2) * uRow
            val uvRowV = (sourceY / 2) * vRow
            for (col in 0 until outWidth) {
                val sourceX = (col * width / outWidth).coerceIn(0, width - 1)
                val y = (yBuffer.get(yRowOffset + sourceX).toInt() and 0xff) - 16
                val uvCol = sourceX / 2
                val u = (uBuffer.get(uvRowU + uvCol * uPixel).toInt() and 0xff) - 128
                val v = (vBuffer.get(uvRowV + uvCol * vPixel).toInt() and 0xff) - 128
                val yy = y.coerceAtLeast(0) * 1192
                val r = ((yy + 1634 * v) shr 10).coerceIn(0, 255)
                val g = ((yy - 833 * v - 400 * u) shr 10).coerceIn(0, 255)
                val b = ((yy + 2066 * u) shr 10).coerceIn(0, 255)
                pixels[out++] = (0xff shl 24) or (r shl 16) or (g shl 8) or b
            }
        }
        return Bitmap.createBitmap(pixels, outWidth, outHeight, Bitmap.Config.ARGB_8888)
    }

    @Synchronized
    override fun close() {
        if (closed) return
        closed = true
        runCatching { decoder.stop() }
        runCatching { decoder.release() }
        runCatching { extractor.release() }
    }

    private object MediaCodecInfo {
        const val COLOR_FORMAT_YUV420_FLEXIBLE = 0x7F420888
    }
}
