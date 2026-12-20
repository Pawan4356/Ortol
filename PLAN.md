# Ortol — Plan

A trimmed fork of [Metrolist](https://github.com/MetrolistGroup/Metrolist) that keeps its UI/UX, turns it into an **offline-first music library** filled by **paste a YouTube link → download**, and adds **device-to-device library sync over Wi-Fi** (same router or phone hotspot).

> Based on a read of Metrolist `main` (Dec 2026). It is a Kotlin Multiplatform project:
> `shared/` (logic and Compose UI), `androidApp/`, `desktopApp/`, `iosApp/`.
> Licence is **GPL-3.0**, so the fork must stay GPL-3.0 and keep the copyright and attribution headers.

---

## 1. What Ortol is

| Pillar | Description |
|---|---|
| **UI/UX** | Keep Metrolist's Material 3 Expressive design: player, miniplayer, library, lyrics, themes, fonts, animations. |
| **Paste → Download** | Paste a YouTube or YouTube Music link (song, playlist or album). It resolves, downloads the audio, tags it with metadata, cover art and lyrics, and adds it to the library. |
| **Offline-first** | After a track is downloaded, everything works with no network: playback, library, playlists, lyrics, EQ. The network is only used to resolve and download links. |
| **Library Sync** | Pair your devices and send only the tracks the other device is missing, over Wi-Fi (same router or phone hotspot). **No Bluetooth, no cloud.** |

Target platforms: **Android, Linux, Windows**. iOS and macOS are dropped.

Repo: `git@github.com:Pawan4356/Ortol.git` · App ID: `com.pawan.ortol` (proposed, permanent after the first release)

---

## 2. Features to REMOVE

Legend: 🔴 remove · 🟡 remove for now (easy to add back later) · 🟢 keep · 🔵 keep but repurpose

### 2.1 Online / streaming-only features
| Feature | Where it lives | Decision | Why |
|---|---|---|---|
| Home feed, Explore, moods/genres, charts, recommendations | `ui/screens/HomeContent.kt`, `HomeShelfBuilder.kt`, `BrowseContent.kt` | 🔴 | Online-only. Home becomes "Recently added / Most played / Playlists" from the local DB. |
| Streaming playback (play without downloading) | `youtube/playback`, SABR (`jvmSharedMain`), `AndroidQueueTransitions`, `SabrPlaybackCache.kt` | 🔴 | Only local files get played. The stream-resolution code is **kept for downloading**. |
| Read-through audio cache (as opposed to downloads) | `storage/ReadThroughAudio.kt`, `AudioCacheBudget.kt`, `KIND_CACHE` | 🔴 | Not needed once nothing streams. |
| Global YouTube search | `SearchContent.kt`, `SearchScreen.kt` | 🔵 | **Keep as Search → Download.** Results show a download button instead of playing. Needs internet and shows "offline" without it. Local library search also stays. |
| Artist / album pages from YouTube | `ArtistScreen.kt`, `AlbumContent.kt`, `AboutArtistContent.kt` | 🔵 | Rebuild them from local data only. |
| Related songs / radio / autoplay | `RelatedSongMap`, queue autoplay | 🔴 | Online. Can be replaced by local shuffle or "similar from library". |
| Podcasts and episodes | `PodcastContent.kt`, `PodcastEntity`, `EpisodeListeningProgress` | 🔴 | Out of scope. |
| Video playback | desktop `VideoPlayer.kt`, video modes in the player | 🔴 | Audio-only app. |
| Music-video → song matching | `api/musicvideo/*` | 🔵 | **Keep for downloads.** If you paste a music-video link, it finds the clean studio track and its metadata (§3.1). |
| Canvas / animated artwork (Apple Music, Spotify, YTM) | `api/artwork/*`, `DesktopAnimatedArtworkCache.kt`, `meow/nyx/spotlib` | 🔴 | Online and heavy. Static cover art is embedded in the file instead. |
| SponsorBlock | `playback/sponsorblock` | 🟡 | Could instead be used **at download time** to trim non-music parts. That would be a nice extra. |
| Content filters (AI-generated, explicit-only, SFW) | content settings | 🔴 | You pick every track yourself. |

### 2.2 Account, social and cloud
| Feature | Where | Decision | Why |
|---|---|---|---|
| Google / YouTube Music sign-in, cookies, dataSyncId | `auth/*`, `desktopApp/auth`, `WebCookieUtils`, `LinuxSecretServiceWriter` | 🔴 | Not needed for public links, and it avoids putting your account at risk. Replaced by a **local profile + device pairing**. (Open question §6.) |
| YT library sync (likes, playlists, subscriptions) | repository and viewmodel code | 🔴 | Replaced by Ortol Sync. |
| Listen Together | `listentogether/*`, `listenTogetherProto/`, `ui/listentogether` | 🔴 | Online relay server. |
| Discord Rich Presence | `discord/*`, `DiscordRpcEditing.kt` | 🔴 | |
| Scrobbling: Last.fm, ListenBrainz, Teal.fm | `scrobble/*`, `api/lastfm`, `api/listenbrainz`, `api/teal`, `lastfm.properties` | 🔴 | |
| Casting: Google Cast, F-Cast, Sonos, DLNA | `cast/*`, `iosApp/Casting`, `androidApp/cast`, `JmDnsCastDiscovery` | 🟡 | Remove now. DLNA is the only one that works offline, so it could come back later. |
| Remote API / MCP server | `remoteapi/*`, `RemoteApiSettings.kt` | 🔴 | Attack surface, not needed. |
| Playlist imports: Spotify, Tidal, Deezer, Amazon Music, 30+ clients | `spotifyimport`, `tidalimport`, `deezerimport`, `amazonmusicimport`, `playlistimport`, `ForeignLibraryImport.kt` | 🟡 | Remove now. Later idea: "import playlist → queue downloads". |
| AI lyrics translation (OpenRouter and other providers) | `AiTranslationSettings.kt`, `OpenRouterAuth*`, `AiModelCatalog.kt` (~95 strings) | 🔴 | Online and paid. |
| Music recognition (Shazam), QS tile, recognizer widget | `recognition/*`, `quicksettings/`, `RecognizerWidgetReceiver`, `iosApp/Recognition` | 🔴 | Online. |
| Wrapped / yearly recap | `ui/wrapped/*` | 🟡 | Could work offline from local play counts. Low priority. |

### 2.3 Platform extras and infrastructure
| Feature | Where | Decision | Why |
|---|---|---|---|
| In-app updater | `update/*`, `androidApp/update`, `desktopApp/update` | 🔵 | **Keep, and point it at `Pawan4356/Ortol` GitHub Releases** (§3.4). Drop the nightly channel. |
| Sentry crash reporting | `androidApp/src/sentry`, sentry plugins | 🔴 | Telemetry. Keep the **local** crash log screen (`crash/*`). |
| Gradle Develocity build scans | `settings.gradle.kts` | 🔴 | |
| Android Auto | `androidApp/car` | 🟡 | Works offline, so it could stay. Drop it to cut scope. |
| Car lights integration | `androidApp/carlights` | 🔴 | Niche. |
| Android TV focus handling | `ui/tv/*` | 🔴 | |
| Home-screen widgets (music, playlist, turntable) | `androidApp/widget`, `iosApp/MetrolistWidget` | 🟡 | They work offline. Keep the basic music widget and drop the rest. |
| Shizuku integration | `shizuku-*` deps | 🔴 | |
| iOS app | `iosApp/`, `shared/src/iosMain` | 🟡 | See §6. |
| Packaging: AUR, Flatpak, Homebrew, Scoop, winget, Nix, fastlane, Crowdin | `aur/ flatpak/ packaging/ fastlane/ crowdin.yml flake.*` | 🔴 | Add your own later if needed. |
| Support / donate prompts, funding | `SupportPrompt.kt`, `funding.json` | 🔴 | |
| Windows proxy and trust store | `desktopMain/network` | 🟢 | Small, and helps downloads on Windows. |

### 2.4 KEEP (core UI/UX and offline)
| Feature | Notes |
|---|---|
| 🟢 Material 3 Expressive theme, dynamic colour, dark/AMOLED, custom fonts | `ui/theme`, `ui/design` |
| 🟢 Player screen, player, thumbnail, miniplayer and background styles | `ui/player` |
| 🟢 Library (songs, albums, artists, playlists), sorting, multi-select | `LibraryContent.kt`, `ui/selection` |
| 🟢 Local playlists, reorder, speed dial / pinned | `PlaylistEntity`, `SpeedDialItem` |
| 🟢 Lyrics, synced and plain | Fetched **once at download time** (LrcLib, KuGou, BetterLyrics…), then stored in `LyricsEntity` and embedded in the file. |
| 🟢 Equalizer, AutoEQ profiles, spectrum meter | `equalizer/*`, offline |
| 🟢 Sleep timer, crossfade, playback speed/tempo, skip silence | |
| 🟢 History and statistics | `HistoryContent.kt`, `StatisticsScreen.kt`, local only |
| 🟢 Backup / restore | `backup/*`. Local backup file only. |
| 🟢 Media session, notification, lockscreen; desktop tray and media keys | |
| 🟢 Translations (UI strings) | Keep `composeResources/values*`, drop Crowdin automation. |
| 🔵 **DeviceConnect** | `deviceconnect/*`: mDNS discovery (`_metrolist-connect._tcp`), WebSocket server, ECDH pairing with SAS confirmation, encryption. Today it is used for playback handoff. **Repurpose it as the Sync transport.** This is a big head start. |
| 🔵 **Download pipeline** | `storage/AudioStorage.kt`, `AudioRangeDownload.kt`, `AudioCacheManager.kt` (Android already writes real files and can export/remux to `.opus`), `KIND_DOWNLOAD`, `DownloadedPlaylists.kt` |
| 🔵 **Stream extraction** | InnerTubeX dependency, `youtube/extraction`, `quackjs` (JS deciphering). **Required for downloading.** |
| 🔵 Desktop FFmpeg (bytedeco/javacv) | Already bundled. Reuse it for transcoding and tagging on desktop. |

---

## 3. New features

### 3.1 Paste → Download ("YtToMp3")

**UX**
- A floating **"+" / paste** button on the Library screen. On Android, also a **Share-to-Ortol** target, so you can tap "Share" in the YouTube app.
- Auto-detect a link on the clipboard: "Download *Song Title*?"
- Accept `youtube.com/watch`, `youtu.be`, `music.youtube.com`, playlists (`list=`), albums (`OLAK5uy_…`) and Shorts audio.
- A download queue sheet with progress, pause/resume/retry and parallel downloads (default 3).

**Pipeline**
```
link → parse videoId / playlistId
     → InnerTubeX: metadata (title, artist, album, duration, thumbnail) + best audio stream
     → ranged download (resume-capable; reuse AudioRangeDownload)
     → fetch lyrics (once) + hi-res cover
     → write tags (ID3 / Vorbis comments / MP4 atoms) incl. cover + lyrics
     → insert Song/Album/Artist rows, kind = DOWNLOAD
```

**Format: keep the original, never transcode** *(decided)*
YouTube serves **Opus (~130–160 kbps, webm)** and **AAC (~128 kbps, m4a)**. It never serves MP3.
- Save exactly what YouTube sends, with no re-encoding and no quality loss. Opus is remuxed from webm into an `.opus` (Ogg) container, which Metrolist already does on Android. AAC is saved as `.m4a`.
- **Setting: Preferred format = Opus (default) / AAC.** YouTube offers both streams for every song (itag 251 = Opus ~160 kbps, itag 140 = AAC 128 kbps), so the setting only changes which one gets downloaded. It needs no extra library or processing, and file sizes are about the same (~1 MB per minute). If the preferred stream is missing, fall back to the other one.
- No MP3 encoder means no FFmpeg or LAME is needed on Android.
- Tagging: use **jaudiotagger** (JVM, works on Android) for Vorbis comments (`.opus`) and MP4 atoms (`.m4a`).

**Metadata: what you get when you paste a link**

Yes. The link is resolved through InnerTubeX (YouTube Music's own API) *before* downloading, so the download sheet shows title, artist and cover, and you can edit them before saving. How much you get depends on the link type:

| Link type | Examples | Title | Artist(s) | Album | Track no. / year | Cover | Lyrics |
|---|---|---|---|---|---|---|---|
| **YT Music song** (the "audio track" type: an official song) | `music.youtube.com/watch?v=…` for an album song | ✅ clean | ✅ all artists, separate | ✅ | ✅ from the album page | ✅ square album art, up to ~1200 px | ✅ synced if found |
| **Album / playlist link** | `OLAK5uy_…`, `list=PL…` | ✅ | ✅ | ✅ | ✅ track numbers in order | ✅ | ✅ |
| **Official music video** | `youtube.com/watch?v=…` (a VEVO-style video) | ✅ after matching | ✅ after matching | ✅ after matching | ✅ after matching | ✅ album art after matching | ✅ |
| **Regular upload** (fan upload, live set, remix) | any video | ⚠️ raw video title, e.g. "Artist - Song (Official Video) [HD]" | ⚠️ channel name | ❌ | ❌ | ⚠️ 16:9 video thumbnail, cropped to square | ⚠️ sometimes |

How each case gets clean data:
1. **Song / album links:** InnerTube's player and next responses give title, artists, duration and thumbnails. The album page gives album name, year and track number.
2. **Music videos:** Metrolist already has `api/musicvideo/MusicVideoCounterpart` and its matcher, which find the matching **studio song**. Ortol can then download the clean audio track instead of the video's audio (no intro or skits) and use that song's metadata.
3. **Regular uploads:** clean up the title. Split on " - ", strip "(Official Video)", "[HD]", "Lyrics" and similar. Show the edit form pre-filled with the guess so you can correct it.
4. **Lyrics:** looked up once, by title + artist + duration, from LrcLib, KuGou or BetterLyrics. These providers already exist in `api/lyrics`.

Tags written into every file: title, artist, album artist, album, track number, year, duration, cover art (embedded JPEG), lyrics (synced LRC where the format supports it), and the YouTube `videoId` (custom tag). The `videoId` lets sync and re-downloads match the same song across devices. Genre is **not** available from YouTube. It can be left empty or set by hand.

**Storage**
- Android: `Music/Ortol/<Artist>/<Album>/<Title>.opus` through MediaStore. Other music players can see the files, and they survive an uninstall.
- Desktop: `~/Music/Ortol/…`, configurable.
- The filename comes from `readableAudioFileName()`, which already exists.

> Note: downloading from YouTube may break YouTube's ToS (Metrolist's README has the same warning). Use it for personal use only, and don't redistribute the files.

### 3.2 Library Sync between devices

**Core idea: sync a manifest, then move only the missing files.**

Each device keeps a **library manifest** (JSON):
```json
{
  "deviceId": "…", "updatedAt": 1766200000,
  "tracks": [{ "videoId": "dQw4w9WgXcQ", "sha256": "…", "size": 4123456,
               "format": "opus", "title": "…", "artist": "…", "addedAt": … }],
  "playlists": [{ "id": "…", "name": "…", "trackIds": ["…"], "updatedAt": … }]
}
```
Sync = exchange manifests → compute the diff → pull missing files (verified by sha256) → merge playlists → done.

**What syncs (decided): songs and playlists only.** Likes, play counts, history, stats, settings and lyrics edits stay on each device.

**Deletes are local only (decided).** Deleting a song or playlist removes it only on that device. To stop the next sync from sending it straight back, each device keeps a private **"don't re-sync" list** of what you deleted. It is never sent to the other device. The list can be cleared under Settings → Sync → "Deleted items", or by downloading the song again.

**Playlist merge rules**
- Playlists are matched by a stable `id` created on the device that made the playlist.
- A playlist that exists only on the other device gets copied, unless it is on your "don't re-sync" list.
- If both devices have the playlist, the one edited most recently (`updatedAt`) wins: name, order and songs. Missing songs in it are pulled automatically.

**Transport: Wi-Fi only.** This covers two setups, and the code is the same for both:
- **Same router:** laptop and phone on the same home Wi-Fi.
- **Phone hotspot:** the laptop joins the phone's hotspot. No internet is needed.

Expected speed: **10–40 MB/s**. A ~2 GB library (500 songs) copies in **about 1–4 minutes**. After the first sync, only new songs are sent, so syncs take seconds.

#### LAN/Hotspot sync design (built on DeviceConnect)

```
Discover   mDNS "_ortrol-sync._tcp"  ──(fallback)──►  QR code with ip:port + one-time key
Pair       existing ECDH + SAS code confirmation (both screens show 6 digits)
Control    WebSocket: HELLO → MANIFEST_REQ/MANIFEST → DIFF
Transfer   plain HTTP(S) on the same Ktor server: GET /track/{sha256}
           • Range requests → resumable
           • 3–4 parallel streams → saturates Wi-Fi
           • sha256 verify → insert into DB
```
- Hotspot caveat: some Android hotspots block multicast, so mDNS fails. That is why the **QR code fallback** matters (laptop shows the QR, phone scans it, or the reverse).
- Use Ktor server-cio and websockets, which are already dependencies, on Android and desktop.
- Android: run the transfer in a foreground service and hold a Wi-Fi lock, so it doesn't stall when the screen turns off.
- **Direction (decided): two-way, initiator and receiver.** Either device can start a sync by tapping "Sync with…". The other device shows an accept prompt, or auto-accepts if it is trusted. Both sides then exchange manifests, and each ends up with the union of both libraries. No device is the master.
- Settings: auto-accept from trusted devices, choose which playlists to sync.

### 3.3 Local-first data changes
- **Home screen** becomes: Continue listening, Recently added, Most played, Your playlists, Download queue status.
- **Artist/Album pages** come from the local DB, using embedded cover art.
- **Database**: drop the online-only tables (podcasts, recognition history, related songs, set-video-IDs, import matches). Add `sha256`, `format`, `bitrate` and `originDeviceId` to the downloaded-track table. Write a Room migration, or start a fresh schema since it's a new app.

---

### 3.4 New-release notice
- On app start (once per day at most, and **only if online**), call `GET https://api.github.com/repos/Pawan4356/Ortol/releases/latest`. This needs no auth and no account.
- Compare the release `tag_name` (`v1.2.0`) with the app version. Metrolist's `update/ReleaseVersion.kt` and `LatestRelease.kt` already do this comparison.
- If the release is newer, show a dismissible banner or dialog with the changelog (release body, rendered as markdown; the renderer is already a dependency) and a **Download** button.
  - Android: download the `.apk` asset, then open the system installer (needs the `REQUEST_INSTALL_PACKAGES` permission). Metrolist's Android updater already does this.
  - Desktop: open the release page, or download the installer for the current OS.
- Settings: "Check for updates" toggle and a "Check now" button. Offline, it silently does nothing.
- Important: every release APK **must be signed with the same key**, or Android refuses to update. Keep the keystore safe, and store it in GitHub Actions secrets for CI builds.

## 4. Roadmap

| Phase | Goal | Main tasks |
|---|---|---|
| **0. Fork & build** | It builds and runs unchanged | Push to `Pawan4356/Ortol`, rename package `com.metrolist.*` (app ID, name, icons), build Android and desktop, set up your own APK signing key, remove Sentry, Develocity and packaging. Point the updater at your repo. |
| **1. Strip** | Offline-only shell | Remove everything marked 🔴 in §2, one feature per commit so each removal can be reverted. Replace Home with local sections. Remove login. The app should open and play local files with the network off. |
| **2. Paste → Download** | Core feature | Paste box, share intent, link parser, metadata preview and edit sheet (including music-video → song matching), download queue (reuse the existing download code), tagging with jaudiotagger, lyrics and cover at download time, MediaStore save. Opus/M4A only. |
| **3. LAN / Hotspot Sync** | Main sync | Manifest and diff engine with unit tests, repurpose DeviceConnect, HTTP file endpoint with Range + parallel transfers, QR fallback, sync UI and progress. |
| **3b. Releases** | Update notice | **Done in Phase 0:** pushing to `android-build`, `linux-build` or `windows-build` builds that platform in GitHub Actions. A `v*` tag builds all three and attaches them to a Release, which the in-app check reads (§3.4). Remaining: simplify the desktop updater to match the new file names. |
| **4. Extras** | Nice to have | SponsorBlock trim at download time, offline Wrapped, DLNA, "re-download missing track from YouTube by videoId". |

---

## 5. Decisions made
| Topic | Decision |
|---|---|
| YouTube extraction breakage | Handle it when it happens (pull fixes from InnerTubeX/Metrolist). |
| Fork strategy | **Hard fork, delete the removed code.** Repo: `git@github.com:Pawan4356/Ortol.git` · App ID: `com.pawan.ortol` (proposed, permanent after the first release) |
| Platforms | **Android, Linux, Windows.** iOS and macOS dropped. |
| Builds | **GitHub Actions only** (the laptop can't run the Android SDK). Branches `android-build`, `linux-build`, `windows-build`. Tags `v*` publish a release. |
| Name | **Ortol** (`com.pawan.ortol`) |
| Search | **Search → Download** plus the paste box. Local library search too. |
| Format | **Opus default**, AAC as a setting. |
| What syncs | **Songs + playlists only.** |
| Deletes | **Local only**, with a private "don't re-sync" list. |
| Pairing | Confirm a 6-digit code once, then the device is trusted and syncs auto-accept. |
| Save location | Public `Music/Ortol/<Artist>/<Album>/`. |
| New releases | Shown in the app, read from GitHub Releases (§3.4). |
| YouTube sign-in | **Dropped.** |
| Transport | **Wi-Fi only** (same router or phone hotspot), with a QR fallback when mDNS is blocked. |
| Sync | **Two-way.** One device initiates, the other accepts. Both end up with the union. |
| Android storage rules, hotspot multicast | Accepted. Handled through MediaStore and the QR fallback. |
| Legal | Personal use only. |

---

## 6. Open questions
None blocking. Next step: **Phase 0** (copy into the `Ortol` repo, rename, build).
