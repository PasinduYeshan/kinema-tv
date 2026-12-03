# Kinema for Android TV

> Based on **[Kinema](https://github.com/ThilinaTLM/kinema)** by
> [ThilinaTLM](https://github.com/ThilinaTLM), a Rust desktop app for movies
> and series. This is an unofficial Android TV client that reuses Kinema's
> `kinema-core` rules. Please report issues with this app here, not upstream.

An Android TV client for movies and series. It browses
a catalog (Cinemeta, TMDB), finds sources (Torrentio, Peerflix), resolves them
through your own debrid account (Real-Debrid, AllDebrid) and plays them in the
built-in Media3 player. A local library keeps saved titles, watched state and
resume points.

The desktop UI (GPUI) has no Android backend, so this is a separate client. It
reuses Kinema's pure rules from `kinema-core` through a small Rust bridge:

| Layer | Where | What |
| --- | --- | --- |
| UI | `android/app/.../ui` | Kotlin, Compose for TV: search icon, then Home, Shows, Movies, My library and Settings tabs; Detail, Sources, Player; exit confirmation |
| Providers | `android/app/.../providers` | Kotlin ports of Kinema's adapters (see `docs/provider-protocols.md`) |
| Data | `android/app/.../data` | Catalog (primary + enrichment), playback resolver, library (JSON file), settings, Keystore-encrypted tokens |
| Rules | `core/` | Rust crate wrapping `kinema-core` (pinned commit) with UniFFI: file choice, release ranking, next/continue episode, watched threshold |

## Behaviour carried over from Kinema

- **Never guess a file.** The file in a torrent is picked by `kinema-core`'s
  `select_file_with_hint`; anything other than a unique match is an error
  ("try another stream"), never "the largest file".
- **The debrid link stays private.** It is held in memory only, passed to the
  in-app player, never logged, never in a navigation route or on disk.
  With *External player* on, the chosen app receives it (the Settings text says so).
- **Memory-only validity cache** for prepared torrents (5 min) and links
  (4 min), cleared whenever a debrid token is saved, removed or rejected.
- **No redirects with tokens:** provider calls never follow redirects; Cinemeta
  may redirect only to its own HTTPS hosts.
- **Your own tokens only.** TMDB, Real-Debrid and AllDebrid tokens are entered
  in Settings and encrypted with an Android Keystore key. Nothing is backed up.
- Next episode: kinema-core's neighbour order, and a release like the last one
  played is listed first when it is a strong match (same group and resolution).

One deliberate difference: Kinema rejects a whole catalog page when one row is
invalid. Here a bad catalog row is skipped instead, so one odd title can't
blank Home. Indexer rows and debrid file data are still strict.

## Build

Needs: JDK 17, the Android SDK (platform 36) and NDK, rustup with the Android
targets, and `cargo-ndk`.

```sh
rustup target add armv7-linux-androideabi aarch64-linux-android x86_64-linux-android
cargo install cargo-ndk
scripts/build-core.sh          # Rust core -> jniLibs + Kotlin bindings
cd android && ./gradlew :app:assembleDebug
```

Run `scripts/build-core.sh` again after changing `core/`. The generated
`jniLibs/` and `java/uniffi/` are not committed.

Tests:

```sh
(cd core && cargo test)                         # Rust bridge
(cd android && ./gradlew :app:testDebugUnitTest) # parsers, debrid flows (mock server), cache
```

## Install on a TV

Install the release build: a debug build of a Compose app is several times
slower on a TV (on a TCL Google TV, switching tabs took 250 ms per frame in
debug and 8 to 20 ms in release). Without a release key in the environment, the
release build is signed with your local debug key, so it can replace a debug
install and keep its data.

```sh
(cd android && ./gradlew :app:assembleRelease)
adb connect <tv-ip>:5555
adb install -r android/app/build/outputs/apk/release/app-release.apk
adb shell cmd package compile -m speed -f com.yeshandev.kinematv
```

Then add your debrid token in Settings (and optionally a TMDB API Read Access
Token).

## Status

Verified on an Android 14 emulator with a 1080p TV profile: catalog, search,
series detail with seasons, Settings, the token check against Real-Debrid
(rejected-token path), and the Sources list from Torrentio.

Also runs on a TCL Google TV (32-bit ARM): browse, search and series detail.

Not yet verified: playback with a real debrid account, AllDebrid against the
live service, and TMDB with a real token.

## Licence

Apache License 2.0, the same as Kinema. See [LICENSE](LICENSE) and
[NOTICE](NOTICE), which carries Kinema's notice and the Lucide icon licence.

TMDB: this product uses the TMDB API but is not endorsed or certified by TMDB.
