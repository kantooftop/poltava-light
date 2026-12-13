---
name: lucide-icons
description: Lucide SVG icon pack for the PoltavaLight Android app. Use when adding or replacing icons in Jetpack Compose UI or home-screen widgets, and whenever an emoji or Material icon would otherwise be used in the interface.
---

# Lucide Icons (PoltavaLight)

The app uses [Lucide](https://lucide.dev) outline icons (ISC license) instead of emoji and
Material icons, so the whole interface shares one stroke style: 24×24 viewport, 2px
stroke, round caps and joins.

## Files

- `svg/` — source Lucide SVGs (one file per icon, kebab-case name).
- `scripts/generate_icons.py` — converts every SVG in `svg/` into:
  - `app/src/main/java/com/poltavalight/ui/icons/LucideIcons.kt` — Compose `ImageVector`s
    exposed as `Lucide.<PascalCaseName>` (e.g. `Lucide.RefreshCw`, `Lucide.LightbulbOff`).
  - `app/src/main/res/drawable/ic_lucide_*.xml` plus widget icon overrides
    (`ic_widget_bulb_on`, `ic_widget_bulb_off`, `ic_refresh_widget`) for RemoteViews.

## Adding an icon

1. Download `https://cdn.jsdelivr.net/npm/lucide-static@latest/icons/<name>.svg` into `svg/`.
2. Run `python .agent/skills/lucide-icons/scripts/generate_icons.py` from the project root.
3. Use it: `Icon(Lucide.<Name>, contentDescription = null, tint = color)`.

## Rules

- Never put emoji in UI text or buttons; pick a Lucide icon instead. (Emoji are still fine
  in text the user shares to messengers.)
- Always tint with the semantic color (`PowerOn`, `PowerOff`, `PowerSwitching`, text colors).
- Do not edit `LucideIcons.kt` by hand; it is regenerated.
- `<circle>`, `<rect>`, `<line>`, `<polyline>` and `<polygon>` are converted to paths by the script.
