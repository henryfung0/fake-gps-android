# Fake GPS Android

[![Android CI](https://github.com/henryfung0/fake-gps-android/actions/workflows/android.yml/badge.svg)](https://github.com/henryfung0/fake-gps-android/actions/workflows/android.yml)
[![License: GPL-3.0](https://img.shields.io/badge/License-GPL--3.0-blue.svg)](LICENSE)

Android app to spoof/mock GPS location for testing and gaming (Pokémon GO, Monster Hunter Now, etc.).

## Download

**Latest APK:** [app-debug.apk](https://github.com/henryfung0/fake-gps-android/releases/latest/download/app-debug.apk)

Releases are built automatically by CI when a `v*` tag is pushed.

⚠️ **WARNING**: Using mock location with games may result in account suspension or bans. This app is for personal use only. Use at your own risk. No method is 100% undetectable.

## Features

- 🗺️ **Map-based location picker** — tap the map or drag the pin to select coordinates (Leaflet in a WebView, OpenStreetMap tiles)
- 🔍 **Address search** — look up places by name using Nominatim (OpenStreetMap)
- 🕹️ **Floating joystick** — after Start mocking, a blue floating button appears over other apps (needs "draw over other apps" permission); tap to expand a joystick pad and drag to walk in any direction at a typed speed (one-line km/h number input with −/+ steppers, remembered), jump straight to a ★ favorite coordinate (same postcard image/category/spot-background rows as Map Favorites), tap **Collected** at a favorite to mark it collected and leave Favorites (tap again to revert), tap **⏭ Next favorite** to hop to the next favorite, or stop mocking without reopening the app; Settings → Joystick has a live preview (same overlay code), floating-icon choice, and show/hide checkboxes for every panel element
- 🗺️ **Map popup & point** — tapping the Map shows a white popup (no triangle tip) above a coloured point with a white ring; Settings → Map Popup previews it at the top and lets you pick the point colour (blue/green/red/purple/orange/black) and tick which parts show — name, coordinate, copy, favorite, postcard, and distance
- ⭐ **Favorite locations** — save places as chips; tap to jump to one, long-press to remove
- 📝 **Manual coordinates** — enter latitude/longitude directly with validation
- ▶️ **One-tap start/stop** — foreground service keeps mock location active while the app is minimized, with a Stop action in the notification
- 📍 **GPS jitter** — optional ±2 m random drift for apps that expect moving location samples
- 💾 **Remembers state** — restores the last location, jitter setting, and favorites
- ✉️ **Postcards on map** — the ✉️ toggle under the History button on the Map page expands a black box to tick Mushroom / Flower / Hidden / Unknown; postcards of the ticked types near the visible map area show as image markers (spot badge + colored border), and tapping an image moves the location pin/arrow to that postcard's coordinate
- 📮 **Postcards tab** — browse Pikmin postcards synced live from [henrypc.vercel.app](https://henrypc.vercel.app) (`/meta.json`, `/data/data<N>.json`, `/api/cards`) in the Map page's dark theme; ☰ top-left menu (scrolling) has the website settings — Category / Source / Spot / ⭐ Favorite (☆ Favorite / 🚫 Not interested / Others) / Timezone / Order / Columns / Hide (collected / error / unknown coordinate only); each card has **Collected** (bottom-left), a **☆ star** (top-right) to favorite, **✈ Fly there**, and dragging the card image or info bar left/right marks it **🚫 Not interested** with a tilt/fade/fly-out animation (drag again or Undo in the card dialog brings it back; nothing is deleted), which jumps back to the Map with the coordinate filled in, ready for you to press Start mocking
- 🔐 **Google sync** — sign in with the same Google account as the website (browser login via `/api/auth?action=login&return=app`, returns through the `henrypc://auth` deep link); Collected/Reported marks, ☆ Favorites (favTs) and 🚫 Not interested (niTs, same signed-timestamp merge rule as the website) and settings (sort, columns, hide toggles, Favorite-section filter, category/spot exclusions) sync both ways via each user's own Google Drive appDataFolder through `/api/state` with a Bearer session token, and are kept locally when offline
- 📴 **Offline fallback** — if map tiles/scripts can't load, the picker falls back to manual coordinates and favorites
- 🪵 **Crash & error logging** — uncaught crashes plus key app events (mock start/stop, FLP failures, update/search/sync errors) are sent to [Sentry](https://sentry.io) when a DSN is configured (see Build)

## Requirements

- Android 7.0+ (API 24 or higher)
- Physical device (emulators don't support mock location)
- Developer Options enabled on device

## Setup Instructions

### 1. Enable Developer Options

1. Go to **Settings → About Phone**
2. Tap **Build Number** 7 times
3. Enter your PIN/pattern if prompted

### 2. Select Mock Location App

1. Go to **Settings → System → Developer Options** (or **Settings → Developer Options**)
2. Find **Select mock location app**
3. Choose **Fake GPS**

### 3. Install & Run

Install the debug APK built from source (see below) or let CI produce it, then open **Fake GPS** and tap **Start Mocking**.

## Build

Requirements: JDK 17 and the Android SDK with Platform 33 and Build-Tools 34.0.0.

```bash
./gradlew assembleDebug
```

The APK is written to `app/build/outputs/apk/debug/app-debug.apk`.

Sentry error reporting is optional: pass a DSN at build time via `SENTRY_DSN=https://... ./gradlew assembleDebug` or `./gradlew assembleDebug -PsentryDsn=https://...`. When empty, the Sentry SDK is disabled and the app logs only to logcat (`adb logcat -s FakeGPS:* MockLocationService:*`). CI reads the DSN from the `SENTRY_DSN` repository secret.

CI (`.github/workflows/android.yml`) builds on every push/PR to `main` and uploads the debug APK as an artifact.

## Project Structure

```
app/src/main/
├── AndroidManifest.xml
├── assets/map.html                  # Leaflet map picker + offline fallback
├── java/com/example/fakegps/
│   ├── FakeGpsApp.kt                # Application class initializing logging
│   ├── AppLog.kt                    # Logcat + Sentry breadcrumbs/error events
│   ├── MainActivity.kt              # UI, search, favorites, map bridge
│   ├── PostcardsActivity.kt         # Postcards tab: henrypc sync, filters, tap-to-set mock GPS
│   ├── MockLocationService.kt       # Foreground service pushing mock locations (GPS + network)
│   └── MockLocationState.kt         # Shared state + SharedPreferences persistence
└── res/                             # Layout, drawables, strings, theme
```

## How It Works

- The service registers test providers for `gps` and `network` via `LocationManager.addTestProvider`, then pushes a fresh `Location` once per second with `setTestProviderLocation`.
- Latitude/longitude are validated and clamped; with jitter enabled, each tick applies up to ±2 m of random offset.
- The map is rendered by Leaflet from a CDN over OpenStreetMap tiles and communicates with the app through a `JavascriptInterface` bridge.

## Notes

- The map and address search need an internet connection; the mock location itself works offline.
- If mock location is not enabled for the app, the app shows an error banner with a shortcut to Developer Options.

## License

This project is licensed under the GNU General Public License v3.0 — see [LICENSE](LICENSE).


## iOS Bluetooth GPS (experimental, feature/bluetooth-gps-ios)

Settings → General → **📡 iOS Bluetooth GPS**: this Android phone pretends
to be an external Bluetooth GPS receiver named **FakeGPS** and broadcasts
the current mock coordinate once per second, like iAnyGo's Bluetooth mode.
No app is needed on the iPhone — pair with "FakeGPS" in iOS
Settings → Bluetooth. Fly there / joystick / route move the broadcast
coordinate, so they should move the iPhone too.

Two standard profiles are served at the same time
(`BluetoothGpsService.kt`):

1. **BLE Location and Navigation Service (0x1819)** GATT peripheral —
   LN Feature 0x2A6A, Location and Speed 0x2A67, Navigation 0x2A68,
   Position Quality 0x2A69 (notify), advertised as `FakeGPS`.
2. **Classic Bluetooth SPP** streaming NMEA 0183 sentences
   ($GPGGA/$GPRMC/$GPGLL/$GPGSA/$GPGSV/$GPVTG), like classic GPS pucks.

Caveat: iOS officially only trusts MFi-certified GPS accessories for the
system location, so whether a given iOS version adopts this broadcast is
not guaranteed — this branch is for testing on a real iPhone.


## User log collection / share

Settings → General → **🧾 Logs → Share logs**. The app keeps a small
rotating log in its private storage (`LogCollector.kt`, ~1 MB max):
every `AppLog` info/warn/error, uncaught crashes, mock start/stop and
Bluetooth GPS events (advertising, BLE connect/subscribe, SPP client).
Nothing is uploaded automatically.

Sharing builds one text report — device/app/Android version, mock +
Bluetooth GPS state, permission states, the collected log, and this app
process's own logcat tail — and opens the Android share sheet so the
user can send it (WhatsApp, email, Drive…) for support. Tokens/secrets
and email addresses are scrubbed; coordinates are kept, so check the
file before sharing. **Clear logs** wipes the on-device log.
