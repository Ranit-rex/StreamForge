# CastDoo Messaging v2 — Architecture and migration plan

## Scope
This service is for CastDoo direct messages and group messages only. Party voice, party rooms, screen sharing, and the existing YouTube live-chat proxy are out of scope.

The current CastDoo authentication systems remain the identity source for this phase. Do not create or connect a Supabase project for messaging in this phase. A future messaging Supabase project, if selected, must be a separate project/account and must not reuse or modify the existing CastDoo auth project.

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
- All CastDoo 1-to-1 and group message API/WebSocket traffic must move to the new messaging service before the existing gameyt444@gmail.com Cloudflare account is repurposed.
- gameyt444@gmail.com is reserved for Party server 4 only after migration and smoke tests pass. Do not delete or overwrite its existing castdoo-chat-relay-01 worker until cutover is verified.
- Party routing target: four party servers with equal configured weights (25 each). This is a target share, not a hard traffic guarantee.
- The device/client selects a party server using the current health/load registry, with weighted least-load selection and retry/failover. It must not select from stale cached telemetry when all health checks are failing.
- Keep party signaling/voice separate from the messaging service.

## Hosting and deployment gates
- No hosting account or project is provisioned by this change. Production deployment requires an explicitly authorized hosting target and its credentials/bindings.
- Oracle Cloud Always Free was previously considered, but there is no Oracle provisioning connection in this workspace. Do not claim an Oracle VM or messaging server exists until it is provisioned and health-checked.
- Cloudflare account connections available in the workspace are party-server accounts; do not repurpose an account for messaging without explicit account selection.
- Before cutover, provision: HTTPS/WebSocket endpoint, ephemeral DM queue with 24-hour TTL, group ciphertext store, monthly purge job, authentication validation against existing CastDoo identity tokens, rate limits, observability without payload logging, backup/retention policy for group store, and health/metrics endpoint.

## Migration sequence (no destructive changes)
1. Implement and test the new service in a separate staging environment.
2. Add client transport behind a feature flag; preserve existing chat as rollback path.
3. Test DM E2EE, 24-hour offline delivery, expiry, acknowledgements, multi-device behavior, group ciphertext persistence, monthly purge, auth, abuse controls, and reconnects.
4. Roll out to internal/test users, then gradually enable for all DMs and groups.
5. Verify no messaging traffic remains on the old worker.
6. Only then convert the gameyt444@gmail.com worker/account resources to Party server 4.
7. Set the four party server weights to 25 each and validate device-side health/load selection and failover.
8. Build the CastDoo Main APK from .github/workflows/castdoo-main.yml after the code cutover is approved.

## Acceptance criteria
- DMs are E2EE; server cannot decrypt content.
- DM queue retention never exceeds 24 hours; no permanent DM database.
- Group message content is ciphertext at rest and is fully purged monthly, including attachments.
- Current auth project/account is unchanged; no messaging Supabase project is created in this phase.
- Party server 4 is not repurposed until messaging cutover is proven.
- Four party servers expose equal 25-weight routing configuration and client-side health/load selection.
- Party voice/room/screen-share services are not mixed into messaging.