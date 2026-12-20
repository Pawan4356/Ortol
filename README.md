# Ortol

**Offline music with a beautiful touch.**

An offline-first music player for **Android, Linux and Windows**.
Paste a YouTube or YouTube Music link, download the audio with full metadata, and play it anywhere, with no account and no internet needed after the download.
Devices sync their libraries with each other over Wi-Fi.

> Status: early development. See [PLAN.md](PLAN.md) for the roadmap.

## Features (planned)

- Material 3 Expressive UI, including the player, library, lyrics, equalizer and themes
- Paste a link or search, then download as Opus (default) or AAC, tagged with title, artist, album, cover art and lyrics
- Fully offline playback from your local library
- Two-way library sync between your devices over Wi-Fi or a phone hotspot
- In-app notice when a new release is published

## Building

Builds run in GitHub Actions. Push to a build branch to build that platform:

| Branch | Output |
|---|---|
| `android-build` | `Ortol.apk` (signed release), or `Ortol-debug.apk` when the signing secrets are not set |
| `linux-build` | `Ortol-linux-x64.AppImage` |
| `windows-build` | `Ortol-windows.zip` (portable) |

Download the file from the workflow run's **Artifacts** section.
Pushing a version tag (`v1.2.3`) builds all three and attaches them to a GitHub Release, which the in-app update notice reads.

Android signing secrets (Settings → Secrets and variables → Actions): `KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD`.

To build locally you need JDK 25, and the Android SDK for Android builds.

## Credits and license

Ortol is a fork of **[Metrolist](https://github.com/MetrolistGroup/Metrolist)** by MetrolistGroup and its contributors.
The UI, playback engine and YouTube Music integration come from their work, and the git history keeps their commits.

Licensed under the **GNU General Public License v3.0**, the same as Metrolist. See [LICENSE](LICENSE).

Downloading from YouTube may violate YouTube's Terms of Service. Ortol is meant for personal use only.
