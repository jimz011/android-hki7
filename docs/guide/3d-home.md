# 3D home

**3D home** is a page of its own in the navigation bar, next to Home, Rooms and Energy. It shows a
3D model of your home that you can turn and zoom, with your devices in it: tap a lamp to switch it,
see the temperature in a room, open a device's dialog.

!!! info "Added in 1.5.0"

    Older versions do not have this page.

The model is yours, so HKI 7 cannot make it for you. You need two things on your Home Assistant
server, and both go in its `www` folder:

- **A 3D model** of your home, as a `.glb` file.
- **A script** that draws the model and puts your devices in it. You can use the ready-made one
  below without changing it, or [write your own](#write-your-own-script).

## Try it with the sample house

This takes a few minutes and shows whether everything works before you make a model.

1. Download [`hki-3d-home.js`](../assets/3d-home/hki-3d-home.js){ download }.
2. Copy it to the `www` folder inside your Home Assistant configuration folder, so that it becomes
   `/config/www/hki-3d-home.js`. The File editor, Studio Code Server and Samba share add-ons can all
   do this. If there is no `www` folder yet, create it and **restart Home Assistant once**.
3. In HKI 7, open **Settings › Dashboard › Navigation Bar** and tap the pencil next to **3D home**.
4. Enter `/local/hki-3d-home.js` as the **Script address** and tap **Save**.

Home Assistant serves everything in `www` under `/local`, which is why the address differs from the
folder. The **3D home** tab now appears in the navigation bar with a small sample house.

!!! note "The script needs internet access"

    The ready-made script loads the 3D library [three.js](https://threejs.org) from `esm.sh`, so the
    phone needs an internet connection for it. Your model and your devices stay on your own server.

## Make a model

Any program that exports **glTF binary (`.glb`)** works. Two free ones:

[Sweet Home 3D](https://www.sweethome3d.com)

: The easiest way from a floor plan. Load a picture of the plan, draw the walls over it and drag in
  doors, windows and furniture. Choose **3D view › Export to OBJ format**, then open that file in
  Blender to turn it into a `.glb`.

[Blender](https://www.blender.org)

: For full control, and for converting. Import your model with **File › Import**, then choose
  **File › Export › glTF 2.0** with the format set to **glTF Binary (.glb)**.

Some things that help:

- **Name the parts you want to use.** Give each lamp a name such as `Lamp Living`, and put
  everything of one floor, or the roof, under one named parent, so it can be hidden as a whole.
- **Leave the top open, or make the roof a separate part.** Otherwise you cannot look inside.
- **Keep it small.** Aim for less than 10 MB. Furniture from the internet is often far more
  detailed than a phone needs; Blender's *Decimate* modifier brings that down.
- **Export without Draco or Meshopt compression.** The ready-made script does not read those.

Copy the file to `www` as well, for example as `/config/www/home.glb`.

## Connect your devices

The ready-made script reads its settings from the **Options** field, below the script address. They
are written as JSON:

```json
{
  "model": "/local/home.glb",
  "devices": [
    { "entity": "light.living_room", "object": "Lamp Living" },
    { "entity": "light.kitchen", "object": "Lamp Kitchen" },
    { "entity": "cover.living_room_blind", "position": [3.8, 1.5, 1.0] },
    { "entity": "sensor.living_room_temperature", "position": [-3.4, 1.0, 2.5] }
  ],
  "views": [
    { "name": "Outside" },
    { "name": "Ground floor", "hide": ["Roof", "First floor"], "tilt": 60 },
    { "name": "First floor", "hide": ["Roof"], "target": [0, 3, 0], "distance": 12 }
  ]
}
```

Each device gets a button in the model. A light also gives light in its own colour and brightness,
and makes its object glow.

| What you tap | What happens |
| --- | --- |
| Lights, switches, fans, blinds, media players | Switches on or off, or opens and closes |
| Scenes, scripts and buttons | Runs them |
| Everything else, such as thermostats, locks and sensors | Opens the device's dialog |
| Any button, held down | Opens the device's dialog |

### Find the right position

Add `"setup": true` to the options and save. Every tap on the model now shows the position and the
name of the object under your finger, ready to copy into `devices`. Remove it when you are done.

### All options

| Option | Meaning |
| --- | --- |
| `model` | Address of the `.glb` file. Without it you see the sample house. |
| `devices` | The devices in the model, see below. |
| `views` | The buttons at the bottom, see below. The first one is shown when the page opens. |
| `brightness` | How bright the daylight is: `1` is normal, `0.3` makes it evening so the lamps stand out. |
| `setup` | `true` shows positions and names when you tap the model. |

For each **device**:

| Option | Meaning |
| --- | --- |
| `entity` | The entity ID in Home Assistant. Required. |
| `object` | Name of an object in the model. The button sits in its middle. |
| `position` | `[x, y, z]`, used instead of the middle of the object. `y` is the height. |
| `name`, `icon` | Another name, or another emoji for the button. |
| `power`, `range` | For a light: how strong it is and how far it reaches. |

For each **view**:

| Option | Meaning |
| --- | --- |
| `name` | Text on the button. |
| `hide` | Names of the objects to hide, for example the roof. Devices on a hidden object are hidden too. |
| `devices` | Entity IDs to show a button for. Without it all devices are shown. |
| `target` | The `[x, y, z]` point to look at. |
| `distance` | How far away the camera is. |
| `turn`, `tilt` | The camera's direction and height in degrees. `tilt` 90 looks straight down. |

## The page in HKI 7

- **Move or hide the tab** under **Settings › Dashboard › Navigation Bar**, like any other tab.
- **Change the model** with the pencil there, or on the page itself: pull down on the header, open
  **3D home settings** and choose **3D model**.
- **Large header.** The page uses a compact header to leave room for the model. Turn on **Large
  header** to give it the same header as the other pages.
- **Open it from a button.** **3D home** is one of the targets of the
  [Navigate action](dashboards.md).
- **Swiping.** Dragging turns the model. To go to another page, tap the navigation bar or swipe
  across it.
- **Family.** The model is part of the dashboard, so it travels with
  [backups](backup.md) and [shared dashboards](family-sharing.md). An admin can hide the page from
  family members, and it can have a [page lock](app-lock.md).

## Write your own script

The page can show any **Home Assistant custom card** that draws itself, also one you already use on
a Home Assistant dashboard. Enter the card's script as the address, and put its settings in
**Options** as JSON instead of YAML.

HKI 7 finds the card in the script by itself. Only when a script contains several cards do you have
to fill in the **Card name**, for example `my-house-card`.

The smallest card that works:

```js
class MyHouseCard extends HTMLElement {
  setConfig(config) {          // the JSON from Options
    this.config = config;
  }

  set hass(hass) {             // called at the start and after every change
    this._hass = hass;
    const lamp = hass.states['light.living_room'];
    this.innerHTML = `<button>Lamp is ${lamp ? lamp.state : 'missing'}</button>`;
    this.firstChild.onclick = () =>
      this._hass.callService('light', 'toggle', { entity_id: 'light.living_room' });
  }
}
customElements.define('my-house-card', MyHouseCard);
```

What HKI 7 gives the card:

| | |
| --- | --- |
| `hass.states` | All entities with their state and attributes, kept up to date. |
| `hass.callService(domain, service, data)` | Runs an action. The promise fails when Home Assistant refuses it. |
| `hass.hassUrl(path)` | The full address of a file or picture on your server. |
| `hass.language`, `hass.themes.darkMode` | The language, and whether the app is dark. |
| `hass-more-info` event | Opens the device's dialog in HKI 7. Send it with `bubbles` and `composed` on and `detail: { entityId }`. |
| `config.height` | `100%`: the card gets the whole page. |
| CSS variables | `--primary-color`, `--primary-text-color`, `--secondary-text-color`, `--card-background-color` and `--primary-background-color`. |

!!! warning "What does not work"

    Cards that build on parts of the Home Assistant website, such as `ha-icon`, `hui-` cards or
    `loadCardHelpers`, or that use `hass.callWS` or `hass.callApi`. HKI 7 shows the card without
    the rest of Home Assistant around it.

!!! danger "Only use scripts you trust"

    A script on this page can read all your entities and run actions, exactly like a custom card in
    Home Assistant. It does not get your password or access token.

## When something does not work

**The script could not be loaded**

: Open `http://your-home-assistant:8123/local/hki-3d-home.js` in a browser. If you do not see the
  script there, it is not in the right folder, or Home Assistant was not restarted after you
  created `www`.

**The script was loaded, but no card was found in it**

: The file is not a custom card, or it stopped with an error. The message under the text says which.

**A change does not show**

: Home Assistant lets phones keep files from `www` for a month. Open **3D home settings › 3D model**
  and tap **Reload the model**.

**A device is in the middle of the house**

: The name under `object` is not in the model. Use `"setup": true` to see the real name.

**The page is slow, or the model ran out of memory**

: The model is too heavy for the phone. Use fewer details and smaller textures.
