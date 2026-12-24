package app.streamforge.ui

import android.content.Context
import com.google.android.gms.tasks.Tasks
import com.google.firebase.auth.FirebaseAuth
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.TimeUnit

private const val creatorBase="https://castdoo-data-api.castdoo-dc.workers.dev/v1/"

private fun editorRequest(path:String,method:String="GET",payload:String?=null,token:String?=null):ByteArray {
    val url=URL(creatorBase+path)
    val c=url.openConnection() as HttpURLConnection
    try {
        c.connectTimeout=6500
        c.readTimeout=12000
        c.instanceFollowRedirects=false
        c.requestMethod=method
        if(token!=null) c.setRequestProperty("Authorization","Bearer $token")
        if(payload!=null) {
            val bytes=payload.toByteArray()
            require(bytes.size<=1048576) { "Draft exceeds 1 MB" }
            c.doOutput=true
            c.setFixedLengthStreamingMode(bytes.size)
            c.setRequestProperty("Content-Type","application/json")
            c.outputStream.use { it.write(bytes) }
        }
        check(c.responseCode in 200..299) { if(c.responseCode==404) "No cloud copy found" else "Service unavailable (${c.responseCode})" }
        return c.inputStream.use { it.readBytes() }
    } finally { c.disconnect() }
}

internal fun EditProject.portable():String {
    val sources=sources().withIndex().associate { it.value to "asset:${it.index}" }
    return remap { sources.getValue(it) }.encode()
}

internal fun cloudEdit(action:String,project:EditProject,account:String):EditProject? {
    val auth=FirebaseAuth.getInstance()
    val user=checkNotNull(auth.currentUser) { "Sign in to use backup" }
    check(account=="creator_beta_"+user.uid)
    val token=checkNotNull(Tasks.await(user.getIdToken(false),12,TimeUnit.SECONDS).token)
    check(auth.currentUser?.uid==user.uid)
    val bytes=editorRequest("editor/backup",action,if(action=="PUT") project.portable() else null,token)
    if (action!="GET") return null
    val restored=EditProject.decode(bytes.toString(Charsets.UTF_8))
    require(restored.sources().all { it.matches(Regex("asset:[0-9]+")) }) { "Unexpected media references" }
    return restored
}

internal data class EditTemplate(val name:String,val ratio:String,val category:String,val times:List<Long>,
    val filter:String,val transition:String,val hash:String="",val id:String="") {
    fun apply(clips:List<EditClip>):EditProject {
        require(clips.size==times.size) { "Choose exactly ${times.size} files" }
        val list=clips.mapIndexed { i,c ->
            val d=times[i]
            c.copy(duration=if(c.image) d else c.duration,end=if(c.image) d else minOf(d,c.duration),
                fill=true,filter=filter,title=if(i==0) name else "",
                style=ClipStyle(transition=if(i==clips.lastIndex) "Cut" else transition,animation="Fade",font="Bold"))
        }
        return EditProject(list,ratio,1080,options=EditOptions(title=name,mbps=14))
    }
}

internal val defaultTemplates=listOf(
    EditTemplate("Clutch replay","9:16","Gaming",listOf(2400,1400,3200),"Vivid","Zoom"),
    EditTemplate("Stream highlights","16:9","Gaming",listOf(3500,2500,4500),"Cool","Flash"),
    EditTemplate("Three moments","9:16","Social",listOf(3000,3000,3000),"Warm","Slide"),
    EditTemplate("Creator intro","1:1","Social",listOf(3000,4500),"Film","Fade")
)

internal fun templateList():List<EditTemplate> {
    val list=mutableListOf<EditTemplate>()
    var cursor=""
    do {
        val root=JSONObject(editorRequest("templates?cursor=$cursor").toString(Charsets.UTF_8))
        val items=root.getJSONArray("items")
        repeat(items.length()) { i ->
            val item=items.getJSONObject(i)
            val id=item.getString("templateId")
            require(id.matches(Regex("[a-z0-9-]{1,64}")))
            list.add(EditTemplate(item.getString("title"),item.getString("aspectRatio"),item.getString("category"),
                List(item.getInt("slotCount").coerceIn(1,20)){0L},item.getString("filter"),item.getString("transition"),
                item.getString("sha256"),id))
        }
        cursor=if(root.isNull("cursor")) "" else root.getString("cursor")
    } while(cursor.isNotEmpty() && list.size in 1..100)
    return list
}

internal fun loadTemplate(context:Context,item:EditTemplate):EditTemplate {
    if (item.hash.isBlank()) return item
    val file=editCache(context,"manifest",item.hash)
    val bytes=if(file.exists() && assetHash(file.readBytes())==item.hash) file.readBytes() else editorRequest("templates/"+item.id)
    require(assetHash(bytes)==item.hash) { "Template changed. Refresh the gallery." }
    val json=JSONObject(bytes.toString(Charsets.UTF_8))
    val slots=json.getJSONArray("slots")
    require(json.getInt("version")==1 && json.getString("templateId")==item.id && slots.length()==item.times.size)
    file.writeBytes(bytes)
    return item.copy(times=List(slots.length()) { slots.getJSONObject(it).getLong("durationMs").coerceIn(200,120000) })
}
