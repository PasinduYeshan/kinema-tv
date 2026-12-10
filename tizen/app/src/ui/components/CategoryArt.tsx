// The picture behind a category tile: a wide still from a popular title in that
// category, faded dark at the bottom so the name reads over it. Tiles in a row pick
// different titles. Without a picture the tile keeps its plain tint.
import { useEffect, useState } from 'react'
import { categoryKey, type Category } from '../../model/models'
import { catalog } from '../services'
import '../tiles.css'

/** A tile is about 300 px wide: the small still (480 px, ~15 KB) is plenty, not the full-width one. */
const tileSize = (url: string): string =>
  url.replace('images.metahub.space/background/medium/', 'images.metahub.space/background/small/').replace('image.tmdb.org/t/p/w780/', 'image.tmdb.org/t/p/w300/')

const art = new Map<string, string | null>()
const loading = new Map<string, Promise<string | null>>()
/** Titles already behind a tile, so two tiles don't show the same still. */
const used = new Set<string>()

function load(category: Category): Promise<string | null> {
  const key = categoryKey(category)
  const pending = loading.get(key)
  if (pending) return pending
  const kind = catalog.kinds(category)[0]
  const sort = kind ? catalog.sorts(category, kind)[0] : undefined
  const p = (kind && sort ? catalog.browse(category, kind, sort, 1) : Promise.resolve({ items: [], more: false }))
    .then((page) => {
      const withArt = page.items.filter((t) => t.background)
      const pick = withArt.find((t) => !used.has(t.id)) ?? withArt[0]
      if (pick) used.add(pick.id)
      const url = pick?.background ? tileSize(pick.background) : null
      art.set(key, url)
      return url
    })
    .catch(() => null)
    .finally(() => loading.delete(key))
  loading.set(key, p)
  return p
}

export function CategoryArt({ category }: { category: Category }) {
  const key = categoryKey(category)
  const [url, setUrl] = useState<string | null>(() => art.get(key) ?? null)
  const [shown, setShown] = useState(false)
  useEffect(() => {
    if (art.has(key)) return setUrl(art.get(key) ?? null)
    let live = true
    void load(category).then((u) => live && setUrl(u))
    return () => {
      live = false
    }
  }, [key]) // eslint-disable-line react-hooks/exhaustive-deps
  if (!url) return null
  return (
    <>
      <img className={`tile-art ${shown ? 'shown' : ''}`} src={url} alt="" width={296} height={144} loading="lazy" decoding="async" onLoad={() => setShown(true)} />
      <span className="tile-fade" />
    </>
  )
}
