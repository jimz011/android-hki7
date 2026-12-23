# Integrations

HKI 7 works with a stock Home Assistant out of the box. These integrations are ones it knows how
to read *specifically*, unlocking a feature that would otherwise not exist.

None of them are required.

## Companion component

### HKI 7 Cloud

[jimz011/HKI7-Cloud-Component](https://github.com/jimz011/HKI7-Cloud-Component) · install via HACS

Unlocks everything under **Family sharing**: shared dashboards, parental controls, per-user
permissions, room following, family device management, the event timeline, and Home
Assistant-hosted backups. It stores that state on your own server.

Version `0.10.0` or newer covers every family feature the current app has.

[:octicons-arrow-right-24: Family sharing](../guide/family-sharing.md)

## Devices and control

### Adaptive Lighting

[basnijholt/adaptive-lighting](https://github.com/basnijholt/adaptive-lighting)

Per-room Adaptive Lighting controls as a dashboard stack, in a full or compact two-row layout.
Auto-generated room widgets are scoped to their own room so they cannot operate another area's
profile.

### Valetudo

[valetudo.cloud](https://valetudo.cloud/)

Live cleaning maps for cloud-free robot vacuums, including per-segment cleaning. HKI 7 decodes the
map directly; no extra Home Assistant component is needed beyond whatever exposes the robot.

### Battery Notes

[andrew-codechimp/HA-Battery-Notes](https://github.com/andrew-codechimp/HA-Battery-Notes)

Battery types and replacement dates on the Battery screen and the battery card widget.

### tado

Home Assistant's `tado` integration

Its open-window detection is recognised when the Security page is imported, and goes to the **Open
window detection** group instead of Windows. The same goes for any other entity whose translation
key or unique id names an open window.

### AirVisual and other air quality integrations

When an integration reports both the US and the Chinese air quality index, the Climate page shows
the one for the country set in Home Assistant's general settings.

## Presence

### ESPresense / mqtt_room

[espresense.com](https://espresense.com/) · Home Assistant's `mqtt_room`

Room-level presence: which room a person is in, feeding the per-room people counters and
[room following](../guide/family-sharing.md#room-following).

!!! note "No MQTT in the app"

    HKI 7 never talks to MQTT. These integrations publish the room name as an ordinary sensor
    state, and HKI 7 reads that sensor like any other.

## Widgets

### F1 Sensor

[Nicxe/f1_sensor](https://github.com/Nicxe/f1_sensor)

The Formula 1 widget: next race, calendar, standings, starting grid, results and live timing.
Standings can include a championship prediction when F1 Sensor's optional F1TV Auth is set up.

The widget finds its sensors through the entity registry by platform and translation key, so
renaming or localising the entities does not break it.

### Parcel integrations

`ha-parcel-integrations`

The Parcels widget. Every carrier the organisation publishes is recognised: 95 of them as of
December 2026, from 4PX to XLCourier, including DHL and DHL NL, UPS, FedEx, USPS, PostNL, DPD, GLS,
bpost, La Poste, Posten Bring, PostNord, InPost, Poste Italiane, Canada Post, Evri, Express One,
Overseas Express and Amazon, plus the Parcel Aggregator. Each has its logo bundled in the app.

HKI 7 matches a carrier by its integration domain from the entity registry. That domain is read
from each integration's `manifest.json`; it is usually the repository name without `ha-`, but not
always (`ha-4px` is `fourpx`, `ha-amazon` is `amazon_orders`).

**Adding and removing parcels** is detected at runtime rather than hardcoded: HKI 7 asks Home
Assistant which integrations expose `<domain>.track_parcel` and `<domain>.untrack_parcel`. Adding
always lets you choose the carrier, from every integration that can add a parcel, and shows the
extra fields that integration asks for (postal code, direction, country). An open parcel can be
removed with `untrack_parcel`; a parcel shown through the aggregator is removed from the carrier it
came from. Account-based carriers (PostNL, DHL NL, Vinted Go and a few others) only track what is
already in the account, which is why they have no manual add or remove. DPD supports manual
tracking.

Where a carrier integration has `<domain>.update_contents`, the parcel's contents can be edited from
the widget.

### Afvalbeheer

[pippyn/Home-Assistant-Sensor-Afvalbeheer](https://github.com/pippyn/Home-Assistant-Sensor-Afvalbeheer)

The Waste collection widget. Anything that exposes waste-type sensors with the next pickup date in
their state or attributes works the same way.

## Home lab

All of these are optional and all are read from Home Assistant; HKI 7 needs nothing extra.
[:octicons-arrow-right-24: Home lab](../guide/home-lab.md)

### UniFi

Home Assistant's `unifi` (UniFi Network) and `unifiprotect` (UniFi Protect) integrations, and the
UniFi Access integration (`unifi_access`)

The UniFi page and the UniFi Network widget. Rules, networks and VPN switches come from community
add-ons when present: [UniFi Network Rules](https://github.com/sirkirby/unifi-network-rules)
(`unifi_network_rules`), `unifi_insights` and `unifi_network`. Protect events and clips are read
through the integration's media source, the list Home Assistant's own Media panel shows.

### Unraid

[domalab/ha-unraid](https://github.com/domalab/ha-unraid) (`unraid`), Unraid Management Agent
(`unraid_management_agent`), Unraid API (`unraid_api`) and Unraid Connect (`unraid_connect`)

The Unraid page and widget. None of them share a naming scheme, so HKI 7 classifies entities by the
shape of their ids (`<server>_<part>_<metric>`). With several installed, each is read on its own and
the results are merged into one server.

### Downloaders

Home Assistant's `sabnzbd`, `nzbget`, `qbittorrent` and `transmission` integrations

The Downloads widget. qBittorrent's torrent list comes from `get_torrents`. SABnzbd can also be
connected directly from the widget for its full queue, since the integration only reports totals.

### Sonarr, Radarr and Lidarr

Home Assistant's `sonarr`, `radarr` and `lidarr` integrations

The Upcoming Media widget (calendars, and posters from `sonarr.get_upcoming` and
`radarr.get_movies`) and the Downloads widget's queue (`get_queue`).

### Plex

[upcoming-media-card](https://github.com/custom-cards/upcoming-media-card)'s Plex Recently Added
sensors (`plex_recently_added`), and Home Assistant's `plex` integration

The Plex Recently Added widget. The per-type sensors (`sensor.plex_recently_added_movie`,
`…_show`) are preferred; sensors defined in YAML are found by the shape of their `data` attribute.
Without them, Plex's own library sensors are used.

### AdGuard Home

Home Assistant's `adguard` integration

The AdGuard Home widget, with protection and filter switches. Several servers are grouped by
config entry and added up.

### Ombi

Home Assistant's `ombi` integration

The Ombi Requests widget; requests go through `ombi.submit_movie_request`,
`ombi.submit_tv_request` and `ombi.submit_music_request`.

### GitHub

Home Assistant's `github` integration

The GitHub widget. One device per repository; the counts and latest items are read by their
translation keys, so renamed entities still work.

### Uptime Kuma and UptimeRobot

Home Assistant's `uptime_kuma` and `uptimerobot` integrations

The Uptime monitors widget. One device per monitor. UptimeRobot monitors can be paused and resumed
through the integration's switch.

### Xbox

Home Assistant's `xbox` integration

The Xbox widget: consoles through their `media_player` and `remote` entities, people (you and the
friends the integration follows) through their sensors, binary sensors and `image` entities.

### Speedtest.net

Home Assistant's `speedtestdotnet` integration

The Speedtest widget. **Run test** calls `homeassistant.update_entity` on its sensors.

### APC UPS Daemon and Network UPS Tools

Home Assistant's `apcupsd` and `nut` integrations

The UPS widget. Both report runtime in different units (minutes and seconds); HKI 7 converts.

### Radio Browser

Home Assistant's `radio_browser` integration

The Radio widget. It has no entities: stations are browsed through `media_source/browse_media`,
resolved with `media_source/resolve_media` and played with `media_player.play_media`. The widget
picker finds it through `config_entries/get`.

## Core Home Assistant features HKI 7 uses

These are not integrations you install; they are parts of Home Assistant the app leans on.

**Areas and floors**

: Become rooms and their groupings. Auto-generation reads them directly — so **set your areas up
  in Home Assistant before importing**, or there will be no rooms to build.
  [:octicons-arrow-right-24: Rooms](../guide/rooms.md)

**Device classes**

: Drive entity discovery on the Climate, Security and Battery screens, and the phrasing on the
  event timeline.

**Zones**

: Become geofences for presence.

**Logbook**

: Feeds the event timeline, over a `logbook/event_stream` subscription.

**Recorder**

: Feeds entity history and the sensor graph widget.

**Entity registry**

: Finds integrations by platform (the home lab widgets and pages, F1 Sensor, parcel carriers) and
  switches on the UniFi entities the integration creates disabled, when you ask for them.

**Energy dashboard preferences**

: Can be imported so the Energy screen does not need every sensor named again. **Configure Home
  Assistant's Energy dashboard first** and this is a one-step setup instead of a long one.
  [:octicons-arrow-right-24: Energy](../guide/controls.md#energy)

**mobile_app**

: Device registration, the `notify.mobile_app_<device>` service, the
  `mobile_app_notification_action` event, and the webhook that carries device tracker and battery
  telemetry.
