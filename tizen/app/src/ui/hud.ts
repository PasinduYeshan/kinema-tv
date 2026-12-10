// A timing readout for measuring the app on the TV, where there are no dev tools.
// Built in only with VITE_HUD=1 (npm run tv with that set): ordinary builds leave it out.
//
// For each remote key it shows, in a corner, oldest first (the newest is the last line):
//  - frame: key press to the first frame drawn after it (what feels like lag);
//  - busy: main-thread tasks over 50 ms in the second after the key;
//  - react: React's own render time in the second after the key (the rest of busy is
//    the browser: style, layout, paint);
//  - settled: key press until the page stops changing for 300 ms (the screen is ready);
//  - heap: JavaScript memory in use.

type Row = { key: string; frame: number; busy: number; react: number; settled: number | null }

/** React renders: when each began and how long it took. Fed by the Profiler in main.tsx. */
let renders: { start: number; duration: number }[] = []
export function onRender(_id: string, _phase: string, actualDuration: number, _base: number, startTime: number): void {
  renders.push({ start: startTime, duration: actualDuration })
  if (renders.length > 400) renders = renders.slice(-200)
}

const KEEP = 10
const QUIET_MS = 300

export function startHud(): void {
  const box = document.createElement('div')
  box.setAttribute('style', [
    'position:fixed', 'right:16px', 'bottom:16px', 'z-index:99999', 'pointer-events:none',
    'background:rgba(0,0,0,0.82)', 'color:#fff', 'font:20px/1.35 monospace', 'padding:12px 16px',
    'border-radius:12px', 'white-space:pre', 'min-width:520px',
  ].join(';'))
  document.body.appendChild(box)

  const rows: Row[] = []
  let longTasks: { start: number; duration: number }[] = []
  try {
    new PerformanceObserver((list) => {
      for (const e of list.getEntries()) longTasks.push({ start: e.startTime, duration: e.duration })
      if (longTasks.length > 200) longTasks = longTasks.slice(-100)
    }).observe({ type: 'longtask', buffered: false })
  } catch {
    /* not supported: busy stays 0 */
  }

  let lastChange = performance.now()
  new MutationObserver(() => {
    lastChange = performance.now()
  }).observe(document.getElementById('root') ?? document.body, { subtree: true, childList: true, attributes: true, characterData: true })

  const names: Record<string, string> = { ArrowLeft: '←', ArrowRight: '→', ArrowUp: '↑', ArrowDown: '↓', Enter: 'OK' }
  const fmt = (n: number | null) => (n === null ? '   …' : String(Math.round(n)).padStart(4))
  const heap = () => {
    const m = (performance as Performance & { memory?: { usedJSHeapSize: number } }).memory
    return m ? `${Math.round(m.usedJSHeapSize / 1048576)} MB` : '?'
  }
  const draw = () => {
    const avg = (pick: (r: Row) => number | null) => {
      const xs = rows.map(pick).filter((x): x is number => x !== null)
      return xs.length ? xs.reduce((a, b) => a + b, 0) / xs.length : null
    }
    box.textContent = [
      `key  frame  busy react settled  (ms)  heap ${heap()}`,
      ...rows.map((r) => `${r.key.padEnd(4)} ${fmt(r.frame)}  ${fmt(r.busy)}  ${fmt(r.react)}  ${fmt(r.settled)}`),
      rows.length ? `avg  ${fmt(avg((r) => r.frame))}  ${fmt(avg((r) => r.busy))}  ${fmt(avg((r) => r.react))}  ${fmt(avg((r) => r.settled))}` : 'press a key',
    ].join('\n')
  }

  window.addEventListener(
    'keydown',
    (e) => {
      const t0 = e.timeStamp || performance.now()
      const row: Row = { key: names[e.key] ?? (e.key.length > 4 ? e.key.slice(0, 4) : e.key), frame: 0, busy: 0, react: 0, settled: null }
      // Two frames on: the first frame after the key has been drawn.
      requestAnimationFrame(() =>
        requestAnimationFrame(() => {
          row.frame = performance.now() - t0
          draw()
        }),
      )
      setTimeout(() => {
        row.busy = longTasks.filter((l) => l.start >= t0 && l.start < t0 + 1000).reduce((a, l) => a + l.duration, 0)
        row.react = renders.filter((r) => r.start >= t0 && r.start < t0 + 1000).reduce((a, r) => a + r.duration, 0)
        draw()
      }, 1100)
      const settle = () => {
        const now = performance.now()
        if (now - lastChange >= QUIET_MS || now - t0 > 5000) {
          row.settled = Math.max(0, Math.min(lastChange, now) - t0)
          draw()
        } else setTimeout(settle, 50)
      }
      lastChange = performance.now()
      setTimeout(settle, QUIET_MS)
      // Oldest first: read top to bottom, the newest press is the last line.
      rows.push(row)
      if (rows.length > KEEP) rows.shift()
      draw()
    },
    true,
  )
  draw()
}
