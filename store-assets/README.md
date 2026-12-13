# Store assets

Graphics for the Google Play store listing. These are **not** bundled into the
app — Play Console hosts them separately from the APK/AAB, so updating the
launcher icon in `app/src/main/res` does not change what the store shows.

## Files

- `play_store_icon_512.png` — the Play Store app icon. 512×512, 32-bit PNG,
  fully opaque (no alpha); Play rounds the corners itself. The mark is sized to
  ~60% of the tile so it matches the on-device launcher icon's visible size
  (the launcher crops to the central 72dp of the adaptive icon, but Play shows
  the full square).
- `play_feature_graphic_1024x500.png` — the Play Store feature graphic (the
  banner at the top of the listing / used for promos). 1024×500, 24-bit PNG,
  no alpha. Uses the same blue gradient as the icon, with the house mark and the
  "HKI 7" wordmark + tagline. Keep important content away from the edges — Play
  can crop it and may overlay a play button when a promo video is set.

- `play_release_notes.txt` — the "What's new" text for the current Play release.
  Play caps this at **500 characters per language**, counting line breaks, so it
  is deliberately shorter than `CHANGELOG.md` and the in-app What's new dialog:
  headline changes only, in the reader's terms. Rewrite it for each release
  rather than appending; Play shows only the latest.

- **Screenshots** — copies of the Play listing's screenshots live in `docs/assets/screenshots/`,
  so the docs site can publish them too; the GitHub README and the docs homepage both use them (in
  the listing's order: eight phone, two tablet, two Wear OS). Phone and tablet shots are resized to
  720 px high JPEGs and shown at 360 px; the watch shots keep 480 px with the round face cut out on
  a transparent background. When the listing's screenshots change, replace these and update both
  rows, keeping each image's `width` and `height` attributes. In the README they sit in a `<pre>`
  rather than a table: a `<pre>` scrolls sideways on GitHub, while a table shrinks its images to
  fit the page.

## Updating the store icon

Play Console → the app → **Grow → Store presence → Main store listing** →
**App icon** → upload `play_store_icon_512.png` → **Save**. The feature graphic
lives on the same screen under **Feature graphic**. Keep both in sync with
`app/src/main/res/drawable-*/ic_launcher_foreground.png` and
`ic_launcher_background.xml` whenever the launcher mark or gradient changes.
