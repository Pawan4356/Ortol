<div align="center">

<img src="branding/ortol-icon.png" width="140" alt="Ortol icon" />

# Ortol

### Offline music with a beautiful touch.

An offline-first music player for **Android, Linux and Windows**.
Paste a link, keep the song, and play it anywhere, with no account and no internet needed after the download.

[![Android](https://img.shields.io/badge/Android-7.0%2B-3DDC84?style=for-the-badge&logo=android&logoColor=white)](#download)
[![Linux](https://img.shields.io/badge/Linux-AppImage-FCC624?style=for-the-badge&logo=linux&logoColor=black)](#download)
[![Windows](https://img.shields.io/badge/Windows-Portable-0078D6?style=for-the-badge&logo=windows&logoColor=white)](#download)
[![License: GPL v3](https://img.shields.io/badge/License-GPLv3-6750A4?style=for-the-badge)](LICENSE)

</div>

---

<!--
Screenshots: save PNGs into docs/screenshots/ with these names and remove this comment block's markers
to show the gallery.

| Home | Player | Lyrics | Library |
|:-:|:-:|:-:|:-:|
| <img src="docs/screenshots/home.png" width="200"/> | <img src="docs/screenshots/player.png" width="200"/> | <img src="docs/screenshots/lyrics.png" width="200"/> | <img src="docs/screenshots/library.png" width="200"/> |

<img src="docs/screenshots/desktop.png" alt="Ortol on desktop" />
-->

## Why Ortol

<table>
<tr>
<td width="50%" valign="top">

### 🎧 Yours, offline
Download from a pasted YouTube or YouTube Music link, or from search, as **Opus** (default) or **AAC**. Each
file is tagged with title, artist, album, cover art and lyrics. After that, playback never needs the network.

</td>
<td width="50%" valign="top">

### 🎨 Artwork-led design
**Material 3 Expressive** throughout. The current cover art tints the whole app, with blurred, gradient and
liquid player backgrounds, wavy progress bars, and cookie-shaped artwork.

</td>
</tr>
<tr>
<td valign="top">

### ✨ Magic shuffle
The shuffle button cycles **off → shuffle → magic**. Magic shuffle keeps your queue shuffled and mixes in fresh
recommendations based on it. It only runs when you're online.

</td>
<td valign="top">

### 🎤 Synced lyrics
Time-synced and word-by-word lyrics that scroll with the song, with pinch-to-zoom text, translation and
romanization.

</td>
</tr>
<tr>
<td valign="top">

### 🔁 Device sync
Two-way library sync between your devices over Wi-Fi or a phone hotspot. No cloud and no account.

</td>
<td valign="top">

### 🎚️ Sound control
Equalizer, loudness normalization, crossfade, gapless playback, skip silence, playback speed and pitch, and
SponsorBlock for music videos.

</td>
</tr>
<tr>
<td valign="top">

### 📡 Cast anywhere
Send playback to DLNA and UPnP speakers and TVs on your network.

</td>
<td valign="top">

### 🔒 Private by default
No sign-in and no tracking. Offline mode cuts the app off the network completely, and screenshot blocking is
available.

</td>
</tr>
</table>

## Design

Ortol's colours, type, shapes and motion are documented in **[DESIGN.md](DESIGN.md)**, ready to reuse in other
apps.

<p align="center">
  <img src="docs/design/palette.svg" width="720" alt="Ortol palette" />
</p>
<p align="center">
  <img src="docs/design/shapes.svg" width="720" alt="Ortol corner radii" />
</p>
<p align="center">
  <img src="docs/design/type-scale.svg" width="720" alt="Ortol type scale" />
</p>

<p align="center">
  <img src="docs/design/empty-state.gif" width="160" alt="Sleeping cat empty state" /><br/>
  <sub>Nothing here yet: the sleeping cat that greets empty pages and songs without lyrics.</sub>
</p>

## Download

Get the latest build from **[Releases](../../releases)**:

| Platform | File |
|---|---|
| Android 7.0+ | `Ortol.apk` |
| Linux x64 | `Ortol-linux-x64.AppImage` |
| Windows | `Ortol-windows.zip` (portable, no installer) |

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
