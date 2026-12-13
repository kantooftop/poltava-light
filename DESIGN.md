# PoltavaLight v2.0 — "Aurora Night" Design System (`DESIGN.md`)

> Stitch Design System source of truth for **Полтава Світло (PoltavaLight)**.

## 1. Aesthetic Direction & Atmosphere
- **Theme**: *Aurora Night* — deep obsidian-ink canvas (`#06070B`) illuminated by living radial aurora plumes that smoothly shift hue based on live grid state (Radiant Mint when power is ON, Coral Rose during outages, Warm Amber during switching).
- **Surface Hierarchy**:
  - Canvas: `#06070B` (`RevolutBlack`)
  - Glass Cards: Vertical translucent gradient from `#11131B` (88% alpha) to `#06070B` (88% alpha), `28dp` corner radius, `1dp` specular vertical border (`#36FFFFFF` → `#0CFFFFFF`).
  - Interactive Capsules & Chips: `#181B26` (`RevolutSecondary`) and `#262A3A` (`RevolutSurfaceHighlight`).
- **Primary Action Gradient**: Horizontal gradient `#8B7CFF` (`AccentIndigo`) → `#38BDF8` (`AccentCyan`).

## 2. Semantic Status Tokens
| State | Hex | Token | Lucide Icon |
|---|---|---|---|
| Power ON (`Світло є`) | `#34E8A6` | `PowerOn` | `Lucide.Lightbulb` |
| Power OFF (`Світла немає`) | `#FF4D6D` | `PowerOff` | `Lucide.LightbulbOff` |
| Switching (`Можливе перемикання`) | `#FFB547` | `PowerSwitching` | `Lucide.Zap` |
| Offline / Unknown (`Немає даних`) | `#8B95A8` | `PowerUnknown` | `Lucide.CloudOff` |

## 3. Typography & Numeric Discipline
- **Tabular numerals (`fontFeatureSettings = "tnum"`)** on all countdowns, timestamps, percentages, and 24-hour intervals to eliminate layout jitter on every 1-second tick.
- **Hierarchy**:
  - Queue Hero Title: `30sp` Bold, `-0.6sp` tracking
  - Dial Live Countdown: `32sp` Bold tabular
  - Bento Metric Value: `28sp` Bold tabular
  - Section Card Title: `16sp` SemiBold

## 4. Iconography (`lucide-icons` skill)
- **Zero UI Emojis**: All buttons, cards, badges, banners, timelines, and home-screen widgets use unified **Lucide** 24×24 SVG vector icons (`2dp` stroke, round caps & joins) generated via `.agent/skills/lucide-icons/scripts/generate_icons.py`.

## 5. Key Functional Surfaces (v2.0)
1. **24-Hour Circular Schedule Dial (`HeroDialCard`)**: 48 half-hour radial segments around a live countdown core, with animated sweep reveal, major/minor hour ticks, `NOW` orbital marker, and elapsed progress bar.
2. **Live AC Power Sensor Pill (`TopBar`)**: Uses Android battery/AC broadcast state as a real-time local grid sensor (`Lucide.PlugZap` / `Lucide.BatteryCharging`).
3. **Gradient Refresh Bar (`RefreshBar`)**: Full-width indigo-to-cyan gradient CTA with animated `Lucide.RefreshCw` rotation.
4. **Bento Day Balance (`StatsRow`)**: Side-by-side glass cards for *Зі світлом* (`Lucide.Lightbulb`) and *Без світла* (`Lucide.LightbulbOff`) with percentage share and progress bars.
5. **Smart Appliance Planner (`PlannerCard`)**: Interactive `1–4 год` duration filter (`Lucide.WashingMachine`) that calculates contiguous power windows remaining today/tomorrow for high-draw appliances (washing machine, boiler, power station).
6. **All 12 Poltava Queues Live Matrix (`AllQueuesCard`)**: Live `3×4` status matrix showing real-time light availability and end times across all 12 sub-queues (`1.1`–`6.2`) of Poltavaoblenergo, with one-tap switching and haptic feedback.
