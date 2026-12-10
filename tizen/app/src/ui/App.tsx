// The root: the top bar (Search, then Home, Shows, Movies, Watchlist and Settings), and the screens over it.
import { memo, useCallback, useContext, useEffect, useLayoutEffect, useMemo, useRef, useState } from 'react'
import { flushSync } from 'react-dom'
import { APP_MARK, APP_NAME } from '../app'
import { doesFocusableExist, getCurrentFocusKey } from '@noriginmedia/norigin-spatial-navigation'
import { exitApp, onTv } from '../platform'
import { ConfirmDialog } from './components'
import { FocusActive, Focusable, Group, setFocus } from './focus'
import { Icon } from './icons'
import { EntryContext, NavProvider, TakesFocus, useBack, useBackKey, useNav, type Entry, type Route } from './nav'
import { recalledFocus } from './memory'
import { HomeScreen } from './screens/Home'
import { BrowseScreen } from './screens/Browse'
import { CategoryScreen } from './screens/Category'
import { LibraryScreen, libraryEntry } from './screens/Library'
import { SearchScreen } from './screens/Search'
import { SettingsScreen, settingsEntry } from './screens/Settings'
import { DetailScreen } from './screens/Detail'
import { ResumeScreen } from './screens/Resume'
import { SourcesScreen } from './screens/Sources'
import { PlayerScreen } from './screens/Player'

/** Browser preview only (npm run dev): #player opens the player on the stand-in engine. */
function previewRoutes(): Route[] {
  if (!import.meta.env.DEV || onTv || location.hash !== '#player') return []
  const title = { id: 'tt0903747', kind: 'Series' as const, name: 'Breaking Bad', year: '2008' }
  const stream = { infoHash: '0'.repeat(40), name: 'Breaking.Bad.S01E01.1080p.BluRay.x264', cinema: false }
  return [{ name: 'player', request: { target: { title, season: 1, episode: 1 }, url: 'about:blank', stream, fileName: 'preview.mkv', fallbacks: [], triedBefore: 0, failed: [] } }]
}

export function App() {
  return (
    <NavProvider initial={previewRoutes()}>
      <Screens />
    </NavProvider>
  )
}

/**
 * The bottom screen (the tabs) stays drawn under the others, hidden, so Back to it only
 * shows it again instead of building Home and its rows anew, which is slow on the TV.
 * Not while the player is open: the TV needs that memory for the video decoder, so the
 * tabs are let go and built again (with their place and focus) when you come back.
 * Only the top screen of the rest is drawn.
 */
function Screens() {
  const nav = useNav()
  useBackKey(nav.pop)
  const root = nav.stack[0]!
  const top = nav.stack[nav.stack.length - 1]!
  const playing = nav.stack.some((e) => e.route.name === 'player')
  return (
    <>
      {!playing && <KeptScreen key={root.id} entry={root} active={top.id === root.id} />}
      {top.id !== root.id && (
        <EntryContext.Provider value={top.id}>
          <Screen key={top.id} entry={top} />
        </EntryContext.Provider>
      )}
    </>
  )
}

/** Hidden but kept: no paint, and its layout is kept for when it shows again. */
const KEPT_HIDDEN = { contentVisibility: 'hidden' } as const

/**
 * A screen kept drawn while others cover it. Covered, it can't take focus or Back; shown
 * again, it gets back the item it had focused.
 */
const KeptScreen = memo(function KeptScreen({ entry, active }: { entry: Entry; active: boolean }) {
  const was = useRef(active)
  useEffect(() => {
    if (active && !was.current) {
      const key = recalledFocus(entry.id)
      if (key) setFocus(key)
    }
    was.current = active
  }, [active, entry.id])
  return (
    <div className="kept-screen" style={active ? undefined : KEPT_HIDDEN}>
      <FocusActive.Provider value={active}>
        <EntryContext.Provider value={entry.id}>
          <Screen entry={entry} />
        </EntryContext.Provider>
      </FocusActive.Provider>
    </div>
  )
})

