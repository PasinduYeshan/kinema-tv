# Kinema for Android TV

[![Release](https://img.shields.io/github/v/release/PasinduYeshan/kinema-tv)](https://github.com/PasinduYeshan/kinema-tv/releases/latest)
[![Licence](https://img.shields.io/github/license/PasinduYeshan/kinema-tv)](LICENSE)
![Android TV 7.0+](https://img.shields.io/badge/Android%20TV-7.0%2B-3DDC84?logo=android&logoColor=white)
![Kotlin](https://img.shields.io/badge/Kotlin-Compose%20for%20TV-7F52FF?logo=kotlin&logoColor=white)
![Rust](https://img.shields.io/badge/Rust-kinema--core-000000?logo=rust)

Website: [kinematv.yeshandev.com](https://kinematv.yeshandev.com)

**A free, open-source Android TV and Google TV app for movies and series that
plays through your own Real-Debrid or AllDebrid account.** Browse a catalog,
pick a source, and watch in a built-in player made for the TV remote, with
subtitles from the video or OpenSubtitles. No
account with us, no ads, no tracking.

> Based on **[Kinema](https://github.com/ThilinaTLM/kinema)** by
> [ThilinaTLM](https://github.com/ThilinaTLM), a Rust desktop app for movies
> and series. This is an unofficial Android TV client that reuses Kinema's
> `kinema-core` rules. Please report issues with this app here, not upstream.

![Kinema on Android TV: the Shows tab with popular series and genre rows](docs/screenshots/shows.jpg)

## Contents

- [Features](#features)
- [Screenshots](#screenshots)
- [Install](#install)
- [Getting started](#getting-started)
- [Remote control](#remote-control)
- [FAQ](#faq)
- [Build from source](#build-from-source)
- [How it works](#how-it-works)
- [Roadmap](#roadmap)
- [Contributing](#contributing)
- [Credits and licence](#credits-and-licence)
- [Disclaimer](#disclaimer)

## Features

- **Made for the TV remote.** Home, Shows, Movies, My library and Settings
  tabs with a search button, in Compose for TV. Back always takes you up one
  level, and asks before leaving the app.
- **Catalog from Cinemeta or TMDB.** Popular rows and genre rows for movies
  and series, series seasons and episodes, ratings and descriptions. TMDB is
  optional and uses your own API token.
- **Sources from Torrentio and Peerflix**, ranked by Kinema's rules, in
  columns for quality, size and seeders. Labels show Dolby Vision and HDR10+,
  audio, codec, source and languages, and filters narrow the list to one
  quality. The release like the one you last played is listed first.
- **Plays through your debrid account.** Real-Debrid and AllDebrid. Tokens
  stay on the TV, encrypted with an Android Keystore key.
- **Built-in player (Media3 / ExoPlayer).** OK pauses, Left and Right seek,
  Back opens a title panel with *Resume*, *Play from beginning* and
  *Next episode*. Or hand the stream to an external player such as VLC or
  Kodi.
- **Subtitles and audio.** Pick any built-in subtitle or audio track, with
  readable names like *English · SDH* or *Japanese · 5.1*. Set your preferred
  languages once: subtitles in them come on by themselves, and your choice
  carries over to the next episode. Pick a soft shadow or a black box behind
  the text, in three sizes. No subtitles in your language? Search
  OpenSubtitles from the player.
- **Continue watching.** Resume points, watched state and the next episode,
  kept in a local library on the TV.
- **Fast on cheap TVs.** Rows and searches are cached in memory, and the
  release build runs at 8 to 20 ms per frame on a 32-bit TCL Google TV.

## Screenshots

| Home | Title page |
| --- | --- |
| ![Home tab with Continue watching and the library](docs/screenshots/home.jpg) | ![A series page with seasons and episodes](docs/screenshots/detail.jpg) |
| **Sources, filtered by quality** | **Player controls, subtitles lifted above them** |
| ![Sources for an episode in columns for quality, release, size and seeders, with Dolby Vision, HDR10+, audio and codec labels and quality filters at the top](docs/screenshots/sources.jpg) | ![Player controls with the seek bar, the captions button and Next episode, and a subtitle shown above them](docs/screenshots/controls.jpg) |
| **Title panel (Back while playing)** | **Subtitles and audio while playing** |
| ![Title panel with Resume, Play from beginning and Next episode](docs/screenshots/panel.jpg) | ![Track panel with the audio track, the subtitle tracks, Find more online and Style](docs/screenshots/tracks.jpg) |
| **Subtitles and audio settings** | **Search** |
| ![Settings for subtitles on or off, preferred languages, audio language and subtitle style](docs/screenshots/subtitle-settings.jpg) | ![Search results for movies and shows](docs/screenshots/search.jpg) |
| **Settings** | |
| ![Settings with the debrid account connected](docs/screenshots/settings.jpg) | |

## Install

Kinema for Android TV is not on the Play Store. Install the APK from
[GitHub Releases](https://github.com/PasinduYeshan/kinema-tv/releases/latest).
It runs on Android TV and Google TV 7.0 (API 24) or later, on ARM (32 and
64-bit) and x86_64.

**With a computer (adb):**

1. On the TV, turn on *Developer options* and *USB debugging* (or *Network
   debugging*), and note the TV's IP address.
2. Download `kinema-tv.apk` from the latest release, then run:

   ```sh
   adb connect <tv-ip>:5555
   adb install -r kinema-tv.apk
   ```

**Without a computer:** install the free *Downloader* app on the TV, allow
it to install unknown apps, and enter this address in it:
`github.com/PasinduYeshan/kinema-tv/releases/latest/download/kinema-tv.apk`

To update, install the newer APK over the old one. Your library and tokens
are kept.

## Getting started

1. Open **Settings → Debrid account**, choose Real-Debrid or AllDebrid, and
   add your API token:
   [real-debrid.com/apitoken](https://real-debrid.com/apitoken) or
   [alldebrid.com/apikeys](https://alldebrid.com/apikeys).
   Kinema checks the token and shows *Connected*.
2. Optional: in **Settings → Catalog**, switch to TMDB and add a TMDB API Read
   Access Token from
   [themoviedb.org/settings/api](https://www.themoviedb.org/settings/api).
3. Optional: in **Settings → Subtitles and audio**, choose your subtitle and
   audio languages. To search for subtitles online, add a free
   [OpenSubtitles](https://www.opensubtitles.com) API key (create one under
   *API consumers* in your OpenSubtitles profile), and sign in if you
   download more than a few files a day.
4. Pick a title, choose a source, and play.

Typing a long token with a remote is slow. Open **Settings → From your
phone** instead: it lists the keys Kinema uses and which are set. Scan the
QR code with your phone, paste your keys into the page it opens, and the TV
checks each one and shows the result on both screens. The page runs on the TV itself, only while that screen is
open, at an address that changes each time; use it on your home network.

## Remote control

| Where | Key | Does |
| --- | --- | --- |
| Anywhere in a tab | Back | Goes to the top bar |
| Top bar | Back | Asks before leaving Kinema |
| Player, playing | OK | Pauses and shows the controls |
| Player, playing | Left / Right | Seeks 10 seconds |
| Player, controls shown | Up or Back | Hides the controls |
| Player controls | Captions button | Subtitles and audio tracks, and online search |
| Player, playing | Back | Pauses and opens the title panel |
| Title panel | Back | Leaves the player (your place is saved) |

Media keys (play, pause, fast forward, rewind) work too.

## FAQ

**Do I need a debrid account?** Yes. Kinema plays only through Real-Debrid
or AllDebrid; it does not stream torrents on the TV.

**Is it on the Play Store?** No. Sideload the APK from Releases (see
[Install](#install)).

**A source says "try another stream".** Kinema never guesses which file in a
torrent to play. When it cannot tell, it stops instead of playing the wrong
episode. Pick another source.

**Some files play without sound.** The built-in player uses the TV's own
decoders. If your TV cannot decode DTS or TrueHD audio, choose another source
or turn on *External player* in Settings and use VLC or Kodi.

**How do I turn subtitles on or off?** They are on by default, in your
preferred languages (English unless you change it), when the video has them.
While playing, press OK, then choose the captions button to pick another track
or *Off*. Subtitles in the video are listed first; *Find more online* searches
OpenSubtitles for the episode or movie. To keep them off, choose *Off* under
Subtitles in Settings → Subtitles and audio.

**Is it the same as Stremio?** No. It uses some of the same public addons
(Cinemeta, Torrentio) but is a separate app with its own library and player.

**Does it work on a phone?** It is built for TV screens and the remote. It
may install on a phone, but it is not designed for touch.

## Build from source

Needs: JDK 17, the Android SDK (platform 36) and NDK, rustup with the Android
targets, and `cargo-ndk`.

```sh
rustup target add armv7-linux-androideabi aarch64-linux-android x86_64-linux-android
cargo install cargo-ndk
scripts/build-core.sh          # Rust core -> jniLibs + Kotlin bindings
cd android && ./gradlew :app:assembleRelease
```

Run `scripts/build-core.sh` again after changing `core/`. The generated
`jniLibs/` and `java/uniffi/` are not committed.

Install the release build when testing on a TV: a debug build of a Compose
app is several times slower there (250 ms per frame in debug against 8 to
20 ms in release on the same TV). Without a release key in the environment
the release build is signed with your local debug key.

```sh
scripts/tv-install.sh 192.168.1.20   # your TV's address; builds, installs, opens the app
```

It builds the core first if it's missing (`--core` rebuilds it), keeps the
app's data, and stops with a clear message if the TV has Kinema signed with a
different key rather than uninstalling it. `KINEMA_TV_ADDRESS` saves typing the
address each time.

Tests:

```sh
(cd core && cargo test)                          # Rust bridge
(cd android && ./gradlew :app:testDebugUnitTest)  # parsers, debrid flows (mock server), cache
```

Signed releases are built with `scripts/release.sh`, which reads the release
key from the `KINEMA_TV_KEYSTORE*` environment variables.

## How it works

The Kinema desktop UI (GPUI) has no Android backend, so this is a separate
client. It reuses Kinema's pure rules from `kinema-core` through a small Rust
bridge:

| Layer | Where | What |
| --- | --- | --- |
| UI | `android/app/.../ui` | Kotlin, Compose for TV: tabs, title page, sources, player, settings |
| Providers | `android/app/.../providers` | Kotlin ports of Kinema's adapters (see [docs/provider-protocols.md](docs/provider-protocols.md)) |
| Data | `android/app/.../data` | Catalog (primary + enrichment), playback resolver, library (JSON file), settings, Keystore-encrypted tokens |
| Rules | `core/` | Rust crate wrapping `kinema-core` (pinned commit) with UniFFI: file choice, release ranking, next and continue episode, watched threshold, track labels and carry-over, subtitle ranking and file hash |

Behaviour carried over from Kinema:

- **Never guess a file.** The file in a torrent is picked by `kinema-core`'s
  `select_file_with_hint`; anything other than a unique match is an error,
  never "the largest file".
- **The debrid link stays private.** It is held in memory only, passed to the
  in-app player, never logged, never in a navigation route or on disk. With
  *External player* on, the chosen app receives it (Settings says so).
- **Short-lived caches.** Prepared torrents (5 min) and links (4 min) are kept
  in memory only and cleared whenever a debrid token changes.
- **Your own tokens only.** Nothing is backed up or sent anywhere except the
  service it belongs to. Keys entered from a phone go straight to the TV over
  your home network and are stored the same way.

One deliberate difference: Kinema rejects a whole catalog page when one row is
invalid. Here a bad catalog row is skipped instead, so one odd title can't
blank Home. Indexer rows and debrid file data are still strict.

## Roadmap

- DTS and TrueHD audio in the built-in player.
- Subtitle timing settings.

Ideas and bug reports are welcome in
[Issues](https://github.com/PasinduYeshan/kinema-tv/issues).

## Contributing

Bug reports with the TV model and Android version help most. For code, open
an issue first for anything larger than a small fix, keep the change focused,
and run the tests above before sending a pull request. Rules that belong to
both apps (file choice, ranking, episode order) live in
[Kinema](https://github.com/ThilinaTLM/kinema)'s `kinema-core`; changes there
go upstream.

## Credits and licence

- [Kinema](https://github.com/ThilinaTLM/kinema) by ThilinaTLM: the design
  and the `kinema-core` rules this app is built on.
- [Lucide](https://lucide.dev) icons (ISC).
- [Media3](https://developer.android.com/media/media3) and
  [Compose for TV](https://developer.android.com/training/tv/playback/compose).
- Catalog data from Cinemeta and [TMDB](https://www.themoviedb.org). This
  product uses the TMDB API but is not endorsed or certified by TMDB.
- Subtitle search by [OpenSubtitles.com](https://www.opensubtitles.com),
  with your own API key.

Apache License 2.0, the same as Kinema. See [LICENSE](LICENSE) and
[NOTICE](NOTICE).

## Disclaimer

Kinema for Android TV does not host, store or distribute any media. It shows
public catalog data and plays links from services you connect with your own
accounts. You are responsible for what you watch and for following the laws
where you live and the terms of the services you use.
