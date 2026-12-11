// Port of android/.../data/Playback.kt: from a title to a playable link. Indexer
// streams, debrid preparation, the kinema-core file choice (never a guess), and the
// resolved link, which stays in memory only.
import { imdbId, type PlayTarget, type StreamCandidate } from '../model/models'
import { chooseFile, releaseInfo, type ReleaseInfo } from '../rules/sources'
import { rankLike } from '../rules/episodes'
import { AllDebrid, DebridCache, RealDebrid, RealDebridDevice, type DebridClient, type DebridFile } from '../providers/debrid'
import { Indexers, type SourceResults } from '../providers/indexers'
import { BoundedCache } from './boundedCache'
import { ProviderError } from './http'
import type { SavedRelease } from './library'
import type { Settings } from './settings'
import type { Secrets } from './secrets'

/** A playable link for one chosen file. Kept in memory only. */
export interface Resolved {
  url: string
  file: DebridFile
  fileName: string
  stream: StreamCandidate
}

/** A stream the user can't play, with a message saying why and what to do. */
export class PlaybackError extends Error {}

/** What the Sources screen hands the player. */
export interface PlayRequest {
  target: PlayTarget
  url: string
  stream: StreamCandidate
  fileName: string
  /** Sources to try in turn if this one fails before its first frame. */
  fallbacks: StreamCandidate[]
  /** How many sources the Sources screen already tried. */
  triedBefore: number
  /** Stream keys that wouldn't start, here or there. */
  failed: string[]
  /** Start from the beginning instead of the saved position. */
  fromStart?: boolean
  /** Tracks picked in the episode before, to carry over. */
  carried?: import('../rules/tracks').Track[]
  /** The app picked this source (Play set to a best mode), not the viewer. */
  picked?: boolean
}

/** The source the player left for the Sources screen, and why. */
export interface Switched {
  stream: string
  failed: boolean
  failedKeys: string[]
}

/** A source as the player names it to the list: info hash and file index. */
export const streamKey = (s: StreamCandidate): string => `${s.infoHash}:${s.fileIndex ?? ''}`

const RELEASES_KEPT = 1000

export class Playback {
  private readonly indexers = new Indexers()
  readonly cache = new DebridCache()
  private readonly infos = new BoundedCache<string, ReleaseInfo>(RELEASES_KEPT)

  constructor(
    private readonly settings: Settings,
    private readonly secrets: Secrets,
  ) {}

  private secretOf = (): 'real_debrid' | 'all_debrid' => (this.settings.state.debrid === 'RealDebrid' ? 'real_debrid' : 'all_debrid')

  /** The chosen service; a Real-Debrid sign-in's token is renewed first when it is about to run out. */
  private async client(): Promise<DebridClient> {
    if (this.settings.state.debrid === 'AllDebrid') return new AllDebrid(() => this.secrets.get('all_debrid'))
    await this.refreshRealDebrid()
    return new RealDebrid(() => this.secrets.get('real_debrid'))
  }

  private refreshing: Promise<void> | null = null

  /** Renews a device-code sign-in's access token a minute before it expires. A typed API token has nothing to renew. */
  private refreshRealDebrid(): Promise<void> {
    const saved = readRdOAuth(this.secrets.get('real_debrid_oauth'))
    if (!saved || Date.now() < saved.expiresAt - 60_000) return Promise.resolve()
    this.refreshing ??= new RealDebridDevice()
      .refresh({ clientId: saved.clientId, clientSecret: saved.clientSecret }, saved.refreshToken)
      .then(async (t) => {
        await this.secrets.set('real_debrid', t.accessToken)
        await this.secrets.set('real_debrid_oauth', writeRdOAuth({ ...saved, refreshToken: t.refreshToken, expiresAt: Date.now() + t.expiresIn * 1000 }))
        this.cache.reset()
      })
      .catch(() => undefined) // The old token is tried; a rejection then asks to sign in again.
      .finally(() => (this.refreshing = null))
    return this.refreshing
  }

  get debridName(): string {
    return this.settings.state.debrid === 'RealDebrid' ? 'Real-Debrid' : 'AllDebrid'
  }

  debridReady = (): boolean => this.secrets.has(this.secretOf())

  check = async (): Promise<void> => (await this.client()).check()

  sources = (target: PlayTarget, signal?: AbortSignal): Promise<SourceResults> => this.indexers.fetch(this.settings.state.indexer, target, signal)

  /** Info hashes already in the debrid account and ready. Empty when the service can't say. */
  async ready(signal?: AbortSignal): Promise<Set<string>> {
    const debrid = await this.client()
    const scope = this.cache.scope()
    const hit = this.cache.ready(debrid.name, scope)
    if (hit) return hit
    try {
      const set = await debrid.ready(signal)
      this.cache.putReady(debrid.name, set, scope)
      return set
    } catch (e) {
      if (e instanceof ProviderError && e.kind === 'CredentialRejected') this.cache.reset()
      return new Set()
    }
  }

