import './debugLog'
import { Profiler } from 'react'
import { createRoot } from 'react-dom/client'
import { onTv, registerMediaKeys } from './platform'
import { App } from './ui/App'
import { rescueLostFocus } from './ui/focus'
import './ui/app.css'

if (onTv) document.documentElement.classList.add('tv')
registerMediaKeys()
// Before every other key handler, so a lost focus is found again on the first press.
window.addEventListener('keydown', rescueLostFocus, true)
const root = createRoot(document.getElementById('root')!)
// The timing readout, only in a build made with VITE_HUD=1: it also times React's renders.
if (import.meta.env.VITE_HUD === '1') {
  void import('./ui/hud').then((m) => {
    m.startHud()
    root.render(
      <Profiler id="app" onRender={m.onRender}>
        <App />
      </Profiler>,
    )
  })
} else root.render(<App />)
