// Port of android/.../providers/Indexers.kt: public Stremio indexers, keyed by IMDb ID.
// No credentials are sent. Size, seeders and quality are hints for sorting only.
import { arr, get, getJson, HASH, long, obj, ProviderError, str, type Json } from '../data/http'
import { imdbId, type PlayTarget, type StreamCandidate } from '../model/models'
import { isCinemaCopy } from '../model/sourceRules'

export type Indexer = 'Torrentio' | 'Peerflix'
export const INDEXERS: Indexer[] = ['Torrentio', 'Peerflix']

export const DEFAULT_BASES: Record<Indexer, string> = {
  Torrentio: 'https://torrentio.strem.fun/',
  Peerflix: 'https://peerflix.mov/',
}

export interface SourceResults {
  streams: StreamCandidate[]
  omitted: number
}

const MAX_ROWS = 1000
const U32_MAX = 0xffffffff

export class Indexers {
  constructor(private readonly bases: Record<Indexer, string> = DEFAULT_BASES) {}

  async fetch(indexer: Indexer, target: PlayTarget, signal?: AbortSignal): Promise<SourceResults> {
    const imdb = imdbId(target.title)
    if (!imdb) throw ProviderError.service(indexer, 'this title has no IMDb ID')
    const path =
      target.season != null && target.episode != null
        ? `stream/series/${imdb}:${target.season}:${target.episode}.json`
        : `stream/movie/${imdb}.json`
    return parseStreams(await getJson(this.bases[indexer] + path, { service: indexer, signal }), indexer)
  }
}

export function parseStreams(body: Json, service: string): SourceResults {
  const rows = arr(get(body, 'streams'))
  if (!rows) throw ProviderError.malformed(service)
  if (rows.length > MAX_ROWS) throw ProviderError.tooLarge(service)
  let omitted = 0
  const seen = new Set<string>()
  const out: StreamCandidate[] = []
  for (const row of rows) {
    if (!obj(row)) throw ProviderError.malformed(service)
    const hints = get(row, 'behaviorHints')
    let hash: string
    if (get(row, 'infoHash') !== undefined) {
      const h = str(get(row, 'infoHash'))
      if (!h || !HASH.test(h)) throw ProviderError.malformed(service)
      hash = h.toLowerCase()
    } else {
      const link = str(get(row, 'url')) ?? str(get(row, 'externalUrl'))
      if (link == null) throw ProviderError.malformed(service)
      if (!link.startsWith('magnet:')) {
        omitted++
        continue
      }
      const h = magnetHash(link)
      if (!h) throw ProviderError.malformed(service)
      hash = h
    }
    const fileIdxRaw = get(row, 'fileIdx') ?? get(hints, 'fileIdx')
    let fileIdx: number | null = null
    if (fileIdxRaw !== undefined) {
      const v = long(fileIdxRaw)
      if (v == null || v < 0 || v > U32_MAX) throw ProviderError.malformed(service)
      fileIdx = v
    }
    const key = `${hash}|${fileIdx}`
    if (seen.has(key)) {
      omitted++
      continue
    }
    seen.add(key)
    const rawLabel =
      ['description', 'title', 'name'].map((k) => str(get(row, k))).find((s) => s != null && s.trim() !== '') ?? 'Torrent'
    const label = redact(rawLabel)
    const addon = str(get(row, 'name')) ?? ''
    const q = quality([str(get(row, 'quality')), addon, label].filter((s) => s != null).join(' ').toLowerCase())
    const size = numberHint(row, hints, ['sizebytes', 'size', 'videoSize', 'torrentSize'], service) ?? markerSize(rawLabel)
    const seedHint = numberHint(row, hints, ['seeders', 'seed'], service)
    if (seedHint != null && seedHint > U32_MAX) throw ProviderError.malformed(service)
    const filename = str(get(hints, 'filename')) ?? str(get(row, 'filename'))
    out.push({
      infoHash: hash,
      fileIndex: fileIdx,
      filename: filename != null ? redact(filename) : null,
      name: label,
      quality: q,
      size,
      seeders: seedHint ?? markerSeeders(rawLabel),
      cinema: isCinemaCopy(addon + ' ' + (rawLabel.split('\n')[0] ?? '')),
    })
  }
  return { streams: out, omitted }
}

function numberHint(row: Json, hints: Json, keys: string[], service: string): number | null {
  for (const key of keys) {
    const value = get(row, key) ?? get(hints, key)
    if (value === undefined) continue
    const n = long(value)
    if (n == null || n < 0) throw ProviderError.malformed(service)
    return n
  }
  return null
}

export function magnetHash(magnet: string): string | null {
  const q = magnet.includes('?') ? magnet.slice(magnet.indexOf('?') + 1) : ''
  const hashes: string[] = []
  for (const part of q.split('&')) {
    if (!part.startsWith('xt=')) continue
    let v: string
    try {
      v = decodeURIComponent(part.slice(3).replace(/\+/g, ' '))
    } catch {
      return null
    }
    if (v.toLowerCase().startsWith('urn:btih:')) hashes.push(v.slice(9))
  }
  if (!hashes.length || hashes.some((h) => !HASH.test(h))) return null
  const distinct = [...new Set(hashes.map((h) => h.toLowerCase()))]
  return distinct.length === 1 ? distinct[0]! : null
}

// eslint-disable-next-line no-control-regex
const CONTROL = /[\u0000-\u001f\u007f-\u009f]/g

/** Keeps the label readable while dropping any link it may carry. */
export function redact(value: string): string {
  return value
    .split(/\r\n|\r|\n/)
    .slice(0, 8)
    .map((line) =>
      line
        .split(' ')
        .slice(0, 80)
        .map((w) => (w.includes('://') || w.startsWith('magnet:') ? '[redacted]' : w))
        .join(' ')
        .replace(CONTROL, '')
        .slice(0, 512),
    )
    .join('\n')
    .slice(0, 512)
}

export function quality(value: string): string | null {
  const tokens = value.split(/[^\p{L}\p{N}]+/u)
  if (tokens.includes('4k')) return '2160p'
  return ['2160p', '1080p', '720p', '480p'].find((q) => value.includes(q)) ?? null
}

function markerWord(label: string, marker: string): string | null {
  const head = label.slice(0, 2048)
  const first = head.indexOf(marker)
  if (first < 0 || head.indexOf(marker, first + marker.length) >= 0) return null
  return head.slice(first + marker.length).trimStart()
}

export function markerSeeders(label: string): number | null {
  const word = markerWord(label, '👤')?.split(/\s+/)[0]
  if (!word || !/^\d{1,10}$/.test(word)) return null
  const n = Number(word)
  return n <= U32_MAX ? n : null
}

const UNITS: Record<string, number> = {
  B: 1, KB: 1e3, MB: 1e6, GB: 1e9, TB: 1e12,
  KiB: 1024, MiB: 1024 ** 2, GiB: 1024 ** 3, TiB: 1024 ** 4,
}

export function markerSize(label: string): number | null {
  const words = markerWord(label, '💾')?.split(/\s+/)
  if (!words) return null
  const number = words[0]
  if (!number || number.length > 20 || !/^\d+(\.\d{1,3})?$/.test(number)) return null
  const unit = UNITS[words[1] ?? '']
  if (unit == null) return null
  // Exact decimal maths as BigDecimal does: scale the digits, then the unit.
  const [whole, frac = ''] = number.split('.') as [string, string?]
  const bytes = Math.floor((Number(whole + frac) * unit) / 10 ** frac.length)
  return bytes > 0 && Number.isSafeInteger(bytes) ? bytes : null
}
