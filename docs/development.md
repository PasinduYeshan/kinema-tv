# Development notes

Short rules for working on this app, for people and coding agents. The
README's [Build from source](../README.md#build-from-source) has the setup;
[provider-protocols.md](provider-protocols.md) has what each service sends and
accepts.

## Where things are

| Path | What |
| --- | --- |
| `android/app/.../ui` | Compose for TV screens. `Theme.kt` holds `Palette` and `Spacing`. |
| `android/app/.../providers` | One class per service (Cinemeta, TMDB, Torrentio, debrid, IntroDB). |
| `android/app/.../data` | Catalog, playback resolver, library, settings, encrypted tokens, `Http`. |
| `android/app/.../model` | Plain rules in Kotlin, such as `SkipRule`. Unit tested. |
| `android/app/.../core` | Rules adapted from Kinema: file choice, ranking, episode order, track labels. No network. |
| `site/` | The website (GitHub Pages): home, features, guide, roadmap. |
| `scripts/` | `upstream-check.sh`, `tv-install.sh`, `release.sh`, `make-gif.swift`. |

`core/` started as a port of Kinema's rules and is changed here directly;
[upstream.md](upstream.md) shows how to pick up a later Kinema change worth
having. A rule that talks to a service goes in `data/`, other new plain rules in
`model/` or `core/`.

## Build, run, test

```sh
scripts/tv-install.sh <tv-ip>                     # release build, keeps the app's data
scripts/upstream-check.sh                         # Kinema changes to the adapted rules
(cd android && ./gradlew :app:testDebugUnitTest :app:lintDebug)
```

Judge speed on a TV with the release build only: a debug build is many times
slower. Check a screen's frame times with
`adb shell dumpsys gfxinfo com.yeshandev.kinematv`.

## UI conventions

- **Spacing.** Buttons, chips and tabs in a row are `Spacing.buttons` (16 dp)
  apart. Never a number of its own.
- **Buttons.** Use `Button` and `OutlinedButton` from `ui/Buttons.kt`, not
  the ones in `androidx.tv.material3`, and give every `FilterChip`
  `scale = chipScale()`. They grow by `FOCUS_GROWTH` (1.04) when focused; the
  library's own 1.1 makes a wide button touch its neighbour. Check a row with
  its widest item focused.
- **One label per button.** Progress, time left and counts go beside or above
  a button, never inside it.
- **Focus.** Every screen says where focus starts. Up and Down go to an
  obvious target, using `focusRequester` and key handling where Compose's own
  search would land somewhere surprising (a tab that selects on focus, say).
- **Netflix-like playback UI.** Small, quiet overlays in a corner; the video
  stays visible.
- **Cost.** A full-screen image under scrolling content is drawn to an
  offscreen layer (`CompositingStrategy.Offscreen`). Work that touches the
  network never waits on the player or blocks a frame.
- **Words.** Plain, short, and the same name for a thing everywhere (*Watch
  credits*, *Next episode*).

## Privacy

- The debrid stream link stays in memory: never logged, put in a route or
  written to disk.
- Tokens are encrypted with an Android Keystore key and sent only to their
  own service.
- A new service gets only what it needs (IntroDB: IMDb ID, season, episode),
  and Settings says what is sent and can turn it off.
- Continue watching is shared with a home screen on the same TV (Foyer)
  through `ContinueProvider`, read-only, and only to apps signed with
  Kinema's own key (a `signature` permission). It holds what the row shows
  and a `kinema://play/<id>?kind=…&s=…&e=…` link; `ResumeLink` parses that
  link and accepts nothing else.

## Pull requests and releases

- Features go through a pull request; the PR builder runs once the
  `trigger-pr-builder` label is on. Small fixes can go straight to `main`.
- Show UI changes with a short GIF, not a set of screenshots: record on the TV
  with `adb shell screenrecord --size 1280x720 /sdcard/k.mp4`, then
  `swift scripts/make-gif.swift k.mp4 docs/media/<name>.gif 720 8 <start> <end>`.
  Keep each under about 3 MB.
- `scripts/release.sh` builds the signed APK into `dist/`. Release notes list
  what changed for viewers and use the same GIFs.
- The site describes the app, not how it was tested: no device names or test
  notes.
