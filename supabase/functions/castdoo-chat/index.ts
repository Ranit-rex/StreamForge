import "jsr:@supabase/functions-js/edge-runtime.d.ts";
import { createClient } from "npm:@supabase/supabase-js@2";
import { createRemoteJWKSet, decodeJwt, jwtVerify } from "npm:jose@5";

const SUPABASE_URL = Deno.env.get("SUPABASE_URL")!;
const SERVICE_KEY = Deno.env.get("SUPABASE_SERVICE_ROLE_KEY")!;
const FIREBASE_PROJECT_ID = "castdoo";
const firebaseJwks = createRemoteJWKSet(new URL("https://www.googleapis.com/service_accounts/v1/jwk/securetoken@system.gserviceaccount.com"));
const db = createClient(SUPABASE_URL, SERVICE_KEY, { auth: { persistSession: false, autoRefreshToken: false } });
const cors = {
  "Access-Control-Allow-Origin": "*",
  "Access-Control-Allow-Headers": "authorization, x-client-info, apikey, content-type",
  "Access-Control-Allow-Methods": "POST, OPTIONS",
  "Content-Type": "application/json",
  "Cache-Control": "no-store",
};
const json = (body: unknown, status = 200) => new Response(JSON.stringify(body), { status, headers: cors });
const clean = (value: unknown, max = 128) => typeof value === "string" ? value.trim().slice(0, max) : "";
const fail = (code: string): never => { throw new Error(code); };

async function callerProfile(req: Request) {
  const token = (req.headers.get("authorization") ?? "").replace(/^Bearer\s+/i, "").trim();
  if (!token) fail("AUTH_REQUIRED");
  let payload: Record<string, unknown>;
  try { payload = decodeJwt(token) as Record<string, unknown>; } catch { fail("INVALID_TOKEN"); }
  const issuer = String(payload.iss ?? "");
  let provider: "firebase" | "supabase";
  let subject: string;
  if (issuer === `https://securetoken.google.com/${FIREBASE_PROJECT_ID}`) {
    const verified = await jwtVerify(token, firebaseJwks, {
      issuer: `https://securetoken.google.com/${FIREBASE_PROJECT_ID}`,
      audience: FIREBASE_PROJECT_ID,
      algorithms: ["RS256"],
    });
    provider = "firebase";
    subject = String(verified.payload.sub ?? "");
  } else {
    const { data, error } = await db.auth.getUser(token);
    if (error || !data.user) fail("INVALID_TOKEN");
    provider = "supabase";
    subject = data.user.id;
  }
  if (!subject) fail("INVALID_TOKEN");
  const column = provider === "firebase" ? "firebase_uid" : "auth_user_id";
  const { data: profile, error } = await db.from("profiles").select("id,display_name,dm_enabled").eq(column, subject).maybeSingle();
  if (error) throw error;
  if (!profile) fail("PROFILE_NOT_READY");
  return { id: String(profile.id), name: clean(profile.display_name, 64) || "CastDoo User" };
}

async function assertDirectAccess(sender: string, recipient: string) {
  if (!recipient || recipient === sender) fail("INVALID_RECIPIENT");
  const [target, blocked, relation] = await Promise.all([
    db.from("profiles").select("dm_enabled").eq("id", recipient).maybeSingle(),
    db.from("profile_blocks").select("blocker_profile_id").or(`and(blocker_profile_id.eq.${sender},blocked_profile_id.eq.${recipient}),and(blocker_profile_id.eq.${recipient},blocked_profile_id.eq.${sender})`).limit(1),
    db.from("profile_follows").select("follower_profile_id").or(`and(follower_profile_id.eq.${sender},followed_profile_id.eq.${recipient}),and(follower_profile_id.eq.${recipient},followed_profile_id.eq.${sender})`).limit(1),
  ]);
  if (target.error) throw target.error;
  if (blocked.error) throw blocked.error;
  if (relation.error) throw relation.error;
  if (!target.data) fail("INVALID_RECIPIENT");
  if (blocked.data?.length) fail("USER_BLOCKED");
  if (!target.data.dm_enabled) fail("DM_DISABLED");
  if (!relation.data?.length) fail("FOLLOW_REQUIRED");
}

function validateEnvelope(envelope: unknown) {
  const raw = JSON.stringify(envelope ?? {});
  if (!raw || raw.length < 20 || raw.length > 950_000) fail("INVALID_ENVELOPE");
  const parsed = envelope as Record<string, unknown>;
  if (typeof parsed.ciphertext !== "string" || typeof parsed.nonce !== "string") fail("INVALID_ENVELOPE");
}

