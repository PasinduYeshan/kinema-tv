// AllDebrid sign-in by PIN (Tizen only): get a code, show it, check every 5 s
// until it is entered on alldebrid.com. Kept apart from the screen so it can be tested.
import { pinGone, type AllDebridPin, type Pin } from '../providers/debrid'
import { errorMessage } from './http'

export const POLL_MS = 5_000

export type PinState =
  | { step: 'loading' }
  | { step: 'showing'; pin: Pin; left: number }
  | { step: 'expired' }
  | { step: 'error'; message: string }
  | { step: 'done' }

/**
 * Runs one sign-in. [onState] hears every change; [onKey] gets the API key once the
 * code is entered. The returned function stops it (leaving the screen, Cancel).
 */
export function startPinSignIn(
  client: Pick<AllDebridPin, 'get' | 'status'>,
  onState: (s: PinState) => void,
  onKey: (key: string) => void,
  now: () => number = Date.now,
): () => void {
  const abort = new AbortController()
  let timer: ReturnType<typeof setTimeout> | null = null
  let ticker: ReturnType<typeof setInterval> | null = null
  const stop = () => {
    abort.abort()
    if (timer != null) clearTimeout(timer)
    if (ticker != null) clearInterval(ticker)
  }
  const end = (s: PinState) => {
    stop()
    onState(s)
  }
  onState({ step: 'loading' })
  client
    .get(abort.signal)
    .then((pin) => {
      if (abort.signal.aborted) return
      const endsAt = now() + pin.expiresIn * 1000
      const left = () => Math.max(0, Math.round((endsAt - now()) / 1000))
      onState({ step: 'showing', pin, left: left() })
      ticker = setInterval(() => {
        const l = left()
        if (l <= 0) end({ step: 'expired' })
        else onState({ step: 'showing', pin, left: l })
      }, 1000)
      const poll = async () => {
        try {
          const status = await client.status(pin, abort.signal)
          if (abort.signal.aborted) return
          if (status.activated) {
            end({ step: 'done' })
            onKey(status.apikey)
            return
          }
          if (status.expiresIn <= 0) return end({ step: 'expired' })
        } catch (e) {
          if (abort.signal.aborted) return
          if (pinGone(e)) return end({ step: 'expired' })
          // Any other failure is tried again at the next check while the code is still good.
        }
        timer = setTimeout(poll, POLL_MS)
      }
      timer = setTimeout(poll, POLL_MS)
    })
    .catch((e: unknown) => {
      if (!abort.signal.aborted) end({ step: 'error', message: errorMessage(e, "Couldn't get a code.") })
    })
  return stop
}
