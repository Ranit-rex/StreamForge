# CastDoo Party Infrastructure — 500-server target

Status: architecture contract and implementation plan. This document does not claim that 500 servers are provisioned or that live routing has changed.

## Product goal

Scale the existing CastDoo Party-room network to 500 independently deployable server nodes while preserving the current party experience, room membership, voice signaling, screen sharing, and existing deployments. Render and Cloudflare remain separate providers/accounts; they become one logical CastDoo network through a central registry and room router.

This is for Party rooms, not live-stream ingest or broadcast infrastructure.

## Existing implementation observed on feature/castdoo-api-usage-monitor

- Android Party UI currently has fixed endpoint constants for a legacy Cloudflare Worker, Cloudflare account/server 1, Cloudflare account/server 2, and a seven-endpoint Render pool.
- The Android fallback helper tries a static list of endpoints. It is not yet a 500-node registry-driven router.
- Render Party nodes use six-digit numeric room IDs with first digit 1–7 and per-node room quotas.
- Cloudflare Party Worker deployments use configurable one-digit ROOM_PREFIX values (the two account-specific configs currently use 8 and 9); the Worker creates per-room Durable Objects.
- The existing admin API already reads infrastructure records from Supabase tables including castdoo_infra_servers, castdoo_infra_metric_samples, castdoo_infra_telemetry_batches, castdoo_party_routing_config, and castdoo_infra_audit_logs.
- The existing admin Infrastructure tab displays provider metrics and aggregate Render/Cloudflare routing weights. It is not yet a complete multi-account provisioning/control plane.

## Target architecture

### 1. Central control plane

Keep the existing CastDoo Admin API as the control-plane entry point initially. Use Supabase as the authoritative registry and audit store. Do not put provider API tokens in the Android APK, client-side admin page, repository, or public registry responses.

The registry must support at least:
- server_id (globally unique, immutable)
- provider (render, cloudflare, or future provider)
- account_id / account_slot (non-secret identifier)
- deployment_id / service_name
- endpoint (HTTPS only)
- region
- role and protocol_version
- enabled, paused, drain, maintenance state
- room/player capacity and configured weight
- last heartbeat, health state, latency and error rate
- registration mode (managed or self-managed)
- created_by, approved_by, created_at, updated_at

Never store plaintext Cloudflare API tokens in the general server registry. Managed account credentials require a separate encrypted secret store and explicit account-owner authorization. Self-managed nodes only register and report health; the control plane cannot deploy or modify their Cloudflare account.

### 2. Node contract

Every Party node must expose a versioned, authenticated control contract:
- GET /api/voice/health — node identity, protocol version, capacity, current load
- POST /api/voice/heartbeat — authenticated health/capacity report
- GET /api/voice/rooms — provider-local public room listing
- POST /api/voice/rooms — create room
- POST /api/voice/rooms/join — join room
- POST /api/voice/rooms/leave — leave room
- GET /api/voice/rooms/{roomId} — room details
- /api/voice/signaling — WebSocket signaling

Registration must be a separate one-time flow. A node receives a scoped node credential; it must not use a Cloudflare account-wide API token for routine heartbeats.

### 3. Room identity and routing

Do not use a provider/account's one-digit prefix as the long-term server identity. Keep existing six-digit room codes working during migration, but resolve every room through a central room registry:
- room_id
- server_id
- endpoint_id / node_id
- created_at, expires_at
- status and protocol version

The router selects one healthy eligible node for room creation using capacity, health, region/latency, provider policy and weights. It writes the room-to-node mapping before returning the room code. Every join, leave, room-info, chat and signaling request must resolve to the same node. A room must never be split across nodes.

When a node is unhealthy, route new rooms elsewhere. Existing rooms remain pinned to their original node; do not silently migrate active WebSocket/WebRTC sessions. Reconnection may use the room registry to find the original node. Any failover for an active room must be an explicit recovery flow.

### 4. 500-node operations

The control plane must support paginated/filterable inventory and bulk actions:
- register, approve, disable, pause, drain, maintenance, retire
- assign region, capacity, weight and deployment group
- health, heartbeat age, active rooms, connected members, latency, errors
- per-account and per-provider summaries
- deployment/version/protocol compatibility
- audit log for every operator/developer action

Use bounded polling and batched telemetry; do not make one API request per node per admin page render. Use background collectors/queues with backoff and jitter. Use pagination and indexes; avoid loading all metric samples for all nodes on every dashboard refresh.

### 5. Developer / AI onboarding

A contributor deploys the standard Party node package, then registers it with a short-lived enrollment code. The node proves possession of its scoped node secret when sending heartbeats. New nodes begin in pending/quarantined state and receive no production rooms until an admin approves them and their health/protocol checks pass.

Provide two modes:
- Managed: owner explicitly authorizes limited provider permissions for deployment and permitted operations.
- Self-managed: developer owns deployment; CastDoo can monitor and route to it, but cannot change its Cloudflare account.

No AI/developer should receive global credentials or another account's token.

## Non-breaking rollout

1. Inventory and verify all current Render and Cloudflare endpoints, account ownership, room prefixes, deployment versions, and quotas.
2. Add registry/enrollment/heartbeat APIs and admin UI while the existing static routing remains the production fallback.
3. Register existing nodes as legacy records and validate health reporting.
4. Add a central room registry and routing resolver in shadow mode; compare decisions without changing traffic.
5. Integrate Android Party create/join/signaling with the resolver while preserving legacy endpoint fallback.
6. Pilot with one additional node; test room creation, joining, host controls, voice, screen share, reconnect, room expiry, and node outage.
7. Gradually move traffic by cohort; keep rollback to the existing routing policy.
8. Scale in batches and load-test registry, router, database, and telemetry before approaching 500 nodes.

## Acceptance criteria

- Existing rooms and room codes continue to work during rollout.
- Every room has exactly one authoritative host node.
- New rooms never route to disabled, paused, draining, unhealthy, incompatible, or over-capacity nodes.
- A node failure stops new assignments but does not corrupt room mappings.
- A new developer can register a node without seeing or receiving other accounts' secrets.
- Admin can search/filter and operate on 500+ nodes with pagination and audited bulk actions.
- Android clients never contain provider account credentials.
- No production traffic is moved until the pilot passes and rollback is verified.
