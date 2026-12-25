# Widget reference

Every widget in the widget picker, grouped the way the picker's **By category** view groups them.
For each one: what it shows, the settings that matter most, and what your Home Assistant needs
for it to work. Add widgets in edit mode from the **add** menu; the picker greys out any widget
whose requirement is missing and says what to set up (see [Widgets](../guide/widgets.md)).

All widgets also have the shared controls described under
[Appearance of an item](../guide/dashboards.md#appearance-of-an-item): width (full, half or
third), corner radius, title and icon, background image, and
[visibility rules](../guide/dashboards.md#visibility-rules). They are not repeated below.

"Any entity" in the **Needs** column means the widget works with whatever is already in Home
Assistant and needs no extra integration.

## Controls

| Widget | What it does | Main settings | Needs |
| --- | --- | --- | --- |
| **Button** | One entity as a card: icon, name and state, with tap, double-tap and hold actions | Layout (standard, square, tile, centered), elements shown, state line (state, attribute or countdown), power usage, actions, lock, domain extras | Any entity |
| **Action button** | A button without an entity: a name, an icon and an action | Tap, double-tap and hold action (navigate, call a Home Assistant action, open a URL, open a custom popup), layout, icon | Nothing |
| **Button stack** | A grid of buttons under an optional heading | Columns, heading text and icon and centring, show icon / name / state for every child, icon size, collapsible, start collapsed | Any entity |
| **Vacuum** | One robot vacuum with its map or picture, battery, water tank and bin | How it renders (static image, live camera or image URL), map, battery, water and bin entities | A `vacuum.*` entity; a live map needs [Valetudo](../guide/widgets.md#vacuum) or a map camera; room cleaning in the dialog needs Home Assistant 2026.3 area cleaning with segments mapped to areas |
| **Vacuum stack** | Several vacuums with their maps and battery status | Vacuums, columns, the same rendering options per vacuum | A `vacuum.*` entity |
| **Adaptive Lighting** | Controls for the Adaptive Lighting profiles in a room | Profiles (select all / deselect all), layout (full or double row), centring | [Adaptive Lighting](https://github.com/basnijholt/adaptive-lighting) (HACS) |

Details: [Buttons](../guide/dashboards.md#buttons), [Stacks](../guide/dashboards.md#stacks),
[Vacuum](../guide/widgets.md#vacuum), [Adaptive Lighting](../guide/widgets.md#adaptive-lighting).

## Information

| Widget | What it does | Main settings | Needs |
| --- | --- | --- | --- |
| **Calendar** | Upcoming events from one or more calendars | Calendars, each with its own visibility rule; agenda, week or month view | A `calendar.*` entity (any calendar integration) |
| **Clock** | An analog or digital clock with the date and the phone's next alarm | Seven analog and seven digital designs, 12 or 24 hour, seconds, weekday, date and year, clock app to open | Nothing |
| **Media player** | What a player is playing, with artwork as the background and transport controls | Player, square or wide | A `media_player.*` entity |
| **Sensor graph** | A history graph for one or more sensors | Sensors, line or bars, hours shown | A numeric sensor with recorder history |
| **Sensor graph stack** | Several sensor graphs grouped together | The graphs, heading, collapsible | A numeric sensor with recorder history |
| **Markdown** | Free text written in Markdown | The text | Nothing |
| **iFrame** | A web page embedded in the dashboard | URL, aspect ratio (1:1, 4:3, 16:9, tall) | Nothing |
| **To-Do List** | A shared checklist or shopping list | Tabs and hero list, sort order, who may edit (everyone, chosen members, admins), sync with TidyShop | Nothing; syncing needs a [TidyShop](../guide/connected-apps.md) connector |
| **Find my devices** | Phones, watches, tags and trackers on a map | Devices, each with its own visibility rule | `device_tracker.*` or `person.*` entities |
| **Parcels** | Incoming and outgoing parcels with carrier logos | Carriers shown, carrier names and artwork, merged accounts | An [ha-parcel-integrations](../guide/widgets.md#parcels) carrier integration |
| **Waste collection** | The next collection, and the coming days per waste type | Sensors, icons or pictures, calendar range (7, 14 or 28 days) | [Afvalbeheer](https://github.com/pippyn/Home-Assistant-Sensor-Afvalbeheer) or a similar waste sensor |
| **Formula 1** | Race weekends, standings, the grid, results and live timing | The tab that opens first | [F1 Sensor](https://github.com/Nicxe/f1_sensor) (HACS) |
| **Xbox** | Console power, media, volume and a full remote; your profile, gamerscore and friends | Console, which panels show, game art as background, media controls, only friends who are online | The Xbox integration, signed in with your Microsoft account |
| **Radio** | Internet radio on any speaker, with favourite stations one tap away | Speaker, favourite stations (picked from the Radio Browser tree and reordered) | The Radio Browser integration and a media player that plays internet streams |

Details: [Widgets](../guide/widgets.md), [Home lab widgets](../guide/home-lab.md#widgets) for Xbox
and Radio.

## Cameras

| Widget | What it does | Main settings | Needs |
| --- | --- | --- | --- |
| **Camera** | One live camera tile or stream | Camera entity or a custom stream URL, aspect ratio, refresh interval | A `camera.*` entity, or a stream URL |
| **Camera stack** | Several camera tiles together | Cameras or URLs, columns, heading | A `camera.*` entity, or a stream URL |

A [UniFi Protect](../guide/home-lab.md#unifi) camera opens the Protect dialog with events and
clips.

## Climate

| Widget | What it does | Main settings | Needs |
| --- | --- | --- | --- |
| **Weather** | One weather card | Style (current, forecast, hourly, horizon, wind, rain map), weather entity, rain map image URL | A `weather.*` entity |
| **Weather stack** | Several weather cards together | The cards and their styles, heading | A `weather.*` entity |
| **Climate card** | One card from the Climate view | The card (below), entities (empty uses the Climate view's own) | Climate, fan, humidifier or sensor entities, depending on the card |
| **Climate stack** | Several Climate view cards in one collapsible stack | The cards, entities, collapsible, start collapsed | As for the climate card |

Climate cards to choose from:

| Group | Cards |
| --- | --- |
| Overview | Indoor climate overview, Sensor and device tiles |
| Devices | Thermostats and AC, Thermostat dial, Fans, Air purifiers, Humidifiers |
| Sensors | Temperature, Humidity, Air pressure, CO₂ and Air quality summaries |

## Energy

| Widget | What it does | Main settings | Needs |
| --- | --- | --- | --- |
| **Energy card** | One card from the Energy view, showing today | The card (below), its own entity bindings (empty uses the Energy view's) | Energy or power sensors, depending on the card |
| **Energy stack** | Several Energy view cards in one collapsible stack | The cards, entity bindings, collapsible, start collapsed | As for the energy card |
| **Battery levels** | Every battery-powered device, with the low ones first | Low threshold (30% by default), Battery+ / Battery Notes only | Battery sensors; battery types need [Battery Notes](https://github.com/andrew-codechimp/HA-Battery-Notes) |

Energy cards to choose from:

| Group | Cards |
| --- | --- |
| Overview | Live source tiles, Energy flow |
| Electricity | Electricity totals and usage, Power per phase, Tariff meter readings |
| Solar | Solar production |
| Battery | Home battery |
| Gas | Gas usage |
| Water | Water usage, Individual water usage |
| Devices | Top consumers, Device energy bars |

Details: [Energy](../guide/controls.md#energy), [Climate](../guide/controls.md#climate),
[Battery card](../guide/widgets.md#battery-card).

## Layout

| Widget | What it does | Main settings | Needs |
| --- | --- | --- | --- |
| **Header text** | A text heading that splits a page into sections | Text, icon | Nothing |
| **Empty button** | A transparent placeholder that only takes up space, to line up a grid | Width | Nothing |
| **Empty stack** | A container for any widgets under one heading | Columns, heading | Nothing |
| **Swiping stack** | Widgets you swipe through sideways | The widgets inside, autoplay, interval, animation duration, heading | Nothing |

Stacks can hold other stacks: a button stack can sit inside a swiping stack.

## Home lab

Every home lab card has a dialog with details and a **Sources** section where each integration it
reads can be switched off for that card. At half or third width, **Picture**, **Key figures** or
**Full card** sets what the small card shows (see [Home lab widgets](../guide/home-lab.md#widgets)).

| Widget | What it does | Needs |
| --- | --- | --- |
| **Downloads** | Speeds, what is left, the queue, pause and resume | SABnzbd, NZBGet, qBittorrent or Transmission |
| **Upcoming Media** | What is coming, in TV, Movies and Music tabs | Sonarr, Radarr or Lidarr |
| **Plex Recently Added** | The newest movies and episodes with posters | Plex Recently Added sensors, or Plex |
| **AdGuard Home** | Blocked queries, protection and filters | AdGuard Home |
| **Ombi Requests** | Pending requests, and new requests | Ombi |
| **UniFi Network** | Devices, clients and internet traffic | UniFi Network |
| **Unraid** | Array usage, CPU, memory, disks and containers | An Unraid integration |
| **GitHub** | Stars, forks, issues, pull requests and the latest release, commit, issue and pull request | GitHub |
| **Uptime monitors** | Which monitors are up or down, response times, uptime and certificate expiry | Uptime Kuma or UptimeRobot |
| **Speedtest** | Download, upload and ping, with history and a Run test button | Speedtest.net |
| **UPS** | Charge, runtime, load, power and voltages | APC UPS Daemon or Network UPS Tools (NUT) |
| **NZBHydra** | A search of all your indexers, with send to your downloader | NZBHydra under [Connected apps](../guide/connected-apps.md) |
| **Immich** | A photo frame, a thumbnail grid or library statistics | Immich under Connected apps |
| **MeTube** | The download queue, recent downloads and adding a link | MeTube under Connected apps |
| **Tautulli** | Who is watching what on Plex, history and most watched | Tautulli under Connected apps |
| **Duplicacy** | Backup status, storage growth and starting a backup | Duplicacy under Connected apps |
| **your_spotify** | Top artists, songs or albums and recent plays | your_spotify under Connected apps |
| **Stash** | Recent, random or most played scenes, or library statistics | Stash under Connected apps |
| **OpenBooks** | An ebook search that saves books to this phone | OpenBooks under Connected apps |
| **Calibre-Web** | New, random and top-rated books, search and downloads | Calibre-Web under Connected apps |

The settings of each card (layout, which values show, which devices or repositories) are listed
under [Home lab widgets](../guide/home-lab.md#widgets).
