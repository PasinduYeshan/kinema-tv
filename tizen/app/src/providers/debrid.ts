// Port of android/.../providers/Debrid.kt (the Real-Debrid and AllDebrid clients
// and the cache), plus sign-in on the TV itself (Tizen only: Android pastes the
// key from a phone): AllDebrid by PIN, Real-Debrid by device code.
import { arr, bool, checkStatus, execute, get, idString, long, obj, parseJson, ProviderError, str, text, type Json } from '../data/http'
import { infoHash } from '../rules/sources'

/** One file in a debrid job. Identity across preparations is hash + path + size. */
export interface DebridFile {
  id: string
  path: string
  size: number
}

export interface Prepared {
  service: string
  hash: string
  jobId: string
  files: DebridFile[]
}

/**
 * A debrid service. The resolved URL is a bearer capability for the user's
 * account: it goes only to the player, and is never logged or stored.
 */
export interface DebridClient {
  readonly name: string
  check(): Promise<void>
  /** Adds the magnet and waits until its file list is known. Never selects a file. */
  prepare(hash: string, signal?: AbortSignal): Promise<Prepared>
  resolve(prepared: Prepared, file: DebridFile, signal?: AbortSignal): Promise<string>
  /** Info hashes (lower case) of torrents already in the account and ready. Read-only. */
  ready(signal?: AbortSignal): Promise<Set<string>>
}

const POLLS = 30
/** The most account torrents read for the In your account label. */
const ACCOUNT_ROWS = 5000
const JOB_ID = /^[A-Za-z0-9_-]{1,64}$/

export type Wait = (ms: number, signal?: AbortSignal) => Promise<void>

export const wait: Wait = (ms, signal) =>
  new Promise((resolve, reject) => {
    if (signal?.aborted) return reject(signal.reason)
    const t = setTimeout(resolve, ms)
    signal?.addEventListener('abort', () => (clearTimeout(t), reject(signal.reason)), { once: true })
  })

const magnet = (hash: string) => `magnet:?xt=urn:btih:${hash.toLowerCase()}`

/** HTTPS, with a host, no user info and no fragment. */
function mediaUrl(value: string | null, service: string): string {
  let url: URL
  try {
    url = new URL(value ?? '')
  } catch {
    throw ProviderError.malformed(service)
  }
  if (url.protocol !== 'https:' || !url.hostname || url.username || url.password || value!.includes('#')) {
    throw ProviderError.malformed(service)
  }
  return value!
}

const RD_FAILED = new Set(['magnet_error', 'error', 'virus', 'dead'])
const RD_READY = new Set(['waiting_files_selection', 'queued', 'downloading', 'downloaded', 'compressing', 'uploading'])

export class RealDebrid implements DebridClient {
  readonly name = 'Real-Debrid'

  constructor(
    private readonly token: () => string | null,
    private readonly base = 'https://api.real-debrid.com/rest/1.0/',
    private readonly pause: Wait = wait,
  ) {}

  /** The body as text; empty for a 204. */
  private async send(path: string, form?: Record<string, string>, signal?: AbortSignal): Promise<string> {
    // Printable ASCII only, as a header value must be.
    const t = this.token()?.trim()
    if (!t || !/^[!-~]+$/.test(t)) throw ProviderError.credentialRejected(this.name)
    const reply = await execute(this.base + path, {
      service: this.name,
      headers: { Authorization: `Bearer ${t}` },
      form,
      method: form ? 'POST' : 'GET',
      signal,
    })
    if (reply.code === 401 || reply.code === 403) throw ProviderError.credentialRejected(this.name)
    if (reply.code === 429) throw ProviderError.rateLimited(this.name)
    if (reply.code < 200 || reply.code > 299) throw ProviderError.service(this.name, `error ${reply.code}`)
    return new TextDecoder().decode(reply.body)
  }

  private parse(body: string): Json {
    try {
      return JSON.parse(body)
    } catch {
      throw ProviderError.malformed(this.name)
    }
  }

