// Port of android/.../data/Settings.kt (the settings Phase 1 shows), read from
// localStorage with per-field defaults.
import type { Indexer } from '../providers/indexers'
import type { KeyValue } from './library'
import { APP_NAME } from '../app'

export type SubtitleStyle = 'Shadow' | 'Box'
export type SubtitleSize = 'Small' | 'Medium' | 'Large'
export type PlayMode = 'List' | 'Best' | 'Best1080' | 'Account'
export type SkipMode = 'Button' | 'Auto' | 'Off'
export type MetadataProvider = 'Cinemeta' | 'Tmdb'
export type DebridService = 'RealDebrid' | 'AllDebrid'

/** Skip intros and recaps with times from IntroDB; Off also stops asking it. */
export const SKIP_MODES: Record<SkipMode, { label: string; help: string }> = {
  Button: { label: 'Show a button', help: 'A Skip button appears in intros and recaps.' },
  Auto: { label: 'Skip automatically', help: 'Intros and recaps are skipped without asking.' },
  Off: { label: 'Off', help: `${APP_NAME} doesn't ask IntroDB.` },
}
const PROVIDERS: readonly MetadataProvider[] = ['Cinemeta', 'Tmdb']

export const SUBTITLE_STYLES: Record<SubtitleStyle, string> = { Shadow: 'Soft shadow', Box: 'Black box' }
export const SUBTITLE_SIZES: Record<SubtitleSize, { label: string; scale: number }> = {
  Small: { label: 'Small', scale: 0.85 },
  Medium: { label: 'Medium', scale: 1 },
  Large: { label: 'Large', scale: 1.2 },
}

/** What Play on a title's page does. The best-source modes start the best one up to maxResolution. */
export const PLAY_MODES: Record<PlayMode, { label: string; help: string; maxResolution: string | null }> = {
  List: { label: 'Show the list', help: 'You pick the source.', maxResolution: null },
  Best: { label: 'Best 4K', help: 'The best source, up to 4K.', maxResolution: '2160p' },
  Best1080: { label: 'Best 1080p', help: 'The best source, up to 1080p. Starts sooner.', maxResolution: '1080p' },
  Account: { label: 'From your account', help: "Only what's in your debrid account, else the list.", maxResolution: null },
}

export interface Prefs {
  /** Ordered; the first active one is primary, the rest enrich. */
  providers: MetadataProvider[]
  indexer: Indexer
  debrid: DebridService
  playMode: PlayMode
  /** Count down to the next episode when the credits start, then play it. */
  autoplayNext: boolean
  skipMode: SkipMode
  /** ISO 639-1 codes, most wanted first; never empty. */
  subtitleLanguages: string[]
  /** Turn on subtitles in the first available listed language when playback starts. */
  autoSubtitles: boolean
  /** ISO 639-1 code of the preferred audio, or null for none. */
  audioLanguage: string | null
  subtitleStyle: SubtitleStyle
  subtitleSize: SubtitleSize
}

export const DEFAULT_PREFS: Prefs = {
  providers: ['Cinemeta', 'Tmdb'],
  indexer: 'Torrentio',
  // AllDebrid: the TV signed in with it before Real-Debrid was offered.
  debrid: 'AllDebrid',
  playMode: 'List',
  autoplayNext: true,
  skipMode: 'Button',
  subtitleLanguages: ['en'],
  autoSubtitles: true,
  audioLanguage: null,
  subtitleStyle: 'Shadow',
  subtitleSize: 'Medium',
}

const KEY = 'settings'

const oneOf = <T extends string>(value: unknown, options: readonly T[], fallback: T): T =>
  typeof value === 'string' && (options as readonly string[]).includes(value) ? (value as T) : fallback

export function readPrefs(raw: string | null): Prefs {
  let v: Record<string, unknown> = {}
  try {
    const parsed: unknown = raw ? JSON.parse(raw) : {}
    if (parsed && typeof parsed === 'object' && !Array.isArray(parsed)) v = parsed as Record<string, unknown>
  } catch {
    /* unreadable: defaults */
  }
  const d = DEFAULT_PREFS
  const langs = Array.isArray(v.subtitleLanguages) ? v.subtitleLanguages.filter((x): x is string => typeof x === 'string' && x.trim() !== '') : []
  // Known names in their saved order, then any provider the saved list lacks.
  const saved = Array.isArray(v.providers) ? v.providers.filter((x): x is MetadataProvider => PROVIDERS.includes(x as MetadataProvider)) : null
  return {
    providers: saved ? [...new Set([...saved, ...PROVIDERS])] : d.providers,
    indexer: oneOf(v.indexer, ['Torrentio', 'Peerflix'] as const, d.indexer),
    debrid: oneOf(v.debrid, ['RealDebrid', 'AllDebrid'] as const, d.debrid),
    playMode: oneOf(v.playMode, ['List', 'Best', 'Best1080', 'Account'] as const, d.playMode),
    autoplayNext: typeof v.autoplayNext === 'boolean' ? v.autoplayNext : d.autoplayNext,
    skipMode: oneOf(v.skipMode, ['Button', 'Auto', 'Off'] as const, d.skipMode),
    subtitleLanguages: langs.length ? langs : d.subtitleLanguages,
    autoSubtitles: typeof v.autoSubtitles === 'boolean' ? v.autoSubtitles : d.autoSubtitles,
    audioLanguage: typeof v.audioLanguage === 'string' && v.audioLanguage ? v.audioLanguage : null,
    subtitleStyle: oneOf(v.subtitleStyle, ['Shadow', 'Box'] as const, d.subtitleStyle),
    subtitleSize: oneOf(v.subtitleSize, ['Small', 'Medium', 'Large'] as const, d.subtitleSize),
  }
}

export class Settings {
  private value: Prefs
  private readonly listeners = new Set<() => void>()

  constructor(private readonly store: KeyValue) {
    this.value = readPrefs(store.getItem(KEY))
  }

  get state(): Prefs {
    return this.value
  }

  subscribe = (l: () => void): (() => void) => {
    this.listeners.add(l)
    return () => this.listeners.delete(l)
  }

  update(transform: (p: Prefs) => Prefs): void {
    this.value = transform(this.value)
    try {
      this.store.setItem(KEY, JSON.stringify(this.value))
    } catch {
      /* storage full: holds for this run */
    }
    for (const l of [...this.listeners]) l()
  }
}
