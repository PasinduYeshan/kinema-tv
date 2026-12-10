// Port of SourcesScreen.kt: pick one stream to play. The list, the liked release
// first, auto-pick per Play mode, fallbacks, and the quality and audio filters.
import { useEffect, useMemo, useRef, useState } from 'react'
import { APP_NAME } from '../../app'
import { ownLanguage, type PlayTarget, type StreamCandidate, type TitleDetail } from '../../model/models'
import { audioChoices, audioGroup, audioLanguages, builtInAudio, fallbacks, pickBest, qualityRank, releaseKey, shortList, withinQuality, type PickTraits } from '../../model/sourceRules'
import { entry } from '../../data/library'
import { episodeLabel } from '../../data/watchState'
import { episodeLine } from './Resume'
import { PLAY_MODES } from '../../data/settings'
import { streamKey, type Switched } from '../../data/playback'
import type { ReleaseInfo } from '../../rules/sources'
import type { Track } from '../../rules/tracks'
import { languageName } from '../../rules/languages'
import { clock, formatSize, Message } from '../components'
import { Loader } from '../components/Loader'
import { Focusable, Group, setFocus } from '../focus'
import { Icon } from '../icons'
import { useBack, useNav, useScreenFocus } from '../nav'
import { openTab } from '../App'
import { catalog, library, playback, settings } from '../services'
import { useStore } from '../store'

/** The label in the quality column and on the filters: 2160p reads as 4K. */
function qualityLabel(s: StreamCandidate, info: ReleaseInfo): string {
  const q = s.quality ?? info.resolution
  return q === '2160p' ? '4K' : (q ?? 'Other')
}

/** Filters offered on a TV: 4K, 1080p and 720p, with anything lower or unknown under Other. */
const FILTERS = new Set(['4K', '1080p', '720p'])
const filterOf = (label: string | undefined): string => (label && FILTERS.has(label) ? label : 'Other')

/** At most this many audio languages are offered as filters, the most useful first. */
const MAX_AUDIO = 6

/** How long a best pick waits for the debrid account's list before going ahead without it. */
const READY_WAIT_MS = 2_500


interface Props {
  target: PlayTarget
  autoPlay?: boolean
  listOnly?: boolean
  switched?: Switched
  fromStart?: boolean
  /** Tracks picked in the episode before, to carry over. */
  carried?: Track[]
}

export function SourcesScreen(props: Props) {
  const nav = useNav()
  useScreenFocus(playback.debridReady() ? null : 'open-settings')
  if (!playback.debridReady()) {
    return (
      <div className="screen">
        <Message
          title={`Add your ${playback.debridName} account to play`}
          body={`${APP_NAME} plays sources through your own debrid account. Sign in under Settings, then come back.`}
          action="Open Settings"
          focusKey="open-settings"
          onAction={() => {
            openTab('settings')
            nav.popTo('home')
          }}
        />
      </div>
    )
  }
  return <SourceList {...props} />
}

