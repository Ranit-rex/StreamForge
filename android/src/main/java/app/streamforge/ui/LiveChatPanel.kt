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
import androidx.compose.foundation.layout.heightIn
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
fun LiveChatPanel(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("streamforge_chat", Context.MODE_PRIVATE) }
    var videoUrl by remember { mutableStateOf(prefs.getString("youtube_video_id", "").orEmpty()) }
    var loadedUrl by remember { mutableStateOf(YouTubeLiveChatUrl.toChatUrl(videoUrl)) }
    var loadError by remember { mutableStateOf("") }
    var webView by remember { mutableStateOf<WebView?>(null) }

    Column(
        modifier = modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(7.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Text("Live chat", color = CastDooPalette.Text, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                Text("Your YouTube audience, live", color = CastDooPalette.Muted, fontSize = 11.sp)
            }
            Button(
                onClick = { webView?.reload() },
                enabled = loadedUrl != null,
                modifier = Modifier.height(40.dp),
                shape = RoundedCornerShape(11.dp),
                colors = ButtonDefaults.buttonColors(containerColor = CastDooPalette.SurfaceRaised, contentColor = CastDooPalette.Text)
            ) { Text("↻ Refresh", fontWeight = FontWeight.SemiBold, fontSize = 12.sp) }
        }

        Surface(
            color = CastDooPalette.Surface,
            shape = RoundedCornerShape(13.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 9.dp, vertical = 7.dp),
                horizontalArrangement = Arrangement.spacedBy(7.dp)
            ) {
                OutlinedTextField(
                    value = videoUrl,
                    onValueChange = { videoUrl = it; loadError = "" },
                    modifier = Modifier.weight(1f),
                    label = { Text("YouTube LIVE link", fontSize = 11.sp) },
                    placeholder = { Text("Paste your live video URL", fontSize = 11.sp) },
                    singleLine = true,
                    shape = RoundedCornerShape(11.dp)
                )
                Button(
                    onClick = {
                        val target = YouTubeLiveChatUrl.toChatUrl(videoUrl)
                        if (target == null) {
                            loadError = "Enter a valid YouTube live video link."
                        } else {
                            prefs.edit().putString("youtube_video_id", videoUrl.trim())
                                .remove("youtube_active_chat_id").apply()
                            loadedUrl = target
                            loadError = ""
                        }
                    },
                    enabled = videoUrl.isNotBlank(),
                    modifier = Modifier.height(56.dp),
                    shape = RoundedCornerShape(11.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = CastDooPalette.Accent, contentColor = CastDooPalette.LightSurface)
                ) { Text("Load", fontWeight = FontWeight.Bold, fontSize = 12.sp) }
            }
        }
        if (loadError.isNotBlank()) {
            Text(loadError, color = CastDooPalette.Warning, fontSize = 11.sp)
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            Button(
                onClick = {
                    webView?.stopLoading()
                    webView?.loadUrl("about:blank")
                    prefs.edit().remove("youtube_video_id").remove("youtube_active_chat_id").apply()
                    videoUrl = ""
                    loadedUrl = null
                    loadError = ""
                },
                modifier = Modifier.weight(1f).height(40.dp),
                shape = RoundedCornerShape(11.dp),
                colors = ButtonDefaults.buttonColors(containerColor = CastDooPalette.SurfaceRaised, contentColor = CastDooPalette.Text)
            ) { Text("Reset link", fontWeight = FontWeight.SemiBold, fontSize = 12.sp) }
        }

        Surface(
            color = CastDooPalette.Surface,
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth().weight(1f).heightIn(min = 0.dp)
        ) {
            if (loadedUrl == null) {
                Column(
                    Modifier.fillMaxSize().padding(18.dp),
                    verticalArrangement = Arrangement.Center
                ) {
                    Text("Your chat will appear here", color = CastDooPalette.Text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                    Text(
                        "Paste your YouTube LIVE link above and tap Load. You can scroll up through the chat to read earlier messages.",
                        color = CastDooPalette.Muted,
                        fontSize = 12.sp
                    )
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
