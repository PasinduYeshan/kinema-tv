// Port of android/.../model/SourceRules.kt: which sources the Sources screen lists
// first. Plain rules, no network.

/** How many sources of each quality the short list shows. */
export const PER_QUALITY = 4
/** Fewer seeders than this and a source waits under Show all. */
export const MIN_SEEDERS = 2
/** How many other sources are tried, one after another, when a source won't start. */
export const FALLBACK_TRIES = 2

const CINEMA =
  /(?<![\p{L}\p{N}])(cam|camrip|hdcam|hqcam|ts|hdts|tsrip|telesync|tc|hdtc|telecine|scr|screener|dvdscr|bdscr)(?![\p{L}\p{N}])/iu

/** True for a copy recorded in a cinema; [text] is the indexer's quality line and the release name. */
export const isCinemaCopy = (text: string): boolean => CINEMA.test(text)

/** The same release under several hashes: name ignoring case and punctuation, size to the nearest 100 MB. */
export function releaseKey(name: string, size: number | null | undefined): string {
  const first = (name.split('\n')[0] ?? '').toLowerCase().replace(/[^\p{L}\p{Nd}]/gu, '')
  return `${first}|${size != null ? Math.floor((size + 50_000_000) / 100_000_000) : ''}`
}

/**
 * 0 when the release has the film's [original] audio, 1 when it has the viewer's
 * [mine], else 2. A release that names no language is taken as English.
 */
export function audioGroup(languages: string[], original: string | null | undefined, mine: string | null | undefined): number {
  const has = audioLanguages(languages)
  if (original != null && has.has(original.toUpperCase())) return 0
  if (mine != null && has.has(mine.toUpperCase())) return 1
  return 2
}

const RESOLUTION_RANK: Record<string, number> = { '2160p': 4, '1080p': 3, '720p': 2, '480p': 1 }

/** 4 for 2160p down to 1 for 480p; 0 for any other or unknown resolution. */
export const qualityRank = (resolution: string | null | undefined): number =>
  (resolution != null ? RESOLUTION_RANK[resolution] : undefined) ?? 0

/** How a resolution is shown: 2160p reads as 4K. */
export const qualityName = (resolution: string | null | undefined): string | null => (resolution === '2160p' ? '4K' : (resolution ?? null))

/** True when [resolution] is within [max], or there is no limit. Unknown resolutions are within. */
export const withinQuality = (resolution: string | null | undefined, max: string | null | undefined): boolean =>
  max == null || qualityRank(resolution) <= qualityRank(max)

const HEAVY_AUDIO = /(?<![\p{L}\p{N}])(dts|truehd)/iu

/** False when a release carries DTS or TrueHD audio, which many TVs can't play. */
export const builtInAudio = (text: string): boolean => !HEAVY_AUDIO.test(text)

/** Audio languages of a release in upper case; none named means English. */
export function audioLanguages(languages: string[]): Set<string> {
  const up = languages.map((l) => l.toUpperCase())
  return new Set(up.length ? up : ['EN'])
}

/** Audio filter choices: the film's language and yours first when present, then by count. */
export function audioChoices(releases: Set<string>[], original: string | null | undefined, mine: string | null | undefined): string[] {
  const counts = new Map<string, number>()
  for (const r of releases) for (const l of r) counts.set(l, (counts.get(l) ?? 0) + 1)
  const first = [original?.toUpperCase(), mine?.toUpperCase()].filter((l): l is string => l != null && counts.has(l))
  const byCount = [...counts.entries()].sort((a, b) => b[1] - a[1]).map(([l]) => l)
  return [...new Set([...first, ...byCount])]
}

/** The first [perQuality] of each quality with enough seeders, keeping the list's order. */
export function shortList<T>(ordered: T[], quality: (t: T) => string, seeders: (t: T) => number | null | undefined, perQuality = PER_QUALITY): T[] {
  const taken = new Map<string, number>()
  return ordered.filter((item) => {
    const s = seeders(item)
    if (s != null && s < MIN_SEEDERS) return false
    const q = quality(item)
    const n = taken.get(q) ?? 0
    if (n >= perQuality) return false
    taken.set(q, n + 1)
    return true
  })
}

