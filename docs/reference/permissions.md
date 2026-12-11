# Android permissions

Every permission HKI 7 declares, why it is there, and what stops working without it.

## Always required

| Permission | Why |
|---|---|
| `INTERNET` | Talking to your Home Assistant. Nothing works without it. |
| `ACCESS_NETWORK_STATE` | Noticing when the network changes so the connection can reconnect rather than sitting there dead. |

## Local network detection

| Permission | Why |
|---|---|
| `ACCESS_WIFI_STATE` | Reading the current Wi-Fi network name, so the app can pick the internal URL when you are on your home network. |
| `ACCESS_LOCAL_NETWORK` | Android 17 and newer only let an app find and connect to devices on your local network once this *Nearby devices* permission is granted. HKI 7 needs it to discover Home Assistant, to use its internal address and to reach home lab services on your network. Without it, the app falls back to the remote address. If you declined, you can grant it later from **Settings → Connection**. |
| `CHANGE_WIFI_MULTICAST_STATE` | mDNS discovery of Home Assistant on the local network during setup. |

## Notifications

| Permission | Why |
|---|---|
| `POST_NOTIFICATIONS` | Showing notifications at all. Denying it means Home Assistant's notifications never appear; the rest of the app is unaffected. |
| `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_DATA_SYNC` | The persistent connection behind **Background notifications** — delivery while the app is closed. On Android 15 and newer, Android stops it after six hours a day in the background; opening the app starts it again. |

## Tablet camera — optional

| Permission | Why |
|---|---|
| `CAMERA` | Asked for only when you switch on **Live camera stream** under Settings › Device. Without it the stream cannot start; nothing else uses the camera. |
| `FOREGROUND_SERVICE_CAMERA` | Keeps the camera stream running while another app or the screensaver is on top. It runs only while the setting is on, with an ongoing notification. |

The camera is declared as optional hardware, so devices without one can still install the app.

[:octicons-arrow-right-24: Wall tablets](../guide/wall-tablets.md#live-camera-stream)

## App lock — optional

| Permission | Why |
|---|---|
| `USE_BIOMETRIC` | Unlocking [App lock and page locks](../guide/app-lock.md) with fingerprint, face or the device's screen lock, through Android's own prompt. Only used once you switch on **Biometrics**; HKI 7 never sees the fingerprint or face itself, only whether Android accepted it. |

## NFC — optional

| Permission | Why |
|---|---|
| `NFC` | Reading and writing [NFC tags](../guide/nfc-tags.md). NFC is declared as optional hardware, so phones without it can still install the app. |

## Location — all optional

| Permission | Why |
|---|---|
| `ACCESS_COARSE_LOCATION`, `ACCESS_FINE_LOCATION` | Presence: reporting the device tracker and geocoded location to your server. |
| `ACCESS_BACKGROUND_LOCATION` | Geofence transitions while the app is closed. Without it, presence only updates while HKI 7 is open. Android requires this to be granted separately, in system settings. |
| `FOREGROUND_SERVICE_LOCATION` | The service used **only** by High accuracy mode. Normal presence runs no such service. |

Decline all of these and HKI 7 works normally — you simply get no device tracker.

[:octicons-arrow-right-24: Presence and location](../guide/presence.md)

## Background reliability

| Permission | Why |
|---|---|
| `WAKE_LOCK` | Finishing a short background job — a location push, a backup — without the device sleeping mid-way. |
| `RECEIVE_BOOT_COMPLETED` | Re-registering geofences and the periodic location job after a reboot, since Android does not preserve them. Nothing else starts at boot: Android does not allow a foreground service to be started from there, so the notification connection and the tablet camera stream come back the next time HKI 7 is opened. |

## Not permissions, but asked for anyway

**Battery optimisation exemption**

: Requested, not required. When the app is battery-optimised, Android may delay or drop the
  periodic refresh that keeps location and battery reporting current.

**Unrestricted background usage**

: Same effect from the other direction — a *restricted* app has its background work stopped
  outright.

**Google Drive (`drive.appdata`)**

: Only if you turn on Drive backups. It grants access to the app's own private folder in your
  Drive and nothing else.

**A folder for books**

: [OpenBooks](../guide/connected-apps.md#openbooks) asks you to pick a folder through Android's own
  folder picker the first time you download a book, and can then write only there. Calibre-Web hands
  downloads to Android's download manager, which saves them in Downloads. Neither needs a storage
  permission.

**Send to MeTube**

: HKI 7 adds a **Send to MeTube** entry to Android's share menu. It only receives what you choose
  to share with it, and sends the link to your own MeTube.

## The Wear OS app

The watch app is a separate install with its own, much shorter list. It asks for **no runtime
permissions at all**.

| Permission | Why |
|---|---|
| `INTERNET` | Talking to Home Assistant directly, rather than relaying through the phone. |
| `ACCESS_NETWORK_STATE` | Noticing when the watch's connection changes. |

It reads the watch's battery level, which needs no permission, and only when you switch on
**Report watch battery**. It asks for no location, no body sensors and no microphone — so none of
the heart rate, step or workout data on your wrist is reachable by it.

## What HKI 7 does not ask for

No contacts, no microphone, no storage-wide access, no phone state, no advertising id,
no accounts beyond the Google sign-in you explicitly initiate for Drive backups.

[:octicons-arrow-right-24: Privacy policy](privacy.md)
