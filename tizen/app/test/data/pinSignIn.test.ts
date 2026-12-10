import { PinError, type Pin, type PinStatus } from '../../src/providers/debrid'
import { POLL_MS, startPinSignIn, type PinState } from '../../src/data/pinSignIn'

const PIN: Pin = { pin: 'ABCD', check: 'c'.repeat(40), expiresIn: 600, baseUrl: 'https://alldebrid.com/pin/' }

function fakeClient(statuses: (PinStatus | Error)[], get: () => Promise<Pin> = () => Promise.resolve(PIN)) {
  const calls = { get: 0, status: 0 }
  return {
    calls,
    client: {
      get: () => {
        calls.get++
        return get()
      },
      status: () => {
        calls.status++
        const next = statuses.shift() ?? { activated: false as const, expiresIn: 500 }
        return next instanceof Error ? Promise.reject(next) : Promise.resolve(next)
      },
    },
  }
}

describe('PIN sign-in', () => {
  beforeEach(() => vi.useFakeTimers())
  afterEach(() => vi.useRealTimers())

  const run = (client: ReturnType<typeof fakeClient>['client']) => {
    const states: PinState[] = []
    const keys: string[] = []
    const stop = startPinSignIn(client, (s) => states.push(s), (k) => keys.push(k), () => Date.now())
    return { states, keys, stop, last: () => states[states.length - 1]! }
  }

  it('shows the PIN, then saves the key once it is entered', async () => {
    const f = fakeClient([{ activated: false, expiresIn: 590 }, { activated: true, apikey: 'key123' }])
    const r = run(f.client)
    await vi.advanceTimersByTimeAsync(0)
    expect(r.last()).toMatchObject({ step: 'showing', pin: PIN, left: 600 })
    await vi.advanceTimersByTimeAsync(POLL_MS)
    expect(r.keys).toEqual([])
    await vi.advanceTimersByTimeAsync(POLL_MS)
    expect(r.keys).toEqual(['key123'])
    expect(r.last()).toEqual({ step: 'done' })
    // Nothing more is checked after the key arrives.
    await vi.advanceTimersByTimeAsync(POLL_MS * 3)
    expect(f.calls.status).toBe(2)
  })

  it('says the code expired on PIN_EXPIRED, PIN_INVALID or when time runs out', async () => {
    for (const code of ['PIN_EXPIRED', 'PIN_INVALID']) {
      const r = run(fakeClient([new PinError(code, 'AllDebrid')]).client)
      await vi.advanceTimersByTimeAsync(POLL_MS)
      expect(r.last()).toEqual({ step: 'expired' })
    }
    const f = fakeClient([], () => Promise.resolve({ ...PIN, expiresIn: 3 }))
    const r = run(f.client)
    await vi.advanceTimersByTimeAsync(3000)
    expect(r.last()).toEqual({ step: 'expired' })
    await vi.advanceTimersByTimeAsync(POLL_MS * 2)
    expect(f.calls.status).toBe(0)
  })

  it('keeps checking after a passing failure', async () => {
    const f = fakeClient([new Error('offline'), { activated: true, apikey: 'k' }])
    const r = run(f.client)
    await vi.advanceTimersByTimeAsync(POLL_MS * 2)
    expect(r.keys).toEqual(['k'])
  })

  it('shows an error when no code can be had', async () => {
    const r = run(fakeClient([], () => Promise.reject(new Error('AllDebrid is down'))).client)
    await vi.advanceTimersByTimeAsync(0)
    expect(r.last()).toEqual({ step: 'error', message: 'AllDebrid is down' })
  })

  it('stops checking when cancelled', async () => {
    const f = fakeClient([])
    const r = run(f.client)
    await vi.advanceTimersByTimeAsync(0)
    r.stop()
    await vi.advanceTimersByTimeAsync(POLL_MS * 5)
    expect(f.calls.status).toBe(0)
    expect(r.keys).toEqual([])
  })
})
