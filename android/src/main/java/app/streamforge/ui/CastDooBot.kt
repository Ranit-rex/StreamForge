package app.streamforge.ui

internal data class BotHint(val example: String, val summary: String)

/** Offline command router. Arguments go through the same range checks as Studio.
 * Neither commands nor saved routines are shell scripts or arbitrary Android intents. */
internal object CastDooBot {
    private val options = listOf(
        BotHint("/status", "Current studio settings"),
        BotHint("/mic 80", "Mic level · 0 to 200%"),
        BotHint("/game 50", "Game audio · 0 to 200%"),
        BotHint("/noise on", "Noise cancellation · on or off"),
        BotHint("/adaptive on", "Adaptive bitrate · on or off"),
        BotHint("/awake off", "Keep screen awake · on or off"),
        BotHint("/shortcut on", "Floating AI button · on or off"),
        BotHint("/quality 1080p", "Resolution · 360p to 4K"),
        BotHint("/fps 60", "15, 30, 45, 60 or 90"),
        BotHint("/bitrate 4.5", "Video bitrate in Mbps"),
        BotHint("/ratio 9:16", "Stream aspect ratio"),
        BotHint("/theme black", "Assistant · white or black"),
        BotHint("/open editor", "Open a CastDoo screen"),
        BotHint("/help", "Show command list")
    )
    fun hints(raw: String, saved: Map<String,String>): List<BotHint> {
        val q = raw.trimStart().lowercase()
        return (options + (CreatorCommands.presets + saved).map { BotHint("/run " + it.key, it.value) } +
            listOf("studio", "home", "settings", "scenes", "recordings", "party", "chat", "photo editor", "guide")
                .map { BotHint("/open $it", "Open $it") })
            .filter { it.example.startsWith(q) && it.example != q }
    }

    private fun translate(raw: String): String? {
        val tokens = raw.trim().lowercase().split(Regex("\\s+"), limit = 2)
        val arg = tokens.getOrNull(1).orEmpty()
        val name = tokens.first()
        if (name == "/status" && arg.isEmpty()) return "status"
        if (arg.isBlank() || arg.contains(Regex("[/;,]|\\b(and|then|aur|fir)\\b"))) return null
        return when (name) {
            "/mic", "/game" -> if (arg.matches(Regex("\\d{1,3}%?"))) name.drop(1) + " volume " + arg.removeSuffix("%") + "%" else null
            "/fps" -> if (arg.all { it.isDigit() }) "$arg fps" else null
            "/quality" -> if (arg.matches(Regex("\\d{3,4}p|4k"))) arg else null
            "/bitrate" -> if (arg.matches(Regex("\\d+(?:\\.\\d)?"))) "$arg mbps" else null
            "/ratio" -> if (arg.matches(Regex("\\d+:\\d+"))) arg else null
            "/theme" -> if (arg == "black" || arg == "white") "ai theme $arg" else null
            "/open" -> "open $arg"
            "/run" -> "run $arg"
            else -> {
                val feature = when (name) {
                    "/noise" -> "noise cancellation"
                    "/adaptive" -> "adaptive bitrate"
                    "/awake" -> "keep screen awake"
                    "/shortcut" -> "floating ai"
                    else -> return null
                }
                if (arg in setOf("on", "off")) "$feature $arg" else null
            }
        }
    }

    fun plan(raw: String, saved: Map<String,String>): List<CreatorAction>? {
        val command = raw.trim()
        if (command.length !in 1..512) return null
        val name = command.lowercase().removePrefix("/").removePrefix("run ").trim()
        if (command.lowercase().removePrefix("/").startsWith("run ") && name in saved) {
            val body = saved.getValue(name)
            return if (body.startsWith("/")) plan(body, emptyMap()) else CreatorCommands.parse(body)
        }
        if (!command.startsWith("/")) return CreatorCommands.parse(command, saved)
        val segments = command.split(";").map { translate(it) ?: return null }
        if (segments.size > 1 && segments.any { it.startsWith("run ") }) return null
        return CreatorCommands.parse(segments.joinToString(" and "), saved)
    }
}
