// Port of android/.../providers/OpenSubtitles.kt: the OpenSubtitles.com REST
// client, from Kinema's adapter.
//
// The user's own API key authorises every request. An optional login gives a
// bearer token and may move requests to the VIP host. The key, token, login,
// query and download link are never logged. Requests are spaced 200 ms apart
// (the documented 5 per second) and logins 1 s apart; credentials the service
// rejected are not sent again until they change.
import { arr, bool, execute, get, long, MB, net, ProviderError, str, text, type Json } from '../data/http'
import { APP_NAME, APP_VERSION } from '../app'
import type { Subtitle } from '../rules/subtitles'

export type { Subtitle }

export const NAME = 'OpenSubtitles'
export const API_HOST = 'api.opensubtitles.com'
export const VIP_HOST = 'vip-api.opensubtitles.com'
export const LINK_HOST = 'www.opensubtitles.com'
export const MAX_SUBTITLE_BYTES = 64 * MB
const MAX_ITEMS = 500
const MAX_FILES_PER_ITEM = 32

/** What to search for; `imdb` is numeric, the series' ID for an episode. */
export interface SubtitleQuery {
  imdb: number | null
  season?: number | null
  episode?: number | null
  text?: string | null
  languages?: string[]
  /** The 64-bit OpenSubtitles hash of the video file. */
  movieHash?: bigint | null
}

/** A downloaded subtitle file; `remaining` is today's download allowance left. */
export interface SubtitleFile {
  bytes: Uint8Array
  fileName: string | null
  remaining: number | null
}

/** Download allowance of a signed-in account. */
export interface Allowance {
  remaining: number | null
  allowed: number | null
}

export interface OpenSubtitlesOptions {
  apiBase: string
  vipBase: string
  /** The only host a download link may point at. */
  linkHost: string
  linkHttps: boolean
  spacingMs: number
  /** `<app name> v<version>`, from brand/app.json and package.json. */
  userAgent: string
}

const DEFAULTS: OpenSubtitlesOptions = {
  apiBase: `https://${API_HOST}/api/v1/`,
  vipBase: `https://${VIP_HOST}/api/v1/`,
  linkHost: LINK_HOST,
  linkHttps: true,
  spacingMs: 200,
  userAgent: `${APP_NAME.replace(/[^A-Za-z0-9]/g, '')} v${APP_VERSION}`,
}

interface Session {
  token: string
  vip: boolean
  forLogin: string
  allowance: Allowance
}

type Endpoint = 'Login' | 'Search' | 'Download'

class LoginRejected extends Error {}

const sleep = (ms: number) => new Promise<void>((resolve) => setTimeout(resolve, ms))

/** A fingerprint of the login, so a rejected one isn't sent again; the password itself isn't kept. */
function fingerprint([user, password]: [string, string]): string {
  let h = 0x811c9dc5
  for (const c of `${user}\u0000${password}`) {
    h ^= c.codePointAt(0)!
    h = Math.imul(h, 0x01000193) >>> 0
  }
  return `${user.length}:${password.length}:${h}`
}

export class OpenSubtitles {
  private readonly o: OpenSubtitlesOptions
  private gate: Promise<void> = Promise.resolve()
  private lastRequest = 0
  private lastLogin = 0
  private session: Session | null = null
  private rejectedLogin: string | null = null

  constructor(
    private readonly apiKey: () => string | null,
    private readonly login: () => [string, string] | null,
    options: Partial<OpenSubtitlesOptions> = {},
  ) {
    this.o = { ...DEFAULTS, ...options }
  }

  /** Forgets the signed-in session, after the key or login changes. */
  reset(): void {
    this.session = null
    this.rejectedLogin = null
  }

  /** Checks the API key with an empty-handed search the service answers quickly. */
  async checkKey(signal?: AbortSignal): Promise<void> {
    await this.search({ imdb: 133093, languages: ['en'] }, false, signal)
  }

