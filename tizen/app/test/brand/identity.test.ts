import { readFileSync } from 'node:fs'
import brand from '../../brand/app.json'
import { version } from '../../package.json'
import { fill, tizenIdentity } from '../../brand/identity'

const template = readFileSync(decodeURIComponent(new URL('../../config.template.xml', import.meta.url).pathname), 'utf8')

describe('brand/app.json', () => {
  it('holds values Tizen accepts', () => {
    const id = tizenIdentity(brand, version)
    expect(id.package).toMatch(/^[A-Za-z0-9]{10}$/)
    expect(id.appId).toMatch(/^[A-Za-z0-9]{10}\.[A-Za-z0-9]+$/)
  })

  it('fills every field of config.template.xml', () => {
    const xml = fill(template, tizenIdentity(brand, version))
    expect(xml).not.toMatch(/\{\{\w+\}\}/)
    expect(xml).toContain(`<name>${brand.name}</name>`)
    expect(xml).toContain(`package="${brand.package}"`)
    expect(xml).toContain(`version="${version}"`)
  })
})

describe('tizenIdentity', () => {
  const ok = { name: 'My App', package: 'MyApp00001', widgetId: 'http://my.app/tv' }

  it('derives the app ID from the package and the name without spaces or symbols', () => {
    expect(tizenIdentity(ok, '1.2.3').appId).toBe('MyApp00001.MyApp')
  })

  it.each([
    ['a package that is not 10 letters or digits', { ...ok, package: 'MyApp01' }, '1.0.0'],
    ['a package with a symbol', { ...ok, package: 'MyApp-0001' }, '1.0.0'],
    ['an empty name', { ...ok, name: '  ' }, '1.0.0'],
    ['a name with no letters or digits', { ...ok, name: '★' }, '1.0.0'],
    ['a widget ID that is not an IRI', { ...ok, widgetId: 'my app' }, '1.0.0'],
    ['a version Tizen refuses', ok, '1.0.0-beta'],
  ])('refuses %s', (_, b, v) => {
    expect(() => tizenIdentity(b, v)).toThrow()
  })

  it('escapes XML in filled values and refuses unknown fields', () => {
    const id = tizenIdentity({ ...ok, name: 'A & B' }, '1.0.0')
    expect(fill('<name>{{name}}</name>', id)).toBe('<name>A &amp; B</name>')
    expect(() => fill('{{nope}}', id)).toThrow()
  })
})
