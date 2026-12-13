# PoltavaLight v3.0 — Tactile Hardware Design System (`DESIGN.md`)

> Dual Industrial Design System built with `frontend-design`, `mobile-design`, `web-design-guidelines`, `lucide-icons`, and `app-design-system`.

## 1. Two Switchable Tactile Hardware Modes
- **Variant B1 (`TE-01 Field Instrument` — Teenage Engineering × Braun)**:
  - Matte anodized graphite chassis (`#141412`), cast titanium modules (`#1E1E1B`), recessed matte LCD/LED well (`#0A0A09`), Phosphor Lime LED (`#B8FF3B`), Signal Industrial Orange (`#FF5A1F`), Warm Silkscreen Cream (`#F2EFE9`).
  - **Hero**: 48-segment dual-row linear LED matrix (`00:00–12:00` & `12:00–24:00`) + physical 3D ivory mechanical keycap CTA (`#F2EFE9` with `3dp` bottom lip `#8E8B80` and `+2.5dp` press travel).
- **Variant B2 (`NTH-24 Stealth Chrono` — Nothing OS × True `#000000` OLED)**:
  - Pure `#000000` AMOLED (0% screen pixel power during blackouts) with subtle `18dp` dot-matrix perforation (`#171A22`), smoked carbon panels (`#0C0E12`), Emerald Phosphor (`#2EF29B`), Nothing Signal Red (`#FF3B30`).
  - **Hero**: 48-capsule radial tactical chronograph radar with corner crosshair ticks.

## 2. Mobile Performance & Ergonomics (`mobile-design` audit)
- **Zero 1-Second Root Recomposition**: Minute-level root clock (`rememberCurrentMinute`) + isolated leaf `LiveCountdownText`, paused automatically when `Lifecycle != RESUMED`.
- **Concurrent Network + Single-Pass Parser**: Parallel HTTP/2 fetching via shared `OkHttpClient` pool + single-pass `Jsoup` DOM traversal for all 12 queues (Today + Tomorrow) with pre-compiled Regexes.
- **Fitts' Law & Touch Targets**: All interactive keys `>= 44–54dp` with `8dp` spacing, `Role.Button` TalkBack semantics, and physical downward keycap press feedback.
