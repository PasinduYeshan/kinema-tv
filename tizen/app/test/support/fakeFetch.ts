import { net } from '../../src/data/http'

export interface Sent {
  url: string
  method: string
  headers: Record<string, string>
  body: string | null
}

/** Replaces fetch with a queue of replies; returns the requests sent. */
export function fakeFetch(): { reply: (code: number, body?: unknown, headers?: Record<string, string>) => void; sent: Sent[] } {
  const queue: Response[] = []
  const sent: Sent[] = []
  net.fetch = async (input, init) => {
    sent.push({
      url: String(input),
      method: init?.method ?? 'GET',
      headers: { ...(init?.headers as Record<string, string>) },
      body: typeof init?.body === 'string' ? init.body : null,
    })
    const r = queue.shift()
    if (!r) throw new Error('no reply queued for ' + String(input))
    return r
  }
  return {
    reply: (code, body = '', headers = {}) =>
      queue.push(new Response(typeof body === 'string' ? body : JSON.stringify(body), { status: code, headers })),
    sent,
  }
}
