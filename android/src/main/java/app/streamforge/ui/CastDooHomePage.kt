package app.streamforge.ui

import androidx.compose.ui.layout.layout
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.material.icons.outlined.VolumeUp
import androidx.compose.material.icons.outlined.VolumeOff
import androidx.compose.foundation.shape.CircleShape
import android.webkit.WebChromeClient
import android.view.ViewGroup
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
private const val HOME_VIDEO_ORIGIN = "https://com.castdoo.app"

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
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("CREATE • STREAM • SHARE", color = CastDooPalette.Muted, fontSize = 11.sp, fontWeight = FontWeight.Bold)

        Text(
            when {
                isStreaming -> "Your stream is on air"
                isRecording -> "Your recording is running"
                else -> "Your creative studio"
            },
            color = if (isStreaming || isRecording) CastDooPalette.Danger else CastDooPalette.Text,
            fontSize = 20.sp,
            fontWeight = FontWeight.Bold
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            HomeAction(
                if (isStreaming) "Live now" else "Go Live", Icons.Outlined.Videocam,
                CastDooPalette.Danger, Modifier.weight(1f), onGoLive
            )
            HomeAction(
                if (isRecording) "Recording" else "Start Recording", Icons.Outlined.FiberManualRecord,
                CastDooPalette.Accent, Modifier.weight(1f), onStartRecording
            )
        }

        if (betaTester) {
            HomeTiles(
                HomeItem("Video editor", "Edit your clips", Icons.Outlined.Movie, Color(0xFF7B61FF), onOpenEditor),
                HomeItem("PING AI", "Ask and create", Icons.Outlined.AutoAwesome, Color(0xFF0E9F8A), onOpenAi)
            )
        }
        HomeTiles(
            HomeItem("Scenes", "Stream layout", Icons.Outlined.ViewQuilt, Color(0xFF2F6FED)) { onNavigate(2) },
            HomeItem("Recordings", "Saved videos", Icons.Outlined.VideoLibrary, Color(0xFFE8871E)) { onNavigate(3) }
        )
        HomeTiles(
            HomeItem("Party", "Play together", Icons.Outlined.Groups, Color(0xFFD94B8A)) { onNavigate(9) },
            HomeItem("Guide", "How it works", Icons.Outlined.Book, Color(0xFF3D9A50), onOpenGuide)
        )
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(CastDooPalette.Surface)
                .castDooPress(cue = CastDooCue.Select, onClick = onOpenHelp).padding(horizontal = 16.dp, vertical = 15.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(Icons.Outlined.HelpOutline, contentDescription = null, tint = CastDooPalette.Accent, modifier = Modifier.size(22.dp))
            Text("Help and support", color = CastDooPalette.Text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f).padding(start = 12.dp))
            Icon(Icons.Outlined.ChevronRight, contentDescription = null, tint = CastDooPalette.Muted, modifier = Modifier.size(20.dp))
        }
    }
}

