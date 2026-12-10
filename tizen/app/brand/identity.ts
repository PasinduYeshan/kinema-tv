// The app's name and Tizen IDs. The values live in brand/app.json (see
// brand/README.md); the build, the scripts and the UI all read them from there.

export interface Brand {
  /** Shown on the TV's launcher, in the top bar and in the app's text. */
  name: string
  /** Tizen package ID: exactly 10 letters or digits. */
  package: string
  /** The widget's IRI in config.xml; an identifier only, never fetched. */
  widgetId: string
}

export interface TizenIdentity extends Brand {
  /** `<package>.<name without spaces or symbols>`. */
  appId: string
  version: string
}

/** Checks [brand] and derives the IDs config.xml needs; throws on a value Tizen would refuse. */
export function tizenIdentity(brand: Brand, version: string): TizenIdentity {
  const name = brand.name.trim()
  if (!name) throw new Error('brand/app.json: name is empty')
  if (!/^[A-Za-z0-9]{10}$/.test(brand.package)) throw new Error(`brand/app.json: package must be 10 letters or digits, not "${brand.package}"`)
  const appName = name.replace(/[^A-Za-z0-9]/g, '')
  if (!appName) throw new Error(`brand/app.json: name "${name}" has no letters or digits for the app ID`)
  if (!/^https?:\/\/[^\s/]+\/\S*$/.test(brand.widgetId)) throw new Error(`brand/app.json: widgetId must be an http(s) IRI, not "${brand.widgetId}"`)
  if (!/^\d+\.\d+\.\d+$/.test(version)) throw new Error(`package.json: version must be x.y.z for Tizen, not "${version}"`)
  return { name, package: brand.package, widgetId: brand.widgetId, appId: `${brand.package}.${appName}`, version }
}

/** Fills the {{field}}s of a template with [identity]; XML-escapes each value. Throws on an unknown field. */
export function fill(template: string, identity: TizenIdentity): string {
  const esc = (v: string) => v.replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;').replace(/"/g, '&quot;')
  return template.replace(/\{\{(\w+)\}\}/g, (_, key: string) => {
    const value = (identity as unknown as Record<string, unknown>)[key]
    if (typeof value !== 'string') throw new Error(`unknown template field {{${key}}}`)
    return esc(value)
  })
}
