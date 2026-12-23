# Troubleshooting

## Start here: the connection log

**Settings › Connection › Connection log** shows what the app's connection has actually been
doing — attempts, reconnects, sync, and subscriptions. It holds the last 300 lines and starts
empty every launch.

If something is wrong and you do not know why, reproduce it and then read the log. It is also the
right thing to attach to a bug report; there is a copy button.

When the problem is on Home Assistant's side (an integration failing, an automation erroring),
**Settings › Connection › Home Assistant logs** shows Home Assistant's own log without opening its
web interface, filtered by level and with a copy button. It needs an administrator account.

!!! note

    The log can name entities and Home Assistant addresses. Have a look before pasting it into a
    public issue.

---

## Connecting

### Discovery finds nothing

- The phone must be on the **same network** as Home Assistant — not mobile data, not a guest
  VLAN, not a separate IoT SSID.
- Some routers block mDNS between wireless clients ("AP isolation", "client isolation"). Turn it
  off, or skip discovery.
- Choose **Enter an address manually** and type the URL. This always works when discovery does
  not.

### "Can't reach the server"

1. Open the same URL in the phone's browser. If the browser cannot reach it either, the problem is
   the network or the server, not HKI 7.
2. Check the **scheme and port**: `http://192.168.1.20:8123`, not `192.168.1.20`.
3. If you are using `https://` with a self-signed or private-CA certificate, Android must trust
   that certificate. Install the CA in Android's user credential store.
4. If Home Assistant is behind a reverse proxy, make sure it allows **WebSocket upgrades**. HKI 7
   uses the websocket API for everything live, so a proxy that passes plain HTTP but drops the
   upgrade produces a server that "loads" and then never updates.
5. Check Home Assistant's `http:` configuration — `use_x_forwarded_for` and `trusted_proxies` need
   to match your proxy, or Home Assistant will reject the connection.

### Login completes but returns "no authorization code"

The login page finished but the redirect back to the app was blocked. Try again; if it keeps
happening, set your default browser to a mainstream one (some minimal browsers do not handle the
redirect scheme).

### It connects at home but not away — or the reverse

You have one URL configured, and it only works from one place. Set **both**:

- **Remote access** — external URL or Nabu Casa URL
- **Local network** — internal URL, plus your home Wi-Fi names

