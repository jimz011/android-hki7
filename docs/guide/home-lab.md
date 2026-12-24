# Home lab

HKI 7 has pages and widgets for the servers many Home Assistant households run next to it: the
network, the storage server, downloaders, media servers and photo libraries.

They come from two kinds of source:

- **Home Assistant integrations.** UniFi Network, UniFi Protect, UniFi Access, Unraid, SABnzbd,
  NZBGet, qBittorrent, Transmission, Sonarr, Radarr, Lidarr, Plex, AdGuard Home, Ombi, GitHub,
  Uptime Kuma, UptimeRobot, Xbox, Speedtest.net, APC UPS Daemon, Network UPS Tools and Radio
  Browser are read from your Home Assistant. Nothing has to be set up in HKI 7: once the integration is installed,
  its page or widget is offered.
- **Services HKI 7 talks to directly.** NZBHydra, Immich, MeTube, Tautulli, Duplicacy,
  your_spotify, Stash, OpenBooks and Calibre-Web have no Home Assistant integration that covers
  what HKI 7 shows. You point HKI 7 at them under **Settings › Connected Apps**.
  [:octicons-arrow-right-24: Connected apps](connected-apps.md)

!!! info "Added in 1.4.0"

    Older versions have none of the pages, widgets or connected apps on this page.

The [demo home](../getting-started/connect.md) has sample data for all of them, so every page and
widget can be tried without a server.

## Pages

Up to six extra tabs can join the navigation bar:

| Tab | Appears once |
| --- | --- |
| **UniFi** | The UniFi Network, UniFi Protect or UniFi Access integration is installed |
| **Unraid** | An Unraid integration is installed |
| **NZBHydra** | NZBHydra is set up under Connected Apps |
| **Immich** | Immich is set up under Connected Apps |
| **Stash** | Stash is set up under Connected Apps |
| **Calibre-Web** | Calibre-Web is set up under Connected Apps |

Order and hide them under **Settings › Dashboard › Navigation Bar** like any other tab. A tab whose
source is missing is listed there with what it needs, for example *Shown once the UniFi Network
integration is installed*. UniFi sits after Battery, and Unraid after UniFi.

