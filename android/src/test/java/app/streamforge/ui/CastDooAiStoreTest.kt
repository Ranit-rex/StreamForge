package app.streamforge.ui

import org.junit.Assert.*
import org.junit.Test

class CastDooAiStoreTest {
    private fun chat(id: String, at: Long, text: String = "hello", pinned: Boolean = false) =
        AiChat(id, aiChatTitle(listOf(AiMsg("user", text, at))), at, pinned,
            listOf(AiMsg("user", text, at), AiMsg("assistant", "hi there", at + 1)))

    @Test fun titleUsesFirstUserMessageAndTruncates() {
        assertEquals("New chat", aiChatTitle(emptyList()))
        val t = aiChatTitle(listOf(AiMsg("user", "a".repeat(100), 1)))
        assertEquals(38, t.length)
        assertTrue(t.endsWith("…"))
    }

    @Test fun roundTripKeepsMessages() {
        val chats = listOf(chat("a", 5), chat("b", 9, "second"))
        val back = decodeAiChats(encodeAiChats(chats))
        assertEquals(listOf("b", "a"), back.map { it.id })
        assertEquals(2, back[0].messages.size)
        assertEquals("second", back[0].messages[0].text)
    }

    @Test fun decodeSurvivesGarbage() {
        assertTrue(decodeAiChats(null).isEmpty())
        assertTrue(decodeAiChats("not json").isEmpty())
        assertTrue(decodeAiChats("[1,{\"id\":\"\"},{\"id\":\"x\",\"m\":[{\"r\":\"bot\",\"t\":\"y\"}]}]").single().messages.isEmpty())
    }

    @Test fun decodeDropsDuplicateIds() {
        val raw = "[{\"id\":\"a\",\"u\":1,\"m\":[]},{\"id\":\"a\",\"u\":2,\"m\":[]}]"
        assertEquals(1, decodeAiChats(raw).size)
    }

    @Test fun upsertReplacesAndSortsPinnedFirst() {
        var list = emptyList<AiChat>()
        list = upsertAiChat(list, chat("a", 1))
        list = upsertAiChat(list, chat("b", 2))
        list = upsertAiChat(list, chat("a", 3, "again", pinned = true))
        assertEquals(listOf("a", "b"), list.map { it.id })
        assertEquals(2, list.size)
    }

    @Test fun emptyChatIsNotSaved() {
        val empty = AiChat("e", "New chat", 1, false, listOf(AiMsg("assistant", "hello", 1)))
        assertTrue(upsertAiChat(emptyList(), empty).isEmpty())
    }

    @Test fun upsertCapsHistory() {
        var list = emptyList<AiChat>()
        for (i in 1..(AI_MAX_CHATS + 10)) list = upsertAiChat(list, chat("c$i", i.toLong()))
        assertEquals(AI_MAX_CHATS, list.size)
        assertEquals("c${AI_MAX_CHATS + 10}", list.first().id)
    }

    @Test fun deleteAndSearch() {
        val list = listOf(chat("a", 1, "stream bitrate"), chat("b", 2, "thumbnail ideas"))
        assertEquals(listOf("a"), searchAiChats(list, "BITRATE").map { it.id })
        assertEquals(2, searchAiChats(list, "  ").size)
        assertEquals(listOf("b"), deleteAiChat(list, "a").map { it.id })
    }

    @Test fun shareTextHasBothSides() {
        val text = aiChatAsText(chat("a", 1, "hey"))
        assertTrue(text.contains("You: hey"))
        assertTrue(text.contains("Playovia AI: hi there"))
    }

    @Test fun remindersRoundTripAndFilter() {
        val items = listOf(AiReminder(1, "Go live", 5000), AiReminder(2, "Old", 100), AiReminder(3, "Done", 9000, true))
        val back = decodeAiReminders(encodeAiReminders(items))
        assertEquals(3, back.size)
        assertEquals(listOf(1L), pendingReminders(back, 1000).map { it.id })
        assertEquals(0, decodeAiReminders("[{\"t\":\"\",\"at\":5}]").size)
    }

    @Test fun reminderIdsDoNotCollide() {
        val existing = listOf(AiReminder(42, "a", 1))
        assertNotEquals(42L, nextReminderId(existing, 42L))
        assertTrue(nextReminderId(emptyList(), 5_000_000_123L) < 1_000_000_000L)
    }

    @Test fun relativeTimeParsing() {
        assertEquals(1_000L + 30 * 60_000L, parseReminderOffset("in 30 minutes", 1_000L))
        assertEquals(2 * 3_600_000L, parseReminderOffset("In 2 hours", 0L))
        assertNull(parseReminderOffset("whenever", 0L))
        assertNull(parseReminderOffset("in 0 min", 0L))
    }

    @Test fun aiSceneParsesFencedJsonAndClamps() {
        val reply = "Here you go:\n```json\n{\"name\":\"Starting soon\",\"layers\":[" +
            "{\"kind\":\"background\"},{\"kind\":\"text\",\"text\":\"Back in 5\",\"x\":0.9,\"y\":-2,\"w\":5,\"h\":0.2,\"color\":\"#FFAA00\"}," +
            "{\"kind\":\"website\",\"text\":\"http://evil\"},{\"kind\":\"video\"}]}\n```"
        var n = 100L
        val scene = parseAiScene(reply) { ++n }!!
        assertEquals("Starting soon", scene.name)
        assertEquals(listOf("background", "text"), scene.layers.map { it.kind })
        val text = scene.layers[1]
        assertEquals("Back in 5", text.text)
        assertTrue(text.x >= 0f && text.x + text.width <= 1.0001f)
        assertTrue(text.y >= 0f)
        assertEquals("#FFAA00", text.textColor)
        assertEquals(scene.layers.map { it.id }.toSet().size, scene.layers.size)
    }

    @Test fun aiSceneRejectsNonsense() {
        assertNull(parseAiScene("no json here"))
        assertNull(parseAiScene("{\"layers\":[]}"))
        assertNull(parseAiScene("{\"layers\":[{\"kind\":\"image\"}]}"))
        assertNull(parseAiScene("{ broken"))
    }

    @Test fun workflowsAreWellFormed() {
        assertTrue(AI_WORKFLOWS.isNotEmpty())
        AI_WORKFLOWS.forEach { assertTrue(it.steps.isNotEmpty() && it.title.isNotBlank()) }
        assertEquals(AI_WORKFLOWS.size, AI_WORKFLOWS.map { it.id }.toSet().size)
    }
}