  async check(): Promise<void> {
    const user = this.parse(await this.send('user'))
    if ((long(get(user, 'id')) ?? 0) <= 0 || text(get(user, 'username')) == null) throw ProviderError.malformed(this.name)
  }

  async ready(signal?: AbortSignal): Promise<Set<string>> {
    // 204 when the account has no torrents.
    const body = await this.send(`torrents?limit=${ACCOUNT_ROWS}&page=1`, undefined, signal)
    if (!body.trim()) return new Set()
    const rows = arr(this.parse(body))
    if (!rows) throw ProviderError.malformed(this.name)
    const out = new Set<string>()
    for (const r of rows.slice(0, ACCOUNT_ROWS)) {
      if (text(get(r, 'status')) !== 'downloaded') continue
      const h = str(get(r, 'hash'))
      const hash = h && infoHash(h)
      if (hash) out.add(hash)
    }
    return out
  }

  private files(info: Json): DebridFile[] {
    const rows = arr(get(info, 'files'))
    if (!rows) throw ProviderError.malformed(this.name)
    if (rows.length > 4096) throw ProviderError.tooLarge(this.name)
    const files = rows.map((r): DebridFile => {
      const id = idString(get(r, 'id'))
      if (id == null || !/^[+-]?\d{1,18}$/.test(id) || Number(id) <= 0) throw ProviderError.malformed(this.name)
      const path = str(get(r, 'path'))
      if (!path || path.length > 4096) throw ProviderError.malformed(this.name)
      const size = long(get(r, 'bytes'))
      if (size == null) throw ProviderError.malformed(this.name)
      return { id, path, size }
    })
    if (!files.length || new Set(files.map((f) => f.id)).size !== files.length) throw ProviderError.malformed(this.name)
    return files
  }

  async prepare(hash: string, signal?: AbortSignal): Promise<Prepared> {
    const added = this.parse(await this.send('torrents/addMagnet', { magnet: magnet(hash) }, signal))
    // The job ID goes into request paths, so only a plain ID is accepted.
    const job = idString(get(added, 'id'))
    if (job == null || !JOB_ID.test(job)) throw ProviderError.malformed(this.name)
    for (let attempt = 0; attempt < POLLS; attempt++) {
      const info = this.parse(await this.send(`torrents/info/${job}`, undefined, signal))
      const status = text(get(info, 'status'))
      if (status != null && RD_FAILED.has(status)) throw ProviderError.service(this.name, 'this torrent failed')
      if (status === 'magnet_conversion') {
        if (attempt < POLLS - 1) await this.pause(1000, signal)
      } else if (status != null && RD_READY.has(status)) {
        return { service: this.name, hash, jobId: job, files: this.files(info) }
      } else throw ProviderError.malformed(this.name)
    }
    throw ProviderError.service(this.name, 'still converting the magnet; try again shortly')
  }

