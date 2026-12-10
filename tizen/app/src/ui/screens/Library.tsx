// Port of HomeScreens.kt's LibraryScreen (the Watchlist tab): titles the user saved,
// with where each one stands, and the watch history under its days.
import { useEffect, useMemo, useState } from 'react'
import type { Kind, TitleDetail, TitleRef } from '../../model/models'
import type { HistoryEntry, LibraryData } from '../../data/library'
import { episodeLabel, fraction, historyDay, historyStatus, lastPlayed, leftMs, releasedRecently, resumePoint, timeLeft } from '../../data/watchState'
import { Button, ConfirmDialog, Message, PosterCard, posterSrc, type PosterInfo } from '../components'
import { Focusable, Group, setFocus } from '../focus'
import { useNav, useTabFocus } from '../nav'
import { catalog, library } from '../services'
import { useStore } from '../store'
import { continuePoint } from './Detail'
import '../browse.css'

/** What the Watchlist tab asks of the library beyond what every build has; missing ones are left out. */
interface LibraryExtras {
  clearHistory?: () => void
}
const extras = library as unknown as LibraryExtras

/**
 * Where a saved title stands, for the Watchlist tab: the unfinished episode and
 * time left, else the next episode (marked when it came out in the last two
 * weeks), else Watched or Not started. [detail] is null until it loads.
 */
export function watchlistInfo(d: LibraryData, title: TitleRef, detail: TitleDetail | null, nowMs: number): PosterInfo {
  const resume = resumePoint(d, title.id)
  const last = lastPlayed(d, title.id)
  const left = resume ? leftMs(resume) : null
  if (title.kind === 'Movie') {
    if (resume) return { progress: fraction(resume), caption: left != null ? timeLeft(left) : null }
    return { caption: last?.watched ? 'Watched' : 'Not started' }
  }
  if (!last) return { caption: 'Not started' }
  const at = detail ? continuePoint(detail, d) : null
  if (resume && (!at || (at.season === resume.season && at.episode === resume.episode))) {
    const caption = [episodeLabel(resume.season, resume.episode), left != null ? timeLeft(left) : null].filter(Boolean).join(' · ')
    return { progress: fraction(resume), caption }
  }
  if (at) {
    const released = detail?.episodes.find((e) => e.season === at.season && e.episode === at.episode)?.released
    const fresh = releasedRecently(released, nowMs)
    return { badge: fresh ? 'New episode' : null, highlight: fresh, caption: `Next: ${episodeLabel(at.season, at.episode)}` }
  }
  const lastLabel = episodeLabel(last.season, last.episode)
  return { caption: detail ? 'Watched' : lastLabel ? `Last: ${lastLabel}` : null }
}

type View = 'All' | 'Shows' | 'Movies' | 'History'
const VIEWS: { key: View; kind: Kind | null }[] = [
  { key: 'All', kind: null },
  { key: 'Shows', kind: 'Series' },
  { key: 'Movies', kind: 'Movie' },
  { key: 'History', kind: null },
]

/** The view shown; kept while you move between tabs and open titles. */
let currentView: View | null = null
/** Whether the tab shows only "Your watchlist is empty". */
let emptyNow = false

const chipKey = (v: View) => `library-view-${v}`

/** Down from the top bar lands on the selected chip, not on a poster below the tab. */
export const libraryEntry = () => (emptyNow ? 'library-browse' : chipKey(currentView ?? 'All'))

/** "21:04", in the TV's own clock format. */
const historyTime = (at: number) => new Date(at).toLocaleTimeString([], { hour: 'numeric', minute: '2-digit' })

