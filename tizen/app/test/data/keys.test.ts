import { cleanKey, describeKey } from '../../src/data/keys'

describe('Key entry help', () => {
  it('drops spaces, line breaks, invisible characters, quotes and a Bearer prefix', () => {
    expect(cleanKey('  abc def\n123\t')).toBe('abcdef123')
    expect(cleanKey('​abc﻿')).toBe('abc')
    expect(cleanKey('"abc123"')).toBe('abc123')
    expect(cleanKey('Bearer eyJa.b.c')).toBe('eyJa.b.c')
    expect(cleanKey('   ')).toBe('')
  })

  it('names the kind of key, and hints when the shape is off', () => {
    expect(describeKey('tmdb', '0123456789abcdef0123456789abcdef')).toEqual({ likely: true, note: 'TMDB API key · 32 characters' })
    expect(describeKey('tmdb', 'eyJhbGci.eyJzdWIi.sig-_1')?.note).toMatch(/^TMDB API Read Access Token/)
    expect(describeKey('tmdb', 'short')?.likely).toBe(false)
    expect(describeKey('real_debrid', 'A'.repeat(52))?.likely).toBe(true)
    expect(describeKey('real_debrid', 'A'.repeat(51))?.likely).toBe(false)
    expect(describeKey('all_debrid', 'abcDEF123456789xyz')?.likely).toBe(true)
    expect(describeKey('opensubtitles_key', 'a'.repeat(32))?.likely).toBe(true)
    expect(describeKey('tmdb', '')).toBeNull()
  })
})
