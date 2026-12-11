# Kinema on Samsung TVs (Tizen): design notes

Draft for [issue #63](https://github.com/PasinduYeshan/kinema-tv/issues/63).
The TV app is called **Foyer**; its name, Tizen IDs and icon all come from
`tizen/app/brand/` (see its README). It is not the Android TV home screen of the
same name.
Researched 2026-12-10. Items marked **Test on a TV** are not confirmed and must
be checked on a real set before the work that depends on them.

## Shape

A separate web app in `tizen/` (TypeScript, packaged as a `.wgt`). Android is
unchanged.

| Layer | Android | Tizen |
| --- | --- | --- |
| UI | Compose for TV | TypeScript, DOM, remote-key focus handling |
| Player | Media3 / ExoPlayer | Samsung AVPlay (`webapis.avplay`) |
| Providers, data | Kotlin | TypeScript ports of the same providers |
| Rules | Kotlin port of `kinema-core` ([upstream.md](upstream.md)) | TypeScript port of the same `kinema-core` functions |
| Tokens | Android Keystore | `tizen.keymanager` (save, read back, remove confirmed on the TV) |

## Problems and how each is handled

### 1. Rules in TypeScript

The app uses 13 `kinema-core` functions, which Android has as a Kotlin port
(file choice, release tags, ranking, next/continue episode, watched threshold,
track labels and carry-over, subtitle ranking, movie hash). Their modules hold about 3,000 lines of logic
plus about 3,000 lines of tests.

- Port the functions to TypeScript, from the same commit as the Kotlin port
  (`1206764`, in [upstream.md](upstream.md)), and record that commit in the port
  (`tizen/app/src/rules/PIN.ts`).
- Port the Rust tests as TypeScript tests, so the Tizen rules are held to the
  same cases. When the ported commit moves, diff `kinema-core` and update both ports.
- Apache-2.0: add a `NOTICE` line for the TypeScript port.

### 2. Playback (AVPlay)

| Topic | Finding | Handling |
| --- | --- | --- |
| MKV/MP4 over HTTPS | Supported containers every year; HEVC Main10 4K from 2018 | Play debrid links with AVPlay |
| Seeking | One report: 2019 (Tizen 5.0) AVPlay refuses seeks in MKV HEVC + E-AC3 | Works on our Tizen 9.0 TV (MKV HEVC, AC3); E-AC3 not tried |
| Dolby Vision | No Samsung TV supports it | Profile 5 (no HDR10 base) likely shows wrong colours: rank it last and label it on Tizen. Profiles 7/8 likely play as HDR10: **test on a TV** |
| HDR10 / HDR10+ | Supported on UHD sets; check with `webapis.avinfo.isHdrTvSupport()` | Use the check, not the model year |
| Audio | AAC, AC3, E-AC3 yes. DTS no (2018–2025); DTS-HD and TrueHD not listed | Rank releases whose name says DTS/TrueHD-only below others and label them. Unsupported tracks are left out of the track list; a file with only DTS audio: **test on a TV** |
| Atmos | Not documented | Expect the DD+ 5.1 core |
| Embedded subtitles | SRT works; PGS, VobSub, ASS/SSA reported to fail. `track_lang` often empty; tracks can be missing from the list | Show unsupported formats as unavailable; match tracks by `track_num`; fall back to track title when the language is empty |
| External subtitles | `setExternalSubtitlePath` needs a local file path | Parse the `.srt` in TypeScript and draw it against `getCurrentTime()`, with the same renderer as embedded text subtitles |
| Web engine | 2018 M56, 2019 M63, 2020 M69, 2021 M76, 2022 M85, 2023 M94, 2024 M108, 2025 M120 | Compile to ES2017 |

**Checked on the TV (2026-12-10, Samsung CU8000 on Tizen 9.0, AVPlay 7.0)** with
a throwaway check app (since removed) and three AllDebrid files (1080p H.264 MP4; 57.7 GB 4K HEVC HDR
remux with DTS-HD MA and AC3 tracks; 4K HEVC DV + HDR10+ MKV with two AC3 tracks
and three subtitle tracks):

- All three played, and `seekTo` to the middle worked, MKV HEVC included.
  Prepare took 3 to 9 s; the remux was still at 0:00 after 8 s of play.
- Dolby Vision + HDR10+ file: picture looked right (HDR10 base layer).
- **DTS-HD MA is left out of the track list**, so playback starts on the first
  listed track: the remux played in Spanish AC3. The app must choose the
  audio track itself.
- Audio switching (`setSelectTrack('AUDIO', i)`) works; audio languages come
  as ISO 639-2 (`spa`, `eng`), `und` when the file has none.
- Embedded text subtitles work: after `setSelectTrack('TEXT', i)` the app gets
  each line through `onsubtitlechange(duration, text, type, attributes)` and
  draws it itself (Italian track: 17 lines in 30 s; English: 6; a third track,
  likely forced, sent none). Clean the text: line breaks come as `\r<br>` and
  each line ends with `\r` and a NUL. `attributes` positions are junk.
  `setSilentSubtitle(true)` stops the events too, so leave it off. Tracks have
  **empty `track_lang`**; read language, name and the forced flag from the
  MKV's own track header with a ranged fetch. The PGS tracks of the remux were
  not listed at all. Whether the TV also draws its own copy is not yet known.
- Ranged fetch: 206 with a readable `Content-Range` total, over 4 GB too, so
  the OpenSubtitles hash can be computed on the TV.

### 3. Network

Live checks on 2026-12-10:

| Host | CORS |
| --- | --- |
| api.themoviedb.org, v3-cinemeta.strem.io, torrentio.strem.fun, api.opensubtitles.com | `Access-Control-Allow-Origin: *` |
| api.alldebrid.com | Echoes the origin, `null` included; allows `Authorization` |
| api.real-debrid.com | `*` for a normal web origin, preflight included; **none** when the origin is `null` or `file://` |

**Confirmed on a TV (2026-12-10, Tizen 9.0):** a packaged `.wgt` is not held
to CORS. Its origin is `file://`, and every call above went through, including
example.com, which sends no CORS headers, and Real-Debrid with an
`Authorization` header (fetch and XHR). The app can call every service directly.

- OpenSubtitles: browsers can't set `User-Agent`; send `X-User-Agent`
  (documented by OpenSubtitles) with `Api-Key`.
- Movie hash: a ranged fetch of the debrid file needs CORS on the debrid CDN
  (not checked). If it fails, search subtitles by IMDb ID, season and episode
  without the hash.

### 4. Keys from the phone

A TV web app can't listen on a port, and a background service app needs
Samsung partner certification. The QR phone page can't be ported.

- Real-Debrid: OAuth device code with the open-source client ID
  (`X245A4XAIBGVM`). The TV shows a short code and a QR code of
  `direct_verification_url`; the refresh token lasts until the user revokes it.
- AllDebrid: PIN flow (`/v4.1/pin/get`, poll `/v4/pin/check`). The TV shows
  the PIN and a QR code of `user_url`.
- TMDB and OpenSubtitles keys (optional): typed on the TV.

### 5. Token storage

`tizen.keymanager` (`saveData` / `getData` / `removeData`) is mandatory on TVs
and needs no privilege in `config.xml`. Settings and library go in
`localStorage` / IndexedDB.

### 6. Tooling

- Tizen Studio or the Tizen CLI from the VS Code "Tizen TV" extension. No native
  Apple Silicon build; it runs under Rosetta.
- The TV emulator needs Intel virtualization, so it doesn't run on M-series Macs.
  Develop against a real TV in Developer Mode (`sdb connect`, `tizen install`).
- Signing needs a Samsung author certificate plus a distributor certificate
  listing each TV's DUID. Back up `author.p12`: updates must use the same one.

### 7. Distribution

- The Samsung store is unlikely to accept an app built on torrent indexers, and
  a Public Seller can launch only in the US. Plan for sideloading.
- A signed `.wgt` installs only on TVs in its distributor certificate, so a
  prebuilt release can't be installed as is. Viewers would use one of:
  - **TizenBrew**: install the launcher once, then add Foyer as a module (an
    npm package). No per-app signing.
  - **Apps2Samsung**: a desktop tool that creates the viewer's own
    certificate and installs a `.wgt` from a GitHub release.

### Not carried over

Voice search, the Continue Watching share with the Foyer home screen (Android only), and the
external player option.

## Scope and open decisions

For now the app only has to run on one TV of our own, sideloaded through
Developer Mode with our own Samsung certificate. Store and viewer distribution
(section 7) is out of scope.

- Real-Debrid and CORS: settled, the TV doesn't enforce CORS for the app.
- Oldest supported TV year: the TV we test on.

## First step: a check on a real TV

A throwaway app that answers the **Test on a TV** items before the port:

1. Fetch `api.real-debrid.com/rest/1.0/time` and the device-code endpoint (CORS).
2. Play a debrid MKV (HEVC, E-AC3) with AVPlay: seek, list tracks, switch audio
   and subtitles; then a Dolby Vision profile 5 and 8 file, and one with DTS only.
3. Ranged fetch of the first and last 64 KB of a debrid link (CORS on the CDN).
4. `tizen.keymanager` save and read back.
