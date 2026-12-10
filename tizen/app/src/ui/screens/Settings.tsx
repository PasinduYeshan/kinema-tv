// Port of SettingsScreen.kt: Debrid account (Real-Debrid or AllDebrid, each signed
// in by a code on Tizen or with a typed key), Sources, Catalog, Playback, and
// Subtitles and audio. A rail on the left, the chosen group on the right.
import { useEffect, useRef, useState } from 'react'
import { cleanKey, describeKey, KEY_PAGES, type KeySecret } from '../../data/keys'
import { QrCode } from '../components/QrCode'
import { INDEXERS } from '../../providers/indexers'
import { AllDebridPin, RealDebridDevice } from '../../providers/debrid'
import { Tmdb } from '../../providers/tmdb'
import type { Allowance } from '../../providers/openSubtitles'
import { startPinSignIn, type PinState } from '../../data/pinSignIn'
import { startDeviceSignIn, type DeviceSignIn as DeviceResult, type DeviceState } from '../../data/deviceSignIn'
import { readRdOAuth, writeRdOAuth } from '../../data/playback'
import type { Secret } from '../../data/secrets'
import {
  PLAY_MODES,
  SKIP_MODES,
  SUBTITLE_SIZES,
  SUBTITLE_STYLES,
  type DebridService,
  type MetadataProvider,
  type PlayMode,
  type SkipMode,
  type SubtitleSize,
  type SubtitleStyle,
} from '../../data/settings'
import { commonLanguages, languageName } from '../../rules/languages'
import { Focusable, Group, setFocus } from '../focus'
import { Icon } from '../icons'
import { useBack } from '../nav'
import { openSubtitles, playback, secrets, settings } from '../services'
import { useStore } from '../store'
import '../settings.css'

type SettingsGroup = 'debrid' | 'sources' | 'catalog' | 'playback' | 'subtitles'
const GROUPS: { key: SettingsGroup; label: string; icon: string }[] = [
  { key: 'debrid', label: 'Debrid account', icon: 'key' },
  { key: 'sources', label: 'Sources', icon: 'sources' },
  { key: 'catalog', label: 'Catalog', icon: 'catalog' },
  { key: 'playback', label: 'Playback', icon: 'play' },
  { key: 'subtitles', label: 'Subtitles and audio', icon: 'captions' },
]

let currentGroup: SettingsGroup = 'debrid'

/** Down from the top bar lands on the current group in the rail, not the nearest control. */
export const settingsEntry = () => `rail-${currentGroup}`

/** Settings whose choices open in a panel, and the row each returns focus to. */
type Picker = 'play' | 'skip'
const PICKER_ROWS: Record<Picker, string> = { play: 'play-mode', skip: 'skip-mode' }

const INTRODB_NOTE =
  'Times come from IntroDB, a shared list kept by viewers, and also say when the credits start. It gets the IMDb ID, season and episode you play.'

const later = (key: string) => window.setTimeout(() => setFocus(key), 50)

/**
 * Brings a focused control into the panel's view: with its whole account block, so
 * the status card and the help under the buttons show too, and from the very top
 * (the group's header) while it fits on the first screen.
 */
function toBlock(node: HTMLElement) {
  const target = node.closest<HTMLElement>('.settings-block') ?? node
  const panel = node.closest<HTMLElement>('.settings-panel')
  if (!panel) return target.scrollIntoView({ block: 'nearest', inline: 'nearest' })
  const bottom = target.getBoundingClientRect().bottom - panel.getBoundingClientRect().top + panel.scrollTop
  if (bottom <= panel.clientHeight - 48) panel.scrollTo(0, 0)
  else target.scrollIntoView({ block: 'nearest', inline: 'nearest' })
}

/** Whether the focused control in the panel starts its row: nothing focusable sits to its left. */
function atRowStart(root: HTMLElement | null): boolean {
  const panel = root?.querySelector('.settings-panel')
  const focused = panel?.querySelector('.focused')
  if (!panel || !focused) return true
  const f = focused.getBoundingClientRect()
  return ![...panel.querySelectorAll('.focusable')].some((el) => {
    if (el === focused || el.contains(focused) || focused.contains(el)) return false
    const r = el.getBoundingClientRect()
    return r.width > 0 && r.right <= f.left + 1 && r.bottom > f.top && r.top < f.bottom
  })
}

