import { parseMkvTracks } from '../../src/player/mkv'

// A tiny EBML writer for fixture headers.
function vint(n: number): number[] {
  for (let len = 1; len <= 8; len++) {
    if (n < 2 ** (7 * len) - 1) {
      const out: number[] = []
      let v = n
      for (let i = len - 1; i >= 0; i--) {
        out[i] = v & 0xff
        v = Math.floor(v / 256)
      }
      out[0]! |= 0x80 >> (len - 1)
      return out
    }
  }
  throw new Error('too big')
}
const idBytes = (id: number) => {
  const out: number[] = []
  for (let v = id; v > 0; v = Math.floor(v / 256)) out.unshift(v & 0xff)
  return out
}
const el = (id: number, data: number[]) => [...idBytes(id), ...vint(data.length), ...data]
const u = (n: number) => [n]
const s = (t: string) => [...new TextEncoder().encode(t)]
const unknownSize = (id: number, data: number[]) => [...idBytes(id), 0x01, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, ...data]

const entry = (fields: number[][]) => el(0xae, fields.flat())
const file = (tracks: number[][], opts: { before?: number[]; unknown?: boolean } = {}) => {
  const ebml = el(0x1a45dfa3, el(0x4282, s('matroska')))
  const body = [...(opts.before ?? []), ...el(0x1654ae6b, tracks.flat()), ...el(0x1f43b675, [0xe7, 0x81, 0x00])]
  return new Uint8Array([...ebml, ...(opts.unknown ? unknownSize(0x18538067, body) : el(0x18538067, body))])
}

describe('parseMkvTracks', () => {
  const video = entry([el(0xd7, u(1)), el(0x83, u(1)), el(0x86, s('V_MPEGH/ISO/HEVC'))])
  const audio = entry([el(0xd7, u(2)), el(0x83, u(2)), el(0x86, s('A_AC3')), el(0x22b59c, s('ita'))])
  const subIt = entry([el(0xd7, u(3)), el(0x83, u(17)), el(0x86, s('S_TEXT/UTF8')), el(0x22b59c, s('ita')), el(0x536e, s('Forced')), el(0x55aa, u(1)), el(0x88, u(0))])
  const subEn = entry([el(0xd7, u(4)), el(0x83, u(17)), el(0x86, s('S_TEXT/UTF8')), el(0x536e, s('SDH')), el(0x55ab, u(1))])
  const subUnd = entry([el(0xd7, u(5)), el(0x83, u(17)), el(0x86, s('S_HDMV/PGS')), el(0x22b59c, s('und')), el(0x22b59d, s('pt-BR'))])

  it('reads every field of each track', () => {
    const tracks = parseMkvTracks(file([video, audio, subIt, subEn, subUnd], { before: el(0x1549a966, el(0x2ad7b1, u(1))) }))
    expect(tracks.map((t) => [t.number, t.type])).toEqual([
      [1, 1],
      [2, 2],
      [3, 17],
      [4, 17],
      [5, 17],
    ])
    expect(tracks[2]).toMatchObject({ codecId: 'S_TEXT/UTF8', language: 'ita', name: 'Forced', forced: true, isDefault: false })
    // Language left out means English, as Matroska says.
    expect(tracks[3]).toMatchObject({ language: 'eng', name: 'SDH', hearingImpaired: true, isDefault: true })
    expect(tracks[4]).toMatchObject({ codecId: 'S_HDMV/PGS', language: null, languageBcp47: 'pt-BR' })
  })

  it('reads a segment of unknown size (live-written files)', () => {
    expect(parseMkvTracks(file([audio, subIt], { unknown: true })).length).toBe(2)
  })

  it('gives nothing for MP4, cut-off Tracks, or Tracks after the first cluster', () => {
    expect(parseMkvTracks(new Uint8Array([0, 0, 0, 0x20, 0x66, 0x74, 0x79, 0x70]))).toEqual([])
    const whole = file([video, audio, subIt])
    expect(parseMkvTracks(whole.subarray(0, whole.length - 20))).toEqual([])
    const late = new Uint8Array([...el(0x1a45dfa3, []), ...el(0x18538067, [...el(0x1f43b675, [0xe7, 0x81, 0x00]), ...el(0x1654ae6b, audio)])])
    expect(parseMkvTracks(late)).toEqual([])
    expect(parseMkvTracks(new Uint8Array())).toEqual([])
  })
})
