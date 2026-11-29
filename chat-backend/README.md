# StreamForge Chat API

Small server-side proxy for the official YouTube Data API v3. The Google API key is read only from the Render environment variable `YOUTUBE_API_KEY`; it is never shipped in the Android APK.

## Run

- `npm ci`
- Set `YOUTUBE_API_KEY` in the server environment.
- `npm start`

## Endpoints

- `GET /health` — health and configured status (never returns the key).
- `GET /api/youtube/live-chat?videoId=VIDEO_ID&pageToken=...` — resolves the active chat ID from the live video and returns messages plus YouTube's next page token and polling interval.

The public endpoint applies a basic per-IP request limit. Restrict the Google API key to YouTube Data API v3 and monitor its quota in Google Cloud.

## Creator tools API

In-memory, ephemeral (12 hour idle expiry), no database, no stream keys, no payment data. Implemented in `creator-tools.js`; run `npm test`.

A broadcaster creates a channel with `POST /api/creator/channels` and receives `channelId` and a secret `ownerToken`. Owner-only calls send it as `X-Owner-Token`.

| Area | Endpoints |
| --- | --- |
| Alerts | `POST/GET /api/creator/channels/:id/alerts` (GET `?since=seq`) |
| Polls | `POST /polls` (owner), `GET /polls`, `POST /polls/vote`, `POST /polls/close` (owner) |
| Reactions | `POST/GET /reactions` |
| Schedule | `POST/GET/DELETE /schedule` (`?id=`) |
| Moderation | `PUT/GET /moderation` (owner), `POST /moderation/check`, `POST /moderation/timeout` (owner) |
| Analytics | `POST/GET /analytics` (owner) |
| Clip markers | `POST/GET/DELETE /clips` (owner) |
| Co-stream | `POST /costream/invite` (owner), `POST /costream/join`, `GET/DELETE /costream` (owner) |
| Catalogs | `GET /api/creator/overlays/templates`, `GET /api/creator/presets` |

Donations are intentionally not implemented: they require a payment provider and KYC.
