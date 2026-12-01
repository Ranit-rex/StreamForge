# CastDoo Chat Relay — Server 1

This directory contains the Worker deployed as **`castdoo-chat-relay-01`** on the `gameyt444` Cloudflare account.

## Current topology

- `UserInbox`: one SQLite Durable Object per CastDoo profile. It stores only encrypted message envelopes while offline, removes them on delivery acknowledgement, and expires undelivered messages after at most seven days.
- `GroupRoom`: one SQLite Durable Object per group. It stores group membership metadata and relays encrypted group envelopes and WebRTC voice-call signalling.
- Native clients encrypt message content before it reaches this Worker. Message bodies are never stored as plaintext.
- UnifiedPush endpoints are stored per user; the Worker sends encrypted Web Push payloads when that user's inbox has no live WebSocket.
- Cloudflare Realtime TURN credentials are minted on demand with a 24-hour TTL for voice calls. The long-lived TURN key stays in Worker secrets.

## Endpoints

- `GET /health`: deployment health metadata.
- `GET /v1/config`: public server registry for future chat nodes.
- `POST /v1/keys` and `GET /v1/keys/:profileId`: publish and retrieve public identity keys.
- `GET /v1/ws`: authenticated user inbox WebSocket.
- `POST /v1/messages/direct`: direct encrypted message relay.
- `POST /v1/groups` and `/v1/groups/:id/messages`: create groups and relay per-member encrypted envelopes.
- `GET /api/voice/signaling` and `GET /api/voice/ice-servers`: authenticated group-call signalling and short-lived TURN credentials.
- `POST /v1/push/register` and `POST /v1/push/unregister`: register native UnifiedPush subscriptions.

## Adding future servers

`CHAT_SERVER_REGISTRY` is a JSON Worker variable returned by `/v1/config`. Each entry uses:

```json
{
  "id": "chat-server-2",
  "url": "https://<new-worker>.<account>.workers.dev",
  "weight": 50,
  "enabled": true
}
```

A second Worker must use the same API contract and the same identity-key/message envelope format. Add its endpoint and weight to the registry after it is deployed and health-checked. The first release deliberately runs with a single active node; weighted routing and cross-node delivery remain a later rollout step, not something this one-node deployment claims to have enabled.

## Security notes

The current Android client uses ephemeral P-256 ECDH plus AES-256-GCM for per-recipient envelopes, and Android Keystore-backed AES-GCM for local history. Peer-key fingerprints are pinned on first use and silent key replacement is blocked (trust-on-first-use; no manual safety-number verification UI yet). This is end-to-end encryption against relay-side plaintext access, but it is not yet a Signal Double Ratchet implementation. Ratchet-based forward secrecy and audited key verification are follow-up hardening items before describing it as WhatsApp-equivalent security.
