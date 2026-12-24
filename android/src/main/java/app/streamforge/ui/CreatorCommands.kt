package app.streamforge.ui

/** Only these operations can reach the studio. Speech, saved routines and typing share the same grammar. */
internal enum class CreatorControl(val label: String) {
    AWAKE("Keep screen awake"), ADAPTIVE("Adaptive bitrate"), NOISE("Noise cancellation"),
    SHORTCUT("Floating AI"), THEME("App theme"), CHAT_THEME("Assistant theme"),
    QUALITY("Stream quality"), FPS("Frame rate"), RATE("Video bitrate"),
    MIC("Mic level"), GAME("Game audio"), ASPECT("Stream format"), NAVIGATE("Open"), STATUS("Show settings")
}

internal data class CreatorAction(val control: CreatorControl, val value: String) {
    val description: String get() = when (control) {
        CreatorControl.STATUS -> control.label
        CreatorControl.NAVIGATE -> "Open $value"
        CreatorControl.FPS -> "Frame rate · $value FPS"
        CreatorControl.GAME, CreatorControl.MIC -> "${control.label} · $value%"
        CreatorControl.RATE -> "Video bitrate · $value Mbps"
        else -> control.label + " · " + value.replaceFirstChar { it.uppercase() }
    }
}

internal object CreatorCommands {
    val examples = listOf("Show settings", "Open video editor", "Enable noise cancellation",
        "Keep screen awake on", "Turn off adaptive bitrate", "Enable floating AI",
        "Set 1080p and 60 fps", "Set bitrate to 4 Mbps", "App theme black", "White mode", "Open scenes",
        "Set mic volume to 80%", "Game audio 50 percent", "Set aspect ratio to 9:16")
    val presets = mapOf(
        "vertical live" to "Set 9:16 and 720p and 30 fps and open studio",
        "game night" to "Set 1080p and 60 fps and enable noise cancellation and open studio",
        "save data" to "Set 480p and 30 fps and enable adaptive bitrate",
        "studio setup" to "Keep screen awake on and enable noise cancellation and open studio"
    )
    private val pages = mapOf("studio" to "Studio", "home" to "Home", "settings" to "Settings",
        "scene" to "Scenes", "scenes" to "Scenes", "recordings" to "Recordings",
        "editor" to "Video editor", "video editor" to "Video editor", "video editing" to "Video editor",
        "photo editor" to "Photo editor", "guide" to "Guide", "support" to "Help", "help" to "Help",
        "party" to "Party", "chat" to "Chat", "notifications" to "Notifications")
    private val features = mapOf(
        "adaptive bitrate" to CreatorControl.ADAPTIVE, "auto bitrate" to CreatorControl.ADAPTIVE,
        "adaptive bit rate" to CreatorControl.ADAPTIVE, "noise reduction" to CreatorControl.NOISE,
        "noise cancellation" to CreatorControl.NOISE, "noise suppression" to CreatorControl.NOISE,
        "audio enhancements" to CreatorControl.NOISE, "keep screen awake" to CreatorControl.AWAKE,
        "screen awake" to CreatorControl.AWAKE, "keep screen on" to CreatorControl.AWAKE,
        "floating ai" to CreatorControl.SHORTCUT, "ai shortcut" to CreatorControl.SHORTCUT,
        "floating shortcut" to CreatorControl.SHORTCUT, "ai button" to CreatorControl.SHORTCUT
    )
    private val words = mapOf(
        "प्लीज" to "please", "ऑन" to "on", "ऑफ" to "off", "बंद" to "off", "चालू" to "on",
        "करो" to "karo", "कर दो" to "kar do", "खोलो" to "kholo", "खोल" to "open", "दो" to "do",
        "सेटिंग्स" to "settings", "सेटिंग" to "settings", "सेट" to "set", "स्टूडियो" to "studio",
        "वीडियो एडिटर" to "video editor", "नॉइज़ कैंसलेशन" to "noise cancellation",
        "नॉइस कैंसलेशन" to "noise cancellation", "डार्क मोड" to "dark mode", "व्हाइट मोड" to "white mode",
        "माइक" to "mic", "वॉल्यूम" to "volume", "परसेंट" to "percent", "गेम ऑडियो" to "game audio",
        "ब्लैक मोड" to "black mode", "और" to "and", "एफपीएस" to "fps"
    )
    private fun normalize(raw: String): String {
        var s = raw.lowercase().trim().trimEnd('.', '!', '।').replace(Regex("\\s+"), " ")
        words.forEach { (token, meaning) -> s = s.replace(token, meaning) }
        return s.replace(Regex("^(?:hey castdoo |castdoo |can you |could you |please |plz |/)+"), "")
            .replace(Regex("(?: please| kar do| kardo| karna| karo| do| kijiye)+$"), "").trim()
    }

