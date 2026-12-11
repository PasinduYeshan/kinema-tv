// Remote focus on top of norigin-spatial-navigation: focusable items with click on
// release and hold-to-act, groups, and scrolling the focused item into view.
import {
  doesFocusableExist,
  FocusContext,
  getCurrentFocusKey,
  init,
  setFocus as librarySetFocus,
  useFocusable,
  type FocusableComponentLayout,
} from '@noriginmedia/norigin-spatial-navigation'
import { createContext, useContext, useEffect, useRef, type CSSProperties, type ReactNode } from 'react'

init({ debug: false, visualDebug: false, useGetBoundingClientRect: true, distanceCalculationMethod: 'center' })

let pending: number | null = null

/**
 * Moves focus to [key]. When that item isn't drawn yet, as happens on the TV, which
 * renders slower than a computer, it tries again for half a second instead of
 * leaving nothing focused. A newer call cancels an older one still waiting.
 */
export function setFocus(key: string): void {
  if (pending != null) clearTimeout(pending)
  pending = null
  let tries = 10
  const attempt = () => {
    pending = null
    if (doesFocusableExist(key)) return librarySetFocus(key)
    if (--tries > 0) pending = window.setTimeout(attempt, 50)
  }
  attempt()
}

const ARROWS = new Set([37, 38, 39, 40, 13])
/** Live list of focused items: reading its length costs nothing, unlike a selector query on every key. */
const focusedNodes: HTMLCollectionOf<Element> | null = typeof document !== 'undefined' ? document.getElementsByClassName('focused') : null

/**
 * A safety net: an arrow or OK with nothing focused (the focused item went away)
 * focuses the item nearest the top left of the screen on top, rather than leaving
 * the remote dead until Back.
 */
export function rescueLostFocus(ev: KeyboardEvent): void {
  if (!ARROWS.has(ev.keyCode)) return
  const current = getCurrentFocusKey()
  if (current && doesFocusableExist(current) && focusedNodes && focusedNodes.length > 0) return
  const screens = document.querySelectorAll('.screen')
  const top = screens[screens.length - 1] ?? document.body
  let best: { key: string; score: number } | null = null
  for (const el of top.querySelectorAll<HTMLElement>('.focusable:not(.disabled)[data-focus-key]')) {
    const r = el.getBoundingClientRect()
    if (r.width === 0 || r.height === 0 || r.bottom < 0 || r.top > window.innerHeight) continue
    const score = Math.max(0, r.top) * 4 + Math.max(0, r.left)
    if (!best || score < best.score) best = { key: el.dataset.focusKey!, score }
  }
  if (!best) return
  ev.preventDefault()
  ev.stopImmediatePropagation()
  librarySetFocus(best.key)
}

/**
 * Arrow handlers of the groups around a focusable. The library asks only the focused
 * item; a group's onArrow runs after the item's own lets the key through.
 */
const GroupArrow = createContext<(direction: string) => boolean>(() => true)

/**
 * False inside a screen kept drawn but hidden (a tab not shown). Groups there can't take
 * focus, so the remote never lands on something out of sight. Items don't read it: each
 * hidden tab sits in its own group, and only that group changes, so showing a tab
 * doesn't re-render every poster in it (hundreds of renders on the TV).
 */
export const FocusActive = createContext(true)

/** OK held this long is a hold, not a press. */
export const HOLD_MS = 600

interface FocusableProps {
  focusKey?: string
  onClick?: () => void
  /** OK held for HOLD_MS. Key repeats while held are ignored; the next hold needs a fresh press. */
  onHold?: () => void
  onFocus?: () => void
  onBlur?: () => void
  onArrow?: (direction: string) => boolean
  disabled?: boolean
  className?: string
  style?: CSSProperties
  children: ReactNode | ((focused: boolean) => ReactNode)
  /** How the focused item scrolls into view; 'none' leaves scrolling to the caller. */
  scroll?: Scroll
}

type Scroll = 'nearest' | 'center' | 'none' | ((node: HTMLElement) => void)

