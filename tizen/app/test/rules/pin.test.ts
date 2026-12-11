// The port must follow the kinema-core commit Android's Kotlin port records.
import { readFileSync } from 'node:fs'
import { fileURLToPath } from 'node:url'
import { KINEMA_CORE_COMMIT } from '../../src/rules/PIN'

// test/rules → test → app → tizen → repository root.
const UPSTREAM_MD = fileURLToPath(new URL('../../../../docs/upstream.md', import.meta.url))

describe('kinema-core pin', () => {
  it('matches the ported commit in docs/upstream.md', () => {
    const doc = readFileSync(UPSTREAM_MD, 'utf8')
    const commit = /^Ported commit: `([0-9a-f]{40})`/m.exec(doc)?.[1]
    expect(commit, 'ported commit in docs/upstream.md').toBe(KINEMA_CORE_COMMIT)
  })
})