  /**
   * Signs in and returns the download allowance. A session from the same
   * login is reused (the service asks clients not to log in again while a
   * token is valid); `fresh` signs in again, for an explicit retry.
   */
  async checkLogin(fresh = false, signal?: AbortSignal): Promise<Allowance> {
    if (fresh) this.session = null
    return (await this.sessionFor(true, signal))!.allowance
  }

  /** Unranked results; the caller ranks them. Empty is a valid answer. */
  async search(query: SubtitleQuery, useLogin = true, signal?: AbortSignal): Promise<Subtitle[]> {
    const s = useLogin ? await this.sessionFor(false, signal) : null
    const url = `${this.base(s)}subtitles?${canonicalQuery(query)}`
    return parseResults(parse(await this.send(url, null, 'Search', s, signal)))
  }

  /** Spends one download from the allowance and fetches the file. */
  async download(fileId: number, signal?: AbortSignal): Promise<SubtitleFile> {
    const s = await this.sessionFor(false, signal)
    const reply = parse(await this.send(`${this.base(s)}download`, JSON.stringify({ file_id: fileId }), 'Download', s, signal))
    const link = this.validLink(str(get(reply, 'link')))
    const name = text(get(reply, 'file_name'))
    const fileName = name != null && name.length <= 512 ? name : null
    const remaining = long(get(reply, 'remaining'))
    // The link host receives no key or token.
    const file = await execute(link, { service: NAME, headers: { 'User-Agent': this.o.userAgent }, maxBytes: MAX_SUBTITLE_BYTES, signal })
    if (file.code < 200 || file.code > 299 || file.body.length === 0) throw ProviderError.malformed(NAME)
    return { bytes: file.body, fileName, remaining }
  }

  private base = (s: Session | null) => (s?.vip ? this.o.vipBase : this.o.apiBase)

  /** Waits its turn so calls are at least [gapMs] apart. */
  private spaced(last: () => number, mark: (t: number) => void, gapMs: number): Promise<void> {
    const turn = this.gate.then(async () => {
      const wait = last() + gapMs - Date.now()
      if (wait > 0) await sleep(wait)
      mark(Date.now())
    })
    this.gate = turn.catch(() => undefined)
    return turn
  }

  private async sessionFor(required: boolean, signal?: AbortSignal): Promise<Session | null> {
    const credentials = this.login()
    if (credentials == null) {
      if (required) throw ProviderError.service(NAME, 'add a username and password first.')
      return null
    }
    const print = fingerprint(credentials)
    if (this.session?.forLogin === print) return this.session
    if (this.rejectedLogin === print) throw ProviderError.service(NAME, 'the username or password was not accepted.')
    await this.spaced(
      () => this.lastLogin,
      (t) => (this.lastLogin = t),
      1_000,
    )
    const body = JSON.stringify({ username: credentials[0], password: credentials[1] })
    let reply: Json
    try {
      reply = parse(await this.send(`${this.o.apiBase}login`, body, 'Login', null, signal))
    } catch (e) {
      if (!(e instanceof LoginRejected)) throw e
      this.rejectedLogin = print
      throw ProviderError.service(NAME, 'the username or password was not accepted.')
    }
    const token = text(get(reply, 'token'))
    if (!token || !/^[!-~]+$/.test(token)) throw ProviderError.malformed(NAME)
    const rawHost = text(get(reply, 'base_url'))
    let host = API_HOST
    if (rawHost != null) {
      const allowed = allowedApiHost(rawHost)
      if (!allowed) throw ProviderError.malformed(NAME)
      host = allowed
    }
    const user = get(reply, 'user')
    const allowance = { remaining: long(get(user, 'remaining_downloads')), allowed: long(get(user, 'allowed_downloads')) }
    const session = { token, vip: host === VIP_HOST, forLogin: print, allowance }
    this.session = session
    return session
  }

