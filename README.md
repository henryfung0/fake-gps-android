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
- ⭐ **Favorite locations** — save places as chips; tap to jump to one, long-press to remove
- 📝 **Manual coordinates** — enter latitude/longitude directly with validation
- ▶️ **One-tap start/stop** — foreground service keeps mock location active while the app is minimized, with a Stop action in the notification
- 📍 **GPS jitter** — optional ±2 m random drift for apps that expect moving location samples
- 💾 **Remembers state** — restores the last location, jitter setting, and favorites
- 📮 **Postcards tab** — browse Pikmin postcards synced live from [henrypc.vercel.app](https://henrypc.vercel.app) (`/meta.json`, `/data/data<N>.json`, `/api/cards`); filter by category/spot, search, tap a card to set its coordinate as the mock GPS location
- 🔐 **Google sync** — sign in with the same Google account as the website (browser login via `/api/auth?action=login&return=app`, returns through the `henrypc://auth` deep link); Collected/Reported marks and settings (sort, columns, hide toggles, category/spot exclusions) sync both ways through `/api/state` with a Bearer session token, and are kept locally when offline
- 🔄 **In-app update check** — on launch the app checks the latest GitHub release; if a newer APK exists it asks to download and install it (download progress + Android installer prompt)
- 📴 **Offline fallback** — if map tiles/scripts can't load, the picker falls back to manual coordinates and favorites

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

CI (`.github/workflows/android.yml`) builds on every push/PR to `main` and uploads the debug APK as an artifact.

## Project Structure

```
app/src/main/
├── AndroidManifest.xml
├── assets/map.html                  # Leaflet map picker + offline fallback
├── java/com/example/fakegps/
│   ├── MainActivity.kt              # UI, search, favorites, map bridge
│   ├── PostcardsActivity.kt         # Postcards tab: henrypc sync, filters, tap-to-set mock GPS
│   ├── MockLocationService.kt       # Foreground service pushing mock locations (GPS + network + fused, FLP mock mode)
│   ├── MockLocationState.kt         # Shared state + SharedPreferences persistence
│   └── UpdateManager.kt             # GitHub release check, APK download, installer launch
└── res/                             # Layout, drawables, strings, theme
```

## How It Works

- The service registers test providers for `gps` and `network` — plus the platform `fused` provider on Android 12+ — via `LocationManager.addTestProvider`, then pushes a fresh `Location` once per second with `setTestProviderLocation`.
- To stop Google Play Services' Fused Location Provider from reporting real fixes alongside the mock, the service also enables FLP mock mode (`setMockMode(true)`), calls `setMockLocation` on every tick, and clears mock mode when stopped.
- Latitude/longitude are validated and clamped; with jitter enabled, each tick applies up to ±2 m of random offset.
- The map is rendered by Leaflet from a CDN over OpenStreetMap tiles and communicates with the app through a `JavascriptInterface` bridge.

## Notes

- The map and address search need an internet connection; the mock location itself works offline.
- If mock location is not enabled for the app, the app shows an error banner with a shortcut to Developer Options.

## License

This project is licensed under the GNU General Public License v3.0 — see [LICENSE](LICENSE).