function Screen({ entry }: { entry: Entry }) {
  const r = entry.route
  switch (r.name) {
    case 'home':
      return <Tabs />
    case 'detail':
      return <DetailScreen title={r.title} />
    case 'resume':
      return <ResumeScreen title={r.title} />
    case 'sources':
      return <SourcesScreen target={r.target} autoPlay={r.autoPlay} listOnly={r.listOnly} switched={r.switched} fromStart={r.fromStart} carried={r.carried} />
    case 'player':
      return <PlayerScreen request={r.request} />
    case 'category':
      return <CategoryScreen category={r.category} kind={r.kind} />
    case 'search':
      return <SearchScreen />
  }
}

type Tab = 'home' | 'shows' | 'movies' | 'library' | 'settings'
const TABS: { key: Tab; label: string }[] = [
  { key: 'home', label: 'Home' },
  { key: 'shows', label: 'Shows' },
  { key: 'movies', label: 'Movies' },
  { key: 'library', label: 'Watchlist' },
  { key: 'settings', label: 'Settings' },
]

/** Which tab shows; kept while other screens are over the top bar. */
let currentTab: Tab = 'home'
/** Set by "Open Settings" elsewhere; the top bar moves to that tab when it next shows. */
export function openTab(tab: Tab) {
  currentTab = tab
}

/** Each tab keeps its own scroll position and the item focused last while you move between tabs. */
const scrollByTab: Partial<Record<Tab, number>> = {}
const focusByTab: Partial<Record<Tab, string>> = {}
const inBar = (key: string) => key.startsWith('tab-') || key === 'topbar-search'

/** Focus resting this long on a tab shows its screen, so passing tabs on the way doesn't draw each one. */
const SHOW_AFTER_MS = 150
/**
 * Tabs whose screens stay drawn (hidden) once opened, so coming back is instant. That
 * includes Settings: a sign-in it is waiting on carries on, and finishes, while you are
 * on another tab.
 */
const KEPT: ReadonlySet<Tab> = new Set<Tab>(['home', 'shows', 'movies', 'library', 'settings'])
/** Drawn in the background, in this order, once the remote is idle for PREDRAW_IDLE_MS. */
const PREDRAW: readonly Tab[] = ['shows', 'movies', 'library', 'settings', 'home']
const PREDRAW_IDLE_MS = 1500

