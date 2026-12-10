// Port of the keyboard in SearchScreen.kt: the app's own grid of keys, so the
// results beside it stay in view. The keys are plain focusables in the caller's
// group, so arrows move between them by position.
import { Focusable } from '../focus'
import { Icon } from '../icons'

/** The keys, six to a row: letters, then digits. */
export const KEYS: string[] = [...'abcdefghijklmnopqrstuvwxyz', ...'123456789', '0']
const PER_ROW = 6

/** The key focus starts on. */
export const FIRST_KEY = 'key-a'

export function Keyboard({
  onType,
  onSpace,
  onDelete,
  onClear,
}: {
  onType: (key: string) => void
  onSpace: () => void
  /** One character; holding OK clears it all. */
  onDelete: (all: boolean) => void
  onClear: () => void
}) {
  const rows: string[][] = []
  for (let i = 0; i < KEYS.length; i += PER_ROW) rows.push(KEYS.slice(i, i + PER_ROW))
  return (
    <div className="keyboard">
      {rows.map((row, r) => (
        <div className="key-row" key={r}>
          {row.map((k) => (
            <Focusable key={k} focusKey={`key-${k}`} className="key" onClick={() => onType(k)} scroll="none">
              {k}
            </Focusable>
          ))}
        </div>
      ))}
      <div className="key-row">
        <Focusable focusKey="key-space" className="key label" style={{ flexGrow: 2 }} onClick={onSpace} scroll="none">
          Space
        </Focusable>
        <Focusable focusKey="key-delete" className="key" style={{ flexGrow: 1 }} onClick={() => onDelete(false)} onHold={() => onDelete(true)} scroll="none">
          <Icon name="backspace" size={36} />
        </Focusable>
        <Focusable focusKey="key-clear" className="key label" style={{ flexGrow: 1.3 }} onClick={onClear} scroll="none">
          Clear
        </Focusable>
      </div>
    </div>
  )
}
