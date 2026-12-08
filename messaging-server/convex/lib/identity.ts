import type { QueryCtx, MutationCtx } from "../_generated/server";

export async function requireIdentity(ctx: QueryCtx | MutationCtx) {
  const identity = await ctx.auth.getUserIdentity();
  if (!identity) throw new Error("UNAUTHENTICATED");
  if (!identity.issuer || !identity.subject) throw new Error("INVALID_AUTH_IDENTITY");

  // issuer is the provider namespace; subject is the immutable provider UID.
  // Email is deliberately ignored to prevent accidental cross-provider merges.
  const identityKey = `${identity.issuer}|${identity.subject}`;
  return { issuer: identity.issuer, subject: identity.subject, identityKey };
}
