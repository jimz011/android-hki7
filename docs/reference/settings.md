# Settings map

Settings is grouped under six headings: Your Home, Personalize, Tablet Mode, Services & Data, Home
Assistant (administrators only) and HKI 7. This page lists what is on each screen, in the order the
app shows them.

## Your Home

*Identity and connection.*

### Account

Your profile as this app knows it.

- **Name** and **avatar image**
- **Person entity** — which `person.*` entity is you
- **Birthday**

### Connection

- **Home Assistant instances** — the list of homes, the active one, rename and remove, and
  **Add Home Assistant instance**. Each home keeps its own login, dashboard, notification and
  location settings. Swipe left from the upper-right edge of the dashboard to switch. The active
  home shows its Home Assistant version under its address.
- **Active connection** — current status and which route is in use, with **Refresh connection**.
- **Remote access (optional)** — external URL or Nabu Casa URL.
- **Local network (optional)** — internal URL plus home Wi-Fi names, with **Add current network**.
  On those networks the app connects via the internal URL.
- **Connection log** — a live diagnostic of connection attempts, reconnects, sync and
  subscriptions. Last 300 lines, cleared on every app launch, with copy and clear buttons.
- **Home Assistant logs** — Home Assistant's own log. **Condensed** shows the grouped entries from
  `system_log/list` (tap one for its source, how often it occurred and the traceback); **Full** shows
  the raw log from `/api/error_log`. Level filters for errors, warnings, info and debug, refresh,
  and copy of what is shown. Both need an administrator account.
- **Maintenance** — **Restart Home Assistant**. Administrative, disruptive, and deliberately the
  last thing on the screen.

[:octicons-arrow-right-24: Connect to Home Assistant](../getting-started/connect.md)

### Location

*Device tracker and geocoded location.*

- **Device tracker** — the master switch
- **Android location permission** — current state: allowed always / while using / not allowed,
  with **Allow all the time**
- **Battery optimisation** — with **Disable battery optimisation**
- **Background usage** — unrestricted is what presence needs
- **Update location now**
- **High accuracy mode** — continuous GPS for live tracking; uses much more battery

[:octicons-arrow-right-24: Presence and location](../guide/presence.md)

## Personalize

*Dashboards, visual style, and everyday navigation.*

### Dashboard

The subtitle shows whether the dashboard is in **Automatic** or **Manual** mode.

- **Dashboards** — create, switch, duplicate, delete
- **Navigation bar** — order and visibility, and **Create custom page**. Home and Rooms are always
  shown. The [home lab](../guide/home-lab.md#pages) tabs (UniFi, Unraid, NZBHydra, Immich, Stash,
  Calibre-Web) are listed with what each one still needs until it can appear. The pencil next to **3D home** sets up
  the [3D model](../guide/3d-home.md)
