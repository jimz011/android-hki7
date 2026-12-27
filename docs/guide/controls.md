# Controls and screens

## Per-domain dialogs

Tapping an entity opens a dialog built for that kind of device, not a generic more-info sheet.

**Lights**

: Brightness, colour temperature, colour picker, and effects, with a Google Home-style
  full-height brightness control available on the button itself. While you drag a brightness,
  colour-temperature or hue bar, updates arriving from Home Assistant do not move it under your
  finger.

  The **Color** tab names the colour above the wheel ("Vivid Orange Red", "Pale Sky Blue"), and
  the eyedropper beside the wheel opens an exact picker: a saturation and brightness square, a hue
  bar and typed values, switchable between R/G/B, HEX and H/S/V. Every colour wheel in the app has
  that eyedropper, including the page, room and theme colour settings.

  **Favourites.** Every light with colour or colour temperature shows round swatches under the wheel
  or slider; tap one to set it. They start as a ready-made set, as in Home Assistant: four colour
  temperatures across the light's own range and four colours, each only if the light supports it.
  The star-plus button at the bottom right of the Color and Temp tabs adds the current colour or
  colour temperature. The swatches also show under the Brightness slider, so a favourite is one
  tap away on any tab. Hold one to rearrange: drag swatches into a new order, remove one with **×**, then tap
  **Done**. **Reset to defaults**, shown there once you have changed something, brings the ready-made
  set back. Favourites belong to the light, so every button, stack and page that opens it shows the
  same ones, and they are part of a UI backup.

  !!! info "Added in 1.4.3"

      Colour names, the exact colour picker and favourites.

**Climate**

: Target temperature as a **slider** or a **dial**, HVAC and preset modes, fan and swing, and an
  Activity tab graphing the room's temperature and humidity sensors. **+** and **−** buttons beside
  the slider or under the dial nudge the target; a burst of taps is sent as one call. Their step follows the
  thermostat's own `target_temp_step`, or can be set to 0.1, 0.5 or 1 degree. Optional **radiator
  fans** (any on/off `switch`, `fan` or `input_boolean`) appear as toggles under the control.

  These settings belong to the thermostat, not to the button you opened it from: set them in the
  settings of a button, a header pill or the device on the Climate view (**Dialog** tab), and the
  dialog looks the same everywhere. Without a choice the Climate view opens a dial and everything
  else a slider.

**Covers**

: Position and, where the device supports it, **tilt**, with a dedicated tilt slider. Covers that
  accept a position also get **0 %**, **25 %**, **75 %** and **100 %** buttons under the slider. The
  sliders keep responding after every command, and a position update from Home Assistant never
  pulls the slider away while you drag it.

**Fans**

: Speed, oscillation, direction and preset modes.

**Locks**

