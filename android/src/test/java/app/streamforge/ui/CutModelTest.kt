package app.streamforge.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CutModelTest {
    private fun clip(ms: Long, speed: Float = 1f) = CutClip(uri = "content://x/$ms", image = false, sourceMs = ms, speed = speed)

    @Test fun lengthFollowsTrimAndSpeed() {
        assertEquals(10_000L, clip(10_000).length)
        assertEquals(5_000L, clip(10_000, speed = 2f).length)
        assertEquals(4_000L, clip(10_000).copy(trimStart = 2_000, trimEnd = 6_000).length)
    }

    @Test fun projectDurationAndLookup() {
        val p = CutProject(clips = listOf(clip(4_000), clip(6_000)))
        assertEquals(10_000L, p.duration)
        assertEquals(4_000L, p.startOf(1))
        assertEquals(0, p.clipAt(3_999))
        assertEquals(1, p.clipAt(4_000))
    }

    @Test fun frameSizesAreEven() {
        val (w, h) = CutProject(ratio = "9:16").frame(1080)
        assertEquals(1080, w); assertEquals(1920, h)
        val (w2, h2) = CutProject(ratio = "21:9").frame(720)
        assertTrue(w2 % 2 == 0 && h2 % 2 == 0)
    }

    @Test fun jsonRoundTrip() {
        val p = CutProject(
            title = "Trip", ratio = "1:1",
            clips = listOf(clip(8_000).copy(cropL = .1f, filter = "Warm", mirror = true)),
            layers = listOf(CutLayer(kind = LayerKind.TEXT, text = "Hi", start = 500, color = 0xFFFF0000.toInt())),
            audios = listOf(CutAudio(uri = "content://a", name = "Song", sourceMs = 30_000, start = 1_000, volume = .6f, fadeOut = true)),
        )
        val back = CutProject.decode(p.encode())
        assertEquals(p.copy(updated = 0), back.copy(updated = 0))
    }
}