export function LibraryScreen({ onBrowse }: { onBrowse: () => void }) {
  const nav = useNav()
  const lib = useStore(library)
  const saved = useMemo(() => lib.titles.map((t) => t.title), [lib])
  const empty = saved.length === 0 && lib.history.length === 0
  emptyNow = empty
  const [view, setViewState] = useState<View>(() => (currentView ??= saved.length === 0 ? 'History' : 'All'))
  const setView = (v: View) => {
    currentView = v
    setViewState(v)
  }
  const [confirmClear, setConfirmClear] = useState(false)
  const open = (t: TitleRef) => nav.push({ name: 'detail', title: t })

  // Show details give the next episode and its release date; usually cached.
  const [details, setDetails] = useState<Record<string, TitleDetail>>(() => {
    const known: Record<string, TitleDetail> = {}
    for (const t of saved) {
      const d = t.kind === 'Series' ? catalog.knownDetail(t) : null
      if (d) known[t.id] = d
    }
    return known
  })
  const seriesIds = saved.filter((t) => t.kind === 'Series').map((t) => t.id).join(',')
  useEffect(() => {
    let live = true
    void (async () => {
      for (const t of saved) {
        if (!live) return
        if (t.kind !== 'Series' || details[t.id]) continue
        try {
          const d = await catalog.detail(t)
          if (live) setDetails((m) => ({ ...m, [t.id]: d }))
        } catch {
          /* shown without the next episode */
        }
      }
    })()
    return () => {
      live = false
    }
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [seriesIds])
  const now = useMemo(() => Date.now(), [])

  useTabFocus(empty ? 'library-browse' : chipKey(view), [empty])

  if (empty) {
    return (
      <Message
        title="Your watchlist is empty"
        body="Open a title and press Watchlist to keep it here. What you watch is listed here too."
        action="Browse titles"
        onAction={onBrowse}
        focusKey="library-browse"
      />
    )
  }

  const kindOf = VIEWS.find((v) => v.key === view)?.kind ?? null
  const shown = saved.filter((t) => kindOf == null || t.kind === kindOf)
  const count = (kind: Kind | null) => saved.filter((t) => kind == null || t.kind === kind).length

  return (
    <div className={`library-inner ${view === 'History' ? 'history' : ''}`}>
      <Group className="chip-row" focusKey="library-chips" remember={false}>
        {VIEWS.map((v) => (
          <ChipWithDivider key={v.key} divider={v.key === 'History'}>
            <Focusable
              focusKey={chipKey(v.key)}
              className={`chip ${view === v.key ? 'selected' : ''}`}
              onClick={() => setView(v.key)}
              // The chips stay at the top: going up to them shows the top of the list.
              scroll={(node) => node.closest('.scroll')?.scrollTo(0, 0)}
            >
              {v.key === 'History' ? 'History' : `${v.key} · ${count(v.kind)}`}
            </Focusable>
          </ChipWithDivider>
        ))}
      </Group>
      {view === 'History' ? (
        <History lib={lib} now={now} open={open} onClear={extras.clearHistory ? () => setConfirmClear(true) : null} />
      ) : (
        <>
          {shown.length === 0 && (
            <p className="library-note">
              {view === 'Movies'
                ? 'No movies in your watchlist yet.'
                : view === 'Shows'
                  ? 'No shows in your watchlist yet.'
                  : 'Your watchlist is empty. Open a title and press Watchlist to keep it here.'}
            </p>
          )}
          {shown.length > 0 && (
            <Group className="watchlist-grid" focusKey="library-grid">
              {shown.map((t) => (
                <PosterCard key={t.id} focusKey={`library:${t.id}`} title={t} onClick={() => open(t)} info={watchlistInfo(lib, t, details[t.id] ?? null, now)} />
              ))}
            </Group>
          )}
        </>
      )}
      {confirmClear && (
        <ConfirmDialog
          icon="close"
          title="Clear watch history?"
          body="The list is emptied. Where you are in each title, and what is marked watched, stay."
          first="Cancel"
          onFirst={() => setConfirmClear(false)}
          second="Clear history"
          onSecond={() => {
            setConfirmClear(false)
            extras.clearHistory?.call(library)
            // The button is gone with the list: keep focus on the History chip.
            window.setTimeout(() => setFocus(chipKey('History')), 30)
          }}
          onDismiss={() => setConfirmClear(false)}
        />
      )}
    </div>
  )
}

function ChipWithDivider({ divider, children }: { divider: boolean; children: React.ReactNode }) {
  return (
    <>
      {divider && <span className="chip-divider hairline-tone" />}
      {children}
    </>
  )
}

/** The watch history under its day headings, newest first, with Clear at the top. */
function History({ lib, now, open, onClear }: { lib: LibraryData; now: number; open: (t: TitleRef) => void; onClear: (() => void) | null }) {
  const days = useMemo(() => {
    const out: [string, HistoryEntry[]][] = []
    for (const e of lib.history) {
      const day = historyDay(e.at, now)
      const last = out[out.length - 1]
      if (last && last[0] === day) last[1].push(e)
      else out.push([day, [e]])
    }
    return out
  }, [lib.history, now])
  if (!lib.history.length) {
    return <p className="library-note" style={{ paddingTop: 36 }}>Nothing watched yet. Titles you play are listed here with the day and time.</p>
  }
  return (
    <Group className="col" focusKey="library-history">
      {onClear && (
        <Group className="history-clear row">
          <Button label="Clear history" focusKey="library-clear" onClick={onClear} />
        </Group>
      )}
      {days.map(([day, entries]) => (
        <section key={day}>
          <h2 className="history-day">{day}</h2>
          {entries.map((e) => (
            <HistoryRow key={`${e.title.id}:${e.season}:${e.episode}`} e={e} lib={lib} open={open} />
          ))}
        </section>
      ))}
    </Group>
  )
}

/** One history line: a small poster, the name and episode, where it stands, and the time. */
function HistoryRow({ e, lib, open }: { e: HistoryEntry; lib: LibraryData; open: (t: TitleRef) => void }) {
  const line = [episodeLabel(e.season, e.episode), historyStatus(lib, e)].filter(Boolean).join(' · ')
  return (
    <Focusable focusKey={`history:${e.title.id}:${e.season ?? ''}:${e.episode ?? ''}`} className="history-row" onClick={() => open(e.title)}>
      <span className="history-thumb">{e.title.poster && <img src={posterSrc(e.title.poster)} alt="" loading="lazy" decoding="async" />}</span>
      <span className="history-text">
        <span className="history-name">{e.title.name}</span>
        {line && <span className="history-line">{line}</span>}
      </span>
      <span className="history-time">{historyTime(e.at)}</span>
    </Focusable>
  )
}