  private async send(url: string, json: string | null, endpoint: Endpoint, s: Session | null, signal?: AbortSignal): Promise<string> {
    const key = this.apiKey()?.trim()
    if (!key) throw ProviderError.service(NAME, 'add your API key in Settings first.')
    // Printable ASCII only, as a header value must be.
    if (!/^[!-~]+$/.test(key)) throw ProviderError.credentialRejected(NAME)
    await this.spaced(
      () => this.lastRequest,
      (t) => (this.lastRequest = t),
      this.o.spacingMs,
    )
    const headers: Record<string, string> = { 'Api-Key': key, 'User-Agent': this.o.userAgent, Accept: 'application/json' }
    if (json != null) headers['Content-Type'] = 'application/json'
    if (s != null) headers.Authorization = `Bearer ${s.token}`
    const reply = await request(url, json == null ? 'GET' : 'POST', headers, json, signal)
    if (reply.code >= 200 && reply.code <= 299) return reply.body
    if (reply.code === 401 && endpoint === 'Login') throw new LoginRejected()
    if (reply.code === 401 && endpoint === 'Download' && s == null) {
      throw ProviderError.service(NAME, 'sign in (Settings › Subtitles) to download subtitles.')
    }
    if (reply.code === 401 && s != null) {
      this.session = null
      throw ProviderError.service(NAME, 'the session expired. Try again.')
    }
    if (reply.code === 401 || reply.code === 403) throw ProviderError.credentialRejected(NAME)
    if (reply.code === 406 && endpoint === 'Download') {
      let reset: string | null = null
      try {
        reset = text(get(JSON.parse(reply.body), 'reset_time_utc'))
      } catch {
        reset = null
      }
      throw ProviderError.service(NAME, "today's download allowance is used up" + (reset != null ? `. It resets at ${reset} UTC.` : '.'))
    }
    if (reply.code === 429) throw ProviderError.rateLimited(NAME)
    throw ProviderError.service(NAME, `error ${reply.code}`)
  }

  private validLink(value: string | null): string {
    let url: URL
    try {
      url = new URL(value ?? '')
    } catch {
      throw ProviderError.malformed(NAME)
    }
    const plain = !url.username && !url.password
    const https = url.protocol === 'https:'
    if (!plain || (url.protocol !== 'http:' && !https) || https !== this.o.linkHttps || url.hostname !== this.o.linkHost) {
      throw ProviderError.malformed(NAME)
    }
    return url.href
  }
}

/**
 * One request with the shared HTTP rules (data/http.ts `execute`: 20 s, no
 * redirects, 4 MiB), for a JSON body, which `execute` doesn't send.
 */
async function request(
  url: string,
  method: 'GET' | 'POST',
  headers: Record<string, string>,
  body: string | null,
  signal?: AbortSignal,
): Promise<{ code: number; body: string }> {
  const timeout = AbortSignal.timeout(20_000)
  const both = signal ? AbortSignal.any([signal, timeout]) : timeout
  let response: Response
  try {
    response = await net.fetch(url, { method, headers, body: body ?? undefined, signal: both, redirect: 'manual', credentials: 'omit' })
  } catch (e) {
    if (signal?.aborted) throw e
    throw ProviderError.network()
  }
  if (response.type === 'opaqueredirect' || (response.status >= 300 && response.status < 400)) {
    throw ProviderError.service(NAME, 'redirected')
  }
  const declared = Number(response.headers.get('content-length'))
  if (Number.isFinite(declared) && declared > 4 * MB) throw ProviderError.tooLarge(NAME)
  let bytes: ArrayBuffer
  try {
    bytes = await response.arrayBuffer()
  } catch (e) {
    if (signal?.aborted) throw e
    throw ProviderError.network()
  }
  if (bytes.byteLength > 4 * MB) throw ProviderError.tooLarge(NAME)
  return { code: response.status, body: new TextDecoder().decode(bytes) }
}

function parse(body: string): Json {
  try {
    return JSON.parse(body)
  } catch {
    throw ProviderError.malformed(NAME)
  }
}

/** Accepts `host`, `https://host` or `https://host/`, only for the two API hosts. */
export function allowedApiHost(raw: string): string | null {
  let host = raw.trim()
  if (host.startsWith('https://')) host = host.slice('https://'.length)
  host = host.replace(/\/+$/, '')
  return host === API_HOST || host === VIP_HOST ? host : null
}

/** Kotlin's `\s`: ASCII whitespace only. */
const SPACE = /[ \t\n\x0B\f\r]+/