async function queueMessage(input: Record<string, unknown>, sender: {id:string;name:string}, recipient: string, conversationId: string, kind: "direct_message"|"group_message"|"group_key") {
  const messageId = clean(input.messageId, 80);
  const envelope = input.envelope;
  if (!messageId) fail("INVALID_MESSAGE");
  validateEnvelope(envelope);
  const expiresAt = new Date(Date.now() + 24 * 60 * 60 * 1000).toISOString();
  const { error } = await db.from("castdoo_chat_ephemeral_messages").upsert({
    message_id: messageId, conversation_id: conversationId, kind,
    sender_profile_id: sender.id, recipient_profile_id: recipient,
    sender_name: clean(input.senderName, 64) || sender.name,
    envelope, expires_at: expiresAt, delivered_at: null, deleted_at: null,
  }, { onConflict: "message_id,recipient_profile_id", ignoreDuplicates: true });
  if (error) throw error;
}

async function handle(req: Request) {
  const me = await callerProfile(req);
  const input = await req.json() as Record<string, unknown>;
  const action = clean(input.action, 40);
  if (action === "register_key") {
    const publicKey = clean(input.publicKey, 2048);
    if (!publicKey) fail("INVALID_PUBLIC_KEY");
    const { error } = await db.from("castdoo_chat_keys").upsert({ profile_id: me.id, public_key: publicKey, updated_at: new Date().toISOString() });
    if (error) throw error;
    return { ok: true, profileId: me.id };
  }
  if (action === "public_key") {
    const target = clean(input.profileId, 36);
    if (!target || target === me.id) fail("INVALID_TARGET");
    await assertDirectAccess(me.id, target);
    const { data, error } = await db.from("castdoo_chat_keys").select("public_key").eq("profile_id", target).maybeSingle();
    if (error) throw error;
    if (!data) fail("KEY_NOT_REGISTERED");
    return { ok: true, publicKey: data.public_key };
  }
  if (action === "send_direct") {
    const recipient = clean(input.recipientId, 36);
    await assertDirectAccess(me.id, recipient);
    await queueMessage(input, me, recipient, recipient, "direct_message");
    return { ok: true, expiresInSeconds: 86400 };
  }
  if (action === "create_group") {
    const name = clean(input.name, 64);
    const members = Array.isArray(input.members) ? [...new Set(input.members.map(x => clean(x,36)).filter(x => x && x !== me.id))].slice(0, 99) : [];
    if (!name) fail("INVALID_GROUP");
    const { data: group, error } = await db.from("castdoo_chat_groups").insert({ name, owner_profile_id: me.id }).select("id").single();
    if (error) throw error;
    const all = [me.id, ...members];
    const { error: memberError } = await db.from("castdoo_chat_group_members").insert(all.map(profile_id => ({ group_id: group.id, profile_id })));
    if (memberError) throw memberError;
    return { ok: true, groupId: group.id };
  }
  if (action === "group_info") {
    const groupId = clean(input.groupId, 36);
    const { data: member, error: memberError } = await db.from("castdoo_chat_group_members").select("profile_id").eq("group_id", groupId).eq("profile_id", me.id).maybeSingle();
    if (memberError) throw memberError;
    if (!member) fail("GROUP_FORBIDDEN");
    const [{ data: group, error }, { data: members, error: membersError }] = await Promise.all([
      db.from("castdoo_chat_groups").select("id,name,owner_profile_id").eq("id", groupId).single(),
      db.from("castdoo_chat_group_members").select("profile_id").eq("group_id", groupId),
    ]);
    if (error) throw error;
    if (membersError) throw membersError;
    return { ok: true, groupId: group.id, name: group.name, owner_id: group.owner_profile_id, members: (members ?? []).map(x => x.profile_id) };
  }
  if (action === "add_group_members") {
    const groupId = clean(input.groupId, 36);
    const { data: group, error } = await db.from("castdoo_chat_groups").select("owner_profile_id").eq("id", groupId).maybeSingle();
    if (error) throw error;
    if (!group || group.owner_profile_id !== me.id) fail("GROUP_FORBIDDEN");
    const members = Array.isArray(input.members) ? [...new Set(input.members.map(x => clean(x,36)).filter(x => x && x !== me.id))].slice(0, 99) : [];
    if (members.length) {
      const { error: insertError } = await db.from("castdoo_chat_group_members").upsert(members.map(profile_id => ({ group_id: groupId, profile_id })));
      if (insertError) throw insertError;
    }
    const [{ data: allMembers, error: membersError }, { data: meta, error: metaError }] = await Promise.all([
      db.from("castdoo_chat_group_members").select("profile_id").eq("group_id", groupId),
      db.from("castdoo_chat_groups").select("owner_profile_id,name").eq("id", groupId).single(),
    ]);
    if (membersError) throw membersError;
    if (metaError) throw metaError;
    return { ok: true, members: (allMembers ?? []).map(row => row.profile_id), owner_id: meta.owner_profile_id, name: meta.name };
  }
  if (action === "remove_group_member") {
    const groupId = clean(input.groupId, 36);
    const target = clean(input.targetProfileId, 36);
    const { data: group, error } = await db.from("castdoo_chat_groups").select("owner_profile_id").eq("id", groupId).maybeSingle();
    if (error) throw error;
    if (!group || (group.owner_profile_id !== me.id && target !== me.id)) fail("GROUP_FORBIDDEN");
    const { error: deleteError } = await db.from("castdoo_chat_group_members").delete().eq("group_id", groupId).eq("profile_id", target);
    if (deleteError) throw deleteError;
    await db.from("castdoo_chat_ephemeral_messages").delete().eq("conversation_id", groupId).eq("recipient_profile_id", target);
    await db.from("castdoo_chat_ephemeral_actions").delete().eq("conversation_id", groupId).eq("recipient_profile_id", target);
    if (group.owner_profile_id === target) {
      const { data: nextOwner, error: ownerError } = await db.from("castdoo_chat_group_members").select("profile_id").eq("group_id", groupId).order("joined_at").limit(1).maybeSingle();
      if (ownerError) throw ownerError;
      if (nextOwner) {
        const { error: transferError } = await db.from("castdoo_chat_groups").update({ owner_profile_id: nextOwner.profile_id }).eq("id", groupId);
        if (transferError) throw transferError;
      } else {
        const { error: deleteGroupError } = await db.from("castdoo_chat_groups").delete().eq("id", groupId);
        if (deleteGroupError) throw deleteGroupError;
      }
    }
    return { ok: true };
  }
  if (action === "send_group") {
    const groupId = clean(input.groupId, 36);
    const { data: meMember, error: meError } = await db.from("castdoo_chat_group_members").select("profile_id").eq("group_id", groupId).eq("profile_id", me.id).maybeSingle();
    if (meError) throw meError;
    if (!meMember) fail("GROUP_FORBIDDEN");
    const kind = input.kind === "group_key" ? "group_key" : "group_message";
    const envelopes = Array.isArray(input.envelopes) ? input.envelopes.slice(0, 100) as Record<string, unknown>[] : [];
    if (!envelopes.length) fail("INVALID_ENVELOPES");
    const { data: members, error } = await db.from("castdoo_chat_group_members").select("profile_id").eq("group_id", groupId);
    if (error) throw error;
    const memberIds = new Set((members ?? []).map(x => x.profile_id));
    for (const envelope of envelopes) {
      const recipient = clean(envelope.recipientId, 36);
      if (!recipient || recipient === me.id || !memberIds.has(recipient)) continue;
      await queueMessage({ ...input, messageId: clean(input.messageId,80) || crypto.randomUUID(), envelope, senderName: input.senderName }, me, recipient, groupId, kind);
    }
    return { ok: true };
  }
  if (action === "pending") {
    const now = new Date().toISOString();
    const [messages, actions] = await Promise.all([
      db.from("castdoo_chat_ephemeral_messages").select("id,message_id,conversation_id,kind,sender_profile_id,recipient_profile_id,sender_name,envelope,created_at,expires_at,deleted_at")
        .eq("recipient_profile_id", me.id).is("delivered_at", null).is("deleted_at", null).gt("expires_at", now).order("created_at").limit(100),
      db.from("castdoo_chat_ephemeral_actions").select("id,message_id,conversation_id,actor_profile_id,action,value,created_at")
        .eq("recipient_profile_id", me.id).gt("expires_at", now).order("created_at").limit(100),
    ]);
    if (messages.error) throw messages.error;
    if (actions.error) throw actions.error;
    return { ok: true, messages: messages.data ?? [], actions: actions.data ?? [] };
  }
  if (action === "ack") {
    const messageId = clean(input.messageId, 80);
    const { error } = await db.from("castdoo_chat_ephemeral_messages").update({ delivered_at: new Date().toISOString(), envelope: {} })
      .eq("message_id", messageId).eq("recipient_profile_id", me.id).is("delivered_at", null);
    if (error) throw error;
    return { ok: true };
  }
  if (action === "message_action") {
    const messageId = clean(input.messageId, 80);
    const actionType = input.actionType === "delete_for_everyone" ? "delete_for_everyone" : "reaction";
    const value = clean(input.value, 16);
    const { data: rows, error } = await db.from("castdoo_chat_ephemeral_messages")
      .select("sender_profile_id,recipient_profile_id,conversation_id,deleted_at,expires_at")
      .eq("message_id", messageId).gt("expires_at", new Date().toISOString()).limit(100);
    if (error) throw error;
    const own = (rows ?? []).find(row => row.sender_profile_id === me.id || row.recipient_profile_id === me.id);
    if (!own) fail("MESSAGE_NOT_FOUND");
    if (actionType === "delete_for_everyone") {
      if (own.sender_profile_id !== me.id) fail("ONLY_SENDER_CAN_DELETE");
      const { error: updateError } = await db.from("castdoo_chat_ephemeral_messages").update({ deleted_at: new Date().toISOString() }).eq("message_id", messageId);
      if (updateError) throw updateError;
    }
    let targets: string[] = [];
    const { data: group } = await db.from("castdoo_chat_groups").select("id").eq("id", own.conversation_id).maybeSingle();
    if (group) {
      const { data: members, error: memberError } = await db.from("castdoo_chat_group_members").select("profile_id").eq("group_id", own.conversation_id);
      if (memberError) throw memberError;
      targets = [...new Set((members ?? []).map(row => row.profile_id).filter(id => id !== me.id))];
    } else {
      targets = [...new Set((rows ?? []).map(row => row.sender_profile_id === me.id ? row.recipient_profile_id : row.sender_profile_id).filter(id => id !== me.id))];
    }
    const messageExpiry = Math.min(...(rows ?? []).map(row => new Date(row.expires_at).getTime()).filter(Number.isFinite));
    const actionExpiry = new Date(Math.min(messageExpiry || Date.now(), Date.now() + 24 * 60 * 60 * 1000)).toISOString();
    const writes = targets.map(recipient_profile_id => ({
      message_id: messageId, conversation_id: own.conversation_id, actor_profile_id: me.id,
      recipient_profile_id, action: actionType, value, expires_at: actionExpiry,
    }));
    if (writes.length) {
      const { error: actionError } = await db.from("castdoo_chat_ephemeral_actions").insert(writes);
      if (actionError) throw actionError;
    }
    return { ok: true };
  }
  if (action === "ack_action") {
    const id = clean(input.id, 36);
    const { error } = await db.from("castdoo_chat_ephemeral_actions").delete().eq("id", id).eq("recipient_profile_id", me.id);
    if (error) throw error;
    return { ok: true };
  }
  fail("UNKNOWN_ACTION");
}

