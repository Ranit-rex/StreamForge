package app.streamforge.ui
import org.junit.Test
import org.junit.Assert.*
class EditorGraphTest {
    @Test fun splitCaptionAndKeys() {
        val c=EditClip("content://a",2000,style=ClipStyle(captions=listOf(Caption(500,1500,"abc")),
            keys=listOf(FrameKey(0,0f,0f,1f,0f,false),FrameKey(2000,1f,1f,1f,0f))))
        val parts=c.split(1000)!!
        assertEquals(500L,parts.last().style.captions.single().end)
        assertEquals(.5f,parts.last().style.at(0).x,.001f)
        val p=EditProject(parts,"3:4",1080)
        assertEquals(1080 to 1440,p.frame())
        assertEquals(p,EditProject.decode(p.encode()))
    }
    @Test fun bot() {
        assertNull(CastDooBot.plan("/exec shell",emptyMap()))
        assertNotNull(CastDooBot.plan("/status",emptyMap()))
    }
}