- **Media players** — rename players and choose which may appear in the media bar
- **Popups** — create and edit shared custom popups, and set up
  [camera popups](../guide/wall-tablets.md#camera-popups)

[:octicons-arrow-right-24: Dashboards](../guide/dashboards.md)
[:octicons-arrow-right-24: Custom pages](../guide/custom-pages.md)

### Appearance

*Theme and navigation bar.*

- **Visual style** — colour, typography and component shape
- **Theme** — mode (System / Light / Dark) and colour (System / Rose / Green / Blue / Amber /
  Custom), plus separate system light and dark theme colours, and **Active buttons**: the fill of
  buttons, tiles and badges that are on (theme colour or your own) with an **Intensity** slider
- **Fonts** — text size, boldness (Thinner −200 → Boldest +300), and font family with a preview
- **Language** — follow the system, or pick one of 36 languages
- **Corners** — Sharp / Modern / Round, applied to every button, card and widget
- **Icons** — animated entity icons, and the four weather-animation switches
- **Header** — full or compact dashboard header
- **Force high refresh rate**

The look is saved per Home Assistant connection; refresh rate, clock format and icon animations
are shared by every home.

[:octicons-arrow-right-24: Appearance](../guide/appearance.md)

## Tablet Mode

*Screensaver and wall-tablet features for this device.*

### Screensaver

*Idle clock, weather, and calendar for wall tablets.*

- **Enable screensaver** and the idle timeout
- **Layout** — clock and info bar, or clock only
- **Background** — dark or photo
- **Weather**, **indoor climate** and **calendar** panels
- **Shortcuts** — up to four buttons

[:octicons-arrow-right-24: Screensaver](../guide/wall-tablets.md#screensaver)

### Device

*Sensors and tablet camera for Home Assistant.*

- **Extra device sensors** — screen on/off, brightness, Wi-Fi name and local IP; off on new
  installs
- **Live camera stream** — front or back camera, stream port, and the stream URL to copy

[:octicons-arrow-right-24: Wall tablets](../guide/wall-tablets.md#extra-device-sensors)

## Services & Data

*Messages, safety and portability.*

### Android Auto & Wear OS

*Choose what appears in the car and on your watch.*

- **Quick actions** — the curated list both surfaces read; each entry has its own name, icon and
  tap action, is shown or hidden per surface, and can be reordered
- A warning on any entry that would do nothing away from the dashboard, such as a lock with no
  explicit action chosen
- **Watch thermostat** — the climate entities the watch's thermostat tile adjusts; pick several and
  the tile cycles between them
- On a copy not installed from Google Play, a note that Android Auto will not appear and the car
  toggles dimmed, since Auto refuses apps installed any other way

[:octicons-arrow-right-24: Android Auto and Wear OS](../guide/car-and-watch.md)

### Notifications

*Push delivery and history.*

- An explanation that notifications are delivered over the app's live connection whenever it is
  open — send them from Home Assistant with the notify service for this device, and swipe in from
  the left edge to see the history
- **Show notifications in Android Auto** — Home Assistant notifications also appear on the car
  screen, with at most two buttons. Off by default.
- **Background notifications** — keeps a persistent connection while the app is closed; required
  while multiple homes receive notifications
- **Backup delivery with a push app** — optional; notifications that cannot be delivered directly
  arrive through a UnifiedPush app you install yourself, such as ntfy. Off by default.
- **Hide Connection Notification** — turns off the "Notification connection" channel; the
  connection keeps working, only its notification disappears
- **Keep notifications for** — 12 hours, 24 hours, 48 hours (default), 7 days, 30 days, or until
  you delete them; the panel holds at most 200, and archived notifications are never removed
- **Event timeline** — a pointer to where it is configured, since that is set once for the whole
  family rather than per device

[:octicons-arrow-right-24: Notifications](../guide/notifications.md)

### Backup & Restore

*Save or restore dashboard configuration.*

- Local file, Google Drive, and Home Assistant destinations
- Daily automatic Google Drive backup, keeping the newest 14
- Restore from any listed backup

[:octicons-arrow-right-24: Backup and restore](../guide/backup.md)

### Family Sharing

*Parental controls, dashboard sharing and permissions.* Needs the
[HKI 7 Cloud](https://github.com/jimz011/HKI7-Cloud-Component) component, and is admin-only.

Tabs: **Dashboards**, **Parental controls**, **Permissions**, **Presence**, **Devices**,
**Events**. Each says for itself if it needs a newer component than the one installed.

[:octicons-arrow-right-24: Family sharing](../guide/family-sharing.md)

### Connected Apps

*Other apps this dashboard can show.* Nothing here needs Home Assistant or the HKI 7 Cloud
component — these are separate services you host yourself, and the connection belongs to this
device rather than to a dashboard or a server.

**TidyShop** connects this phone to a family shopping-list connector, which the
[to-do widget](../guide/widgets.md#syncing-with-tidyshop) can then show. Connecting uses an invite,
device, or recovery code rather than a password; this device signs its own requests with a key it
generates in the Android Keystore. **Leave family** deletes that key. Until connected, the screen lists what is
needed (the TidyShop app and a self-hosted connector), the steps to connect, and links to the setup
guide and the connector on GitHub.

Below it, in this order: **NZBHydra**, **Immich**, **MeTube**, **Tautulli**, **Duplicacy**,
**your_spotify**, **Stash**, **OpenBooks** and **Calibre-Web**. Each takes the service's address
and, where it has one, an API key or login, with **Test**, **Save** and **Disconnect**, and a
**Single sign-on** section for a service behind a sign-in page. NZBHydra also chooses the downloader
results are sent to. Everything is stored per home on this device and left out of backups.

**Authentik** stores an app password and the connected apps it may be sent to, so apps behind
Authentik stay signed in without visiting the sign-in page.
[:octicons-arrow-right-24: Authentik app password](../guide/connected-apps.md#authentik-app-password)

[:octicons-arrow-right-24: Connected apps](../guide/connected-apps.md)

### NFC Tags

*Read and write tags that trigger Home Assistant.* Only shown in full on a phone with NFC.

- **Scan** — recent scans and writes; a tag tapped anywhere in HKI 7 is reported, not only here
- **Write** — generate a new tag ID or enter an existing one, with an optional label kept on this
  phone
- **Read tags while HKI 7 is closed** — writes an Android Application Record so a tap is reported
  by HKI 7 even while it is closed, without the app opening; off writes a plain tag the official
  app opens instead

[:octicons-arrow-right-24: NFC tags](../guide/nfc-tags.md)

### App lock

*PIN, biometrics and locked pages.* Kept on this device for your own account only: not backed up,
not shared with family, not sent to Home Assistant.

- **Set a PIN** (4 to 8 digits), **Change PIN**, **Remove PIN** and **Forgot PIN** (confirmed with
  the device's screen lock)
- **Lock the app** — ask for the PIN or biometrics when HKI 7 opens
- **Biometrics** — fingerprint, face or the device's screen lock
- **Lock again after** — immediately, 30 seconds, 1, 5 or 15 minutes in the background
- How many pages are locked; pages and rooms are locked from their own settings

[:octicons-arrow-right-24: App lock and page locks](../guide/app-lock.md)

## Home Assistant

*Your server's own pages, opened full screen inside HKI 7.* **Administrators only** — the pages
behind these links administer Home Assistant itself, so the category is hidden for everyone else.
Admin status comes from Home Assistant's own `auth/current_user`, so it does not depend on the
HKI 7 Cloud component. Also hidden on the demo home, which has no server behind it.

| Entry | Opens |
| --- | --- |
| **Home Assistant settings** | Integrations, devices, areas and automations |
| **Developer Tools** | States, services, templates and events |
| **Home Assistant Marketplace** | Community integrations and frontend add-ons (formerly HACS), at `/marketplace` |

Each opens already signed in. The frontend asks the app for a short-lived token as it boots, over
the same `external_auth` bridge the official companion app uses — nothing is copied into the page's
storage, and a token is never handed to a document that is not on your server's own origin.

Home Assistant's sidebar is hidden, since HKI 7's own header already provides Back and Close. Back
walks the page's own history first, so a settings page several levels deep steps back through them
before the page closes.

## HKI 7

*Project information, licensing and community support.*

The bottom of the Settings menu shows the installed HKI 7 version and the connected home's Home
Assistant version, and under them a line such as *HKI 7 1.4.2 available • Home Assistant
2026.12.3 available* when either has a newer version. The same line is on the About page. See
[Newer versions](#newer-versions).

### About

What HKI 7 is and how it is built, with the HKI 7 and Home Assistant versions. Also where **app
updates** live: HKI 7 checks once a day and tells you when a newer version is out.

What it checks depends on where this copy came from. A copy you installed yourself watches the
GitHub releases and hears about a release as soon as it is published. A copy from Google Play is
told only once **Play** has the update ready for your device — releases reach Play gradually, so
for a while a version exists on GitHub that Play cannot yet install, and announcing it would send
you to a listing still showing the version you already have.

**Update now** goes to Play or to the release page accordingly. An app distributed through Play may
not update itself by any other route.

#### Newer versions

The *available* line at the bottom of Settings and on the About page is worked out like this. Both
are checked at most every six hours, while Settings is open.

**Home Assistant.** If Home Assistant's [Version](https://www.home-assistant.io/integrations/version/)
integration is installed, its sensors decide. You can have several, on different channels
(stable, beta, dev); HKI 7 takes the one on your own channel. Your channel is the one of the
version you run, or beta or dev when Supervisor's own Home Assistant Core update offers a beta or
dev build, so a home on the beta channel still counts as beta while it runs a stable release
between two betas. With no sensor on your channel, the nearest channel is used, and of several
sensors on one channel the newest version wins. The integration names the channel only in the
sensor's name (*Home Assistant Versions Beta*, `sensor.home_assistant_versions_beta`), which is
where HKI 7 reads it; for an administrator it also recognises renamed sensors. The *Current
version* sensor, which repeats what you run, is not used.

Without Version sensors, HKI 7 reads Home Assistant's public version files: home-assistant.io's
for stable, and version.home-assistant.io (the file Supervisor itself installs from) for beta and
dev.

**HKI 7.** The newest GitHub release, under the same Play rule as above. If the copy you run is
newer than that release (a development build, or a Play version whose GitHub release has not been
published yet), HKI 7 compares with the version on the develop branch instead and shows it as
*(develop)*. With **Tell me about new releases** off, HKI 7 does not check at all.

### License

Open-source and premium licensing.

### Support

Ways to help the project without buying Premium.
