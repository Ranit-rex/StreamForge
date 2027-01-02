package app.streamforge.ui

import android.annotation.SuppressLint
import android.graphics.Color as AndroidColor
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Book
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.FiberManualRecord
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.HelpOutline
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.VideoLibrary
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material.icons.outlined.ViewQuilt
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver

private const val HOME_VIDEO_ID = "kSFSfKVS3Zs"

@Composable
internal fun CastDooHomePage(
    isStreaming: Boolean,
    isRecording: Boolean,
    betaTester: Boolean,
    onOpenEditor: () -> Unit,
    onNavigate: (Int) -> Unit,
    onOpenAi: () -> Unit,
    onOpenGuide: () -> Unit,
    onOpenHelp: () -> Unit,
    onStartRecording: () -> Unit,
    onGoLive: () -> Unit
) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        HomeVideo()

        if (isStreaming || isRecording) {
            Text(
                if (isStreaming) "Your stream is on air" else "Your recording is running",
                color = CastDooPalette.Danger,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold
            )
        }

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            HomeAction(
                if (isRecording) "Recording" else "Record", Icons.Outlined.FiberManualRecord,
                CastDooPalette.Danger, Modifier.weight(1f), onStartRecording
            )
            HomeAction(
                if (isStreaming) "Live now" else "Go live", Icons.Outlined.Videocam,
                CastDooPalette.Accent, Modifier.weight(1f), onGoLive
            )
        }

        if (betaTester) {
            HomeGroup("Create") {
                HomeRow("PING AI", "Ask, brainstorm and get help", Icons.Outlined.AutoAwesome, onOpenAi)
                HomeDivider()
                HomeRow("Video editor", "Open projects and edit clips", Icons.Outlined.Movie, onOpenEditor)
            }
        }
        HomeGroup("Workspace") {
            HomeRow("Scenes", "Design your stream layout", Icons.Outlined.ViewQuilt) { onNavigate(2) }
            HomeDivider()
            HomeRow("Recordings", "Your saved videos", Icons.Outlined.VideoLibrary) { onNavigate(3) }
            HomeDivider()
            HomeRow("Party", "Connect with people", Icons.Outlined.Groups) { onNavigate(9) }
        }
        HomeGroup("Learn") {
            HomeRow("Guide", "See how features work", Icons.Outlined.Book, onOpenGuide)
            HomeDivider()
            HomeRow("Help and support", "FAQs and explanations", Icons.Outlined.HelpOutline, onOpenHelp)
        }
    }
}

/**
 * Muted, looping video with no controls. The player frame is three times taller than the
 * visible box, so YouTube's title bar and logo fall outside it while the 16:9 picture
 * stays centred and uncropped. Touches never reach the player, so it cannot be paused.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun HomeVideo() {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val player = remember {
        WebView(context).apply {
            setBackgroundColor(AndroidColor.BLACK)
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.mediaPlaybackRequiresUserGesture = false
            isVerticalScrollBarEnabled = false
            isHorizontalScrollBarEnabled = false
            isFocusable = false
            webViewClient = object : WebViewClient() {
                // The video is decoration: never let it navigate away.
                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) = true
            }
            loadDataWithBaseURL("https://www.youtube.com", homeVideoHtml(), "text/html", "utf-8", null)
        }
    }
    DisposableEffect(owner, player) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE -> player.onPause()
                Lifecycle.Event.ON_RESUME -> {
                    player.onResume()
                    player.evaluateJavascript("window.resumeVideo && window.resumeVideo()", null)
                }
                else -> Unit
            }
        }
        owner.lifecycle.addObserver(observer)
        onDispose {
            owner.lifecycle.removeObserver(observer)
            player.destroy()
        }
    }
    Box(
        Modifier.fillMaxWidth().aspectRatio(16f / 9f)
            .clip(RoundedCornerShape(20.dp)).background(Color.Black)
            .semantics { contentDescription = "CastDoo intro video" }
    ) {
        AndroidView(factory = { player }, modifier = Modifier.matchParentSize())
        Box(Modifier.matchParentSize().pointerInput(Unit) {})
    }
}

private fun homeVideoHtml() = """
<!DOCTYPE html><html><head>
<meta name="viewport" content="width=device-width,initial-scale=1,maximum-scale=1">
<style>html,body{margin:0;padding:0;height:100%;overflow:hidden;background:#000}
#frame{position:absolute;left:0;top:-100%;width:100%;height:300%;pointer-events:none}
#frame iframe{width:100%;height:100%;border:0}</style></head>
<body><div id="frame"><div id="player"></div></div>
<script src="https://www.youtube.com/iframe_api"></script>
<script>
var player;
function onYouTubeIframeAPIReady(){
  player=new YT.Player('player',{videoId:'$HOME_VIDEO_ID',width:'100%',height:'100%',
    playerVars:{autoplay:1,mute:1,controls:0,disablekb:1,fs:0,rel:0,playsinline:1,
      iv_load_policy:3,modestbranding:1,loop:1,playlist:'$HOME_VIDEO_ID'},
    events:{
      onReady:function(e){e.target.mute();e.target.playVideo();},
      onStateChange:function(e){if(e.data===0||e.data===2){e.target.playVideo();}}
    }});
}
window.resumeVideo=function(){if(player&&player.playVideo){player.playVideo();}};
</script></body></html>
"""

@Composable
private fun HomeAction(title: String, icon: ImageVector, color: Color, modifier: Modifier, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        modifier = modifier.height(50.dp),
        shape = RoundedCornerShape(14.dp),
        colors = ButtonDefaults.buttonColors(containerColor = color, contentColor = Color.White)
    ) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(Modifier.size(8.dp))
        Text(title, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, maxLines = 1)
    }
}

@Composable
private fun HomeGroup(title: String, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(title, color = CastDooPalette.Muted, fontSize = 13.sp, modifier = Modifier.padding(start = 14.dp))
        Surface(color = CastDooPalette.Surface, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
            Column { content() }
        }
    }
}

@Composable
private fun HomeDivider() {
    HorizontalDivider(Modifier.padding(start = 58.dp), thickness = 0.5.dp, color = CastDooPalette.Muted.copy(alpha = .22f))
}

@Composable
private fun HomeRow(title: String, description: String, icon: ImageVector, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().castDooPress(cue = CastDooCue.Select, onClick = onClick)
            .heightIn(min = 56.dp).padding(horizontal = 14.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Surface(color = CastDooPalette.BlueTint, shape = RoundedCornerShape(9.dp)) {
            Icon(icon, contentDescription = null, tint = CastDooPalette.Accent, modifier = Modifier.padding(6.dp).size(20.dp))
        }
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            Text(title, color = CastDooPalette.Text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(description, color = CastDooPalette.Muted, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        Icon(Icons.Outlined.ChevronRight, contentDescription = null, tint = CastDooPalette.Muted, modifier = Modifier.size(20.dp))
    }
}
