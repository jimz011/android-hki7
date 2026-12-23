# Notifications

Notifications come from **your own Home Assistant**, over the app's own connection to it. There is
no third-party push service and no developer-operated relay in the path.

## How delivery works

When you named the device during setup, HKI 7 registered with Home Assistant the same way the
official companion app does. That gives you a notify service:

```yaml
service: notify.mobile_app_<device_name>
data:
  title: Doorbell
  message: Someone is at the front door
```

HKI 7 listens for those calls on its live connection and turns them into Android notifications.

**While the app is open**, delivery rides the app's normal websocket. Nothing extra is needed.

**While the app is closed**, you need **Background notifications** (**Settings › Notifications**),
which keeps a persistent connection to Home Assistant. This uses more battery, which is why it is
a switch rather than a default.

The connection survives swiping HKI 7 away from Recents, follows the phone from Wi-Fi to mobile
data, and comes back after a restart or an app update (a restarted phone has to be unlocked once).

!!! note "Up to version 1.4.1"

    Android 15 and newer stopped the connection after six hours a day in the background, and it did
    not come back after a restart until you opened HKI 7.

!!! warning "What Android does not allow"

    - After **Force stop** in Android's app settings, nothing reaches HKI 7 until you open it
      again. That goes for every app and for the backup below. Samsung's **Deep sleeping apps** has
      much the same effect: keep HKI 7 (and your push app) out of that list.
    - A phone without a connection gets nothing until it is online again. Home Assistant does not
      keep notifications for it.
    - Set HKI 7's battery use to **Unrestricted**, or Android may hold its connection back while
      the phone lies still.

!!! info "Multiple homes"

    Background notifications are **required** as soon as more than one home is set to receive
    notifications — a single foreground connection is what makes several servers deliverable at
    once. Each home's notification setting is managed under **Settings › Connection**.

### Backup delivery with a push app

