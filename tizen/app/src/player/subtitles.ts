// Text from AVPlay's onsubtitlechange, made fit to draw (Tizen only). Seen on the
// TV: lines joined by "\r<br>", and a trailing "\r" and NUL.

/** Plain text with "\n" between lines. Tags are dropped; nothing is ever drawn as HTML. */
export function cleanSubtitle(raw: string): string {
  return raw
    .replace(/\r?<br\s*\/?>/gi, '\n')
    .replace(/<[^>]{0,200}>/g, '')
    .replace(/\{\\[^}]{0,200}\}/g, '')
    .replace(/[\r\0]+/g, '')
    .split('\n')
    .map((l) => l.trim())
    .filter((l, i, all) => l !== '' || (i > 0 && i < all.length - 1))
    .join('\n')
    .trim()
}

/** How long a line stays when AVPlay gives no usable duration. */
export function subtitleMs(duration: unknown): number {
  const n = Number(duration)
  return Number.isFinite(n) && n > 0 ? Math.min(n, 15_000) : 3_000
}
