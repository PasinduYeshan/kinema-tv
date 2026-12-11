# Kinema for Tizen: build plan

A first step towards [issue #63](https://github.com/PasinduYeshan/kinema-tv/issues/63):
Kinema running on one Samsung TV of our own (55" CU8000, Tizen 9.0, Chromium 120),
installed in Developer Mode with Apps2Samsung. The issue stays open after this
plan; other Tizen versions and store release are later work. What ties the build to
this TV is listed under [One-TV assumptions](#one-tv-assumptions). Platform facts
and test results are in [docs/tizen.md](../docs/tizen.md).

`android/` and `core/` are not changed.

## Sources of truth

- **Behaviour:** the Android app at commit `a78074c`. Each step names the Kotlin
  file it ports (paths under `android/app/src/main/java/com/yeshandev/kinematv/`)
  and the Android tests ported with it. Where Tizen differs on purpose, the step
  says "Tizen only" and why.
- **Rules:** kinema-core from `ThilinaTLM/kinema` at
  `120676497f344f53793897942c1da4b25d1d17d4` (the commit the Kotlin port records in
  `docs/upstream.md`), files under `crates/kinema-core/src/`. The TypeScript API
  followed the UniFFI bridge Android had then (`core/src/lib.rs`, `core/src/media.rs`,
  since removed); upstream tests of internal functions
  are ported as tests of the public function that uses them.

The rules are ported to TypeScript rather than compiled to WebAssembly: the Tizen
app then builds with Node alone, with no Rust toolchain or WASM glue, and the
Rust core stays Android's.

## Stack

| Part | Choice |
| --- | --- |
| Language | TypeScript, compiled to ES2020 (Chromium 120) |
| UI | React 18 |
| Remote focus | `@noriginmedia/norigin-spatial-navigation`, plus explicit targets where Android sets them |
| Build | Vite, which writes `config.xml` from `config.template.xml` and `brand/app.json`; `scripts/wgt.sh` zips `dist/app` (moved from `tizen/check/build.sh`) |
| Tests | Vitest |
| Player | Samsung AVPlay (`webapis.avplay`) |
| Install | Apps2Samsung CLI (`~/Tools/apps2samsung/apps2samsung-cli`), which signs with our Samsung certificate on install |

No other runtime libraries.

## Layout

```
tizen/app/
  brand/              app.json (name Foyer, package FoyerTV001, app FoyerTV001.Foyer), icon.svg, identity.ts
  config.template.xml filled from brand/app.json at build time
  index.html
  package.json, vite.config.ts, tsconfig.json
  scripts/wgt.sh, scripts/tv.sh, scripts/icon.sh
  src/
    platform/         wrappers for avplay, keymanager, tvinputdevice, application; fakes for the browser
    rules/            kinema-core port; PIN.ts holds the commit
    model/            Models, Release, SourceRules (later Skip)
    providers/        Cinemeta, Indexers, AllDebrid (later Tmdb, RealDebrid, IntroDb, OpenSubtitles)
    data/             http, BoundedCache, Library, WatchState, Settings, Secrets, Catalog, Playback
    player/           AVPlay control, tracks, MKV header reader, subtitle renderer (later SRT parser)
    ui/               screens and components
    main.tsx
  test/               mirrors src/
```

`.gitignore` gains `node_modules/`.

## Platform rules

- **`config.xml`** declares `internet`, `tv.inputdevice` (media keys) and, in
  Phase 2, `application.launch` (trailers in the YouTube app), plus
  `<access origin="*" subdomains="true"/>` and `hwkey-event` on.
- **`index.html`** holds `<object type="application/avplayer">` and
  `<script src="$WEBAPIS/webapis/webapis.js">` as a classic script, which Vite
  leaves as written (in the browser it just fails to load).
- **Browser preview** (`npm run dev`) swaps `src/platform/` for fakes so screens
  can be laid out on the Mac. It shows no player behaviour; the player is only
  checked on the TV.
- **HTTP** (`data/http.ts`, port of `data/Http.kt`): a 20 s limit per call with
  `AbortController` (`fetch` has no separate connect timeout), a 4 MB body cap,
  and `redirect: 'error'` for every client that sends a key. Cinemeta follows
  redirects and refuses a final URL outside its two HTTPS hosts, as `Http.catalog`.
  Errors map to the `ProviderException` messages. The TV sends its own
  `User-Agent`; OpenSubtitles gets `X-User-Agent`.
- **Secrets** (the debrid key, later TMDB and OpenSubtitles) live in
  `tizen.keymanager`, under the names in `data/SecretStore.kt`. Settings and
  recent searches are JSON in `localStorage`, read with per-field defaults as
  `Settings.kt`. The library is one JSON value; if it can't be read it is copied
  to `library.unreadable` and the app starts empty, as `Library.kt:103-106`.
- **Debrid links** stay in memory: never logged, stored, or put in a URL or route
  (`docs/development.md`, Privacy).
- **Remote keys:** OK, arrows and Back come without registering. Media keys
  (Play, Pause, PlayPause, FastForward, Rewind) are registered with
  `tizen.tvinputdevice.registerKey`. A hold is OK held 600 ms; key repeats while
  held are ignored, and the next hold needs a fresh press (as `eaaec53`).

## Phase 1: watch a film or an episode end to end

Done when, on the TV: sign in to AllDebrid with a PIN, browse Home, open a show,
pick an episode, see sources, play, switch audio and subtitles, leave, and come
back through Continue watching to the same place.

1. **Project setup.** Vite, React, TypeScript, Vitest, `config.xml`,
   `src/platform/`, `scripts/wgt.sh`. `npm run tv` (`scripts/tv.sh`, modelled on
   `scripts/tv-install.sh`) checks the TV is reachable, builds, and runs
   `apps2samsung-cli install dist/Foyer.wgt --tv <ip> --launch`, which updates in
   place. First check on the TV: install twice and confirm a keymanager value and
   a `localStorage` value survive the second install.
2. **Rules** (`src/rules/`): `chooseFile`, `releaseInfo`, `rankLike`,
   `continueEpisode`, `defaultSeason`, `qualifiesWatched`, `languageName`,
   `commonLanguages`, `trackLabels`, `carryTracks`, each with its upstream tests.
   `PIN.ts` holds the kinema-core commit, and a test fails if it differs from the
   `rev` in `core/Cargo.toml`. Also `languages.ts` (Tizen only): ISO 639-2 (B and
   T forms) to 639-1 for the languages `commonLanguages` lists; `und` and unknown
   codes map to nothing.
3. **Models** (`src/model/`): `Models` (with `episodeAfter`), `Release`,
   `SourceRules`, with `ReleaseTest`, `SourceRulesTest`, `EpisodeAfterTest`.
4. **Providers:** `Cinemeta`, `Indexers` (Torrentio, Peerflix) and `AllDebrid`
   from `providers/` per `docs/provider-protocols.md`, with the matching
   `ProvidersTest` cases against a fake `fetch`.
   **AllDebrid sign-in by PIN** (Tizen only; Android pastes the key from a phone):
   - `GET https://api.alldebrid.com/v4.1/pin/get` (no key) returns `pin`, `check`,
     `expires_in` (600 s), `user_url`, `base_url`.
   - Settings shows the PIN and `base_url`, then polls
     `POST https://api.alldebrid.com/v4/pin/check` with form fields `pin` and
     `check` every 5 s. `activated: true` comes with `apikey`, which is saved as
     the `all_debrid` secret and checked with `v4/user`, as the `AccountCard`.
   - `PIN_EXPIRED`, `PIN_INVALID` or `expires_in` reaching 0 shows "The code
     expired" with Get a new code. Leaving the screen stops polling.
   - Tests: PIN shown, activation saves the key, expiry, error, cancel.
   - The two endpoints are added to `docs/provider-protocols.md` §6.
5. **Data:** `http`, `BoundedCache`, `Library`, `WatchState`, `Settings`,
   `Secrets`, `Catalog` (Cinemeta only), `Playback` (sources; the "liked" release,
   meaning the last release played, ranked first by `rankLike`; resolve through
   the memory-only `DebridCache`), with `WatchStateTest`, `MergeDetailTest`,
   `BoundedCacheTest`.
6. **Screens** (`ui/`, focus rules from `docs/development.md` and each Android screen):
   - Top bar with Home and Settings only; the other tabs and Search arrive with
     their screens in Phase 2 (`Root.kt`).
   - Home: Continue watching (OK opens Resume, hold OK asks to remove), Watchlist,
     Popular shows, Popular movies (`HomeScreens.kt`).
   - Detail: Play/Continue, Watchlist, seasons, episodes, hold OK to toggle
     watched (`DetailScreen.kt`).
   - Resume (`ResumeScreen.kt`).
   - Sources: list, labels, liked release first, auto-pick per Play mode, all as
     `SourcesScreen.kt`, with Android's `builtInAudio` rule unchanged (DTS and
     TrueHD sources are passed over by auto-pick and fallbacks).
   - Settings: AllDebrid sign-in, indexer (Torrentio or Peerflix), Play mode,
     audio language, subtitle languages, subtitles on, style and size
     (`SettingsScreen.kt`).
7. **Player** (`player/`, `ui/Player`), as `PlayerScreen.kt` unless marked:
   - AVPlay set-up: `open`, `setDisplayRect(0, 0, 1920, 1080)`,
     `setStreamingProperty('SET_MODE_4K', 'TRUE')` when the release is 2160p,
     `prepareAsync`, `play`. On `visibilitychange` to hidden: save the position
     and `suspend()`; on return, `restore()`.
   - Controls: play/pause, ±10 s, seek bar, ends-at clock, hidden after 5 s;
     keys and the Back state machine as `PlayerScreen.kt:782-860`.
   - Resume from the saved position, save every 10 s and on exit, mark watched
     with `qualifiesWatched`; buffering indicator; error messages; fall back to
     the next source when playback fails before the first frame.
   - **Tracks** (`player/tracks.ts`, Tizen only): builds the bridge's `Track` from
     AVPlay's `getTotalTrackInfo` plus the MKV header. AVPlay codec names
     (`audio/x-ac3`, `text/plain`, …) map to the names `trackLabels` expects
     (`ac3`, `subrip`, …). Audio language comes from AVPlay through `languages.ts`.
   - **MKV header** (`player/mkv.ts`, Tizen only): a ranged fetch of the first
     1 MB; reads `TrackNumber`, `TrackType`, `CodecID`, `Language`,
     `LanguageBCP47`, `Name`, `FlagForced`, `FlagDefault`. AVPlay's text tracks
     are matched by track number; a track AVPlay omits is left out, and one with
     no match (or any MP4, or a failed fetch) is "Subtitle n" with no language.
     Tested with fixture headers.
   - **Audio at start** (Tizen only, because AVPlay drops tracks it can't play and
     starts on its first listed one, so the file's default can be lost): the
     track carried from the last episode (`carryTracks`), else the audio language
     setting, else the title's `ownLanguage` (`Models.kt:148`), else AVPlay's
     first track.
   - **Subtitles at start** as `PlayerScreen.kt:272-277`: forced tracks always
     show; with subtitles on, the first track in the subtitle languages; with
     subtitles off, none. MP4 has no languages, so only a carried track turns
     subtitles on.
   - **Subtitle renderer** (Tizen only): draws `onsubtitlechange` text with the
     style and size settings, after cleaning (`\r<br>` to line breaks, trailing
     `\r` and NUL removed).
   - Track panel: audio, subtitles, Off; carry-over between episodes.
8. **On the TV, then tidy up.** Run the Phase 1 done-when, and check scrolling on
   Home by eye. Then answer the open questions from the check app:
   - Does the TV also draw embedded subtitles itself?
   - Does a DTS-only file play, silently or not at all?
   - Does E-AC3 play?
   Write the answers into `docs/tizen.md`, update it to match this plan (Apps2Samsung
   instead of Tizen Studio, ES2020, the function count), and remove its references to
   `tizen/check/`. `tizen/check/` was deleted on 2026-12-10 before the three
   questions above were answered; answer them with the app's own player.

## Phase 2: the rest of the TV app

Each item ports the named Android code and tests.

- Shows and Movies tabs, category pages, Watchlist tab with History, Search with
  Kinema's keyboard, suggestions and recent searches (`HomeScreens.kt`,
  `Categories.kt`, `SearchScreen.kt`, `Suggest.kt`, `RecentSearches.kt`; their tests).
- Next episode, up-next countdown, Finished screen (`PlayerScreen.kt`).
- Skip intro, recap and credits (`Skip.kt`, `IntroDb.kt`; `SkipRuleTest`, `IntroDbTest`).
- Entering long keys on the TV (TMDB, OpenSubtitles): decided at the start of
  Phase 2.
- TMDB (`Tmdb.kt`; `TmdbBrowseTest`, `TmdbDetailTest`): its Home rows, cast, more
  like this, About, and Taste rows (`Taste.kt`; `TasteTest`); trailers through the
  YouTube app with `tizen.application.launchAppControl`.
- Real-Debrid sign-in by device code (Tizen only), and the debrid choice in
  Settings. Specified before it is built: endpoints, the stored client id,
  client secret, access and refresh tokens and expiry, refresh before treating a
  401 as a rejected key, and its tests.
- OpenSubtitles search and download (`OpenSubtitles.kt`; `OpenSubtitlesTest`),
  drawn by the same renderer from a parsed `.srt`; rules `subtitleTarget`,
  `rankSubtitles`, `subtitleRejection`, `movieHash`, `movieHashChunk`. The hash is
  a `bigint` sent as 16 hex digits; `player/` does the ranged reads, `rules/` the hash.

## Not ported

- Phone key setup (a web app can't serve a page; PIN sign-in replaces it).
- The Foyer home-screen launcher's Continue watching feed (`ContinueProvider.kt`,
  `ContinueShare.kt`) and its `kinema://` links.
- Voice search, external player.
- Removal of old Trakt data on start (`KinemaApp.kt`).

## Testing and CI

- `npm test`, `npm run typecheck` and `npm run build` pass before each install.
- Each Tizen-only part has its own tests, named in its step.
- **CI:** a new workflow `.github/workflows/tizen.yml` runs `npm ci`, test,
  typecheck and build in `tizen/app` on pull requests that touch `tizen/**` or
  `core/Cargo.toml` (so a kinema-core pin move fails the `PIN.ts` test there), with
  the same `trigger-pr-builder` label gate and `main` push as `pr-builder.yml`.
  `pr-builder.yml` adds `tizen/**` to `paths-ignore`, so Tizen-only changes don't
  run the Android build.

## NOTICE

`NOTICE` gains a section for the Tizen app: its rules are a TypeScript port of
kinema-core and its providers are ports of the Kotlin adapters (both Apache-2.0),
and it bundles React (MIT) and norigin-spatial-navigation (MIT).

## One-TV assumptions

- ES2020 (Chromium 120); older TVs need a lower target.
- AVPlay 7.0 behaviour seen in the checks: hidden DTS tracks, subtitle events,
  empty text-track languages.
- 1920×1080 layout.

## Risks

- **Two copies of the rules and of the app.** A kinema-core pin move fails the
  `PIN.ts` test in that PR until the port is updated. An Android behaviour change to a
  ported Kotlin file names its Tizen counterpart in the PR, or says it's
  Android-only.
- **Poster row speed on the TV.** Start with plain rows; if Home stutters, move
  rows with `transform` and lazy-load images.
