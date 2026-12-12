# Wall tablets

HKI 7 runs well on a tablet mounted on the wall. Four features are made for that: camera popups
that show who is at the door, a screensaver for when nobody is touching it, extra sensors that tell
Home Assistant what the screen is doing, and an optional live stream from the tablet's own camera.

All of them are set **per Home Assistant instance on this device**, and all of them are included in
[backups](backup.md). In Settings they sit together under the **Tablet Mode** heading, as
**Screensaver** and **Device**.

!!! info "Added in 1.3.2"

    Contributed by pissten. Older versions do not have these settings.

## Camera popups

When a motion, person or doorbell entity fires, HKI 7 opens that camera live and closes the window
again after a timeout. This happens inside the app, so no browser_mod automation is needed.

Set them up under **Settings › Dashboard › Popups**:

1. Switch on **Enable camera popups**. This is the master switch for this Home Assistant on this
   device.
2. Tap **Add camera popup** and choose:
    - **Trigger** — the motion, person or doorbell entity that opens the popup.
    - **Camera** — the camera to show.
    - **Closes after** — the timeout, 30 seconds by default.
3. Optionally narrow it down:
    - **Only when this helper is on** — an `input_boolean` that must be on, so you can mute the
      popups from Home Assistant (at night, or while you are away).
    - **From** / **Until** — a time window in 24-hour times. *From 06:00 until 00:00* matches
      morning through midnight, the same way Home Assistant reads it.
    - **Fullscreen video** — show only the stream, fitted to the screen and its orientation. Tap
      anywhere to close it.

A camera popup always closes the [screensaver](#screensaver) first, so the live video is visible.

## Screensaver

After an idle timeout, HKI 7 shows a full-screen clock. The system bars are hidden so the clock
covers the whole screen, including the three-button navigation bar. The clock scales with the
screen size.

Set it up under **Settings › Screensaver**:

**Enable screensaver** and **Idle timeout**

: Off by default. The timeout is how long the tablet must go untouched, 120 seconds by default.

**Layout**

: **Clock and info bar**, or **Clock only**.

**Background**

: **Dark**, or a **Photo** that changes every so often. If the photo service does not answer, a
  dark background is shown instead.

**Weather**

: Current conditions and the coming days, from a weather entity of your choice or the one your
  dashboard header already uses.

**Indoor climate**

: A temperature and a humidity sensor.

**Calendar**

: Upcoming events from the Home Assistant calendars you choose.

**Shortcuts**

: Up to four buttons in a 2×2 grid on the right of the info bar, like a wall-panel action grid.
  Each one toggles, opens or closes an entity.

Touching the screen ends the screensaver.

## Extra device sensors

Under **Settings › Device**, **Extra device sensors** adds four sensors to this tablet's existing
`mobile_app` device in Home Assistant. It is off on new installs; if you already used it before
1.4.0, it stays on, also when you restore a backup made before then.

| Sensor | What it reports |
|---|---|
| Screen | Whether the screen is on |
| Brightness | The screen brightness |
| Wi-Fi name | The network the tablet is connected to |
| Local IP | The tablet's address on your network |

They are reported to your own Home Assistant only. Reading the Wi-Fi name needs the location
permission while the app is open; without it, that one sensor reports *unavailable*.

## Live camera stream

**Settings › Device › Live camera stream** turns the tablet's own camera into a camera in Home
Assistant. It is off by default.

1. Switch on **Live camera stream** and allow camera access when Android asks.
2. Choose the **Front** or **Back** camera, and change the **Stream port** if 2971 is taken.
3. HKI 7 shows the **Stream URL**. Tap **Copy URL**.
4. In Home Assistant, go to **Settings › Devices & services › Add integration › Generic Camera**
   and paste the URL as both the still image URL and the stream (MJPEG) URL.

The stream is plain MJPEG on your local network. MQTT is not needed.

!!! warning "Who can see the stream"

    - The stream is bound to the tablet's address on your local network, not to a VPN, and is not
      reachable from the internet.
    - The URL contains a secret token, and requests without it are rejected. **Anyone on your
      network who has the URL can watch the camera**, so treat it like a password.
    - Nothing is recorded or stored by HKI 7.

While the stream runs, Android shows an ongoing **Camera stream** notification. Switch the setting
off to stop the stream and release the camera. The stream is not started when the tablet boots; it
comes back the next time HKI 7 is opened.

If the port cannot be opened, the settings show **Could not start the camera stream** — pick another
port.

[:octicons-arrow-right-24: Android permissions](../reference/permissions.md#tablet-camera-optional)
[:octicons-arrow-right-24: Privacy policy](../reference/privacy.md)
