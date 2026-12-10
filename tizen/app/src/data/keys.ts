// Help for typing or pasting a key on a TV: tidy what was entered, say what it looks
// like, and where to get one. Nothing here checks a key with its service.
import type { Secret } from './secrets'
import { isTmdbApiKey } from '../providers/tmdb'

export type KeySecret = Extract<Secret, 'tmdb' | 'real_debrid' | 'all_debrid' | 'opensubtitles_key'>

/** Where each key is found, for the QR code and the hint. */
export const KEY_PAGES: Record<KeySecret, string> = {
  tmdb: 'https://www.themoviedb.org/settings/api',
  real_debrid: 'https://real-debrid.com/apitoken',
  all_debrid: 'https://alldebrid.com/apikeys',
  opensubtitles_key: 'https://www.opensubtitles.com/en/consumers',
}

/**
 * What was typed or pasted, minus what can't be part of a key: spaces, line breaks,
 * invisible characters a copy can carry, wrapping quotes, and a "Bearer " prefix.
 */
export function cleanKey(raw: string): string {
  let k = raw.replace(/[\s​-‍⁠﻿]+/g, ' ').trim()
  k = k.replace(/^bearer\s+/i, '')
  k = k.replace(/\s+/g, '')
  const quoted = /^(["'`“‘])(.*)(["'`”’])$/.exec(k)
  return quoted ? quoted[2]! : k
}

export interface KeyLook {
  /** Whether it has the shape of this kind of key. A mismatch is a hint, not a refusal. */
  likely: boolean
  note: string
}

/** What [key] looks like for [secret], shown under the field as it is typed. */
export function describeKey(secret: KeySecret, key: string): KeyLook | null {
  if (!key) return null
  const n = `${key.length} characters`
  switch (secret) {
    case 'tmdb':
      if (isTmdbApiKey(key)) return { likely: true, note: `TMDB API key · ${n}` }
      if (/^eyJ[\w-]+\.[\w-]+\.[\w-]+$/.test(key)) return { likely: true, note: `TMDB API Read Access Token · ${n}` }
      return { likely: false, note: `${n}. A TMDB API key is 32 letters and digits; a Read Access Token is much longer and starts with eyJ.` }
    case 'real_debrid':
      return /^[A-Za-z0-9]{52}$/.test(key)
        ? { likely: true, note: `Real-Debrid API token · ${n}` }
        : { likely: false, note: `${n}. A Real-Debrid API token is 52 letters and digits.` }
    case 'all_debrid':
      return /^[A-Za-z0-9]{12,64}$/.test(key)
        ? { likely: true, note: `AllDebrid API key · ${n}` }
        : { likely: false, note: `${n}. An AllDebrid API key is letters and digits only.` }
    case 'opensubtitles_key':
      return /^[A-Za-z0-9]{32}$/.test(key)
        ? { likely: true, note: `OpenSubtitles API key · ${n}` }
        : { likely: false, note: `${n}. An OpenSubtitles API key is 32 letters and digits.` }
  }
}
