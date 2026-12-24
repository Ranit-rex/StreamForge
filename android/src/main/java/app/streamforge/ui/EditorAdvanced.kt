package app.streamforge.ui

import android.net.Uri
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.*
import kotlin.math.*

@Composable
private fun Choices(values:String,current:String,set:(String)->Unit) {
    ToolRow {
        values.split("|").forEach { name -> ToolButton(name,current==name) { set(name) } }
    }
}

@Composable
internal fun ExtraTools(s:EditorSession,tool:String,pick:(String)->Unit,scope:CoroutineScope) {
    val c=s.current ?: return
    val p=s.project
    val o=p.options
    val a=c.style
    val context=LocalContext.current
    val t=s.localTime()
    when(tool) {
        "Edit" -> {
            ToolRow {
                ToolButton("Replace") { pick("replace") }
                if(!c.image && a.freezeAt<0) {
                    ToolButton("Freeze 3s") { scope.launch { s.busy("Capturing frame…") { s.freeze() } } }
                    ToolButton("Reverse",a.reverse) { s.style(a.copy(reverse=!a.reverse)) }
                    ToolButton("720p proxy") {
                        scope.launch { s.busy("Making preview proxy…") { createProxy(context,c.uri); s.problem="Preview proxy ready" } }
                    }
                }
            }
            if(a.reverse) Text("Reverse playback uses muted video. Frame seeking may be slower.",color=editMuted,fontSize=13.sp)
            if(!c.image) {
                val info by produceState("",c.uri,s.refresh) {
                    value=withContext(Dispatchers.IO) {
                        runCatching {
                            val v=inspectSource(context,Uri.parse(c.uri))
                            val proxy=if(previewSource(context,c.uri)!=c.uri) "   ·   Proxy" else ""
                            "${v.width} × ${v.height}   ·   ${v.fps} fps   ·   ${v.codec.substringAfter('/')}   ·   ${v.channels} ch$proxy"
                        }.getOrDefault("")
                    }
                }
                if(info.isNotBlank()) Text(info,color=editMuted,fontSize=12.sp)
            }
            Text("Transition to next clip",fontSize=13.sp,modifier=Modifier.padding(top=8.dp))
            Choices("Cut|Fade|Slide|Zoom|Flash",a.transition) { s.style(a.copy(transition=it)) }
        }
        "Canvas" -> {
            Text("Drag to move • Pinch to resize • Twist to rotate",color=editMuted,fontSize=12.sp)
            Adjust("Crop sides",a.cropX,0f..0.9f,s){s.style(a.copy(cropX=it),true)}
            Adjust("Crop top/bottom",a.cropY,0f..0.9f,s){s.style(a.copy(cropY=it),true)}
            ToolButton("Reset framing"){s.style(a.copy(cropX=0f,cropY=0f,keys=emptyList()))}
            ToolRow {
                listOf("Black","White","Blur").forEach { name ->
                    ToolButton(name,o.background==name){s.options(o.copy(background=name,backgroundUri=""))}
                }
                ToolButton("Image",o.background=="Image"){pick("backdrop")}
                ToolButton("Guides",s.guides){s.guides=!s.guides}
            }
        }
        "Motion" -> {
            val k=a.at(t)
            val has=a.keys.any { it.ms==t }
            Text("Drag, pinch or rotate the preview to set a keyframe.",fontSize=13.sp,color=editMuted)
            ToolRow {
                ToolButton(if(has) "Remove key" else "Add key",has) {
                    if(has) s.style(a.copy(keys=a.keys.filterNot { it.ms==t })) else s.putKey(k)
                }
                ToolButton("Ease out",k.ease) {s.putKey(k.copy(ease=!k.ease))}
                ToolButton("Guides",s.guides) {s.guides=!s.guides}
                ToolButton("Clear keys") {s.style(a.copy(keys=emptyList()))}
            }
            ToolRow { a.keys.forEach { key-> ToolButton(editorClock(key.ms),key.ms==t) {
                s.seek(p.startOf(s.index)+key.ms.coerceAtMost(c.length-1))
            } } }
            Adjust("Scale",k.scale,.1f..8f,s){s.putKey(k.copy(scale=it),true)}
            Adjust("Rotation",k.rotation,-180f..180f,s){s.putKey(k.copy(rotation=it),true)}
            Adjust("X",k.x,0f..1f,s){s.putKey(k.copy(x=it),true)}
            Adjust("Y",k.y,0f..1f,s){s.putKey(k.copy(y=it),true)}
        }
        "Speed" -> if(!c.image && a.freezeAt<0) {
            var rates by remember(c.id) { mutableStateOf(listOf(1f,3f,.3f,1f)) }
            var expand by remember(c.id) { mutableStateOf(a.rates.isNotEmpty()) }
            ToolRow {
                ToolButton("Pitch lock",a.pitchLock) { s.style(a.copy(pitchLock=!a.pitchLock)) }
                ToolButton("Speed curve",expand) { expand=!expand }
                ToolButton("Normal") { s.edit(c.copy(speed=1f,style=a.copy(rates=emptyList())),resetHead=true) }
            }
            if(expand) {
                rates.forEachIndexed { i,v ->
                    Adjust("${listOf("In","Bend 1","Bend 2","Out")[i]}  ${(v*10).roundToInt()/10f}×",v,.1f..8f,s) {
                        rates=rates.toMutableList().apply { set(i,it) }
                    }
                }
                ToolButton("Apply curve",a.rates.isNotEmpty()) {
                    s.edit(c.copy(speed=1f,style=a.copy(rates=rateCurve(c.end-c.start,rates))),resetHead=true)
                }
            }
        }
        "Effects" -> {
            Choices("None|Glitch|Shake|RGB split|Blur",a.effect) {s.style(a.copy(effect=it))}
            Text("Mask and cutout",fontSize=14.sp)
            Choices("None|Circle|Rectangle|Linear|Mirror|Green screen",a.mask) {s.style(a.copy(mask=it))}
            ToolRow {
                ToolButton("Person cutout",a.cutout){s.style(a.copy(cutout=!a.cutout))}
                ToolButton("Invert mask",a.invert){s.style(a.copy(invert=!a.invert))}
            }
            if(a.mask!="None" || a.cutout) Adjust("Feather",a.feather,.002f..0.45f,s){s.style(a.copy(feather=it),true)}
            if(a.cutout) Text("Runs on this device. Complex clips can take longer to render.",color=editMuted,fontSize=13.sp)
        }
        "Filters" -> ToolRow {
            ToolButton("Import .cube",a.lut.isNotBlank()){pick("lut")}
            if(a.lut.isNotBlank()) ToolButton("Remove LUT"){s.style(a.copy(lut=""))}
        }
        "Captions" -> CaptionsPanel(s,scope)
        "Text" -> {
            Text("Typography",fontSize=14.sp)
            Choices("Sans|Bold|Serif|Mono",a.font){s.style(a.copy(font=it))}
            Choices("Plain|Box|Pill|Shadow|Outline",a.decoration){s.style(a.copy(decoration=it))}
            Choices("Left|Center|Right",a.align){s.style(a.copy(align=it))}
            Choices("Still|Fade|Slide|Pop|Pulse",a.animation){s.style(a.copy(animation=it))}
            Adjust("Horizontal",a.titleX,0f..1f,s){s.style(a.copy(titleX=it),true)}
            Adjust("Opacity",a.opacity,.05f..1f,s){s.style(a.copy(opacity=it),true)}
            Adjust("Spacing",a.spacing,-.05f..0.35f,s){s.style(a.copy(spacing=it),true)}
            ToolButton("Style all captions") {
                s.change(p.copy(clips=p.clips.map { v-> v.copy(titleSize=c.titleSize,titleColor=c.titleColor,titleY=c.titleY,
                    style=v.style.copy(font=a.font,decoration=a.decoration,animation=a.animation,align=a.align,
                        spacing=a.spacing,opacity=a.opacity,titleX=a.titleX)) }))
            }
        }
        "Audio" -> AudioPanel(s,pick,scope)
        "Tracks" -> {
            listOf("main" to "Video","text" to "Text","overlay" to "Overlay","audio" to "Audio","voice" to "Voiceover","sfx" to "SFX").forEach { (id,name)->
                Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                    Text(name,Modifier.weight(1f))
                    ToolButton(if(id in o.locked) "Unlock" else "Lock",id in o.locked) {
                        s.options(o.copy(locked=if(id in o.locked) o.locked-id else o.locked+id))
                    }
                    Spacer(Modifier.width(8.dp))
                    val visual=id=="text" || id=="overlay"
                    ToolButton(if(visual) "Hide" else "Mute",id in o.muted) {
                        s.options(o.copy(muted=if(id in o.muted) o.muted-id else o.muted+id))
                    }
                }
            }
            ToolRow { o.markers.forEach { ms->ToolButton(editorClock(ms),abs(ms-s.position)<80){s.seek(ms)} } }
            ToolButton("Clear markers"){s.options(o.copy(markers=emptyList()))}
        }
    }
}