export function SettingsScreen() {
  const [group, setGroup] = useState<SettingsGroup>(currentGroup)
  const [picker, setPicker] = useState<Picker | null>(null)
  const prefs = useStore(settings)
  const panel = useRef<HTMLDivElement>(null)
  const close = (p: Picker) => {
    setPicker(null)
    later(PICKER_ROWS[p])
  }
  useBack(() => {
    if (picker) close(picker)
  }, picker !== null)
  // Each group starts at its top, whatever the last one scrolled to.
  useEffect(() => {
    panel.current?.querySelector('.settings-panel')?.scrollTo(0, 0)
  }, [group])
  return (
    <div className="settings" ref={panel}>
      <Group className="rail" focusKey="settings-rail" remember={false}>
        {GROUPS.map((g) => (
          <Focusable
            key={g.key}
            focusKey={`rail-${g.key}`}
            className={`rail-item ${g.key === group ? 'selected' : ''}`}
            // Moving through the rail shows each group; OK steps into it.
            onFocus={() => {
              currentGroup = g.key
              setGroup(g.key)
            }}
            onClick={() => setFocus('settings-panel')}
            scroll="none"
          >
            <Icon name={g.icon} size={40} />
            <span>{g.label}</span>
          </Focusable>
        ))}
      </Group>
      <Group
        className="settings-panel"
        focusKey="settings-panel"
        remember={false}
        // Left from the first control in a row goes back to this group in the rail, not
        // the nearest one; further along a row it moves to the control before.
        onArrow={(dir) => {
          if (dir !== 'left' || !atRowStart(panel.current)) return true
          setFocus(`rail-${group}`)
          return false
        }}
      >
        {group === 'debrid' && <DebridGroup />}
        {group === 'sources' && <SourcesGroup />}
        {group === 'catalog' && <CatalogGroup />}
        {group === 'playback' && <PlaybackGroup onOpen={setPicker} />}
        {group === 'subtitles' && <SubtitlesGroup />}
      </Group>
      {picker === 'play' && (
        <ChoicePanel
          title="When you press Play"
          options={Object.keys(PLAY_MODES) as PlayMode[]}
          selected={prefs.playMode}
          label={(m) => PLAY_MODES[m].label}
          help={(m) => PLAY_MODES[m].help}
          onPick={(m) => {
            settings.update((p) => ({ ...p, playMode: m }))
            close('play')
          }}
        />
      )}
      {picker === 'skip' && (
        <ChoicePanel
          title="Skip intros and recaps"
          note={INTRODB_NOTE}
          options={Object.keys(SKIP_MODES) as SkipMode[]}
          selected={prefs.skipMode}
          label={(m) => SKIP_MODES[m].label}
          help={(m) => SKIP_MODES[m].help}
          onPick={(m) => {
            settings.update((p) => ({ ...p, skipMode: m }))
            close('skip')
          }}
        />
      )}
    </div>
  )
}

function Header({ title, body }: { title: string; body?: string }) {
  return (
    <div className="col" style={{ gap: 12 }}>
      <h2 style={{ fontSize: 40 }}>{title}</h2>
      {body && <p className="muted">{body}</p>}
    </div>
  )
}

const Label = ({ text }: { text: string }) => <span className="muted small" style={{ fontWeight: 500 }}>{text}</span>
const Hint = ({ text }: { text: string }) => <span className="muted small">{text}</span>

/** One choice of a few, as chips in a row. */
function Choice<T extends string | boolean>({ id, options, selected, label, onSelect }: { id: string; options: readonly T[]; selected: T; label: (t: T) => string; onSelect: (t: T) => void }) {
  return (
    <Group className="row chips" focusKey={`choice-${id}`} preferredChild={`${id}-${String(selected)}`}>
      {options.map((o) => (
        <Focusable key={String(o)} focusKey={`${id}-${String(o)}`} className={`chip ${o === selected ? 'selected' : ''}`} onClick={() => onSelect(o)} scroll={toBlock}>
          {label(o)}
        </Focusable>
      ))}
    </Group>
  )
}

// ---- Account status: checked when shown, so a card can say "Connected" ----

type Check<T = unknown> = { state: 'checking' } | { state: 'ok'; value: T } | { state: 'failed'; message: string }

/**
 * Checks a saved credential when [saved] turns on, when [key] changes (another
 * service), and on retry. [check] gets the retry count. Nothing about the
 * credential is logged; only the service's message is kept.
 */
function useCheck<T>(saved: boolean, key: string, check: (attempt: number) => Promise<T>): [Check<T> | null, () => void] {
  const [result, setResult] = useState<Check<T> | null>(null)
  const [attempt, setAttempt] = useState(0)
  const fn = useRef(check)
  fn.current = check
  useEffect(() => {
    if (!saved) return setResult(null)
    let live = true
    setResult({ state: 'checking' })
    fn.current(attempt).then(
      (value) => live && setResult({ state: 'ok', value }),
      (e: unknown) => live && setResult({ state: 'failed', message: e instanceof Error && e.message ? e.message : "The service didn't accept it." }),
    )
    return () => {
      live = false
    }
  }, [saved, key, attempt])
  return [result, () => setAttempt((a) => a + 1)]
}

const cap = (s: string) => s.charAt(0).toUpperCase() + s.slice(1)
const article = (noun: string) => (/^[aeiou]/i.test(noun) ? 'an' : 'a')

/** The dot, title and detail of a credential's card. */
function status(saved: boolean, check: Check | null, noun: string, savedAs = `${cap(noun)} saved on this TV`, missing = `No ${noun} on this TV yet.`): [string, string, string] {
  if (!saved) return ['var(--muted)', 'Not connected', missing]
  if (check?.state === 'ok') return ['var(--ok)', 'Connected', `${savedAs} · checked just now`]
  if (check?.state === 'failed') return ['var(--error)', 'Check failed', check.message]
  return ['var(--accent)', 'Checking…', `${savedAs}.`]
}

function StatusCard({ dot, title, detail }: { dot: string; title: string; detail: string }) {
  return (
    <div className="account">
      <span className="dot" style={{ background: dot }} />
      <div className="col" style={{ flex: 1, gap: 4, minWidth: 0 }}>
        <span style={{ fontWeight: 500 }}>{title}</span>
        <span className="muted small clamp-2">{detail}</span>
      </div>
    </div>
  )
}

/** Writes several secrets in turn. */
async function writeSecrets(writes: [Secret, string | null][]): Promise<void> {
  for (const [s, v] of writes) await secrets.set(s, v)
}

/**
 * One account token (Android's AccountCard): its state, then Add/Replace, Check
 * again and Remove. The token box appears only while adding one, and a saved token
 * is never shown again.
 */
