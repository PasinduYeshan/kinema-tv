// The port must follow the kinema-core commit the Android bridge is pinned to.
import { readFileSync } from 'node:fs'
import { fileURLToPath } from 'node:url'
import { KINEMA_CORE_COMMIT } from '../../src/rules/PIN'

// test/rules → test → app → tizen → repository root.
const CARGO_TOML = fileURLToPath(new URL('../../../../core/Cargo.toml', import.meta.url))

describe('kinema-core pin', () => {
  it('matches the rev of the kinema-core dependency in core/Cargo.toml', () => {
    const cargo = readFileSync(CARGO_TOML, 'utf8')
    const line = cargo.split('\n').find((l) => /^\s*kinema-core\s*=/.test(l))
    expect(line, 'kinema-core dependency in core/Cargo.toml').toBeDefined()
    const rev = /\brev\s*=\s*"([^"]*)"/.exec(line ?? '')?.[1]
    expect(rev, 'rev of the kinema-core dependency').toBe(KINEMA_CORE_COMMIT)
  })
})
