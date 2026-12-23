<div align="center">

<img src="branding/ortol-icon.png" width="140" alt="Ortol icon" />

## Ortol: Offline music with a beautiful touch.

An offline-first music player for **Android, Linux and Windows**.
Paste a link, keep the song, and play it anywhere, with no account and no internet needed after the download.

[![Android](https://img.shields.io/badge/Android-7.0%2B-3DDC84?style=for-the-badge&logo=android&logoColor=white)](#download)
[![Linux](https://img.shields.io/badge/Linux-AppImage-FCC624?style=for-the-badge&logo=linux&logoColor=black)](#download)
[![Windows](https://img.shields.io/badge/Windows-Portable-0078D6?style=for-the-badge&logo=windows&logoColor=white)](#download)
[![Release](https://img.shields.io/github/v/release/Pawan4356/Ortol?style=for-the-badge&color=6750A4)](../../releases/latest)
[![License: GPL v3](https://img.shields.io/badge/License-GPLv3-6750A4?style=for-the-badge)](LICENSE)

</div>

## Screenshots

<p align="center">
  <img src="docs/screenshots/laptop-player.png" width="100%" alt="The player takes its colours from the cover art" />
</p>

<p align="center">
  <img src="docs/screenshots/laptop-lyrics.png" width="49%" alt="Synced lyrics next to the player" />
  <img src="docs/screenshots/laptop-playlist.png" width="49%" alt="A playlist imported from Spotify" />
</p>

<p align="center">
  <img src="docs/screenshots/laptop-import.png" width="49%" alt="Importing a Spotify playlist from a CSV file" />
  <img src="docs/screenshots/laptop-library.png" width="49%" alt="The library" />
</p>

<!-- Phone screenshots: save phone-home.png, phone-player.png, phone-lyrics.png and phone-library.png
     in docs/screenshots/ and remove these comment markers.

<p align="center">
  <img src="docs/screenshots/phone-home.png" width="24%" alt="Home on a phone" />
  <img src="docs/screenshots/phone-player.png" width="24%" alt="Player on a phone" />
  <img src="docs/screenshots/phone-lyrics.png" width="24%" alt="Lyrics on a phone" />
  <img src="docs/screenshots/phone-library.png" width="24%" alt="Library on a phone" />
</p>
-->

## Features

| | |
|---|---|
| 🎧 **Offline first** | Download a song once, play it forever. No internet needed after that. |
| 🔗 **Paste a link** | Paste or share a YouTube or YouTube Music link and the song downloads. |
| 🏷️ **Tagged files** | Every download keeps its title, artist, album, cover and lyrics. |
| 📥 **Import playlists** | Bring a Spotify playlist in from a CSV file (from Exportify). Pause, resume, or run it in the background. |
| ✨ **Magic shuffle** | Tap shuffle to cycle off → shuffle → magic. Magic adds new songs you might like (online only). |
| 🎤 **Synced lyrics** | Lyrics follow the song line by line or word by word. Translate or romanize them. |
| 🔁 **Device sync** | Keep your phone and laptop libraries the same over Wi-Fi. No cloud. |
| 🎨 **Looks like your music** | The cover art colours the whole app, with Material 3 Expressive design. |
| 🎚️ **Sound control** | Equalizer, crossfade, gapless playback, speed, pitch and skip silence. |
| 📡 **Cast** | Play on DLNA and UPnP speakers and TVs. |
| 🔒 **Private** | No account and no tracking. Offline mode cuts the network off completely. |

## Download

Get the latest build from **[Releases](../../releases)**:

| Platform | File |
|---|---|
| Android 7.0+ | `Ortol.apk` |
| Linux x64 | `Ortol-linux-x64.AppImage` |
| Windows | `Ortol-windows.zip` (portable, no installer) |

Version 1.0.0 ships the Android app. Linux and Windows builds will follow in a later release.

The app shows an in-app notice when a new release is published.

## Building

Builds run in GitHub Actions. Push to a build branch to build that platform:

| Branch | Output |
|---|---|
| `android-build` | `Ortol.apk` (signed release), or `Ortol-debug.apk` when the signing secrets are not set |
| `linux-build` | `Ortol-linux-x64.AppImage` |
| `windows-build` | `Ortol-windows.zip` (portable) |

Download the file from the workflow run's **Artifacts** section. Pushing a version tag (`v1.2.3`) builds all
three and attaches them to a GitHub Release, which the in-app update notice reads.

Android signing secrets (Settings → Secrets and variables → Actions): `KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`,
`KEY_ALIAS`, `KEY_PASSWORD`.

To build locally you need **JDK 25**, plus the Android SDK for Android builds:

```sh
./gradlew :desktopApp:run                 # run the desktop app
./gradlew :androidApp:assembleDebug      # build a debug APK
```

<details>
<summary><b>Project layout</b></summary>

| Module | What it holds |
|---|---|
| `shared/` | Kotlin Multiplatform core: UI (Compose Multiplatform), playback, downloads, lyrics, database, sync |
| `androidApp/` | Android app: Media3 service, Android Auto, widgets |
| `desktopApp/` | Linux and Windows app: Compose Desktop, tray, media keys |
| `branding/` | Icon sources; `scripts/gen_brand_assets.py` regenerates every platform icon |
| `docs/design/` | Design-system visuals used by `DESIGN.md` |

</details>

## Credits and license

Ortol is a fork of **[Metrolist](https://github.com/MetrolistGroup/Metrolist)** by MetrolistGroup and its
contributors. The UI, playback engine and YouTube Music integration come from their work, and the git history
keeps their commits.

Licensed under the **GNU General Public License v3.0**, the same as Metrolist. See [LICENSE](LICENSE).

> Downloading from YouTube may violate YouTube's Terms of Service. Ortol is meant for personal use only.
