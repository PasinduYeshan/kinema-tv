// A fake fetch like test/support/fakeFetch.ts, closer to MockWebServer: replies
// may be routed by path (for parallel requests), may be empty (204) or binary,
// and every request is recorded with its parsed URL.
import { net } from '../../src/data/http'

export interface Recorded {
  url: URL
  method: string
  headers: Record<string, string>
  body: string | null
}

type Body = string | object | Uint8Array | null

interface Canned {
  code: number
  body: Body
  headers: Record<string, string>
}

const NO_BODY = new Set([101, 204, 205, 304])

function toResponse(c: Canned): Response {
  if (NO_BODY.has(c.code)) return new Response(null, { status: c.code, headers: c.headers })
  const body =
    c.body == null ? '' : typeof c.body === 'string' ? c.body : c.body instanceof Uint8Array ? new Uint8Array(c.body) : JSON.stringify(c.body)
  return new Response(body, { status: c.code, headers: c.headers })
}

export function fakeServer() {
  const queue: Canned[] = []
  const requests: Recorded[] = []
  let route: ((r: Recorded) => Canned | null) | null = null
  net.fetch = async (input, init) => {
    const r: Recorded = {
      url: new URL(String(input)),
      method: init?.method ?? 'GET',
      headers: { ...(init?.headers as Record<string, string>) },
      body: typeof init?.body === 'string' ? init.body : null,
    }
    requests.push(r)
    const c = route?.(r) ?? queue.shift()
    if (!c) throw new Error('no reply queued for ' + r.url.pathname)
    return toResponse(c)
  }
  return {
    requests,
    /** Queues a reply, answered in order. */
    reply: (code: number, body: Body = '', headers: Record<string, string> = {}) => void queue.push({ code, body, headers }),
    /** Answers every request by its path from now on; null falls back to the queue. */
    dispatch: (byPath: (path: string, r: Recorded) => Body | undefined) => {
      route = (r) => {
        const body = byPath(r.url.pathname, r)
        return body === undefined ? null : { code: 200, body, headers: {} }
      }
    },
    get requestCount() {
      return requests.length
    },
    /** The next recorded request, like MockWebServer.takeRequest. */
    take: (() => {
      let at = 0
      return () => {
        const r = requests[at++]
        if (!r) throw new Error('no request')
        return r
      }
    })(),
  }
}
