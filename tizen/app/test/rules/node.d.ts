// The app has no @types/node; pin.test.ts needs only these two Node functions.
declare module 'node:fs' {
  export function readFileSync(path: string, encoding: 'utf8'): string
}

declare module 'node:url' {
  export function fileURLToPath(url: string | URL): string
}
