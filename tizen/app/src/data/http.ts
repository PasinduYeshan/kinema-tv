// Port of android/.../data/Http.kt and JsonAccess.kt: shared HTTP rules (bounded
// time, capped bodies, no redirects for clients that send a key) and null-safe
// JSON readers. Messages are safe to show: no URLs, keys or bodies.

import { APP_NAME } from '../app'

export type ProviderErrorKind =
  | 'Network'
  | 'CredentialRejected'
  | 'RateLimited'
  | 'Service'
  | 'Malformed'
  | 'TooLarge'
  | 'FileNotFound'

export class ProviderError extends Error {
  constructor(
    readonly kind: ProviderErrorKind,
    message: string,
  ) {
    super(message)
    this.name = 'ProviderError'
  }

  static network = () => new ProviderError('Network', "Couldn't reach the service. Check the connection and try again.")
  static credentialRejected = (service: string) =>
    new ProviderError('CredentialRejected', `${service} rejected the API token. Update it in Settings.`)
  static rateLimited = (service: string) => new ProviderError('RateLimited', `${service} is busy. Try again in a minute.`)
  static service = (service: string, detail: string) => new ProviderError('Service', `${service}: ${detail}`)
  static malformed = (service: string) => new ProviderError('Malformed', `${service} sent a response ${APP_NAME} can't read.`)
  static tooLarge = (service: string) => new ProviderError('TooLarge', `${service} sent too much data.`)
  /** The prepared job can't serve this file (any more); prepare again. */
  static fileNotFound = (service: string) => new ProviderError('FileNotFound', `${service} no longer has this file. Try again.`)
}

/** Replaced in tests. */
export const net: { fetch: typeof fetch } = { fetch: (input, init) => globalThis.fetch(input, init) }

export const MB = 1024 * 1024

export interface RequestOptions {
  service: string
  method?: 'GET' | 'POST'
  headers?: Record<string, string>
  /** Sent as application/x-www-form-urlencoded. */
  form?: Record<string, string | string[]>
  maxBytes?: number
  timeoutMs?: number
  /**
   * Follow redirects, but only to these HTTPS hosts (Cinemeta). Without it a
   * redirect is refused, so a key in a header can never follow one.
   */
  followTo?: string[]
  signal?: AbortSignal
}

export interface Reply {
  code: number
  body: Uint8Array
}

function formBody(form: Record<string, string | string[]>): string {
  const p = new URLSearchParams()
  for (const [k, v] of Object.entries(form)) for (const one of Array.isArray(v) ? v : [v]) p.append(k, one)
  return p.toString()
}

async function readCapped(response: Response, max: number, service: string): Promise<Uint8Array> {
  const declared = Number(response.headers.get('content-length'))
  if (Number.isFinite(declared) && declared > max) throw ProviderError.tooLarge(service)
  if (!response.body) return new Uint8Array(await response.arrayBuffer())
  const reader = response.body.getReader()
  const chunks: Uint8Array[] = []
  let size = 0
  for (;;) {
    const { done, value } = await reader.read()
    if (done) break
    size += value.byteLength
    if (size > max) {
      await reader.cancel().catch(() => undefined)
      throw ProviderError.tooLarge(service)
    }
    chunks.push(value)
  }
  const out = new Uint8Array(size)
  let at = 0
  for (const c of chunks) {
    out.set(c, at)
    at += c.byteLength
  }
  return out
}

/** Sends a request and reads the whole body, at most [maxBytes]. */
export async function execute(url: string, o: RequestOptions): Promise<Reply> {
  const timeout = AbortSignal.timeout(o.timeoutMs ?? 20_000)
  const signal = o.signal ? AbortSignal.any([o.signal, timeout]) : timeout
  const headers: Record<string, string> = { Accept: 'application/json', ...o.headers }
  let body: string | undefined
  if (o.form) {
    body = formBody(o.form)
    headers['Content-Type'] = 'application/x-www-form-urlencoded'
  }
  let response: Response
  try {
    response = await net.fetch(url, {
      method: o.method ?? (o.form ? 'POST' : 'GET'),
      headers,
      body,
      signal,
      redirect: o.followTo ? 'follow' : 'manual',
      credentials: 'omit',
    })
  } catch (e) {
    if (o.signal?.aborted) throw e
    throw ProviderError.network()
  }
  if (response.type === 'opaqueredirect' || (response.status >= 300 && response.status < 400)) {
    throw ProviderError.service(o.service, 'redirected')
  }
  if (o.followTo && response.url) {
    const final = new URL(response.url)
    if (final.protocol !== 'https:' || !o.followTo.includes(final.hostname)) throw ProviderError.network()
  }
  try {
    return { code: response.status, body: await readCapped(response, o.maxBytes ?? 4 * MB, o.service) }
  } catch (e) {
    if (e instanceof ProviderError) throw e
    if (o.signal?.aborted) throw e
    throw ProviderError.network()
  }
}

export function checkStatus(code: number, service: string): void {
  if (code >= 200 && code <= 299) return
  if (code === 401 || code === 403) throw ProviderError.credentialRejected(service)
  if (code === 429) throw ProviderError.rateLimited(service)
  if (code === 404) throw ProviderError.service(service, 'not found')
  throw ProviderError.service(service, `error ${code}`)
}

/** A JSON body from a 2xx reply, as [execute] reads it. */
export async function getJson(url: string, o: RequestOptions): Promise<unknown> {
  const reply = await execute(url, o)
  checkStatus(reply.code, o.service)
  return parseJson(reply.body, o.service)
}

export function parseJson(body: Uint8Array, service: string): unknown {
  try {
    return JSON.parse(new TextDecoder().decode(body))
  } catch {
    throw ProviderError.malformed(service)
  }
}

// ---- Null-safe JSON readers: a wrong type reads as absent. ----

export type Json = unknown

export const obj = (j: Json): Record<string, Json> | null =>
  j != null && typeof j === 'object' && !Array.isArray(j) ? (j as Record<string, Json>) : null
export const arr = (j: Json): Json[] | null => (Array.isArray(j) ? j : null)
/** A field; JSON null reads as absent. */
export const get = (j: Json, key: string): Json => {
  const v = obj(j)?.[key]
  return v === null ? undefined : v
}
export const str = (j: Json): string | null => (typeof j === 'string' ? j : null)
export const text = (j: Json): string | null => {
  const s = str(j)?.trim()
  return s ? s : null
}
export const long = (j: Json): number | null => (typeof j === 'number' && Number.isInteger(j) ? j : null)
export const bool = (j: Json): boolean | null => (typeof j === 'boolean' ? j : null)
/** An ID that may be sent as a string or a number. */
export const idString = (j: Json): string | null => text(j) ?? (long(j) != null ? String(long(j)) : null)
export const strings = (j: Json): string[] => (arr(j) ?? []).map(text).filter((s): s is string => s != null)

/** An image URL with a host and no user info, always HTTPS. */
export function imageUrl(value: string | null | undefined): string | null {
  if (!value || !value.trim() || value.length > 4096) return null
  let url: URL
  try {
    url = new URL(value)
  } catch {
    return null
  }
  const scheme = url.protocol.slice(0, -1).toLowerCase()
  if ((scheme !== 'http' && scheme !== 'https') || !url.hostname || url.username || url.password) return null
  return scheme === 'http' ? 'https' + value.slice(4) : value
}

export const HASH = /^[0-9a-fA-F]{40}$/

/** What went wrong, for the screen: the error's own message, else [fallback]. */
export const errorMessage = (e: unknown, fallback: string): string => (e instanceof Error && e.message ? e.message : fallback)