function scrollIntoView(node: HTMLElement | null, how: Scroll) {
  if (!node || how === 'none') return
  if (typeof how === 'function') how(node)
  else node.scrollIntoView({ block: how, inline: 'nearest' })
}

export function Focusable({ focusKey, onClick, onHold, onFocus, onBlur, onArrow, disabled, className, style, children, scroll = 'nearest' }: FocusableProps) {
  const groupArrow = useContext(GroupArrow)
  const press = useRef<{ started: boolean; held: boolean; timer: number | null }>({ started: false, held: false, timer: null })
  const handlers = useRef({ onClick, onHold, onFocus, onBlur, onArrow })
  handlers.current = { onClick, onHold, onFocus, onBlur, onArrow }

  const { ref, focused, focusKey: key } = useFocusable({
    focusKey,
    focusable: !disabled,
    onEnterPress: (_props, details) => {
      // A held key repeats keydown; only the first counts.
      if ((details.pressedKeys?.enter ?? 1) > 1 || press.current.started) return
      press.current = { started: true, held: false, timer: null }
      if (handlers.current.onHold) {
        press.current.timer = window.setTimeout(() => {
          press.current.held = true
          handlers.current.onHold?.()
        }, HOLD_MS)
      }
    },
    onEnterRelease: () => {
      const p = press.current
      if (p.timer != null) clearTimeout(p.timer)
      const wasPress = p.started && !p.held
      press.current = { started: false, held: false, timer: null }
      if (wasPress) handlers.current.onClick?.()
    },
    onFocus: (layout: FocusableComponentLayout) => {
      scrollIntoView(layout.node, scroll)
      handlers.current.onFocus?.()
    },
    onBlur: () => {
      handlers.current.onBlur?.()
      if (press.current.timer != null) clearTimeout(press.current.timer)
      press.current = { started: false, held: false, timer: null }
    },
    onArrowPress: (direction) => (handlers.current.onArrow?.(direction) ?? true) && groupArrow(direction),
  })

  return (
    <div
      ref={ref}
      className={`focusable ${focused ? 'focused' : ''} ${disabled ? 'disabled' : ''} ${className ?? ''}`}
      data-focus-key={key}
      style={style}
      onClick={() => !disabled && onClick?.()}
    >
      {typeof children === 'function' ? children(focused) : children}
    </div>
  )
}

interface GroupProps {
  focusKey?: string
  className?: string
  style?: CSSProperties
  children: ReactNode
  /** Remember the last focused child and return to it. */
  remember?: boolean
  /** Arrow keys never leave this group (a screen, a dialog). */
  boundary?: boolean
  preferredChild?: string
  /** Runs for an arrow key on any item inside, after the item's own handler lets it through. Return false to take it. */
  onArrow?: (direction: string) => boolean
}

export function Group({ focusKey, className, style, children, remember = true, boundary, preferredChild, onArrow }: GroupProps) {
  const active = useContext(FocusActive)
  const { ref, focusKey: key } = useFocusable({
    focusKey,
    focusable: active,
    saveLastFocusedChild: remember,
    trackChildren: false,
    isFocusBoundary: boundary,
    preferredChildFocusKey: preferredChild,
  })
  const parent = useContext(GroupArrow)
  const own = useRef(onArrow)
  own.current = onArrow
  const arrow = useRef((direction: string) => (own.current?.(direction) ?? true) && parent(direction)).current
  return (
    <FocusContext.Provider value={key}>
      <GroupArrow.Provider value={arrow}>
        <div ref={ref} className={className} style={style}>
          {children}
        </div>
      </GroupArrow.Provider>
    </FocusContext.Provider>
  )
}

/** [setFocus] after [ms], once the render that draws [key] has happened. */
export const setFocusLater = (key: string, ms = 30): number => window.setTimeout(() => setFocus(key), ms)

/** Puts focus on [key] once, after the first render that has it, and again when [key] or [deps] change. */
export function useInitialFocus(key: string | null, deps: unknown[] = [], ms = 30) {
  useEffect(() => {
    if (!key) return
    const t = setFocusLater(key, ms)
    return () => clearTimeout(t)
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [key, ...deps])
}
