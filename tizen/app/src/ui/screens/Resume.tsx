// Port of ResumeScreen.kt: Continue watching's card opens this, so OK and OK again
// resumes. Episodes and more opens the title page in its place.
import { useEffect, useState } from 'react'
import { episodeAfter, type PlayTarget, type TitleDetail, type TitleRef } from '../../model/models'
import { entry } from '../../data/library'
import { episodeLabel, resumePoint, timeLeft } from '../../data/watchState'
import { Focusable, Group } from '../focus'
import { Icon } from '../icons'
import { useNav, useScreenFocus } from '../nav'
import { catalog, library } from '../services'
import { useStore } from '../store'

/** "S1 E3  ·  Pilot", or null for a film. */
export function episodeLine(target: PlayTarget, d: TitleDetail | null): string | null {
  if (target.season == null || target.episode == null) return null
  const name = d?.episodes.find((e) => e.season === target.season && e.episode === target.episode)?.title
  return [episodeLabel(target.season, target.episode), name].filter(Boolean).join('  ·  ')
}

export function ResumeScreen({ title: ref }: { title: TitleRef }) {
  const nav = useNav()
  const lib = useStore(library)
  // Where to carry on, fixed when the screen opens: back from the player, the same
  // episode stays here (finished or not), with its next episode.
  const [start] = useState(() => resumePoint(library.state, ref.id))
  const [d, setD] = useState<TitleDetail | null>(() => catalog.knownDetail(ref))
  useEffect(() => {
    if (!start) {
      // Nothing unfinished any more (finished on another screen): the title page instead.
      nav.replace({ name: 'detail', title: ref })
      return
    }
    let live = true
    catalog
      .detail(ref)
      .then((x) => live && setD(x))
      .catch(() => undefined)
    return () => {
      live = false
    }
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [ref.id])

  const target: PlayTarget = { title: ref, season: start?.season, episode: start?.episode }
  const episode = d?.episodes.find((e) => e.season === target.season && e.episode === target.episode)
  const next = d && target.season != null && target.episode != null ? episodeAfter(d, target.season, target.episode) : null
  const nextTarget: PlayTarget | null = next ? { title: ref, season: next.season, episode: next.episode } : null
  const progress = entry(lib, ref.id, target.season, target.episode)
  const resumable = !!progress && !progress.watched && progress.positionMs > 0
  const fraction = resumable && progress.durationMs ? Math.min(1, Math.max(0, progress.positionMs / progress.durationMs)) : null
  const left = resumable && progress.durationMs ? timeLeft(Math.max(0, progress.durationMs - progress.positionMs)) : null
  const facts = [ref.year, episode ? null : d?.runtime, d?.rating, d?.genres.slice(0, 2).join(', ') || null].filter(Boolean)
  const about = episode?.overview ?? d?.description
  const label = episodeLabel(target.season, target.episode)
  // Finished here (back from the player): the next episode comes first.
  const nextFirst = !resumable && nextTarget != null
  const firstKey = resumable ? 'resume' : nextFirst ? 'next' : 'restart'
  useScreenFocus(start ? firstKey : null, [firstKey])

  const play = (t: PlayTarget, fromStart: boolean) => nav.push({ name: 'sources', target: t, fromStart })
  if (!start) return <div className="screen" />
  const nextLabel = nextTarget ? `Next episode  ·  ${episodeLabel(nextTarget.season, nextTarget.episode)}` : ''

  return (
    <div className="screen resume">
      {d?.background && <img className="resume-backdrop" src={d.background} alt="" decoding="async" />}
      <div className="resume-shade" />
      <div className="resume-panel">
        <h1 className="detail-name" style={{ maxWidth: '100%' }}>
          {ref.name}
        </h1>
        {facts.length > 0 && <p className="muted">{facts.join('  ·  ')}</p>}
        {episodeLine(target, d) && <p style={{ fontSize: 30, fontWeight: 500 }}>{episodeLine(target, d)}</p>}
        {about && <p className="detail-story" style={{ maxWidth: '100%', opacity: 0.9 }}>{about}</p>}
        <div style={{ height: 32 }} />
        {fraction != null && left && (
          <div className="row" style={{ gap: 24, paddingLeft: 24, marginBottom: 8 }}>
            <span className="progress-line" style={{ width: 320 }}>
              <span style={{ width: `${fraction * 100}%` }} />
            </span>
            <span className="muted small">{left}</span>
          </div>
        )}
        <Group className="col" style={{ gap: 4 }} focusKey="resume-actions">
          {resumable && <PanelAction focusKey="resume" icon="play" label={['Resume', label].filter(Boolean).join('  ·  ')} onClick={() => play(target, false)} />}
          {nextFirst && <PanelAction focusKey="next" icon="skip_next" label={nextLabel} onClick={() => play(nextTarget!, false)} />}
          <PanelAction focusKey="restart" icon="restart" label="Play from beginning" onClick={() => play(target, true)} />
          <PanelAction
            focusKey="title"
            icon="info"
            label={ref.kind === 'Series' ? 'Episodes and more' : 'More about this film'}
            // In place of this screen, so Back never comes round to it again.
            onClick={() => nav.replace({ name: 'detail', title: ref })}
          />
          {nextTarget && !nextFirst && <PanelAction focusKey="next" icon="skip_next" label={nextLabel} onClick={() => play(nextTarget, false)} />}
        </Group>
      </div>
    </div>
  )
}

/** A row in a panel: an icon and one label, filled white when focused. */
export function PanelAction({ focusKey, icon, label, onClick }: { focusKey: string; icon: string; label: string; onClick: () => void }) {
  return (
    <Focusable focusKey={focusKey} className="panel-action" onClick={onClick} scroll="none">
      <Icon name={icon} size={40} />
      <span>{label}</span>
    </Focusable>
  )
}