  async resolve(prepared: Prepared, file: DebridFile, signal?: AbortSignal): Promise<string> {
    let selected = false
    for (let attempt = 0; attempt < POLLS; attempt++) {
      const info = this.parse(await this.send(`torrents/info/${prepared.jobId}`, undefined, signal))
      const status = text(get(info, 'status'))
      if (status != null && RD_FAILED.has(status)) throw ProviderError.service(this.name, 'this torrent failed')
      if (status === 'waiting_files_selection' && !selected) {
        if (!this.files(info).some((f) => f.id === file.id && f.path === file.path && f.size === file.size)) {
          throw ProviderError.fileNotFound(this.name)
        }
        await this.send(`torrents/selectFiles/${prepared.jobId}`, { files: file.id }, signal)
        selected = true
      } else if (status === 'downloaded') {
        const rows = arr(get(info, 'files'))
        if (!rows) throw ProviderError.malformed(this.name)
        const chosen = rows.filter((r) => long(get(r, 'selected')) === 1)
        const links = arr(get(info, 'links'))
        if (!links || chosen.length !== links.length) throw ProviderError.malformed(this.name)
        // Links pair with selected files by position, never by file ID.
        const at = chosen.findIndex((r) => idString(get(r, 'id')) === file.id)
        if (at < 0) throw ProviderError.fileNotFound(this.name)
        const row = chosen[at]
        if (str(get(row, 'path')) !== file.path || long(get(row, 'bytes')) !== file.size) throw ProviderError.fileNotFound(this.name)
        const link = text(links[at])
        if (link == null) throw ProviderError.malformed(this.name)
        const unlocked = this.parse(await this.send('unrestrict/link', { link }, signal))
        const size = long(get(unlocked, 'filesize'))
        if (size != null && size !== file.size) throw ProviderError.malformed(this.name)
        return mediaUrl(text(get(unlocked, 'download')), this.name)
      }
      if (attempt < POLLS - 1) await this.pause(1000, signal)
    }
    throw ProviderError.service(this.name, "the file isn't ready yet; try again shortly")
  }
}

export class AllDebrid implements DebridClient {
  readonly name = 'AllDebrid'

  constructor(
    private readonly token: () => string | null,
    private readonly base = 'https://api.alldebrid.com/',
    private readonly pause: Wait = wait,
  ) {}

  private async send(path: string, form?: Record<string, string | string[]>, signal?: AbortSignal): Promise<Json> {
    // Printable ASCII only, as a header value must be.
    const t = this.token()?.trim()
    if (!t || !/^[!-~]+$/.test(t)) throw ProviderError.credentialRejected(this.name)
    const reply = await execute(this.base + path, {
      service: this.name,
      headers: { Authorization: `Bearer ${t}` },
      form,
      method: form ? 'POST' : 'GET',
      signal,
    })
    if (reply.code === 401 || reply.code === 403) throw ProviderError.credentialRejected(this.name)
    if (reply.code === 429) throw ProviderError.rateLimited(this.name)
    if (reply.code < 200 || reply.code > 299) throw ProviderError.service(this.name, `error ${reply.code}`)
    return envelope(parseJson(reply.body, this.name), this.name)
  }

  async check(): Promise<void> {
    const user = get(await this.send('v4/user'), 'user')
    if (text(get(user, 'username')) == null || bool(get(user, 'isPremium')) == null) throw ProviderError.malformed(this.name)
  }

  async ready(signal?: AbortSignal): Promise<Set<string>> {
    const magnets = get(await this.send('v4.1/magnet/status', { status: 'ready' }, signal), 'magnets')
    // A list, or an object keyed by magnet ID; none when the account is empty.
    let rows: Json[]
    if (magnets === undefined) rows = []
    else if (obj(magnets)) rows = Object.values(obj(magnets)!)
    else {
      const a = arr(magnets)
      if (!a) throw ProviderError.malformed(this.name)
      rows = a
    }
    const out = new Set<string>()
    for (const r of rows.slice(0, ACCOUNT_ROWS)) {
      if (long(get(r, 'statusCode')) !== 4) continue
      const h = str(get(r, 'hash'))
      const hash = h && infoHash(h)
      if (hash) out.add(hash)
    }
    return out
  }

  private row(magnets: Json, job: string): Json {
    if (get(magnets, 'id') !== undefined) {
      if (idString(get(magnets, 'id')) === job) return magnets
      throw ProviderError.malformed(this.name)
    }
    const rows = arr(magnets)
    if (!rows) throw ProviderError.malformed(this.name)
    if (rows.length > 4096) throw ProviderError.tooLarge(this.name)
    const found = rows.find((r) => idString(get(r, 'id')) === job)
    if (found === undefined) throw ProviderError.malformed(this.name)
    return found
  }

