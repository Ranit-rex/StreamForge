package app.streamforge.ui

import org.junit.Assert.*
import org.junit.Test
import java.util.Calendar

class CastDooChatLogicTest {
    private val a = ChatContact("a", "Aria")
    private fun base(): List<ChatConvo> = ensureConvo(ensureConvo(emptyList(), a), ChatContact("b", "Kai"))

    @Test fun sendTrimsAndIgnoresBlank() {
        assertEquals(0, sendMessage(base(), "a", "   ", 10).first { it.id == "a" }.messages.size)
        val c = sendMessage(base(), "a", "  hi  ", 10).first { it.id == "a" }
        assertEquals("hi", c.messages.single().text)
        assertTrue(c.messages.single().mine)
    }

    @Test fun messageIdsAreIncreasing() {
        var l = base()
        l = sendMessage(l, "a", "one", 100)
        l = sendMessage(l, "a", "two", 100)
        l = sendMessage(l, "a", "three", 50)
        val ids = l.first { it.id == "a" }.messages.map { it.id }
        assertEquals(ids.sorted(), ids)
        assertEquals(3, ids.toSet().size)
    }

    @Test fun replyOnlyKeepsValidTarget() {
        var l = sendMessage(base(), "a", "first", 100)
        val first = l.first { it.id == "a" }.messages[0].id
        l = sendMessage(l, "a", "re", 200, replyTo = first)
        l = sendMessage(l, "a", "bad", 300, replyTo = 99999)
        val m = l.first { it.id == "a" }.messages
        assertEquals(first, m[1].replyTo)
        assertEquals(0L, m[2].replyTo)
    }

    @Test fun unreadCountsOnlyWhenClosedAndNotMuted() {
        var l = receiveMessage(base(), "a", "x", 1, chatOpen = false)
        l = receiveMessage(l, "a", "y", 2, chatOpen = true)
        assertEquals(1, l.first { it.id == "a" }.unread)
        l = setMuted(l, "b", true)
        l = receiveMessage(l, "b", "z", 3, chatOpen = false)
        assertEquals(0, l.first { it.id == "b" }.unread)
        assertEquals(1, totalUnread(l))
        assertEquals(0, totalUnread(markOpened(l, "a")))
    }

    @Test fun serverUuidReceiptsUpdateTheMatchingOutgoingMessage() {
        val serverId = "a4c9b8f2-77a1-4f1e-9c2d-81b0a7e6d123"
        var l = sendMessage(base(), "a", "hello", 1)
        val localId = l.first { it.id == "a" }.messages.single().id
        l = l.change("a") { convo -> convo.copy(messages = convo.messages.map { it.copy(remoteId = serverId) }) }
        l = markMessageStatus(l, "a", serverId, 1)
        assertEquals(localId, l.first { it.id == "a" }.messages.single().id)
        assertEquals(1, l.first { it.id == "a" }.messages.single().status)
        l = markMessageStatus(l, "a", serverId, 2)
        assertEquals(2, l.first { it.id == "a" }.messages.single().status)
    }

    @Test fun readReceiptsAdvance() {
        var l = sendMessage(base(), "a", "hi", 1)
        l = markMineDelivered(l, "a")
        assertEquals(1, l.first { it.id == "a" }.messages[0].status)
        l = markMineRead(l, "a")
        assertEquals(2, l.first { it.id == "a" }.messages[0].status)
    }

    @Test fun editOnlyMineText() {
        var l = sendMessage(base(), "a", "hi", 1)
        l = receiveMessage(l, "a", "theirs", 2, true)
        val mine = l.first { it.id == "a" }.messages[0].id
        val theirs = l.first { it.id == "a" }.messages[1].id
        l = editMessage(l, "a", mine, "hello")
        l = editMessage(l, "a", theirs, "hacked")
        l = editMessage(l, "a", mine, "  ")
        val m = l.first { it.id == "a" }.messages
        assertEquals("hello", m[0].text); assertTrue(m[0].edited)
        assertEquals("theirs", m[1].text)
    }

    @Test fun deleteForEveryoneClearsContentButKeepsSlot() {
        var l = sendMessage(base(), "a", "secret", 1)
        val id = l.first { it.id == "a" }.messages[0].id
        l = toggleReaction(l, "a", id, "👍")
        l = deleteForEveryone(l, "a", id)
        val m = l.first { it.id == "a" }.messages.single()
        assertTrue(m.deleted); assertEquals("", m.text); assertEquals("", m.reaction)
        assertEquals("Message deleted", previewOf(l.first { it.id == "a" }).removePrefix("You: "))
        assertTrue(toggleStar(l, "a", id).first { it.id == "a" }.messages.single().starred.not())
    }

