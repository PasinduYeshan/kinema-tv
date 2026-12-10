// Reads the track list from the start of a Matroska file (Tizen only). AVPlay
// lists embedded subtitles without their language or name, so the header fills
// them in. Only the first 1 MB is fetched; a file whose Tracks lie further in,
// an MP4, or a failed fetch gives nothing, and the tracks show as "Subtitle n".
import { net } from '../data/http'

export interface MkvTrack {
  number: number
  /** 1 video, 2 audio, 17 subtitle (Matroska TrackType). */
  type: number
  codecId: string | null
  /** ISO 639-2 from Language; null for "und". Matroska's default is "eng". */
  language: string | null
  languageBcp47: string | null
  name: string | null
  forced: boolean
  isDefault: boolean
  hearingImpaired: boolean
}

export const MKV_HEAD_BYTES = 1024 * 1024
const FETCH_TIMEOUT_MS = 10_000

const ID = {
  EBML: 0x1a45dfa3,
  Segment: 0x18538067,
  Tracks: 0x1654ae6b,
  TrackEntry: 0xae,
  TrackNumber: 0xd7,
  TrackType: 0x83,
  CodecID: 0x86,
  Language: 0x22b59c,
  LanguageBCP47: 0x22b59d,
  Name: 0x536e,
  FlagDefault: 0x88,
  FlagForced: 0x55aa,
  FlagHearingImpaired: 0x55ab,
  Cluster: 0x1f43b675,
}

interface Element {
  id: number
  /** Start of the data. */
  start: number
  /** End of the data; the buffer's end for an unknown size. */
  end: number
  /** Its data runs past the bytes there are. */
  cut: boolean
}

/** Reads an element header at [pos], or null when it runs past the bytes there are. */
function header(b: Uint8Array, pos: number): Element | null {
  const first = b[pos]
  if (first === undefined || first === 0) return null
  const idLen = Math.clz32(first) - 23
  if (idLen > 4 || pos + idLen > b.length) return null
  let id = 0
  for (let i = 0; i < idLen; i++) id = id * 256 + b[pos + i]!
  let p = pos + idLen
  const s0 = b[p]
  if (s0 === undefined || s0 === 0) return null
  const sizeLen = Math.clz32(s0) - 23
  if (p + sizeLen > b.length) return null
  let size = s0 & (0xff >> sizeLen)
  let unknown = size === (0xff >> sizeLen)
  for (let i = 1; i < sizeLen; i++) {
    const v = b[p + i]!
    size = size * 256 + v
    if (v !== 0xff) unknown = false
  }
  p += sizeLen
  const end = unknown ? b.length : p + size
  return { id, start: p, end: Math.min(end, b.length), cut: !unknown && end > b.length }
}

function* children(b: Uint8Array, from: number, to: number): Generator<Element> {
  let p = from
  while (p < to) {
    const e = header(b, p)
    if (!e) return
    yield e
    // An element cut off by the end of the bytes is yielded, then reading stops.
    if (e.end <= p) return
    p = e.end
  }
}

const uint = (b: Uint8Array, e: Element): number => {
  let v = 0
  for (let i = e.start; i < e.end; i++) v = v * 256 + b[i]!
  return v
}
const utf8 = new TextDecoder('utf-8')
const str = (b: Uint8Array, e: Element): string => utf8.decode(b.subarray(e.start, e.end)).replace(/\0+$/, '')

/** The tracks of a Matroska file from its first bytes; empty when it isn't one or they aren't there. */
export function parseMkvTracks(b: Uint8Array): MkvTrack[] {
  const ebml = header(b, 0)
  if (!ebml || ebml.id !== ID.EBML) return []
  const segment = header(b, ebml.end)
  if (!segment || segment.id !== ID.Segment) return []
  for (const e of children(b, segment.start, segment.end)) {
    if (e.id === ID.Cluster) return []
    if (e.id !== ID.Tracks) continue
    // Tracks cut off by the end of the bytes: the entries read so far are no surer than none.
    if (e.cut) return []
    const out: MkvTrack[] = []
    for (const entry of children(b, e.start, e.end)) {
      if (entry.id !== ID.TrackEntry) continue
      const t: MkvTrack = { number: 0, type: 0, codecId: null, language: 'eng', languageBcp47: null, name: null, forced: false, isDefault: true, hearingImpaired: false }
      for (const f of children(b, entry.start, entry.end)) {
        switch (f.id) {
          case ID.TrackNumber:
            t.number = uint(b, f)
            break
          case ID.TrackType:
            t.type = uint(b, f)
            break
          case ID.CodecID:
            t.codecId = str(b, f)
            break
          case ID.Language:
            t.language = str(b, f) || 'eng'
            break
          case ID.LanguageBCP47:
            t.languageBcp47 = str(b, f) || null
            break
          case ID.Name:
            t.name = str(b, f) || null
            break
          case ID.FlagDefault:
            t.isDefault = uint(b, f) === 1
            break
          case ID.FlagForced:
            t.forced = uint(b, f) === 1
            break
          case ID.FlagHearingImpaired:
            t.hearingImpaired = uint(b, f) === 1
            break
        }
      }
      if (t.language === 'und') t.language = null
      out.push(t)
    }
    return out
  }
  return []
}

/**
 * Fetches the first 1 MB of [url] and reads its tracks. Never throws; the link is
 * the one AVPlay plays and is neither logged nor kept.
 */
export async function fetchMkvTracks(url: string, signal?: AbortSignal): Promise<MkvTrack[]> {
  try {
    const timeout = AbortSignal.timeout(FETCH_TIMEOUT_MS)
    const res = await net.fetch(url, { headers: { Range: `bytes=0-${MKV_HEAD_BYTES - 1}` }, signal: signal ? AbortSignal.any([signal, timeout]) : timeout })
    if (res.status !== 206 && res.status !== 200) return []
    const reader = res.body?.getReader()
    if (!reader) return []
    const parts: Uint8Array[] = []
    let total = 0
    while (total < MKV_HEAD_BYTES) {
      const { done, value } = await reader.read()
      if (done) break
      parts.push(value)
      total += value.length
    }
    // A server that ignores Range sends the whole file: stop at 1 MB.
    void reader.cancel().catch(() => undefined)
    const bytes = new Uint8Array(Math.min(total, MKV_HEAD_BYTES))
    let at = 0
    for (const p of parts) {
      const take = Math.min(p.length, bytes.length - at)
      bytes.set(p.subarray(0, take), at)
      at += take
      if (at >= bytes.length) break
    }
    return parseMkvTracks(bytes)
  } catch {
    return []
  }
}
