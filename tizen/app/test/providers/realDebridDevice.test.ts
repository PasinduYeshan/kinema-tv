// Tizen only: Real-Debrid sign-in by device code.
import { RD_OPEN_SOURCE_CLIENT_ID, RealDebridDevice, type DeviceCode } from '../../src/providers/debrid'
import { fakeServer } from './fakeServer'

const BASE = 'https://rd.test/oauth/v2/'
const CODE_REPLY = {
  device_code: 'DEVICECODE123',
  user_code: 'ABCD1234',
  interval: 5,
  expires_in: 1800,
  verification_url: 'https://real-debrid.com/device',
}
const CODE: DeviceCode = { deviceCode: 'DEVICECODE123', userCode: 'ABCD1234', interval: 5, expiresIn: 1800, verificationUrl: 'https://real-debrid.com/device' }

describe('Real-Debrid device sign-in', () => {
  it('gets a code with the open-source client ID and no token', async () => {
    const s = fakeServer()
    s.reply(200, CODE_REPLY)
    expect(await new RealDebridDevice(BASE).get()).toEqual(CODE)
    const r = s.take()
    expect(r.method).toBe('GET')
    expect(r.url.pathname).toBe('/oauth/v2/device/code')
    expect(r.url.searchParams.get('client_id')).toBe(RD_OPEN_SOURCE_CLIENT_ID)
    expect(r.url.searchParams.get('new_credentials')).toBe('yes')
    expect(r.headers.Authorization).toBeUndefined()
  })

  it('refuses a malformed code reply', async () => {
    const s = fakeServer()
    s.reply(200, { ...CODE_REPLY, user_code: 'AB CD' })
    await expect(new RealDebridDevice(BASE).get()).rejects.toMatchObject({ kind: 'Malformed' })
    s.reply(200, { ...CODE_REPLY, verification_url: 'http://real-debrid.com/device' })
    await expect(new RealDebridDevice(BASE).get()).rejects.toMatchObject({ kind: 'Malformed' })
  })

  it('reads an error as not approved yet, then returns the client credentials', async () => {
    const s = fakeServer()
    const flow = new RealDebridDevice(BASE)
    s.reply(403, { error: 'authorization_pending' })
    expect(await flow.status(CODE)).toEqual({ authorized: false })
    const r = s.take()
    expect(r.url.pathname).toBe('/oauth/v2/device/credentials')
    expect(r.url.searchParams.get('client_id')).toBe(RD_OPEN_SOURCE_CLIENT_ID)
    expect(r.url.searchParams.get('code')).toBe('DEVICECODE123')
    s.reply(200, { client_id: 'CID', client_secret: 'SECRET' })
    expect(await flow.status(CODE)).toEqual({ authorized: true, clientId: 'CID', clientSecret: 'SECRET' })
    s.reply(429)
    await expect(flow.status(CODE)).rejects.toMatchObject({ kind: 'RateLimited' })
  })

  it('trades the code for a token, and refreshes it, with the device grant', async () => {
    const s = fakeServer()
    const flow = new RealDebridDevice(BASE)
    const client = { clientId: 'CID', clientSecret: 'SECRET' }
    s.reply(200, { access_token: 'ACCESS', expires_in: 86400, token_type: 'Bearer', refresh_token: 'REFRESH' })
    expect(await flow.token(client, CODE)).toEqual({ accessToken: 'ACCESS', refreshToken: 'REFRESH', expiresIn: 86400 })
    const t = s.take()
    expect(t.method).toBe('POST')
    expect(t.url.pathname).toBe('/oauth/v2/token')
    expect(Object.fromEntries(new URLSearchParams(t.body!))).toEqual({
      client_id: 'CID',
      client_secret: 'SECRET',
      code: 'DEVICECODE123',
      grant_type: 'http://oauth.net/grant_type/device/1.0',
    })

    s.reply(200, { access_token: 'ACCESS2', expires_in: 86400, token_type: 'Bearer', refresh_token: 'REFRESH2' })
    expect(await flow.refresh(client, 'REFRESH')).toEqual({ accessToken: 'ACCESS2', refreshToken: 'REFRESH2', expiresIn: 86400 })
    const body = new URLSearchParams(s.take().body!)
    expect(body.get('code')).toBe('REFRESH')
    expect(body.get('grant_type')).toBe('http://oauth.net/grant_type/device/1.0')
  })

  it('reports a refused code or refresh token as a rejected credential', async () => {
    const s = fakeServer()
    const flow = new RealDebridDevice(BASE)
    for (const code of [400, 401, 403]) {
      s.reply(code, { error: 'invalid_grant' })
      await expect(flow.refresh({ clientId: 'CID', clientSecret: 'SECRET' }, 'old')).rejects.toMatchObject({ kind: 'CredentialRejected' })
    }
  })
})