: Lock and unlock, with an optional door/contact sensor whose open state turns the card red.
  Buttons can be locked behind a double-tap or a PIN — see
  [Dashboards](dashboards.md#locking-a-button).

**Media players**

: Transport, volume, source and artwork.

**Vacuums**

: Start, pause, stop, return, locate and fan speed, each shown only when the vacuum supports
  it, and — for [Valetudo](https://valetudo.cloud/) robots — a live cleaning map with per-segment
  cleaning. **Rooms**: a vacuum that supports Home Assistant's area cleaning (2026.3 and later:
  Matter, Roborock, Ecovacs, Valetudo and others) lists the Home Assistant areas its segments are
  mapped to. Pick one or more and tap **Clean selected**; HKI 7 calls `vacuum.clean_area` with
  their area ids. The mapping is made in Home Assistant, in the vacuum's entity settings under
  **Map vacuum segments to areas**; until it exists the dialog says so. Robots without area
  cleaning keep the integration's own room list, when it has one.

**Humidifiers**

: Target humidity and modes, plus auxiliary readings the integration exposes (current humidity,
  tank level, PM2.5, filter, defrost, ioniser, pump and so on). To switch it off, use the **Off** chip in front of the speed chips when a fan or speed select is linked, or the **Turn Off** button under the slider when none is.

**Alarms**

: Arm home / away / night, disarm, with keypad entry. The dialog follows the panel live, so the
  arming countdown ends as soon as Home Assistant reports the alarm armed.

**Cameras**

: Live stream, full screen, with a configurable refresh interval for snapshot cameras. A
  [UniFi Protect](home-lab.md#unifi) camera opens the Protect dialog instead, with its controls,
  events and clips.

**Weather**

: Current conditions, daily and hourly forecasts, wind, and sun horizon.

Every dialog can carry **quick-access buttons** you add yourself, shown as pills — a
scene, a script, or a related entity, right next to the thing it belongs to. There are two
rows, **Under the title** and **At the bottom**, with up to 10 buttons each: use either or both. A row
that does not fit scrolls sideways. In the button editor, the arrow on a button moves it to the other
row and **Reorder** under a row lets you drag its buttons into order. The pills light up like the badges in the badge area while their entity is on, open, unlocked and
so on.

## History and Activity

Any entity's dialog can show its history, read from Home Assistant's recorder, with each change
matched to who or what triggered it — an automation, a person, a device.

## Global search

Global search reaches every entity on the server, whether or not it appears on a dashboard. Open
it from the dashboard header.

An admin can hide the search action from a family member entirely, or restrict what it exposes
with per-person visible/hidden domain and entity lists.

## Flows

The flows action lists your Home Assistant automations and scripts and lets you run or toggle
them. Like search, it can be hidden per person.

---

# Dedicated screens

Five full screens sit beside the dashboard, each reachable from the navigation bar (their order,
and whether they appear at all, is set under **Settings › Dashboard**). The UniFi, Unraid,
NZBHydra, Immich, Stash and Calibre-Web pages join them when those are installed or connected; see
[Home lab](home-lab.md#pages).

Climate, Energy and Security share a few things:

- **Visibility.** The page settings have a **Visibility** section that shows or hides whole groups,
  such as Windows, Child locks, Leaks, Thermostats, Outside or Top consumers. A hidden group keeps
  its entities; it only leaves the view.
- **Reorder categories.** In edit mode the category tiles can be dragged into your own order, which
  is saved with the page.
- **Removing an entity removes it.** Taking an entity off Security, Climate or Battery removes it
  from the page's list rather than hiding it, so adding it again later shows it again.
- **Swiping still changes tab.** Opening one of a view's own pages, such as Solar inside Energy,
  does not stop a sideways swipe on the navigation bar or the page from moving to the next tab.

## Climate

Every thermostat, humidifier, air purifier and environmental sensor in the house on one screen.

- **Thermostats** render as a **dial** or a card, at full, half or third width, in standard or
  square shape — set page-wide with per-device overrides.
- **Your own buttons** can sit in a row at the top of the Thermostats section: in edit mode, tap
  **Custom buttons** under the section title and add up to 10. To put buttons in a thermostat's
  dialog, open its settings in edit mode and use the **Custom buttons** tab. They belong to the
  thermostat, so its dialog shows them wherever you open it.
- **Sensors** are grouped into temperature, humidity, pressure, CO₂ and air quality, discovered
  from their device class.
- **Outside** is its own tile: outside sensors can never be auto-discovered (nothing marks a
  sensor as outdoors), so you name them, or point the page at a `weather.*` entity and let its
  attributes supply the readings.
- **Fans** can be flagged as air purifiers, since a fan carries no device class to say so.
- **Air quality** uses one index when an integration (AirVisual and similar) reports two: the
  Chinese index when Home Assistant's country is China, the US index everywhere else.

Importing only takes room and outdoor readings. Sensors from device-only integrations (phones,
system monitors, NAS, routers, cars, chargers, appliances) and readings named after a machine (CPU,
ESP board, fridge, boiler flow, battery and similar) are left out, and so is Formula 1 or other
race-track weather. Temperature, humidity and pressure sensors named outside, outdoor, buiten,
außen, extérieur, garden, balcony and similar go to **Outside**.

Anything the auto-discovery gets wrong can be added, hidden, renamed, re-iconed or reordered, and
there is a **manual only** switch that turns discovery off entirely so only your explicit choices
appear.

## Energy

A power-flow visualisation and a full set of tabs over your energy data.

!!! tip "Configure Home Assistant's Energy dashboard first"

    The single biggest thing you can do for this screen is set up **Home Assistant's own Energy
    dashboard** before using it — **Settings → Dashboards → Energy** in Home Assistant, where you
    name your grid, solar, battery, gas and water sources.

    HKI 7 can then **import those preferences** in one step instead of asking you to identify
    every sensor again by hand. You get the flow diagram, costs and per-source breakdowns
    immediately, and they match what Home Assistant itself reports rather than being a second,
    slightly different guess.

    Without it the screen still works — you just point it at each sensor yourself.

- **Import from Home Assistant.** If you have configured Home Assistant's own Energy dashboard,
  HKI 7 can import those preferences rather than making you name every sensor again. Importing
  also switches off class-wide auto-discovery, so your explicit configuration is what the screen
  uses.
- **Electricity** — grid import and export, per-phase power, current and voltage for a P1-style
  meter, and tariff-split counters. See [Three-phase supplies](#three-phase-supplies) below if your
  solar sits on a single phase.
- **Solar** — production, last 7 days, lifetime total, and multi-entity forecasts, including Home
  Assistant's own solar forecast config entries. Home Assistant's Energy dashboard names the solar
  *lifetime* counter as its source; on import, a daily production sensor on the same device is used
  for today and the counter goes to the lifetime slot.
- **Battery** — home battery charge and flow.
- **Gas**, **Water** and **District heating** — totals, live flow rates, and cost.
- **Top consumers** and **Device energy** — individual power and energy sensors you choose to
  track, each addable or removable by hand. Top consumers leaves out devices drawing less than
  5 W.
- **Energy flow** — a live Sankey chart from solar, the home battery and the grid to the house, the
  battery and grid export, with the house split over its biggest consumers and "Other".
- **Cost** and **carbon footprint** where the sensors exist.

Cards can be reordered and renamed, and any card can be lifted out onto a normal dashboard page as
an [energy card widget](widgets.md#energy-and-climate-cards).

### Three-phase supplies

On most connections the house either draws from the grid or feeds back into it, never both at once,
so a single figure with a direction describes it completely.

A three-phase supply metered per phase behaves differently. Where regulations allow solar on only
one phase — common in the Netherlands and Belgium — that phase can feed back while the other two
keep drawing, and the meter genuinely bills import and export in the same moment. Reporting only
the balance would hide that you are buying at import rates and selling at feed-in rates
simultaneously.

Switch on **Per-phase import/export** under **Settings → Energy → Electricity** and map import and
export power for L1, L2 and L3. The electricity tile then shows both figures instead of the net,
and the **Now** card breaks the flow out per phase so it is clear which phase is feeding back.

HKI 7 points the setting out when it sees your meter reporting export for an individual phase, and
picking an electricity **source device** fills the six slots for you — a Home Assistant DSMR or P1
integration exposes them as delivered/returned or import/export per phase, with no template sensors
needed. The setting is off by default and a single-phase connection is unaffected.

!!! note "Totals and costs were always correct"

    Only the live tiles were affected. Daily and period totals, costs and self-sufficiency come from
    your separate import and export meter readings, which count independently whether or not the two
    happen at the same time.

## Security

Doors, windows, motion, smoke, water, locks and cameras, grouped by what they are, discovered from
device class and domain. Entities can be added, hidden, renamed, re-iconed and reordered, and each
camera carries its own name and refresh interval.

A few groups keep the obvious ones clean:

- **Appliance doors** — dishwasher, washing machine, fridge and other appliance doors, kept out of
  Doors and Openings.
- **Open window detection** — the open-window sensors of tado and other thermostats, kept out of
  Windows. Any tado entity, and any entity whose translation key or unique id names an open window,
  goes here.
- **Child locks** — child-lock locks and switches, kept out of Locks.
- **Covers by type** — Gates, Shutters, Blinds, Shades, Curtains, Awnings and Dampers join Garage
  doors, following each cover's Home Assistant device class; door and window covers count as Doors
  and Windows. A cover without a class is placed by its name (gordijn, rolluik, poort and similar),
  or under Blinds.

Re-importing the page moves entities that an older version had put in a broader group into their
new one.

As with the other screens, **manual only** turns discovery off so nothing appears unless you put
it there.

## Vacuum

Every vacuum in the house: state, battery, water and bin, controls, and live maps for Valetudo
robots. A vacuum's dialog lists **Rooms** to clean when it supports Home Assistant's area cleaning
(see [Vacuums](#vacuums) above).

## Battery

Every battery-powered entity, sorted by level, with a configurable low threshold. Supports
[Battery Notes](https://github.com/andrew-codechimp/HA-Battery-Notes) for battery types and
replacement dates, and lets you add devices the discovery missed, hide ones you do not care about,
rename them, and set the order. **Battery+ / Battery Notes only** limits the page to the Battery+
sensors Battery Notes creates, leaving out the device's original battery sensor so nothing is listed
twice.
