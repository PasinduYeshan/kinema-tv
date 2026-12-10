// Which audio and subtitle play first (Tizen only). AVPlay drops audio tracks it
// can't play and starts on its first listed one, so the file's default can be lost;
// the app picks instead.
import type { Track } from '../rules/tracks'
import { iso639_1 } from '../rules/languages'

const lang1 = (t: Track): string | null => (t.lang ? iso639_1(t.lang) : null)

/**
 * The audio to start with: the track carried from the last episode, else the audio
 * language setting, else the title's own language, else AVPlay's first track.
 */
export function audioAtStart(tracks: Track[], carried: number | null, setting: string | null, own: string | null): number | null {
  const audio = tracks.filter((t) => t.role === 'Audio')
  if (carried != null && audio.some((t) => t.id === carried)) return carried
  for (const want of [setting, own]) {
    if (!want) continue
    const hit = audio.find((t) => lang1(t) === want.toLowerCase())
    if (hit) return hit.id
  }
  return audio[0]?.id ?? null
}

/**
 * The subtitle to show at start, or null for none. A carried track wins; with
 * subtitles on, the first track in the subtitle languages (most wanted first);
 * forced tracks for foreign dialogue always show, preferring one in the audio's
 * language. MP4 tracks have no languages, so only a carried track turns them on.
 */
export function subtitleAtStart(
  tracks: Track[],
  carried: number | null,
  prefs: { autoSubtitles: boolean; subtitleLanguages: string[] },
  audioLang: string | null,
): number | null {
  const subs = tracks.filter((t) => t.role === 'Subtitle')
  if (carried != null && subs.some((t) => t.id === carried)) return carried
  if (prefs.autoSubtitles) {
    for (const want of prefs.subtitleLanguages) {
      const hit = subs.find((t) => !t.forced && lang1(t) === want)
      if (hit) return hit.id
    }
  }
  const forced = subs.filter((t) => t.forced)
  const audio1 = audioLang ? iso639_1(audioLang) : null
  return (forced.find((t) => audio1 != null && lang1(t) === audio1) ?? forced[0])?.id ?? null
}
