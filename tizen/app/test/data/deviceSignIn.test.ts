import { ProviderError } from '../../src/data/http'
import type { DeviceCode, DeviceStatus, RdToken } from '../../src/providers/debrid'
import { POLL_MS, pollMs, startDeviceSignIn, type DeviceSignIn, type DeviceState } from '../../src/data/deviceSignIn'

const CODE: DeviceCode = { deviceCode: 'DEV', userCode: 'ABCD1234', interval: 5, expiresIn: 600, verificationUrl: 'https://real-debrid.com/device' }
const TOKEN: RdToken = { accessToken: 'acc', refreshToken: 'ref', expiresIn: 3600 }

function fakeClient(
  statuses: (DeviceStatus | Error)[],
  tokens: (RdToken | Error)[] = [TOKEN],
  get: () => Promise<DeviceCode> = () => Promise.resolve(CODE),
) {
  const calls = { get: 0, status: 0, token: 0 }
  const settle = <T,>(next: T | Error) => (next instanceof Error ? Promise.reject(next) : Promise.resolve(next))
  return {
    calls,
    client: {
      get: () => {
        calls.get++
        return get()
      },
      status: () => {
        calls.status++
        return settle(statuses.shift() ?? { authorized: false as const })
      },
      token: () => {
        calls.token++
        return settle(tokens.shift() ?? TOKEN)
      },
    },
  }
}

describe('Device-code sign-in', () => {
  beforeEach(() => vi.useFakeTimers())
  afterEach(() => vi.useRealTimers())

  const run = (client: ReturnType<typeof fakeClient>['client']) => {
    const states: DeviceState[] = []
    const signedIn: DeviceSignIn[] = []
    const stop = startDeviceSignIn(client, (s) => states.push(s), (s) => signedIn.push(s), () => Date.now())
    return { states, signedIn, stop, last: () => states[states.length - 1]! }
  }

  it('shows the code, then hands over the credentials and tokens once it is approved', async () => {
    const f = fakeClient([{ authorized: false }, { authorized: true, clientId: 'cid', clientSecret: 'sec' }])
    const r = run(f.client)
    await vi.advanceTimersByTimeAsync(0)
    expect(r.last()).toMatchObject({ step: 'showing', code: CODE, left: 600 })
    await vi.advanceTimersByTimeAsync(POLL_MS)
    expect(r.signedIn).toEqual([])
    await vi.advanceTimersByTimeAsync(POLL_MS)
    expect(r.signedIn).toEqual([{ clientId: 'cid', clientSecret: 'sec', ...TOKEN }])
    expect(r.last()).toEqual({ step: 'done' })
    // Nothing more is checked after the token arrives.
    await vi.advanceTimersByTimeAsync(POLL_MS * 3)
    expect(f.calls.status).toBe(2)
    expect(f.calls.token).toBe(1)
  })

  it('waits as long as the service asks, within limits', () => {
    expect(pollMs({ ...CODE, interval: 1 })).toBe(POLL_MS)
    expect(pollMs({ ...CODE, interval: 10 })).toBe(10_000)
    expect(pollMs({ ...CODE, interval: 3600 })).toBe(60_000)
  })

  it('tries the token again after a passing failure without asking for approval twice', async () => {
    const f = fakeClient([{ authorized: true, clientId: 'cid', clientSecret: 'sec' }], [new Error('offline'), TOKEN])
    const r = run(f.client)
    await vi.advanceTimersByTimeAsync(POLL_MS * 2)
    expect(r.signedIn).toHaveLength(1)
    expect(f.calls.status).toBe(1)
    expect(f.calls.token).toBe(2)
  })

  it('keeps checking after a passing failure', async () => {
    const f = fakeClient([new Error('offline'), { authorized: true, clientId: 'c', clientSecret: 's' }])
    const r = run(f.client)
    await vi.advanceTimersByTimeAsync(POLL_MS * 2)
    expect(r.signedIn).toHaveLength(1)
  })

  it('says the code expired when time runs out', async () => {
    const f = fakeClient([], [], () => Promise.resolve({ ...CODE, expiresIn: 3 }))
    const r = run(f.client)
    await vi.advanceTimersByTimeAsync(3000)
    expect(r.last()).toEqual({ step: 'expired' })
    await vi.advanceTimersByTimeAsync(POLL_MS * 2)
    expect(f.calls.status).toBe(0)
  })

  it('shows an error when the approved code is refused', async () => {
    const f = fakeClient([{ authorized: true, clientId: 'c', clientSecret: 's' }], [ProviderError.credentialRejected('Real-Debrid')])
    const r = run(f.client)
    await vi.advanceTimersByTimeAsync(POLL_MS)
    expect(r.last()).toMatchObject({ step: 'error' })
    await vi.advanceTimersByTimeAsync(POLL_MS * 3)
    expect(f.calls.token).toBe(1)
    expect(r.signedIn).toEqual([])
  })

  it('shows an error when no code can be had', async () => {
    const r = run(fakeClient([], [], () => Promise.reject(new Error('Real-Debrid is down'))).client)
    await vi.advanceTimersByTimeAsync(0)
    expect(r.last()).toEqual({ step: 'error', message: 'Real-Debrid is down' })
  })

  it('stops checking when cancelled', async () => {
    const f = fakeClient([])
    const r = run(f.client)
    await vi.advanceTimersByTimeAsync(0)
    r.stop()
    await vi.advanceTimersByTimeAsync(POLL_MS * 5)
    expect(f.calls.status).toBe(0)
    expect(r.signedIn).toEqual([])
  })
})
