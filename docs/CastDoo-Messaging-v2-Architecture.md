# CastDoo Messaging v2 — Architecture and migration plan

## Scope
This service is for CastDoo direct messages and group messages only. Party voice, party rooms, screen sharing, and the existing YouTube live-chat proxy are out of scope.

**Identity is provided by both existing CastDoo authentication systems: Firebase Auth and Supabase Auth.** Messaging must accept either provider's verified identity token and map it to one canonical CastDoo messaging identity using the provider plus immutable provider subject (`firebase:<uid>` or `supabase:<auth-user-id>`). Never merge accounts by email alone, assume provider UIDs match, or create a new password/login system. If the same human has linked Firebase and Supabase identities, account linking must be an explicit verified flow. Do not replace, reconfigure, or modify either existing auth system. Do not create or connect a Supabase project for messaging in this phase.

## Selected hosting provider — Messaging Server 1
- Selected provider: Convex (Free plan initially), subject to successful account signup without a credit card and confirmation that the project can remain within the free quotas.
- This is the first messaging backend/provider slot. It is not one of the four Party voice/room/screen-share servers and does not change their 25/25/25/25 routing plan.
- Convex provides reactive query subscriptions for realtime updates and scheduled functions/cron jobs. Use these for message delivery updates and retention cleanup; do not assume a raw WebSocket server is required or available.
- Current published Free-plan limits to validate at provisioning time: 1 million function calls/month, 0.5 GB database storage, 1 GB database I/O/month, and 1 GB data egress/month. Limits and pricing can change; monitor usage and stop/alert before paid overages. Do not represent these quotas as a guaranteed message count.
- Cardless signup has not yet been verified. Do not enter payment details, enable paid billing, or deploy production data until the user confirms the account can be created on the Free plan without a card.
- Convex deployment, authentication integration, domain setup, and client SDK integration have not yet been completed.
- Validate both existing CastDoo identity token issuers (Firebase Auth and Supabase Auth) against Convex's supported JWT auth configuration before enabling messaging. Both providers must work independently; neither is optional. Never replace or modify existing authentication as part of this work.

## Message policies

### 1-to-1 direct messages
- End-to-end encrypted on user devices. The server must only receive ciphertext and routing metadata.
- No permanent message database, message history, or server-side plaintext.
- An encrypted offline-delivery queue is allowed for at most 24 hours (user selected option B). Queue entries expire automatically; delete on successful delivery/acknowledgement where possible.
- The client owns local history and key material. Server must never receive private keys.
- Queue payload limits, rate limits, abuse controls, and sender/recipient authorization are required.
- Do not log message bodies, ciphertext payloads, or encryption keys.

### Group messages
- Persist message ciphertext only; group key management and encryption happen on clients.
- Store group metadata and ciphertext in a dedicated group-message store, separate from DM queue.
- Monthly reset: purge all group messages and message attachments at 00:00 UTC on the first day of each month. Delete associated attachment objects and derived indexes as well. Keep only the minimum group membership metadata required to continue groups, unless product policy later says otherwise.
- No admin plaintext access. Server-side moderation of E2EE content is not possible without a separate user-report flow.

## Routing and service separation
- All CastDoo 1-to-1 and group message API/realtime traffic must move to the new messaging service before the existing gameyt444@gmail.com Cloudflare account is repurposed.
- gameyt444@gmail.com is reserved for Party server 4 only after migration and smoke tests pass. Do not delete or overwrite its existing castdoo-chat-relay-01 worker until cutover is verified.
- Party routing target: four party servers with equal configured weights (25 each). This is a target share, not a hard traffic guarantee.
- The device/client selects a party server using the current health/load registry, with weighted least-load selection and retry/failover. It must not select from stale cached telemetry when all health checks are failing.
- Keep party signaling/voice separate from the messaging service.

## Hosting and deployment gates
- Convex is selected as the intended first messaging provider, but no Convex account, deployment, or production service has been provisioned by this change.
- Oracle Cloud Always Free was previously considered, but there is no Oracle provisioning connection in this workspace. Do not claim an Oracle VM or messaging server exists until it is provisioned and health-checked.
- Cloudflare account connections available in the workspace are party-server accounts; do not repurpose an account for messaging without explicit account selection.
- Before cutover, provision: Convex deployment, HTTPS endpoint, ephemeral DM queue with 24-hour TTL, group ciphertext store, monthly purge job, authentication validation against existing CastDoo identity tokens, rate limits, observability without payload logging, backup/retention policy for group store, and health/metrics checks.
- Monitor all Convex Free-plan quotas (function calls, database storage, database I/O, egress, and realtime connection behavior). Implement quota alerts and a safe degraded mode; do not silently incur paid usage.

## Migration sequence (no destructive changes)
1. User completes Convex signup and confirms Free-plan access without adding a card.
2. Create a separate Convex development/staging deployment; no production traffic or real user messages yet.
3. Implement and test the messaging service and retention policies in staging.
4. Add client transport behind a feature flag; preserve existing chat as rollback path.
5. Test DM E2EE, 24-hour offline delivery, expiry, acknowledgements, multi-device behavior, group ciphertext persistence, monthly purge, auth, abuse controls, and reconnects.
6. Roll out to internal/test users, then gradually enable for all DMs and groups.
7. Verify no messaging traffic remains on the old worker.
8. Only then convert the gameyt444@gmail.com worker/account resources to Party server 4.
9. Set the four party server weights to 25 each and validate device-side health/load selection and failover.
10. Build the CastDoo Main APK from .github/workflows/castdoo-main.yml after the code cutover is approved.

## Acceptance criteria
- DMs are E2EE; server cannot decrypt content.
- DM queue retention never exceeds 24 hours; no permanent DM database.
- Group message content is ciphertext at rest and is fully purged monthly, including attachments.
- Both Firebase Auth and Supabase Auth users can authenticate to messaging; provider subjects are namespaced and mapped safely; current auth projects/accounts are unchanged; no messaging Supabase project is created in this phase.
- Convex Free-plan signup is verified without a credit card before provisioning.
- Convex quotas are monitored and no paid billing/overages are enabled without user approval.
- Party server 4 is not repurposed until messaging cutover is proven.
- Four party servers expose equal 25-weight routing configuration and client-side health/load selection.
- Party voice/room/screen-share services are not mixed into messaging.
