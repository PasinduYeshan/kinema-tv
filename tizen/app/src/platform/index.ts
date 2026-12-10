// The TV's platform APIs behind one small surface, with stand-ins for the browser
// preview (layout work on the Mac; no player behaviour).

export const onTv = typeof window !== 'undefined' && window.tizen != null

/** Secrets: tizen.keymanager on the TV; localStorage in the browser preview only. */
export const secureStore = {
  get(name: string): string | null {
    const km = window.tizen?.keymanager
    if (!km) return localStorage.getItem('secret.' + name)
    try {
      return km.getData({ name })
    } catch {
      return null // not saved yet
    }
  },

  set(name: string, value: string | null): Promise<void> {
    const km = window.tizen?.keymanager
    if (!km) {
      if (value == null) localStorage.removeItem('secret.' + name)
      else localStorage.setItem('secret.' + name, value)
      return Promise.resolve()
    }
    // saveData refuses a name that exists, so the old value goes first.
    try {
      km.removeData({ name })
    } catch {
      /* nothing saved under this name */
    }
    if (value == null) return Promise.resolve()
    return new Promise((ok, fail) => km.saveData(name, value, null, ok, fail))
  },
}

/** Remote keys beyond OK, arrows and Back, which come without registering. */
export const MEDIA_KEYS = ['MediaPlay', 'MediaPause', 'MediaPlayPause', 'MediaFastForward', 'MediaRewind', 'MediaStop'] as const

export function registerMediaKeys(): void {
  const input = window.tizen?.tvinputdevice
  if (!input) return
  for (const k of MEDIA_KEYS) {
    try {
      input.registerKey(k)
    } catch {
      /* a key this remote doesn't have */
    }
  }
}

/** Key codes as the TV sends them; the browser preview maps Escape and Backspace to Back. */
export const KEY = {
  left: 37,
  up: 38,
  right: 39,
  down: 40,
  enter: 13,
  back: 10009,
  play: 415,
  pause: 19,
  playPause: 10252,
  fastForward: 417,
  rewind: 412,
  stop: 413,
} as const

export function isBack(e: KeyboardEvent): boolean {
  // In the browser, Backspace in a text field deletes; it is Back everywhere else.
  const typing = e.target instanceof HTMLInputElement || e.target instanceof HTMLTextAreaElement
  return e.keyCode === KEY.back || (!onTv && (e.key === 'Escape' || (e.key === 'Backspace' && !typing)))
}

export function exitApp(): void {
  try {
    window.tizen?.application.getCurrentApplication().exit()
  } catch {
    /* the browser preview has nothing to exit */
  }
}

export function avplay(): AVPlay | null {
  return window.webapis?.avplay ?? null
}
