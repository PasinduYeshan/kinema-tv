// Navigation: a stack of screens held in memory. Routes carry objects, never
// URLs, so a debrid link is never in a route string.
import { createContext, useCallback, useContext, useEffect, useMemo, useRef, useState, type ReactNode } from 'react'
import type { Category, Kind, PlayTarget, TitleRef } from '../model/models'
import type { PlayRequest, Switched } from '../data/playback'
import { isBack } from '../platform'
import type { Track } from '../rules/tracks'
import { forget, recalledFocus, rememberFocus } from './memory'
import { setFocus } from './focus'

export type Route =
  | { name: 'home' }
  | { name: 'detail'; title: TitleRef }
  | { name: 'resume'; title: TitleRef }
  | { name: 'sources'; target: PlayTarget; autoPlay?: boolean; listOnly?: boolean; switched?: Switched; fromStart?: boolean; carried?: Track[] }
  | { name: 'player'; request: PlayRequest }
  | { name: 'category'; category: Category; kind: Kind | null }
  | { name: 'search' }

export interface Entry {
  id: number
  route: Route
}

interface Nav {
  stack: Entry[]
  push(route: Route): void
  /** Replaces the top screen. */
  replace(route: Route): void
  pop(): void
  /** Pops screens until [name] is on top (or only Home is left). */
  popTo(name: Route['name']): void
}

const NavContext = createContext<Nav | null>(null)

export function useNav(): Nav {
  const nav = useContext(NavContext)
  if (!nav) throw new Error('useNav outside NavProvider')
  return nav
}

let nextId = 1

export function NavProvider({ children, initial = [] }: { children: ReactNode; initial?: Route[] }) {
  const [stack, setStack] = useState<Entry[]>(() => [{ name: 'home' } as Route, ...initial].map((route) => ({ id: nextId++, route })))
  const nav = useMemo<Nav>(
    () => ({
      stack,
      push: (route) => {
        const top = stack[stack.length - 1]
        if (top) rememberFocus(top.id)
        setStack((s) => [...s, { id: nextId++, route }])
      },
      replace: (route) =>
        setStack((s) => {
          const top = s[s.length - 1]
          if (top) forget(top.id)
          return [...s.slice(0, -1), { id: nextId++, route }]
        }),
      pop: () =>
        setStack((s) => {
          if (s.length <= 1) return s
          forget(s[s.length - 1]!.id)
          return s.slice(0, -1)
        }),
      popTo: (name) =>
        setStack((s) => {
          let i = s.length - 1
          while (i > 0 && s[i]!.route.name !== name) forget(s[i--]!.id)
          return s.slice(0, i + 1)
        }),
    }),
    [stack],
  )
  return <NavContext.Provider value={nav}>{children}</NavContext.Provider>
}

// ---- Back: the most recently registered handler that is on gets it first. ----

type BackHandler = () => boolean | void
const handlers: { id: number; fn: { current: BackHandler } }[] = []
let handlerId = 0

/**
 * Handles Back while [enabled]. Handlers registered later (a dialog over a
 * screen) go first. Return false to let the next one have it.
 */
export function useBack(fn: BackHandler, enabled = true) {
  const ref = useRef(fn)
  ref.current = fn
  useEffect(() => {
    if (!enabled) return
    const entry = { id: handlerId++, fn: ref }
    handlers.push(entry)
    return () => {
      const i = handlers.indexOf(entry)
      if (i >= 0) handlers.splice(i, 1)
    }
  }, [enabled])
}

/** Listens for Back. With no handler taking it, [fallback] runs (closing the screen). */
export function useBackKey(fallback: () => void) {
  const fallbackRef = useRef(fallback)
  fallbackRef.current = fallback
  const onKey = useCallback((e: KeyboardEvent) => {
    if (!isBack(e)) return
    e.preventDefault()
    e.stopPropagation()
    for (let i = handlers.length - 1; i >= 0; i--) {
      if (handlers[i]!.fn.current() !== false) return
    }
    fallbackRef.current()
  }, [])
  useEffect(() => {
    window.addEventListener('keydown', onKey, true)
    return () => window.removeEventListener('keydown', onKey, true)
  }, [onKey])
}

// ---- The screen being drawn, and where its focus starts. ----

export const EntryContext = createContext<number>(0)

/**
 * False while a tab's screen comes up because focus moved along the top bar: the
 * screen must leave focus on the bar then. True when the top bar itself opens.
 */
export const TakesFocus = createContext(true)

/** useScreenFocus for a tab's screen: only when the tabs open, not when moving between them. */
export function useTabFocus(start: string | null, deps: unknown[] = []) {
  const take = useContext(TakesFocus)
  useScreenFocus(take ? start : null, deps)
}

/**
 * Focus for a screen as it opens: where it was when another screen went over it,
 * else [start]. Call again with a new [start] (deps) once the content it names exists.
 */
export function useScreenFocus(start: string | null, deps: unknown[] = []) {
  const entry = useContext(EntryContext)
  const done = useRef(false)
  useEffect(() => {
    if (done.current || !start) return
    const t = window.setTimeout(() => {
      const recalled = recalledFocus(entry)
      setFocus(recalled ?? start)
      done.current = true
    }, 30)
    return () => clearTimeout(t)
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [start, ...deps])
}
