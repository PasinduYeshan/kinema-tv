// Built in only with VITE_LOG=<url> (e.g. VITE_LOG=http://<this-mac-ip>:8765 npm run tv):
// sends player events to a listener on the Mac, since the TV has no console we can reach.
// Ordinary builds compile this to nothing.
const URL_ = import.meta.env.VITE_LOG as string | undefined
const t0 = Date.now()
let queue: string[] = []

export const logging = !!URL_

/** Queues one line; lines go out in a batch twice a second. */
export function dlog(msg: string, data?: unknown): void {
  if (!URL_) return
  queue.push(`${((Date.now() - t0) / 1000).toFixed(2)}s ${msg}${data === undefined ? '' : ' ' + safe(data)}`)
}

function safe(v: unknown): string {
  try {
    return typeof v === 'string' ? v : JSON.stringify(v)
  } catch {
    return String(v)
  }
}

if (URL_) {
  const flush = () => {
    if (!queue.length) return
    const body = queue.join('\n')
    queue = []
    fetch(URL_, { method: 'POST', body }).catch(() => undefined)
  }
  window.setInterval(flush, 500)
  // A blocked page shows as a late tick: anything over 300 ms late is logged.
  let last = Date.now()
  window.setInterval(() => {
    const now = Date.now()
    if (now - last > 1300) dlog('LAG', `${now - last - 1000} ms late`)
    last = now
  }, 1000)
  window.addEventListener('error', (e) => dlog('ERROR', `${e.message} @ ${e.filename}:${e.lineno}`))
  window.addEventListener('unhandledrejection', (e) => dlog('REJECTION', String((e as PromiseRejectionEvent).reason)))
  dlog('app start', navigator.userAgent)
}
