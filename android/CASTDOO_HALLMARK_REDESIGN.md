# CastDoo native redesign

This branch carries a full visual-system pass across the CastDoo Android app.

## Design direction

A calm, instrument-like creator workspace: neutral graphite surfaces, warm off-white text, restrained cyan and violet accents, muted green healthy states, clear hierarchy, restrained motion and a consistent 10/14/18 dp shape scale.

The approved artwork from `Ui-proto/IMG-20261126-WA0037.jpg` is reused directly as the Android launcher artwork and in the studio header. It is not redrawn or substituted.

## Hallmark application

This is an app-screen redesign, not a marketing page. The implementation follows Hallmark's app-screen guidance: preserve the app shell and task flows, use restrained accent colour, prioritise working controls and tables over decorative cards, and style the loading, empty, error and full states that the existing logic already exposes.

## Screens and features covered

- Studio, broadcast setup, quality controls and recording state
- Scene Studio, scene previews and source controls
- Recording library and video editor
- AI assistant and quick assistant surface
- Live chat and chat integration
- Party voice, rooms and friends
- Profile, authentication and account actions
- Notifications and release/update gates
- Settings, appearance, audio, output and colour controls
- Support/problem reporting and rewarded-ad surfaces
- Navigation, shared headers, dialogs, tiles and common surfaces

## Preserved

Existing navigation destinations, Compose state, handlers, Firebase and Google sign-in flows, stream/recording services, YouTube authorization, local preferences, package ID `com.castdoo.app`, signing configuration, and backend endpoints.

No routes, features, data calls or authentication wiring were intentionally removed.
