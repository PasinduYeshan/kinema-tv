// Ports of kinema-core episode_continuity/resolve.rs tests that cover rank_like
// (similarity, rank_order, preselected_count). Orders are checked through
// rankLike; similarity fields and their ordering through the exported
// similarity / compareSimilarity helpers.
import { CoreError, rankLike, type Candidate, type Reference } from '../../src/rules'
import { compareSimilarity, isStrong, similarity } from '../../src/rules/episodes'
import { parseReleaseTraits } from '../../src/rules/traits'

const hash = (n: number): string => n.toString(16).padStart(40, '0')

function cand(
  n: number,
  name: string,
  file: [number | null, string | null] | null,
  size: number | null,
  seeders: number | null,
): Candidate {
  const [fileIndex, filename] = file ?? [null, null]
  return { infoHash: hash(n), name, fileIndex, filename, size, seeders }
}

const reference = (name: string): Reference => ({ name, fileName: null, size: 1_000 })

const CURRENT = 'Show.S01.1080p.WEB-DL.x265-GRP'

/** Candidates best first, as rankLike orders them. */
const ranked = (r: Reference, rows: Candidate[]): Candidate[] => rankLike(r, rows).order.map((o) => rows[o.index] as Candidate)

describe('episode_continuity/resolve.rs', () => {
  // same_pack_uses_the_row_hint: tests choose_neighbour_stream, which is not ported.
  // same_pack_works_for_all_debrid_by_filename: tests choose_neighbour_stream, which is not ported.
  // same_pack_index_only_hint_needs_a_matching_marker: tests choose_neighbour_stream, which is not ported.
  // contradicting_hint_goes_to_picker_or_strict_file: tests choose_neighbour_stream, which is not ported.
  // ambiguous_hint_is_not_a_same_pack_play: tests choose_neighbour_stream, which is not ported.
  // conflicting_rows_for_the_same_hash_are_not_unique: tests choose_neighbour_stream, which is not ported.
  // same_hash_without_kept_files_defers_the_file: tests choose_neighbour_stream, which is not ported.

  it('strong match needs group and resolution', () => {
    // The choose_neighbour_stream half (StrongMatch / Picker and the reason
    // label) is not ported; the ranking and strong flags it relies on are.
    const r = reference(CURRENT)
    const rows = [
      cand(2, 'Show.S01E03.1080p.WEB-DL.x264-OTHER', null, 900, 500),
      cand(3, 'Show.S01E03.720p.WEB-DL.x265-GRP', null, 1000, 500),
      cand(4, 'Show.S01E03.1080p.BluRay.x264-GRP', null, 2000, 1),
    ]
    const ranking = rankLike(r, rows)
    expect(rows[ranking.order[0]?.index ?? -1]?.infoHash).toBe(hash(4))
    expect(ranking.order[0]?.strong).toBe(true)
    const weak = rankLike(r, [rows[0] as Candidate, rows[1] as Candidate])
    expect(weak.order).toHaveLength(2)
    expect(weak.order.every((o) => !o.strong)).toBe(true)
  })

  it('unknown reference traits never make a strong match', () => {
    const ranking = rankLike(reference('Show Season 1'), [cand(2, 'Show.S01E03', null, null, null)])
    expect(ranking.order.map((o) => o.strong)).toEqual([false])
  })

  // indexer_failure_is_not_an_empty_result: tests choose_neighbour_stream, which is not ported.
  // indexer_failure_without_a_unique_kept_file_is_a_notice: tests choose_neighbour_stream, which is not ported.
  // labels: tests ChoiceReason::label, which is not ported.

  it('similarity priority and missing traits', () => {
    const r = reference(CURRENT)
    const groupOnly = similarity(r, cand(2, 'Show.720p.BluRay.x264-GRP', null, null, null))
    const allButGroup = similarity(r, cand(3, 'Show.1080p.WEB-DL.x265.AAC-ZZZ', null, null, null))
    expect(compareSimilarity(groupOnly, allButGroup), 'group outranks every other trait').toBeGreaterThan(0)
    const resOnly = similarity(r, cand(4, 'Show.1080p.BluRay.x264', null, null, null))
    const sourceOnly = similarity(r, cand(5, 'Show.720p.WEB-DL.x264', null, null, null))
    expect(compareSimilarity(resOnly, sourceOnly)).toBeGreaterThan(0)
    // Missing never matches, even two missing.
    const none = similarity(reference('Show'), cand(6, 'Show', null, null, null))
    expect(none.group || none.resolution || none.source || none.codec || none.hdr || none.audio).toBe(false)
    expect(isStrong(none)).toBe(false)
    // HDR: only equal non-empty flags match.
    const hdr = reference('Show.2160p.HDR.x265-GRP')
    expect(similarity(hdr, cand(7, 'Show.2160p.HDR.x265-GRP', null, null, null)).hdr).toBe(true)
    expect(similarity(hdr, cand(7, 'Show.2160p.DV.x265-GRP', null, null, null)).hdr).toBe(false)
    expect(similarity(r, cand(7, 'Show.1080p.HDR', null, null, null)).hdr).toBe(false)
  })

  it('size ratio then seeders break ties', () => {
    const r = reference(CURRENT) // size 1000
    const near = cand(2, 'Show.1080p.WEB-DL.x265-GRP', null, 900, 1)
    const far = cand(3, 'Show.1080p.WEB-DL.x265-GRP', null, 100, 9_999)
    const unknown = cand(4, 'Show.1080p.WEB-DL.x265-GRP', null, null, 9_999)
    const order = (rows: Candidate[]): string[] => ranked(r, rows).map((c) => c.infoHash)
    expect(order([unknown, far, near])).toEqual([hash(2), hash(3), hash(4)])
    expect(similarity(r, near).sizePermille).toBe(900)
    expect(similarity(r, unknown).sizePermille).toBe(0)
    // Same size: seeders decide; None ranks last.
    const a = cand(5, 'Show.1080p.WEB-DL.x265-GRP', null, 1000, 3)
    const b = cand(6, 'Show.1080p.WEB-DL.x265-GRP', null, 1000, 30)
    const c = cand(7, 'Show.1080p.WEB-DL.x265-GRP', null, 1000, null)
    expect(order([c, a, b])).toEqual([hash(6), hash(5), hash(7)])
  })

  it('ranking is total and input order independent', () => {
    const r = reference(CURRENT)
    const rows = [
      cand(2, 'B.1080p', null, null, null),
      cand(3, 'A.1080p', null, null, null),
      cand(4, 'A.1080p', null, null, null),
      cand(5, 'A.1080p', null, null, null),
    ]
    const a = ranked(r, rows)
    const b = ranked(r, [...rows].reverse())
    expect(a).toEqual(b)
    expect(a[0]?.infoHash).toBe(hash(3))
    expect(a[3]?.name).toBe('B.1080p')
  })

  it('reference traits come from raw strings', () => {
    const r: Reference = { name: 'Show.S01.BluRay', fileName: 'Show/Show.S01E02.1080p-GRP.mkv', size: null }
    const t = parseReleaseTraits(r.name, r.fileName)
    expect(t.group).toBe('grp')
    expect(t.resolution).toBe('P1080')
    expect(t.source).toBe('BluRay')
  })

  it('rank order agrees with rank candidates and preselects strong leaders', () => {
    // rank_candidates is not ported; rankLike's order is rank_order's.
    const r = reference(CURRENT)
    const list = [
      cand(1, 'Show.S01E03.720p.WEB-DL.x265-OTHER', null, null, null),
      cand(2, 'Show.S01E03.1080p.WEB-DL.x265-GRP', null, null, null),
      cand(3, 'Show.S01E03.1080p.BluRay.x265-GRP', null, null, null),
      cand(4, 'Show.S01E03.1080p.WEB-DL.x264-OTHER', null, null, null),
    ]
    const ranking = rankLike(r, list)
    expect(ranking.order).toHaveLength(list.length)
    for (const { index, strong } of ranking.order) {
      expect(strong).toBe(isStrong(similarity(r, list[index] as Candidate)))
    }
    // Two leading strong matches are marked; the weaker rows are not.
    expect(ranking.preselected).toBe(2)
    // A list with no strong match still preselects its first entry.
    expect(rankLike(r, list.slice(0, 1)).preselected).toBe(1)
    expect(rankLike(r, []).preselected).toBe(0)
  })
})

describe('bridge rank_like', () => {
  it('rejects an invalid info hash', () => {
    const bad = { ...cand(1, 'Show.1080p', null, null, null), infoHash: 'nope' }
    expect(() => rankLike(reference(CURRENT), [cand(2, 'Show', null, null, null), bad])).toThrow(CoreError)
  })
})
