// Port of android/.../model/SkipRuleTest.kt.
import { SEGMENT_LABELS, SkipRule, type Segment, type SegmentKind } from '../../src/model/skip'

const MIN = 60_000
const seg = (kind: SegmentKind, startMs: number, endMs: number): Segment => ({ kind, startMs, endMs })

describe('SkipRule', () => {
  const duration = 45 * MIN
  const intro = seg('Intro', 60_000, 110_000)
  const credits = seg('Credits', 43 * MIN, 45 * MIN)

  it('keeps times that fit the file', () => {
    expect(SkipRule.usable([credits, intro], duration)).toEqual([intro, credits])
  })

  it('drops times that do not fit the file', () => {
    const odd = [
      seg('Intro', 50 * MIN, 51 * MIN), // past the end
      seg('Intro', 30 * MIN, 31 * MIN), // intro in the second half
      seg('Recap', 0, 2_000), // too short
      seg('Credits', 20 * MIN, 45 * MIN), // credits in the first half
      seg('Credits', 25 * MIN, 45 * MIN), // more than 15 minutes from the end
    ]
    expect(SkipRule.usable(odd, duration)).toEqual([])
    expect(SkipRule.usable([intro], 0)).toEqual([])
  })

  it('credits running past the file end at its end', () => {
    const long = seg('Credits', 44 * MIN, 47 * MIN)
    expect(SkipRule.usable([long], duration)).toEqual([{ ...long, endMs: duration }])
  })

  it('intro at the start of the file is kept', () => {
    const atZero = seg('Intro', 0, 30_000)
    expect(SkipRule.activeAt(SkipRule.usable([atZero], duration), 0)).toEqual(atZero)
  })

  it('button shows during the intro but not in its last moment', () => {
    const usable = [intro, credits]
    expect(SkipRule.activeAt(usable, 59_999)).toBeNull()
    expect(SkipRule.activeAt(usable, 60_000)).toEqual(intro)
    expect(SkipRule.activeAt(usable, 110_000 - SkipRule.END_MARGIN_MS - 1)).toEqual(intro)
    expect(SkipRule.activeAt(usable, 110_000 - SkipRule.END_MARGIN_MS)).toBeNull()
    expect(SkipRule.activeAt(usable, 20 * MIN)).toBeNull()
  })

  it('credits stay active to the end', () => {
    const usable = [intro, credits]
    expect(SkipRule.activeAt(usable, 43 * MIN)).toEqual(credits)
    expect(SkipRule.activeAt(usable, duration)).toEqual(credits)
  })

  it('next change is the next start or end', () => {
    const usable = [intro, credits]
    expect(SkipRule.nextChange(usable, 0)).toBe(60_000)
    expect(SkipRule.nextChange(usable, 60_000)).toBe(110_000 - SkipRule.END_MARGIN_MS)
    expect(SkipRule.nextChange(usable, 2 * MIN)).toBe(43 * MIN)
    expect(SkipRule.nextChange(usable, 44 * MIN)).toBeNull()
    expect(SkipRule.nextChange([], 0)).toBeNull()
  })

  it('labels match the Kotlin enum', () => {
    expect(SEGMENT_LABELS.Intro).toEqual({ skip: 'Skip intro', done: 'Intro skipped', watch: 'Watch intro' })
    expect(SEGMENT_LABELS.Credits.watch).toBe('Watch credits')
  })
})
