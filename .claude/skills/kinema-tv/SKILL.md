---
name: kinema-tv
description: Working on Kinema for Android TV (this repository) - a Kotlin, Compose for TV and Media3 app whose shared rules are a Kotlin port of kinema-core (docs/upstream.md). Use before changing its UI, providers, player, site or docs, adding a feature, recording GIFs, or cutting a release.
---

Read [docs/development.md](../../../docs/development.md) first. It is short and
holds the rules; this file only points at it.

- Layout, build, install on a TV, tests: *Where things are* and *Build, run,
  test*.
- UI rules (shared `Spacing`, one label per button, focus, cost): *UI
  conventions*. Check a UI change on a real TV with the release build before
  calling it done.
- What may be sent where: *Privacy*. A new service needs a Settings line that
  says what it gets.
- What a service accepts: [docs/provider-protocols.md](../../../docs/provider-protocols.md).
- PRs, GIFs and releases: *Pull requests and releases*.
- Settings as viewers see them: `site/guide/index.html`. Change it with the
  setting.