function AccountCard({
  id,
  secret,
  noun,
  label,
  check,
  help,
  onChanged,
}: {
  id: string
  secret: Secret
  noun: string
  label: string
  check: () => Promise<unknown>
  help: string
  onChanged?: () => void
}) {
  useStore(secrets)
  const saved = secrets.has(secret)
  const [result, retry] = useCheck(saved, secret, check)
  const [editing, setEditing] = useState(false)
  const [dot, title, detail] = status(saved, result, noun)
  const done = () => {
    setEditing(false)
    later(`${id}-add`)
  }
  return (
    <div className="col settings-block" style={{ gap: 20 }}>
      <StatusCard dot={dot} title={title} detail={detail} />
      {editing ? (
        <KeyEntry
          id={`${id}-key`}
          secret={secret as KeySecret}
          label={label}
          noun={noun}
          onSave={(key) =>
            void secrets.set(secret, key).then(() => {
              onChanged?.()
              if (saved) retry()
              done()
            })
          }
          onCancel={done}
        />
      ) : (
        <Group className="row" remember={false}>
          <Focusable focusKey={`${id}-add`} className="button outlined" onClick={() => setEditing(true)} scroll={toBlock}>
            <span>{saved ? `Replace ${noun}` : `Add ${noun}`}</span>
          </Focusable>
          {result?.state === 'failed' && (
            <Focusable focusKey={`${id}-check`} className="button outlined" onClick={retry} scroll={toBlock}>
              <span>Check again</span>
            </Focusable>
          )}
          {saved && (
            <Focusable
              focusKey={`${id}-remove`}
              className="button outlined danger"
              onClick={() => {
                void secrets.set(secret, null).then(() => onChanged?.())
                later(`${id}-add`)
              }}
              scroll={toBlock}
            >
              <span>Remove</span>
            </Focusable>
          )}
        </Group>
      )}
      <Hint text={help} />
    </div>
  )
}

// ---- Debrid account: the service, then its own sign-in ----

const DEBRID: Record<DebridService, { label: string; secret: Secret; noun: string; hint: string }> = {
  RealDebrid: {
    label: 'Real-Debrid',
    secret: 'real_debrid',
    noun: 'API token',
    hint: 'Sign in shows a code to enter at real-debrid.com/device on your phone or computer. Or choose Add API token and type your token from real-debrid.com/apitoken.',
  },
  AllDebrid: {
    label: 'AllDebrid',
    secret: 'all_debrid',
    noun: 'API key',
    hint: 'Sign in shows a code to enter at alldebrid.com/pin on your phone or computer. Or choose Add API key and type a key from alldebrid.com/apikeys.',
  },
}

function DebridGroup() {
  useStore(secrets)
  const prefs = useStore(settings)
  const service = DEBRID[prefs.debrid]
  // Each service keeps its own credential; the card shows the chosen one's.
  const saved = secrets.has(service.secret)
  const [check, retry] = useCheck(saved, prefs.debrid, () => playback.check())
  // How the credential is being added: a code shown on screen, or typed in.
  const [adding, setAdding] = useState<'code' | 'key' | null>(null)
  const signingIn = adding === 'code'

  /** Saves, then checks with the service; a rejected credential shows "Check failed". */
  function save(writes: [Secret, string | null][], focusAfter: string) {
    void writeSecrets(writes).then(() => {
      playback.onCredentialChanged()
      setAdding(null)
      retry()
      later(focusAfter)
    })
  }

  const signedIn = prefs.debrid === 'RealDebrid' && readRdOAuth(secrets.get('real_debrid_oauth')) != null
  const [dot, title, detail] = status(saved, check, service.noun, signedIn ? 'Signed in on this TV' : undefined, `No ${service.label} account on this TV yet.`)

  return (
    <div className="col" style={{ gap: 36 }}>
      <Header title="Debrid account" body="Sources play through your own debrid account." />
      {/* While signing in, the service stays put: the code belongs to one. */}
      {adding === null && (
        <div className="col" style={{ gap: 16 }}>
          <Label text="Service" />
          <Choice
            id="debrid"
            options={Object.keys(DEBRID) as DebridService[]}
            selected={prefs.debrid}
            label={(d) => DEBRID[d].label}
            onSelect={(d) => settings.update((p) => ({ ...p, debrid: d }))}
          />
        </div>
      )}
      {/* While a code shows, the status card goes: it only says "Not connected". */}
      {!signingIn && <StatusCard dot={dot} title={title} detail={detail} />}
      {adding === null && (
        <Group className="row" remember={false}>
          <Focusable focusKey="sign-in" className="button outlined" onClick={() => setAdding('code')} scroll={toBlock}>
            <span>{saved ? 'Sign in again' : 'Sign in'}</span>
          </Focusable>
          <Focusable focusKey="add-key" className="button outlined" onClick={() => setAdding('key')} scroll={toBlock}>
            <span>{saved ? `Replace ${service.noun}` : `Add ${service.noun}`}</span>
          </Focusable>
          {check?.state === 'failed' && (
            <Focusable focusKey="check-again" className="button outlined" onClick={retry} scroll={toBlock}>
              <span>Check again</span>
            </Focusable>
          )}
          {saved && (
            <Focusable
              focusKey="remove-key"
              className="button outlined danger"
              onClick={() => {
                // A Real-Debrid sign-in goes with its token.
                const gone: [Secret, null][] = prefs.debrid === 'RealDebrid' ? [['real_debrid', null], ['real_debrid_oauth', null]] : [['all_debrid', null]]
                void writeSecrets(gone).then(playback.onCredentialChanged)
                later('sign-in')
              }}
              scroll={toBlock}
            >
              <span>Remove</span>
            </Focusable>
          )}
        </Group>
      )}
      {adding === 'code' && prefs.debrid === 'AllDebrid' && (
        <PinSignIn
          onDone={(key) => save([['all_debrid', key]], 'sign-in')}
          onCancel={() => {
            setAdding(null)
            later('sign-in')
          }}
        />
      )}
      {adding === 'code' && prefs.debrid === 'RealDebrid' && (
        <DeviceSignIn
          onDone={(s: DeviceResult) =>
            save(
              [
                ['real_debrid', s.accessToken],
                ['real_debrid_oauth', writeRdOAuth({ clientId: s.clientId, clientSecret: s.clientSecret, refreshToken: s.refreshToken, expiresAt: Date.now() + s.expiresIn * 1000 })],
              ],
              'sign-in',
            )
          }
          onCancel={() => {
            setAdding(null)
            later('sign-in')
          }}
        />
      )}
      {adding === 'key' && (
        <KeyEntry
          id="key"
          secret={prefs.debrid === 'RealDebrid' ? 'real_debrid' : 'all_debrid'}
          label={prefs.debrid === 'RealDebrid' ? 'API token' : 'API key'}
          noun={service.noun}
          // A typed Real-Debrid token has nothing to renew, so an older sign-in goes.
          onSave={(key) => save(prefs.debrid === 'RealDebrid' ? [['real_debrid', key], ['real_debrid_oauth', null]] : [['all_debrid', key]], 'add-key')}
          onCancel={() => {
            setAdding(null)
            later('add-key')
          }}
        />
      )}
      {adding === null && <Hint text={service.hint} />}
    </div>
  )
}

