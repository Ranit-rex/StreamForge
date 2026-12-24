package app.streamforge.ui

import androidx.compose.ui.draw.clip
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.*

internal fun EditorSession.putKey(key:FrameKey, continuous:Boolean=false) {
    val style=current?.style ?: return
    val keys=(style.keys.filterNot { it.ms==key.ms }+key).sortedBy { it.ms }
    this.style(style.copy(keys=keys),continuous)
}

@OptIn(UnstableApi::class)
@Composable
internal fun EditStage(session:EditorSession,tool:String,modifier:Modifier) {
    val (w,h)=session.project.frame()
    var bounds by remember { mutableStateOf(IntSize.Zero) }
    val transform=rememberTransformableState { zoom,pan,degrees ->
        val c=session.current
        if(c!=null && !session.locked && bounds.width>0 && bounds.height>0) {
            // A pinch may report centroid drift as pan. Keep zoom anchored instead of
            // accidentally moving or rotating the clip while scaling it.
            val pinching = kotlin.math.abs(zoom - 1f) > .002f || kotlin.math.abs(degrees) > .05f
            val x=if(pinching) 0f else pan.x/bounds.width
            val y=if(pinching) 0f else pan.y/bounds.height
            when(tool) {
                "Overlay" -> session.edit(c.copy(overlayX=(c.overlayX+2*x).coerceIn(-.95f,.95f),
                    overlayY=(c.overlayY-2*y).coerceIn(-.95f,.95f),overlaySize=(c.overlaySize*zoom).coerceIn(.05f,1f)),true)
                "Text","Captions" -> session.edit(c.copy(titleY=(c.titleY-2*y).coerceIn(-.85f,.85f),
                    titleSize=(c.titleSize*zoom).coerceIn(.5f,2f),style=c.style.copy(titleX=(c.style.titleX+x).coerceIn(0f,1f))),true)
                else -> {
                    val k=c.style.at(session.localTime())
                    session.putKey(k.copy(x=(k.x+x).coerceIn(0f,1f),y=(k.y+y).coerceIn(0f,1f),
                        scale=(k.scale*zoom).coerceIn(.1f,8f), rotation=k.rotation),true)
                }
            }
        }
    }
    LaunchedEffect(transform.isTransformInProgress) { if(!transform.isTransformInProgress) session.commit() }
    Box(modifier.background(Color(0xff101114)),contentAlignment=Alignment.Center) {
        val gestures=tool in listOf("Motion","Text","Captions","Overlay","Edit","Canvas")
        Box(Modifier.aspectRatio(w.toFloat()/h).onSizeChanged { bounds=it }.transformable(transform,enabled=gestures && !session.playing)) {
            AndroidView(factory={PlayerView(it).apply {useController=false;setKeepContentOnPlayerReset(true)}},
                update={it.player=session.player},modifier=Modifier.fillMaxSize())
            if((session.guides || gestures) && !session.playing) Canvas(Modifier.fillMaxSize()) {
                val line=Color.White.copy(.56f)
                if(session.guides) {
                    for(i in 1..2) {
                        val x=size.width*i/3
                        val y=size.height*i/3
                        drawLine(line,Offset(x,0f),Offset(x,size.height))
                        drawLine(line,Offset(0f,y),Offset(size.width,y))
                    }
                    drawRect(line,Offset(size.width*.06f,size.height*.08f),Size(size.width*.88f,size.height*.84f),style=Stroke(1.dp.toPx()))
                }
                if(gestures && (tool!="Edit" || transform.isTransformInProgress)) {
                    val c=session.current ?: return@Canvas
                    val k=c.style.at(session.localTime())
                    val x=when(tool){"Edit","Canvas","Motion"->k.x;"Overlay"->(c.overlayX+1)/2;else->c.style.titleX}*size.width
                    val y=when(tool){"Edit","Canvas","Motion"->k.y;"Overlay"->(1-c.overlayY)/2;else->(1-c.titleY)/2}*size.height
                    val r=when(tool){"Edit","Canvas","Motion"->k.scale/2;"Overlay"->c.overlaySize/2;else->.2f*c.titleSize}
                    val dx=r*size.width
                    val dy=if(tool=="Text" || tool=="Captions") size.height*.065f else r*size.height
                    drawRect(editAccent,Offset(x-dx,y-dy),Size(2*dx,2*dy),style=Stroke(1.dp.toPx()))
                    for(i in listOf(-1,1)) for(j in listOf(-1,1)) drawCircle(Color.White,4.dp.toPx(),Offset(x+dx*i,y+dy*j))
                }
            }
        }
    }
}

