# Rules ported from kinema-core

The rules this app shares with the Kinema desktop app come from
[`kinema-core`](https://github.com/ThilinaTLM/kinema/tree/main/crates/kinema-core),
ported to Kotlin in `android/app/src/main/java/com/yeshandev/kinematv/core/`.
The app used to call the Rust crate through a UniFFI bridge; the port
replaced it so the app is a plain Gradle build.

Ported commit: `120676497f344f53793897942c1da4b25d1d17d4` (1 December 2026)

## What comes from where

| Upstream file | Kotlin | Used for |
| --- | --- | --- |
| `crates/kinema-core/src/sources.rs` | `Sources.kt`, `ReleaseTags.kt` | File choice in a torrent, release tags |
| `crates/kinema-core/src/catalog.rs` | `Types.kt` | IMDb ID check |
| `crates/kinema-core/src/episode_continuity` | `ReleaseTraits.kt`, `ReleaseSimilarity.kt`, `Episodes.kt` | Release likeness for the next episode, neighbours, prefetch point |
| `crates/kinema-core/src/watch_progress.rs` | `Progress.kt`, `Episodes.kt` | Continue episode, default season, watched point |
| `crates/kinema-core/src/tracks.rs` | `Tracks.kt` | Track labels, language names |
| `crates/kinema-core/src/tracks` | `TracksCarry.kt` | Track carry-over between episodes |
| `crates/kinema-core/src/subtitle_languages.rs` | `SubtitleLanguages.kt` | The subtitle language list and its order |
| `crates/kinema-core/src/subtitle_search.rs` | `SubtitleSearch.kt` | Subtitle search target, ranking, movie hash |
| `crates/kinema-core/src/subtitles.rs` | `SubtitleSearch.kt` | Which subtitle files may be loaded |

`Sources.kt`, `Episodes.kt` and `Media.kt` hold the functions the app calls.
`ReleaseText.kt` and `MediaText.kt` copy Rust's string rules where Kotlin's
differ (Unicode whitespace, ASCII-only case changes, counting characters
rather than UTF-16 units), so use them when porting string code.

One known difference: whether a character is a letter or digit comes from the
platform's Unicode tables (Unicode 13 in JDK 17, older on Android 7 TVs), while
Rust uses newer ones. Only names containing letters added in Unicode 14 or
later can be read differently, such as a rare script letter next to a tag.

## Checking for upstream changes

```sh
scripts/upstream-check.sh          # commits to the files above since the ported commit
scripts/upstream-check.sh --diff   # with the diff
```

For each change that matters here, port the rule and upstream's new tests to
the matching `*RulesTest.kt`, then move the `Ported commit:` line above to the
commit you ported up to.

## The golden cases

`android/app/src/test/resources/core/*.json.gz` hold about 75,000 inputs and
the answers the Rust core gave for them at the ported commit: release names
from Torrentio for 18 titles, generated debrid file lists, season layouts,
tracks, subtitle results and language codes. `*FixtureTest.kt` checks that the
Kotlin port gives the same answer for every one. They record the rules as they
were at that commit, so when a ported upstream change alters an answer on
purpose, update the affected case and say why in the commit.