  private async files(job: string, signal?: AbortSignal): Promise<[DebridFile, string][]> {
    const data = await this.send('v4/magnet/files', { 'id[]': job }, signal)
    const nodes = arr(get(this.row(get(data, 'magnets'), job), 'files'))
    if (!nodes) throw ProviderError.malformed(this.name)
    const out: [DebridFile, string][] = []
    const walk = (list: Json[], parent: string, depth: number) => {
      if (depth > 32) throw ProviderError.tooLarge(this.name)
      for (const node of list) {
        const n = str(get(node, 'n'))
        if (!n) throw ProviderError.malformed(this.name)
        const path = parent ? `${parent}/${n}` : n
        if (path.length > 4096) throw ProviderError.tooLarge(this.name)
        const children = get(node, 'e')
        if (children !== undefined) {
          const c = arr(children)
          if (!c) throw ProviderError.malformed(this.name)
          walk(c, path, depth + 1)
        } else {
          const size = long(get(node, 's'))
          const link = text(get(node, 'l'))
          if (size == null || link == null) throw ProviderError.malformed(this.name)
          if (out.length >= 4096) throw ProviderError.tooLarge(this.name)
          // Synthetic local IDs; links never serve as IDs.
          out.push([{ id: String(out.length), path, size }, link])
        }
      }
    }
    walk(nodes, '', 1)
    if (!out.length || new Set(out.map(([f]) => f.path)).size !== out.length) throw ProviderError.malformed(this.name)
    return out
  }

  async prepare(hash: string, signal?: AbortSignal): Promise<Prepared> {
    const data = await this.send('v4/magnet/upload', { 'magnets[]': magnet(hash) }, signal)
    const list = arr(get(data, 'magnets'))
    if (!list || list.length !== 1) throw ProviderError.malformed(this.name)
    const uploaded = list[0]
    if (get(uploaded, 'error') !== undefined) throw ProviderError.service(this.name, "couldn't add this torrent")
    const job = idString(get(uploaded, 'id'))
    if (!job) throw ProviderError.malformed(this.name)
    for (let attempt = 0; attempt < POLLS; attempt++) {
      const status = await this.send('v4.1/magnet/status', { id: job }, signal)
      const code = long(get(this.row(get(status, 'magnets'), job), 'statusCode'))
      if (code === 4) return { service: this.name, hash, jobId: job, files: (await this.files(job, signal)).map(([f]) => f) }
      if (code != null && code >= 0 && code <= 3) {
        if (attempt < POLLS - 1) await this.pause(1000, signal)
      } else if (code != null && code >= 5 && code <= 15) {
        throw ProviderError.service(this.name, 'this torrent failed')
      } else throw ProviderError.malformed(this.name)
    }
    throw ProviderError.service(this.name, 'still preparing this torrent; try again shortly')
  }

  async resolve(prepared: Prepared, file: DebridFile, signal?: AbortSignal): Promise<string> {
    // Matched by path and size, never by the synthetic ID.
    const link = (await this.files(prepared.jobId, signal)).find(([f]) => f.path === file.path && f.size === file.size)?.[1]
    if (!link) throw ProviderError.fileNotFound(this.name)
    const data = await this.send('v4/link/unlock', { link }, signal)
    const size = long(get(data, 'filesize'))
    if (size != null && size !== file.size) throw ProviderError.malformed(this.name)
    const direct = text(get(data, 'link'))
    if (direct) return mediaUrl(direct, this.name)
    const delayed = idString(get(data, 'delayed'))
    if (!delayed) throw ProviderError.malformed(this.name)
    for (let i = 0; i < POLLS; i++) {
      await this.pause(5000, signal)
      const d = await this.send('v4/link/delayed', { id: delayed }, signal)
      const status = long(get(d, 'status'))
      if (status === 1) continue
      if (status === 2) return mediaUrl(text(get(d, 'link')), this.name)
      if (status === 3) throw ProviderError.service(this.name, "couldn't generate the link")
      throw ProviderError.malformed(this.name)
    }
    throw ProviderError.service(this.name, "the link isn't ready yet; try again shortly")
  }
}