@Composable
private fun CaptionsPanel(s:EditorSession,scope:CoroutineScope) {
    val c=s.current ?:return
    val a=c.style
    val t=s.localTime()
    val lines=a.captions
    val cur=lines.firstOrNull { t>=it.start && t<it.end }
    val next=lines.firstOrNull { it.start>t }
    val focus=LocalFocusManager.current
    var text by remember(c.id,cur){mutableStateOf(cur?.text.orEmpty())}
    fun save(items:List<Caption>) {
        focus.clearFocus()
        s.style(a.copy(captions=items.sortedBy { it.start }))
    }
    ToolRow {
        SpeechTools(s,false,scope)
        ToolButton("Clear captions",enabled=lines.isNotEmpty()){save(emptyList())}
    }
    OutlinedTextField(text,{text=it.take(300)},modifier=Modifier.fillMaxWidth().onFocusChanged { s.isComposing=it.isFocused; if(it.isFocused) s.pause() },
        placeholder={Text("Caption at ${editorClock(t)}")},maxLines=4)
    ToolRow {
        ToolButton(if(cur==null) "Add line" else "Update",enabled=text.isNotBlank()) {
            if(cur!=null) save(lines-cur+cur.copy(text=text.trim()))
            else save(lines+Caption(t,minOf(c.length,t+3000,next?.start ?: c.length),text.trim()))
        }
        if(cur!=null) {
            ToolButton("Split",enabled=t>cur.start) { save(lines-cur+cur.copy(end=t)+cur.copy(start=t)) }
            if(next!=null) ToolButton("Merge next") { save(lines-cur-next+cur.copy(end=next.end,text=cur.text+" "+next.text)) }
            ToolButton("Delete") { save(lines-cur) }
        }
    }
    if(cur!=null && cur.end-cur.start>1) {
        val left=lines.lastOrNull { it.end<=cur.start }?.end ?: 0L
        val right=next?.start ?: c.length
        Adjust("In ${editorClock(cur.start)}",cur.start.toFloat(),left.toFloat()..max(left,cur.end-1).toFloat(),s) {
            s.style(a.copy(captions=lines.map { line->if(line==cur) line.copy(start=it.roundToLong().coerceAtMost(cur.end-1)) else line }),true)
        }
        Adjust("Out ${editorClock(cur.end)}",cur.end.toFloat(),(cur.start+1).toFloat()..max(right,cur.start+1).toFloat(),s) {
            s.style(a.copy(captions=lines.map { line->if(line==cur) line.copy(end=it.roundToLong().coerceAtLeast(cur.start+1)) else line }),true)
        }
    }
    Text("Use Text to style captions. Tap a time to jump.",color=editMuted,fontSize=13.sp)
    ToolRow { lines.take(200).forEach { line ->
        ToolButton(editorClock(line.start),cur==line){focus.clearFocus();s.seek(s.project.startOf(s.index)+line.start)}
    } }
}