  /** What a release name says, read once per name. */
  info(s: StreamCandidate): ReleaseInfo {
    const key = `${s.name}\u0000${s.filename ?? ''}`
    return this.infos.getOrPut(key, () => releaseInfo(s.name, s.filename ?? null))
  }

  /** The stream's resolution: the indexer's, else what its name says. */
  resolution(s: StreamCandidate): string | null {
    return s.quality ?? this.info(s).resolution
  }

  /** Index of a release like [reference], or null when none is strong enough to pick without asking. */
  likeRelease(reference: SavedRelease | undefined, streams: StreamCandidate[]): number | null {
    if (!reference || !streams.length) return null
    try {
      const ranking = rankLike(
        { name: reference.name, fileName: reference.fileName ?? null, size: reference.size ?? null },
        streams.map((s) => ({ infoHash: s.infoHash, name: s.name, fileIndex: s.fileIndex ?? null, filename: s.filename ?? null, size: s.size ?? null, seeders: s.seeders ?? null })),
      )
      const first = ranking.order[0]
      return first?.strong ? first.index : null
    } catch {
      return null
    }
  }

  async resolve(target: PlayTarget, stream: StreamCandidate, signal?: AbortSignal): Promise<Resolved> {
    const debrid = await this.client()
    // Read the cache scope before the key, so old work can't fill a newer scope.
    const scope = this.cache.scope()
    try {
      let reused = true
      let prepared = this.cache.job(debrid.name, stream.infoHash, scope)
      if (!prepared) {
        reused = false
        prepared = await debrid.prepare(stream.infoHash, signal)
        this.cache.putJob(prepared, scope)
      }
      const file = this.choose(target, prepared.files, stream)
      const cached = this.cache.url(debrid.name, stream.infoHash, file, scope)
      if (cached) return { url: cached, file, fileName: baseName(file), stream }
      let url: string
      try {
        url = await debrid.resolve(prepared, file, signal)
      } catch (e) {
        if (!(e instanceof ProviderError && e.kind === 'FileNotFound')) throw e
        this.cache.forget(debrid.name, stream.infoHash)
        if (!reused) throw e
        // A reused job can't serve this file: prepare once more and match by path and size.
        prepared = await debrid.prepare(stream.infoHash, signal)
        this.cache.putJob(prepared, scope)
        const again = prepared.files.filter((f) => f.path === file.path && f.size === file.size)
        if (again.length !== 1) throw ProviderError.fileNotFound(debrid.name)
        const u = await debrid.resolve(prepared, again[0]!, signal)
        this.cache.putUrl(debrid.name, stream.infoHash, again[0]!, u, scope)
        return { url: u, file: again[0]!, fileName: baseName(again[0]!), stream }
      }
      this.cache.putUrl(debrid.name, stream.infoHash, file, url, scope)
      return { url, file, fileName: baseName(file), stream }
    } catch (e) {
      if (e instanceof ProviderError && e.kind === 'CredentialRejected') this.cache.reset()
      throw e
    }
  }

  private choose(target: PlayTarget, files: DebridFile[], stream: StreamCandidate): DebridFile {
    const imdb = imdbId(target.title)
    if (!imdb) throw new PlaybackError('This title has no IMDb ID, so it has no sources.')
    const choice = chooseFile(
      { imdbId: imdb, season: target.season ?? null, episode: target.episode ?? null },
      files,
      'AllDebrid',
      { fileIndex: stream.fileIndex ?? null, filename: stream.filename ?? null },
    )
    if (choice.chosen == null) throw new PlaybackError(choice.error ?? "Couldn't identify the file in this torrent — try another stream.")
    return files[choice.chosen]!
  }

  onCredentialChanged = (): void => this.cache.reset()
}

const baseName = (f: DebridFile) => f.path.slice(f.path.lastIndexOf('/') + 1)

/** What a Real-Debrid device-code sign-in keeps to renew its token. */
export interface RdOAuth {
  clientId: string
  clientSecret: string
  refreshToken: string
  /** When the access token runs out, in ms since the epoch. */
  expiresAt: number
}

export function readRdOAuth(raw: string | null): RdOAuth | null {
  if (!raw) return null
  try {
    const v = JSON.parse(raw) as Partial<RdOAuth>
    return typeof v.clientId === 'string' && typeof v.clientSecret === 'string' && typeof v.refreshToken === 'string' && typeof v.expiresAt === 'number'
      ? { clientId: v.clientId, clientSecret: v.clientSecret, refreshToken: v.refreshToken, expiresAt: v.expiresAt }
      : null
  } catch {
    return null
  }
}

export const writeRdOAuth = (o: RdOAuth): string => JSON.stringify(o)