function envelope(root: Json, service: string): Json {
  const status = str(get(root, 'status'))
  if (status === 'success') {
    const data = get(root, 'data')
    if (data === undefined) throw ProviderError.malformed(service)
    return data
  }
  if (status === 'error') {
    const code = str(get(get(root, 'error'), 'code'))
    if (!code) throw ProviderError.malformed(service)
    if (code.startsWith('AUTH_')) throw ProviderError.credentialRejected(service)
    throw new PinError(code, service)
  }
  throw ProviderError.malformed(service)
}

/** An AllDebrid error code other than AUTH_*; a ProviderError of kind Service. */
export class PinError extends ProviderError {
  constructor(
    readonly code: string,
    service: string,
  ) {
    super('Service', `${service}: request failed (${code})`)
  }
}

// ---- Sign-in by PIN (Tizen only) ----

export interface Pin {
  pin: string
  check: string
  /** Seconds the PIN stays valid. */
  expiresIn: number
  /** Where to type the PIN, e.g. https://alldebrid.com/pin/ */
  baseUrl: string
}

export type PinStatus = { activated: false; expiresIn: number } | { activated: true; apikey: string }

/**
 * The PIN flow from docs/provider-protocols.md §6: get a PIN without a key,
 * show it, poll until the user enters it on alldebrid.com.
 */
export class AllDebridPin {
  readonly name = 'AllDebrid'

  constructor(private readonly base = 'https://api.alldebrid.com/') {}

  async get(signal?: AbortSignal): Promise<Pin> {
    const reply = await execute(this.base + 'v4.1/pin/get', { service: this.name, signal })
    checkStatus(reply.code, this.name)
    const data = envelope(parseJson(reply.body, this.name), this.name)
    const pin = text(get(data, 'pin'))
    const check = text(get(data, 'check'))
    const expiresIn = long(get(data, 'expires_in'))
    const baseUrl = text(get(data, 'base_url'))
    if (!pin || !check || expiresIn == null || !baseUrl || !/^[A-Za-z0-9]{1,16}$/.test(pin)) throw ProviderError.malformed(this.name)
    return { pin, check, expiresIn, baseUrl: mediaUrl(baseUrl, this.name) }
  }

  /** One check. Throws PinError with code PIN_EXPIRED or PIN_INVALID when the PIN is no good. */
  async status(pin: Pin, signal?: AbortSignal): Promise<PinStatus> {
    const reply = await execute(this.base + 'v4/pin/check', { service: this.name, form: { pin: pin.pin, check: pin.check }, signal })
    // Errors come in the envelope; read it before the HTTP status.
    let root: Json
    try {
      root = parseJson(reply.body, this.name)
    } catch (e) {
      checkStatus(reply.code, this.name)
      throw e
    }
    const data = envelope(root, this.name)
    checkStatus(reply.code, this.name)
    const activated = bool(get(data, 'activated'))
    if (activated === true) {
      const apikey = text(get(data, 'apikey'))
      if (!apikey || !/^[!-~]+$/.test(apikey)) throw ProviderError.malformed(this.name)
      return { activated: true, apikey }
    }
    if (activated === false) return { activated: false, expiresIn: long(get(data, 'expires_in')) ?? 0 }
    throw ProviderError.malformed(this.name)
  }
}

/** True for an error that means the PIN can't be used any more. */
export const pinGone = (e: unknown): boolean => e instanceof PinError && (e.code === 'PIN_EXPIRED' || e.code === 'PIN_INVALID')

// ---- Real-Debrid sign-in by device code (Tizen only) ----

/** Real-Debrid's client ID for open-source apps (api.real-debrid.com, "Workflow for opensource apps"). */
export const RD_OPEN_SOURCE_CLIENT_ID = 'X245A4XAIBGVM'
const RD_DEVICE_GRANT = 'http://oauth.net/grant_type/device/1.0'
const PRINTABLE = /^[!-~]{1,512}$/

