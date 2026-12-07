import { internalMutation, mutation, query } from "./_generated/server";
import { internal } from "./_generated/api";
import { v } from "convex/values";
import { requireIdentity } from "./lib/identity";

const MAX_CIPHERTEXT_CHARS = 64_000;

export const createGroup = mutation({
  args: { groupKey: v.string(), memberIdentityKeys: v.array(v.string()) },
  returns: v.id("groups"),
  handler: async (ctx, args) => {
    const creator = await requireIdentity(ctx);
    if (!args.groupKey || args.groupKey.length > 128) throw new Error("INVALID_GROUP_KEY");
    const members = [...new Set([creator.identityKey, ...args.memberIdentityKeys])];
    if (members.length > 256) throw new Error("GROUP_TOO_LARGE");
    const now = Date.now();
    const groupId = await ctx.db.insert("groups", {
      groupKey: args.groupKey,
      createdBy: creator.identityKey,
      createdAt: now,
    });
    for (const identityKey of members) {
      await ctx.db.insert("groupMembers", { groupId, identityKey, joinedAt: now });
    }
    return groupId;
  },
});

export const sendGroupMessage = mutation({
  args: {
    groupId: v.id("groups"),
    ciphertext: v.string(),
    clientMessageId: v.string(),
  },
  returns: v.id("groupMessages"),
  handler: async (ctx, args) => {
    const sender = await requireIdentity(ctx);
    const membership = await ctx.db
      .query("groupMembers")
      .withIndex("by_group_and_identity", q => q.eq("groupId", args.groupId).eq("identityKey", sender.identityKey))
      .first();
    if (!membership) throw new Error("FORBIDDEN");
    if (!args.ciphertext || args.ciphertext.length > MAX_CIPHERTEXT_CHARS) {
      throw new Error("INVALID_CIPHERTEXT_SIZE");
    }
    return await ctx.db.insert("groupMessages", {
      groupId: args.groupId,
      senderIdentityKey: sender.identityKey,
      ciphertext: args.ciphertext,
      attachmentStorageIds: [],
      createdAt: Date.now(),
      clientMessageId: args.clientMessageId,
    });
  },
});

export const groupMessages = query({
  args: { groupId: v.id("groups"), limit: v.optional(v.number()) },
  returns: v.array(v.object({
    _id: v.id("groupMessages"),
    _creationTime: v.number(),
    groupId: v.id("groups"),
    senderIdentityKey: v.string(),
    ciphertext: v.string(),
    attachmentStorageIds: v.array(v.id("_storage")),
    createdAt: v.number(),
    clientMessageId: v.string(),
  })),
  handler: async (ctx, args) => {
    const viewer = await requireIdentity(ctx);
    const membership = await ctx.db
      .query("groupMembers")
      .withIndex("by_group_and_identity", q => q.eq("groupId", args.groupId).eq("identityKey", viewer.identityKey))
      .first();
    if (!membership) throw new Error("FORBIDDEN");
    const limit = Math.min(Math.max(Math.floor(args.limit ?? 50), 1), 100);
    return await ctx.db
      .query("groupMessages")
      .withIndex("by_group_and_created", q => q.eq("groupId", args.groupId))
      .order("desc")
      .take(limit);
  },
});

// Called by the monthly UTC cron. Purges ciphertext and encrypted files.
export const purgeGroupMessages = internalMutation({
  args: {},
  returns: v.object({ deletedMessages: v.number(), deletedAttachments: v.number(), hasMore: v.boolean() }),
  handler: async (ctx) => {
    let deletedMessages = 0;
    let deletedAttachments = 0;
    const batch = await ctx.db.query("groupMessages")\n      .withIndex("by_created")\n      .order("asc")\n      .take(500);
    for (const message of batch) {
      for (const storageId of message.attachmentStorageIds) {
        await ctx.storage.delete(storageId);
        deletedAttachments++;
      }
      await ctx.db.delete(message._id);
      deletedMessages++;
    }
    const hasMore = batch.length === 500;
    if (hasMore) await ctx.scheduler.runAfter(0, internal.groups.purgeGroupMessages, {});
    return { deletedMessages, deletedAttachments, hasMore };
  },
});
