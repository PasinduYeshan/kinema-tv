// The app's name and version for the UI. Rename the app in brand/app.json, not here.
import brand from '../brand/app.json'
import { version } from '../package.json'
import mark from '../brand/mark.svg'

export const APP_NAME: string = brand.name
/** The doorway from the icon, shown next to the name in the top bar (inlined by Vite). */
export const APP_MARK: string = mark
export const APP_VERSION: string = version