export interface DeviceCode {
  /** Secret to the app: sent back while polling and for the token. */
  deviceCode: string
  /** What the user types at [verificationUrl]. */
  userCode: string
  /** Seconds between polls the service asks for. */
  interval: number
  /** Seconds the code stays valid. */
  expiresIn: number
  /** Where to type the code, e.g. https://real-debrid.com/device */
  verificationUrl: string
}

/** The app credentials Real-Debrid issues to this user for this sign-in; needed to refresh. */
export interface RdClient {
  clientId: string
  clientSecret: string
}

export type DeviceStatus = { authorized: false } | ({ authorized: true } & RdClient)

export interface RdToken {
  accessToken: string
  refreshToken: string
  /** Seconds the access token stays valid. */
  expiresIn: number
}

/**
 * The OAuth device flow from docs/provider-protocols.md §5.8: get a code
 * without a token, show it, poll until the user approves it on real-debrid.com,
 * then trade it for a token. Nothing here is stored or logged; the caller keeps
 * the client credentials and tokens as secrets.
 */
export class RealDebridDevice {
  readonly name = 'Real-Debrid'

  constructor(
    private readonly base = 'https://api.real-debrid.com/oauth/v2/',
    private readonly clientId = RD_OPEN_SOURCE_CLIENT_ID,
  ) {}

  async get(signal?: AbortSignal): Promise<DeviceCode> {
    const query = new URLSearchParams({ client_id: this.clientId, new_credentials: 'yes' })
    const reply = await execute(`${this.base}device/code?${query}`, { service: this.name, signal })
    checkStatus(reply.code, this.name)
    const data = parseJson(reply.body, this.name)
    const deviceCode = text(get(data, 'device_code'))
    const userCode = text(get(data, 'user_code'))
    const expiresIn = long(get(data, 'expires_in'))
    const interval = long(get(data, 'interval')) ?? 5
    const url = text(get(data, 'verification_url'))
    if (!deviceCode || !PRINTABLE.test(deviceCode) || !userCode || !/^[A-Za-z0-9-]{1,16}$/.test(userCode)) {
      throw ProviderError.malformed(this.name)
    }
    if (expiresIn == null || expiresIn <= 0 || interval <= 0 || !url) throw ProviderError.malformed(this.name)
    return { deviceCode, userCode, interval, expiresIn, verificationUrl: mediaUrl(url, this.name) }
  }

  /**
   * One poll. Until the user approves the code the service answers with an
   * error, which reads as not yet authorized; 429 and server errors throw.
   */
  async status(code: DeviceCode, signal?: AbortSignal): Promise<DeviceStatus> {
    const query = new URLSearchParams({ client_id: this.clientId, code: code.deviceCode })
    const reply = await execute(`${this.base}device/credentials?${query}`, { service: this.name, signal })
    if (reply.code === 429) throw ProviderError.rateLimited(this.name)
    if (reply.code >= 400 && reply.code <= 499) return { authorized: false }
    checkStatus(reply.code, this.name)
    const data = parseJson(reply.body, this.name)
    const clientId = text(get(data, 'client_id'))
    const clientSecret = text(get(data, 'client_secret'))
    if (clientId == null && clientSecret == null) return { authorized: false }
    if (!clientId || !clientSecret || !PRINTABLE.test(clientId) || !PRINTABLE.test(clientSecret)) throw ProviderError.malformed(this.name)
    return { authorized: true, clientId, clientSecret }
  }

  /** Trades an approved code for a token. */
  token(client: RdClient, code: DeviceCode, signal?: AbortSignal): Promise<RdToken> {
    return this.grant(client, code.deviceCode, signal)
  }

  /** A new access token from the refresh token; the service documents the same grant type. */
  refresh(client: RdClient, refreshToken: string, signal?: AbortSignal): Promise<RdToken> {
    return this.grant(client, refreshToken, signal)
  }