function SourceList({ target, autoPlay = false, listOnly = false, switched, fromStart, carried }: Props) {
  const nav = useNav()
  const prefs = useStore(settings)
  const lib = useStore(library)
  const [streams, setStreams] = useState<StreamCandidate[] | null>(null)
  const [liked, setLiked] = useState<StreamCandidate | null>(null)
  const [omitted, setOmitted] = useState(0)
  const [cinemaHidden, setCinemaHidden] = useState(0)
  const [own, setOwn] = useState<string | null>(null)
  const [detail, setDetail] = useState<TitleDetail | null>(() => catalog.knownDetail(target.title))
  const [showAll, setShowAll] = useState(false)
  const [loadError, setLoadError] = useState<string | null>(null)
  const [playError, setPlayError] = useState<string | null>(null)
  // Sources that wouldn't start, here or in the player: marked on the list and not tried again.
  const [failedKeys, setFailedKeys] = useState<string[]>(switched?.failedKeys ?? [])
  const [retryNote, setRetryNote] = useState<string | null>(null)
  const [preparing, setPreparing] = useState<StreamCandidate | null>(null)
  const [handedOff, setHandedOff] = useState(false)
  const [attempt, setAttempt] = useState(0)
  const [filter, setFilter] = useState<string | null>(null)
  const [audio, setAudio] = useState<string | null>(null)
  // Torrents already in the debrid account and ready: these start at once. Null until read.
  const [ready, setReady] = useState<Set<string> | null>(null)
  const [accountMiss, setAccountMiss] = useState(false)
  const [filtersOpen, setFiltersOpen] = useState(false)
  const [autoPick, setAutoPick] = useState<StreamCandidate | null>(null)
  const [autoStarted, setAutoStarted] = useState(false)
  const [decided, setDecided] = useState(false)
  const job = useRef<AbortController | null>(null)
  useEffect(() => () => job.current?.abort(), [])

  // Back while a source prepares lets it go; Back with the filters open closes them.
  useBack(() => {
    job.current?.abort()
    setPreparing(null)
    setAutoPick(null)
  }, preparing != null)
  useBack(() => {
    setFiltersOpen(false)
    window.setTimeout(() => setFocus('filter'), 30)
  }, filtersOpen && preparing == null)

  // The account's list is waited for at most this long before a best pick goes ahead without it.
  const [readyLate, setReadyLate] = useState(false)
  useEffect(() => {
    const abort = new AbortController()
    playback.ready(abort.signal).then((r) => !abort.signal.aborted && setReady(r)).catch(() => !abort.signal.aborted && setReadyLate(true))
    const t = window.setTimeout(() => setReadyLate(true), READY_WAIT_MS)
    return () => {
      abort.abort()
      clearTimeout(t)
    }
  }, [])

  useEffect(() => {
    const abort = new AbortController()
    setLoadError(null)
    ;(async () => {
      // The title's details say the original language: usually loaded already.
      const detailP = catalog.detail(target.title).catch(() => null)
      const result = await playback.sources(target, abort.signal)
      const detail = await detailP
      if (abort.signal.aborted) return
      setOmitted(result.omitted)
      setCinemaHidden(result.streams.filter((s) => s.cinema).length)
      const ownLang = detail ? ownLanguage(detail) : null
      const mine = settings.state.audioLanguage
      setOwn(ownLang)
      if (detail) setDetail(detail)
      const kept = result.streams.filter((s) => !s.cinema)
      // Best quality first; within a quality the film's own audio, then yours, then seeders.
      const rank = (s: StreamCandidate) => qualityRank(s.quality ?? playback.info(s).resolution)
      const sorted = kept
        .map((s, i) => ({ s, i, r: rank(s), a: audioGroup(playback.info(s).languages, ownLang, mine) }))
        .sort((x, y) => y.r - x.r || x.a - y.a || (y.s.seeders ?? -1) - (x.s.seeders ?? -1) || x.i - y.i)
        .map((x) => x.s)
      // The source the player just left goes first, so OK on it carries on; one that failed
      // keeps its place. Otherwise a release like the last one played of this title.
      const back = switched && !switched.failed ? sorted.find((s) => streamKey(s) === switched.stream) : undefined
      const likeIndex = back ? null : playback.likeRelease(library.state.lastRelease[target.title.id], sorted)
      const like = back ?? (likeIndex != null ? (sorted[likeIndex] ?? null) : null)
      setLiked(like)
      // The same release under several hashes is listed once: the liked one, else the best seeded.
      const seen = new Set<string>()
      setStreams(
        [...(like ? [like] : []), ...sorted].filter((s) => {
          const k = releaseKey(s.name, s.size)
          if (seen.has(k)) return false
          seen.add(k)
          return true
        }),
      )
    })().catch((e: unknown) => {
      if (!abort.signal.aborted) setLoadError(e instanceof Error ? e.message : "Couldn't load sources.")
    })
    return () => abort.abort()
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [attempt])

  /** True when the TV's player can play its audio (DTS and TrueHD are passed over). */
  const plays = (s: StreamCandidate) => builtInAudio([playback.info(s).audio, s.name, s.filename].filter(Boolean).join(' '))

  const fallbacksFor = (stream: StreamCandidate, failed: string[]) =>
    fallbacks(
      streams ?? [],
      stream,
      (it) => qualityRank(it.quality ?? playback.info(it).resolution),
      plays,
      (it) => releaseKey(it.name, it.size),
      (it) => failed.includes(streamKey(it)),
    )

  /** Prepares [first] and hands it to the player; when it can't be prepared, tries its fallbacks in turn. */
  function play(first: StreamCandidate, picked = false) {
    setPlayError(null)
    setRetryNote(null)
    const chain = fallbacksFor(first, failedKeys)
    job.current?.abort()
    const abort = new AbortController()
    job.current = abort
    ;(async () => {
      let stream = first
      const left = [...chain]
      let tried = 0
      let failed = failedKeys
      try {
        for (;;) {
          setPreparing(stream)
          let resolved
          try {
            resolved = await playback.resolve(target, stream, abort.signal)
          } catch (e) {
            if (abort.signal.aborted) return
            failed = [...failed, streamKey(stream)]
            setFailedKeys(failed)
            const next = left.shift()
            if (!next) {
              setRetryNote(null)
              setPlayError(tried > 0 ? 'None of these sources could be prepared. Pick another.' : e instanceof Error ? e.message : "Couldn't prepare this stream.")
              return
            }
            tried++
            setRetryNote(`That source couldn't be prepared. Trying another  ·  ${tried} of ${chain.length}`)
            stream = next
            continue
          }
          if (abort.signal.aborted) return
          library.rememberRelease(target.title.id, { name: stream.name, fileName: stream.filename ?? resolved.fileName, size: resolved.file.size })
          library.touch(target.title)
          setHandedOff(true)
          // In place of this screen: Back from the player goes to the page under it.
          nav.replace({
            name: 'player',
            request: { target, url: resolved.url, stream, fileName: resolved.fileName, fallbacks: left, triedBefore: tried, failed, fromStart, carried, picked: picked && tried === 0 },
          })
          return
        }
      } finally {
        if (!abort.signal.aborted) setPreparing(null)
      }
    })()
  }

  // From the next-episode countdown: start the release like the last one played. With Play set
  // to a best mode, start the best one within its quality; set to your account, the best one
  // already there. Otherwise, or with no pick, the list stays up.
  const mode = PLAY_MODES[prefs.playMode]
  const startsAlone = autoPlay || (!listOnly && (mode.maxResolution != null || prefs.playMode === 'Account'))
  const starting = startsAlone && (!decided || (autoPick != null && (preparing != null || handedOff)))
  useEffect(() => {
    const all = streams
    if (!all || autoStarted || accountMiss) return
    const cap = mode.maxResolution
    const fits = (s: StreamCandidate) => withinQuality(s.quality ?? playback.info(s).resolution, cap)
    const open = (s: StreamCandidate) => !failedKeys.includes(streamKey(s))
    const traits = (s: StreamCandidate): PickTraits => {
      const info = playback.info(s)
      return {
        quality: qualityRank(s.quality ?? info.resolution),
        playable: plays(s),
        ready: ready?.has(s.infoHash) ?? false,
        audio: audioGroup(info.languages, own, settings.state.audioLanguage),
        seeders: s.seeders,
        remux: /remux/i.test(info.source ?? s.name),
        dolbyVisionOnly: info.hdr.includes('Dolby Vision') && !info.hdr.some((h) => h.startsWith('HDR10')),
      }
    }
    // The release like the last one played stays first, so a series keeps to one release.
    const best = () => (liked && fits(liked) && open(liked) ? liked : null) ?? pickBest(all.filter(open), traits, cap != null ? qualityRank(cap) : null)
    let pick: StreamCandidate | null = null
    if (autoPlay) pick = cap != null ? best() : liked
    else if (listOnly) pick = null
    else if (cap != null) {
      // Wait briefly for the account's list: a ready source starts at once.
      if (!ready && !readyLate) return
      pick = best()
    } else if (prefs.playMode === 'Account') {
      if (!ready) return
      pick = (liked && ready.has(liked.infoHash) ? liked : null) ?? pickBest(all.filter((s) => ready.has(s.infoHash) && open(s)), traits, null)
      if (!pick) setAccountMiss(true)
    }
    if (pick) {
      setAutoStarted(true)
      setAutoPick(pick)
      play(pick, true)
    }
    setDecided(true)
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [streams, ready, readyLate])

  const list = streams
  const labels = useMemo(() => new Map((list ?? []).map((s) => [s, qualityLabel(s, playback.info(s))])), [list])
  const audios = useMemo(() => new Map((list ?? []).map((s) => [s, audioLanguages(playback.info(s).languages)])), [list])
  // Audio filters, only when there is a choice: the film's own language, then yours, then the most common.
  const audioOptions = useMemo(() => {
    const codes = audioChoices([...audios.values()], own, prefs.audioLanguage ?? 'en')
      // A code the app can't name (a country flag such as IN) is left under Any audio.
      .flatMap((code) => {
        const name = languageName(code.toLowerCase())
        return name && name.toLowerCase() !== code.toLowerCase() ? [[code, name] as const] : []
      })
      .slice(0, MAX_AUDIO)
    return codes.length > 1 ? codes : []
  }, [audios, own, prefs.audioLanguage])
  const hasAudio = (s: StreamCandidate, a: string | null) => a == null || (audios.get(s)?.has(a) ?? false)
  const hasQuality = (s: StreamCandidate, q: string | null) => q == null || filterOf(labels.get(s)) === q
  // Quality filters in the list's own order (best first), only when there is a choice.
  const qualities = useMemo(() => {
    const q = [...new Set((list ?? []).map((s) => filterOf(labels.get(s))))]
    return q.length > 1 ? q : []
  }, [list, labels])
  const inFilter = list?.filter((s) => hasAudio(s, audio) && hasQuality(s, filter)) ?? null
  const canFilter = qualities.length > 0 || audioOptions.length > 0
  // The short list: the liked release, then the best few of each quality. The rest follow it
  // under Show all, so the rows already seen stay where they were.
  const short = useMemo(() => {
    if (!inFilter) return null
    const like = liked && inFilter.includes(liked) ? liked : null
    return [...(like ? [like] : []), ...shortList(inFilter.filter((s) => s !== like), (s) => filterOf(labels.get(s)), (s) => s.seeders)]
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [list, audio, filter, liked])
  const rest = inFilter && short ? inFilter.filter((s) => !short.includes(s)) : []
  // Nothing healthy enough for the short list: everything is shown at once.
  const expanded = showAll || !short?.length
  const shown = starting ? null : expanded ? [...(short ?? []), ...rest] : short

  // Focus the first source that hasn't failed once the list shows.
  const focusIndex = shown ? Math.max(0, shown.findIndex((s) => !failedKeys.includes(streamKey(s)))) : -1
  const firstKey = shown?.[focusIndex] ? `src-${streamKey(shown[focusIndex]!)}` : null
  useScreenFocus(firstKey, [firstKey])

  // The list back after a source was let go or failed: focus that row, else the first open one.
  const lastTried = useRef<string | null>(null)
  if (preparing) lastTried.current = streamKey(preparing)
  useEffect(() => {
    if (preparing != null || handedOff || !shown?.length) return
    const was = lastTried.current
    if (!was) return
    lastTried.current = null
    const back = shown.some((s) => streamKey(s) === was) && !failedKeys.includes(was) ? `src-${was}` : firstKey
    if (back) window.setTimeout(() => setFocus(back), 30)
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [preparing == null, shown != null])

  const kindWord = target.season != null ? 'episode' : 'film'
  const summary = [
    // Worth saying only when it puts another language ahead of yours (English when unset).
    own && own.toLowerCase() !== (prefs.audioLanguage ?? 'en').toLowerCase() && languageName(own.toLowerCase()) ? `${languageName(own.toLowerCase())} audio first, its own language` : null,
    !expanded && rest.length > 0 ? `Best ${short?.length ?? 0} of ${inFilter?.length ?? 0}` : null,
    ((n) => (n > 0 ? `${n} in your ${playback.debridName} account` : null))((inFilter ?? []).filter((s) => ready?.has(s.infoHash)).length),
    cinemaHidden > 0 ? (cinemaHidden === 1 ? '1 cinema copy hidden' : `${cinemaHidden} cinema copies hidden`) : null,
  ]
    .filter(Boolean)
    .join(' · ')
  const active = [filter, audio ? `${audioOptions.find(([c]) => c === audio)?.[1] ?? audio} audio` : null].filter(Boolean) as string[]
  const heading = [target.title.name, episodeLabel(target.season, target.episode)].filter(Boolean).join(' · ')
  const resumeAt = (() => {
    const p = entry(lib, target.title.id, target.season, target.episode)
    return p && !p.watched && p.positionMs > 5000 ? p.positionMs : null
  })()
  const page = useRef<HTMLDivElement>(null)

  let body: React.ReactNode
  if (loadError != null) {
    body = <Message title="Couldn't load sources" body={loadError} action="Try again" focusKey="src-retry" onAction={() => setAttempt((a) => a + 1)} />
  } else if (shown == null) {
    body = null
  } else if (shown.length === 0 && cinemaHidden > 0 && filter == null) {
    const inLibrary = library.contains(target.title.id)
    body = (
      <Message
        title="Only cinema copies so far"
        body={`Every source ${prefs.indexer} has for this ${kindWord} was recorded in a cinema, so ${APP_NAME} hides them. A proper copy usually turns up once it is out to stream or on disc.`}
        action={inLibrary ? 'In watchlist' : 'Watchlist'}
        focusKey="src-watchlist"
        onAction={() => library.toggle(target.title)}
      />
    )
  } else if (shown.length === 0) {
    body = (
      <Message
        title="No sources found"
        body={`${prefs.indexer} has nothing for this ${kindWord}${omitted > 0 ? ` (${omitted} direct links skipped)` : ''}. Try the other indexer in Settings.`}
      />
    )
  } else {
    body = (
      <Group focusKey="src-list" className="col" style={{ gap: 8 }}>
        {shown.map((s) => {
          const key = streamKey(s)
          const like = failedKeys.includes(key)
            ? "COULDN'T PLAY ON THIS TV"
            : switched && key === switched.stream
              ? switched.failed
                ? "COULDN'T PLAY ON THIS TV"
                : 'PLAYING NOW · OK CARRIES ON'
              : s !== liked
                ? null
                : target.season != null
                  ? 'LIKE THE LAST EPISODE YOU PLAYED'
                  : 'LAST PLAYED'
          return (
            <SourceRow key={key} s={s} quality={labels.get(s) ?? ''} inAccount={ready?.has(s.infoHash) ?? false} like={like} enabled={preparing == null} onClick={() => play(s)} />
          )
        })}
        {!expanded && rest.length > 0 && (
          <Focusable
            focusKey="show-all"
            className="show-all"
            disabled={preparing != null}
            onClick={() => {
              setShowAll(true)
              // Focus moves to the first row that was hidden.
              const first = rest[0]
              if (first) window.setTimeout(() => setFocus(`src-${streamKey(first)}`), 50)
            }}
          >
            <div style={{ fontWeight: 600 }}>Show all {inFilter?.length ?? 0} sources</div>
            <div className="tiny" style={{ opacity: 0.7 }}>
              {filter != null || audio != null ? 'Every one your filters keep, in the same order' : 'Every quality, size and language, in the same order'}
            </div>
          </Focusable>
        )}
      </Group>
    )
  }

  // From Play to the player: the title's still and the percent ring, in place of the list.
  // Back lets a source being prepared go and shows the list.
  if (loadError == null && (shown == null || preparing != null)) {
    return (
      <Loader
        title={target.title}
        line={episodeLine(target, detail)}
        backdrop={detail?.background}
        stage={preparing != null ? 'preparing' : 'finding'}
        stream={preparing}
        picked={preparing != null && preparing === autoPick}
        note={retryNote ?? (preparing != null ? 'A source not cached yet can take up to a minute.' : null)}
        back={preparing == null ? 'Back' : autoStarted && preparing === autoPick ? 'Pick another source' : 'Cancel'}
      />
    )
  }

  return (
    <div className="screen sources">
      <div className="scroll" ref={page}>
        <div className="sources-inner">
          <div className="sources-head">
            <div className="col" style={{ flex: 1, gap: 8 }}>
              <h1 style={{ fontSize: 48 }}>{heading}</h1>
              <p className="muted small">
                Sources from {prefs.indexer} · played through {playback.debridName}
              </p>
            </div>
            {canFilter && !starting && (
              <Group className="row">
                <Focusable focusKey="filter" className="button outlined" onClick={() => setFiltersOpen(true)} scroll="none">
                  <Icon name="filter" size={36} />
                  <span>Filter</span>
                </Focusable>
              </Group>
            )}
          </div>
          {!!shown?.length && (active.length > 0 || summary) && (
            <div className="row" style={{ gap: 16 }}>
              {active.map((a) => (
                <span key={a} className="active-filter">
                  {a}
                </span>
              ))}
              {summary && <span className="muted small">{summary}</span>}
            </div>
          )}
          {playError && <p className="error">{playError}</p>}
          {switched && switched.failedKeys.length > 1 && !preparing && !playError && (
            <p className="error">{switched.failedKeys.length} sources wouldn't start on this TV. They're marked below.</p>
          )}
          {switched && !preparing && resumeAt != null && <p className="accent">The source you pick starts at {clock(resumeAt)}, where you were.</p>}
          {accountMiss && !preparing && <p className="muted">Nothing for this {kindWord} is in your {playback.debridName} account yet, so pick a source.</p>}
          {!!shown?.length && (
            <div className="source-header">
              <span className="q">QUALITY</span>
              <span className="r">RELEASE</span>
              <span className="z">SIZE</span>
              <span className="z">SEEDERS</span>
            </div>
          )}
          {body}
        </div>
      </div>
      {filtersOpen && (
        <FilterPanel
          qualities={qualities.map((q) => ({ key: q, label: q }))}
          quality={filter}
          audios={audioOptions.map(([code, name]) => ({ key: code, label: name }))}
          audio={audio}
          count={(q, a) => (list ?? []).filter((s) => hasAudio(s, a) && hasQuality(s, q)).length}
          matching={inFilter?.length ?? 0}
          onQuality={(q) => {
            setFilter(q)
            // A language with no source in this quality is let go.
            if (!(list ?? []).some((s) => hasAudio(s, audio) && hasQuality(s, q))) setAudio(null)
            setShowAll(false)
          }}
          onAudio={(a) => {
            setAudio(a)
            if (!(list ?? []).some((s) => hasAudio(s, a) && hasQuality(s, filter))) setFilter(null)
            setShowAll(false)
          }}
          onClear={() => {
            setFilter(null)
            setAudio(null)
            setShowAll(false)
            window.setTimeout(() => setFocus(qualities.length ? 'fq-all' : 'fa-all'), 50)
          }}
        />
      )}
    </div>
  )
}

/** A small label. HDR formats are filled with the accent so they stand out. */
function Badge({ text, kind }: { text: string; kind: 'tag' | 'hdr' | 'ok' | 'quality' }) {
  return <span className={`badge ${kind}`}>{text}</span>
}

function SourceRow({ s, quality, inAccount, like, enabled, onClick }: { s: StreamCandidate; quality: string; inAccount: boolean; like: string | null; enabled: boolean; onClick: () => void }) {
  const info = playback.info(s)
  const title = s.name.split('\n').find((l) => l.trim()) ?? ''
  const tags = [info.audio, info.codec, info.source, info.languages.slice(0, 3).join(' ') || null, info.tracker].filter(Boolean) as string[]
  return (
    <Focusable focusKey={`src-${streamKey(s)}`} className="source-row" disabled={!enabled} onClick={onClick}>
      <span className="q">
        <Badge text={quality} kind="quality" />
      </span>
      <span className="r col" style={{ gap: 10 }}>
        {like && <span className="like">{like}</span>}
        <span className="source-title">{title}</span>
        {(inAccount || info.hdr.length > 0 || tags.length > 0) && (
          <span className="row" style={{ gap: 10 }}>
            {/* Already in the debrid account: it starts at once. */}
            {inAccount && <Badge text="In your account" kind="ok" />}
            {info.hdr.map((h) => (
              <Badge key={h} text={h} kind="hdr" />
            ))}
            {tags.map((t) => (
              <Badge key={t} text={t} kind="tag" />
            ))}
          </span>
        )}
      </span>
      <span className="z">{formatSize(s.size) ?? '–'}</span>
      <span className="z seeders">{s.seeders ?? '–'}</span>
    </Focusable>
  )
}

interface Option {
  key: string
  label: string
}

/**
 * Quality and audio side by side in a panel over the right of the list. OK picks and
 * the panel stays open, so both can be set and the list behind changes at once; Back closes it.
 */
function FilterPanel(p: {
  qualities: Option[]
  quality: string | null
  audios: Option[]
  audio: string | null
  count: (q: string | null, a: string | null) => number
  matching: number
  onQuality: (q: string | null) => void
  onAudio: (a: string | null) => void
  onClear: () => void
}) {
  // The chosen quality takes focus first, else the chosen language.
  const first = p.qualities.length ? `fq-${p.quality ?? 'all'}` : `fa-${p.audio ?? 'all'}`
  useEffect(() => {
    const t = window.setTimeout(() => setFocus(first), 30)
    return () => clearTimeout(t)
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [])
  const column = (heading: string, prefix: string, options: Option[], chosen: string | null, all: string, count: (k: string | null) => number, pick: (k: string | null) => void) => (
    <div className="col" style={{ flex: 1, gap: 4 }}>
      <span className="muted tiny" style={{ padding: '0 24px 12px', letterSpacing: 2 }}>
        {heading}
      </span>
      {[{ key: null as string | null, label: all }, ...options].map((o) => {
        const on = o.key === chosen
        return (
          <Focusable key={o.key ?? 'all'} focusKey={`${prefix}-${o.key ?? 'all'}`} className={`filter-option ${on ? 'on' : ''}`} onClick={() => pick(o.key)} scroll="nearest">
            <span style={{ width: 36 }}>{on && <Icon name="check" size={32} />}</span>
            <span className="label">{o.label}</span>
            <span className="small">{count(o.key)}</span>
          </Focusable>
        )
      })}
    </div>
  )
  return (
    <div className="filter-scrim">
      <Group className="filter-panel" boundary focusKey="filter-panel">
        <div className="col" style={{ gap: 8 }}>
          <h2 style={{ fontSize: 44 }}>Filter sources</h2>
          {p.qualities.length > 0 && p.audios.length > 0 && <p className="muted small">Each count is for your choice in the other column.</p>}
        </div>
        <div className="row" style={{ alignItems: 'flex-start', gap: 28 }}>
          {p.qualities.length > 0 && column('QUALITY', 'fq', p.qualities, p.quality, 'All', (q) => p.count(q, p.audio), p.onQuality)}
          {p.audios.length > 0 && column('AUDIO', 'fa', p.audios, p.audio, 'Any audio', (a) => p.count(p.quality, a), p.onAudio)}
        </div>
        <div style={{ flex: 1 }} />
        <div className="hairline" />
        <div className="row">
          <span className="muted" style={{ flex: 1 }}>
            {p.matching === 1 ? '1 source' : `${p.matching} sources`} · Back to see them
          </span>
          {(p.quality != null || p.audio != null) && (
            <Focusable focusKey="filter-clear" className="button outlined" onClick={p.onClear} scroll="none">
              <span>Clear filters</span>
            </Focusable>
          )}
        </div>
      </Group>
    </div>
  )
}
