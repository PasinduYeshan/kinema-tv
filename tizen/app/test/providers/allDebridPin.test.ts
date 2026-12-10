// Tizen only: AllDebrid sign-in by PIN.
import { AllDebridPin, pinGone } from '../../src/providers/debrid'
import { fakeFetch } from '../support/fakeFetch'

const PIN = { status: 'success', data: { pin: 'ABCD', check: 'c0ffee', expires_in: 600, user_url: 'https://alldebrid.com/pin/?pin=ABCD', base_url: 'https://alldebrid.com/pin/' } }

describe('AllDebrid PIN sign-in', () => {
  it('gets a PIN without a key', async () => {
    const f = fakeFetch()
    f.reply(200, PIN)
    const pin = await new AllDebridPin('https://ad.test/').get()
    expect(pin).toEqual({ pin: 'ABCD', check: 'c0ffee', expiresIn: 600, baseUrl: 'https://alldebrid.com/pin/' })
    expect(f.sent[0]!.url).toBe('https://ad.test/v4.1/pin/get')
    expect(f.sent[0]!.headers.Authorization).toBeUndefined()
  })

  it('polls with the pin and check as a form, then returns the key', async () => {
    const f = fakeFetch()
    const flow = new AllDebridPin('https://ad.test/')
    f.reply(200, PIN)
    const pin = await flow.get()
    f.reply(200, { status: 'success', data: { activated: false, expires_in: 581 } })
    expect(await flow.status(pin)).toEqual({ activated: false, expiresIn: 581 })
    expect(f.sent[1]!.url).toBe('https://ad.test/v4/pin/check')
    expect(f.sent[1]!.method).toBe('POST')
    expect(f.sent[1]!.body).toBe('pin=ABCD&check=c0ffee')
    f.reply(200, { status: 'success', data: { apikey: 'abcdefABCDEF12345678', activated: true, expires_in: 570 } })
    expect(await flow.status(pin)).toEqual({ activated: true, apikey: 'abcdefABCDEF12345678' })
  })

  it('reports an expired or unknown PIN', async () => {
    const f = fakeFetch()
    const flow = new AllDebridPin('https://ad.test/')
    const pin = { pin: 'ABCD', check: 'c0ffee', expiresIn: 600, baseUrl: 'https://alldebrid.com/pin/' }
    for (const code of ['PIN_EXPIRED', 'PIN_INVALID']) {
      f.reply(400, { status: 'error', error: { code, message: 'x' } })
      const e = await flow.status(pin).catch((x) => x)
      expect(pinGone(e)).toBe(true)
    }
    f.reply(200, { status: 'error', error: { code: 'SOMETHING_ELSE', message: 'x' } })
    expect(pinGone(await flow.status(pin).catch((x) => x))).toBe(false)
  })

  it('refuses a malformed PIN reply', async () => {
    const f = fakeFetch()
    f.reply(200, { status: 'success', data: { pin: 'AB CD', check: 'c', expires_in: 600, base_url: 'https://alldebrid.com/pin/' } })
    await expect(new AllDebridPin('https://ad.test/').get()).rejects.toMatchObject({ kind: 'Malformed' })
  })
})
