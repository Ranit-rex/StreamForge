package app.streamforge.stream

import android.net.Uri

/** Shared URL parsing for the Studio Chat tab and the floating console. */
object YouTubeLiveChatUrl {
    private val videoIdPattern = Regex("[A-Za-z0-9_-]{11}")

    fun extractVideoId(input: String): String? {
        val raw = input.trim()
        if (videoIdPattern.matches(raw)) return raw
        val uri = runCatching { Uri.parse(if (raw.startsWith("http")) raw else "https://$raw") }.getOrNull() ?: return null
        val host = uri.host.orEmpty().lowercase()
        if (host != "youtube.com" && !host.endsWith(".youtube.com") && host != "youtu.be" && !host.endsWith(".youtu.be")) return null
        val id = when {
            host == "youtu.be" || host.endsWith(".youtu.be") -> uri.pathSegments.firstOrNull()
            uri.getQueryParameter("v") != null -> uri.getQueryParameter("v")
            else -> uri.pathSegments.firstOrNull { it == "live" || it == "embed" || it == "shorts" }?.let { marker ->
                val index = uri.pathSegments.indexOf(marker)
                uri.pathSegments.getOrNull(index + 1)
            }
        }.orEmpty()
        return id.takeIf { videoIdPattern.matches(it) }
    }

    fun toChatUrl(input: String): String? {
        val id = extractVideoId(input) ?: return null
        return "https://www.youtube.com/live_chat?v=$id&is_popout=1"
    }

    /** Read-only chat view: remove YouTube site chrome and composer/login affordances. */
    fun hideChromeCss(): String = """
        (function(){
          var css = 'ytd-masthead,#masthead-container,ytd-live-chat-header-renderer,#header yt-live-chat-header-renderer,#input-panel,yt-live-chat-message-input-renderer,ytd-live-chat-message-input-renderer,#chat-messages yt-live-chat-message-input-renderer {display:none!important;} html,body,ytd-app {overflow:auto!important;background:#fff!important;}';
          var style=document.getElementById('castdoo-chat-style');
          if(!style){style=document.createElement('style');style.id='castdoo-chat-style';document.head.appendChild(style);}
          style.textContent=css;
        })();
    """.trimIndent()
}
