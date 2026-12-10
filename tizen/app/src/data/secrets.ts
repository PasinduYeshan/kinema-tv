// Port of android/.../data/SecretStore.kt: keys the user gives the app, kept in
// tizen.keymanager under the same names. Read once at start, then from memory.
import { secureStore } from '../platform'

export type Secret =
  | 'tmdb'
  | 'real_debrid'
  | 'real_debrid_oauth'
  | 'all_debrid'
  | 'opensubtitles_key'
  | 'opensubtitles_user'
  | 'opensubtitles_password'

export const SECRET_LABELS: Record<Secret, string> = {
  tmdb: 'TMDB API Read Access Token',
  real_debrid: 'Real-Debrid API token',
  // Tizen only: the client id, client secret, refresh token and expiry of a device-code sign-in, as JSON.
  real_debrid_oauth: 'Real-Debrid sign-in',
  all_debrid: 'AllDebrid API key',
  opensubtitles_key: 'OpenSubtitles API key',
  opensubtitles_user: 'OpenSubtitles username',
  opensubtitles_password: 'OpenSubtitles password',
}

export class Secrets {
  private readonly cache = new Map<Secret, string | null>()
  private readonly listeners = new Set<() => void>()
  private version = 0

  /** Changes on every save, for React's store hook. */
  get state(): number {
    return this.version
  }

  constructor(private readonly store: Pick<typeof secureStore, 'get' | 'set'> = secureStore) {}

  get(s: Secret): string | null {
    if (!this.cache.has(s)) this.cache.set(s, this.store.get(s))
    return this.cache.get(s) ?? null
  }

  has = (s: Secret): boolean => !!this.get(s)?.trim()

  async set(s: Secret, value: string | null): Promise<void> {
    const trimmed = value?.trim() || null
    await this.store.set(s, trimmed)
    this.cache.set(s, trimmed)
    this.version++
    for (const l of [...this.listeners]) l()
  }

  subscribe = (l: () => void): (() => void) => {
    this.listeners.add(l)
    return () => this.listeners.delete(l)
  }
}
