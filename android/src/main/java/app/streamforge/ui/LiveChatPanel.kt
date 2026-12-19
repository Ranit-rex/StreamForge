package app.streamforge.ui

import android.content.Context
import android.graphics.Color as AndroidColor
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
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
fun LiveChatPanel() {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("streamforge_chat", Context.MODE_PRIVATE) }
    var videoUrl by remember { mutableStateOf(prefs.getString("youtube_video_id", "").orEmpty()) }
    var loadedUrl by remember { mutableStateOf(YouTubeLiveChatUrl.toChatUrl(videoUrl)) }
    var loadError by remember { mutableStateOf("") }
    var webView by remember { mutableStateOf<WebView?>(null) }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
        Text("LIVE CHAT", color = CastDooPalette.Accent, fontSize = 10.sp, fontWeight = FontWeight.Black, letterSpacing = 1.8.sp)
        Text("YouTube live chat", color = CastDooPalette.Text, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        Surface(color = CastDooPalette.Surface, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = videoUrl,
                    onValueChange = { videoUrl = it; loadError = "" },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Paste YouTube live URL") },
                    placeholder = { Text("youtube.com/watch?v=…") },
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
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(11.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = CastDooPalette.Accent, contentColor = CastDooPalette.LightSurface)
                    ) { Text("LOAD CHAT", fontWeight = FontWeight.Black) }
                    Button(
                        onClick = { webView?.reload() },
                        enabled = loadedUrl != null,
                        shape = RoundedCornerShape(11.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = CastDooPalette.SurfaceRaised, contentColor = CastDooPalette.Text)
                    ) { Text("RELOAD") }
                }
                if (loadError.isNotBlank()) Text(loadError, color = CastDooPalette.Warning, fontSize = 11.sp)
            }
        }
        Surface(color = CastDooPalette.Surface, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
            if (loadedUrl == null) {
                Text("Paste your YouTube LIVE link and tap Load Chat.", color = CastDooPalette.Muted, fontSize = 12.sp, modifier = Modifier.padding(16.dp))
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
                            view.loadUrl(loadedUrl!!)
                        }
                    },
                    modifier = Modifier.fillMaxWidth().height(480.dp)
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
