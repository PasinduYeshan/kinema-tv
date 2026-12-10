import { readFileSync } from 'node:fs'
import type { Plugin } from 'vite'
import { defineConfig } from 'vitest/config'
import react from '@vitejs/plugin-react'
import brand from './brand/app.json'
import { version } from './package.json'
import { fill, tizenIdentity } from './brand/identity'

const identity = tizenIdentity(brand, version)

/** Puts the name from brand/app.json in <title>, and writes config.xml from config.template.xml. */
function appIdentity(): Plugin {
  return {
    name: 'app-identity',
    transformIndexHtml: (html) => html.replace(/%APP_NAME%/g, fill('{{name}}', identity)),
    generateBundle() {
      const template = readFileSync(decodeURIComponent(new URL('./config.template.xml', import.meta.url).pathname), 'utf8')
      this.emitFile({ type: 'asset', fileName: 'config.xml', source: fill(template, identity) })
    },
  }
}

/**
 * The TV opens index.html from file://, where module scripts and crossorigin
 * requests may be refused. Emit one classic script instead.
 */
function classicScript(): Plugin {
  return {
    name: 'classic-script',
    apply: 'build',
    transformIndexHtml: {
      order: 'post',
      handler: (html) =>
        html
          .replace(/<script type="module" crossorigin src=/g, '<script defer src=')
          .replace(/ crossorigin/g, ''),
    },
  }
}

/** Set for the timing build: VITE_HUD=1 npm run tv. */
const hud = (globalThis as { process?: { env: Record<string, string | undefined> } }).process?.env.VITE_HUD === '1'

export default defineConfig({
  base: './',
  // The timing build (VITE_HUD=1) uses React's profiling build, so the timer can show React's own time.
  resolve: hud ? { alias: { 'react-dom/client': 'react-dom/profiling' } } : {},
  plugins: [react(), appIdentity(), classicScript()],
  build: {
    target: 'es2020',
    outDir: 'dist/app',
    emptyOutDir: true,
    modulePreload: false,
    rollupOptions: {
      output: { format: 'iife', inlineDynamicImports: true, entryFileNames: 'main.js', assetFileNames: '[name][extname]' },
    },
  },
  test: { globals: true, environment: 'node', include: ['test/**/*.test.ts'] },
})
