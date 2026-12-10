// Port of android/.../model/Release.kt. Days are compared as `yyyy-MM-dd` text.
import type { TitleRef } from './models'

const DATE = /^\d{4}-\d{2}-\d{2}$/
const MONTHS = ['Jan', 'Feb', 'Mar', 'Apr', 'May', 'Jun', 'Jul', 'Aug', 'Sep', 'Oct', 'Nov', 'Dec']

/** The `yyyy-MM-dd` part of [raw], or null when it isn't a date. */
export function releaseDate(raw: string | null | undefined): string | null {
  if (raw == null) return null
  const day = raw.slice(0, 10)
  return DATE.test(day) ? day : null
}

/** Today on this TV, as `yyyy-MM-dd`. */
export function today(nowMs: number = Date.now()): string {
  const d = new Date(nowMs)
  return `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}-${String(d.getDate()).padStart(2, '0')}`
}

/** True when the title comes out after [day]: a later date, or no date and a later year. */
export function notOutYet(title: TitleRef, day: string): boolean {
  const date = releaseDate(title.released)
  if (date) return date > day
  const year = toInt(title.year?.slice(0, 4))
  const now = toInt(day.slice(0, 4))
  return year != null && now != null && year > now
}

const toInt = (s: string | undefined): number | null => (s != null && /^[+-]?\d+$/.test(s) ? Number(s) : null)

function parts(raw: string | null | undefined): [number, number, number] | null {
  const day = releaseDate(raw)
  if (!day) return null
  const [y, m, d] = day.split('-').map(Number) as [number, number, number]
  const check = new Date(Date.UTC(y, m - 1, d))
  if (check.getUTCFullYear() !== y || check.getUTCMonth() !== m - 1 || check.getUTCDate() !== d) return null
  return [y, m, d]
}

/** "18 Dec", short enough for a poster badge. */
export function shortDay(raw: string | null | undefined): string | null {
  const p = parts(raw)
  return p ? `${p[2]} ${MONTHS[p[1] - 1]}` : null
}

/** "18 Dec 2026". */
export function fullDay(raw: string | null | undefined): string | null {
  const p = parts(raw)
  return p ? `${p[2]} ${MONTHS[p[1] - 1]} ${p[0]}` : null
}
