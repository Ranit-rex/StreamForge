import { defineSchema, defineTable } from "convex/server";
import { v } from "convex/values";

export default defineSchema({
  // Provider identity is namespaced by verified JWT issuer + immutable subject.
  // Never key identities by email.
  identities: defineTable({
    identityKey: v.string(),
    issuer: v.string(),
    subject: v.string(),
    createdAt: v.number(),
  }).index("by_identity_key", ["identityKey"]),

  // Ephemeral E2EE DM delivery queue. Payload is ciphertext only.
  dmQueue: defineTable({
    senderIdentityKey: v.string(),
    recipientIdentityKey: v.string(),
    ciphertext: v.string(),
    createdAt: v.number(),
    expiresAt: v.number(),
    clientMessageId: v.string(),
  })
    .index("by_recipient_expiry", ["recipientIdentityKey", "expiresAt"])
    .index("by_expiry", ["expiresAt"]),

  groups: defineTable({
    groupKey: v.string(),
    createdBy: v.string(),
    createdAt: v.number(),
  }).index("by_group_key", ["groupKey"]),

  groupMembers: defineTable({
    groupId: v.id("groups"),
    identityKey: v.string(),
    joinedAt: v.number(),
  })
    .index("by_group_and_identity", ["groupId", "identityKey"])
    .index("by_identity", ["identityKey"]),

  // Group content is ciphertext only and is purged monthly.
  groupMessages: defineTable({
    groupId: v.id("groups"),
    senderIdentityKey: v.string(),
    ciphertext: v.string(),
    attachmentStorageIds: v.array(v.id("_storage")),
    createdAt: v.number(),
    clientMessageId: v.string(),
  })
    .index("by_group_and_created", ["groupId", "createdAt"])
    .index("by_created", ["createdAt"]),
});
