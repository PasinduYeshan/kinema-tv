import { cueAt, decodeSubtitleBytes, parseSrt, type Cue } from '../../src/player/srt'

const cue = (startMs: number, endMs: number, text: string): Cue => ({ startMs, endMs, text })

describe('parseSrt', () => {
  it('reads a plain file', () => {
    const srt = '1\n00:00:01,000 --> 00:00:02,500\nHello\n\n2\n00:00:03,000 --> 00:00:04,000\nTwo\nlines\n'
    expect(parseSrt(srt)).toEqual([cue(1000, 2500, 'Hello'), cue(3000, 4000, 'Two\nlines')])
  })

  it('tolerates a BOM, CRLF, dot millis, missing indexes and blank-line runs', () => {
    const srt = '﻿1\r\n00:00:01.000 --> 00:00:02.000\r\nA\r\n\r\n\r\n\r\n00:00:03,5 --> 00:00:04,25 X1:10 X2:20\r\n  B  \r\n\r\n'
    expect(parseSrt(srt)).toEqual([cue(1000, 2000, 'A'), cue(3500, 4250, 'B')])
  })

  it('takes hours beyond two digits, missing hours and missing millis', () => {
    expect(parseSrt('1\n100:00:00,001 --> 100:00:01,000\nLate\n')).toEqual([cue(360_000_001, 360_001_000, 'Late')])
    expect(parseSrt('01:02,003 --> 01:03\nShort\n')).toEqual([cue(62_003, 63_000, 'Short')])
  })

  it('splits cues with no blank line between them, dropping the index', () => {
    const srt = '1\n00:00:01,000 --> 00:00:02,000\nA\n2\n00:00:03,000 --> 00:00:04,000\nB'
    expect(parseSrt(srt)).toEqual([cue(1000, 2000, 'A'), cue(3000, 4000, 'B')])
  })

  it('drops empty and backwards cues and junk, and sorts by start', () => {
    const srt = [
      'junk before',
      '',
      '3',
      '00:00:05,000 --> 00:00:06,000',
      'Later',
      '',
      '1',
      '00:00:01,000 --> 00:00:02,000',
      '',
      '2',
      '00:00:04,000 --> 00:00:03,000',
      'Backwards',
      '',
      '4',
      '00:00:00,500 --> 00:00:00,900',
      'First',
    ].join('\n')
    expect(parseSrt(srt)).toEqual([cue(500, 900, 'First'), cue(5000, 6000, 'Later')])
    expect(parseSrt('')).toEqual([])
    expect(parseSrt('﻿\r\n\r\n')).toEqual([])
  })
})

describe('cueAt', () => {
  const cues = [cue(1000, 2000, 'a'), cue(3000, 4000, 'b'), cue(5000, 6000, 'c')]

  it('finds the cue showing, start inclusive and end exclusive', () => {
    expect(cueAt(cues, 999)).toBeNull()
    expect(cueAt(cues, 1000)?.text).toBe('a')
    expect(cueAt(cues, 1999)?.text).toBe('a')
    expect(cueAt(cues, 2000)).toBeNull()
    expect(cueAt(cues, 3500)?.text).toBe('b')
    expect(cueAt(cues, 5999)?.text).toBe('c')
    expect(cueAt(cues, 6000)).toBeNull()
    expect(cueAt([], 0)).toBeNull()
  })

  it('prefers the latest-starting cue and finds an earlier long one', () => {
    const overlapping = [cue(0, 10_000, 'long'), cue(2000, 3000, 'short')]
    expect(cueAt(overlapping, 2500)?.text).toBe('short')
    expect(cueAt(overlapping, 3500)?.text).toBe('long')
  })
})

describe('decodeSubtitleBytes', () => {
  it('reads UTF-8 and drops its BOM', () => {
    const bytes = new Uint8Array([0xef, 0xbb, 0xbf, ...new TextEncoder().encode('Café “quoted”')])
    expect(decodeSubtitleBytes(bytes)).toBe('Café “quoted”')
  })

  it('falls back to windows-1252 for bytes that are not UTF-8', () => {
    // "Café “ok” €5" in windows-1252.
    const bytes = new Uint8Array([0x43, 0x61, 0x66, 0xe9, 0x20, 0x93, 0x6f, 0x6b, 0x94, 0x20, 0x80, 0x35])
    expect(decodeSubtitleBytes(bytes)).toBe('Café “ok” €5')
    // Undefined windows-1252 bytes pass through as their Latin-1 control code.
    expect(decodeSubtitleBytes(new Uint8Array([0x81, 0xff]))).toBe('\u0081ÿ')
  })

  it('decodes a large file in chunks', () => {
    const bytes = new Uint8Array(20_000).fill(0xe9)
    expect(decodeSubtitleBytes(bytes)).toBe('é'.repeat(20_000))
  })
})
