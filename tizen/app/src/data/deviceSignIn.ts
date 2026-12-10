// Real-Debrid sign-in by device code (Tizen only): get a code, show it, check
// every few seconds until it is approved on real-debrid.com, then get a token.
// Kept apart from the screen so it can be tested. Mirrors pinSignIn.ts.
import { ProviderError } from './http'
import type { DeviceCode, RdClient, RdToken, RealDebridDevice } from '../providers/debrid'

/** The shortest wait between checks; longer if the service asks for it. */
export const POLL_MS = 5_000
const MAX_POLL_MS = 60_000

/** How long to wait between checks for [code]. */
export const pollMs = (code: DeviceCode): number => Math.min(MAX_POLL_MS, Math.max(POLL_MS, code.interval * 1000))

export type DeviceState =
  | { step: 'loading' }
  | { step: 'showing'; code: DeviceCode; left: number }
  | { step: 'expired' }
  | { step: 'error'; message: string }
  | { step: 'done' }

/** Everything the caller stores (as secrets) to use and later refresh the token. */
export type DeviceSignIn = RdClient & RdToken

/**
 * Runs one sign-in. [onState] hears every change; [onSignedIn] gets the client
 * credentials and tokens once the code is approved. The returned function stops
 * it (leaving the screen, Cancel).
 */
export function startDeviceSignIn(
  client: Pick<RealDebridDevice, 'get' | 'status' | 'token'>,
  onState: (s: DeviceState) => void,
  onSignedIn: (s: DeviceSignIn) => void,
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
  const end = (s: DeviceState) => {
    stop()
    onState(s)
  }
  onState({ step: 'loading' })
  client
    .get(abort.signal)
    .then((code) => {
      if (abort.signal.aborted) return
      const endsAt = now() + code.expiresIn * 1000
      const left = () => Math.max(0, Math.round((endsAt - now()) / 1000))
      const every = pollMs(code)
      onState({ step: 'showing', code, left: left() })
      ticker = setInterval(() => {
        const l = left()
        if (l <= 0) end({ step: 'expired' })
        else onState({ step: 'showing', code, left: l })
      }, 1000)
      // Kept once approved, so a failed token request is tried again without asking twice.
      let approved: RdClient | null = null
      const poll = async () => {
        try {
          if (!approved) {
            const status = await client.status(code, abort.signal)
            if (abort.signal.aborted) return
            if (status.authorized) approved = { clientId: status.clientId, clientSecret: status.clientSecret }
          }
          if (approved) {
            const token = await client.token(approved, code, abort.signal)
            if (abort.signal.aborted) return
            end({ step: 'done' })
            onSignedIn({ ...approved, ...token })
            return
          }
        } catch (e) {
          if (abort.signal.aborted) return
          // The approved code was refused: this sign-in can't finish.
          if (e instanceof ProviderError && e.kind === 'CredentialRejected') return end({ step: 'error', message: e.message })
          // Any other failure is tried again at the next check while the code is still good.
        }
        timer = setTimeout(poll, every)
      }
      timer = setTimeout(poll, every)
    })
    .catch((e: unknown) => {
      if (!abort.signal.aborted) end({ step: 'error', message: e instanceof Error ? e.message : "Couldn't get a code." })
    })
  return stop
}