/**
 * Sources to try when [failed] won't start: same quality, then lower, then higher;
 * playable ones first within each. Never [failed], a skipped one, or the same release.
 */
export function fallbacks<T>(
  ordered: T[],
  failed: T,
  rank: (t: T) => number,
  playable: (t: T) => boolean,
  release: (t: T) => string,
  skip: (t: T) => boolean = () => false,
  max = FALLBACK_TRIES,
): T[] {
  const r = rank(failed)
  const gone = release(failed)
  const seen = new Set<string>()
  const candidates = ordered.filter((it) => {
    if (it === failed || skip(it) || release(it) === gone) return false
    const key = release(it)
    if (seen.has(key)) return false
    seen.add(key)
    return true
  })
  const band = (it: T) => {
    const q = rank(it)
    return q === r ? 0 : q < r ? 1 : 2
  }
  // Array.prototype.sort is stable, as Kotlin's sortedWith.
  return candidates.sort((a, b) => band(a) - band(b) || (playable(a) ? 0 : 1) - (playable(b) ? 0 : 1)).slice(0, max)
}

const COUNTRIES: Record<string, string> = {
  'united states': 'en', usa: 'en', 'united kingdom': 'en', uk: 'en', australia: 'en', ireland: 'en', 'new zealand': 'en',
  france: 'fr', spain: 'es', mexico: 'es', argentina: 'es', colombia: 'es', chile: 'es',
  italy: 'it', germany: 'de', austria: 'de', japan: 'ja', 'south korea': 'ko', korea: 'ko',
  china: 'zh', 'hong kong': 'zh', taiwan: 'zh', russia: 'ru', brazil: 'pt', portugal: 'pt',
  denmark: 'da', sweden: 'sv', norway: 'no', finland: 'fi', poland: 'pl', turkey: 'tr',
  thailand: 'th', netherlands: 'nl', iran: 'fa', indonesia: 'id',
}

/** The main language of a production country as Cinemeta names it; null where there are several. */
export function countryLanguage(country: string | null | undefined): string | null {
  const first = country?.split(',')[0]?.trim().toLowerCase()
  return first != null ? (COUNTRIES[first] ?? null) : null
}

/** What the automatic pick weighs for one source. */
export interface PickTraits {
  /** qualityRank of its resolution. */
  quality: number
  /** False when its audio is DTS or TrueHD, which the TV leaves out. */
  playable: boolean
  /** Already in the debrid account and ready: it starts at once. */
  ready: boolean
  /** audioGroup: 0 the film's own language, 1 yours, 2 neither. */
  audio: number
  seeders: number | null | undefined
  /** A remux: the disc's full bitrate, slow to start and quick to stall over Wi-Fi. */
  remux: boolean
  /** Dolby Vision with no HDR10 named: may show wrong colours, as Samsung TVs have no Dolby Vision. */
  dolbyVisionOnly: boolean
}

/**
 * The source to start for "pick for me", or null. Within [maxQuality] (a qualityRank, null
 * for none), and with enough seeders unless already in the account, it prefers in turn:
 * audio the TV can play, a language you can follow, colours it can show, the best quality,
 * what is in the account, the film's own language over yours, a lighter file than a remux,
 * and then the most seeders.
 */
export function pickBest<T>(items: T[], traits: (t: T) => PickTraits, maxQuality: number | null): T | null {
  const scored = items
    .map((item, i) => ({ item, i, t: traits(item) }))
    .filter(({ t }) => (maxQuality == null || t.quality <= maxQuality) && (t.ready || t.seeders == null || t.seeders >= MIN_SEEDERS))
  const flag = (b: boolean) => (b ? 0 : 1)
  scored.sort(
    (a, b) =>
      flag(a.t.playable) - flag(b.t.playable) ||
      flag(a.t.audio < 2) - flag(b.t.audio < 2) ||
      flag(!a.t.dolbyVisionOnly) - flag(!b.t.dolbyVisionOnly) ||
      b.t.quality - a.t.quality ||
      flag(a.t.ready) - flag(b.t.ready) ||
      a.t.audio - b.t.audio ||
      flag(!a.t.remux) - flag(!b.t.remux) ||
      (b.t.seeders ?? -1) - (a.t.seeders ?? -1) ||
      a.i - b.i,
  )
  return scored[0]?.item ?? null
}
