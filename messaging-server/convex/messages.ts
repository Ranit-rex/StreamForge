import { mutation, query } from "./_generated/server";
import { internal } from "./_generated/api";
import { v } from "convex/values";
import { requireIdentity } from "./lib/identity";

const MAX_CIPHERTEXT_CHARS = 32_000;
const DM_TTL_MS = 24 * 60 * 60 * 1000;

export const registerIdentity = mutation({
  args: {},
  returns: v.id("identities"),
  handler: async (ctx) => {
    const identity = await requireIdentity(ctx);
    const existing = await ctx.db.query("identities")
      .withIndex("by_identity_key", q => q.eq("identityKey", identity.identityKey))
      .unique();
    if (existing) return existing._id;
    return await ctx.db.insert("identities", {
      identityKey: identity.identityKey,
      issuer: identity.issuer,
      subject: identity.subject,
      createdAt: Date.now(),
    });
  },
});

export const enqueueDirectMessage = mutation({
  args: {
    recipientIdentityKey: v.string(),
    ciphertext: v.string(),
    clientMessageId: v.string(),
  },
  returns: v.id("dmQueue"),
  handler: async (ctx, args) => {
    const sender = await requireIdentity(ctx);
    if (!args.recipientIdentityKey || args.recipientIdentityKey === sender.identityKey) {
      throw new Error("INVALID_RECIPIENT");
    }
    const recipient = await ctx.db.query("identities")
      .withIndex("by_identity_key", q => q.eq("identityKey", args.recipientIdentityKey))
      .unique();
    if (!recipient) throw new Error("RECIPIENT_NOT_REGISTERED");
    if (!args.ciphertext || args.ciphertext.length > MAX_CIPHERTEXT_CHARS) {
      throw new Error("INVALID_CIPHERTEXT_SIZE");
    }
    if (!args.clientMessageId || args.clientMessageId.length > 128) {
      throw new Error("INVALID_CLIENT_MESSAGE_ID");
    }
    const now = Date.now();
    const messageId = await ctx.db.insert("dmQueue", {
      senderIdentityKey: sender.identityKey,
      recipientIdentityKey: args.recipientIdentityKey,
      ciphertext: args.ciphertext,
      createdAt: now,
      expiresAt: now + DM_TTL_MS,
      clientMessageId: args.clientMessageId,
    });
    await ctx.scheduler.runAt(now + DM_TTL_MS, internal.retention.expireDirectMessage, { messageId });
    return messageId;
  },
});

export const pendingDirectMessages = query({
  args: { nowMs: v.number(), limit: v.optional(v.number()) },
  returns: v.array(v.object({
    id: v.id("dmQueue"),
    senderIdentityKey: v.string(),
    ciphertext: v.string(),
    createdAt: v.number(),
    expiresAt: v.number(),
    clientMessageId: v.string(),
  })),
  handler: async (ctx, args) => {
    const recipient = await requireIdentity(ctx);
    const limit = Math.min(Math.max(Math.floor(args.limit ?? 50), 1), 100);
    const rows = await ctx.db
      .query("dmQueue")
      .withIndex("by_recipient_expiry", q => q.eq("recipientIdentityKey", recipient.identityKey).gt("expiresAt", args.nowMs))
      .order("asc")
      .take(limit);
    return rows.map(({ _id, senderIdentityKey, ciphertext, createdAt, expiresAt, clientMessageId }) => ({
      id: _id,
      senderIdentityKey,
      ciphertext,
      createdAt,
      expiresAt,
      clientMessageId,
    }));
  },
});

export const acknowledgeDirectMessage = mutation({
  args: { messageId: v.id("dmQueue") },
  returns: v.object({ deleted: v.boolean() }),
  handler: async (ctx, args) => {
    const recipient = await requireIdentity(ctx);
    const message = await ctx.db.get(args.messageId);
    if (!message) return { deleted: true };
    if (message.recipientIdentityKey !== recipient.identityKey) throw new Error("FORBIDDEN");
    await ctx.db.delete(args.messageId);
    return { deleted: true };
  },
});
