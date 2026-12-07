import { internalMutation } from "./_generated/server";
import { internal } from "./_generated/api";

export const purgeExpiredDirectMessages = internalMutation({
  args: {},
  handler: async (ctx) => {
    const now = Date.now();
    const batch = await ctx.db
      .query("dmQueue")
      .withIndex("by_expiry", q => q.lte("expiresAt", now))
      .take(500);
    for (const message of batch) await ctx.db.delete(message._id);
    const hasMore = batch.length === 500;
    if (hasMore) await ctx.scheduler.runAfter(0, internal.retention.purgeExpiredDirectMessages, {});
    return { deleted: batch.length, hasMore };
  },
});