function Tabs() {
  const nav = useNav()
  // False while another screen covers the tabs (they stay drawn, hidden, under it).
  const active = useContext(FocusActive)
  const activeRef = useRef(active)
  activeRef.current = active
  // [tab] follows focus along the bar at once; [shown] is the screen drawn under it, which
  // follows once focus rests on a tab (or at once on Down or a pick).
  const [tab, setTab] = useState<Tab>(currentTab)
  const [shown, setShownState] = useState<Tab>(currentTab)
  const [opened, setOpened] = useState<ReadonlySet<Tab>>(() => new Set([currentTab]))
  const [barFocused, setBarFocused] = useState(false)
  const [confirmExit, setConfirmExit] = useState(false)
  // The tab the bar opened on takes focus (or gets back what it had); once you move
  // along the bar, each tab shown leaves focus on the bar.
  const moved = useRef(false)
  const content = useRef<HTMLDivElement>(null)
  const showTimer = useRef<number | null>(null)
  const shownRef = useRef(shown)
  shownRef.current = shown

  const cancelShow = () => {
    if (showTimer.current != null) clearTimeout(showTimer.current)
    showTimer.current = null
  }
  useEffect(() => cancelShow, [])
  const show = (t: Tab) => {
    cancelShow()
    if (KEPT.has(t)) setOpened((o) => (o.has(t) ? o : new Set(o).add(t)))
    setShownState(t)
  }
  /** Shows [t]'s screen now, drawn before this returns (for a key that needs its items). */
  const showNow = (t: Tab) => {
    if (shownRef.current === t && showTimer.current == null) return
    flushSync(() => show(t))
  }

  // Tabs not opened yet are drawn (hidden) in the background once the remote has been
  // idle a moment, one at a time, so even a first visit only has to show the tab.
  const openedRef = useRef(opened)
  openedRef.current = opened
  useEffect(() => {
    let lastKey = performance.now()
    const onKey = () => (lastKey = performance.now())
    window.addEventListener('keydown', onKey, true)
    let timer: number | null = null
    const next = () => {
      timer = null
      const todo = PREDRAW.find((t) => !openedRef.current.has(t))
      if (!todo) return
      const quiet = performance.now() - lastKey
      if (quiet < PREDRAW_IDLE_MS) {
        timer = window.setTimeout(next, PREDRAW_IDLE_MS - quiet)
        return
      }
      setOpened((o) => (o.has(todo) ? o : new Set(o).add(todo)))
      timer = window.setTimeout(next, PREDRAW_IDLE_MS)
    }
    timer = window.setTimeout(next, PREDRAW_IDLE_MS * 2)
    return () => {
      window.removeEventListener('keydown', onKey, true)
      if (timer != null) clearTimeout(timer)
    }
  }, [])

  // What the tab had focused, noted before each key moves it.
  useEffect(() => {
    const note = () => {
      if (!activeRef.current) return
      const key = getCurrentFocusKey()
      if (key && key !== 'SN:ROOT' && !inBar(key) && !key.startsWith('dialog')) focusByTab[currentTab] = key
    }
    window.addEventListener('keydown', note, true)
    return () => window.removeEventListener('keydown', note, true)
  }, [])
  useLayoutEffect(() => {
    if (content.current) content.current.scrollTop = scrollByTab[shown] ?? 0
  }, [shown])

  // Back in a tab goes to the top bar; Back in the top bar asks before leaving.
  useBack(() => {
    if (barFocused) setConfirmExit(true)
    else {
      content.current?.scrollTo(0, 0)
      scrollByTab[tab] = 0
      delete focusByTab[tab]
      setFocus(`tab-${tab}`)
    }
  }, !confirmExit && active)
  /** Selects [t]; its screen shows after [delay] ms, or now. */
  const pick = (t: Tab, delay = 0) => {
    if (t !== currentTab) moved.current = true
    currentTab = t
    setTab(t)
    if (t === shownRef.current) return cancelShow()
    if (delay <= 0) return show(t)
    cancelShow()
    showTimer.current = window.setTimeout(() => {
      showTimer.current = null
      show(t)
    }, delay)
  }
  const pickRef = useRef(pick)
  pickRef.current = pick
  /** Down from a tab: where that tab's content starts, or what it had focused. */
  const down = (t: Tab): boolean => {
    showNow(t)
    const target = t === 'settings' ? settingsEntry() : t === 'library' ? libraryEntry() : focusByTab[t]
    if (target && doesFocusableExist(target)) {
      setFocus(target)
      return false
    }
    // Nothing to focus in it yet (its rows still loading): stay on the bar, rather than
    // focusing the empty tab and showing nothing focused.
    if (t !== 'settings' && !document.querySelector('#tab-content > .tab-screen:not([style*="hidden"]) .focusable')) return false
    return true
  }
  const onBrowse = useCallback(() => {
    pickRef.current('home')
    setFocus('tab-home')
  }, [])
  const barFocus = {
    onFocus: () => setBarFocused(true),
    onBlur: () => setBarFocused(false),
  }
  // Built while another screen covers it (after the player let it go), it leaves focus alone.
  const takesFocus = !moved.current && active
  return (
    <div className="screen">
      <Group focusKey="topbar" className="topbar" preferredChild={`tab-${tab}`} remember={false}>
        <span className="brand">
          <img className="brand-mark" src={APP_MARK} alt="" />
          {APP_NAME}
        </span>
        <Focusable focusKey="topbar-search" className="topbar-search" onClick={() => nav.push({ name: 'search' })} scroll="none" {...barFocus}>
          <Icon name="search" size={44} />
        </Focusable>
        {TABS.map((t) => (
          <Focusable
            key={t.key}
            focusKey={`tab-${t.key}`}
            className={`tab ${tab === t.key ? 'selected' : ''}`}
            // A focused tab selects itself, as on Android; its screen follows once focus rests there.
            onFocus={() => {
              setBarFocused(true)
              pick(t.key, SHOW_AFTER_MS)
            }}
            onBlur={() => setBarFocused(false)}
            onArrow={(dir) => (dir === 'down' ? down(t.key) : true)}
            scroll="none"
          >
            {t.label}
          </Focusable>
        ))}
      </Group>
      <div className="scroll" id="tab-content" ref={content} onScroll={(e) => (scrollByTab[shown] = e.currentTarget.scrollTop)}>
        {TABS.map(({ key: t }) =>
          t === shown || (KEPT.has(t) && opened.has(t)) ? (
            <TabPane key={t} tab={t} visible={t === shown} takesFocus={takesFocus && t === shown} onBrowse={onBrowse} />
          ) : null,
        )}
      </div>
      {confirmExit && (
        <ConfirmDialog
          icon="logout"
          title={`Leave ${APP_NAME}?`}
          body="Your place in anything you were watching is saved."
          first="Keep watching"
          onFirst={() => setConfirmExit(false)}
          second="Exit"
          onSecond={exitApp}
          onDismiss={() => setConfirmExit(false)}
        />
      )}
    </div>
  )
}