  private async grant(client: RdClient, code: string, signal?: AbortSignal): Promise<RdToken> {
    const reply = await execute(`${this.base}token`, {
      service: this.name,
      form: { client_id: client.clientId, client_secret: client.clientSecret, code, grant_type: RD_DEVICE_GRANT },
      signal,
    })
    // A bad or used code, or revoked client credentials: sign in again.
    if (reply.code === 400) throw ProviderError.credentialRejected(this.name)
    checkStatus(reply.code, this.name)
    const data = parseJson(reply.body, this.name)
    const accessToken = text(get(data, 'access_token'))
    const refreshToken = text(get(data, 'refresh_token'))
    const expiresIn = long(get(data, 'expires_in'))
    const type = text(get(data, 'token_type'))
    if (!accessToken || !PRINTABLE.test(accessToken) || !refreshToken || !PRINTABLE.test(refreshToken)) {
      throw ProviderError.malformed(this.name)
    }
    if (expiresIn == null || expiresIn <= 0 || (type != null && type.toLowerCase() !== 'bearer')) throw ProviderError.malformed(this.name)
    return { accessToken, refreshToken, expiresIn }
  }
}

// ---- Memory-only validity cache (never on disk) ----

interface Entry<T> {
  value: T
  deadline: number
  used: number
}

/** Cleared whenever a debrid key changes or is rejected, by moving to a new scope. */
export class DebridCache {
  private scopeId = 0
  private readonly jobs = new Map<string, Entry<Prepared>>()
  private readonly urls = new Map<string, Entry<string>>()
  private readonly readySets = new Map<string, Entry<Set<string>>>()

  constructor(private readonly now: () => number = Date.now) {}

  scope(): number {
    return this.scopeId
  }

  reset(): void {
    this.scopeId++
    this.jobs.clear()
    this.urls.clear()
    this.readySets.clear()
  }

  private fileKey = (service: string, hash: string, file: DebridFile) => `${service}|${hash}|${file.path}|${file.size}`

  private read<T>(map: Map<string, Entry<T>>, key: string, at: number, touch = true): T | null {
    if (at !== this.scopeId) return null
    const e = map.get(key)
    if (!e || e.deadline <= this.now()) return null
    if (touch) e.used = this.now()
    return e.value
  }

  job = (service: string, hash: string, at: number) => this.read(this.jobs, `${service}|${hash}`, at)
  putJob(p: Prepared, at: number): void {
    if (at === this.scopeId) this.put(this.jobs, `${p.service}|${p.hash}`, p, 5 * 60_000, 32)
  }

  url = (service: string, hash: string, file: DebridFile, at: number) => this.read(this.urls, this.fileKey(service, hash, file), at)
  putUrl(service: string, hash: string, file: DebridFile, url: string, at: number): void {
    if (at === this.scopeId) this.put(this.urls, this.fileKey(service, hash, file), url, 4 * 60_000, 64)
  }

  /** The account's ready torrents, read again after two minutes. */
  ready = (service: string, at: number) => this.read(this.readySets, service, at, false)
  putReady(service: string, hashes: Set<string>, at: number): void {
    if (at === this.scopeId) this.put(this.readySets, service, hashes, 2 * 60_000, 4)
  }

  forget(service: string, hash: string): void {
    this.jobs.delete(`${service}|${hash}`)
    for (const k of [...this.urls.keys()]) if (k.startsWith(`${service}|${hash}|`)) this.urls.delete(k)
  }

  private put<T>(map: Map<string, Entry<T>>, key: string, value: T, ttl: number, max: number): void {
    const t = this.now()
    for (const [k, e] of [...map]) if (e.deadline <= t) map.delete(k)
    while (map.size >= max) {
      let oldest: string | null = null
      let used = Infinity
      for (const [k, e] of map) if (e.used < used) (used = e.used), (oldest = k)
      map.delete(oldest!)
    }
    map.set(key, { value, deadline: t + ttl, used: t })
  }
}
