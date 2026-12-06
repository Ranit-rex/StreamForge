package app.streamforge.party.network

import kotlin.random.Random

/**
 * Single Android-side catalogue for CastDoo Party server endpoints.
 *
 * Add new Party nodes here (or later load them from the authenticated registry).
 * Do not put provider API tokens or account credentials in this client catalogue.
 */
data class PartyServerCandidate(
    val endpoint: String,
    val roomPrefix: String,
    val weight: Double
)

object PartyServerCatalog {
    const val CLOUDFLARE_LEGACY = "https://streamforge-cloudflare-voice.mranit66.workers.dev"
    const val CLOUDFLARE_ACCOUNT_1 = "https://castdoo-party-cf1.mranit66.workers.dev"
    const val CLOUDFLARE_ACCOUNT_2 = "https://castdoo-party-cf2.castdoo-party-edge.workers.dev"
    const val CLOUDFLARE_ACCOUNT_4 = "https://castdoo-party-cf4.castdoo-party-edge.workers.dev"

    const val RENDER_LEGACY = "https://streamforge-chat-api.onrender.com"
    const val RENDER_SIGNAL_A = "https://streamforge-signal-a.onrender.com"
    const val RENDER_SIGNAL_B = "https://streamforge-signal-b.onrender.com"
    const val RENDER_SIGNAL_C = "https://streamforge-signal-c.onrender.com"
    const val RENDER_SIGNAL_D = "https://streamforge-signal-d.onrender.com"
    const val RENDER_SIGNAL_E = "https://streamforge-signal-e.onrender.com"
    const val RENDER_SIGNAL_F = "https://streamforge-signal-f.onrender.com"

    const val CONTROL_PLANE = "https://streamforge-admin-api-y6ie.onrender.com"

    val RENDER_POOL: List<String> = listOf(
        RENDER_LEGACY,
        RENDER_SIGNAL_A,
        RENDER_SIGNAL_B,
        RENDER_SIGNAL_C,
        RENDER_SIGNAL_D,
        RENDER_SIGNAL_E,
        RENDER_SIGNAL_F
    )

    // Six-digit room-code ownership map. Match multi-character prefixes before
    // single-digit Render prefixes wherever room IDs are resolved.
    val roomPrefixByServerId: Map<String, String> = mapOf(
        "render-chat-api" to "1",
        "render-signal-a" to "2",
        "render-signal-b" to "3",
        "render-signal-c" to "4",
        "render-signal-d" to "5",
        "render-signal-e" to "6",
        "render-signal-f" to "7",
        "cf-party-1" to "8",
        "cf-party-2" to "9",
        "cf-party-4" to "10"
    )

    /**
     * Preserves current weighted-random selection: every eligible server's
     * configured weight controls its probability of receiving the next room.
     * This is not round-robin and does not silently alter existing load policy.
     */
    fun selectWeighted(candidates: List<PartyServerCandidate>): PartyServerCandidate {
        val eligible = candidates.filter {
            it.endpoint.startsWith("https://") &&
                it.roomPrefix.isNotBlank() &&
                it.weight.isFinite() &&
                it.weight > 0.0
        }
        require(eligible.isNotEmpty()) { "No Party servers are currently accepting new rooms." }
        val totalWeight = eligible.sumOf { it.weight }
        val ticket = Random.nextDouble(0.0, totalWeight)
        var cumulative = 0.0
        return eligible.firstOrNull { candidate ->
            cumulative += candidate.weight
            ticket < cumulative
        } ?: eligible.last()
    }
}
