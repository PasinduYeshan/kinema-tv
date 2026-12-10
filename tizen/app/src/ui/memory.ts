// What each screen on the stack had focused, so coming back lands where you left.
import { getCurrentFocusKey } from '@noriginmedia/norigin-spatial-navigation'

const focusByEntry = new Map<number, string>()

export function rememberFocus(entryId: number): void {
  const key = getCurrentFocusKey()
  if (key && key !== 'SN:ROOT') focusByEntry.set(entryId, key)
}

export function recalledFocus(entryId: number): string | null {
  return focusByEntry.get(entryId) ?? null
}

export function forget(entryId: number): void {
  focusByEntry.delete(entryId)
}
