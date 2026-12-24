const presets = [
  ["clutch", "Clutch replay", "Gaming", "9:16", [2400, 1400, 3200], "Vivid", "Zoom"],
  ["stream", "Stream highlights", "Gaming", "16:9", [3500, 2500, 4500], "Cool", "Flash"],
  ["story", "Three moments", "Social", "9:16", [3000, 3000, 3000], "Warm", "Slide"],
  ["profile", "Creator intro", "Social", "1:1", [3000, 4500], "Film", "Fade"],
  ["recap", "Weekend recap", "Story", "4:5", [2600, 1800, 2200, 3600], "Warm", "Fade"],
  ["mono", "Photo journal", "Story", "3:4", [3300, 3300, 3300], "Mono", "Cut"]
].map(([templateId,title,category,aspectRatio,times,filter,transition]) => ({
  templateId,title,category,aspectRatio,version:1,slotCount:times.length,
  durationMs:times.reduce((a,b)=>a+b,0), filter,transition,assets:[],
  slots:times.map((durationMs,index)=>({index,durationMs,text:index===0?title:""}))
}));

function reply(value,status=200,cache=false) {
  return new Response(JSON.stringify(value),{status,headers:{
    "Content-Type":"application/json; charset=utf-8",
    "Cache-Control":cache?"public, max-age=600":"private, no-store"
  }});
}

export async function editorRequest(request, env, verify) {
  const url=new URL(request.url);
  if(url.pathname==="/v1/editor/backup") {
    const token=/^Bearer (\S+)$/i.exec(request.headers.get("Authorization")||"")?.[1];
    if(!token) return reply({error:"AUTH_REQUIRED"},401);
    const user=await verify(token).catch(()=>null);
    if(!user?.sub) return reply({error:"AUTH_REQUIRED"},401);
    const key="editor-drafts/v2/"+encodeURIComponent(user.sub)+"/latest.json";
    if(request.method==="GET"){
      const file=await env.ARCHIVES.get(key);
      if(!file) return reply({error:"NO_BACKUP"},404);
      return reply(await file.json());
    }
    if(request.method==="DELETE"){
      await env.ARCHIVES.delete(key);
      return reply({deleted:true});
    }
    if(request.method!=="PUT")return reply({error:"METHOD"},405);
    const length=Number(request.headers.get("content-length"));
    if(!length || length>1048576) return reply({error:"SIZE"},413);
    const body=await request.json().catch(()=>null);
    if(body?.schemaVersion!==2 || !Array.isArray(body.clips) || !body.clips.length ||
       body.clips.length>5000 || !body.clips.every(c=>/^asset:\d+$/.test(c?.uri))) return reply({error:"PROJECT"},400);
    await env.ARCHIVES.put(key,JSON.stringify(body),{httpMetadata:{contentType:"application/json"}});
    return reply({ok:true});
  }
  if (request.method!=="GET") return reply({error:"METHOD"},405);
  const base=url.origin+"/v1/templates";
  if(url.pathname==="/v1/templates"){
    const query=url.searchParams;
    const filtered=presets.filter(t=>(!query.get("category")||t.category===query.get("category"))&&
      (!query.get("ratio")||t.aspectRatio===query.get("ratio")));
    const offset=Math.max(0,parseInt(query.get("cursor"),10)||0);
    const items=await Promise.all(filtered.slice(offset,offset+4).map(async t=>{
      const data=new TextEncoder().encode(JSON.stringify(t));
      const hash=new Uint8Array(await crypto.subtle.digest("SHA-256",data));
      const {slots,assets,...summary}=t;
      return {...summary,manifestUrl:base+"/"+t.templateId,thumbUrl:base+"/"+t.templateId+"/thumb",
        sha256:Array.from(hash,b=>b.toString(16).padStart(2,"0")).join("")};
    }));
    return reply({items,cursor:offset+items.length<filtered.length?String(offset+items.length):null},200,true);
  }
  const match=/^\/v1\/templates\/([a-z]+)(\/thumb)?$/.exec(url.pathname);
  const item=presets.find(it=>it.templateId===match?.[1]);
  if(!item) return reply({error:"NOT_FOUND"},404);
  if(!match[2]) return reply(item,200,true);
  const art='<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 320 180"><rect width="320" height="180" fill="#181818"/><g fill="#9ac2ff">'+
    item.slots.map(({durationMs},i)=>'<rect x="'+(20+i*68)+'" y="'+(112-durationMs/50)+'" width="60" height="'+durationMs/50+'" rx="5"/>').join("")+
    '</g><text x="20" y="148" font-size="20" font-family="sans-serif" fill="white">'+item.title+'</text></svg>';
  return new Response(art,{headers:{"Content-Type":"image/svg+xml","Cache-Control":"public,max-age=86400"}});
}