Deno.serve(async (req: Request) => {
  if (req.method === "OPTIONS") return new Response("ok", { headers: cors });
  if (req.method !== "POST") return json({ error: "METHOD_NOT_ALLOWED" }, 405);
  try {
    return json(await handle(req));
  } catch (error) {
    const code = error instanceof Error ? error.message : "INTERNAL_ERROR";
    const known: Record<string,[number,string]> = {
      AUTH_REQUIRED:[401,"Sign in required"], INVALID_TOKEN:[401,"Session expired"], PROFILE_NOT_READY:[409,"Profile is not ready"],
      INVALID_RECIPIENT:[400,"Invalid recipient"], INVALID_TARGET:[400,"Invalid target"], USER_BLOCKED:[403,"This interaction is unavailable"],
      DM_DISABLED:[403,"This user has disabled direct messages"], FOLLOW_REQUIRED:[403,"Follow each other before messaging"],
      KEY_NOT_REGISTERED:[404,"Secure chat key not registered"], INVALID_PUBLIC_KEY:[400,"Invalid public key"],
      INVALID_ENVELOPE:[413,"Encrypted message is too large or invalid"], INVALID_MESSAGE:[400,"Invalid message"],
      INVALID_GROUP:[400,"Invalid group"], GROUP_FORBIDDEN:[403,"You are not a member of this group"],
      INVALID_ENVELOPES:[400,"No valid group recipients"], MESSAGE_NOT_FOUND:[404,"Message expired or unavailable"],
      ONLY_SENDER_CAN_DELETE:[403,"Only the sender can delete this message"], UNKNOWN_ACTION:[400,"Unknown chat action"],
    };
    const [status,message] = known[code] ?? [500,"Chat request failed"];
    console.error("castdoo-chat", code);
    return json({ ok:false, error:code, message }, status);
  }
});