/**
 * A hidden tab keeps its layout (content-visibility: hidden skips it but keeps what was
 * worked out), so showing it again only paints. display: none threw the layout away, and
 * the TV spent a few hundred ms building it again on every switch. Its size is 0.
 */
const PANE_HIDDEN = { contentVisibility: 'hidden', height: 0, overflow: 'hidden' } as const

/**
 * Up from a tab's first row goes to its tab in the top bar. The library can't find the
 * bar on its own from inside the tab's group: scrolled content reaches under the bar,
 * so the group isn't below it.
 */
const upToBar = (tab: Tab) => (direction: string): boolean => {
  if (direction !== 'up') return true
  const focused = document.querySelector<HTMLElement>('#tab-content .focusable.focused')
  const pane = focused?.closest('.tab-screen')
  const first = pane?.querySelector<HTMLElement>('.focusable')
  if (!focused || !first || focused.getBoundingClientRect().top > first.getBoundingClientRect().top + 8) return true
  setFocus(`tab-${tab}`)
  return false
}

/**
 * One tab's screen. Hidden ones stay drawn but out of layout (display: none) and out of
 * focus, and don't render again while the top bar changes.
 */
const TabPane = memo(function TabPane({ tab, visible, takesFocus, onBrowse }: { tab: Tab; visible: boolean; takesFocus: boolean; onBrowse: () => void }) {
  const uncovered = useContext(FocusActive)
  // Made once per tab: showing or hiding the pane re-renders only what reads the two contexts below.
  const screen = useMemo(() => {
    switch (tab) {
      case 'home':
        return <HomeScreen />
      case 'shows':
        return <BrowseScreen kind="Series" />
      case 'movies':
        return <BrowseScreen kind="Movie" />
      case 'library':
        return <LibraryScreen onBrowse={onBrowse} />
      case 'settings':
        return <SettingsScreen />
    }
  }, [tab, onBrowse])
  // The tab is one focus group: hiding it turns off only that group, so its items stay
  // as they are (no re-render) and arrows can't reach them.
  return (
    <FocusActive.Provider value={visible && uncovered}>
      <TakesFocus.Provider value={takesFocus}>
        <Group focusKey={`pane-${tab}`} className={tab === 'settings' ? 'tab-screen fill' : 'tab-screen'} style={visible ? undefined : PANE_HIDDEN} onArrow={upToBar(tab)}>
          {screen}
        </Group>
      </TakesFocus.Provider>
    </FocusActive.Provider>
  )
})