    @Test fun deleteForMeRemoves() {
        var l = sendMessage(base(), "a", "x", 1)
        l = deleteForMe(l, "a", l.first { it.id == "a" }.messages[0].id)
        assertTrue(l.first { it.id == "a" }.messages.isEmpty())
    }

    @Test fun reactionTogglesAndStarToggles() {
        var l = receiveMessage(base(), "a", "x", 1, true)
        val id = l.first { it.id == "a" }.messages[0].id
        l = toggleReaction(l, "a", id, "❤️")
        assertEquals("❤️", l.first { it.id == "a" }.messages[0].reaction)
        l = toggleReaction(l, "a", id, "❤️")
        assertEquals("", l.first { it.id == "a" }.messages[0].reaction)
        l = toggleStar(l, "a", id)
        assertTrue(l.first { it.id == "a" }.messages[0].starred)
    }

    @Test fun forwardCopiesTextAndMarksForwarded() {
        var l = sendMessage(base(), "a", "look", 1)
        val id = l.first { it.id == "a" }.messages[0].id
        l = forwardMessage(l, "a", id, "b", 5)
        val m = l.first { it.id == "b" }.messages.single()
        assertEquals("look", m.text); assertTrue(m.forwarded)
        assertEquals(l, forwardMessage(l, "a", 12345, "b", 6))
    }

    @Test fun visibleChatsSortPinnedThenRecentAndFilter() {
        var l = base()
        l = sendMessage(l, "a", "older", 100)
        l = sendMessage(l, "b", "newer", 200)
        assertEquals(listOf("b", "a"), visibleChats(l, "", false).map { it.id })
        l = setPinned(l, "a", true)
        assertEquals(listOf("a", "b"), visibleChats(l, "", false).map { it.id })
        assertEquals(listOf("b"), visibleChats(l, "NEWER", false).map { it.id })
        assertEquals(listOf("a"), visibleChats(l, "aria", false).map { it.id })
        l = setArchived(l, "a", true)
        assertEquals(listOf("a"), visibleChats(l, "", true).map { it.id })
        assertFalse(l.first { it.id == "a" }.pinned)
    }

    @Test fun sendingUnarchivesChat() {
        var l = setArchived(base(), "a", true)
        l = sendMessage(l, "a", "back", 1)
        assertFalse(l.first { it.id == "a" }.archived)
    }

    @Test fun searchInChatIgnoresDeleted() {
        var l = sendMessage(base(), "a", "stream tonight", 1)
        l = sendMessage(l, "a", "stream tomorrow", 2)
        val id = l.first { it.id == "a" }.messages[1].id
        l = deleteForEveryone(l, "a", id)
        assertEquals(1, searchInChat(l.first { it.id == "a" }, "STREAM").size)
        assertTrue(searchInChat(l.first { it.id == "a" }, " ").isEmpty())
    }

    @Test fun roundTripAndGarbage() {
        var l = sendMessage(base(), "a", "hi", 1000)
        l = toggleStar(l, "a", l.first { it.id == "a" }.messages[0].id)
        l = setMuted(setDraft(l, "b", "typing..."), "b", true)
        val back = decodeChats(encodeChats(l))
        assertEquals(l.map { it.id }.toSet(), back.map { it.id }.toSet())
        assertTrue(back.first { it.id == "a" }.messages[0].starred)
        assertEquals("typing...", back.first { it.id == "b" }.draft)
        assertTrue(decodeChats("nope").isEmpty())
        assertTrue(decodeChats(null).isEmpty())
        assertEquals(1, decodeChats("[{\"id\":\"x\"},{\"id\":\"x\"},{\"n\":\"no id\"}]").size)
    }

    @Test fun messageCapKeepsNewest() {
        var l = base()
        for (i in 1..(CHAT_MAX_MESSAGES + 5)) l = sendMessage(l, "a", "m$i", i.toLong())
        val m = l.first { it.id == "a" }.messages
        assertEquals(CHAT_MAX_MESSAGES, m.size)
        assertEquals("m${CHAT_MAX_MESSAGES + 5}", m.last().text)
    }

    @Test fun dayLabels() {
        val now = Calendar.getInstance().apply { set(2026, Calendar.DECEMBER, 1, 15, 0, 0) }.timeInMillis
        fun at(y: Int, mo: Int, d: Int) = Calendar.getInstance().apply { set(y, mo, d, 9, 0, 0) }.timeInMillis
        assertEquals("Today", dayLabel(at(2026, Calendar.DECEMBER, 1), now))
        assertEquals("Yesterday", dayLabel(at(2026, Calendar.NOVEMBER, 30), now))
        assertEquals("12 Nov", dayLabel(at(2026, Calendar.NOVEMBER, 12), now))
        assertEquals("3 Mar 2025", dayLabel(at(2025, Calendar.MARCH, 3), now))
    }
}
