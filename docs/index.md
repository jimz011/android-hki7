# HKI 7

![HKI 7](assets/feature-graphic.png){ .hki-hero }

**A modern [Home Assistant](https://www.home-assistant.io/) client for Android, built with
Jetpack Compose and Material 3.**

HKI 7 connects to your own Home Assistant server, and to the self-hosted apps you choose to
connect — no developer servers, no analytics, no ads, no tracking. Haven't set one up yet? A built-in demo home runs without a
server or an account. Running more than one Home Assistant? Connect to all of them.

<div class="hki-screenshots" role="region" aria-label="Screenshots" tabindex="0">
  <img src="assets/screenshots/phone-01-home.jpg" alt="Home view with the greeting, calendar, vacuum and parcels" width="203" height="360">
  <img src="assets/screenshots/phone-02-climate.jpg" alt="Climate overview with the indoor average and sensor groups" width="203" height="360">
  <img src="assets/screenshots/phone-03-room.jpg" alt="A room with adaptive lighting and light buttons" width="203" height="360">
  <img src="assets/screenshots/phone-04-energy.jpg" alt="Energy overview with live home power" width="203" height="360">
  <img src="assets/screenshots/phone-05-weather.jpg" alt="Weather popup with the forecast" width="203" height="360">
  <img src="assets/screenshots/phone-06-notifications.jpg" alt="Notification panel" width="203" height="360">
  <img src="assets/screenshots/phone-07-light.jpg" alt="Light popup with the brightness slider" width="203" height="360">
  <img src="assets/screenshots/phone-08-batteries.jpg" alt="Battery overview" width="203" height="360">
  <img src="assets/screenshots/tablet-01-home.jpg" alt="Home view on a tablet" width="325" height="360">
  <img src="assets/screenshots/tablet-02-room.jpg" alt="A room on a tablet" width="325" height="360">
  <img src="assets/screenshots/wear-01-quick-actions.png" alt="Wear OS quick actions" width="240" height="240" class="hki-watch">
  <img src="assets/screenshots/wear-02-thermostat.png" alt="Wear OS thermostat tile" width="240" height="240" class="hki-watch">
</div>

<div class="grid cards" markdown>

-   :material-rocket-launch: **New here?**

    ---

    Install the app, connect it to your server, and get a dashboard on screen in a few minutes.

    [:octicons-arrow-right-24: Getting started](getting-started/index.md)

-   :material-book-open-variant: **Learn the app**

    ---

    Dashboards, widgets, rooms, notifications, presence and family sharing, one topic at a time.

    [:octicons-arrow-right-24: User guide](guide/index.md)

-   :material-help-circle: **Something's wrong**

    ---

    Connection problems, missing notifications, presence that won't update, and other common fixes.

    [:octicons-arrow-right-24: Troubleshooting](troubleshooting.md)

-   :material-frequently-asked-questions: **Quick answers**

    ---

    What HKI 7 is, what it needs, what it costs, and what it does with your data.

    [:octicons-arrow-right-24: FAQ](faq.md)

</div>

## What HKI 7 does

### Dashboards you actually want to look at

HKI 7 reads your existing Home Assistant setup — areas, floors, devices and entities — and builds
a first dashboard from it, then gets out of the way so you can rearrange it. Everything is
editable: buttons, button stacks, badges and custom popups, each with its own layout, width,
corner radius, icon and background. The complete Material Design Icons and Simple Icons sets are
bundled as webfonts, so icons work with no network dependency.

[:octicons-arrow-right-24: Dashboards](guide/dashboards.md) ·
[:octicons-arrow-right-24: Widgets](guide/widgets.md)

### Controls for every domain

Lights, climate, covers, fans, locks, media players, vacuums, humidifiers, alarms and cameras each
get a dedicated dialog rather than a generic more-info sheet. On top of that there are dedicated
full screens for Climate, Energy, Security, Vacuum and Battery, live camera streams, live cleaning
maps for [Valetudo](https://valetudo.cloud/) robots, and per-room
[Adaptive Lighting](https://github.com/basnijholt/adaptive-lighting) controls.

[:octicons-arrow-right-24: Controls and screens](guide/controls.md)

### Notifications and a timeline of the house

Push notifications arrive from your own server over the app's own connection, including the
`actions` buttons the official companion app supports — tapping one fires the same
`mobile_app_notification_action` event, so automations written for the official app work
unchanged. A notification can carry a camera picture, a video clip that plays in the app, a
subject icon such as a delivery company's logo, and a link that opens an entity's popup. It can ring
through silent mode, and appear on the car screen in Android Auto. The
Events tab reads Home Assistant's logbook live and shows what the house has been
doing: the front door opening, a light going off, someone arriving home.

[:octicons-arrow-right-24: Notifications](guide/notifications.md) ·
[:octicons-arrow-right-24: Event timeline](guide/events.md)

### Family sharing that never leaves your home

Optional, and powered by the companion
[HKI 7 Cloud](https://github.com/jimz011/HKI7-Cloud-Component) integration — which stores
everything on your own Home Assistant. An admin builds one dashboard and publishes it to specific
people or to everyone, hides views, rooms or individual entities from particular family members,
sets per-user permissions, and sees which HKI version each family device runs.

[:octicons-arrow-right-24: Family sharing](guide/family-sharing.md)

### Presence without the battery cost

Location is event-driven — geofences and WorkManager rather than continuous tracking — designed
for battery parity with the official app. It is fully optional; the app works without location
access at all.

[:octicons-arrow-right-24: Presence and location](guide/presence.md)

### Made for the wall

On a wall-mounted tablet, a motion or doorbell sensor can open its camera live, a screensaver shows
the clock, weather and calendar while nobody is touching it, and the tablet can report its screen,
brightness and network to Home Assistant — or share its own camera as a stream on your local
network.

[:octicons-arrow-right-24: Wall tablets](guide/wall-tablets.md)

### Your home lab, too

A UniFi page with your network, Protect cameras and Access doors; an Unraid page with the array,
disks and containers; and widgets for downloaders, upcoming media, Plex, AdGuard Home and Ombi —
all read from the integrations you already have in Home Assistant. Self-hosted services such as
Immich, NZBHydra, MeTube, Tautulli, Stash and Calibre-Web connect straight from the app.

[:octicons-arrow-right-24: Home lab](guide/home-lab.md) ·
[:octicons-arrow-right-24: Connected apps](guide/connected-apps.md)

## Requirements

| | |
|---|---|
| **Android** | 12 or newer (minSdk 31) |
| **Home Assistant** | Any reachable instance — local URL, remote URL, or Home Assistant Cloud (Nabu Casa) |
| **Family sharing** | Additionally needs [HKI 7 Cloud](https://github.com/jimz011/HKI7-Cloud-Component) `0.10.0` or newer, installed via HACS |

## Licensing

HKI 7 uses an open-core model. The community source code is licensed under the
[Mozilla Public License 2.0](https://www.mozilla.org/MPL/2.0/); separately marked premium assets
remain proprietary. The open-source core is fully usable without Premium. See
[LICENSE](https://github.com/jimz011/android-hki7/blob/main/LICENSE) for the details.

!!! note "About AI use"

    This project was created with the help of AI, including Claude and OpenAI models. If you
    dislike AI being used in projects, then do not install this.
