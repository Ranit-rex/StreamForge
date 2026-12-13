package app.streamforge.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.ArrowBack
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.Menu
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Send
import androidx.compose.material.icons.outlined.Tag
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val HubBg = Color(0xFF131313)
private val HubRail = Color(0xFF0C0C0C)
private val HubPanel = Color(0xFF1B1B1B)
private val HubRaised = Color(0xFF252525)
private val HubLine = Color(0xFF343434)
private val HubText = Color(0xFFF4F5F7)
private val HubMuted = Color(0xFF9A9DA5)
private val HubBlue = Color(0xFF6C9FF4)

private data class HubServer(val id:String,val name:String,val description:String,val members:Int,val visibility:String)
private data class HubCategory(val id:String,val name:String,val position:Int)
private data class HubChannel(val id:String,val name:String,val topic:String,val readOnly:Boolean,val categoryId:String)
private data class HubMember(val id:String,val name:String,val role:String,val avatar:String)
private data class HubMessage(val id:String,val text:String,val author:String,val avatar:String,val created:String,val pending:Boolean=false)

private fun JSONArray.toHubServers():List<HubServer> = (0 until length()).mapNotNull { i -> optJSONObject(i)?.let { HubServer(it.optString("id"),it.optString("name"),it.optString("description"),it.optInt("member_count"),it.optString("visibility")) } }
private fun JSONArray.toHubCategories():List<HubCategory> = (0 until length()).mapNotNull { i -> optJSONObject(i)?.let { HubCategory(it.optString("id"),it.optString("name"),it.optInt("position")) } }
private fun JSONArray.toHubChannels():List<HubChannel> = (0 until length()).mapNotNull { i -> optJSONObject(i)?.let { HubChannel(it.optString("id"),it.optString("name"),it.optString("topic"),it.optBoolean("read_only"),it.optString("category_id")) } }
private fun JSONArray.toHubMembers():List<HubMember> = (0 until length()).mapNotNull { i -> optJSONObject(i)?.let { val p=it.optJSONObject("profiles")?:JSONObject(); val r=it.optJSONObject("castdoo_server_roles")?:JSONObject(); HubMember(it.optString("profile_id"),it.optString("nickname").ifBlank { p.optString("display_name").ifBlank { p.optString("username").ifBlank { "CastDoo member" } } },r.optString("name","Member"),p.optString("avatar_url")) } }
private fun JSONArray.toHubMessages():List<HubMessage> = (0 until length()).mapNotNull { i -> optJSONObject(i)?.let { val p=it.optJSONObject("profiles")?:JSONObject(); HubMessage(it.optString("id"),it.optString("content"),p.optString("display_name").ifBlank { p.optString("username").ifBlank { "CastDoo member" } },p.optString("avatar_url"),it.optString("created_at")) } }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CastDooServerHub(onBack: () -> Unit = {}) {
    val context= LocalContext.current
    val scope= rememberCoroutineScope()
    val snack= remember { SnackbarHostState() }
    var servers by remember { mutableStateOf<List<HubServer>>(emptyList()) }
    var selectedServer by remember { mutableStateOf<HubServer?>(null) }
    var categories by remember { mutableStateOf<List<HubCategory>>(emptyList()) }
    var channels by remember { mutableStateOf<List<HubChannel>>(emptyList()) }
    var selectedChannel by remember { mutableStateOf<HubChannel?>(null) }
    var members by remember { mutableStateOf<List<HubMember>>(emptyList()) }
    var messages by remember { mutableStateOf<List<HubMessage>>(emptyList()) }
    var joined by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(true) }
    var busy by remember { mutableStateOf(false) }
    var messageText by remember { mutableStateOf("") }
    var serverDialog by remember { mutableStateOf(false) }
    var channelDialog by remember { mutableStateOf(false) }
    var inviteDialog by remember { mutableStateOf(false) }
    var settingsDialog by remember { mutableStateOf(false) }
    var categoryDialog by remember { mutableStateOf(false) }
    var roleDialog by remember { mutableStateOf(false) }
    var deleteConfirmDialog by remember { mutableStateOf(false) }
    var categoryName by remember { mutableStateOf("") }
    var roleName by remember { mutableStateOf("") }
    var generatedInvite by remember { mutableStateOf("") }
    var membersVisible by remember { mutableStateOf(false) }
    var serverName by remember { mutableStateOf("") }
    var serverDescription by remember { mutableStateOf("") }
    var channelName by remember { mutableStateOf("") }
    var inviteCode by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }

    suspend fun refreshServers() {
        val result=CastDooServerApi.call(context,"list_servers")
        val joinedRows=result.optJSONArray("joined")?:JSONArray()
        val publicRows=result.optJSONArray("servers")?:JSONArray()
        val combined=linkedMapOf<String,HubServer>()
        joinedRows.toHubServers().forEach { combined[it.id]=it }
        publicRows.toHubServers().forEach { combined.putIfAbsent(it.id,it) }
        servers=combined.values.toList()
    }
    suspend fun openServer(server:HubServer) {
        selectedServer=server
        selectedChannel=null
        messages=emptyList()
        val result=CastDooServerApi.call(context,"get_server",CastDooServerApi.params("server_id" to server.id))
        categories=result.optJSONArray("categories")?.toHubCategories().orEmpty()
        channels=result.optJSONArray("channels")?.toHubChannels().orEmpty()
        joined=result.optBoolean("is_member")
        members=emptyList()
    }
    suspend fun refreshMembers() {
        val server=selectedServer?:return
        val people=CastDooServerApi.call(context,"list_members",CastDooServerApi.params("server_id" to server.id))
        members=people.optJSONArray("members")?.toHubMembers().orEmpty()
    }
    suspend fun refreshServerChannels() {
        val server=selectedServer?:return
        val previousChannelId=selectedChannel?.id
        val result=CastDooServerApi.call(context,"get_server",CastDooServerApi.params("server_id" to server.id))
        categories=result.optJSONArray("categories")?.toHubCategories().orEmpty()
        channels=result.optJSONArray("channels")?.toHubChannels().orEmpty()
        if(previousChannelId!=null) selectedChannel=channels.firstOrNull { it.id==previousChannelId }
    }
    suspend fun refreshMessages() {
        val s=selectedServer?:return
        val ch=selectedChannel?:return
        if(!joined)return
        val result=CastDooServerApi.call(context,"list_messages",CastDooServerApi.params("server_id" to s.id,"channel_id" to ch.id,"limit" to 60))
        val latest=result.optJSONArray("messages")?.toHubMessages().orEmpty()
        messages=latest + messages.filter { it.pending }
    }
    LaunchedEffect(Unit) {
        try { refreshServers() } catch(e:Exception) { error=e.message.orEmpty() }
        loading=false
    }
    LaunchedEffect(selectedServer?.id) {
        if(selectedServer!=null) {
            while(true) {
                delay(8000)
                runCatching { refreshServerChannels() }.onFailure { error=it.message.orEmpty() }
            }
        }
    }
    LaunchedEffect(selectedServer?.id, selectedChannel?.id, joined) {
        if(selectedServer!=null && selectedChannel!=null && joined) {
            while(true) {
                runCatching { refreshMessages() }.onFailure { error=it.message.orEmpty() }
                delay(2500)
            }
        }
    }

    Scaffold(containerColor=HubBg,snackbarHost={ SnackbarHost(snack) }) { pad ->
        Column(Modifier.fillMaxSize().padding(pad).background(HubBg)) {
            Row(Modifier.fillMaxWidth().height(56.dp).background(HubPanel).padding(horizontal=12.dp),verticalAlignment=Alignment.CenterVertically) {
                IconButton(onClick=onBack) { Icon(Icons.Outlined.ArrowBack,null,tint=HubText) }
                Column(Modifier.weight(1f)) {
                    Text("CastDoo servers",color=HubText,fontSize=17.sp,fontWeight=FontWeight.Bold)
                    Text("Your communities, channels and members",color=HubMuted,fontSize=11.sp)
                }
                IconButton(onClick={val show=!membersVisible;membersVisible=show;if(show)scope.launch { runCatching { refreshMembers() }.onFailure { error=it.message.orEmpty() } }}) { Icon(Icons.Outlined.Groups,null,tint=if(membersVisible)HubBlue else HubMuted) }
            }
            Row(Modifier.fillMaxSize()) {
                Column(Modifier.width(68.dp).fillMaxHeight().background(HubRail).padding(vertical=10.dp),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(10.dp)) {
                    Box(Modifier.size(46.dp).clip(RoundedCornerShape(16.dp)).background(HubBlue).clickable { selectedServer=null;selectedChannel=null }.padding(4.dp),contentAlignment=Alignment.Center) { Text("CD",color=Color.White,fontWeight=FontWeight.Black) }
                    Box(Modifier.fillMaxWidth().height(1.dp).padding(horizontal=12.dp).background(HubLine))
                    servers.forEach { item ->
                        val active=selectedServer?.id==item.id
                        Box(Modifier.size(46.dp).clip(RoundedCornerShape(if(active)14.dp else 23.dp)).background(if(active)HubBlue else HubRaised).clickable {
                            scope.launch { busy=true;runCatching { openServer(item) }.onFailure { error=it.message.orEmpty() };busy=false }
                        },contentAlignment=Alignment.Center) {
                            Text(item.name.take(1).uppercase(),color=HubText,fontSize=17.sp,fontWeight=FontWeight.Bold)
                        }
                    }
                    Box(Modifier.size(46.dp).clip(CircleShape).background(HubRaised).clickable { serverName="";serverDescription="";serverDialog=true },contentAlignment=Alignment.Center) {
                        Icon(Icons.Outlined.Add,null,tint=Color(0xFF69C99A))
                    }
                }
                Column(Modifier.fillMaxSize().background(HubBg)) {
                    when {
                        loading || busy -> Box(Modifier.fillMaxSize(),contentAlignment=Alignment.Center){CircularProgressIndicator(color=HubBlue)}
                        selectedServer==null -> {
                            Column(Modifier.fillMaxSize().padding(22.dp),verticalArrangement=Arrangement.spacedBy(14.dp)) {
                                Text("Your server space",color=HubText,fontSize=23.sp,fontWeight=FontWeight.Bold)
                                Text("Create a server, join a community, or select one from the left.",color=HubMuted,fontSize=13.sp)
                                Button(onClick={serverDialog=true},modifier=Modifier.fillMaxWidth()) { Icon(Icons.Outlined.Add,null);Spacer(Modifier.width(8.dp));Text("Create server") }
                                OutlinedButton(onClick={inviteDialog=true},modifier=Modifier.fillMaxWidth()) { Text("Join with invite") }
                                Text("Discover servers",color=HubText,fontWeight=FontWeight.SemiBold)
                                LazyColumn(verticalArrangement=Arrangement.spacedBy(8.dp)) {
                                    items(servers,key={it.id}) { item ->
                                        Surface(color=HubPanel,shape=RoundedCornerShape(14.dp),modifier=Modifier.fillMaxWidth().clickable { scope.launch { busy=true;runCatching { openServer(item) }.onFailure { error=it.message.orEmpty() };busy=false } }) {
                                            Column(Modifier.padding(14.dp),verticalArrangement=Arrangement.spacedBy(4.dp)) {
                                                Text(item.name,color=HubText,fontWeight=FontWeight.SemiBold)
                                                Text(item.description.ifBlank { "A CastDoo community" },color=HubMuted,fontSize=12.sp,maxLines=2,overflow=TextOverflow.Ellipsis)
                                                Text("${item.members} members · ${item.visibility}",color=HubMuted,fontSize=10.sp)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        selectedServer!=null && !joined -> Column(Modifier.fillMaxSize().padding(22.dp),verticalArrangement=Arrangement.spacedBy(12.dp)) {
                            Text(selectedServer!!.name,color=HubText,fontSize=23.sp,fontWeight=FontWeight.Bold)
                            Text(selectedServer!!.description,color=HubMuted,fontSize=13.sp)
                            Text("Choose a channel",color=HubText,fontWeight=FontWeight.SemiBold,fontSize=15.sp)
                            LazyColumn(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(6.dp)) {
                                if(categories.isEmpty()) {
                                    items(channels,key={it.id}) { ch ->
                                        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(9.dp)).background(if(selectedChannel?.id==ch.id)HubRaised else HubPanel).clickable { selectedChannel=ch }.padding(13.dp),verticalAlignment=Alignment.CenterVertically) {
                                            Icon(Icons.Outlined.Tag,null,tint=HubMuted,modifier=Modifier.size(17.dp));Spacer(Modifier.width(10.dp))
                                            Column(Modifier.weight(1f)) { Text(ch.name,color=HubText,fontWeight=FontWeight.Medium);if(ch.topic.isNotBlank())Text(ch.topic,color=HubMuted,fontSize=10.sp,maxLines=1) }
                                        }
                                    }
                                } else {
                                    categories.sortedBy { it.position }.forEach { category ->
                                        item(key="preview-category-" + category.id) { Text(category.name.uppercase(),color=HubMuted,fontSize=10.sp,fontWeight=FontWeight.Bold,modifier=Modifier.padding(top=10.dp,bottom=4.dp)) }
                                        items(channels.filter { it.categoryId==category.id },key={it.id}) { ch ->
                                            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(9.dp)).background(if(selectedChannel?.id==ch.id)HubRaised else HubPanel).clickable { selectedChannel=ch }.padding(13.dp),verticalAlignment=Alignment.CenterVertically) {
                                                Icon(Icons.Outlined.Tag,null,tint=HubMuted,modifier=Modifier.size(17.dp));Spacer(Modifier.width(10.dp))
                                                Column(Modifier.weight(1f)) { Text(ch.name,color=HubText,fontWeight=FontWeight.Medium);if(ch.topic.isNotBlank())Text(ch.topic,color=HubMuted,fontSize=10.sp,maxLines=1) }
                                            }
                                        }
                                    }
                                }
                            }
                            Text(selectedChannel?.let { "Selected channel: #${it.name}" } ?: "Join to open channels and take part in conversations.",color=HubMuted,fontSize=12.sp)
                            Button(onClick={scope.launch { busy=true;runCatching { CastDooServerApi.call(context,"join_server",CastDooServerApi.params("server_id" to selectedServer!!.id));joined=true;openServer(selectedServer!!);refreshServers() }.onFailure { error=it.message.orEmpty() };busy=false }},modifier=Modifier.fillMaxWidth()) { Text("Join server") }
                        }
                        selectedServer!=null && selectedChannel==null -> {
                            Row(Modifier.fillMaxWidth().background(HubPanel).padding(14.dp),verticalAlignment=Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) { Text(selectedServer!!.name,color=HubText,fontWeight=FontWeight.Bold,fontSize=17.sp);Text("${selectedServer!!.members} members",color=HubMuted,fontSize=11.sp) }
                                IconButton(onClick={channelDialog=true}) { Icon(Icons.Outlined.Add,null,tint=HubBlue) }
                                IconButton(onClick={val show=!membersVisible;membersVisible=show;if(show)scope.launch { runCatching { refreshMembers() }.onFailure { error=it.message.orEmpty() } }}) { Icon(Icons.Outlined.Groups,null,tint=HubMuted) }
                                IconButton(onClick={scope.launch { runCatching { refreshServerChannels() }.onFailure { error=it.message.orEmpty() } }}) { Icon(Icons.Outlined.Refresh,null,tint=HubMuted) }
                                IconButton(onClick={serverName=selectedServer!!.name;serverDescription=selectedServer!!.description;settingsDialog=true}) { Icon(Icons.Outlined.Menu,null,tint=HubMuted) }
                            }
                            LazyColumn(Modifier.weight(1f).padding(12.dp),verticalArrangement=Arrangement.spacedBy(6.dp)) {
                                if(categories.isEmpty()) {
                                    item { Text("CHANNELS",color=HubMuted,fontSize=10.sp,fontWeight=FontWeight.Bold,modifier=Modifier.padding(vertical=8.dp)) }
                                    items(channels,key={it.id}) { ch ->
                                        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(9.dp)).background(HubPanel).clickable { selectedChannel=ch }.padding(13.dp),verticalAlignment=Alignment.CenterVertically) {
                                            Icon(Icons.Outlined.Tag,null,tint=HubMuted,modifier=Modifier.size(17.dp));Spacer(Modifier.width(10.dp))
                                            Column(Modifier.weight(1f)) { Text(ch.name,color=HubText,fontWeight=FontWeight.Medium);if(ch.topic.isNotBlank())Text(ch.topic,color=HubMuted,fontSize=10.sp,maxLines=1) }
                                        }
                                    }
                                } else {
                                    categories.sortedBy { it.position }.forEach { category ->
                                        item(key="category-" + category.id) { Text(category.name.uppercase(),color=HubMuted,fontSize=10.sp,fontWeight=FontWeight.Bold,modifier=Modifier.padding(top=12.dp,bottom=5.dp)) }
                                        items(channels.filter { it.categoryId==category.id },key={it.id}) { ch ->
                                            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(9.dp)).background(HubPanel).clickable { selectedChannel=ch }.padding(13.dp),verticalAlignment=Alignment.CenterVertically) {
                                                Icon(Icons.Outlined.Tag,null,tint=HubMuted,modifier=Modifier.size(17.dp));Spacer(Modifier.width(10.dp))
                                                Column(Modifier.weight(1f)) { Text(ch.name,color=HubText,fontWeight=FontWeight.Medium);if(ch.topic.isNotBlank())Text(ch.topic,color=HubMuted,fontSize=10.sp,maxLines=1) }
                                            }
                                        }
                                    }
                                    val uncategorized=channels.filter { ch -> categories.none { it.id==ch.categoryId } }
                                    if(uncategorized.isNotEmpty()) {
                                        item(key="category-uncategorized") { Text("OTHER CHANNELS",color=HubMuted,fontSize=10.sp,fontWeight=FontWeight.Bold,modifier=Modifier.padding(top=12.dp,bottom=5.dp)) }
                                        items(uncategorized,key={it.id}) { ch ->
                                            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(9.dp)).background(HubPanel).clickable { selectedChannel=ch }.padding(13.dp),verticalAlignment=Alignment.CenterVertically) {
                                                Icon(Icons.Outlined.Tag,null,tint=HubMuted,modifier=Modifier.size(17.dp));Spacer(Modifier.width(10.dp))
                                                Column(Modifier.weight(1f)) { Text(ch.name,color=HubText,fontWeight=FontWeight.Medium);if(ch.topic.isNotBlank())Text(ch.topic,color=HubMuted,fontSize=10.sp,maxLines=1) }
                                            }
                                        }
                                    }
                                }
                                item { OutlinedButton(onClick={channelDialog=true},modifier=Modifier.fillMaxWidth()) { Icon(Icons.Outlined.Add,null);Text("Add channel") } }
                            }
                        }
                        selectedServer!=null && selectedChannel!=null -> {
                            Row(Modifier.fillMaxWidth().background(HubPanel).padding(horizontal=8.dp,vertical=6.dp),verticalAlignment=Alignment.CenterVertically) {
                                IconButton(onClick={selectedChannel=null;membersVisible=false}) { Icon(Icons.Outlined.Menu,null,tint=HubMuted) }
                                Column(Modifier.weight(1f)) { Text("# ${selectedChannel!!.name}",color=HubText,fontWeight=FontWeight.Bold);Text(selectedChannel!!.topic,color=HubMuted,fontSize=10.sp,maxLines=1) }
                                IconButton(onClick={val show=!membersVisible;membersVisible=show;if(show)scope.launch { runCatching { refreshMembers() }.onFailure { error=it.message.orEmpty() } }}) { Icon(Icons.Outlined.Groups,null,tint=if(membersVisible)HubBlue else HubMuted) }
                            }
                            if(membersVisible) {
                                LazyColumn(Modifier.weight(1f).padding(12.dp),verticalArrangement=Arrangement.spacedBy(6.dp)) {
                                    items(members,key={it.id}) { m -> Surface(color=HubPanel,shape=RoundedCornerShape(10.dp)) { Row(Modifier.fillMaxWidth().padding(11.dp),verticalAlignment=Alignment.CenterVertically) { Box(Modifier.size(32.dp).clip(CircleShape).background(HubRaised),contentAlignment=Alignment.Center){Text(m.name.take(1).uppercase(),color=HubText)};Spacer(Modifier.width(9.dp));Column(Modifier.weight(1f)){Text(m.name,color=HubText,fontSize=13.sp);Text(m.role,color=HubMuted,fontSize=10.sp)} } } }
                                }
                            } else {
                                LazyColumn(Modifier.weight(1f).padding(horizontal=12.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) {
                                    if(messages.isEmpty()) item { Box(Modifier.fillMaxWidth().padding(top=36.dp),contentAlignment=Alignment.Center){Text("This is the beginning of #${selectedChannel!!.name}",color=HubMuted,fontSize=13.sp)} }
                                    items(messages,key={it.id}) { m ->
                                        Column(Modifier.fillMaxWidth().padding(vertical=4.dp)) {
                                            Row(verticalAlignment=Alignment.CenterVertically) { Text(m.author,color=HubText,fontWeight=FontWeight.SemiBold,fontSize=12.sp);Spacer(Modifier.width(8.dp));Text(runCatching { SimpleDateFormat("HH:mm",Locale.getDefault()).format(Date(java.time.Instant.parse(m.created).toEpochMilli())) }.getOrDefault(""),color=HubMuted,fontSize=9.sp) }
                                            Text(m.text,color=HubText,fontSize=14.sp,lineHeight=20.sp)
                                        }
                                    }
                                }
                                Row(Modifier.fillMaxWidth().background(HubPanel).padding(9.dp),verticalAlignment=Alignment.CenterVertically) {
                                    BasicTextField(value=messageText,onValueChange={messageText=it.take(4000)},modifier=Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).background(HubRaised).padding(horizontal=13.dp,vertical=12.dp),textStyle=androidx.compose.ui.text.TextStyle(color=HubText,fontSize=14.sp),decorationBox={ inner -> Box { if(messageText.isEmpty())Text(if(selectedChannel!!.readOnly)"Read only channel" else "Message #${selectedChannel!!.name}",color=HubMuted,fontSize=13.sp);inner() } },enabled=!selectedChannel!!.readOnly)
                                    IconButton(enabled=messageText.isNotBlank()&&!selectedChannel!!.readOnly,onClick={val body=messageText.trim();val sid=selectedServer!!.id;val cid=selectedChannel!!.id;val pendingId="pending-"+java.util.UUID.randomUUID().toString();val optimistic=HubMessage(pendingId,body,"You","",java.time.Instant.now().toString(),true);messages=messages+optimistic;messageText="";scope.launch { runCatching { val response=CastDooServerApi.call(context,"send_message",CastDooServerApi.params("server_id" to sid,"channel_id" to cid,"content" to body));val saved=response.optJSONObject("message")?.let { JSONArray().put(it).toHubMessages().firstOrNull() };messages=if(saved!=null)messages.map { if(it.id==pendingId)saved else it } else messages.filterNot { it.id==pendingId } }.onFailure { messages=messages.filterNot { it.id==pendingId };error=it.message.orEmpty();snack.showSnackbar(error) } }}) { Icon(Icons.Outlined.Send,null,tint=HubBlue) }
                                }
                            }
                        }
                    }
                }
            }
            if(error.isNotBlank()) Text(error,Modifier.fillMaxWidth().background(Color(0xFF3A2020)).padding(8.dp),color=Color(0xFFFFB7B7),fontSize=11.sp,maxLines=2)
        }
    }
    if(serverDialog) AlertDialog(onDismissRequest={serverDialog=false},title={Text("Create server")},text={Column(verticalArrangement=Arrangement.spacedBy(8.dp)){OutlinedTextField(serverName,{serverName=it.take(80)},label={Text("Server name")},singleLine=true);OutlinedTextField(serverDescription,{serverDescription=it.take(500)},label={Text("Description")},minLines=2)}},confirmButton={TextButton(enabled=!busy,onClick={scope.launch { busy=true;runCatching { val r=CastDooServerApi.call(context,"create_server",CastDooServerApi.params("name" to serverName,"description" to serverDescription));serverDialog=false;refreshServers();val s=r.optJSONObject("server")?:throw IllegalStateException("Server created but details were not returned");val item=HubServer(s.optString("id"),s.optString("name"),s.optString("description"),1,s.optString("visibility"));openServer(item);snack.showSnackbar("Server created successfully") }.onFailure { error=it.message.orEmpty();snack.showSnackbar(error) };busy=false }}){Text(if(busy)"Creating…" else "Create")}},dismissButton={TextButton(onClick={serverDialog=false}){Text("Cancel")}})
    if(channelDialog) AlertDialog(onDismissRequest={channelDialog=false},title={Text("Create text channel")},text={OutlinedTextField(channelName,{channelName=it.take(64)},label={Text("Channel name")},singleLine=true)},confirmButton={TextButton(enabled=!busy,onClick={val requestedName=channelName.trim();if(requestedName.isNotBlank()){val pendingId="pending-"+java.util.UUID.randomUUID().toString();val pending=HubChannel(pendingId,requestedName,"",false,"");channels=channels+pending;channelName="";channelDialog=false;scope.launch { busy=true;runCatching { val response=CastDooServerApi.call(context,"create_channel",CastDooServerApi.params("server_id" to selectedServer?.id,"name" to requestedName));val ch=response.optJSONObject("channel")?:throw IllegalStateException("Channel response missing");val item=HubChannel(ch.optString("id"),ch.optString("name"),ch.optString("topic"),ch.optBoolean("read_only"),ch.optString("category_id"));channels=channels.map { if(it.id==pendingId)item else it };snack.showSnackbar("Channel #"+item.name+" created successfully") }.onFailure { channels=channels.filterNot { it.id==pendingId };channelName=requestedName;channelDialog=true;error=it.message.orEmpty();snack.showSnackbar(error) };busy=false }}}){Text(if(busy)"Creating…" else "Create")}},dismissButton={TextButton(onClick={channelDialog=false}){Text("Cancel")}})
    if(inviteDialog) AlertDialog(onDismissRequest={inviteDialog=false},title={Text("Join with invite")},text={OutlinedTextField(inviteCode,{inviteCode=it.take(16)},label={Text("Invite code")},singleLine=true)},confirmButton={TextButton(onClick={scope.launch { busy=true;runCatching { val r=CastDooServerApi.call(context,"join_invite",CastDooServerApi.params("code" to inviteCode));val sid=r.optString("server_id");refreshServers();val item=servers.firstOrNull{it.id==sid};if(item!=null)openServer(item);inviteDialog=false }.onFailure { error=it.message.orEmpty() };busy=false }}){Text("Join")}},dismissButton={TextButton(onClick={inviteDialog=false}){Text("Cancel")}})
    if(settingsDialog) AlertDialog(onDismissRequest={settingsDialog=false},title={Text("Server settings")},text={Column(verticalArrangement=Arrangement.spacedBy(8.dp)){OutlinedTextField(serverName,{serverName=it.take(80)},label={Text("Server name")},singleLine=true);OutlinedTextField(serverDescription,{serverDescription=it.take(500)},label={Text("Description")},minLines=2);TextButton(onClick={scope.launch { runCatching { val r=CastDooServerApi.call(context,"create_invite",CastDooServerApi.params("server_id" to selectedServer!!.id));generatedInvite=r.optJSONObject("invite")?.optString("code").orEmpty() }.onFailure { error=it.message.orEmpty() } }}){Text("Create invite")};if(generatedInvite.isNotBlank())Text("Invite code: $generatedInvite",color=HubBlue);TextButton(onClick={settingsDialog=false;categoryName="";categoryDialog=true}){Text("Create category")};TextButton(onClick={settingsDialog=false;roleName="";roleDialog=true}){Text("Create role")};TextButton(onClick={scope.launch { runCatching { CastDooServerApi.call(context,"leave_server",CastDooServerApi.params("server_id" to selectedServer!!.id));selectedServer=null;selectedChannel=null;settingsDialog=false;refreshServers() }.onFailure { error=it.message.orEmpty() } }}){Text("Leave server")};TextButton(onClick={settingsDialog=false;deleteConfirmDialog=true}){Text("Delete server",color=Color(0xFFE47B7B))}}},confirmButton={TextButton(onClick={scope.launch { runCatching { CastDooServerApi.call(context,"update_server",CastDooServerApi.params("server_id" to selectedServer!!.id,"name" to serverName,"description" to serverDescription));settingsDialog=false;refreshServers();openServer(selectedServer!!) }.onFailure { error=it.message.orEmpty() } }}){Text("Save")}},dismissButton={TextButton(onClick={settingsDialog=false}){Text("Close")}})
    if(categoryDialog) AlertDialog(onDismissRequest={categoryDialog=false},title={Text("Create category")},text={OutlinedTextField(categoryName,{categoryName=it.take(50)},label={Text("Category name")},singleLine=true)},confirmButton={TextButton(onClick={scope.launch { runCatching { CastDooServerApi.call(context,"create_category",CastDooServerApi.params("server_id" to selectedServer!!.id,"name" to categoryName));categoryDialog=false;openServer(selectedServer!!) }.onFailure { error=it.message.orEmpty() } }}){Text("Create")}},dismissButton={TextButton(onClick={categoryDialog=false}){Text("Cancel")}})
    if(roleDialog) AlertDialog(onDismissRequest={roleDialog=false},title={Text("Create role")},text={OutlinedTextField(roleName,{roleName=it.take(32)},label={Text("Role name")},singleLine=true)},confirmButton={TextButton(onClick={scope.launch { runCatching { CastDooServerApi.call(context,"create_role",CastDooServerApi.params("server_id" to selectedServer!!.id,"name" to roleName));roleDialog=false;openServer(selectedServer!!) }.onFailure { error=it.message.orEmpty() } }}){Text("Create")}},dismissButton={TextButton(onClick={roleDialog=false}){Text("Cancel")}})
    if(deleteConfirmDialog) AlertDialog(onDismissRequest={deleteConfirmDialog=false},title={Text("Delete server?")},text={Text("This will remove the server from discovery and close access to its channels.")},confirmButton={TextButton(onClick={scope.launch { runCatching { CastDooServerApi.call(context,"delete_server",CastDooServerApi.params("server_id" to selectedServer!!.id));selectedServer=null;selectedChannel=null;deleteConfirmDialog=false;refreshServers() }.onFailure { error=it.message.orEmpty() } }}){Text("Delete")}},dismissButton={TextButton(onClick={deleteConfirmDialog=false}){Text("Cancel")}})
}
