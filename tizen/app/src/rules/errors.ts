// Port of the bridge's `CoreError` (core/src/lib.rs).

export type CoreErrorVariant = 'InvalidImdbId' | 'InvalidInfoHash'

const MESSAGES: Record<CoreErrorVariant, string> = {
  InvalidImdbId: 'Not a valid IMDb ID.',
  InvalidInfoHash: 'Not a valid torrent hash.',
}

/** Thrown where the bridge returns `Err(CoreError)`. */
export class CoreError extends Error {
  readonly variant: CoreErrorVariant

  constructor(variant: CoreErrorVariant) {
    super(MESSAGES[variant])
    this.name = 'CoreError'
    this.variant = variant
  }
}
