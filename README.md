# Kinema for Android TV

[![Release](https://img.shields.io/github/v/release/PasinduYeshan/kinema-tv)](https://github.com/PasinduYeshan/kinema-tv/releases/latest)
[![Licence](https://img.shields.io/github/license/PasinduYeshan/kinema-tv)](LICENSE)
![Android TV 7.0+](https://img.shields.io/badge/Android%20TV-7.0%2B-3DDC84?logo=android&logoColor=white)
![Kotlin](https://img.shields.io/badge/Kotlin-Compose%20for%20TV-7F52FF?logo=kotlin&logoColor=white)
![Rust](https://img.shields.io/badge/Rust-kinema--core-000000?logo=rust)

**A free, open-source Android TV and Google TV app for movies and series that
plays through your own Real-Debrid or AllDebrid account.** It remembers the
version you picked, never plays a guessed file, and turns on subtitles in your
language. No account with us, no ads, no tracking.

**[Download the APK](https://github.com/PasinduYeshan/kinema-tv/releases/latest)**
· [Website](https://kinematv.yeshandev.com)
· [Features](https://kinematv.yeshandev.com/features/)
· [Guide](https://kinematv.yeshandev.com/guide/)
· [Roadmap](https://kinematv.yeshandev.com/roadmap/)

> Based on **[Kinema](https://github.com/ThilinaTLM/kinema)** by
> [ThilinaTLM](https://github.com/ThilinaTLM), a Rust desktop app for movies
> and series. This is an unofficial Android TV client that reuses Kinema's
> `kinema-core` rules. Please report issues with this app here, not upstream.

![Kinema on Android TV: a show's page with its backdrop, Continue S2 E7 with 47 min left, round buttons for Trailer, Watchlist, Cast, More like this and About that name themselves on focus, the seasons, and the episodes in a row that moves with the remote](docs/media/title-page.gif)

## Contents

- [What makes it different](#what-makes-it-different)
- [New in 1.2](#new-in-12)
- [New in 1.1](#new-in-11)
- [New in 1.0](#new-in-10)
- [Also in the app](#also-in-the-app)
- [What it doesn't do](#what-it-doesnt-do)
- [Install](#install)
- [Getting started](#getting-started)
- [FAQ](#faq)
- [Build from source](#build-from-source)
- [How it works](#how-it-works)
- [Contributing](#contributing)
- [Credits and licence](#credits-and-licence)
- [Disclaimer](#disclaimer)

## What makes it different

- **Remembers the version you picked.** Watched episode one in 4K? Episode
  two's sources open with the matching version from the same uploader at the
  top, marked *Like the last episode you played*, so the picture and sound
  stay the same all season.
- **Plays the episode you chose, or tells you why not.** A season pack holds
  many files. Kinema picks the one that matches your season and episode, and
  if it can't be sure it asks you to try another source. It never falls back
  to "the largest file".
- **Subtitles on, in your language.** Set your languages once. Subtitles in
  them come on by themselves, with readable names like *English · SDH*, and
  your choice carries over to the next episode. No subtitles in your
  language? Search OpenSubtitles from the player; Kinema sends the file's
  hash, so subtitles made for that exact file can be found.
- **Keys from your phone.** Scan a QR code on the TV, paste your keys on your
  phone, and the TV checks each one and ticks it off on both screens.
- **Smooth on the TV you already have.** 8 to 20 ms a frame in the release
  build, on a 32-bit TV too.

![Sources for an episode in columns for quality, release, size and seeders, with a Filter button. The first row is marked Like the last episode you played, two rows are labelled In your account, and others carry Dolby Vision, HDR10+, audio and codec labels](docs/screenshots/sources.jpg)

## New in 1.2

- **Search as you type.** Search has its own keyboard beside the results, so
  they change with every letter. Suggestions under it offer categories
  (*Crime shows*), people and titles; before you type, the categories to
  browse. The TV's own keyboard is one key away for other languages, and the
  microphone now listens inside Kinema: it pulses while it hears you and the
  words fill the box.

  ![Typing crime on Kinema's keyboard: with each letter the results beside it change, and the suggestions under the keys become Crime shows, Crime movies and matching titles](docs/media/search.gif)

- **A page for every category, and for people.** Every genre, plus Anime,
  Korean and Indian with TMDB, lists shows or movies and loads more as you go
  down, ordered by *Popular*, *Top rated* or *Newest*. Pick an actor in
  Search to see what they're best known for. Home gets a row of categories,
  titles like the last one you watched, and rows for the genres you watch
  most.

  ![Home's Browse by category row: Crime opens a page of crime shows; moving down loads more, and Top rated reorders them](docs/media/categories.gif)

- **Continue watching opens a Resume screen.** The episode you were on, how
  far in, and *Resume* focused, so OK again carries on. *Play from
  beginning*, *Episodes and more* and *Next episode* are under it. After you
  watch, Back takes you to the title's page.
- **A cleaner title page.** *Play* (or *Continue*, *Resume*) in gold, then
  round buttons that name themselves on focus: *Trailer*, which plays in the
  YouTube app, *Watchlist*, *Mark watched* for a film, and with TMDB *Cast*
  and *More like this*.

  ![FROM in Continue watching opens its Resume screen with Resume S2 E7 focused; Episodes and more opens the title page, where focus moves along the round buttons and each names itself](docs/media/resume.gif)

- **When you press Play.** Settings → Playback chooses *Show the list*,
  *Best 4K* or *Best 1080p* (the best source up to that quality, the release
  like the last one you played first), or *From your account* (only a source
  already in your debrid account). When Kinema picks, it passes over DTS and
  TrueHD audio unless External player is on. Back while it prepares shows the
  list.
- **Sources that are easier to pick from.** An *In your account* label on
  releases ready to stream, and *Filter*, a panel with quality and audio
  language side by side, each choice showing how many sources it leaves.

  ![The sources list for an episode. Filter opens a panel beside it; 4K and then English are picked, the counts change with each choice, and Back shows the list with 4K and English audio above it](docs/media/source-filters.gif)

- **Other sources from the player.** The Back panel has *Other sources*: the
  playing source is first, and the one you pick starts where you were. A
  source that won't play offers *Pick another source*.

  ![An episode playing. Back opens the title panel; Other sources opens the list, where the playing source is first, marked Playing now, OK carries on, under a line saying the source you pick starts where you were](docs/media/other-sources.gif)

- **Titles not out yet** stay off the rows. Search still finds them, with the
  release day on the poster, and their page says when they come out.
- More TVs that showed a green screen with sound now show the picture, and
  poster rows return to the poster you left.

## New in 1.1

- **A page for every title.** The backdrop, *Continue S2 E7* with how far you
  got, and the seasons with their episodes in a row: move along it to read
  each episode's story, and hold OK to mark one watched.
- **Skip intros, recaps and credits.** A small *Skip intro* or *Skip recap*
  button shows while one plays; OK skips it. Settings → Playback can skip them
  automatically instead, or turn this off. Times come from
  [IntroDB](https://introdb.app), a shared list kept by viewers: Kinema sends
  it the IMDb ID, season and episode you play, in the background, so playback
  never waits on it. An episode nobody has timed plays as before.
- **Trending and Top rated** rows on Home, Shows and Movies with a TMDB token.
- **Voice and recent searches.** Say a title; searches that led somewhere
  wait under the keyboard.
- **Continue watching you can tidy.** Hold OK on a poster in *Continue
  watching* to take it off the row; it keeps its place and comes back when
  you play it again.
- **Watch history.** *History* in the Watchlist tab lists each movie and
  episode you played, by day, with the time and where it stands. *Clear
  history* empties it. It stays on the TV.

## New in 1.0

- **The next episode, automatically.** When the credits start (or thirty
  seconds before the end, if their time isn't known), the next one shows with
  a 10-second countdown. Then the next episode
  starts in the same version you were watching, with no source list; if that
  version isn't there, the source list opens. The countdown waits while the
  video is paused, *Watch credits* keeps you on the credits, and
  Settings → Playback turns it off.
- **Up next and Finished screens.** Stay for the credits and an *Up next*
  screen shows the next episode's story. After a film or the last episode, a
  *Finished* screen marks it watched, with *Watch again*.
- **Where you are, on every poster.** A progress bar, the episode (S2 E4) and
  the time left (19 min left) on Home and in every row.
- **Watchlist.** A *Watchlist* button on every title, a Watchlist row on Home,
  and a Watchlist tab with All, Shows and Movies filters. Each show says
  *Next: S4 E6*, and one with an episode out in the last 14 days gets a
  *New episode* badge.

## Also in the app

- **Catalog from Cinemeta or TMDB**: popular and genre rows, seasons and
  episodes, and ratings. TMDB is optional and uses your own token; it adds
  people, cast, *More like this*, Trending and Top rated, and Anime, Korean
  and Indian.
- **Sources from Torrentio or Peerflix**, ranked by Kinema's rules, with
  Dolby Vision, HDR10+, audio, codec and language labels. Cinema recordings
  (CAM, telesync, screener) and repeats of the same release are hidden. The
  list opens on the best four of each quality, with the film's own audio
  language first, and *Show all* has the rest; size never hides a source.
- **A player for the remote** (Media3): OK pauses, Left and Right seek 10
  seconds, Back opens the title panel. Media keys work too. All the keys are
  in the [guide](https://kinematv.yeshandev.com/guide/#watching).
- **Subtitle style**: a soft shadow or a black box, in three sizes, lifted
  above the player controls.
- **External player**: hand a stream to VLC or Kodi for formats your TV can't
  play.
- **Your tokens stay on the TV**, encrypted with an Android Keystore key.

## What it doesn't do

- **No debrid account, no playback.** It does not stream torrents on the TV;
  every stream goes through Real-Debrid or AllDebrid.
- **No Play Store.** You sideload the APK (see [Install](#install)).
- **No sync.** Your library and tokens stay on one TV and are not backed up.
- **No touch UI.** It may install on a phone, but it is built for the remote.
- **No DTS or TrueHD in the built-in player** on TVs that can't decode them.
  Use an external player such as VLC or Kodi for those.

If something doesn't work on your TV,
[open an issue](https://github.com/PasinduYeshan/kinema-tv/issues) with its
model and Kinema's version from Settings → About.

## Install

Install the APK from
[GitHub Releases](https://github.com/PasinduYeshan/kinema-tv/releases/latest).
It runs on Android TV and Google TV 7.0 (API 24) or later, on ARM (32 and
64-bit) and x86_64.

**Without a computer:** install the free *Downloader* app on the TV, allow
it to install unknown apps, and enter this address in it:
`github.com/PasinduYeshan/kinema-tv/releases/latest/download/kinema-tv.apk`

**With a computer (adb):**

1. On the TV, turn on *Developer options* and *USB debugging* (or *Network
   debugging*), and note the TV's IP address.
2. Download `kinema-tv.apk` from the latest release, then run:

   ```sh
   adb connect <tv-ip>:5555
   adb install -r kinema-tv.apk
   ```

To update, install the newer APK over the old one. Your library and tokens
are kept.

## Getting started

1. Open **Settings → From your phone** and scan the QR code. On the page it
   opens, paste your Real-Debrid or AllDebrid token from
   [real-debrid.com/apitoken](https://real-debrid.com/apitoken) or
   [alldebrid.com/apikeys](https://alldebrid.com/apikeys). The TV checks it
   and shows *Connected*. The page runs on the TV itself, only while that
   screen is open, at an address that changes each time; use it on your home
   network. You can also type keys with the remote in **Settings → Debrid
   account**.
2. Optional: add a TMDB API Read Access Token from
   [themoviedb.org/settings/api](https://www.themoviedb.org/settings/api) and
   switch **Settings → Catalog** to TMDB.
3. Optional: in **Settings → Subtitles and audio**, choose your languages. To
   search for subtitles online, add a free
   [OpenSubtitles](https://www.opensubtitles.com) API key (under *API
   consumers* in your OpenSubtitles profile), and sign in if you download
   more than a few files a day.
4. Pick a title and press Play. Choose a source, or let Kinema choose:
   **Settings → Playback → When you press Play**.

Step-by-step guides, with pictures, are on the
[website](https://kinematv.yeshandev.com/guide/).

## FAQ

**A source says "try another stream".** Kinema couldn't tell which file in
that source is your episode, so it stopped instead of playing the wrong one.
Pick another source.

**How do I turn subtitles on or off?** They are on by default, in your
preferred languages (English unless you change it), when the video has them.
While playing, press OK, then choose the captions button to pick another track
or *Off*. To keep them off, choose *Off* under Subtitles in
Settings → Subtitles and audio.

**The source I picked isn't right.** Press Back while playing and choose
*Other sources*. The source you pick starts where you were.

**Is it the same as Stremio?** No. It uses some of the same public addons
(Cinemeta, Torrentio) but is a separate app with its own library and player.

More answers are on the [website](https://kinematv.yeshandev.com/#faq-title).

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

Conventions for the code, UI, privacy, GIFs and releases are in
[docs/development.md](docs/development.md).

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

What's planned next is on the
[roadmap](https://kinematv.yeshandev.com/roadmap/). Ideas and bug reports are
welcome in [Issues](https://github.com/PasinduYeshan/kinema-tv/issues).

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
