// Port of android/.../providers/IntroDb.kt: intro, recap and end-credit times from
// IntroDB (introdb.app), a shared list kept by viewers. Reading needs no account
// or key. Each episode is asked for once per app run; answers, empty ones
// included, are kept in memory.
import { get, getJson, long, ProviderError, type Json } from '../data/http'
import { imdbId, type TitleRef } from '../model/models'
import type { Segment, SegmentKind } from '../model/skip'
import { BoundedCache } from '../data/boundedCache'

const SERVICE = 'IntroDB'

export class IntroDb {
  private readonly cache = new BoundedCache<string, Segment[]>(64)

  constructor(private readonly base = 'https://api.introdb.app/') {}

  /** The skip times for a film or an episode, or none when it has no IMDb ID or nobody timed it. */
  async segments(title: TitleRef, season: number | null, episode: number | null, signal?: AbortSignal): Promise<Segment[]> {
    const imdb = imdbId(title)
    if (!imdb) return []
    const movie = season == null || episode == null
    const key = movie ? imdb : `${imdb}:${season}:${episode}`
    const hit = this.cache.get(key)
    if (hit) return hit
    const query = new URLSearchParams({ imdb_id: imdb })
    if (movie) query.set('is_movie', 'true')
    else {
      query.set('season', String(season))
      query.set('episode', String(episode))
    }
    let found: Segment[]
    try {
      // Small answers, and quickly: a slow service must never hold up the player.
      found = IntroDb.parse(await getJson(`${this.base}segments?${query}`, { service: SERVICE, maxBytes: 64 * 1024, timeoutMs: 4_000, signal }))
    } catch (e) {
      // Not found (or a server error): nobody has added this title yet.
      if (e instanceof ProviderError && e.kind === 'Service') found = []
      else throw e
    }
    this.cache.set(key, found)
    return found
  }

  static parse(body: unknown): Segment[] {
    return [segment(get(body, 'intro'), 'Intro'), segment(get(body, 'recap'), 'Recap'), segment(get(body, 'outro'), 'Credits')].filter(
      (s): s is Segment => s != null,
    )
  }
}

function segment(value: Json, kind: SegmentKind): Segment | null {
  const start = long(get(value, 'start_ms'))
  const end = long(get(value, 'end_ms'))
  if (start == null || end == null) return null
  return start >= 0 && start < end ? { kind, startMs: start, endMs: end } : null
}