/**
 * Full-width looping video with no YouTube controls. The player is three screens tall
 * inside a 16:9 window, so the title bar and logo fall outside it. Touches never reach
 * the player, so it cannot be paused; the only control is sound.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun HomeVideo() {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    var muted by remember { mutableStateOf(true) }
    var problem by remember { mutableStateOf("") }
    val player = remember {
        WebView(context).apply {
            // Without explicit bounds the page can lay out with zero height and stay black.
            layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            setBackgroundColor(AndroidColor.BLACK)
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.mediaPlaybackRequiresUserGesture = false
            isVerticalScrollBarEnabled = false
            isHorizontalScrollBarEnabled = false
            isFocusable = false
            webChromeClient = object : WebChromeClient() {
                override fun onReceivedTitle(view: WebView, title: String?) {
                    if (title != null && title.startsWith("error:")) problem = title.removePrefix("error:")
                }
            }
            webViewClient = object : WebViewClient() {
                // The video is decoration: never let it navigate away.
                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) = request.isForMainFrame
            }
            // YouTube rejects embeds that do not identify the app (errors 152 and 153).
            loadDataWithBaseURL(HOME_VIDEO_ORIGIN, homeVideoHtml(), "text/html", "utf-8", null)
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
        Modifier
            // Bleed past the page's 14 dp side padding so the video meets the screen edges.
            .layout { measurable, constraints ->
                val extra = 14.dp.roundToPx()
                val width = constraints.maxWidth + extra * 2
                val placeable = measurable.measure(constraints.copy(minWidth = width, maxWidth = width))
                layout(constraints.maxWidth, placeable.height) { placeable.place(-extra, 0) }
            }
            .aspectRatio(16f / 9f)
            .background(Color.Black)
    ) {
        AndroidView(factory = { player }, modifier = Modifier.matchParentSize())
        Box(Modifier.matchParentSize().pointerInput(Unit) {}.semantics { contentDescription = "CastDoo intro video" })
        if (problem.isNotBlank()) {
            Text("Video could not load (code $problem)", color = Color.White, fontSize = 13.sp, modifier = Modifier.align(Alignment.Center))
        }
        Box(
            Modifier.align(Alignment.BottomEnd).padding(10.dp).size(40.dp).clip(CircleShape)
                .background(Color.Black.copy(alpha = .55f))
                .castDooPress(cue = CastDooCue.Toggle) {
                    muted = !muted
                    player.evaluateJavascript("window.setMuted && window.setMuted($muted)", null)
                },
            contentAlignment = Alignment.Center
        ) {
            Icon(
                if (muted) Icons.Outlined.VolumeOff else Icons.Outlined.VolumeUp,
                contentDescription = if (muted) "Turn sound on" else "Turn sound off",
                tint = Color.White, modifier = Modifier.size(22.dp)
            )
        }
    }
}

private fun homeVideoHtml() = """
<!DOCTYPE html><html><head>
<meta name="viewport" content="width=device-width,initial-scale=1,maximum-scale=1">
<meta name="referrer" content="strict-origin-when-cross-origin">
<style>html,body{margin:0;padding:0;width:100%;height:100%;overflow:hidden;background:#000}
#player{position:absolute;left:0;top:-100vh;width:100vw;height:300vh;border:0;pointer-events:none}</style></head>
<body>
<iframe id="player" referrerpolicy="strict-origin-when-cross-origin" allow="autoplay; encrypted-media"
 src="https://www.youtube.com/embed/$HOME_VIDEO_ID?enablejsapi=1&autoplay=1&mute=1&controls=0&disablekb=1&fs=0&rel=0&playsinline=1&iv_load_policy=3&loop=1&playlist=$HOME_VIDEO_ID&origin=$HOME_VIDEO_ORIGIN"></iframe>
<script src="https://www.youtube.com/iframe_api"></script>
<script>
var player, wantMuted=true;
function onYouTubeIframeAPIReady(){
  player=new YT.Player('player',{events:{
    onReady:function(e){e.target.mute();e.target.playVideo();},
    onStateChange:function(e){if(e.data===0||e.data===2){e.target.playVideo();}},
    onError:function(e){document.title='error:'+e.data;}
  }});
}
window.resumeVideo=function(){if(player&&player.playVideo){player.playVideo();}};
window.setMuted=function(m){wantMuted=m;if(!player||!player.mute){return;}if(m){player.mute();}else{player.unMute();player.setVolume(100);player.playVideo();}};
</script></body></html>
"""

private class HomeItem(val title: String, val note: String, val icon: ImageVector, val tint: Color, val onClick: () -> Unit)

@Composable
private fun HomeTiles(first: HomeItem, second: HomeItem) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        listOf(first, second).forEach { item ->
            Column(
                Modifier.weight(1f).clip(RoundedCornerShape(18.dp)).background(CastDooPalette.Surface)
                    .castDooPress(cue = CastDooCue.Select, onClick = item.onClick).padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).background(item.tint), contentAlignment = Alignment.Center) {
                    Icon(item.icon, contentDescription = null, tint = Color.White, modifier = Modifier.size(22.dp))
                }
                Column {
                    Text(item.title, color = CastDooPalette.Text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(item.note, color = CastDooPalette.Muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

@Composable
private fun HomeAction(title: String, icon: ImageVector, color: Color, modifier: Modifier, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        modifier = modifier.height(54.dp),
        shape = RoundedCornerShape(16.dp),
        colors = ButtonDefaults.buttonColors(containerColor = color, contentColor = Color.White)
    ) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(20.dp))
        Spacer(Modifier.size(8.dp))
        Text(title, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, maxLines = 1)
    }
}
