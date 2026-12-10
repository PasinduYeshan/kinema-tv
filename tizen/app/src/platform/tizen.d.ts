// The parts of the Samsung TV web APIs this app uses. Present only on the TV.

interface TizenKeyManager {
  saveData(name: string, data: string, password: string | null, ok?: () => void, fail?: (e: Error) => void): void
  getData(alias: { name: string }, password?: string | null): string
  removeData(alias: { name: string }): void
}

interface TizenInputDevice {
  registerKey(name: string): void
  getKey(name: string): { name: string; code: number } | null
}

interface TizenApplication {
  getCurrentApplication(): { exit(): void; hide(): void }
}

interface Tizen {
  keymanager: TizenKeyManager
  tvinputdevice: TizenInputDevice
  application: TizenApplication
}

interface AVPlayTrack {
  index: number
  type: 'VIDEO' | 'AUDIO' | 'TEXT' | string
  extra_info: string
}

interface AVPlayListener {
  onbufferingstart?: () => void
  onbufferingprogress?: (percent: number) => void
  onbufferingcomplete?: () => void
  oncurrentplaytime?: (ms: number) => void
  onstreamcompleted?: () => void
  onevent?: (type: string, data: string) => void
  onerror?: (type: string) => void
  onsubtitlechange?: (duration: number, text: string, type: number, attributes: unknown) => void
}

interface AVPlay {
  open(url: string): void
  close(): void
  prepareAsync(ok: () => void, fail: (e: unknown) => void): void
  setDisplayRect(x: number, y: number, w: number, h: number): void
  setListener(l: AVPlayListener): void
  play(): void
  pause(): void
  stop(): void
  seekTo(ms: number, ok?: () => void, fail?: (e: unknown) => void): void
  getState(): 'NONE' | 'IDLE' | 'READY' | 'PLAYING' | 'PAUSED' | string
  getDuration(): number
  getCurrentTime(): number
  getTotalTrackInfo(): AVPlayTrack[]
  getCurrentStreamInfo(): AVPlayTrack[]
  setSelectTrack(type: 'AUDIO' | 'TEXT', index: number): void
  setSilentSubtitle(silent: boolean): void
  setStreamingProperty(name: string, value: string): void
  /** Between open() and prepare(): how much AVPlay holds before it plays, or resumes after a stall. */
  setBufferingParam(option: 'PLAYER_BUFFER_FOR_PLAY' | 'PLAYER_BUFFER_FOR_RESUME', unit: 'PLAYER_BUFFER_SIZE_IN_SECOND' | 'PLAYER_BUFFER_SIZE_IN_BYTE', amount: number): void
  suspend(): void
  restore(url?: string, resumeMs?: number, prepare?: boolean): void
  getVersion(): string
}

interface Window {
  tizen?: Tizen
  webapis?: { avplay: AVPlay }
}
