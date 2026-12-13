import { createClient } from "https://esm.sh/@supabase/supabase-js@2.117.3";
const CONFIG={
  firebaseApiKey:"AIzaSyBuNI9MYuqU341vJRiZ0liOihad_N3XkEY",
  firebaseProjectId:"castdoo",
  googleClientId:"464964505379-adhjuamik8b98s9fhmg0ggpmbm6q12d9.apps.googleusercontent.com",
  supabaseUrl:"https://gpqvxqtqqsqfheecermk.supabase.co",
  supabaseKey:"sb_publishable_E0oh5JkKpt69FrB4_1V_AQ_9uXgOgVr",
  serversUrl:"https://gpqvxqtqqsqfheecermk.supabase.co/functions/v1/castdoo-servers"
};
const realtimeClient=createClient(CONFIG.supabaseUrl,CONFIG.supabaseKey,{auth:{persistSession:false,autoRefreshToken:false,detectSessionInUrl:false}});
const $=id=>document.getElementById(id);
const state={session:null,servers:[],selectedServer:null,selectedChannel:null,channels:[],categories:[],roles:[],members:[],memberCursor:null,legacyImportPending:false,realtimeSubscribed:false,messages:[],poll:null,realtimeChannel:null,dialogAction:null,busy:false,isMember:false,currentProfileId:null};
const storageKey="castdoo.community.session";
function saveSession(session){state.session=session;sessionStorage.setItem(storageKey,JSON.stringify(session));}
function readSession(){try{const s=JSON.parse(sessionStorage.getItem(storageKey)||"null");if(s?.token&&s?.refreshToken)return s;}catch{}return null;}
function setMessage(id,text){$(id).textContent=text||"";}
function showLogin(error=""){ $("loginView").hidden=false;$("appView").hidden=true;$("signOut").hidden=true;$("joinInviteTop").hidden=true;setMessage("loginError",error);}
function showApp(){ $("loginView").hidden=true;$("appView").hidden=false;$("signOut").hidden=false;$("joinInviteTop").hidden=false;if(matchMedia("(max-width: 760px)").matches)$("appView").classList.add("show-panel");}
async function firebasePassword(email,password){
 const response=await fetch("https://identitytoolkit.googleapis.com/v1/accounts:signInWithPassword?key="+CONFIG.firebaseApiKey,{method:"POST",headers:{"content-type":"application/json"},body:JSON.stringify({email,password,returnSecureToken:true})});
 const data=await response.json();if(!response.ok)throw new Error(data.error?.message||"FIREBASE_SIGN_IN_FAILED");
 return {provider:"firebase",token:data.idToken,refreshToken:data.refreshToken,expiresAt:Date.now()+Number(data.expiresIn||3600)*1000,email:data.email};
}
async function supabasePassword(email,password){
 const response=await fetch(CONFIG.supabaseUrl+"/auth/v1/token?grant_type=password",{method:"POST",headers:{"content-type":"application/json",apikey:CONFIG.supabaseKey},body:JSON.stringify({email,password})});
 const data=await response.json();if(!response.ok)throw new Error(data.msg||data.message||data.error_description||"SUPABASE_SIGN_IN_FAILED");
 return {provider:"supabase",token:data.access_token,refreshToken:data.refresh_token,expiresAt:Date.now()+Number(data.expires_in||3600)*1000,email:data.user?.email||email};
}
async function refreshSession(){
 const s=state.session;if(!s)return null;
 if(s.expiresAt>Date.now()+60000)return s.token;
 let response,data;
 if(s.provider==="firebase"){
  response=await fetch("https://securetoken.googleapis.com/v1/token?key="+CONFIG.firebaseApiKey,{method:"POST",headers:{"content-type":"application/x-www-form-urlencoded"},body:new URLSearchParams({grant_type:"refresh_token",refresh_token:s.refreshToken})});
  data=await response.json();if(!response.ok)throw new Error(data.error?.message||"SESSION_EXPIRED");
  saveSession({...s,token:data.id_token,refreshToken:data.refresh_token||s.refreshToken,expiresAt:Date.now()+Number(data.expires_in||3600)*1000});
 }else{
  response=await fetch(CONFIG.supabaseUrl+"/auth/v1/token?grant_type=refresh_token",{method:"POST",headers:{"content-type":"application/json",apikey:CONFIG.supabaseKey},body:JSON.stringify({refresh_token:s.refreshToken})});
  data=await response.json();if(!response.ok)throw new Error(data.message||data.error_description||"SESSION_EXPIRED");
  saveSession({...s,token:data.access_token,refreshToken:data.refresh_token||s.refreshToken,expiresAt:Date.now()+Number(data.expires_in||3600)*1000});
 }
 return state.session.token;
}
async function api(action,payload={}){
 const token=await refreshSession();
 const response=await fetch(CONFIG.serversUrl,{method:"POST",headers:{"content-type":"application/json",apikey:CONFIG.supabaseKey,authorization:"Bearer "+token},body:JSON.stringify({action,...payload})});
 const data=await response.json().catch(()=>({ok:false,error:"SERVER_RESPONSE_INVALID"}));
 if(response.status===401){sessionStorage.removeItem(storageKey);state.session=null;showLogin("Your session expired. Sign in again.");throw new Error("SESSION_EXPIRED");}
 if(!response.ok||data.ok===false)throw new Error(data.error||"REQUEST_FAILED");
 return data;
}
async function afterSignIn(session){
 saveSession(session);showApp();setMessage("loginError","");
 try{await loadServers();}
 catch(e){showLogin("Sign in succeeded, but the server list could not load: "+e.message);}
}
$("loginForm").addEventListener("submit",async e=>{
 e.preventDefault();if(state.busy)return;state.busy=true;$("emailSignIn").disabled=true;$("emailSignIn").textContent="Signing in…";setMessage("loginError","");
 const email=$("loginEmail").value.trim(),password=$("loginPassword").value;
 try{
  let session;
  try{session=await firebasePassword(email,password);}
  catch(firebaseError){try{session=await supabasePassword(email,password);}catch(supabaseError){throw new Error("We could not sign in with that email and password. Check your details and try again.");}}
  await afterSignIn(session);
 }catch(err){setMessage("loginError",err.message);}
 finally{state.busy=false;$("emailSignIn").disabled=false;$("emailSignIn").textContent="Continue with email";}
});
async function googleCredential(response){
 if(state.busy)return;state.busy=true;setMessage("loginError","");
 try{
  const postBody=new URLSearchParams({id_token:response.credential,providerId:"google.com"}).toString();
  const res=await fetch("https://identitytoolkit.googleapis.com/v1/accounts:signInWithIdp?key="+CONFIG.firebaseApiKey,{method:"POST",headers:{"content-type":"application/json"},body:JSON.stringify({postBody,requestUri:location.origin,returnSecureToken:true,returnIdpCredential:true})});
  const data=await res.json();if(!res.ok)throw new Error(data.error?.message||"GOOGLE_SIGN_IN_FAILED");
  await afterSignIn({provider:"firebase",token:data.idToken,refreshToken:data.refreshToken,expiresAt:Date.now()+Number(data.expiresIn||3600)*1000,email:data.email});
 }catch(e){setMessage("loginError","Google sign in failed. "+e.message);}
 finally{state.busy=false;}
}
function initGoogle(){
 if(!window.google?.accounts?.id)return;
 window.google.accounts.id.initialize({client_id:CONFIG.googleClientId,callback:googleCredential,auto_select:false});
 window.google.accounts.id.renderButton($("googleButton"),{theme:"filled_black",size:"large",shape:"rectangular",text:"continue_with",width:340});
}
window.addEventListener("load",initGoogle);
if(window.google?.accounts?.id)initGoogle();
function initials(value){return (String(value||"C").trim().split(/\s+/).slice(0,2).map(x=>x[0]).join("")||"C").toUpperCase();}
function node(tag,className,text){const el=document.createElement(tag);if(className)el.className=className;if(text!==undefined)el.textContent=text;return el;}
function renderServers(){
 const rail=$("serverRail"),list=$("serverList");rail.replaceChildren();list.replaceChildren();
 const all=[...state.servers];$("serverEmpty").hidden=all.length>0;
 all.forEach(server=>{
  const b=node("button","server-rail-item"+(state.selectedServer?.id===server.id?" active":""),initials(server.name));b.type="button";b.title=server.name;b.addEventListener("click",()=>selectServer(server));rail.append(b);
  const item=node("button","server-list-item");item.type="button";
  const avatar=node("span","server-avatar",initials(server.name));const info=node("span");info.append(node("strong","",server.name),node("small","",server.visibility==="private"?"Private server":(server.member_count||0)+" members"));item.append(avatar,info);item.addEventListener("click",()=>selectServer(server));list.append(item);
 });
}
async function loadServers(){
 const data=await api("list_servers");
 const registry=$("registryStatus");if(registry){registry.textContent="NEON REGISTRY · SYNCED";registry.classList.remove("offline");}
 const joined=data.joined||[],publicServers=data.servers||[],map=new Map();
 [...publicServers,...joined].forEach(s=>{if(s?.id)map.set(s.id,s);});
 state.servers=[...map.values()];renderServers();
 if(state.selectedServer){const latest=state.servers.find(s=>s.id===state.selectedServer.id);if(latest)await selectServer(latest,false);else clearSelection();}
}
async function selectServer(server,openPanel=true){
 state.selectedServer=server;state.selectedChannel=null;state.members=[];state.memberCursor=null;state.legacyImportPending=false;state.messages=[];if(state.poll)clearInterval(state.poll);state.poll=null;closeRealtimeChannel();
 $("appView").classList.toggle("show-panel",openPanel);
 $("serverListView").hidden=true;$("channelListView").hidden=false;$("panelTitle").textContent=server.name;
 $("serverName").textContent=server.name;$("serverAvatar").textContent=initials(server.name);$("serverMeta").textContent=(server.member_count||0)+" members";
 $("chooseChannel").hidden=false;$("chatView").hidden=true;setMessage("chatError","");
 renderServers();$("channelList").replaceChildren();
 try{
  const cfg=await api("get_server",{server_id:server.id});
  state.selectedServer=cfg.server;state.categories=cfg.categories||[];state.channels=cfg.channels||[];state.roles=cfg.roles||[];state.isMember=!!cfg.is_member;state.currentProfileId=cfg.current_profile_id||null;
  $("serverMeta").textContent=(cfg.server.member_count||0)+" members";
  $("joinServer").hidden=state.isMember;$("createChannel").hidden=!state.isMember;$("leaveServer").hidden=!state.isMember;$("serverMenu").hidden=!state.isMember;
  renderChannels();if(state.isMember)await loadMembers();else{$("memberList").replaceChildren();$("membersEmpty").hidden=false;state.members=[];state.memberCursor=null;if($("memberLoadMore"))$("memberLoadMore").hidden=true;}
 }catch(e){setMessage("chatError","Could not open this server. "+e.message);}
}
function renderChannels(){
 const host=$("channelList");host.replaceChildren();
 const categories=[...state.categories].sort((a,b)=>(a.position||0)-(b.position||0));
 categories.forEach(cat=>{
  const label=node("div","category-label");label.append(node("i","ph ph-caret-down"),node("span","",cat.name));host.append(label);
  state.channels.filter(ch=>ch.category_id===cat.id).sort((a,b)=>(a.position||0)-(b.position||0)).forEach(ch=>host.append(channelButton(ch)));
 });
 const uncategorized=state.channels.filter(ch=>!ch.category_id);
 if(uncategorized.length){host.append(node("div","category-label","CHANNELS"));uncategorized.forEach(ch=>host.append(channelButton(ch)));}
}
function channelButton(channel){
 const b=node("button","channel-item"+(state.selectedChannel?.id===channel.id?" active":""));b.type="button";
 b.append(node("i","ph ph-hash"),node("span","",channel.name));b.addEventListener("click",()=>selectChannel(channel));return b;
}
async function selectChannel(channel){
 if(!state.isMember){setMessage("chatError","Join this server before opening its conversations.");return;}
 state.selectedChannel=channel;renderChannels();$("chooseChannel").hidden=true;$("chatView").hidden=false;
 $("channelName").textContent=channel.name;$("channelTopic").textContent=channel.topic||"";
 $("messageInput").placeholder="Message #"+channel.name;setMessage("chatError","");
 if(state.poll)clearInterval(state.poll);state.poll=null;await closeRealtimeChannel();
 await loadMessages();
 await connectChannelRealtime();
 if(matchMedia("(max-width: 760px)").matches)$("appView").classList.remove("show-panel");
}
function timeLabel(value){const d=new Date(value);if(Number.isNaN(d.getTime()))return "";return d.toLocaleTimeString([], {hour:"2-digit",minute:"2-digit"});}
function renderMessages(){
 const host=$("messageList"),nearBottom=host.scrollHeight-host.scrollTop-host.clientHeight<120;host.replaceChildren();
 if(!state.messages.length){const empty=node("div","choose-channel"),symbol=node("div","choose-symbol");symbol.append(node("i","ph ph-chat-circle-text"));empty.append(symbol,node("h2","", "Start the conversation"),node("p","","Send the first message in this channel."));host.append(empty);return;}
 state.messages.forEach(m=>{
  const row=node("article","message-row");const avatar=node("span","message-avatar",initials(m.profiles?.display_name||m.profiles?.username||"C"));
  const body=node("div","message-body"),meta=node("div","message-meta");
  meta.append(node("strong","",m.profiles?.display_name||m.profiles?.username||"CastDoo member"),node("time","",timeLabel(m.created_at)));
  body.append(meta,node("p","message-content",m.deleted_at?"Message deleted":m.content||""));
  if(!m.deleted_at&&m.sender_profile_id===state.currentProfileId){const remove=node("button","message-delete","Delete");remove.type="button";remove.addEventListener("click",async()=>{remove.disabled=true;try{await api("delete_message",{server_id:state.selectedServer.id,channel_id:state.selectedChannel.id,message_id:m.id});await loadMessages(true);}catch(e){setMessage("chatError","Could not delete message. "+e.message);remove.disabled=false;}});body.append(remove);}
  row.append(avatar,body);host.append(row);
 });
 if(nearBottom)host.scrollTop=host.scrollHeight;
}
async function loadMessages(silent=false){
 if(!state.selectedServer||!state.selectedChannel)return;
 const data=await api("list_messages",{server_id:state.selectedServer.id,channel_id:state.selectedChannel.id,limit:80});
 state.messages=data.messages||[];state.legacyImportPending=!!data.legacy_import_pending;
 renderMessages();if(!silent)setMessage("chatError","");
 if(!state.legacyImportPending&&state.realtimeSubscribed&&state.poll){clearInterval(state.poll);state.poll=null;}
}
async function closeRealtimeChannel(){
 if(!state.realtimeChannel)return;
 const channel=state.realtimeChannel;state.realtimeChannel=null;state.realtimeSubscribed=false;
 try{await realtimeClient.removeChannel(channel);}catch{}
}
function startMessagePolling(){
 if(state.poll||!state.selectedChannel)return;
 state.poll=setInterval(()=>loadMessages(true).catch(()=>{}),5000);
}
async function connectChannelRealtime(){
 if(!state.selectedServer||!state.selectedChannel)return;
 if(state.selectedServer.visibility!=="public"){startMessagePolling();return;}
 const topic="server:"+state.selectedServer.id+":channel:"+state.selectedChannel.id;
 const channel=realtimeClient.channel(topic,{config:{broadcast:{self:false}}});
 state.realtimeChannel=channel;state.realtimeSubscribed=false;
 channel.on("broadcast",{event:"message"},event=>{
  if(event?.payload?.server_id===state.selectedServer?.id&&event?.payload?.channel_id===state.selectedChannel?.id){
   loadMessages(true).catch(()=>{});
  }
 }).subscribe(status=>{
  if(status==="SUBSCRIBED"){
   state.realtimeSubscribed=true;
   if(state.legacyImportPending)startMessagePolling();else if(state.poll){clearInterval(state.poll);state.poll=null;}
  }else if(status==="CHANNEL_ERROR"||status==="TIMED_OUT"||status==="CLOSED"){
   state.realtimeSubscribed=false;startMessagePolling();
  }
 });
}
async function loadMembers(append=false){
 if(!state.selectedServer)return;
 const data=await api("list_members",{server_id:state.selectedServer.id,limit:50,cursor:append?state.memberCursor:null});
 const page=data.members||[];
 state.members=append?[...state.members,...page]:page;
 state.memberCursor=data.next_cursor||null;
 $("memberCount").textContent=String(Number(data.total??state.members.length));
 const host=$("memberList");
 if(!append)host.replaceChildren();
 $("membersEmpty").hidden=state.members.length>0;
 state.members.slice(append?state.members.length-page.length:0).forEach(m=>{
  const item=node("div","member-item"),avatar=node("span","member-avatar");
  if(m.profiles?.avatar_url){const img=node("img");img.src=m.profiles.avatar_url;img.alt="";avatar.append(img);}else avatar.textContent=initials(m.profiles?.display_name||m.profiles?.username);
  const details=node("span","member-details");details.append(node("span","member-name",m.nickname||m.profiles?.display_name||m.profiles?.username||"Member"),node("small","member-role",m.castdoo_server_roles?.name||"Member"));
  item.append(avatar,details);
  if(m.profile_id!==state.currentProfileId){const manage=node("button","member-manage","Manage");manage.type="button";manage.addEventListener("click",()=>manageMemberDialog(m));item.append(manage);}
  host.append(item);
 });
 let more=$("memberLoadMore");
 if(!more){more=node("button","member-manage","Load more members");more.id="memberLoadMore";more.type="button";more.style.display="block";more.style.width="100%";more.style.marginTop="10px";host.after(more);}
 more.hidden=!state.memberCursor;
 more.disabled=false;
 more.onclick=()=>loadMembers(true).catch(error=>setMessage("chatError","Could not load more members. "+error.message));
}
$("messageForm").addEventListener("submit",async e=>{
 e.preventDefault();const content=$("messageInput").value.trim();if(!content||!state.selectedChannel||!state.selectedServer)return;
 $("sendMessage").disabled=true;
 try{await api("send_message",{server_id:state.selectedServer.id,channel_id:state.selectedChannel.id,content});$("messageInput").value="";await loadMessages(true);setMessage("chatError","");}
 catch(err){setMessage("chatError","Message could not be sent. "+err.message);}
 finally{$("sendMessage").disabled=false;$("messageInput").focus();}
});
$("emojiButton").addEventListener("click",()=>{$("messageInput").value+="🙂";$("messageInput").focus();});
function openDialog(title,fields,submitLabel,action){
 state.dialogAction=action;$("dialogTitle").textContent=title;$("dialogSubmit").textContent=submitLabel;$("dialogFields").replaceChildren();setMessage("dialogMessage","");
 fields.forEach(field=>{
  const wrap=node("div");const label=node("label","",field.label);label.htmlFor=field.id;wrap.append(label);
  let input;
  if(field.type==="select"){input=node("select");field.options.forEach(opt=>{const o=node("option","",opt.label);o.value=opt.value;input.append(o);});}
  else{input=node("input");input.type=field.type||"text";input.placeholder=field.placeholder||"";if(field.required!==false)input.required=true;if(field.maxLength)input.maxLength=field.maxLength;}
  input.id=field.id;input.name=field.id;if(field.value)input.value=field.value;wrap.append(input);$("dialogFields").append(wrap);
 });
 $("dialogBackdrop").hidden=false;setTimeout(()=>$("dialogFields").querySelector("input,select")?.focus(),50);
}
function closeDialog(){$("dialogBackdrop").hidden=true;state.dialogAction=null;}
$("dialogClose").addEventListener("click",closeDialog);$("dialogCancel").addEventListener("click",closeDialog);
$("dialogBackdrop").addEventListener("click",e=>{if(e.target===$("dialogBackdrop"))closeDialog();});
document.addEventListener("keydown",e=>{if(e.key==="Escape")closeDialog();});
$("dialogForm").addEventListener("submit",async e=>{
 e.preventDefault();if(!state.dialogAction||state.busy)return;state.busy=true;$("dialogSubmit").disabled=true;
 const values=Object.fromEntries([...$("dialogFields").querySelectorAll("input,select")].map(x=>[x.name,x.value]));
 try{const result=await state.dialogAction(values);if(!result?.keepOpen)closeDialog();}
 catch(err){setMessage("dialogMessage",err.message);}
 finally{state.busy=false;$("dialogSubmit").disabled=false;}
});
function createServerDialog(){
 openDialog("Create a server",[
  {id:"newServerName",label:"Server name",placeholder:"Weekend creators",maxLength:80},
  {id:"newServerDescription",label:"Description",placeholder:"A place for your community",maxLength:500,required:false},
  {id:"newServerVisibility",label:"Who can find it",type:"select",options:[{value:"public",label:"Public"},{value:"private",label:"Private"},{value:"unlisted",label:"Unlisted"}]}
 ],"Create server",async v=>{
  const made=await api("create_server",{name:v.newServerName,description:v.newServerDescription,visibility:v.newServerVisibility});
  await loadServers();const server=state.servers.find(s=>s.id===made.server.id)||made.server;await selectServer(server);
 });
}
function inviteDialog(){
 openDialog("Join a server",[{id:"inviteCode",label:"Invite code",placeholder:"Enter invite code",maxLength:16}], "Join server",async v=>{
  const joined=await api("join_invite",{code:v.inviteCode.trim()});await loadServers();const server=state.servers.find(s=>s.id===joined.server_id);if(server)await selectServer(server);
 });
}
function createCategoryDialog(){
 if(!state.selectedServer)return;
 openDialog("Create a category",[{id:"newCategoryName",label:"Category name",placeholder:"VOICE CHANNELS",maxLength:50}],"Create category",async v=>{
  const data=await api("create_category",{server_id:state.selectedServer.id,name:v.newCategoryName,position:state.categories.length});state.categories.push(data.category);renderChannels();
 });
}
function createRoleDialog(){
 if(!state.selectedServer)return;
 openDialog("Create a role",[{id:"newRoleName",label:"Role name",placeholder:"Moderator",maxLength:32},{id:"newRoleColor",label:"Role colour",value:"#9BB3D5",maxLength:7},{id:"newRolePermissions",label:"Permissions (comma separated)",placeholder:"View channels, Send messages, Manage messages"}],"Create role",async v=>{
  const permissions=v.newRolePermissions.split(",").map(x=>x.trim()).filter(Boolean);const data=await api("create_role",{server_id:state.selectedServer.id,name:v.newRoleName,color:v.newRoleColor,permissions});state.roles.push(data.role);await loadMembers();
 });
}
function manageRolesDialog(){
 const custom=state.roles.filter(r=>r.name!=="Owner");
 openDialog("Server roles",[{id:"roleAction",label:"Action",type:"select",options:[{value:"create",label:"Create a role"},...custom.map(r=>({value:"delete:"+r.id,label:"Delete "+r.name}))]}],"Continue",async v=>{
  if(v.roleAction==="create"){closeDialog();createRoleDialog();return;}const roleId=v.roleAction.slice(7);await api("delete_role",{server_id:state.selectedServer.id,role_id:roleId});state.roles=state.roles.filter(r=>r.id!==roleId);await loadMembers();
 });
}
function manageMemberDialog(member){
 const roleOptions=state.roles.filter(r=>r.name!=="Owner").map(r=>({value:r.id,label:r.name}));const currentRole=state.roles.find(r=>r.name===member.castdoo_server_roles?.name);
 openDialog("Manage member",[{id:"memberAction",label:"Action",type:"select",options:[{value:"role",label:"Change role"},{value:"kick",label:"Kick member"},{value:"ban",label:"Ban member"}]},{id:"memberRole",label:"Assign role",type:"select",options:roleOptions,value:currentRole?.id||roleOptions[0]?.value||""},{id:"memberReason",label:"Reason (optional)",placeholder:"Community rules",maxLength:300,required:false},{id:"memberBanHours",label:"Ban duration in hours (0 = permanent)",type:"number",placeholder:"0",required:false}],"Apply",async v=>{
  if(v.memberAction==="role"){if(!v.memberRole)throw new Error("Create a role before assigning one.");await api("update_member_role",{server_id:state.selectedServer.id,profile_id:member.profile_id,role_id:v.memberRole});}
  else await api("moderate_member",{server_id:state.selectedServer.id,profile_id:member.profile_id,operation:v.memberAction,reason:v.memberReason,expires_in_hours:Number(v.memberBanHours)||0});
  await loadMembers();
 });
}
function serverSettingsDialog(){
 if(!state.selectedServer)return;
 openDialog("Server settings",[{id:"serverNameEdit",label:"Server name",value:state.selectedServer.name,maxLength:80},{id:"serverDescriptionEdit",label:"Description",value:state.selectedServer.description||"",maxLength:500,required:false},{id:"serverVisibilityEdit",label:"Visibility",type:"select",value:state.selectedServer.visibility,options:[{value:"public",label:"Public"},{value:"private",label:"Private"},{value:"unlisted",label:"Unlisted"}]}],"Save settings",async v=>{
  const result=await api("update_server",{server_id:state.selectedServer.id,name:v.serverNameEdit,description:v.serverDescriptionEdit,visibility:v.serverVisibilityEdit});state.selectedServer=result.server;await loadServers();
 });
}
function deleteServerDialog(){
 if(!state.selectedServer)return;
 openDialog("Delete server",[{id:"deleteServerConfirm",label:"Type DELETE to confirm",placeholder:"DELETE"}],"Delete permanently",async v=>{
  if(v.deleteServerConfirm!=="DELETE")throw new Error("Type DELETE to confirm.");await api("delete_server",{server_id:state.selectedServer.id});clearSelection();await loadServers();
 });
}
function createChannelDialog(){
 if(!state.selectedServer)return;
 const options=state.categories.map(c=>({value:c.id,label:c.name}));
 openDialog("Create a channel",[
  {id:"channelNameInput",label:"Channel name",placeholder:"announcements",maxLength:64},
  {id:"channelTopicInput",label:"Topic",placeholder:"What this channel is for",maxLength:160,required:false},
  {id:"channelCategoryInput",label:"Category",type:"select",options}
 ],"Create channel",async v=>{
  const data=await api("create_channel",{server_id:state.selectedServer.id,name:v.channelNameInput,topic:v.channelTopicInput,category_id:v.channelCategoryInput||null});
  state.channels.push(data.channel);renderChannels();
 });
}
$("createServer").addEventListener("click",createServerDialog);$("createServerWide").addEventListener("click",createServerDialog);
$("joinInviteTop").addEventListener("click",inviteDialog);$("joinInviteWide").addEventListener("click",inviteDialog);
$("createChannel").addEventListener("click",createChannelDialog);
$("createCategory").addEventListener("click",createCategoryDialog);
$("manageRoles").addEventListener("click",manageRolesDialog);
$("serverSettings").addEventListener("click",serverSettingsDialog);
$("deleteServer").addEventListener("click",deleteServerDialog);
$("serverMenu").addEventListener("click",async()=>{
 if(!state.selectedServer)return;
 openDialog("Server invite",[{id:"inviteExpiry",label:"Expires in hours",type:"number",placeholder:"24",required:false},{id:"inviteUses",label:"Maximum uses",type:"number",placeholder:"Unlimited",required:false}], "Create invite",async v=>{
  const data=await api("create_invite",{server_id:state.selectedServer.id,expires_in_hours:Number(v.inviteExpiry)||0,max_uses:Number(v.inviteUses)||0});
  $("dialogTitle").textContent="Invite created";$("dialogFields").replaceChildren();const wrap=node("div"),label=node("label","","Share this invite code"),input=node("input");input.value=data.invite.code;input.readOnly=true;input.id="createdInvite";label.htmlFor=input.id;wrap.append(label,input);$("dialogFields").append(wrap);$("dialogSubmit").textContent="Done";state.dialogAction=async()=>({});return {keepOpen:true};
 });
});
$("joinServer").addEventListener("click",async()=>{if(!state.selectedServer)return;const button=$("joinServer");button.disabled=true;try{await api("join_server",{server_id:state.selectedServer.id});await loadServers();const latest=state.servers.find(s=>s.id===state.selectedServer.id)||state.selectedServer;await selectServer(latest);}catch(e){setMessage("chatError","Could not join this server. "+e.message);}finally{button.disabled=false;}});
$("leaveServer").addEventListener("click",async()=>{
 if(!state.selectedServer)return;
 try{await api("leave_server",{server_id:state.selectedServer.id});clearSelection();await loadServers();}
 catch(e){setMessage("chatError","Could not leave this server. "+e.message);}
});
function clearSelection(){
 state.selectedServer=null;state.selectedChannel=null;state.channels=[];state.categories=[];state.members=[];state.messages=[];
 if(state.poll)clearInterval(state.poll);state.poll=null;closeRealtimeChannel();state.currentProfileId=null;
 $("serverListView").hidden=false;$("channelListView").hidden=true;$("panelTitle").textContent="Your servers";
 $("chooseChannel").hidden=false;$("chatView").hidden=true;$("memberList").replaceChildren();$("memberCount").textContent="0";
 $("appView").classList.toggle("show-panel",matchMedia("(max-width: 760px)").matches);renderServers();
}
$("homeButton").addEventListener("click",clearSelection);
$("panelBack").addEventListener("click",clearSelection);
$("mobileChannels").addEventListener("click",()=>$("appView").classList.add("show-panel"));
$("showMembers").addEventListener("click",()=>$("membersPanel").classList.toggle("show-mobile"));
$("signOut").addEventListener("click",()=>{if(state.poll)clearInterval(state.poll);closeRealtimeChannel();sessionStorage.removeItem(storageKey);state.session=null;state.selectedServer=null;state.selectedChannel=null;showLogin();});
async function boot(){
 state.session=readSession();if(!state.session){showLogin();return;}
 try{await refreshSession();showApp();await loadServers();}
 catch(e){sessionStorage.removeItem(storageKey);state.session=null;showLogin("Your session expired. Sign in again.");}
}
boot();