/**
 * A text box on the TV (Android's EntryField). It takes the page's focus with the
 * remote's, so typing goes into it; OK opens the TV's keyboard. Left and Right move
 * the cursor, Up and Down leave. A masked box shows dots unless [show].
 */
function TextField({
  focusKey,
  value,
  onChange,
  placeholder,
  masked,
  show = false,
  maxLength,
}: {
  focusKey: string
  value: string
  onChange: (v: string) => void
  placeholder: string
  masked: boolean
  show?: boolean
  maxLength: number
}) {
  const input = useRef<HTMLInputElement>(null)
  return (
    <Focusable
      focusKey={focusKey}
      className="key-field"
      onFocus={() => input.current?.focus()}
      onBlur={() => input.current?.blur()}
      onClick={() => input.current?.focus()}
      onArrow={(dir) => dir === 'up' || dir === 'down'}
      scroll={toBlock}
    >
      <input
        ref={input}
        type={masked && !show ? 'password' : 'text'}
        value={value}
        placeholder={placeholder}
        autoComplete="off"
        autoCapitalize="off"
        autoCorrect="off"
        spellCheck={false}
        maxLength={maxLength}
        onChange={(e) => onChange(e.target.value)}
      />
    </Focusable>
  )
}

/**
 * Typing a key or token (Android's TokenEntry). It is hidden unless Show is on, and
 * never leaves the TV but to its own service.
 */
/**
 * A key typed with the remote or pasted with a phone (the SmartThings app's keyboard).
 * Spaces and line breaks a paste brings are dropped, the line under the field says what
 * the key looks like, and a QR code opens the page that has the key on a phone.
 */