@Composable
internal fun TrackOverview(session:EditorSession, open:(String)->Unit) {
    val p=session.project
    val o=p.options
    val context=LocalContext.current
    val lanes=listOf("Video" to "main","Text" to "text","PIP" to "overlay","Audio" to "audio","Voice" to "voice","SFX" to "sfx")
    val active=lanes.filter { (_,id)-> when(id) {
        "text"->p.clips.any { it.title.isNotBlank() || it.style.captions.isNotEmpty() }
        "overlay"->p.clips.any { it.overlay.isNotBlank() }
        "audio"->p.audio!=null
        "voice"->o.voice!=null
        "sfx"->o.sfx!=null
        else->true
    } || id in listOf("text","overlay","audio") }
    val starts=remember(p.clips) { p.clips.runningFold(0L) { n,c -> n+c.length } }
    Column(Modifier.fillMaxWidth().background(Color(0xFF17191E)).padding(horizontal=8.dp,vertical=8.dp)) {
        Row(Modifier.fillMaxWidth().padding(start=64.dp,bottom=6.dp),horizontalArrangement=Arrangement.SpaceBetween) {
            for(i in 0..4) Text(editorClock(p.duration*i/4).substringBefore('.'),fontSize=10.sp,color=editMuted)
        }
        active.forEach { (name,id) ->
            key(id) {
                val tint=when(id) {
                    "text"->Color(0xFFF0C376)
                    "overlay"->Color(0xFFC1A5FC)
                    "main"->editAccent
                    else->Color(0xFF77DECD)
                }.copy(alpha=if(id in o.muted) .34f else 1f)
                val track=when(id) { "audio"->p.audio;"voice"->o.voice;"sfx"->o.sfx;else->null }
                val peaks by produceState<List<Float>>(emptyList(),track?.uri,track?.offset,track?.trimEnd) {
                    value=if(track==null) emptyList() else withContext(Dispatchers.IO) {
                        runCatching { waveform(context,track.uri,track.offset,track.trimEnd) }.getOrDefault(emptyList())
                    }
                }
                Row(Modifier.fillMaxWidth().height(if(id=="main") 64.dp else 44.dp).padding(vertical=3.dp),verticalAlignment=Alignment.CenterVertically) {
                    Text(if(id=="main") "▣ Video" else if(id=="text") "+ Text" else if(id=="overlay") "+ Layer" else if(id=="audio") "+ Music" else name,modifier=Modifier.width(64.dp).clickable { open(id) },fontSize=11.sp,
                        color=if(session.track==id) Color.White else tint)
                    Canvas(Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(5.dp)).background(Color(0xFF292D35))
                        .pointerInput(id,p.duration,session.isComposing) {
                            detectTapGestures { point -> if(!session.isComposing) {
                                session.seek(session.snap((point.x/size.width*session.project.duration).roundToLong()))
                                open(id)
                            } }
                        }) {
                        fun x(ms:Long)=ms.toFloat()/p.duration*size.width
                        fun block(start:Long,end:Long) {
                            drawRect(tint.copy(alpha=tint.alpha*.52f),Offset(x(start),1f),Size(max(1f,x(end-start)-2),size.height-2))
                        }
                        if(track!=null) {
                            val duration=((track.trimEnd-track.offset)/track.speed).toLong().coerceAtLeast(1)
                            val end=if(id=="audio") p.duration else min(p.duration,track.place+duration)
                            block(track.place,end)
                            if(peaks.isNotEmpty()) for(i in 0..127) {
                                val ms=track.place+(end-track.place)*i/128
                                val h=peaks[(((ms-track.place)%duration)*peaks.size/duration).toInt().coerceIn(peaks.indices)]*size.height*.47f
                                drawLine(tint,Offset(x(ms),center.y-h),Offset(x(ms),center.y+h),2f)
                            }
                        } else p.clips.forEachIndexed { i,clip ->
                            val start=starts[i]
                            val end=starts[i+1]
                            if(id=="main" || id=="text" && clip.title.isNotEmpty() || id=="overlay" && clip.overlay.isNotEmpty()) block(start,end)
                            if(id=="text") clip.style.captions.forEach { block(start+it.start,start+it.end) }
                            if(id=="main") {
                                if(clip.style.transition!="Cut") drawCircle(Color.White,4.dp.toPx(),Offset(x(end),center.y))
                                clip.style.keys.forEach { drawCircle(tint,2.dp.toPx(),Offset(x(start+it.ms),center.y)) }
                            }
                        }
                        o.markers.forEach { drawLine(Color.Yellow,Offset(x(it),0f),Offset(x(it),size.height),1.dp.toPx()) }
                        drawLine(Color.White,Offset(x(session.position),0f),Offset(x(session.position),size.height),2.dp.toPx())
                    }
                }
            }
        }
    }
}
