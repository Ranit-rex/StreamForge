package app.streamforge.ui

import android.content.Context
import android.graphics.Color as AndroidColor
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.weight
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import app.streamforge.stream.YouTubeLiveChatUrl

@Composable
fun LiveChatPanel(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("streamforge_chat", Context.MODE_PRIVATE) }
    var videoUrl by remember { mutableStateOf(prefs.getString("youtube_video_id", "").orEmpty()) }
    var loadedUrl by remember { mutableStateOf(YouTubeLiveChatUrl.toChatUrl(videoUrl)) }
    var loadError by remember { mutableStateOf("") }
    var webView by remember { mutableStateOf<WebView?>(null) }

    Column(
        modifier = modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("Live chat", color = CastDooPalette.Text, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                Text("YouTube audience messages", color = CastDooPalette.Muted, fontSize = 12.sp)
            }
            Button(
                onClick = { webView?.reload() },
                enabled = loadedUrl != null,
                shape = RoundedCornerShape(11.dp),
                colors = ButtonDefaults.buttonColors(containerColor = CastDooPalette.SurfaceRaised, contentColor = CastDooPalette.Text)
            ) { Text("↻ Refresh", fontWeight = FontWeight.SemiBold) }
        }

        Surface(
            color = CastDooPalette.Surface,
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(Modifier.padding(horizontal = 10.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                OutlinedTextField(
                    value = videoUrl,
                    onValueChange = { videoUrl = it; loadError = "" },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("YouTube LIVE link") },
                    placeholder = { Text("Paste your live video URL") },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp)
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    Button(
                        onClick = {
                            val target = YouTubeLiveChatUrl.toChatUrl(videoUrl)
                            if (target == null) {
                                loadError = "Enter a valid YouTube live video link."
                            } else {
                                prefs.edit().putString("youtube_video_id", videoUrl.trim()).remove("youtube_active_chat_id").apply()
                                loadedUrl = target
                                loadError = ""
                            }
                        },
                        enabled = videoUrl.isNotBlank(),
                        modifier = Modifier.weight(1f).height(42.dp),
                        shape = RoundedCornerShape(11.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = CastDooPalette.Accent, contentColor = CastDooPalette.LightSurface)
                    ) { Text("Load chat", fontWeight = FontWeight.Bold) }
                    Button(
                        onClick = { videoUrl = ""; loadedUrl = null; prefs.edit().remove("youtube_video_id").apply() },
                        modifier = Modifier.height(42.dp),
                        shape = RoundedCornerShape(11.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = CastDooPalette.SurfaceRaised, contentColor = CastDooPalette.Text)
                    ) { Text("Clear") }
                }
                if (loadError.isNotBlank()) Text(loadError, color = CastDooPalette.Warning, fontSize = 11.sp)
            }
        }

        Surface(
            color = CastDooPalette.Surface,
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth().weight(1f)
        ) {
            if (loadedUrl == null) {
                Column(Modifier.fillMaxSize().padding(20.dp), verticalArrangement = Arrangement.Center) {
                    Text("Your chat will appear here", color = CastDooPalette.Text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                    Text("Paste your YouTube LIVE link above and tap Load chat. Scroll upward inside the chat to read earlier messages when YouTube makes them available.", color = CastDooPalette.Muted, fontSize = 12.sp)
                }
            } else {
                AndroidView(
                    factory = { ctx ->
                        WebView(ctx).apply {
                            setBackgroundColor(AndroidColor.WHITE)
                            settings.javaScriptEnabled = true
                            settings.domStorageEnabled = true
                            settings.loadsImagesAutomatically = true
                            settings.mediaPlaybackRequiresUserGesture = false
                            isVerticalScrollBarEnabled = true
                            isHorizontalScrollBarEnabled = false
                            isNestedScrollingEnabled = true
                            overScrollMode = android.view.View.OVER_SCROLL_IF_CONTENT_SCROLLS
                            webChromeClient = WebChromeClient()
                            webViewClient = object : WebViewClient() {
                                override fun onPageFinished(view: WebView, url: String?) {
                                    view.evaluateJavascript(YouTubeLiveChatUrl.hideChromeCss(), null)
                                }
                            }
                            webView = this
                            tag = loadedUrl
                            loadUrl(loadedUrl!!)
                        }
                    },
                    update = { view ->
                        webView = view
                        if (view.tag != loadedUrl) {
                            view.tag = loadedUrl
                            if (loadedUrl == null) view.loadUrl("about:blank") else view.loadUrl(loadedUrl!!)
                        }
                    },
                    modifier = Modifier.fillMaxSize()
                )
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            webView?.apply { stopLoading(); loadUrl("about:blank"); destroy() }
            webView = null
        }
    }
}