function KeyEntry({
  id,
  secret,
  label,
  noun,
  onSave,
  onCancel,
}: {
  id: string
  secret: KeySecret
  label: string
  noun: string
  onSave: (key: string) => void
  onCancel: () => void
}) {
  const [draft, setDraft] = useState('')
  const [show, setShow] = useState(false)
  const [error, setError] = useState<string | null>(null)
  useBack(() => onCancel())
  useEffect(() => {
    const t = window.setTimeout(() => setFocus(`${id}-field`), 50)
    return () => clearTimeout(t)
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [])
  const submit = () => {
    const key = cleanKey(draft)
    if (!key) return setError(`Type the ${noun} first.`)
    // Keys and tokens are printable ASCII; anything else is a typo.
    if (!/^[!-~]{1,4096}$/.test(key)) return setError(`That doesn't look like ${article(noun)} ${noun}: it has spaces or other characters.`)
    onSave(key)
  }
  const look = describeKey(secret, draft)
  const page = KEY_PAGES[secret]
  return (
    <div className="key-entry">
    <div className="col" style={{ gap: 20, flex: 1, minWidth: 0 }}>
      <Label text={label} />
      <TextField
        focusKey={`${id}-field`}
        value={draft}
        onChange={(v) => {
          setDraft(cleanKey(v))
          setError(null)
        }}
        placeholder={`Paste or type the ${noun}`}
        masked
        show={show}
        maxLength={4096}
      />
      <Group className="row">
        <Focusable focusKey={`${id}-save`} className="button outlined" onClick={submit} scroll={toBlock}>
          <span>Save and check</span>
        </Focusable>
        <Focusable focusKey={`${id}-show`} className="button outlined" onClick={() => setShow((v) => !v)} scroll={toBlock}>
          <span>{show ? 'Hide' : 'Show'}</span>
        </Focusable>
        <Focusable focusKey={`${id}-cancel`} className="button outlined" onClick={onCancel} scroll={toBlock}>
          <span>Cancel</span>
        </Focusable>
      </Group>
      {error ? (
        <span className="error small">{error}</span>
      ) : (
        look && <span className={`small ${look.likely ? 'ok-text' : 'muted'}`}>{look.note}</span>
      )}
    </div>
      <div className="key-qr">
        <QrCode text={page} size={208} />
        <span className="small muted">
          Scan to open {bareUrl(page)} on your phone. Copy the {noun} there, then paste it into this field with the SmartThings app's keyboard.
        </span>
      </div>
    </div>
  )
}

const bareUrl = (url: string) => url.replace(/^https:\/\//, '').replace(/\/$/, '')

/**
 * AllDebrid sign-in by PIN: shows the code and where to enter it, then checks every
 * 5 s until it is entered. Leaving the screen stops the checks.
 */
function PinSignIn({ onDone, onCancel }: { onDone: (key: string) => void; onCancel: () => void }) {
  const [state, setState] = useState<PinState>({ step: 'loading' })
  const [round, setRound] = useState(0)
  useEffect(() => startPinSignIn(new AllDebridPin(), setState, onDone), [round]) // eslint-disable-line react-hooks/exhaustive-deps
  const showing = state.step === 'showing' ? state : null
  return (
    <CodeCard
      state={state}
      site={showing ? bareUrl(showing.pin.baseUrl) : 'alldebrid.com/pin'}
      code={showing?.pin.pin ?? ''}
      saving="Signed in. Saving the key…"
      expired="Get a new code and enter it within ten minutes."
      onAgain={() => {
        setState({ step: 'loading' })
        setRound((r) => r + 1)
      }}
      onCancel={onCancel}
    />
  )
}

/**
 * Real-Debrid sign-in by device code (docs/provider-protocols.md §5.8): shows the
 * code and real-debrid.com/device, then checks until it is approved there.
 */
function DeviceSignIn({ onDone, onCancel }: { onDone: (s: DeviceResult) => void; onCancel: () => void }) {
  const [state, setState] = useState<DeviceState>({ step: 'loading' })
  const [round, setRound] = useState(0)
  useEffect(() => startDeviceSignIn(new RealDebridDevice(), setState, onDone), [round]) // eslint-disable-line react-hooks/exhaustive-deps
  const showing = state.step === 'showing' ? state : null
  return (
    <CodeCard
      state={state}
      site={showing ? bareUrl(showing.code.verificationUrl) : 'real-debrid.com/device'}
      code={showing?.code.userCode ?? ''}
      saving="Signed in. Saving the token…"
      expired="Get a new code and enter it before it runs out."
      onAgain={() => {
        setState({ step: 'loading' })
        setRound((r) => r + 1)
      }}
      onCancel={onCancel}
    />
  )
}

/** The code to enter on a phone or computer, big, with where and for how long. Back cancels. */
function CodeCard({
  state,
  site,
  code,
  saving,
  expired,
  onAgain,
  onCancel,
}: {
  state: PinState | DeviceState
  site: string
  code: string
  saving: string
  expired: string
  onAgain: () => void
  onCancel: () => void
}) {
  useBack(() => onCancel())
  const again = state.step === 'expired' || state.step === 'error'
  useEffect(() => {
    const t = window.setTimeout(() => setFocus(again ? 'code-again' : 'code-cancel'), 50)
    return () => clearTimeout(t)
  }, [again])
  return (
    <div className="pin-card">
      {(state.step === 'loading' || state.step === 'done') && <span className="muted">{state.step === 'done' ? saving : 'Getting a code…'}</span>}
      {state.step === 'showing' && (
        <>
          <span className="muted">On your phone or computer, go to</span>
          <span className="pin-site">{site}</span>
          <span className="muted">and enter this code</span>
          <span className={`pin-code ${code.length > 8 ? 'long' : ''}`} data-testid="pin">
            {code}
          </span>
          <span className="muted small">
            Waiting for you to enter it · the code works for {Math.floor(state.left / 60)}:{String(state.left % 60).padStart(2, '0')} more
          </span>
        </>
      )}
      {state.step === 'expired' && (
        <>
          <span style={{ fontSize: 36 }}>The code expired</span>
          <span className="muted">{expired}</span>
        </>
      )}
      {state.step === 'error' && (
        <>
          <span style={{ fontSize: 36 }}>Couldn't get a code</span>
          <span className="muted">{state.message}</span>
        </>
      )}
      <Group className="row" style={{ marginTop: 16 }}>
        {again && (
          <Focusable focusKey="code-again" className="button" onClick={onAgain} scroll={toBlock}>
            <span>Get a new code</span>
          </Focusable>
        )}
        <Focusable focusKey="code-cancel" className="button outlined" onClick={onCancel} scroll={toBlock}>
          <span>Cancel</span>
        </Focusable>
      </Group>
    </div>
  )
}

// ---- Sources and Catalog ----

function SourcesGroup() {
  const prefs = useStore(settings)
  return (
    <div className="col" style={{ gap: 36 }}>
      <Header title="Sources" body="One public indexer is asked for streams. No account details are sent to it." />
      <div className="col" style={{ gap: 16 }}>
        <Label text="Indexer" />
        <Choice id="indexer" options={INDEXERS} selected={prefs.indexer} label={(i) => i} onSelect={(i) => settings.update((p) => ({ ...p, indexer: i }))} />
      </div>
    </div>
  )
}

const PROVIDER_LABELS: Record<MetadataProvider, string> = { Cinemeta: 'Cinemeta', Tmdb: 'TMDB' }

function CatalogGroup() {
  const prefs = useStore(settings)
  useStore(secrets)
  const first = prefs.providers[0] ?? 'Cinemeta'
  return (
    <div className="col" style={{ gap: 36 }}>
      <Header title="Catalog" body="The first provider runs browse and search; the other only fills in missing details." />
      <div className="col" style={{ gap: 16 }}>
        <Label text="Browse and search with" />
        <Choice
          id="provider"
          options={Object.keys(PROVIDER_LABELS) as MetadataProvider[]}
          selected={first}
          label={(p) => `${PROVIDER_LABELS[p]} first`}
          onSelect={(f) => settings.update((p) => ({ ...p, providers: [f, ...p.providers.filter((x) => x !== f)] }))}
        />
        {first === 'Tmdb' && !secrets.has('tmdb') && <Hint text="TMDB needs a token below. Until then, Cinemeta runs browse and search." />}
      </div>
      <div className="col" style={{ gap: 16 }}>
        <Label text="TMDB account (optional)" />
        <AccountCard
          id="tmdb"
          secret="tmdb"
          noun="key"
          label="TMDB API key or Read Access Token"
          check={() => new Tmdb(() => secrets.get('tmdb')).check()}
          help="Copy the API key (32 characters, easier to type) or the API Read Access Token from themoviedb.org/settings/api. This product uses the TMDB API but is not endorsed or certified by TMDB."
        />
      </div>
    </div>
  )
}

// ---- Playback ----

function PlaybackGroup({ onOpen }: { onOpen: (p: Picker) => void }) {
  const prefs = useStore(settings)
  const mode = PLAY_MODES[prefs.playMode]
  const skip = SKIP_MODES[prefs.skipMode]
  return (
    <div className="col" style={{ gap: 20 }}>
      <Header title="Playback" />
      <ValueRow focusKey="play-mode" title="When you press Play" value={mode.label} help={mode.help} onClick={() => onOpen('play')} />
      <SwitchRow
        focusKey="autoplay-next"
        title="Play the next episode"
        help="Counts down from 10 when the credits start."
        checked={prefs.autoplayNext}
        onChange={(on) => settings.update((p) => ({ ...p, autoplayNext: on }))}
      />
      <ValueRow
        focusKey="skip-mode"
        title="Skip intros and recaps"
        value={skip.label}
        help={prefs.skipMode === 'Off' ? skip.help : 'Times come from IntroDB, which gets the episode you play.'}
        onClick={() => onOpen('skip')}
      />
    </div>
  )
}

/** A setting with a few choices: its name, and its value on the right. OK opens the choices; only focus shows the help. */
function ValueRow({ focusKey, title, value, help, onClick }: { focusKey: string; title: string; value: string; help: string; onClick: () => void }) {
  return (
    <Focusable focusKey={focusKey} className="value-row" onClick={onClick} scroll={toBlock}>
      {(focused) => (
        <>
          <div className="col" style={{ flex: 1, gap: 6 }}>
            <span style={{ fontWeight: 500 }}>{title}</span>
            {focused && <span className="small help">{help}</span>}
          </div>
          <span className="value">{value}</span>
          <Icon name="chevron_right" size={40} />
        </>
      )}
    </Focusable>
  )
}

/** An on/off setting: the whole row takes focus, OK flips it. The word beside the switch says the state. */
function SwitchRow({ focusKey, title, help, checked, onChange }: { focusKey: string; title: string; help: string; checked: boolean; onChange: (on: boolean) => void }) {
  return (
    <Focusable focusKey={focusKey} className="value-row switch-row" onClick={() => onChange(!checked)} scroll={toBlock}>
      {(focused) => (
        <>
          <div className="col" style={{ flex: 1, gap: 6 }}>
            <span style={{ fontWeight: 500 }}>{title}</span>
            {focused && <span className="small help">{help}</span>}
          </div>
          <span className={`value ${checked ? 'on' : ''}`}>{checked ? 'On' : 'Off'}</span>
          <span className={`switch ${checked ? 'on' : ''}`}>
            <span />
          </span>
        </>
      )}
    </Focusable>
  )
}

/**
 * The choices of one setting, in a panel over the right. A tick marks the chosen one,
 * which takes focus first; only the focused one shows its help. OK picks; Back closes.
 */
function ChoicePanel<T extends string>({
  title,
  note,
  options,
  selected,
  label,
  help,
  onPick,
}: {
  title: string
  note?: string
  options: T[]
  selected: T
  label: (t: T) => string
  help: (t: T) => string
  onPick: (t: T) => void
}) {
  useEffect(() => {
    const t = window.setTimeout(() => setFocus(`pick-${selected}`), 50)
    return () => clearTimeout(t)
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [])
  return (
    <div className="filter-scrim" style={{ background: 'rgba(8, 9, 12, 0.6)' }}>
      <Group className="filter-panel" boundary focusKey="choice-panel" style={{ gap: 8 }}>
        <h2 style={{ fontSize: 44, marginBottom: note ? 8 : 28 }}>{title}</h2>
        {note && <p className="muted small choice-note">{note}</p>}
        {options.map((o) => (
          <Focusable key={o} focusKey={`pick-${o}`} className="choice" onClick={() => onPick(o)} scroll="none">
            {(focused) => (
              <>
                <span style={{ width: 40, color: focused ? undefined : 'var(--accent)' }}>{o === selected && <Icon name="check" size={40} />}</span>
                <span className="col" style={{ gap: 4 }}>
                  <span style={{ fontWeight: 600 }}>{label(o)}</span>
                  {focused && <span className="small">{help(o)}</span>}
                </span>
              </>
            )}
          </Focusable>
        ))}
      </Group>
    </div>
  )
}

// ---- Subtitles and audio ----

function SubtitlesGroup() {
  const prefs = useStore(settings)
  useStore(secrets)
  const all = commonLanguages()
  const name = (code: string) => all.find((l) => l.code === code)?.name ?? languageName(code) ?? code.toUpperCase()
  const codes = prefs.subtitleLanguages
  // The language whose Move earlier / Remove buttons are showing.
  const [editing, setEditing] = useState<string | null>(null)
  const [picking, setPicking] = useState<'subtitle' | 'audio' | null>(null)
  const audioShown: (string | null)[] = [null, ...new Set([...codes, ...(prefs.audioLanguage ? [prefs.audioLanguage] : [])])]
  const e = editing && codes.includes(editing) ? editing : null

  return (
    <div className="col" style={{ gap: 40 }}>
      <Header title="Subtitles and audio" body="While watching, change tracks with the captions button in the player controls." />

      <div className="col" style={{ gap: 16 }}>
        <Label text="Subtitles" />
        <Choice id="subs-on" options={[false, true] as const} selected={prefs.autoSubtitles} label={(on) => (on ? 'On when available' : 'Off')} onSelect={(on) => settings.update((p) => ({ ...p, autoSubtitles: on }))} />
        <Hint text="Forced subtitles for foreign dialogue always show." />
      </div>

      <div className="col" style={{ gap: 16 }}>
        <Label text="Subtitle languages, most wanted first" />
        <Group className="row chips wrap" focusKey="sub-langs">
          {codes.map((code, i) => (
            <Focusable
              key={code}
              focusKey={`sub-${code}`}
              className={`chip ${editing === code ? 'selected' : ''}`}
              onClick={() => {
                setEditing(editing === code ? null : code)
                setPicking(null)
              }}
              scroll={toBlock}
            >
              {i + 1} · {name(code)}
            </Focusable>
          ))}
          <Focusable
            focusKey="sub-add"
            className="chip"
            onClick={() => {
              setPicking(picking === 'subtitle' ? null : 'subtitle')
              setEditing(null)
            }}
            scroll={toBlock}
          >
            Add language
          </Focusable>
        </Group>
        {e ? (
          <Group className="row">
            {codes.indexOf(e) > 0 && (
              <Focusable
                focusKey="sub-earlier"
                className="button outlined"
                onClick={() =>
                  settings.update((p) => {
                    const l = [...p.subtitleLanguages]
                    const i = l.indexOf(e)
                    l.splice(i - 1, 0, ...l.splice(i, 1))
                    return { ...p, subtitleLanguages: l }
                  })
                }
                scroll={toBlock}
              >
                <span>Move earlier</span>
              </Focusable>
            )}
            {/* At least one language stays. */}
            {codes.length > 1 && (
              <Focusable
                focusKey="sub-remove"
                className="button outlined danger"
                onClick={() => {
                  setEditing(null)
                  settings.update((p) => ({ ...p, subtitleLanguages: p.subtitleLanguages.filter((c) => c !== e) }))
                  later('sub-add')
                }}
                scroll={toBlock}
              >
                <span>Remove</span>
              </Focusable>
            )}
            <Focusable
              focusKey="sub-done"
              className="button outlined"
              onClick={() => {
                setEditing(null)
                later(`sub-${e}`)
              }}
              scroll={toBlock}
            >
              <span>Done</span>
            </Focusable>
          </Group>
        ) : (
          <Hint text="OK on a language to move it earlier or remove it." />
        )}
        {picking === 'subtitle' && (
          <LanguageGrid
            options={all.filter((l) => !codes.includes(l.code))}
            onPick={(code) => {
              settings.update((p) => ({ ...p, subtitleLanguages: [...new Set([...p.subtitleLanguages, code])] }))
              setPicking(null)
              later('sub-add')
            }}
            onCancel={() => {
              setPicking(null)
              later('sub-add')
            }}
          />
        )}
      </div>

      <div className="col" style={{ gap: 16 }}>
        <Label text="Audio language" />
        <Group className="row chips wrap" focusKey="audio-langs">
          {audioShown.map((code) => (
            <Focusable
              key={code ?? 'default'}
              focusKey={`audio-${code ?? 'default'}`}
              className={`chip ${prefs.audioLanguage === code ? 'selected' : ''}`}
              onClick={() => settings.update((p) => ({ ...p, audioLanguage: code }))}
              scroll={toBlock}
            >
              {code ? name(code) : "Video's default"}
            </Focusable>
          ))}
          <Focusable
            focusKey="audio-other"
            className="chip"
            onClick={() => {
              setPicking(picking === 'audio' ? null : 'audio')
              setEditing(null)
            }}
            scroll={toBlock}
          >
            Other
          </Focusable>
        </Group>
        {picking === 'audio' && (
          <LanguageGrid
            options={all.filter((l) => !audioShown.includes(l.code))}
            onPick={(code) => {
              settings.update((p) => ({ ...p, audioLanguage: code }))
              setPicking(null)
              later('audio-other')
            }}
            onCancel={() => {
              setPicking(null)
              later('audio-other')
            }}
          />
        )}
      </div>

      <div className="col" style={{ gap: 16 }}>
        <Label text="Subtitle style" />
        <Group className="row" focusKey="sub-style">
          {(Object.keys(SUBTITLE_STYLES) as SubtitleStyle[]).map((style) => (
            <Focusable
              key={style}
              focusKey={`style-${style}`}
              className={`style-tile ${prefs.subtitleStyle === style ? 'selected' : ''}`}
              onClick={() => settings.update((p) => ({ ...p, subtitleStyle: style }))}
              scroll={toBlock}
            >
              <span className={`sub-sample ${style}`}>{SUBTITLE_STYLES[style]}</span>
            </Focusable>
          ))}
        </Group>
        <Choice
          id="sub-size"
          options={Object.keys(SUBTITLE_SIZES) as SubtitleSize[]}
          selected={prefs.subtitleSize}
          label={(s) => SUBTITLE_SIZES[s].label}
          onSelect={(s) => settings.update((p) => ({ ...p, subtitleSize: s }))}
        />
      </div>

      <div className="col" style={{ gap: 16 }}>
        <Label text="OpenSubtitles (optional)" />
        <AccountCard
          id="os"
          secret="opensubtitles_key"
          noun="API key"
          label="OpenSubtitles API key"
          check={() => openSubtitles.checkKey()}
          onChanged={() => openSubtitles.reset()}
          help="Finds subtitles from the player when a video has none in your language. Uses your own free API key, from API consumers in your opensubtitles.com profile."
        />
        {/* The sign-in comes and goes with the key. */}
        {secrets.has('opensubtitles_key') && <LoginCard />}
      </div>
    </div>
  )
}

function LanguageGrid({ options, onPick, onCancel }: { options: { code: string; name: string }[]; onPick: (code: string) => void; onCancel: () => void }) {
  useEffect(() => {
    const first = options[0]
    const t = window.setTimeout(() => setFocus(first ? `lang-${first.code}` : 'lang-cancel'), 50)
    return () => clearTimeout(t)
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [])
  return (
    <Group className="language-grid col" style={{ gap: 24 }} focusKey="lang-grid" remember={false}>
      <div className="row chips wrap">
        {options.map((l) => (
          <Focusable key={l.code} focusKey={`lang-${l.code}`} className="chip" onClick={() => onPick(l.code)} scroll={toBlock}>
            {l.name}
          </Focusable>
        ))}
      </div>
      <div className="row">
        <Focusable focusKey="lang-cancel" className="button outlined" onClick={onCancel} scroll={toBlock}>
          <span>Cancel</span>
        </Focusable>
      </div>
    </Group>
  )
}

/** OpenSubtitles sign-in: optional, but downloads need it once the anonymous allowance runs out. */
function LoginCard() {
  useStore(secrets)
  const saved = secrets.has('opensubtitles_user') && secrets.has('opensubtitles_password')
  const [result, retry] = useCheck<Allowance>(saved, 'login', (attempt) => openSubtitles.checkLogin(attempt > 0))
  const [editing, setEditing] = useState(false)
  const allowance = (a: Allowance) =>
    a.remaining != null && a.allowed != null ? `${a.remaining} of ${a.allowed} downloads left today.` : a.remaining != null ? `${a.remaining} downloads left today.` : 'Login saved on this TV.'
  const [dot, title, detail]: [string, string, string] = !saved
    ? ['var(--muted)', 'Not signed in', 'Optional. Signing in raises the daily download allowance.']
    : result?.state === 'ok'
      ? ['var(--ok)', 'Signed in', allowance(result.value)]
      : result?.state === 'failed'
        ? ['var(--error)', 'Sign-in failed', result.message]
        : ['var(--accent)', 'Signing in…', 'Login saved on this TV.']
  const done = () => {
    setEditing(false)
    later('os-login')
  }
  return (
    <div className="col settings-block" style={{ gap: 20 }}>
      <StatusCard dot={dot} title={title} detail={detail} />
      {editing ? (
        <LoginEntry
          onSave={(user, password) =>
            void writeSecrets([
              ['opensubtitles_user', user],
              ['opensubtitles_password', password],
            ]).then(() => {
              openSubtitles.reset()
              if (saved) retry()
              done()
            })
          }
          onCancel={done}
        />
      ) : (
        <Group className="row" remember={false}>
          <Focusable focusKey="os-login" className="button outlined" onClick={() => setEditing(true)} scroll={toBlock}>
            <span>{saved ? 'Change login' : 'Sign in'}</span>
          </Focusable>
          {result?.state === 'failed' && (
            <Focusable focusKey="os-retry" className="button outlined" onClick={retry} scroll={toBlock}>
              <span>Try again</span>
            </Focusable>
          )}
          {saved && (
            <Focusable
              focusKey="os-signout"
              className="button outlined danger"
              onClick={() => {
                void writeSecrets([
                  ['opensubtitles_user', null],
                  ['opensubtitles_password', null],
                ]).then(() => openSubtitles.reset())
                later('os-login')
              }}
              scroll={toBlock}
            >
              <span>Sign out</span>
            </Focusable>
          )}
        </Group>
      )}
    </div>
  )
}

/** The OpenSubtitles username and password; the password is hidden unless Show is on. */
function LoginEntry({ onSave, onCancel }: { onSave: (user: string, password: string) => void; onCancel: () => void }) {
  const [user, setUser] = useState('')
  const [password, setPassword] = useState('')
  const [show, setShow] = useState(false)
  const [error, setError] = useState<string | null>(null)
  useBack(() => onCancel())
  useEffect(() => {
    const t = window.setTimeout(() => setFocus('os-user'), 50)
    return () => clearTimeout(t)
  }, [])
  return (
    <div className="col" style={{ gap: 20 }}>
      <Label text="OpenSubtitles username" />
      <TextField
        focusKey="os-user"
        value={user}
        onChange={(v) => {
          setUser(v.trim().slice(0, 256))
          setError(null)
        }}
        placeholder="Username"
        masked={false}
        maxLength={256}
      />
      <Label text="OpenSubtitles password" />
      <TextField
        focusKey="os-password"
        value={password}
        onChange={(v) => {
          setPassword(v.slice(0, 256))
          setError(null)
        }}
        placeholder="Password"
        masked
        show={show}
        maxLength={256}
      />
      <Group className="row">
        <Focusable
          focusKey="os-signin"
          className="button outlined"
          onClick={() => (!user.trim() || !password.trim() ? setError('Type both the username and the password.') : onSave(user, password))}
          scroll={toBlock}
        >
          <span>Sign in</span>
        </Focusable>
        <Focusable focusKey="os-show" className="button outlined" onClick={() => setShow((v) => !v)} scroll={toBlock}>
          <span>{show ? 'Hide' : 'Show'}</span>
        </Focusable>
        <Focusable focusKey="os-cancel" className="button outlined" onClick={onCancel} scroll={toBlock}>
          <span>Cancel</span>
        </Focusable>
      </Group>
      {error && <span className="error small">{error}</span>}
    </div>
  )
}
