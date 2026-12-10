// Port of the bridge's rank_like (core/src/lib.rs) over kinema-core
// episode_continuity/resolve.rs (similarity, rank_order, preselected_count).
import { CoreError } from './errors'
import { infoHash } from './sources'
import { type ReleaseTraits, hdrEquals, hdrIsEmpty, parseReleaseTraits } from './traits'
import { compareStr } from './text'

export interface Candidate {
  infoHash: string
  name: string
  fileIndex: number | null
  filename: string | null
  size: number | null
  seeders: number | null
}

/** The release the next episode is compared against, as raw strings. */
export interface Reference {
  name: string
  fileName: string | null
  size: number | null
}

export interface Ranked {
  /** Position in the input list. */
  index: number
  /** Same release group and resolution: may be chosen without asking. */
  strong: boolean
}

export interface Ranking {
  order: Ranked[]
  preselected: number
}

/**
 * How alike a candidate is to the reference. Fields are in priority order and
 * [compareSimilarity] compares them in that order, so a greater value is a
 * closer match. A trait missing on either side never matches.
 */
export interface Similarity {
  group: boolean
  resolution: boolean
  source: boolean
  codec: boolean
  /** Both sides list HDR/DV flags and they are equal. */
  hdr: boolean
  audio: boolean
  /** `min / max` of the sizes in permille (0 when either is unknown). */
  sizePermille: number
  /** Unverified hint; the last tiebreak. `null` ranks below any count. */
  seeders: number | null
}

/** Upper bound of the preselected count. */
export const MAX_PRESELECTED = 3

/** Orders candidates for the next episode by likeness to the current release. */
export function rankLike(reference: Reference, candidates: Candidate[]): Ranking {
  const hashes = candidates.map((c) => {
    const hash = infoHash(c.infoHash)
    if (hash === null) throw new CoreError('InvalidInfoHash')
    return hash
  })
  const order = rankOrder(reference, candidates, hashes)
  return {
    order: order.map(([index, similarity]) => ({ index, strong: isStrong(similarity) })),
    preselected: preselectedCount(order),
  }
}

/** A strong match: release group AND resolution both present and equal. */
export const isStrong = (similarity: Similarity): boolean => similarity.group && similarity.resolution

/** Rust's derived `Ord` for `Similarity`: field by field, false < true, None < Some. */
export function compareSimilarity(a: Similarity, b: Similarity): number {
  const flags: Array<keyof Similarity> = ['group', 'resolution', 'source', 'codec', 'hdr', 'audio']
  for (const flag of flags) {
    if (a[flag] !== b[flag]) return a[flag] ? 1 : -1
  }
  if (a.sizePermille !== b.sizePermille) return a.sizePermille < b.sizePermille ? -1 : 1
  if (a.seeders === b.seeders) return 0
  if (a.seeders === null) return -1
  if (b.seeders === null) return 1
  return a.seeders < b.seeders ? -1 : 1
}

/** Similarity of `candidate` to `reference`. */
export function similarity(reference: Reference, candidate: Candidate): Similarity {
  return similarityOf(parseReleaseTraits(reference.name, reference.fileName), reference.size, candidate)
}

function similarityOf(reference: ReleaseTraits, referenceSize: number | null, candidate: Candidate): Similarity {
  const c = parseReleaseTraits(candidate.name, candidate.filename)
  const same = <T>(a: T | null, b: T | null): boolean => a !== null && b !== null && a === b
  let sizePermille = 0
  // Sizes are u64 in Rust: a fractional JS size is truncated as a conversion
  // to u64 would, and BigInt keeps the u128 integer division exact.
  const a = referenceSize === null ? 0 : Math.trunc(referenceSize)
  const b = candidate.size === null ? 0 : Math.trunc(candidate.size)
  if (a > 0 && b > 0) {
    sizePermille = Number((BigInt(Math.min(a, b)) * 1000n) / BigInt(Math.max(a, b)))
  }
  return {
    group: same(reference.group, c.group),
    resolution: same(reference.resolution, c.resolution),
    source: same(reference.source, c.source),
    codec: same(reference.codec, c.codec),
    hdr: !hdrIsEmpty(reference.hdr) && hdrEquals(reference.hdr, c.hdr),
    audio: same(reference.audio, c.audio),
    sizePermille,
    seeders: candidate.seeders,
  }
}

/**
 * Positions into `candidates`, best first, with each candidate's score. The
 * order is total and independent of input order: similarity (descending), then
 * name, then info hash, then input position. `hashes` are the canonical hashes.
 */
function rankOrder(reference: Reference, candidates: Candidate[], hashes: string[]): Array<[number, Similarity]> {
  const traits = parseReleaseTraits(reference.name, reference.fileName)
  const ranked = candidates.map((candidate, i): [number, Similarity] => [i, similarityOf(traits, reference.size, candidate)])
  ranked.sort(
    ([ia, a], [ib, b]) =>
      compareSimilarity(b, a) ||
      compareStr(candidates[ia]?.name ?? '', candidates[ib]?.name ?? '') ||
      compareStr(hashes[ia] ?? '', hashes[ib] ?? '') ||
      ia - ib,
  )
  return ranked
}

/**
 * How many leading entries of a ranked picker list are marked as preselected:
 * every leading strong match (at most [MAX_PRESELECTED]), and always the first
 * entry of a non-empty list.
 */
function preselectedCount(ranked: Array<[number, Similarity]>): number {
  let strong = 0
  for (const [, s] of ranked.slice(0, MAX_PRESELECTED)) {
    if (!isStrong(s)) break
    strong++
  }
  return Math.max(strong, ranked.length > 0 ? 1 : 0)
}