A page with its tab hidden can still be opened from its widget, as a page of its own on top of the
dashboard. Each page has its own settings (pull down on the header), and an admin can hide any of
the six from family members under [Family Sharing](family-sharing.md#parental-controls).

### UniFi

The UniFi page brings together what the UniFi integrations put in Home Assistant. The page
settings choose which of **UniFi Network**, **UniFi Protect** and **UniFi Access** it shows.

**Overview**

: The gateway, internet download and upload, how many devices are online and how many clients are
  connected, and a network-health line: *Everything is online*, the number of devices offline, or
  the number of firmware updates waiting.

**Devices**

: Gateways, switches, access points, PDUs and consoles, each with its product photo and name. A
  device opens a dialog with its state, CPU, memory, temperature and uptime, its ports (with PoE
  and link state, named as on the controller), its outlets on a PDU, which device it connects
  through and which devices it feeds. An access point lists its connected clients. A switch lists
  every wired client that is online, because Home Assistant does not say which switch a wired
  client is plugged into. **Restart**, **Power cycle** and **Install update** ask first.

**Wi-Fi**

: Every network with its client count and an enable switch. A network opens a dialog with a
  **Join with a QR code** picture, **New password** (every device has to join again, so it asks
  first), **Copy name**, and a shortcut to the phone's own Wi-Fi settings.

**Clients**

: Every tracked client, searchable by name, IP or MAC address, with block and unblock.

**Rules**

: Networks, VPN, port forwards, traffic rules and routes, firewall rules and app restrictions, when
  the community [UniFi Network Rules](https://github.com/sirkirby/unifi-network-rules) integration
  (or a similar one) exposes them.

**Protect**

: Cameras and doorbells as a snapshot grid, and the other Protect devices (lights, sensors, chimes,
  locks, viewers) as rows. A device opens a dialog with four tabs: **Live** (a refreshing snapshot,
  detections and quick switches, and the full live stream on tap), **Controls** (every switch,
  select, number, light, siren, lock and button; buttons ask first), **Events** (the last 24 hours
  of detections and rings, each with its snapshot and a clip that plays in the app) and **Info**.
  The clip player has a timeline, 10-second skip back and forward, and 0.5× to 4× speed.

    A Protect camera opens this dialog wherever you tap it, including on the Security page.

**Access**

: UniFi Access doors and hubs, with their locks, unlock buttons and readings. The lockdown and
  evacuation switches act on every door at once, so they ask before switching.

!!! note "Things the UniFi integration creates switched off"

    Home Assistant's UniFi integration creates the client trackers, the per-device client counts,
    the Wi-Fi QR codes and the new-password button **disabled**. Where one of those is needed, the
    page says so and offers **Enable in Home Assistant**, which switches the entity on in Home
    Assistant's entity registry. Home Assistant then reloads UniFi, which takes about half a
    minute. A QR code can be turned off again from the same dialog.

Product photos and names come from Ubiquiti's public device catalogue
(`static.ui.com`), cached for a week. Only the catalogue is downloaded; nothing about your network
is sent.

### Unraid

The Unraid page groups a server the way Unraid's own dashboard does:

- **Overview** — server health (*All disks healthy*, array stopped, or the number of disks needing
  attention), the array, CPU, memory and uptime.
- **Disks** — parity, data disks, cache, pools and the boot flash, each with temperature, health,
  spin state and used, free and total space.
- **Parity** — whether a check is running, the last check and its errors.
- **Shares**, **Docker** and **VMs**.
- **System** — UPS, network, temperatures and fans, and the server's own buttons (**Actions**),
  each behind a confirm step.

Containers and virtual machines show whether they are running, paused or stopped, with a menu to
**Start**, **Stop**, **Restart**, **Pause** and **Resume**. HKI 7 uses the integration's buttons
or services where it has them and the container's switch otherwise; a restart with only a switch
turns it off, waits for it to stop, and turns it back on. Stop and Restart ask first.

A slot Unraid reports as empty (`DISK_NP` with no device assigned, such as an unused second
parity) is drawn as an empty bay and does not count as a disk needing attention. A disk that is
assigned but missing (`DISK_NP_MISSING`) still does.

Four Unraid integrations are recognised: domalab's
[ha-unraid](https://github.com/domalab/ha-unraid), its successor **Unraid Management Agent**,
**Unraid API** and **Unraid Connect**. The page settings choose which ones to read. With more than
one installed, the server is shown once, with every integration's readings merged.

### NZBHydra, Immich, Stash and Calibre-Web

These pages belong to the [connected apps](connected-apps.md) of the same name: an indexer search
for NZBHydra, a photo library for Immich, a scene library for Stash, and a book library for
Calibre-Web. Back first leaves an open album, person, performer, studio or search, then the page.

In the Immich photo viewer, pinch to zoom (up to 5×), drag to look around a zoomed photo, and double
tap to zoom in on that spot or back out. Swiping to the next photo works at normal size only.

## Widgets

The widget picker has a **Homelab** category for these cards. Each one has a dialog with the
details, plus the usual appearance and visibility settings, and a **Sources** section listing the
integrations the card reads, any of which can be switched off for that card.

At half or third width, the card's **Appearance** settings choose what it shows:

| Small card | Shows |
| --- | --- |
| **Picture** | One large picture or number with a label, like the other picture cards (the default) |
| **Key figures** | Up to four of the card's numbers in a grid, two on a third-width card |
| **Full card** | The wide card's own layout, made smaller, so its layout settings (a GitHub list, an Uptime grid, which values show) apply |

Key figures are offered on Downloads, Upcoming Media, AdGuard Home, Ombi, Plex Recently Added,
UniFi Network, Unraid, MeTube, Tautulli, Duplicacy, GitHub, Uptime monitors, Xbox, Speedtest and
UPS. A picture that cannot be loaded, such as stale console art, falls back to the card's number
instead of leaving the card empty.

A card whose integration is missing is greyed out in the picker, with a note saying what to
install.

### From Home Assistant integrations

| Widget | Needs | Shows |
| --- | --- | --- |
| **Downloads** | SABnzbd, NZBGet, qBittorrent or Transmission | Speeds, what is left, the queue, and pause or resume |
| **Upcoming Media** | Sonarr, Radarr or Lidarr | What is coming, in TV, Movies and Music tabs |
| **Plex Recently Added** | Plex Recently Added sensors, or Plex | The newest movies and episodes with their posters |
| **AdGuard Home** | AdGuard Home | Blocked queries and a protection switch |
| **Ombi Requests** | Ombi | Pending and approved requests, and new requests |
| **UniFi Network** | UniFi Network | Devices, clients and internet traffic at a glance |
| **Unraid** | An Unraid integration | Array usage, CPU, memory, disks and containers |
| **GitHub** | GitHub | Stars, forks, issues, pull requests and the latest release, commit, issue and pull request |
| **Uptime monitors** | Uptime Kuma or UptimeRobot | Which monitors are up or down, response times, uptime and certificates |
| **Speedtest** | Speedtest.net | Download, upload and ping, with history and a Run test button |
| **UPS** | APC UPS Daemon or Network UPS Tools | Charge, runtime, load, power and voltages |
| **Xbox** | Xbox | Console control and remote, your profile and gamerscore, friends online |
| **Radio** | Radio Browser and a media player | Internet radio stations on any speaker, with favourites |

!!! info "Added in 1.4.3"

    GitHub, Uptime monitors, Speedtest, UPS, Xbox and Radio. Xbox and Radio are in the picker's
    **Information** category, the others under **Homelab**.

**Downloads**

: Total speeds, and up to two clients on the card (four when square), each with pause and resume.
  The dialog has per-client statistics, the SABnzbd speed limit and qBittorrent's alternative speed
  limits, a **Queue** tab with every torrent and what Sonarr and Radarr have queued, and a
  **History** tab. Each client in the queue has **Pause all** and **Resume all**; SABnzbd and
  Transmission items can be paused, resumed and deleted one by one (delete asks first). **Clear
  history** empties the finished list in one go; the downloaded files stay. While the card is on
  screen, Home Assistant is asked to refresh the speeds every 10 seconds.

    Home Assistant's SABnzbd integration only reports totals, refreshed every 30 seconds. To see
    every download with live speeds, connect SABnzbd directly from the card: its address and API
    key stay on this phone (they are reused from NZBHydra when NZBHydra sends to SABnzbd).

**Upcoming Media**

: The next two weeks from the Sonarr, Radarr and Lidarr calendars, with posters, in **TV**,
  **Movies** and **Music** tabs. At half width the card cycles through the next titles every few
  seconds, sliding each poster in. The last good list is kept for the session, so coming back to a
  page never starts empty.

**Plex Recently Added**

: Reads the `plex_recently_added` sensors of the
  [upcoming-media-card](https://github.com/custom-cards/upcoming-media-card) integration (the
  per-type sensors such as `sensor.plex_recently_added_movie` are preferred), including sensors
  defined in YAML, and falls back to Plex's own library sensors. Tap a title to open it in Plex.

**AdGuard Home**

: The share of blocked queries and a protection switch. The dialog adds every statistic and the
  filtering, safe browsing, parental control, safe search and query log switches. Several AdGuard
  servers are added up on the card, each with its own protection switch.

**Ombi Requests**

: Pending and approved counts. Request a movie, a TV show (first, latest or all seasons) or an
  album; Ombi looks the title up and files the request under your Home Assistant account.

**UniFi Network**

: **Show** chooses what the card holds: the overview, one Wi-Fi network with its QR code and client
  count, the devices, the clients, or the internet traffic. Tapping opens a summary with a button
  to the UniFi page.

**Unraid**

: Array usage, CPU, memory, the hottest disk and the running containers. Tapping opens a summary
  with a button to the Unraid page.

**GitHub**

: Reads the repositories added to Home Assistant's GitHub integration. **Layout** shows one
  repository with its numbers (stars, forks, issues, pull requests, optionally watchers) and its
  latest release and commit, or a list with stars, issues and pull requests per repository. The
  settings choose which numbers and repositories appear. The dialog has an **Overview** of every
  count (merged pull requests, discussions and release downloads too) and an **Activity** tab with
  the latest release, tag, commit, issue, pull request and discussion; tap one to open it on GitHub.
  Some of these sensors are disabled in Home Assistant by default.

**Uptime monitors**

: Every Uptime Kuma and UptimeRobot monitor, worst first. The settings choose a **List** (status,
  response time, uptime and, for Uptime Kuma HTTPS monitors, days until the certificate expires),
  a **Grid** of coloured tiles or a **Summary** of how many are up, down and paused; **Show** all
  monitors or only the ones with a problem; sort by status, name or response time; the uptime
  period (24 hours, 30 days, 365 days or off); and which monitors to include. The dialog lists all
  monitors or only problems; tap one for its address, type, average response, uptime over each
  period and certificate, and for UptimeRobot a switch to pause or resume it.

**Speedtest**

: A gauge of the last download speed, with upload, ping and the test server. **Run test** asks Home
  Assistant to run a new test (`homeassistant.update_entity`, which takes about half a minute and
  uses data); the button can be hidden. While the test runs the gauge sweeps and the card counts
  the seconds. Home Assistant's Speedtest.net integration publishes download, upload and ping
  together when the test ends and reports nothing in between, so the new figures appear then. The dialog adds a **History** tab with download, upload and
  ping over the last day, 3, 7 or 30 days (set in the card's settings, with the gauge's maximum).

**UPS**

: Charge, runtime, load and power of a UPS, its state (on mains, charging, on battery, low battery)
  and the input and output voltage. The dialog's **Details** tab adds battery voltage, rated power,
  temperature, the last transfer and how many there were, the last self-test, the battery date and
  the model, as far as the integration reports them. With several UPSes the settings pick one.
  APC units are read through the **APC UPS Daemon** integration, which needs `apcupsd` running on
  the computer the UPS is plugged into; any make works through **Network UPS Tools**, which needs a
  NUT server. Some sensors (temperature, transfers, voltages) are disabled in Home Assistant by
  default: enable the ones you want to see.

**Xbox**

: Needs Home Assistant's Xbox integration, signed in with your Microsoft account. The card shows the
  console (on or off, what is playing, with the game art) and your profile's gamerscore and friends
  online, with power and media buttons. The dialog has **Console** (power, previous, play or pause,
  next, volume and mute, and the console's storage), **Remote** (the d-pad, A, B, X and Y, View,
  Xbox and Menu, and Back, Home and Guide, sent with `remote.send_command`), **Profile** (gamerpic,
  status, Game Pass, gamerscore, followers, and the game being played with its achievements and
  progress) and **Friends** (everyone the integration follows, who is online and what they play).
  The settings pick the console and which person is you, what the card shows, and whether the
  Friends tab starts with only friends who are online. Remote control needs the console's remote
  features switched on in its settings.

**Radio**

: Internet radio from Home Assistant's Radio Browser integration, played on a media player you
  choose in the card's settings. **Find stations** there browses Radio Browser (popular stations,
  categories, countries, languages and local stations); tap the star to make a station a favourite,
  and reorder or remove favourites in the list above. The card shows what is playing with pause and
  stop, and the favourites as tiles: tap one to play it. The dialog has the favourites and the full
  browser. A station is resolved to its stream address before it is sent to the player, so any
  player that plays internet streams works (Cast, Sonos, Music Assistant and most smart speakers).

### From connected apps

| Widget | Shows |
| --- | --- |
| **NZBHydra** | A quick search of all your indexers, with send to your downloader |
| **Immich** | A photo frame, a thumbnail grid, or library statistics |
| **MeTube** | The download queue or recent downloads, and a quick way to add a link |
| **Tautulli** | Who is watching what on Plex, recent history, or the most watched titles |
| **Duplicacy** | Backup status and storage growth, and starting a backup |
| **your_spotify** | Top artists, songs or albums for a period, or recent plays |
| **Stash** | Recent, random or most played scenes, or library statistics |
| **OpenBooks** | An ebook search that saves books to this phone |
| **Calibre-Web** | New, random and top-rated books from your library |

What each one does is described with its app under
[Connected apps](connected-apps.md).

### When a service cannot be reached

A connected-app widget that cannot load says **Not connected**, with the error and a **Settings**
button, instead of showing an empty card. When the sign-in in front of a service has expired, the
widget says **Signed out** and its **Sign in** button opens the sign-in page directly.
[:octicons-arrow-right-24: Single sign-on](connected-apps.md#single-sign-on)
