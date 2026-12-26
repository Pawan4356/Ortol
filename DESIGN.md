# Ortol Design

This file explains Ortol from A to Z in two parts:

- **[Part 1: How Ortol works](#part-1-how-ortol-works)**: where every piece of data comes from, where it goes,
  and what the app does with it, from tapping a song to hearing it.
- **[Part 2: Visual design system](#part-2-visual-design-system)**: colour, type, shape, spacing, motion and the
  components built from them.

Each topic in Part 1 starts with the **technical detail** (the real names, files and terms), then gives an
**in plain words** version that needs no programming knowledge.

---

# Part 1: How Ortol works

## Contents

- [A. The whole app in one minute](#a-the-whole-app-in-one-minute)
- [B. Glossary](#b-glossary)
- [C. How the code is organised](#c-how-the-code-is-organised)
- [D. The big picture: one diagram](#d-the-big-picture-one-diagram)
- [E. Talking to YouTube Music](#e-talking-to-youtube-music)
- [F. Browsing and searching](#f-browsing-and-searching)
- [G. Pressing play: from a tap to sound](#g-pressing-play-from-a-tap-to-sound)
- [H. The queue, shuffle and magic shuffle](#h-the-queue-shuffle-and-magic-shuffle)
- [I. Downloads, the song cache and pasted links](#i-downloads-the-song-cache-and-pasted-links)
- [J. Importing a Spotify playlist from CSV](#j-importing-a-spotify-playlist-from-csv)
- [K. Lyrics](#k-lyrics)
- [L. Where data is stored](#l-where-data-is-stored)
- [M. Device Connect and library sync](#m-device-connect-and-library-sync)
- [N. Casting to speakers and TVs](#n-casting-to-speakers-and-tvs)
- [O. Starting the app](#o-starting-the-app)
- [P. When things go wrong](#p-when-things-go-wrong)
- [Q. Privacy and offline mode](#q-privacy-and-offline-mode)
- [R. Backups, imports and updates](#r-backups-imports-and-updates)
- [S. Where to find things in the code](#s-where-to-find-things-in-the-code)

---

## A. The whole app in one minute

Ortol is a music player for Android, Linux and Windows. It has **no account and no login**.

1. **The catalogue comes from YouTube Music.** When you search, open Home or open an album, Ortol asks
   YouTube Music's own servers for the information, the same way the YouTube Music website does.
2. **The sound also comes from YouTube's servers**, the first time. Ortol works out a working audio link
   for the song and streams it.
3. **Everything you keep stays on your device.** Your library, playlists, likes, listening history and
   lyrics live in a database file on the device. Downloaded songs are ordinary audio files.
4. **After a download, no internet is needed.** Ortol plays the file from disk.
5. **Your devices can share with each other directly**, over your home Wi-Fi, with no cloud in between
   (Device Connect and library sync).

```mermaid
flowchart LR
    You((You)) --> App[Ortol app]
    App -- "search, browse, song info" --> YTM[(YouTube Music servers)]
    App -- "audio, first play" --> CDN[(YouTube audio servers)]
    App -- "lyrics" --> LYR[(Lyrics websites)]
    App <-- "library, history, playlists" --> DB[(Database on your device)]
    App <-- "downloaded songs" --> Files[(Audio files on your device)]
    App <-- "Wi-Fi, no cloud" --> Other[Your other device]
```

**In plain words:** Ortol is like a librarian who looks books up in a huge public library (YouTube Music),
reads them out loud to you, and makes you your own copy of any book you want to keep at home.

---

## B. Glossary

Terms used throughout this file, from most to least common.

| Term | What it really is | In plain words |
|---|---|---|
| **Kotlin** | The programming language the whole app is written in. | The language the app's instructions are written in. |
| **Kotlin Multiplatform (KMP)** | One codebase compiled for several platforms. Common code lives in `shared/`. | Write it once, run it on phone and computer. |
| **Compose / Compose Multiplatform** | The UI toolkit. Screens are Kotlin functions that describe what to draw. | The part that draws buttons, lists and pages. |
| **Source set** | A folder of code built only for some platforms: `commonMain` (all), `androidMain`, `desktopMain`, `jvmSharedMain` (Android and desktop). | Shelves: one shared by everyone, others just for the phone or computer. |
| **InnerTube** | YouTube's private web API: the JSON requests its own apps send (`/youtubei/v1/search`, `/browse`, `/next`, `/player`). | The secret back door YouTube's own apps use to fetch data. |
| **InnerTubeX** | The library Ortol uses to build and send InnerTube requests (a dependency, pinned in `gradle.properties`). | A ready-made translator for talking to YouTube. |
| **Client profile** | Which YouTube app Ortol pretends to be for a request (web, Android, iOS, TV, VisionOS…). Each gets different formats and rules. | Different "disguises" that open different doors. |
| **Visitor data** | An anonymous visitor ID YouTube hands out, stored in settings and sent with each request. Ortol has no login, so this is its only session. | A wristband that says "returning guest", without a name on it. |
| **Stream resolver** | `DefaultStreamResolver`: the code that turns a video ID into a playable audio address. | The part that finds where the actual sound lives. |
| **googlevideo / CDN** | YouTube's media servers that deliver the audio bytes. | YouTube's warehouse full of sound files. |
| **SABR** | "Server ABR", YouTube's newer streaming protocol that sends audio in chunks through repeated requests instead of one plain file link. | Getting a song a few pages at a time instead of as one book. |
| **Direct / progressive stream** | A single HTTP address you can read like a file, with byte ranges. | One plain link to the whole song. |
| **PO token** | "Proof of origin" token: a value from YouTube's web anti-bot check (BotGuard) that some clients must attach. Ortol mints it in a hidden WebView. | A stamp proving the request came from a real browser. |
| **Signature / n-parameter** | Scrambled parts of stream addresses that must be unscrambled with YouTube's JavaScript. Ortol runs that JS with QuackJS. | A locked link that needs a small puzzle solved before it works. |
| **itag / format** | YouTube's ID for one encoding of a song (e.g. Opus in WebM, AAC in MP4) at a given bitrate. | Which "version" of the file: quality and type. |
| **Opus / AAC / WebM / M4A** | Audio codecs (Opus, AAC) and containers (WebM, MP4/M4A). | Ways of squeezing sound into a small file. |
| **Room** | The database library (Room 3) on top of SQLite. The schema is `MusicDatabase`, version 73. | The app's filing cabinet. |
| **Entity / DAO** | An entity is a table (e.g. `SongEntity`). A DAO is the list of queries (`DatabaseDao`). | A drawer, and the rules for finding things in it. |
| **Migration** | Code that upgrades an old database layout to the new one without losing data. Schemas are exported under `shared/schemas/`. | Rearranging the cabinet without throwing anything away. |
| **Settings** | `Settings.shared`: every preference, backed by DataStore on Android and a properties file on desktop. Secrets go into a secure store. | The app's notebook of your choices. |
| **Koin** | A dependency-injection library: it hands each part of the app the objects it needs (`di/` folders, `SharedModule.kt`). | A receptionist who gives every worker the tools they need. |
| **ViewModel** | A class that holds a screen's state and loads its data (`viewmodels/`). It survives screen rotation. | The brain behind each screen. |
| **StateFlow / Flow** | Kotlin streams of values. The UI collects them and redraws when they change. | A live feed: when it changes, the screen updates. |
| **Coroutine** | Lightweight background work in Kotlin (`suspend fun`, `launch`). | Doing chores in the background without freezing the screen. |
| **Media3 / ExoPlayer** | Android's media framework and player. `MusicService` is a Media3 `MediaLibraryService`. | Android's built-in music engine. |
| **Media session** | The system interface for lock-screen controls, notifications, headphones and Android Auto. | What lets your earbuds' buttons and lock screen control music. |
| **FFmpeg** | The decoding library the desktop app uses to turn compressed audio into raw sound. | The desktop's universal audio unpacker. |
| **PCM** | Raw, uncompressed audio samples sent to the speakers. | The actual sound waves as numbers. |
| **PipeWire / Java Sound** | Linux audio outputs. Ortol prefers PipeWire and falls back to Java Sound. | The pipes that carry sound to your speakers. |
| **Queue / occurrence** | `MusicQueue`: the ordered list of upcoming songs. Each entry has its own key, so the same song can appear twice. | Your "up next" list. |
| **Crossfade / gapless** | Fading one song into the next, or playing album tracks with no silence between them. | Smooth transitions between songs. |
| **Normalization** | Adjusting volume so loud and quiet songs sound equally loud. | Evening out the volume. |
| **mDNS / Bonjour** | Multicast DNS: how devices announce themselves on a local network without a server. | Devices shouting "I'm here!" on your Wi-Fi. |
| **Device Connect** | Ortol's own phone-to-computer link: discovery, pairing, remote control and library sync. | Your phone and laptop talking directly to each other. |
| **ECDH / HKDF / AES-GCM** | Key exchange, key derivation and encryption used by Device Connect. | The secret handshake and the lock on every message. |
| **HMAC** | A signature made with a shared secret, proving a request came from a paired device. | A wax seal only your paired devices can make. |
| **Manifest** | Library sync's list of what a device has (songs with their sha256, playlists). | An inventory list. |
| **sha256** | A fingerprint of a file's bytes. Any change gives a different value. | A fingerprint that proves a file arrived intact. |
| **DLNA / UPnP / Google Cast / FCast** | Protocols for sending media to TVs and speakers. | Ways of playing music on another speaker. |
| **Exportify CSV** | A spreadsheet file of a Spotify playlist exported by the Exportify website. | A list of your Spotify songs in a file. |
| **CI / GitHub Actions** | The cloud build system. Pushing to `android-build`, `linux-build` or `windows-build` builds that platform. | A robot that builds the app for you. |

---

## C. How the code is organised

**Technical.** The repository is a Gradle multi-module Kotlin project.

| Module | What it holds |
|---|---|
| `shared/` | Almost everything: the UI (Compose Multiplatform), screen state, YouTube requests and parsing, stream resolution, the database, settings, the queue, lyrics, Device Connect, library sync, CSV import, casting, backups. |
| `androidApp/` | Android-only parts: `MusicService` (Media3), the download service, notifications, widgets, Android Auto, Android screens and wrappers. |
| `desktopApp/` | Linux/Windows-only parts: the window, tray, keyboard shortcuts, media keys, `PlayerState` (desktop playback), the download manager, desktop screens. |
| `opusDecoder/` | Native Opus decoding support. |
| `branding/`, `assets/`, `scripts/` | Icons, artwork and helper scripts. |
| `shared/schemas/` | One JSON file per database version, used to test migrations. |

Inside `shared/src/` the code is split by platform:

```mermaid
flowchart TB
    common["commonMain<br/>runs everywhere"]
    jvm["jvmSharedMain<br/>Android + desktop"]
    android["androidMain<br/>Android only"]
    desktop["desktopMain<br/>desktop only"]
    common --> jvm
    jvm --> android
    jvm --> desktop
    android --> AA["androidApp"]
    desktop --> DA["desktopApp"]
```

Inside each app the code follows the same layers. Each layer only talks to the one below it:

```mermaid
flowchart TB
    UI["Screens (Compose)<br/>ui/"] -->|"user actions"| VM["ViewModels and state<br/>viewmodels/, state/"]
    VM -->|"asks for data"| REPO["Repositories<br/>YouTubeRepository, LyricsRepository"]
    VM -->|"play, pause, queue"| PB["Playback<br/>PlayerSession, MusicQueue"]
    REPO --> NET["Network<br/>InnerTubeX, Ktor/OkHttp"]
    REPO --> DB["Database<br/>MusicDatabase (Room)"]
    PB --> RES["Stream resolver<br/>youtube/playback/"]
    PB --> OUT["Platform player<br/>ExoPlayer / FFmpeg"]
    VM -.->|"reads, writes"| SET["Settings.shared"]
```

**In plain words:** think of a restaurant. The **screens** are the dining room. The **ViewModels** are the
waiters, who take your order and bring the food. The **repositories** are the kitchen, which fetches
ingredients from suppliers (YouTube, lyrics websites) or from the pantry (the database). The **player** is
the chef who actually cooks: it turns data into sound.

---

## D. The big picture: one diagram

```mermaid
flowchart LR
    subgraph Device["Your device"]
        UI["Screens"] --> VM["ViewModels"]
        VM --> Repo["YouTubeRepository"]
        VM --> Queue["Queue"]
        Queue --> Player["Player engine"]
        Player --> Resolver["Stream resolver"]
        Player --> Speakers(("Speakers"))
        VM --> Lyrics["LyricsRepository"]
        VM --> Importer["CSV importer"]
        Importer --> Repo
        Repo <--> DB[("ortol.db")]
        Lyrics <--> DB
        Player <--> Files[("Cache and downloads")]
        VM <--> Settings[("Settings")]
    end
    Repo -- "InnerTube JSON" --> YT[("music.youtube.com")]
    Resolver -- "/player" --> YT
    Resolver -- "audio bytes" --> CDN[("googlevideo.com")]
    Lyrics --> Web[("LRCLIB, KuGou, SimpMusic…")]
    VM -- "releases/latest" --> GH[("GitHub")]
    VM <-- "encrypted, LAN only" --> Peer["Your other device"]
```

Every arrow that leaves "Your device" is a network request. Offline mode cuts all of them (see
[Q](#q-privacy-and-offline-mode)).

---

## E. Talking to YouTube Music

**Technical.**

- All catalogue data comes from **InnerTube**, YouTube Music's internal JSON API, through the InnerTubeX library.
  The app-facing entry point is `shared/.../api/YouTubeRepository.kt`. The operations live next to it:
  `YouTubeSearchOperations`, `YouTubeBrowseOperations`, and parsers such as `YouTubeAlbumParser`,
  `YouTubePlaylistParser` and `YouTubeArtistParser`.
- Main endpoints:
  - `search`: search results and suggestions.
  - `browse`: Home, albums, artists, playlists, moods and genres, podcasts.
  - `next`: the "up next" list, radio and related songs for a song.
  - `player`: playback details for one video, including the available audio formats.
- **Session.** Ortol never signs in. `AnonymousYouTubeSession` installs only the stored **visitor data**
  (`Settings.visitorData`). On first launch it fetches fresh visitor data and saves it. Leftover login cookies
  from an older install are removed.
- **Parsing.** YouTube's responses are deeply nested JSON "renderers". Parsers pull out the useful fields and
  turn them into Ortol's own models (`shared/.../model/`), mainly `SongItem`, `AlbumItem`, `ArtistItem` and
  `PlaylistItem`. Everything else in the app works with these models, never with raw JSON.
- **Pagination.** Long lists come in pages. A page ends with a *continuation* token that asks for the next one.
  `ContinuationPager` and `BrowseContinuationPager` handle this.
- **Locale.** `GlobalYouTube` sends the content language (`hl`) and country (`gl`) from your settings, so
  results match your region.
- **Retries.** `HttpRetry` retries failed requests with backoff. Errors are sorted into HTTP errors, network
  errors and other errors so the UI can show the right message.

```mermaid
sequenceDiagram
    participant VM as ViewModel
    participant R as YouTubeRepository
    participant X as InnerTubeX
    participant Y as music.youtube.com
    VM->>R: albumPage(browseId)
    R->>X: browse request (visitor data, hl, gl)
    X->>Y: POST /youtubei/v1/browse
    Y-->>X: JSON with renderers
    X-->>R: raw response
    R->>R: parse into AlbumItem + SongItem list
    R-->>VM: AlbumPage
    VM->>VM: update StateFlow, screen redraws
```

**In plain words:** Ortol talks to YouTube Music the same way the YouTube Music website does, but as an
anonymous guest. It asks "what's on Home?", "find songs called X" or "what's on this album?", gets back a big
messy answer, and copies only the useful bits (title, artist, cover, length) onto its own tidy index cards.

---

## F. Browsing and searching

**Technical.**

- **Home.** `HomeViewModel` loads the Home feed from `browse` and keeps its shelves in order (Quick picks,
  albums, mixes and so on). Shelves can be expanded with their own continuation. Quick picks can also be built
  from your local listening history (related songs of what you played recently).
- **Search.** `SearchViewModel` waits **300 ms** after you stop typing, then asks for suggestions. Pressing
  enter runs the real search. Filters (Songs, Videos, Albums, Artists, Playlists) map to InnerTube search
  parameters. Your search history is saved in the `SearchHistory` table.
- **Album, artist and playlist pages.** `AlbumViewModel`, `ArtistViewModel` and `PlaylistPageLoader` load the
  first page, then more pages as you scroll. A fully loaded album whose songs are all downloaded opens straight
  from the database without a network request.
- **Content filters.** `BlockedContent` hides blocked artists and, if enabled, songs YouTube labels as
  AI-generated from feeds and recommendations.
- **Images.** Covers and artist photos load through the Coil image library with a disk cache. Artist photos
  can also come from Last.fm (`LastFmArtistCache`).

**In plain words:** when you open Home, Ortol asks YouTube for today's shelves and draws them. When you type
in search, it waits until you pause for a moment, so it doesn't ask after every letter, then shows
suggestions. Covers are saved after the first load so they appear instantly next time.

---

## G. Pressing play: from a tap to sound

This is the most complex part of the app.

**Technical. Step by step:**

1. **Tap.** The screen calls the platform's playback controller: `PlayerConnection` on Android, `PlayerState`
   on desktop. Both implement the shared `PlayerSession` interface.
2. **Queue.** The song and its context (album, playlist or radio) go into `MusicQueue`. The current song is
   marked and its position saved.
3. **Local first.** The player checks for a **downloaded file** first, then the **song cache**. If either exists,
   it plays that file and no network is used.
4. **Resolve.** If there is no local copy, the **stream resolver** (`DefaultStreamResolver`) turns the video ID
   into audio:
   1. It chooses a **client profile** (web, Android, iOS, TV, VisionOS…), using `ClientHealthTracker` to prefer
      clients that worked recently.
   2. It sends a `player` request and receives the list of formats.
   3. If the client needs one, it attaches a **PO token** (minted in a hidden WebView by
      `PageBoundPoTokenMinter`) and unscrambles the **signature** with YouTube's JavaScript (QuackJS).
   4. It picks the best audio format for your quality setting.
   5. It returns a `PlaybackResource`: either a **direct** URL, or a **SABR** stream that fetches the audio in
      chunks.
5. **Decode and play.**
   - **Android:** `MusicService` (a Media3 `MediaLibraryService`) feeds the resource to **ExoPlayer**. Custom
     audio processors add the equalizer (`EqualizerAudioProcessor`), normalization
     (`NormalizationAudioProcessor`) and crossfade (`PcmCrossfade`). The media session drives the notification,
     lock screen, Bluetooth buttons and Android Auto.
   - **Desktop:** `PlayerState` decodes with **FFmpeg** into PCM and writes it to **PipeWire** (Linux) or
     **Java Sound** (fallback, and Windows).
6. **While it plays:**
   - The audio being streamed is captured, and once you have heard enough (past one-third on Android) it is
     saved into the **song cache**.
   - The **next two songs are pre-cached**: their first 1 MiB is fetched so the next track starts instantly.
   - About 30 seconds before the end, the next song is prepared for **gapless** play or **crossfade**.
   - **Listening history** is written to the database (`Event`, `PlayCountEntity`).
   - **Lyrics** for the song are fetched (see [K](#k-lyrics)).
   - The queue and position are **checkpointed** to settings, so the app can resume after a restart.

```mermaid
flowchart TD
    Tap["You tap a song"] --> Q["Add to MusicQueue"]
    Q --> D{"Downloaded?"}
    D -- yes --> PlayFile["Play the file"]
    D -- no --> C{"In song cache?"}
    C -- yes --> PlayFile
    C -- no --> Pick["Pick a client profile<br/>(ClientHealthTracker)"]
    Pick --> Player["POST /youtubei/v1/player"]
    Player --> Tok{"Needs PO token<br/>or signature?"}
    Tok -- yes --> Mint["Mint token in WebView,<br/>unscramble with QuackJS"]
    Tok -- no --> Fmt
    Mint --> Fmt["Choose best audio format"]
    Fmt --> Kind{"Direct or SABR?"}
    Kind -- direct --> URL["Read from googlevideo URL"]
    Kind -- SABR --> Chunks["Fetch in chunks"]
    URL --> Dec
    Chunks --> Dec
    PlayFile --> Dec["Decode<br/>ExoPlayer (Android) / FFmpeg (desktop)"]
    Dec --> FX["Equalizer, normalization, crossfade"]
    FX --> Out(("Speakers"))
    Dec -.-> Cache["Save into song cache"]
    Dec -.-> Hist["Write listening history"]
```

**In plain words:** when you press play, Ortol first looks on your own shelf: is this song already
downloaded or saved from last time? If yes, it just plays it. If not, it asks YouTube where the sound file
is. YouTube makes this tricky: it hides the address behind puzzles and wants proof that a real browser is
asking. Ortol solves those, gets the sound, unpacks it into real sound waves, adjusts the volume and EQ, and
sends it to your speakers. While the song plays, it quietly keeps a copy and gets the next song ready so
there's no pause.

---

## H. The queue, shuffle and magic shuffle

**Technical.**

- `MusicQueue` (shared) holds two lists: the **original order** and the **displayed order**. Shuffle reorders
  the displayed list and keeps the original, so turning shuffle off restores it. Each entry has a unique `key`,
  so duplicates are allowed. "Play next" inserts right after the current song. "Add to queue" appends.
- **Radio / auto load more.** When the queue runs out, Ortol asks the `next` endpoint for more songs related to
  the current one.
- **The shuffle button cycles:** Off → Shuffle → Magic (online only) → Off (`MagicShuffle.kt`).
- **Magic shuffle:**
  1. Picks up to **3 seed songs** from the queue at random (skipping local files, uploads and podcasts).
  2. Asks YouTube for a radio for each seed (`startRadio`).
  3. Drops songs already in the queue, mixes the rest and keeps **12**.
  4. Adds them to the queue, then **spreads them evenly between the songs still to come**: never directly after
     the current song, with even gaps. For example, with 6 queued songs (Q) and 3 recommendations (R) the order
     becomes `Q Q R Q Q R Q Q R`.
  5. Turning magic off removes the added songs that haven't played yet.
- The queue is saved as a `QueuePlaybackState` (songs, position, repeat mode, radio seed) on every change, so
  it survives restarts.

**In plain words:** the queue is your "up next" list. Shuffle mixes it but remembers the original order.
Magic shuffle goes a step further: it looks at a few songs you queued, asks YouTube for similar music, and
sprinkles about a dozen new songs through your queue, one every few tracks, so you discover new music without
losing your own picks.

---

## I. Downloads, the song cache and pasted links

**Technical.**

- **Two kinds of saved audio:**
  - The **song cache** is automatic. Songs you play are kept up to a size limit and evicted, least recently used
    first, when space runs out. Tracked in the `CachedAudioEntity` table.
  - **Downloads** are manual and permanent until you delete them.
- **Download flow:** queue the request (saved to disk first, so it survives a crash) → resolve the stream the
  same way as playback → fetch the audio (up to 3 attempts on Android) → write to a temporary file → validate →
  **tag** it (title, artist, album, cover, lyrics) → move it into place → mark it downloaded in the database.
  Only complete, validated files are ever shown as downloaded.
- **Android:** `DownloadService` with a notification. The queue is persisted (`DownloadQueuePersistence`).
  `AacM4aExporter` writes tagged M4A files.
- **Desktop:** `DownloadManager`, with `downloads.json` as the catalogue and a saved download queue.
  `AudioDownloadTranscoder` converts and tags files. If the catalogue file is damaged, the app saves a copy
  (`downloads-unreadable-*.json`) and recovers the readable entries.
- **"Keep playlists downloaded"** watches downloaded playlists and downloads songs added to them later.
- **Pasted links** (`download/PastedLinks.kt`): `findYouTubeLink` finds a YouTube or YouTube Music URL anywhere
  in shared or pasted text. `resolvePastedSong` fetches the song's details, and if the link is an official
  **music video**, swaps it for the clean **studio track** (no intro or skits) using `MusicVideoResolver`. The
  "Download from link" dialog then downloads it.

```mermaid
flowchart LR
    Link["Paste or share a link"] --> Find["findYouTubeLink"]
    Find --> Res["resolvePastedSong<br/>(swap music video for studio track)"]
    Res --> Q["Download queue<br/>(saved to disk)"]
    Q --> S["Stream resolver"]
    S --> Get["Fetch audio"]
    Get --> Tmp["Temporary file"]
    Tmp --> Check{"Complete and valid?"}
    Check -- no --> Retry["Retry, up to 3 times"]
    Check -- yes --> Tag["Tag: title, artist, cover, lyrics"]
    Tag --> Final["Downloads folder"]
    Final --> DBm["Mark downloaded in ortol.db"]
```

**In plain words:** the **cache** is like a short-term memory: recently played songs are kept so they start
instantly, and old ones are forgotten when space runs out. A **download** is a song you've decided to keep
forever. Paste a YouTube link and Ortol works out which song it is (and swaps a music video for the clean
album version), saves it, and writes the name, artist and cover inside the file so any music app can show
them.

---

## J. Importing a Spotify playlist from CSV

**Technical.** `shared/.../playlist/CsvPlaylistImport.kt`.

1. **Read the file** (`PlaylistCsv`). Columns are found by their header (e.g. "Track Name", "Artist Name(s)",
   "Album Name", "Duration"). Without headers, column 1 is the title and column 2 the artist. Each row becomes
   an `ImportTrack`.
2. **Search each row** (`PlaylistImporter`). Searches run **2 at a time**. The query is "title + first artist".
   It searches **Songs** first, then **Videos** only if no song is a confident match. It keeps the top 8
   results.
3. **Score each result** (`TrackMatcher`):
   - The title is normalised: lower case, punctuation removed, and "(feat. …)", "[Remastered]" and " - Radio Edit"
     stripped.
   - Title similarity is the share of words the two titles have in common. Below **0.5** the result is rejected
     at once.
   - Artist and duration agreement raise the score. Words like "live", "cover", "karaoke", "remix", "sped up" and
     "slowed" count against a result unless the original has them too.
   - A result needs a score of at least **0.62** to be accepted.
4. **Save as it goes.** Matches are saved to the database every few seconds (`ImportTrackMatch` table), and
   progress is saved to settings. That is what makes **pause, resume** and recovery after a crash work.
5. **Throttling.** If YouTube refuses or rate-limits a search, every worker waits for the same pause, so the
   whole import backs off together, then retries.
6. **Finish.** The matched songs become a local playlist. Tracks without a match are listed so you can see what
   was missed.

```mermaid
flowchart LR
    CSV["Exportify CSV"] --> Parse["PlaylistCsv<br/>rows → ImportTrack"]
    Parse --> Search["Search 'title + artist'<br/>Songs, then Videos"]
    Search --> Score["TrackMatcher score"]
    Score --> Ok{"score ≥ 0.62?"}
    Ok -- yes --> Save["Save match<br/>(every ~3 s)"]
    Ok -- no --> Miss["Not found list"]
    Save --> PL["Local playlist"]
    Search -. "rate limited" .-> Wait["Everyone pauses, then retries"]
```

**In plain words:** Spotify can't give its songs to another app, but it can export a list of names. Ortol
reads that list, searches YouTube Music for each song, and checks each result carefully: does the title
match, is it the same artist, roughly the same length, and not a karaoke or live version? Good matches go
into your new playlist, saved as it goes, so you can pause and carry on later.

---

## K. Lyrics

**Technical.** `shared/.../repository/LyricsRepository.kt` and `api/lyrics/`.

- **Lookup order:** saved lyrics in the database (`LyricsEntity`) first, then online providers in the order you
  set in settings. The default order starts with YouTube captions, YouTube's own lyrics, SimpMusic and Limusic.
  LRCLIB, KuGou, BetterLyrics, Paxsenix, Lrcred and Lyprio are also available.
- **Formats:** plain text, **LRC** (time-stamped lines, `[01:23.45] line`) and word-by-word timing
  (`LrcTiming`, `MlxParser`). The best result by provider priority is stored, so it works offline next time.
- **Extras:** translation (`LyricsTranslationClient`), romanization of non-Latin scripts (`romanizer/`),
  per-song timing offset, and an editor with autosave (`LyricsEditorAutosave`).
- Downloaded files also carry the lyrics inside their tags.

**In plain words:** when a song starts, Ortol checks whether it already has the lyrics. If not, it asks
several lyrics websites in your preferred order and keeps the best answer. "Synced" lyrics have a time
written next to each line, which is how the app highlights the line being sung.

---

## L. Where data is stored

**Technical.**

| What | Android | Desktop (Linux) | Desktop (Windows) |
|---|---|---|---|
| **Database** (`MusicDatabase`, Room, schema v73) | App-private `databases/` | `~/.local/share/ortol/ortol.db` | App data folder |
| **Settings** | DataStore (`ortolPreferencesDataStore`) | `~/.config/ortol/settings.properties`, large values in `settings-blobs/` | Settings file in the app folder |
| **Secrets** (visitor data, pairing secrets) | Encrypted with an Android Keystore AES-256 key | System keyring via `secret-tool`. If that is missing, an owner-only file in `~/.local/state/ortol/` | Encrypted with Windows DPAPI (`WindowsEncryptedSecretStore`) |
| **Downloads** | App storage, plus a download index | Downloads folder plus `downloads.json` | Same as Linux |
| **Song cache** | App cache directory | App cache directory | App cache directory |
| **Crash reports** | App files | `~/.local/share/ortol/crashes/` | App folder |

**Main database tables:**

| Table | Holds |
|---|---|
| `SongEntity`, `ArtistEntity`, `AlbumEntity`, `PlaylistEntity` | Your library: songs, artists, albums, playlists, likes. |
| `SongArtistMap`, `SongAlbumMap`, `AlbumArtistMap`, `PlaylistSongMap` | Which songs belong to which artist, album or playlist, in order. |
| `Event`, `PlayCountEntity`, `HistorySnapshot` | Listening history and play counts (used for history, statistics and recommendations). |
| `LyricsEntity` | Saved lyrics. |
| `FormatEntity` | The audio format last used for each song. |
| `CachedAudioEntity` | What is in the song cache. |
| `SearchHistory` | Past searches. |
| `RelatedSongMap` | Related songs, used for local recommendations. |
| `ImportTrackMatch` | Progress of CSV imports. |
| `SpeedDialItem`, `PodcastEntity`, `RecognitionHistory` | Speed Dial pins, podcasts, song recognition history. |

**Rules the code follows:** migrations never delete data. The full queue is written before its position, so a
crash can't mix two queues. A damaged file is copied aside before anything is rewritten.

**In plain words:** your library lives in one database file, like a spreadsheet with many tabs. Your choices
live in a settings file. Anything secret is locked with the operating system's own safe (Keystore, keyring or
Windows protection). Music is kept as ordinary audio files.

---

## M. Device Connect and library sync

**Technical.** `shared/.../deviceconnect/` (protocol, pairing, encryption) and `sync/` (library sync).

1. **Discovery.** Each device announces itself on the local network with **mDNS/Bonjour** and listens for others.
   On networks that block this (some phone hotspots), you can connect by IP address and port instead.
2. **Connection.** Devices open a TCP/WebSocket connection to each other's built-in server
   (`LocalDeviceServer`).
3. **Handshake.** Each side sends a hello and its identity, then both derive a session key with **ECDH (P-256)
   + HKDF**. Every later message is encrypted with **AES-GCM**.
4. **Pairing.** The first time, both screens show the **same code**. You approve it on both devices within five
   minutes. Both then store a **pair secret**, so later reconnects are automatic. Pairing is mutual and doesn't
   chain: pairing A with B and B with C doesn't pair A with C.
5. **Identity.** Ortol has no account, so every device is "anonymous" and the account check is only a filter. If a
   device can't read its own secret store yet (for example, a Linux machine without `secret-tool`), it reports
   itself as **unresolved** and pairing is refused. That is the "Account identity unavailable" message.
6. **Remote playback.** One device plays the sound (the *target*). The other is a remote control (the
   *controller*). Commands such as play, seek, reorder or add-to-queue travel as encrypted JSON. The target
   sends back its queue state and a playback clock.
7. **Library sync.** `/sync/v1/*` on the same server:
   - Requests are signed with **HMAC-SHA256**, using a key derived from the pair secret, plus a timestamp and a
     one-time nonce. Unpaired devices, clocks more than 5 minutes apart, replays and non-LAN addresses are
     rejected.
   - The initiator fetches the peer's **manifest** (AES-GCM encrypted), runs `planSync`, pulls missing songs
     **3 at a time** (resuming partial files), checks each file's **sha256**, applies new or newer playlists,
     then asks the peer to sync back. Both end up with the union.
   - Songs match by video ID. Deleting something adds it to a private "don't re-sync" list instead of deleting
     it on the other device.
   - Liked songs travel as a list of IDs when **Sync liked songs** is on. The other device shows them as a separate
     "Liked on <device>" playlist (id `LP_SYNCLIKED_…`, never sent back) and only changes its own Liked list when
     you like a song or use "Add all to my Liked".
   - **Sync all downloads** off: only songs in synced playlists are copied. Only playlists made in Ortol sync;
     saved YouTube playlists stay on each device.

```mermaid
sequenceDiagram
    participant P as Phone
    participant L as Laptop
    P-->>L: mDNS: "Ortol device here"
    P->>L: connect (TCP)
    P->>L: hello + identity
    L->>P: hello + identity
    Note over P,L: ECDH → shared session key<br/>(everything after is AES-GCM encrypted)
    P->>L: pairing request
    Note over P,L: both screens show the same code,<br/>you approve on both
    P->>L: GET /sync/v1/manifest (HMAC signed)
    L-->>P: encrypted manifest
    P->>P: planSync: what's missing?
    P->>L: GET song files (3 at a time)
    P->>P: check sha256, save
    P->>L: "now sync back"
```

**In plain words:** your phone and laptop find each other on your Wi-Fi like walkie-talkies on the same
channel. The first time, you check that both show the same code, a bit like Bluetooth pairing. After that
they trust each other and talk in a private code nobody else on the network can read. You can control music
on one from the other, and they can copy each other's downloaded songs and playlists, with no internet and
no cloud.

---

## N. Casting to speakers and TVs

**Technical.** `shared/src/jvmSharedMain/.../cast/`.

- Supports **DLNA/UPnP** (TVs and speakers), **Sonos**, **Google Cast** and **FCast**, found with mDNS and SSDP
  (UPnP) discovery.
- Ortol first offers the receiver the downloaded or cached file. Otherwise it asks YouTube for a direct
  stream. If only SABR is available, it buffers the song to a temporary file and serves it from a small local
  **proxy** server.
- DLNA and Sonos only get AAC, MP3, FLAC or WAV (never WebM/Opus), and the proxy URL ends with the right file
  extension because some TVs check it.
- State is polled (every second while playing on DLNA and Sonos) or pushed by the receiver (Google Cast,
  FCast).

**In plain words:** casting sends the music to another speaker or TV. Ortol becomes a tiny radio station on
your network that the speaker tunes into, and it makes sure the file is in a format the speaker understands.

---

## O. Starting the app

**Technical.**

- **Android** (`App.kt`, `AppStartup.kt`, `MainActivity.kt`): set up Koin and settings → open the database
  (running migrations) → apply the anonymous YouTube session → bind `MusicService` → restore the saved queue
  (paused) → load Home. Slow tasks are deferred until after the first frame.
- **Desktop** (`Main.kt`): load settings and the secret store → open the database → apply visitor data (fetch it if
  missing) → restore playback (`PlayerState.onDependenciesReady`) → load Home → start Device Connect if enabled →
  start automatic backups and cache housekeeping. On Linux and macOS a background loop keeps retrying the system
  keyring until it is readable.

```mermaid
flowchart LR
    A["Load settings<br/>and secrets"] --> B["Open ortol.db<br/>(migrate if needed)"]
    B --> C["Anonymous YouTube session<br/>(visitor data)"]
    C --> D["Restore queue<br/>(paused)"]
    D --> E["Load Home"]
    E --> F["Device Connect,<br/>backups, cache cleanup"]
```

**In plain words:** when the app opens, it reads your settings, opens your library, puts on its "guest
wristband" for YouTube, puts your last queue back where you left it, and draws Home. Housekeeping jobs run
afterwards so the app appears quickly.

---

## P. When things go wrong

**Technical.**

- **Playback failures** (`PlaybackFailure`, `docs/playback.md`): first a bounded recovery (new URL, another client
  profile, refreshed PO token). A CDN 403 refreshes the player config and token once, then excludes that client.
  Auto-skip to the next song is off by default. When on, it stops after three skips in a row.
- **Client health:** `ClientHealthTracker` remembers which client profiles are failing and tries others first.
- **Network watch:** `PlaybackNetworkState` tracks connectivity. Desktop samples network interfaces every 2 seconds
  while visible.
- **Crash recovery** (`docs/crash-recovery.md`): crash reports are saved locally and offered on next launch. A
  database from a newer app version is refused rather than damaged.
- **Settings recovery:** damaged settings or catalogue files are copied aside and the readable parts kept.
- **Logs:** an in-app playback event log (`PlaybackEventLog`), and the desktop log viewer (Ctrl+Shift+L). Logs
  never contain cookies, tokens or account names (`DiagnosticRedaction.kt`).

**In plain words:** if a song won't load, Ortol quietly tries another way before giving up. If the app
crashes, it saves a report to show you next time. If a file gets damaged, it keeps a copy instead of throwing
your data away.

---

## Q. Privacy and offline mode

**Technical.**

- No account, no login, no analytics SDK. The only identifier sent to YouTube is anonymous visitor data.
- **Offline mode** (in the profile menu) sets `PlaybackNetworkStateStore.forcedOffline`, so the whole app treats the
  network as disconnected: no YouTube requests, no online lyrics, no magic shuffle. Only downloaded and cached
  music plays.
- Device Connect and library sync only accept local-network addresses and are end-to-end encrypted.
- Network destinations used by the app:

| Destination | Why |
|---|---|
| `music.youtube.com` (InnerTube) | Search, browse, song details, radio |
| `*.googlevideo.com` | Audio and video bytes |
| Lyrics providers (LRCLIB, KuGou, SimpMusic, …) | Lyrics, only for providers you enable |
| Last.fm | Artist photos |
| `api.github.com/repos/Pawan4356/Ortol/releases/latest` | Checking for a new release |
| Other devices on your LAN | Device Connect, library sync, casting |

**In plain words:** Ortol never knows who you are. It visits YouTube as an anonymous guest. Flip on offline
mode and it doesn't talk to the internet at all.

---

## R. Backups, imports and updates

**Technical.**

- **Backup** (`shared/.../backup/`): a ZIP containing the database and portable settings. Restore checks the
  backup's database against the current schema *before* replacing anything, and rolls back to your exact previous
  settings if it fails. Automatic backups run on a schedule (`AutoBackupSchedule`). Download queues and device
  pairings stay on the device.
- **Import from another app** (`ForeignLibraryImport`): merges libraries from InnerTune, ViMusic, Kreate,
  SimpMusic, Metrolist forks and others by recognising their database tables. Settings and audio files are not
  imported.
- **Updates** (`shared/.../update/`): reads `releases/latest` from GitHub and shows a notice when a newer
  version exists. Nothing is installed automatically.
- **Builds:** GitHub Actions builds `Ortol.apk`, the Linux AppImage and the Windows ZIP from the `android-build`,
  `linux-build` and `windows-build` branches. A version tag builds all three and attaches them to a release.

**In plain words:** a backup is a box with your library and settings in it. Ortol checks the box is good
before unpacking it. It can also take in libraries from other YouTube music apps, and it lets you know when a
new version is out.

---

## S. Where to find things in the code

All paths are under `shared/src/commonMain/kotlin/com/music/ortol/shared/` unless they say otherwise.

| I want to understand… | Start here |
|---|---|
| Screens and components | `ui/`, `androidApp/.../ui/`, `desktopApp/.../ui/` |
| A screen's data loading | `viewmodels/` (e.g. `HomeViewModel.kt`, `SearchViewModel.kt`, `PlayerViewModel.kt`) |
| YouTube requests and parsing | `api/YouTubeRepository.kt` and its neighbours |
| Anonymous session | `auth/AnonymousYouTubeSession.kt`, `state/GlobalYouTube.kt` |
| Getting a playable stream | `youtube/playback/DefaultStreamResolver.kt`, `StreamResolver.kt`, `youtube/strategy/ClientHealthTracker.kt` |
| The queue | `playback/MusicQueue.kt`, `playback/PlayerSession.kt` |
| Magic shuffle | `playback/MagicShuffle.kt` |
| Android playback | `androidApp/.../playback/MusicService.kt`, `PlayerConnection.kt` |
| Desktop playback | `desktopApp/.../state/playback/PlayerState.kt`, `shared/src/desktopMain/.../playback/ffmpeg/` |
| Downloads | `androidApp/.../playback/DownloadService.kt`, `desktopApp/.../storage/DownloadManager.kt`, `download/PastedLinks.kt` |
| Song cache | `androidApp/.../playback/AudioCacheManager.kt`, `desktopApp/.../storage/SongCacheManager.kt` |
| CSV import | `playlist/CsvPlaylistImport.kt` |
| Lyrics | `repository/LyricsRepository.kt`, `api/lyrics/` |
| Database | `db/MusicDatabase.kt`, `db/entities/`, `db/DatabaseMigrations.kt` |
| Settings | `settings/Settings.kt`, `constants/PreferenceKeys.kt`, platform `PlatformSettings.*.kt` |
| Device Connect | `deviceconnect/DeviceConnectManager.kt`, `docs/device-connect.md` |
| Library sync | `sync/`, `shared/src/jvmSharedMain/.../sync/LibrarySync.kt` |
| Casting | `shared/src/jvmSharedMain/.../cast/` |
| Backups and imports | `backup/` |
| Desktop keyboard shortcuts | `desktopApp/.../input/DesktopShortcuts.kt` |
| Detailed rules per area | `docs/` (`innertube.md`, `playback.md`, `audio-cache.md`, `device-connect.md`, …) |

---

# Part 2: Visual design system

Ortol's look in one place: colour, type, shape, spacing, motion and the components built from them.
Every value here comes from the app's code (`shared/src/commonMain/kotlin/com/music/ortol/shared/ui/theme/`
and `ui/components/`), so you can carry the system into another app and get the same feel.

The base is **Material 3 Expressive**, kept softer, rounder and more artwork-led than stock Material.

---

## 1. Principles

1. **Artwork leads.** The cover art of what's playing tints the whole UI. Chrome stays quiet so the music stands out.
2. **Soft and round.** Corners are generous (16–32dp). Hard edges only appear on lyrics text and dividers.
3. **Motion means something.** Things rise into place, springs settle, and colour changes cross-fade. Nothing snaps,
   and nothing moves when the system asks for reduced motion.
4. **Calm empty states.** An empty screen gets a small sleeping cat and one plain sentence, never an error-red wall.
5. **Works offline.** Every screen has a version that needs no network. Online-only extras, such as magic shuffle,
   step aside quietly.

---

## 2. Colour

![Palette](docs/design/palette.svg)

### Seeds

The UI is generated from a single **seed colour** using Material Color Utilities (via `materialkolor`).
The tonal palette, surfaces, containers and on-colours all come from the seed.

| Token | Hex | Use |
|---|---|---|
| `DefaultThemeColor` | `#6750A4` | Default seed (purple) |
| Teal | `#006A6A` | Preset |
| Green | `#386A20` | Preset |
| Rose | `#8C4A60` | Preset |
| Red | `#9C4146` | Preset |
| Gold | `#765A00` | Preset |
| `ArtworkFallbackSeedColor` | `#4285F4` | Used when artwork has no usable colour, which switches the palette to monochrome |

### Brand

| Token | Hex | Use |
|---|---|---|
| Ink | `#0F1326` | App-icon backdrop, splash, dark brand surfaces |
| Glyph | `#FFFFFF` | The two linked rings of the logo |

### Dynamic colour

- **From artwork:** the seed comes from the current song's cover. The palette style follows the cover's chroma:
  dull covers get Neutral or Monochrome, vivid ones get Vibrant or Expressive.
- **Palette styles:** Tonal Spot (default), Vibrant, Expressive, Rainbow, Fruit Salad, Monochrome, Neutral,
  Content, and Dynamic (picked from the artwork).
- **Legibility guard:** if a generated scheme fails contrast checks, it falls back to the default seed
  (`ColorSchemeLegibility.kt`).
- **Contrast level:** 0.0–1.0, passed straight to the scheme generator.
- **Pure black:** an optional dark variant that sets surfaces to `#000000`, for OLED screens.
- **Colour transitions:** when the seed changes, every scheme role is interpolated with
  `motionScheme.defaultEffectsSpec()` rather than swapped (`ColorSchemeMotion.kt`).

To recreate it: pick a seed, generate a Material 3 scheme (light and dark) with Tonal Spot, and animate between
schemes when the seed changes.

---

## 3. Typography

![Type scale](docs/design/type-scale.svg)

The font is the platform's system sans-serif, chosen per locale (`localeAwareSystemFontFamily`), so CJK, Arabic
and Indic scripts get proper fonts. Users can switch fonts in Appearance settings. Headlines are **bolder** than
stock Material, which gives the expressive feel.

| Role | Weight | Size / line height | Tracking |
|---|---|---|---|
| displayLarge | Bold | 57 / 64 | -0.25 |
| displayMedium | Bold | 45 / 52 | 0 |
| displaySmall | Bold | 36 / 44 | 0 |
| headlineLarge | Bold | 32 / 40 | 0 |
| headlineMedium | Bold | 28 / 36 | 0 |
| headlineSmall | Bold | 24 / 32 | 0 |
| titleLarge | SemiBold | 22 / 28 | 0 |
| titleMedium | SemiBold | 16 / 24 | 0.15 |
| titleSmall | SemiBold | 14 / 20 | 0.1 |
| bodyLarge | Regular | 16 / 24 | 0.5 |
| bodyMedium | Regular | 14 / 20 | 0.25 |
| bodySmall | Regular | 12 / 16 | 0.4 |
| labelLarge | Medium | 14 / 20 | 0.1 |
| labelMedium | Medium | 12 / 16 | 0.5 |
| labelSmall | Medium | 11 / 16 | 0.5 |

All sizes are in sp. **Lyrics** use their own size setting (`lyricsTextSize`, pinch to zoom) with a bold active
line and dimmed inactive lines.

---

## 4. Shape

![Shapes](docs/design/shapes.svg)

### Material shape scale (`OrtolShapes`)

| Token | Radius |
|---|---|
| extraSmall | 16dp |
| small | 20dp |
| medium | 24dp |
| large | 28dp |
| extraLarge | 32dp |

### Component shapes (`ComponentShapes`)

| Component | Radius |
|---|---|
| Small thumbnail (list rows) | 8dp |
| Thumbnail / grid cell | 12dp |
| Card | 20dp |
| Menu group | 20dp |
| Menu item | 8dp |
| Menu container | 28dp |
| Search bar | 24dp outside, 6dp per item |
| Bottom sheet | 32dp on the top corners |
| Album art (player) | 32dp |

### Expressive shapes

Material 3 Expressive `MaterialShapes` are used for playful surfaces:

- **Cookie:** the most used. Mini-player artwork, avatars and play buttons. It can rotate slowly while playing.
- **Sunny, Clover, SoftBurst, Puffy, Bun:** loading indicators, badges and generated playlist covers.
- **Toggleable button shapes:** icon buttons morph from round to squircle when checked
  (`IconButtonDefaults.toggleableShapes()`).

---

## 5. Spacing and layout

`MdSpacing` uses a 4dp base:

| Token | Value |
|---|---|
| xxs | 4dp |
| xs | 8dp |
| sm | 16dp |
| md | 24dp |
| lg | 32dp |
| xl | 48dp |

- Screen content uses `sm` (16dp) gutters, with `md`/`lg` between sections.
- Grid cells are inset 4dp from each other.
- Touch targets are at least 48dp; desktop compact controls go down to 40dp.
- Layouts adapt between phone (bottom nav), tablet (rail) and desktop (sidebar plus top bar), with a density
  scale factor setting for every surface.

---

## 6. Motion

![Motion](docs/design/motion.svg)

Built on **`MotionScheme.expressive()`**: spatial springs that slightly overshoot, and effect springs (colour,
alpha) that don't.

| Pattern | Spec | Where |
|---|---|---|
| **Staggered entrance** (`Modifier.expressiveEntrance(index)`) | `slowSpatialSpec`, 24dp rise, scale 0.96→1, fade 0→1, +70ms per index | Lists, cards, empty states, lyrics |
| **Bouncy press** | `spring(dampingRatio = 0.6, stiffness = 500)` | Player buttons, chips |
| **Settle** | `spring(dampingRatio = 0.8–0.9, stiffness = 600–700)` | Sheets, queue rows, removals (shrink plus scale to 0.85) |
| **Fade in / out** | `spring(StiffnessMediumLow)` in, `spring(StiffnessMedium)` out | Overlays, snackbars |
| **Short tweens** | 120–200ms for state flips, 320–500ms for crossfades, 1000ms for ambient loops | Icons, artwork, shimmer |
| **Colour scheme** | `defaultEffectsSpec()` interpolation of every role | Song changes |
| **Shimmer** | Moving highlight over placeholder shapes | Loading |

**Reduced motion.** `rememberReducedMotion()` follows the OS setting. Entrances, loops and colour animations
snap to their final state, and the empty-state cat holds still.

**Haptics.** Toggles fire an on/off tick (`hapticManager.toggle(on)`) and presses a click
(`HapticEvent.PRESS`). Haptics can be turned off in settings.

---

## 7. Signature surfaces

### Player

- **Backgrounds:** blurred artwork (default), solid, gradient, animated gradient, liquid.
- **Artwork:** compact, fullscreen or canvas (looping video cover), 32dp corners, swipe to change song.
- **Sliders:** default, wavy, squiggly, slim, linear and linear-wavy. The wavy and squiggly progress bars animate
  while playing.
- **Controls:** a connected button group (shuffle, repeat, sleep timer, lyrics). Checked buttons morph shape and
  take the primary colour.
- **Shuffle modes:** off, then shuffle (rounded shuffle icon), then **magic shuffle** (sparkle icon, adds online
  recommendations; only when online).

### Mini player

Expressive variant: cookie-shaped artwork that can rotate, an optional progress ring, and configurable buttons.

### Lyrics

Synced lines scroll so the active line sits at an anchor point. The edges fade (`fadingEdge`) and blur
progressively near the top. Word-by-word highlighting is used where the provider supports it.

### Empty states

![Empty state](docs/design/empty-state.gif)

`EmptyStateAnimation`: a 12-frame sleeping cat (100ms a frame) sized to the space it's given, with a centred
`bodyLarge` message underneath. It's used on empty library pages and when lyrics aren't found.

### Menus and sheets

A 28dp container holding 20dp groups of 8dp items, an icon and a label per row, and 32dp top corners on bottom
sheets.

---

## 8. Iconography

- **Style:** Material Symbols, **Rounded** by default (`OrtolIcons.Rounded`). Outlined icons are for secondary
  actions and Filled ones for selected states.
- **Size:** 24dp standard, 18dp in compact desktop bars, 20dp in menus.
- **Logo:** two linked rings, drawn as white strokes on Ink (`branding/ortol-flat.svg`).

---

## 9. Accessibility

- Contrast is checked on every generated scheme, with a fallback to the default seed.
- Visible focus outlines (`Modifier.focusOutline`) for keyboard, D-pad and TV.
- Live regions announce state changes, such as "Lyrics not found" and the shuffle state.
- Text scales with the system font size, and lyrics also support pinch to zoom.
- Every animation respects reduced motion.

---

## 10. Porting cheat-sheet

```kotlin
// Compose Multiplatform / Jetpack Compose
MaterialExpressiveTheme(
    colorScheme = dynamicColorScheme(seedColor = Color(0xFF6750A4), isDark = dark, style = PaletteStyle.TonalSpot),
    typography = /* the table in section 3, system font */,
    shapes = Shapes(
        extraSmall = RoundedCornerShape(16.dp), small = RoundedCornerShape(20.dp),
        medium = RoundedCornerShape(24.dp), large = RoundedCornerShape(28.dp),
        extraLarge = RoundedCornerShape(32.dp),
    ),
    motionScheme = MotionScheme.expressive(),
) { /* app */ }
```

```css
/* Web */
:root {
  --ortol-seed: #6750A4;  --ortol-ink: #0F1326;
  --radius-xs: 16px; --radius-sm: 20px; --radius-md: 24px; --radius-lg: 28px; --radius-xl: 32px;
  --space-1: 4px; --space-2: 8px; --space-3: 16px; --space-4: 24px; --space-5: 32px; --space-6: 48px;
  --spring-bouncy: cubic-bezier(.34, 1.56, .64, 1);   /* close to dampingRatio 0.6 */
  --spring-settle: cubic-bezier(.2, .9, .3, 1);
  --enter-rise: 24px; --enter-stagger: 70ms;
}
@media (prefers-reduced-motion: reduce) { * { animation: none !important; transition: none !important; } }
```