[:octicons-arrow-right-24: Local and remote access](getting-started/connect.md#local-and-remote-access)

### It keeps reconnecting

Check the connection log for a repeating pattern. Common causes:

- A reverse proxy or firewall with a short idle timeout closing the websocket.
- A VPN on the phone routing traffic away from the LAN.
- Aggressive battery management killing the app in the background — see
  [Background work](#background-work-gets-killed).

---

## Notifications

### Notifications never arrive

Work down this list:

1. **Is the Android permission granted?** Check **Settings › Notifications** in the app, and
   Android's own app notification settings.
2. **Are you calling the right service?** It is `notify.mobile_app_<device_name>`, using the name
   you gave the device during setup. Check Home Assistant's Developer Tools → Actions for the
   exact name.
3. **Test with the app open.** If it arrives with the app open but not when closed, you need
   **Background notifications** — that is the switch that keeps a connection alive while HKI 7 is
   closed.
4. **Was the app force stopped?** After **Force stop**, or on Samsung's **Deep sleeping apps** list,
   nothing arrives until you open HKI 7 again. Swiping it away from Recents is fine. Versions up to
   1.4.1 also lost the connection after a restart and, on Android 15 and newer, after six hours a
   day in the background.
5. **Check the channel.** If your payload sets `data.channel`, that channel may be muted in
   Android settings.
6. **Does Home Assistant say "not connected to local push notifications"?** Then HKI 7 had no
   connection at that moment. [Backup delivery](guide/notifications.md#backup-delivery-with-a-push-app)
   covers that. To see where a notification got to, look at the connection log in Settings:
   `push.received` means the phone has it, `android.posted` means it was shown, and
   `android.suppressed` gives the reason when it was not.
7. **Check battery restrictions.** A restricted app has its background connection killed. See
   [below](#background-work-gets-killed).

### Notifications arrive from one home but not another

Background notifications are **required** once more than one home is set to receive them. Each
home's notification setting is under **Settings › Connection**.

### `alarm_stream` makes no sound

1. **Check the alarm volume.** `alarm_stream` uses it as you set it; `alarm_stream_max` turns it all
   the way up for the sound.
2. **Open HKI 7 once** after a restart or an app update. Android may mute an app that has not been on
   screen since it was started.
3. **Keep Background notifications on.** Without it, a notification that comes in through
   [backup delivery](guide/notifications.md#backup-delivery-with-a-push-app) may stay silent.
4. **Is Do Not Disturb on?** It has to allow alarms. See
   [Ring through silent mode](guide/notifications.md#ring-through-silent-mode).

### Action buttons do nothing

The event fires as `mobile_app_notification_action`. Check your automation is listening for that
event type and matching on the `action` value you sent — not on the button's `title`.

Two names are reserved and never fire an event: `URI` opens its `uri`, and `REPLY` (or
`behavior: textInput`) opens a text input.

### The connection notification annoys me

Turn off the **"Notification connection"** channel in Android settings. The connection keeps
working; only the notification disappears. There is a button for this in
**Settings › Notifications**.

---

## Presence

### The device tracker never updates

1. **Location permission must be "Allow all the time"** for background presence. Android makes
   this a separate decision in system settings — the app cannot grant it. **Settings › Location**
   shows the current state and links there.
2. **Battery optimisation must be unrestricted.** Optimised means Android delays or skips the
   periodic refresh.
3. **Background usage must be unrestricted.** Restricted stops the background job outright.
4. **Do you have zones?** Presence is geofence-driven. No `zone.*` entities means nothing to cross.
   Passive zones are deliberately skipped — those are for automations.
5. Try **Update location now**. If a manual push works but automatic ones do not, it is one of the
   three restrictions above.

### Presence stopped working after a reboot

Geofences do not survive a reboot; HKI 7 re-registers them on boot and periodically after that.
Open the app once to force it, and check that the app is not being blocked from starting at boot
by a manufacturer's autostart manager.

**High accuracy** mode's location service is the exception: Android does not allow it to start at
boot, so it resumes the next time you open HKI 7.

### Presence is accurate but slow

That is the design: geofence transitions, not continuous tracking. If you need live movement, turn
on **High accuracy mode** — and turn it off again, because it costs real battery.

---

## Background work gets killed

Some manufacturers — Samsung, Xiaomi, OnePlus, Huawei, Oppo and others — add battery management
well beyond stock Android that kills backgrounded apps regardless of the permissions you granted.
This affects background notifications, presence, and scheduled backups.

The fixes are all in Android's own settings, and vary by manufacturer:

- Set the app's battery usage to **Unrestricted**.
- Disable "put unused apps to sleep" / "deep sleeping apps" for HKI 7.
- Add HKI 7 to the autostart allow-list where one exists.
- Lock the app in the recents screen, on devices that offer that.

[dontkillmyapp.com](https://dontkillmyapp.com/) documents the exact steps per manufacturer.

---

## Gestures

### A swipe does nothing

- **Edge swipes must start at the edge**, in the *upper* part of the screen — notifications from
  the upper-left, switch-homes from the upper-right.
- **Android's back gesture uses the same edges.** With gesture navigation on, starting too low
  triggers the system back instead. Start higher.
- **Horizontal controls keep the gesture.** A swipe beginning on a slider or a horizontal row
  adjusts that control rather than paging. Start on empty space or a plain card.

[:octicons-arrow-right-24: Gestures](getting-started/gestures.md)

### I dismissed the Quick start guide and forgot the gestures

All five are written down in [Gestures](getting-started/gestures.md). The one worth memorising is
**pull down on the page header** — that is Search, Flows, Edit and Settings.

### The rooms page is empty and says to enable edit mode

Two different things can cause that:

- You have **no areas in Home Assistant**, so there was nothing to import. See
  [Rooms](guide/rooms.md).
- The dashboard was started empty. Swipe down on the header, enable edit mode, and add floors and
  rooms.

---

## Dashboards

### The dashboard did not pick up a new entity

Auto-generation runs once. After your first edit, the dashboard is in **Manual** mode and is no
longer regenerated. Add the entity in edit mode, or reach it through global search. The current
mode is the subtitle under **Settings › Dashboard**.

### A shared family dashboard is not updating

- **Sync is pull-on-open**, not background polling. Open the sharing screen to fetch.
- Check with your admin that the dashboard is still shared with you — access can be revoked
  afterwards.
- If you are on an older app build than the admin, a widget type your build does not recognise is
  skipped rather than breaking the dashboard. The rest still updates; that one widget appears once
  you update.

### A family dashboard disappeared, and so did my theme

That is intentional. When a dashboard is unpublished, or you are removed from its recipient list,
everything it brought with it goes too — rooms, widgets, pages, nav order, header pill, weather
entities and theme — rather than leaving the next shared dashboard to land on top of leftovers.

Your connections, profile, notification and backup settings are untouched.

### I cannot enter edit mode

An admin may have turned editing off for you, or limited you to aesthetic changes.
[:octicons-arrow-right-24: Permissions](guide/family-sharing.md#permissions)

---

## Family sharing

### The Family Sharing screen says the component is missing

Install [HKI 7 Cloud](guide/family-sharing.md#install-hki-7-cloud) through HACS, restart Home
Assistant, add the integration, then reopen the screen.

### A setting I changed did not stick

The installed component is probably older than the feature. Each Family Sharing tab shows the
version it needs, and the header lists every missing feature at once. Update the component in
HACS.

[:octicons-arrow-right-24: Component versions](guide/family-sharing.md#component-versions)

### Room following keeps switching views

Raise the **dwell time**. Room-presence sensors flap between adjacent rooms, and the dwell window
is what stops every flap counting as a move. The default is 20 seconds; it goes up to 600.

If you only want to be placed correctly at launch, turn **Continue after launch** off.

### "Could not change the required version"

You can only require a version that some family device already runs — otherwise the requirement
could be one nobody is able to install. Get one device onto the target version first.

---

## Widgets

### A widget shows nothing

Most widgets need a specific integration. Check the widget's page in
[Integrations](reference/integrations.md) and confirm the integration is installed and has
entities.

### The Formula 1 widget is empty

It needs [F1 Sensor](https://github.com/Nicxe/f1_sensor). The widget finds its sensors through the
entity registry by platform and translation key, so renaming them is fine — but the integration
itself has to be there.

### A home lab widget says "Not connected"

The widget talks to that service directly and could not load. The card shows the error and a
**Settings** button: check the address and key under **Settings › Connected Apps** and tap **Test**.
Remember the phone has to reach that address — an internal address only works at home or over a
VPN, and on Android 17 and newer only once the *Nearby devices* permission is granted.

### A home lab widget says "Signed out"

The sign-in page in front of that service (Authentik, Authelia, oauth2-proxy and so on) wants you
to sign in again. Tap **Sign in** on the widget. Until you do, HKI 7 leaves the service alone for
ten minutes at a time rather than hammering the identity provider.
[:octicons-arrow-right-24: Single sign-on](guide/connected-apps.md#single-sign-on)

### Connected apps keep signing out

HKI 7 renews an expired proxy cookie by itself, so a sign-out means the identity provider's own
sign-in has ended. With Authentik, check in this order:

1. **The User Login stage of the flow your phone signs in with.** A **Network binding** or
   **GeoIP binding** ends the sign-in every time the phone switches between Wi-Fi and mobile data
   (logged as *Session binding broken* under **Events › Logs**). A **Session duration** of
   `seconds=0` ends it with the browser session.
2. **Token validity of the proxy provider.** A short value such as `hours=1` makes HKI 7 renew every
   hour, so anything that ended the login shows up within the hour. `days=30` is a sensible value.
3. **An [app password](guide/connected-apps.md#authentik-app-password)**, so HKI 7 can renew the
   sign-in without Authentik's own session.

With Authelia, the default `inactivity` of five minutes ends a sign-in that is not used for that
long; tick **Remember me** when you sign in inside HKI 7.
[:octicons-arrow-right-24: How long a sign-in lasts](guide/connected-apps.md#how-long-a-sign-in-lasts)

Before 1.4.1, playing a video (the Stash player, or a video inside a web page) could also leave
HKI 7 holding an expired sign-in until the app was restarted. Update if you are on an older version.

### The UniFi or Unraid tab is missing

The tab only appears once its Home Assistant integration is installed. Under
**Settings › Dashboard › Navigation Bar** a missing tab is listed with what it needs.
[:octicons-arrow-right-24: Home lab](guide/home-lab.md#pages)

### The Parcels widget is missing a carrier

Only the carriers listed in [Integrations](reference/integrations.md#parcel-integrations) are
recognised. Each needs its own integration installed.

### The vacuum map is blank

Live maps are for [Valetudo](https://valetudo.cloud/) robots. Check that the map entity is
selected in the widget's settings, and that the entity is producing map data in Home Assistant.

---

## Android Auto and Wear OS

### HKI 7 is missing from the car's app launcher

Almost always because the app was not installed from Google Play — Android Auto refuses apps like
this one from any other source, and its "Unknown sources" developer option does not apply to them.
Check Settings › Android Auto & Wear OS; it says so on a copy that cannot work in the car.

If it *was* installed from Play, confirm Android Auto is opted in for this app on the phone, then
disconnect and reconnect.

### Tapping a quick action in the car says it cannot reach Home Assistant

Before 1.3.0 this happened when Home Assistant had rejected the saved session and the car tried
again with the same one; opening HKI 7 on the phone refreshed it, which is why the car then
worked. The car now refreshes the session itself and tries once more.

If it still happens, the phone cannot reach the address HKI 7 uses in the car: the **external**
URL, since a phone in a car is normally away from home Wi-Fi. A setup with only a local address
cannot work in the car. Check that the external URL opens in the phone's browser on mobile data.

### The car grid is empty

No quick actions are set, or all of them are hidden from the car. Add some under
**Settings › Android Auto & Wear OS** and check each entry's car toggle is on.

An entry marked as not doing anything — a lock or alarm panel left on the default action — is left
out of the car deliberately, because there is no safe guess for what a single tap should mean.

### Notifications do not show up in the car

Turn on **Settings › Notifications › Show notifications in Android Auto**; it is off by default and
needs version 1.4.2 or newer, installed from Google Play. While HKI 7 is open on the phone's own
screen, notifications appear there instead of in the car. If they do not reach the phone either, see
[Notifications never arrive](#notifications-never-arrive).

A button is missing in the car when it asks for a reply or opens a link, or when it comes after the
first two.

### The watch says "Set up HKI 7"

The phone has not handed over a session. Tap **Check phone** first. If that does not work, HKI 7
may not be installed on the phone, or the phone and watch builds may not match — a debug build on
one and a release build on the other cannot pair, because they are different applications.

Failing that, sign in on the watch directly: type the Home Assistant address and finish on your
phone's browser.

### The watch says it cannot reach Home Assistant

The address the phone sent has to be reachable from where the watch is. A local-only address works
on home Wi-Fi and nowhere else — away from home, or on a watch using its own mobile connection, it
will not resolve. Nabu Casa or a reverse proxy fixes it.

### A watch tile shows old information

Tiles refresh on their own schedule rather than following Home Assistant live, because they update
with nobody looking at them. A change made on the phone is pushed to them straight away; a change
made elsewhere in the house appears at the next refresh, or as soon as you open the tile.

### A tile is missing entirely

Tiles have to be added on the watch: long-press the watch face, swipe to **+**, and pick the one
you want. Installing the app does not add them for you.

### The thermostat tile says to choose a thermostat

Pick one under **Settings › Android Auto & Wear OS › Watch thermostat** on the phone. Choose
several and tap the name on the tile to move between them.

## NFC tags

### "Tag scanned, but Home Assistant could not be reached"

Check that the phone can reach Home Assistant, and that location or notifications are switched on
in HKI 7. Scans travel through the phone's Home Assistant
registration, which those settings create. Without it, only an administrator's scans are accepted.

### Tapping a tag opens the official app or a web page

The tag is a plain tag and HKI 7 was closed. Home Assistant's links belong to the official app as
far as Android is concerned, so a plain tag only reaches HKI 7 while HKI 7 is open. Write the tag
again from **Settings › NFC tags › Write** with **Read tags while HKI 7 is closed** on, entering the same ID
so your automations keep working.

[:octicons-arrow-right-24: NFC tags](guide/nfc-tags.md#read-tags-while-hki-7-is-closed)

---

## App lock

### I forgot my PIN

Use **Forgot PIN** on the lock screen and confirm with the phone's own screen lock. For the app PIN,
App lock and every page lock that uses it are switched off; for a page's own PIN, only that lock is
removed. Nothing else is lost. [:octicons-arrow-right-24: App lock](guide/app-lock.md#forgot-the-pin)

### I have to wait before I can try again

After five wrong PINs, HKI 7 makes you wait before the next try, and the wait grows with every
further mistake. Wait it out, or use **Forgot PIN**.

---

## Backups

### "The backup could not be read"

The file is not an HKI 7 backup, or it is truncated. Backups are named
`HKI7-<version>-<date>_<time>.json`. If it came from Google Drive's web interface, check it was
not saved as a shortcut file.

### Google Drive backups stopped running

The daily backup runs under WorkManager, which Android's battery management can suppress. See
[Background work](#background-work-gets-killed). Manual backups always work.

### Home Assistant backups fail

The error names the likely cause: the HKI 7 Cloud component is unreachable. Check the component is
installed and Home Assistant is up.

---

## Updates

### I am told to update but Play has nothing

Play can only install what it has for you — a staged rollout may not have reached your account,
or your copy may not have come from the Play Store. In that case the prompt explains why and lets
you past for that session rather than locking you out.

### The app asks for an update every launch

An admin has set a household minimum version. Once Play installs the update, the prompt stops.
Ask your admin if the requirement is intentional.

---

## Still stuck

Open an issue at
[github.com/jimz011/android-hki7/issues](https://github.com/jimz011/android-hki7/issues) with:

- What you did and what happened.
- Your Android version and device.
- The app version (**Settings › HKI 7 › About**).
- The **Connection log**, if the problem is connection-shaped.
- The HKI 7 Cloud component version, if the problem is family-sharing-shaped.