@Composable
internal fun AudioPanel(s:EditorSession,pick:(String)->Unit,scope:CoroutineScope) {
    val p=s.project
    val o=p.options
    val c=s.current ?:return
    val a=c.style
    val role=s.track
    val lane=when(role) { "voice" ->o.voice; "sfx" ->o.sfx; "audio"->p.audio;else->null }
    fun update(item:EditTrack?,continuous:Boolean=false) {
        when(role) {
            "voice" -> s.options(o.copy(voice=item),continuous)
            "sfx" -> s.options(o.copy(sfx=item),continuous)
            "audio" -> s.change(p.copy(audio=item),continuous=continuous)
        }
    }
    ToolRow {
        listOf("main" to "Original","audio" to "Music","voice" to "Voice","sfx" to "SFX").forEach { (id,name)->
            ToolButton(name,id==role){s.track=id}
        }
    }
    if(s.locked) {
        ToolButton("Unlock track"){s.options(o.copy(locked=o.locked-role))}
        return
    }
    if(role=="main") {
        if(c.image || a.reverse) Text("No source audio on this clip.")
        else {
            Adjust("Volume ${(c.volume*100).roundToInt()}%",c.volume,0f..2f,s){s.edit(c.copy(volume=it),true)}
            ToolRow {
                ToolButton("Mute",c.volume==0f){s.edit(c.copy(volume=if(c.volume==0f) 1f else 0f))}
                ToolButton("Fade",a.fadeAudio) {s.style(a.copy(fadeAudio=!a.fadeAudio))}
                ToolButton("Noise gate",a.gate) {s.style(a.copy(gate=!a.gate))}
            }
            Choices("Natural|Deep|High|Radio",a.voice){s.style(a.copy(voice=it))}
        }
        return
    }
    ToolRow {
        ToolButton(if(lane==null) "Import" else "Replace"){pick(role)}
        if(role=="voice") SpeechTools(s,true,scope)
        if(role=="audio") {
            ToolButton("Extract from video") { pick("extract") }
            ToolButton("Duck under voice",o.duck){s.options(o.copy(duck=!o.duck))}
        }
        if(lane!=null) ToolButton("Delete"){update(null)}
    }
    if(lane==null) return
    if(role=="audio") Text("Music repeats from the selected start point.",fontSize=13.sp,color=editMuted)
    ToolRow {
        ToolButton("Start here") {update(lane.copy(place=s.position))}
        ToolButton("Fade",lane.fade){update(lane.copy(fade=!lane.fade))}
        ToolButton("Beat marker"){s.mark()}
        ToolButton("Reset trim"){update(lane.copy(offset=0L,trimEnd=lane.duration,place=0L))}
    }
    Adjust("Volume ${(lane.gain*100).roundToInt()}%",lane.gain,0f..2f,s){update(lane.copy(gain=it),true)}
    Adjust("Start ${editorClock(lane.place)}",lane.place.toFloat(),0f..p.duration.toFloat(),s){update(lane.copy(place=it.roundToLong()),true)}
    Adjust("Trim ${editorClock(lane.offset)}",lane.offset.toFloat(),0f..(lane.trimEnd-1).toFloat(),s){
        update(lane.copy(offset=it.roundToLong().coerceIn(0,lane.trimEnd-1)),true)
    }
    Adjust("End ${editorClock(lane.trimEnd)}",lane.trimEnd.toFloat(),(lane.offset+1).toFloat()..lane.duration.toFloat(),s){
        update(lane.copy(trimEnd=it.roundToLong().coerceIn(lane.offset+1,lane.duration)),true)
    }
    Adjust("Speed ${(lane.speed*100).roundToInt()}%",lane.speed,.25f..4f,s){update(lane.copy(speed=it),true)}
}
