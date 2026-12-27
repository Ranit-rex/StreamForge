# CastDoo AI credit system — implementation status

Neon production schema deployed on 2026-12-27; code module staged on main. **NOT LIVE / NOT CHARGING** until the following are completed and tested.

- Weekly reset: Monday 00:00 Asia/Kolkata for everyone. Free 150, Plus 1500, Max 6000 credits weekly (initial proposed allowances).
- Costs: chat 1, reasoning 4, vision 5, image 20, agent 10 (provisional).
- Firestore must not be queried for each AI message; subscription tier must come from a verified cached/server-side entitlement, never from client input.
- Store only one small balance row per user and minimal purchase/grant idempotency records; no per-message chat log.
- A single atomic Neon SQL statement returns updated balance. On AI failure refund accurately.
- **Before activation:** add an idempotent reservation state with bounded retention to handle duplicate requests, provider failures and concurrent retries. Debit and refund alone are not safe for production.
- Bind `NEON_DATABASE_URL` as an encrypted secret on the existing castdoo-ai Worker; never commit it.
- Admin 6-digit ID grants require a verified Firebase UID-to-public-ID mapping and admin authorization. Never grant based on an unverified client-provided ID.
- Purchase grants require verified Play/RevenueCat events and unique transaction IDs; paid credits must survive weekly reset.
- Add authenticated balance API and Android Chat/Agent header battery-style percentage, AI settings usage and Monday reset display. Percentage is weekly allowance, with purchased credits displayed separately.
- Load-test realistic concurrency and provider latency before 50k DAU; no capacity guarantee.

Do not touch recording or Admin Users section.
