// The app's long-lived parts, made once.
import { Catalog } from '../data/catalog'
import { Library } from '../data/library'
import { Playback } from '../data/playback'
import { Secrets } from '../data/secrets'
import { Settings } from '../data/settings'
import { RecentSearches } from '../data/recentSearches'
import { IntroDb } from '../providers/introDb'
import { OpenSubtitles } from '../providers/openSubtitles'

const storage = typeof localStorage !== 'undefined' ? localStorage : { getItem: () => null, setItem: () => undefined }

export const settings = new Settings(storage)
export const library = new Library(storage)
export const secrets = new Secrets()
export const catalog = new Catalog(settings, () => secrets.get('tmdb'))
export const playback = new Playback(settings, secrets)
export const introDb = new IntroDb()
export const recentSearches = new RecentSearches(storage)
export const openSubtitles = new OpenSubtitles(
  () => secrets.get('opensubtitles_key'),
  () => {
    const user = secrets.get('opensubtitles_user')
    const password = secrets.get('opensubtitles_password')
    return user && password ? [user, password] : null
  },
)