    fun parse(raw: String, routines: Map<String, String> = emptyMap()): List<CreatorAction>? {
        if (raw.isBlank() || raw.length > 512) return null
        val s = normalize(raw)
        val command = if (s.startsWith("run ")) {
            val name = s.removePrefix("run ").trim()
            routines[name] ?: presets[name] ?: return null
        } else s
        val parts = command.split(Regex("\\s*(?:[,;]|\\band then\\b|\\bthen\\b|\\band\\b|\\baur\\b|\\bfir\\b)\\s*"))
        if (parts.size !in 1..10) return null
        val plan = parts.map { single(normalize(it)) ?: return null }
        // Validate the entire plan first. Never run a prefix of an unknown or conflicting request.
        if (plan.distinctBy { it.control }.size != plan.size) return null
        if (plan.dropLast(1).any { it.control == CreatorControl.NAVIGATE }) return null
        return plan
    }

    private fun single(s: String): CreatorAction? {
        if (s in listOf("status", "show settings", "my settings", "stream settings"))
            return CreatorAction(CreatorControl.STATUS, "")
        val page = s.replace(Regex("^(open|go to|show|launch) "), "")
            .replace(Regex(" (kholo|khol|open)$"), "")
        if (page != s) return pages[page]?.let { CreatorAction(CreatorControl.NAVIGATE, it) }
        if (s == "keep screen on" || s == "keep screen awake") return CreatorAction(CreatorControl.AWAKE, "on")
        val explicit = s.replace(Regex("^set (?:the )?"), "")
        val level = Regex("(mic|microphone|game)(?: audio)?(?: ka)?(?: volume| level| gain)? (?:to )?([0-9]{1,3}) *(?:%|percent)")
            .matchEntire(explicit)
        if (level != null) {
            val amount = level.groupValues[2].toInt()
            if (amount !in 0..200) return null
            return CreatorAction(if (level.groupValues[1] == "game") CreatorControl.GAME else CreatorControl.MIC, amount.toString())
        }
        val ratio = explicit.replace(Regex("^(?:stream )?(?:aspect ratio |format |ratio )?(?:to )?"), "")
            .replace(Regex(" *(?:by|:|to) *"), ":")
        if (ratio in setOf("16:9", "9:16", "1:1", "4:5", "5:4", "4:3", "3:2", "2:3", "3:4", "21:9"))
            return CreatorAction(CreatorControl.ASPECT, ratio)
        val theme = Regex("(?:(app|ai|assistant) )?(?:theme |switch to )?(dark|black|white|light)(?: mode| theme)?(?: on)?")
        val toggles = mapOf("on" to listOf("turn on", "switch on", "enable", "activate", "on", "chalu", "chaalu"),
            "off" to listOf("turn off", "switch off", "disable", "deactivate", "off", "band"))
        fun themeAction(text: String, enabled: Boolean): CreatorAction? {
            val match = theme.matchEntire(text) ?: return null
            val black = match.groupValues[2] in listOf("dark", "black")
            val target = if (match.groupValues[1] == "app") CreatorControl.THEME else CreatorControl.CHAT_THEME
            return CreatorAction(target, if (black == enabled) "black" else "white")
        }
        themeAction(explicit, true)?.let { return it }
        for ((value, tokens) in toggles) for (token in tokens) {
            val target = when {
                explicit.startsWith("$token ") -> explicit.removePrefix("$token ")
                explicit.endsWith(" $token") -> explicit.removeSuffix(" $token")
                else -> continue
            }.removePrefix("turn ").removePrefix("switch ").removePrefix("the ")
                .removeSuffix(" ko").removeSuffix(" to")
            features[target]?.let { return CreatorAction(it, value) }
            themeAction(target, value == "on")?.let { return it }
        }
        val setting = explicit.replace(Regex("^(?:stream |live )?(?:(?:resolution|quality|frame rate|fps|bitrate|bit rate) (?:to )?)?"), "")
            .replace(" ", "")
        val rateRequested = explicit.contains("bitrate") || explicit.contains("bit rate")
        val fpsRequested = explicit.startsWith("fps ") || explicit.startsWith("frame rate ")
        val qualityRequested = explicit.contains("quality ") || explicit.contains("resolution ")
        if (!rateRequested && !fpsRequested && setting in setOf("360p", "480p", "720p", "1080p", "1440p", "4k", "2160p"))
            return CreatorAction(CreatorControl.QUALITY, if (setting in setOf("4k","2160p")) "4K" else setting)
        if (!rateRequested && !qualityRequested && (setting.matches(Regex("(15|30|45|60|90)fps")) ||
            (fpsRequested && setting in listOf("15","30","45","60","90"))))
            return CreatorAction(CreatorControl.FPS, setting.removeSuffix("fps"))
        if (!qualityRequested && !fpsRequested && setting.matches(Regex("[0-9]{1,2}(?:\\.[0-9])?mbps"))) {
            val number = setting.removeSuffix("mbps")
            if (number.toFloat() in 0.8f..35f) return CreatorAction(CreatorControl.RATE, number)
        }
        return null
    }
}