Optional, and off by default. When Home Assistant can't reach HKI 7 directly, it can send the
notification through a push app that you install yourself, over
[UnifiedPush](https://unifiedpush.org/). [ntfy](https://ntfy.sh/) is one, and you can run its server
at home. No Firebase is involved on HKI 7's side.

1. Install the push app and set your own server in it (in ntfy: **Settings › Default server**).
   Open the app once.
2. Turn on **Settings › Notifications › Backup delivery with a push app**. It says **Ready** with
   your server once Home Assistant has accepted it.
3. Press **Send a test notification**. It goes to the push server and back, without Home Assistant.

Home Assistant still delivers directly first. It uses the backup when HKI 7 isn't connected, or
doesn't confirm a notification within ten seconds. One that arrives both ways is shown once.

!!! warning "Good to know"

    - **The push server can read these notifications.** Home Assistant sends them to it as plain
      text, so prefer a server of your own.
    - **Home Assistant must be able to reach the push server**, and the server must accept messages
      without a login on UnifiedPush topics. On an ntfy server with access control:
      `ntfy access everyone 'up*' write-only`.
    - The public ntfy.sh server has a daily limit that everyone on your internet connection shares.
    - ntfy accepts at most 4 KB per notification by default. A longer one doesn't arrive this way.
    - With the backup on, Home Assistant no longer reports an error when HKI 7 isn't connected: it
      hands the notification over and considers it sent, even if the push server refuses it (then
      only Home Assistant's log says so). An automation that retries on that error has nothing left
      to retry.
    - `channel: alarm_stream` may stay silent when a notification comes in through the backup while
      **Background notifications** is off: Android mutes sound from an app in the background. Keep
      both on if you rely on it.

### The connection notification

Android requires a visible notification for a persistent foreground connection. HKI 7's is on its
own **"Notification connection"** channel, so you can turn just that channel off in Android's
settings and keep everything else. The **Hide Connection Notification** button in
**Settings › Notifications** takes you straight there. The connection keeps working; only its
notification disappears.

## Supported payload fields

HKI 7 mirrors the official app's behaviour for the common fields:

| Field | Behaviour |
|---|---|
| `title` | Notification title |
| `message` | Notification text. The literal value `clear_notification` cancels the notification with the matching `tag` instead of showing anything |
| `data.tag` | Groups a notification so a later one with the same tag replaces it, and so `clear_notification` can cancel it |
| `data.when` | When it happened, as a Unix timestamp: `"{{ now().timestamp() | int }}"`. Shown as the notification's time. See [Late notifications](#late-notifications) |
| `data.channel` | Which Android notification channel to post on. `alarm_stream` and `alarm_stream_max` ring even with the phone on silent. See [Ring through silent mode](#ring-through-silent-mode) |
| `data.importance` | `max`, `high`, `default`, `low` or `min`: the channel's importance, applied when the channel is first created. Default `high` |
| `data.priority` | `max`, `high`, `default`, `low` or `min`. Default `high` |
| `data.clickAction` | Where tapping the notification body goes: a web address, a Home Assistant path, or `entityId:<entity>` to open that entity's popup in HKI 7 (a camera opens its live view). Without it, a notification with a video plays the video |
| `data.sticky` | Keeps the notification from being dismissed by a tap |
| `data.actions` | Buttons on the notification — see below |
| `data.image` | The picture of the notification, such as a camera snapshot or event preview. A full URL, or a Home Assistant path such as `/media/local/…` or `/api/image_proxy/…`, which is fetched from the server that sent the notification |
| `data.video` | A video clip, such as UniFi Protect's `/api/unifiprotect/video/…`. Same address rules as `data.image`. See [Videos](#videos) |
| `data.icon_url` | A small picture of what the notification is about: a delivery company's logo, a person's photo, a washing machine. Same address rules as `data.image`. See [Subject icons](#subject-icons) |

Pictures, videos and icons from a Home Assistant path are fetched signed in, from the home that sent
the notification, also when another home is active in the app. A sign-in is only ever sent to that
server itself, never to another address in the payload.

### Late notifications

A notification can arrive late: the phone was offline, or an automation kept it for later. Give
notifications about the same thing the same `tag`, and a `when` with the time of the event:

```yaml
data:
  title: Alarm
  message: Disarmed
  data:
    tag: alarm-status
    when: "{{ now().timestamp() | int }}"
```

An older "armed" that arrives after a newer "disarmed" is then added to the notification panel,
below the newer one, and does not replace it or make a sound. Set `when` at the moment of the event,
not when the notification is sent again. Seconds and milliseconds both work.

### Ring through silent mode

```yaml
service: notify.mobile_app_pixel
data:
  title: Doorbell
  message: Someone is at the front door
  data:
    channel: alarm_stream
```

With `channel: alarm_stream`, the notification sound plays on the **alarm** volume, like in the
official Home Assistant app. Silent and vibrate mode don't mute it, and Do Not Disturb lets it
through when it allows alarms (most Do Not Disturb setups do). `alarm_stream_max` also turns the
alarm volume all the way up for the sound and puts it back afterwards.

These notifications get their own channel per home, **Alarms (rings when silent)**. To have them
show and ring during Do Not Disturb even when it blocks alarms, open that channel in Android's
notification settings and turn on **Override Do Not Disturb**.

The sound **repeats** until you tap or swipe the notification away, or open, archive or delete it in
HKI 7, and stops by itself after 30 seconds. A newer `alarm_stream` notification takes over from one
that is still sounding. It also plays while HKI 7 is open and only the banner shows the notification.

It is your phone's own notification sound, or its alarm sound when that is set to none.
`alarm_stream` leaves the alarm volume as you set it, so on a phone where that is very low you may
not hear it; use `alarm_stream_max` for alerts you must hear.

!!! warning "After a restart or an app update, open HKI 7 once"

    The notification itself arrives without that, but Android may mute sound from an app that has
    not been on screen since it was started. Until you open HKI 7, `alarm_stream` may stay silent.

### Videos

```yaml
service: notify.mobile_app_kitchen_tablet
data:
  title: Front door
  message: Person detected
  data:
    # The Protect integration's own addresses for one detection event
    image: "/api/unifiprotect/thumbnail/{{ nvr_id }}/{{ event_id }}"
    video: "/api/unifiprotect/video/{{ nvr_id }}/{{ event_id }}"
```

The notification appears straight away; the video is downloaded after it, because Home Assistant
may need up to a minute to cut a Protect clip. HKI 7 waits for that, tries twice more if it fails,
and gives up after three minutes or 50 MB. Streaming playlists (`.m3u8`) are not supported.

While the clip downloads, its picture in the notification panel and the banner shows a spinner;
then a play button, which plays the clip inside HKI 7. Tapping a notification that has no
`clickAction` plays its video too. A notification without `data.image` gets a frame of the video as
its picture.

### Subject icons

```yaml
data:
  title: Parcel delivered
  message: Your parcel is at the front door
  data:
    image: /api/camera_proxy/camera.front_door
    icon_url: /media/local/notification-icons/dhl.png
```

`data.icon_url` is shown as the large icon in Android's notification, and as a small picture to the
right of the text in the notification panel and the banner. It is kept apart from `data.image`, so
a camera picture and a logo can be sent together. Use a PNG with transparency for a logo: the icon
is stored as a PNG, at most 256 pixels, and deleted with its notification. Without `icon_url`, the
large icon is HKI 7's own. The small icon in the status bar is always HKI 7's.

## Action buttons

`data.actions` puts buttons on a notification. Most entries fire a
`mobile_app_notification_action` event back to Home Assistant when tapped — **the same event the
official app fires**, so automations written for the official companion app work unchanged.

```yaml
service: notify.mobile_app_kitchen_tablet
data:
  title: Front door
  message: Someone is at the door
  data:
    actions:
      - action: UNLOCK_DOOR
        title: Unlock
      - action: URI
        title: Open camera
        uri: /lovelace/cameras
      - action: REPLY
        title: Reply
```

Two action names are reserved and behave differently:

`URI`

: Opens the `uri` directly instead of firing an event. `uri: entityId:<entity>` opens that
  entity's popup in HKI 7, like `clickAction` does. If the notification came from another home, HKI 7
  switches to that home first, and with the [app lock](app-lock.md) on, the popup opens once the
  app is unlocked.

`REPLY`

: Shows an inline text input. Home Assistant's cross-platform spelling, `behavior: textInput`,
  does the same thing.

Any `action_data` you attach is echoed back inside the fired event, so an automation can tell
*which* door the tap was about.

!!! tip "Actions work from inside the app too"

    Tapping an action on an entry in the in-app notification history fires exactly the same
    `mobile_app_notification_action` event the notification shade would.

## In the car

!!! info "Added in 1.4.2"

Turn on **Settings › Notifications › Show notifications in Android Auto** to have Home Assistant
notifications appear on the car screen as well as on the phone. It is off by default.

- Tapping one opens HKI 7 on the car screen with the full message. Back leads to your quick actions.
- Buttons that only send Home Assistant an event can be pressed in the car, at most two per
  notification: the first two you put in `data.actions`. Replies, `URI` buttons and web links stay on
  the phone.
- Pictures, icons and videos stay on the phone too.
- While HKI 7 is open on the phone's own screen, its banner shows the notification instead and
  nothing appears in the car.

Every notification sent to this phone then shows up while you drive, so keep those to what matters
there. Like everything else in the car, this needs HKI 7 to be
[installed from Google Play](car-and-watch.md#android-auto).

## The notification panel

**Swipe right from the upper-left edge** to open the notification panel. It has:

- **Unread** — arrived and not yet seen.
- **History** — read, but still around.
- **Archived** — kept deliberately.
- **Events** — a live timeline of what the house has been doing. See
  [Event timeline](events.md).

Per-entry actions are mark unread, archive and delete, plus mark-all-read. Clearing everything
does not move the panel: its header keeps its height when the buttons disappear.

A notification sent with `data.image` shows its picture in the panel and in the pop-up banner too,
not only in Android's notification shade. The picture is downloaded once when the notification
arrives and kept with the entry, so it still shows offline, and is deleted together with the entry.
Action buttons appear in the panel and banner as well, centred under the message, because while
HKI 7 is open no Android notification is posted. When several arrive at once, the banner shows the
newest and how many more are in the notification list. Using a button in the panel also removes that
notification from Android's notification shade, if it is there.

### Home Assistant notifications

Home Assistant's own notifications (the ones in its sidebar bell: a new device discovered, a
repair, a failed login, anything made with `persistent_notification.create`) appear in a **Home
Assistant** section at the top of the panel, with their Markdown and the time they were created.
They count towards the bell's badge and the unread count in the page header. The
**Notifications** tab shows how many unread and Home Assistant notifications it holds, in the
accent colour, and **Archived** shows its own count, muted. **Dismiss** removes one in Home Assistant as well, and
**Dismiss all** clears them all. The list follows Home Assistant live while the app is open
(`persistent_notification/subscribe`); these are not push notifications and do not appear in
Android's notification shade.

!!! info "Added in 1.4.3"

    Older versions show only HKI 7's own notifications here.

### Retention

**Settings › Notifications › Keep notifications for** decides when non-archived entries are
removed: **12 hours**, **24 hours**, **48 hours** (the default), **7 days**, **30 days**, or **Until I delete them**. The panel never holds more than 200 entries, whatever the setting. Archived entries are
kept indefinitely. Videos take more room: archived entries keep theirs, and of the other entries
only the 20 newest keep their video on the device. The unread badge counts unread, non-archived entries only — and deliberately ignores
the Events tab entirely, because a feed of doors opening would leave the badge permanently lit and
drain it of any meaning.

## If notifications are not arriving

See [Troubleshooting › Notifications](../troubleshooting.md#notifications-never-arrive).
