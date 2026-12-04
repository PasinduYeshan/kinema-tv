---
name: readme
description: Use when changing kinema-tv's README.md, or after a change that a README claim depends on (SDK levels, ABIs, script flags, cache times, player keys, release assets, kinema-core revision). Lists where each fact lives and the README's house style. Load the general good-readme skill too, if it is installed, for the audit workflow.
---

# kinema-tv README

The README is for TV owners first (install, set up, use) and contributors
second (build, how it works). Keep that order.

## Where each claim is checked

Before editing, check every claim you touch against its source. After a code
change, grep the README for the old value.

| README claim | Source |
| --- | --- |
| Android TV 7.0 (API 24), platform 36 | `android/app/build.gradle.kts` (`minSdk`, `compileSdk`) |
| ARM 32 and 64-bit, x86_64 | `abiFilters` in `android/app/build.gradle.kts`, targets in `scripts/build-core.sh` |
| Version in "Early release" line | `versionName` in `android/app/build.gradle.kts` |
| `kinema-tv.apk` download name | `gh release view --json assets` (asset list of the latest release) |
| `tv-install.sh` flags, `KINEMA_TV_ADDRESS` | header comment of `scripts/tv-install.sh` |
| `KINEMA_TV_KEYSTORE*` variables | header comment of `scripts/release.sh` |
| Seek 10 seconds | `SEEK_STEP_MS` in `android/app/.../ui/PlayerScreen.kt` |
| Prepared torrents 5 min, links 4 min | `put(...)` calls in `android/app/.../providers/Debrid.kt` |
| Row and search caches | `ROW_TTL_MS`, `SEARCH_TTL_MS` in `android/app/.../data/Catalog.kt` |
| `select_file_with_hint`, pinned commit | `core/src/lib.rs`, `kinema-core` rev in `core/Cargo.toml` |
| Test commands | run them: `(cd core && cargo test)`, `(cd android && ./gradlew :app:testDebugUnitTest)` |
| Screenshots | files in `docs/screenshots/`; retake one when its screen changes |

If a source does not settle a claim, say so to the user rather than guessing.

## House style

- Plain words and short sentences. No em dashes.
- British spelling where the README already uses it: licence, behaviour.
- Sentence-case headings. Keep the Contents list in step with the headings.
- Every screenshot has alt text that says what is on screen.
- Keep the credit to upstream Kinema near the top, and the Credits and
  Disclaimer sections at the end.
- Say what the app does not do in "What it doesn't do"; do not repeat it in
  the FAQ.
- Feature wording on `site/index.html` mirrors the README. When a feature
  changes, tell the user the site may need the same change.

## Before finishing

- Preview the rendered README (tables, `<details>`, anchors in Contents).
- Changes go on a branch and a pull request; `main` is protected.
