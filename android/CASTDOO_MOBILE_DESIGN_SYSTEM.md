# CastDoo mobile design system

Status: active for the native Android app.

## Design intent
A quiet creator workspace. The stream preview and timeline are the visual focus; chrome stays small, clear and predictable. Avoid oversized brand headers, decorative dashboard cards, text glyphs pretending to be icons, and large empty surfaces.

## Research basis
- Google Material 3: https://developer.android.com/design/ui/mobile/guides/components/material-overview
- Adaptive Android layouts: https://developer.android.com/codelabs/adaptive-material-guidance
- Responsive navigation: https://developer.android.com/develop/ui/views/layout/build-responsive-navigation
- Accessibility: https://developer.android.com/design/ui/mobile/guides/foundations/accessibility
- Material 3 theming: https://developer.android.com/codelabs/m3-design-theming
- Hallmark redesign method: https://github.com/Nutlope/hallmark

## Tokens
| Role | Value | Use |
|---|---|---|
| Canvas | #F0F2F6 | Main app background, cool grey with a blue undertone |
| Surface | #F8F7FA | Primary panels and cards, soft grey with a faint pink undertone |
| Raised | #EAEDF4 | Secondary panels, selected surfaces |
| Ink | #292A32 | Primary text |
| Muted | #696B76 | Secondary text |
| Rule | #DADCE4 | Subtle dividers and outlines |
| Primary | #7865C9 | Main action and selected navigation |
| Secondary | #587FA8 | Supporting blue accent |
| Success | #28765D | Positive state |
| Warning | #9A5C2E | Warning state |
| Danger | #B34E5A | Error and live stop actions |

No full-screen gradients. Pink and blue appear as quiet undertones in neutral surfaces, not as decorative blobs or competing accents.

## Layout and navigation
- Phone: native Material 3 bottom navigation with five destinations: Studio, Scenes, Party, Chat, More.
- Keep Material navigation insets enabled. Do not add extra outer padding or a second navigation inset.
- Bottom labels remain visible and at least 12sp; icons are 22dp and controls retain at least 48dp touch areas.
- Header is a compact logo and status row, not a large card or a second page heading.
- Main content uses 16dp horizontal gutters and a consistent 12dp vertical rhythm.
- Scene editor may use tighter spacing where the canvas needs room; video preview surfaces remain dark where required for accurate media display.
- Larger windows can adopt a navigation rail or drawer rather than stretching the phone bottom bar.

## Components
- Surfaces: 16–24dp shapes, soft grey fill, subtle full outline only when needed.
- Primary actions: one per task area, solid purple with readable light text.
- Secondary actions: tonal or outlined; never compete with the primary.
- Status: semantic text plus colour, never colour alone.
- Inputs: persistent labels, readable helper/error text, visible focus state.
- Dialogs and sheets: clear title, one decision/action group, explicit close or cancel path.

## Accessibility and quality floor
- Body copy target 14sp; never make essential instructions smaller than 12sp.
- Text contrast target at least 4.5:1; non-text controls at least 3:1.
- Touch targets at least 48dp.
- System status and navigation icons remain dark and visible on the cool-grey system bars.
- Preserve all existing navigation destinations, stream and recording callbacks, sign-in, notifications, Firebase calls and feature behaviour.
- Test compact phone widths, larger font scale, gesture navigation and three-button navigation before shipping.
