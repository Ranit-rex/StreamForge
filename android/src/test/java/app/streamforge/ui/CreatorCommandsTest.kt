package app.streamforge.ui

import org.junit.Assert.*
import org.junit.Test

class CreatorCommandsTest {
    @Test fun allExamplesAndPresetsAreRunnable() {
        CreatorCommands.examples.forEach { assertNotNull(it, CreatorCommands.parse(it)) }
        CreatorCommands.presets.keys.forEach { assertNotNull(it, CreatorCommands.parse("run $it")) }
    }

    @Test fun supportsVoicePhrasingAndHinglish() {
        assertEquals(listOf(CreatorAction(CreatorControl.NOISE, "on")),
            CreatorCommands.parse("Please enable noise cancellation."))
        assertEquals(listOf(CreatorAction(CreatorControl.ADAPTIVE, "off")),
            CreatorCommands.parse("adaptive bitrate band kar do"))
        assertEquals(CreatorCommands.parse("open video editor"), CreatorCommands.parse("वीडियो एडिटर खोलो"))
        assertEquals(CreatorCommands.parse("black mode"), CreatorCommands.parse("dark mode on kardo"))
        assertEquals(CreatorAction(CreatorControl.CHAT_THEME, "white"), CreatorCommands.parse("white mode")?.single())
        assertEquals(CreatorAction(CreatorControl.THEME, "black"), CreatorCommands.parse("App theme black")?.single())
    }

    @Test fun levelsAndFormatRecognizeSpokenUnitsAndEnforceLimits() {
        val plan = CreatorCommands.parse("Set mic volume to 75 percent and game audio 140% and set 9 by 16")
        assertEquals(listOf("75", "140", "9:16"), plan?.map { it.value })
        assertNull(CreatorCommands.parse("set game volume to 201%"))
        assertNull(CreatorCommands.parse("set 99:1"))
        assertNull(CreatorCommands.parse("set bitrate to 720p"))
        assertEquals(CreatorCommands.parse("disable noise cancellation"), CreatorCommands.parse("turn noise cancellation off"))
        assertEquals(CreatorCommands.parse("set mic level to 80%"), CreatorCommands.parse("mic ka volume 80 percent kar do"))
    }

    @Test fun savedRoutinesValidateEveryStepAndPreserveOrder() {
        val routines = mapOf("demo" to "Please set 720p and 30 FPS then turn on adaptive bitrate and open studio")
        val plan = CreatorCommands.parse("Run demo", routines)
        assertEquals(listOf("720p", "30", "on", "Studio"), plan?.map { it.value })
        assertNull(CreatorCommands.parse("run loop", mapOf("loop" to "run loop")))
    }

    @Test fun unsafeOrUnknownInstructionsDoNotApplyPartialChanges() {
        for (cmd in listOf("enable noise cancellation and wipe data", "don't enable noise cancellation",
            "turn on beta tester", "open settings and switch off adaptive bitrate", "start live",
            "disable noise cancellation and enable noise cancellation", "send message", "open https://test.com",
            "set 120 fps", "set 0.2mbps", "set 40mbps", "run unknown", "set 1080p and")) {
            assertNull(cmd, CreatorCommands.parse(cmd))
        }
    }
}
