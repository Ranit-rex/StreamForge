package app.streamforge.ui

import org.junit.Assert.*
import org.junit.Test

class CastDooCommunityLogicTest {
    private val logic = CastDooCommunityLogic
    private fun server() = logic.demoState().servers.first()

    @Test fun demoHasTextVoiceAndAnnouncementChannels() {
        val channels = server().channels
        assertTrue(channels.any { it.kind == "TEXT" })
        assertTrue(channels.any { it.kind == "VOICE" })
        assertTrue(channels.any { it.kind == "ANNOUNCEMENT" })
    }

    @Test fun createServerAndChannelValidateNames() {
        val state = logic.createServer(logic.demoState(), "  My Test Space ", "A local test server")
        val created = state.servers.last()
        assertEquals("My Test Space", created.name)
        assertEquals(state, logic.createServer(state, "My Test Space", "duplicate"))
        val withChannel = logic.createChannel(created, "Voice room", "VOICE", "Hangout")
        assertEquals("voice-room", withChannel.channels.last().name)
        assertEquals(withChannel, logic.createChannel(withChannel, "voice-room", "TEXT", "other"))
    }

    @Test fun inviteJoinsExistingLocalServerOnly() {
        val state = logic.demoState()
        val first = state.servers.first()
        val notJoined = state.copy(servers = state.servers.map { if (it.id == first.id) it.copy(members = it.members.filterNot { member -> member.id == state.currentUserId }) else it })
        val joined = logic.joinByInvite(notJoined, " cast-creator ")
        assertTrue(joined.servers.first().members.any { it.id == state.currentUserId })
        assertEquals(notJoined, logic.joinByInvite(notJoined, "NOT-A-REAL-CODE"))
    }

    @Test fun sendReplyEditDeleteAndPinRespectOwnership() {
        val original = server()
        val channelId = original.channels.first { it.kind == "TEXT" }.id
        var changed = logic.sendMessage(original, channelId, "local-user", "You", "  Hello community  ", 123L)
        val sent = changed.channels.first { it.id == channelId }.messages.last()
        assertEquals("Hello community", sent.text)
        changed = logic.sendMessage(changed, channelId, "local-user", "You", "Reply", 124L, sent.id)
        assertEquals(sent.id, changed.channels.first { it.id == channelId }.messages.last().replyTo)
        changed = logic.editMessage(changed, channelId, sent.id, "someone-else", "hacked")
        assertEquals("Hello community", changed.channels.first { it.id == channelId }.messages.first { it.id == sent.id }.text)
        changed = logic.editMessage(changed, channelId, sent.id, "local-user", "Updated")
        assertTrue(changed.channels.first { it.id == channelId }.messages.first { it.id == sent.id }.edited)
        changed = logic.togglePin(changed, channelId, sent.id, "local-user")
        assertTrue(changed.channels.first { it.id == channelId }.messages.first { it.id == sent.id }.pinned)
        changed = logic.deleteMessage(changed, channelId, sent.id, "local-user")
        assertTrue(changed.channels.first { it.id == channelId }.messages.first { it.id == sent.id }.deleted)
    }

    @Test fun reactionAndSearchWork() {
        val original = server()
        val channelId = original.channels.first { it.kind == "TEXT" }.id
        var changed = logic.sendMessage(original, channelId, "local-user", "You", "Need a teammate for tonight", 100L)
        val id = changed.channels.first { it.id == channelId }.messages.last().id
        changed = logic.toggleReaction(changed, channelId, id, "🎮")
        assertEquals(1, changed.channels.first { it.id == channelId }.messages.last().reactions["🎮"])
        assertEquals(1, logic.search(changed, "teammate").size)
        changed = logic.toggleReaction(changed, channelId, id, "🎮")
        assertFalse(changed.channels.first { it.id == channelId }.messages.last().reactions.containsKey("🎮"))
    }

    @Test fun ownerCanManageRolesButMembersCannotPromote() {
        val original = server()
        val promoted = logic.setMemberRole(original, "local-user", "aarav", "Moderator")
        assertEquals("Moderator", promoted.members.first { it.id == "aarav" }.role)
        assertEquals(original, logic.setMemberRole(original, "aarav", "dev", "Moderator"))
        assertEquals("Owner", logic.setMemberRole(original, "local-user", "local-user", "Member").members.first { it.id == "local-user" }.role)
        val announcement = original.channels.first { it.kind == "ANNOUNCEMENT" }
        assertTrue(logic.canPost(announcement, original, "local-user"))
        assertFalse(logic.canPost(announcement, original, "aarav"))
    }

    @Test fun announcementChannelsRejectRegularMemberPosts() {
        val original = server()
        val announcement = original.channels.first { it.kind == "ANNOUNCEMENT" }
        val blocked = logic.sendMessage(original, announcement.id, "aarav", "Aarav Das", "Should not post", 100L)
        assertEquals(announcement.messages, blocked.channels.first { it.id == announcement.id }.messages)
        val allowed = logic.sendMessage(original, announcement.id, "local-user", "You", "Official update", 101L)
        assertEquals("Official update", allowed.channels.first { it.id == announcement.id }.messages.last().text)
    }

    @Test fun serverBrandingRolesCategoriesAndPermissionsRoundTrip() {
        val original = server().copy(
            logoUrl = "https://example.com/logo.png",
            bannerUrl = "https://example.com/banner.png",
            accentHex = "#D96A9D",
            backgroundHex = "#E0EAF7",
            customRoles = listOf("Owner", "Moderator", "Creator", "Member", "VIP"),
            categories = listOf("GENERAL", "EVENTS"),
            rolePermissions = mapOf("VIP" to listOf("Send messages", "Create threads")),
            featureSettings = mapOf("Spam protection" to true, "Mobile push" to false)
        )
        val decoded = logic.decode(logic.encode(CommunityState(listOf(original)))).servers.first()
        assertEquals(original.logoUrl, decoded.logoUrl)
        assertEquals(original.bannerUrl, decoded.bannerUrl)
        assertEquals(original.accentHex, decoded.accentHex)
        assertEquals(original.backgroundHex, decoded.backgroundHex)
        assertEquals(original.customRoles, decoded.customRoles)
        assertTrue(decoded.categories.contains("EVENTS"))
        assertEquals(original.rolePermissions, decoded.rolePermissions)
        assertEquals(original.featureSettings, decoded.featureSettings)
        val assigned = logic.setMemberRole(original, "local-user", "aarav", "VIP")
        assertEquals("VIP", assigned.members.first { it.id == "aarav" }.role)
    }

    @Test fun stateRoundTripsAndMalformedStateFallsBack() {
        val state = logic.demoState()
        val decoded = logic.decode(logic.encode(state))
        assertEquals(state.servers.map { it.id }, decoded.servers.map { it.id })
        assertEquals(state.servers.first().channels.map { it.id }, decoded.servers.first().channels.map { it.id })
        assertEquals(state.servers.first().channels.first().messages, decoded.servers.first().channels.first().messages)
        assertTrue(logic.decode("not-json").servers.isNotEmpty())
    }
}
