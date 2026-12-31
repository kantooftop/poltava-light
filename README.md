# Poltava Light (Полтава Світло) v4.0

A personal prototype for tracking hourly (GPV) and emergency (GAV / SGAV) power outage schedules published by **AT Poltavaoblenergo** (`poe.pl.ua`).

The repository contains two client apps:
- **`pc/`** — Windows desktop app built with Python and PySide6.
- **`android/`** — Native Android app built with Kotlin, Jetpack Compose, and Gradle.

> **Status:** Early personal prototype. Both clients currently fetch and parse public HTML/JSON endpoints directly from `poe.pl.ua` with no custom backend server yet.

---

## Screenshots

### Android v4.0 — TE-01 Field Theme
<img src="screenshots/android_te01_field.png" alt="Poltava Light Android — TE-01 Field Theme" width="320" />

### Desktop (PC) v4.0 — NTH-24 OLED Theme
![Poltava Light PC — NTH-24 OLED Theme](screenshots/pc_nth24_oled.png)

### Desktop (PC) v4.0 — TE-01 Field Theme
![Poltava Light PC — TE-01 Field Theme](screenshots/pc_te01_field.png)

---

## Current Features

### Desktop (`pc/`)
- Parses all **12 queues** (`1.1`–`6.2`) for both **Today** and **Tomorrow** directly from `poe.pl.ua`.
- Parses active **emergency outage events** (GAV / SGAV) and displays a live alert banner.
- **Two switchable themes**: `NTH-24 OLED` (`#000000` background) and `TE-01 Field` (matte graphite).
- **Live countdown & progress bar** with cross-midnight phase continuity (`Today → Tomorrow`).
- **24-hour radial chronograph** and toggleable LED matrix view.
- **Schedule diff detection** showing added/removed light hours when `poe.pl.ua` updates.
- **Appliance planner** finding the longest continuous light windows (including optional dual-queue overlap).
- **All 12 queues overview**, clipboard copy, and local caching.

### Android (`android/`)
- Native Kotlin / Jetpack Compose app using the same `TE-01` and `NTH-24 OLED` design system (see [`android/DESIGN.md`](android/DESIGN.md)).
- Home screen widgets, offline cache, and reminder notifications via `AlarmManager`.

---

## Tech Stack

- **Desktop (`pc/`)**: Python 3.11+, PySide6, `requests`, `lxml`, PyInstaller (optional `.exe` packaging).
- **Android (`android/`)**: Kotlin, Jetpack Compose, OkHttp, Jsoup, Gradle (Kotlin DSL).
- **Data source**: Public endpoints on `https://www.poe.pl.ua` (`customs/dynamicgpv-info.php` and `customs/dynamic-unloading-info.php`). No API keys or `.env` secrets are required.

---

## Getting Started

### Desktop (`pc/`)

```powershell
cd pc
python -m venv .venv
.venv\Scripts\activate
pip install -r requirements.txt
python run_poltava_light.py
```

### Run Unit Tests (`pc/`)

```powershell
cd pc
python -m unittest discover -s tests -v
```

### Build Windows Executable (Optional)

```powershell
cd pc
pyinstaller PoltavaLight.spec
```

*(Compiled binaries such as `.exe` and `.apk` are excluded from Git and can be attached directly to GitHub Releases.)*

---

## Repository Structure

```text
.
├── pc/
│   ├── poltava_light/       # Core app, API client, HTML/JSON parser, theme, widgets
│   ├── tests/               # Unit tests (phase logic, diffs, parser, emergency events)
│   ├── run_poltava_light.py # Entry point
│   ├── PoltavaLight.spec    # PyInstaller build spec
│   ├── app_icon.ico
│   └── requirements.txt
├── android/
│   ├── app/                 # Native Kotlin / Jetpack Compose source
│   ├── gradle/
│   ├── .github/workflows/   # Android APK CI workflow
│   ├── DESIGN.md
│   └── build.gradle.kts
├── screenshots/             # UI screenshots of the PC prototype
├── .gitignore
└── README.md
```

---

## Planned Backend Roadmap (Not Yet Implemented)

The following items are **planned** for future iterations and are **not** included in v4.0:
- Lightweight backend service to poll `poe.pl.ua` centrally and serve cached JSON snapshots (reducing repeated requests from clients).
- Historical archive of schedule changes and outage statistics.
- Server-sent push notifications for schedule updates and emergency alerts.
- Optional Telegram bot integration using the same normalized API.

---

## Privacy & Security

- No API keys, tokens, passwords, signing keystores, or personal data are included in this repository.
- Android release signing keys (`.keystore` / `.jks`) are kept strictly outside version control.
- `.gitignore` excludes build artifacts, local caches, and environment/secret files.