/**
 * Parameters sorted by name, lowercase, defaults left out and languages
 * sorted, so the service does not redirect the request.
 */
export function canonicalQuery(query: SubtitleQuery): string {
  const params: [string, string][] = []
  if (query.imdb != null) {
    if (query.season != null && query.episode != null) {
      params.push(['episode_number', String(query.episode)])
      params.push(['parent_imdb_id', String(query.imdb)])
      params.push(['season_number', String(query.season)])
    } else {
      params.push(['imdb_id', String(query.imdb)])
    }
  }
  const words = (query.text ?? '').split(SPACE).filter((w) => w.length > 0)
  const text = words.length ? words.join(' ').toLowerCase() : null
  if (query.imdb == null && text == null && query.movieHash == null) throw ProviderError.service(NAME, 'nothing to search for.')
  if (text != null) params.push(['query', text])
  const languages = [
    ...new Set((query.languages ?? []).map((l) => l.trim().toLowerCase()).filter((l) => l.length >= 2 && l.length <= 8 && /^[a-z-]+$/.test(l))),
  ].sort()
  if (languages.length) params.push(['languages', languages.join(',')])
  if (query.movieHash != null) params.push(['moviehash', query.movieHash.toString(16).padStart(16, '0')])
  return params
    .sort(([a], [b]) => (a < b ? -1 : a > b ? 1 : 0))
    .map(([name, value]) => `${name}=${name === 'languages' ? value : encode(value)}`)
    .join('&')
}

function encode(value: string): string {
  let out = ''
  for (const b of new TextEncoder().encode(value)) {
    const c = String.fromCharCode(b)
    if ((b >= 0x61 && b <= 0x7a) || (b >= 0x30 && b <= 0x39) || c === '-' || c === '_' || c === '.' || c === '~') out += c
    else if (c === ' ') out += '+'
    else out += '%' + b.toString(16).toUpperCase().padStart(2, '0')
  }
  return out
}

const LETTERS_OR_DIGITS = /^[\p{L}\p{Nd}]{1,5}$/u

function extension(name: string | null): string | null {
  if (name == null) return null
  const dot = name.lastIndexOf('.')
  if (dot < 0) return null
  const ext = name.slice(dot + 1).toLowerCase()
  return LETTERS_OR_DIGITS.test(ext) ? ext : null
}

export function parseResults(value: Json): Subtitle[] {
  const items = arr(get(value, 'data'))
  if (!items) throw ProviderError.malformed(NAME)
  const results: Subtitle[] = []
  for (const item of items.slice(0, MAX_ITEMS)) {
    const a = get(item, 'attributes')
    if (a === undefined) continue
    const language = text(get(a, 'language'))?.toLowerCase()
    if (language == null || language.length > 16) continue
    const flag = (key: string) => bool(get(a, key)) ?? false
    const release = (str(get(a, 'release')) ?? '').slice(0, 512)
    const downloads = Math.max(0, long(get(a, 'download_count')) ?? 0)
    const fmt = text(get(a, 'format'))?.toLowerCase()
    const format = fmt != null && LETTERS_OR_DIGITS.test(fmt) ? fmt : null
    const files = arr(get(a, 'files'))
    if (!files) continue
    for (const file of files.slice(0, MAX_FILES_PER_ITEM)) {
      const id = long(get(file, 'file_id'))
      if (id == null || id <= 0) continue
      const n = text(get(file, 'file_name'))
      const fileName = n != null && n.length <= 512 ? n : null
      results.push({
        fileId: id,
        language,
        release,
        fileName,
        downloadCount: downloads,
        hearingImpaired: flag('hearing_impaired'),
        foreignPartsOnly: flag('foreign_parts_only'),
        aiTranslated: flag('ai_translated'),
        machineTranslated: flag('machine_translated'),
        fromTrusted: flag('from_trusted'),
        moviehashMatch: flag('moviehash_match'),
        format: extension(fileName) ?? format,
      })
    }
  }
  if (results.length === 0 && items.length > 0) throw ProviderError.malformed(NAME)
  return results
}
