// Builds the bridge's Track list from AVPlay's track info plus the MKV header
// (Tizen only). AVPlay gives audio languages but lists subtitles without one, so
// a subtitle's language, name and flags come from the header, matched by position:
// AVPlay's track_num is the subtitle's place among the file's subtitle tracks
// (0, 1, 2 …), as seen on the TV.
import type { Track } from '../rules/tracks'
import type { MkvTrack } from './mkv'

/** AVPlay's MIME-like codec names to the names trackLabels expects (mpv's). */
const AUDIO_CODECS: Record<string, string> = {
  'audio/x-ac3': 'ac3',
  'audio/ac3': 'ac3',
  'audio/x-eac3': 'eac3',
  'audio/eac3': 'eac3',
  'audio/mpeg': 'aac',
  'audio/aac': 'aac',
  'audio/x-aac': 'aac',
  'audio/mp4a-latm': 'aac',
  'audio/x-dts': 'dts',
  'audio/x-true-hd': 'truehd',
  'audio/x-truehd': 'truehd',
  'audio/x-flac': 'flac',
  'audio/x-opus': 'opus',
  'audio/x-vorbis': 'vorbis',
  'audio/x-mp3': 'mp3',
}

/** Matroska subtitle CodecIDs to mpv's names. */
const MKV_SUBTITLE_CODECS: Record<string, string> = {
  'S_TEXT/UTF8': 'subrip',
  'S_TEXT/ASCII': 'subrip',
  'S_TEXT/ASS': 'ass',
  'S_TEXT/SSA': 'ssa',
  'S_ASS': 'ass',
  'S_SSA': 'ssa',
  'S_TEXT/WEBVTT': 'webvtt',
  'S_HDMV/PGS': 'hdmv_pgs_subtitle',
  'S_VOBSUB': 'dvd_subtitle',
}

const MKV_SUBTITLE = 17

export interface AvTrack {
  index: number
  type: string
  extra_info: string
}

function extra(t: AvTrack): Record<string, string> {
  try {
    const v: unknown = JSON.parse(t.extra_info)
    return v && typeof v === 'object' ? (v as Record<string, string>) : {}
  } catch {
    return {}
  }
}

const nonEmpty = (s: string | undefined | null): string | null => (s && s.trim() && s.trim() !== 'und' ? s.trim() : null)

/**
 * Audio and subtitle tracks for the track panel and the start rules. Ids are
 * AVPlay's indexes. [selected] holds the ids of the playing audio and the shown
 * subtitle (none when subtitles are off).
 */
export function buildTracks(av: AvTrack[], mkv: MkvTrack[], selected: { audio: number | null; subtitle: number | null }): Track[] {
  const mkvSubs = mkv.filter((t) => t.type === MKV_SUBTITLE)
  const out: Track[] = []
  for (const t of av) {
    const x = extra(t)
    if (t.type === 'AUDIO') {
      const channels = Number(x.channels)
      out.push({
        id: t.index,
        role: 'Audio',
        title: null,
        lang: nonEmpty(x.language),
        codec: AUDIO_CODECS[(x.fourCC ?? '').toLowerCase()] ?? null,
        channels: Number.isFinite(channels) && channels > 0 ? channels : null,
        selected: selected.audio === t.index,
        external: false,
        forced: false,
        hearingImpaired: false,
        source: null,
      })
    } else if (t.type === 'TEXT') {
      const num = Number(x.track_num)
      // A track with no match (or any MP4) is "Subtitle n" with no language.
      const m = Number.isInteger(num) && num >= 0 ? mkvSubs[num] : undefined
      out.push({
        id: t.index,
        role: 'Subtitle',
        title: m?.name ?? null,
        lang: m ? (m.languageBcp47 ?? m.language) : nonEmpty(x.track_lang),
        codec: m?.codecId ? (MKV_SUBTITLE_CODECS[m.codecId] ?? null) : (x.fourCC ?? '').toLowerCase() === 'text/plain' ? 'subrip' : null,
        channels: null,
        selected: selected.subtitle === t.index,
        external: false,
        forced: m?.forced ?? false,
        hearingImpaired: m?.hearingImpaired ?? false,
        source: null,
      })
    }
  }
  return out
}
