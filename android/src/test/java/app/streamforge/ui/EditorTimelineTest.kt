package app.streamforge.ui

import org.junit.Assert.*
import org.junit.Test

class EditorTimelineTest {
    private val clip = EditClip("content://clip1", 12000L, start = 1000L, end = 9000L,
        speed = 2f, volume = .5f, zoomEnd = 2f, title = "Live", fade = true)
    private val still = EditClip("content://photo", 3000, image = true)
    private val p = EditProject(listOf(clip, still), ratio = "9:16", audio = EditTrack("content://audio", 8000))

    @Test fun splittingUsesSourceTimeAndRetainsBothKeyframes() {
        val parts = clip.split(2000)!!
        assertEquals(5000L, parts.first().end)
        assertEquals(parts.first().end, parts.last().start)
        assertEquals(1.5f, parts.first().zoomEnd)
        assertEquals(parts.first().zoomEnd, parts.last().zoom)
        assertEquals(clip.length, parts.sumOf { it.length })
        assertNull(clip.split(0))
        assertNull(clip.split(clip.length))
    }

    @Test fun timelineEdgesMoveDeleteAndDuplicate() {
        assertEquals(7000L, p.duration)
        assertEquals(0, p.at(3999))
        assertEquals(1, p.at(4000))
        assertEquals(4000L, p.startOf(1))
        assertEquals(3000L, p.move(1, 0).startOf(1))
        assertEquals(p, p.move(0, -1))
        assertEquals(11000L, p.replace(0, clip, clip).duration)
        val empty = p.replace(0).replace(0)
        assertNull(empty.audio)
        assertEquals(-1, empty.at(0))
    }

    @Test fun savedDraftRoundTripsSourceEffectsAndAudio() {
        assertEquals(p, EditProject.decode(p.encode()))
        assertEquals(720 to 1280, p.frame())
        assertEquals(1920 to 1080, p.copy(resolution = 1080, ratio = "16:9").frame())
        for (ratio in EditProject.ratios) for (resolution in EditProject.sizes) {
            val (w, h) = p.copy(ratio = ratio, resolution = resolution).frame()
            assertTrue(w % 2 == 0 && h % 2 == 0)
        }
    }
    @Test(expected = IllegalArgumentException::class)
    fun noEmptyTrim() { clip.copy(end = clip.start) }
}
