# The app's name, IDs and icon

Everything that names the app comes from this folder. To rename it, change
`app.json`; to change the icon, change `icon.svg` and run `npm run icon`.

| File | Holds | Used by |
|---|---|---|
| `app.json` `name` | The name on the TV's launcher, in the top bar and in the app's text | `config.xml` `<name>`, `<title>`, `src/app.ts` (`APP_NAME`), the `.wgt` file name, the OpenSubtitles User-Agent |
| `app.json` `package` | Tizen package ID, exactly 10 letters or digits | `config.xml`; the app ID is `<package>.<name without spaces>` |
| `app.json` `widgetId` | The widget's IRI, an identifier that is never fetched | `config.xml` |
| `package.json` `version` | The version, `x.y.z` | `config.xml`, the User-Agent |
| `icon.svg` | The launcher icon, 512 × 512, full bleed | `npm run icon` renders it to `public/icon.png` |
| `mark.svg` | The icon's doorway on its own | the top bar, next to the name (`APP_MARK` in `src/app.ts`) |

`config.template.xml` becomes `dist/app/config.xml` at build time, and
`identity.ts` checks the values: the build fails on a package ID or version
Tizen would refuse.

**Any rename is a new app on the TV.** Installing it doesn't replace the old
one, and the old app's keys and saved places stay with it. A new package ID
makes it a new app on Tizen. Even with the same package ID, Apps2Samsung sees
a different name as a different app, so it installs the build under a new
package ID of its own. Change `name`, `package` and `widgetId` together; then
sign in again, and remove the old app (`apps2samsung-cli uninstall <app id>
--tv <ip>`).

`npm run icon` needs Google Chrome (it renders the SVG headless). Commit both
`icon.svg` and `public/icon.png`; the build doesn't render the icon.
