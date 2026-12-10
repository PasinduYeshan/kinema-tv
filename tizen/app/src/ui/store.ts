// Reading the app's stores from React.
import { useSyncExternalStore } from 'react'

export interface Store<T> {
  readonly state: T
  subscribe(listener: () => void): () => void
}

export function useStore<T>(store: Store<T>): T {
  return useSyncExternalStore(store.subscribe, () => store.state)
}
