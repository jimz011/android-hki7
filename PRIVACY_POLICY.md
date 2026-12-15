# HKI 7 Privacy Policy

**Last updated: December 13, 2026**

HKI 7 ("the app") is an Android client for [Home Assistant](https://www.home-assistant.io/), a home automation platform that you host yourself. This policy explains what data the app handles and where it goes.

**The short version: your data goes to *your own* Home Assistant server (and to any other self-hosted services you connect) and stays on your device. The app has no developer-operated servers, no analytics, no advertising, and no tracking. The developer never receives, sees, or stores any of your data.**

## Data the app handles

### Connection details and credentials

To connect to your Home Assistant instance, the app stores the server URL(s) and an access token you provide. These are stored locally on your device and are only ever sent to the Home Assistant server *you* configured, in order to authenticate with it.

### Location (including background location)

If you enable presence detection, the app collects your device's location — including in the background via geofencing — and reports it **only to your own Home Assistant server**, so your home automations can respond to you arriving or leaving. Specifically:

- Location is used for geofence-based presence (home/away) and, if enabled, periodic location updates to your Home Assistant instance.
- Location data is **never** sent to the developer or to any third party.
- Presence detection is optional. You can decline the location permissions or disable the feature in settings, and the rest of the app works normally.
- Revoking location permission in Android system settings stops all location collection immediately.

### Device sensors and telemetry

If you enable sensor reporting, the app reads device state such as battery level, charging state, network/Wi-Fi state, and similar device sensors, and reports them **only to your own Home Assistant server** (mirroring what the official Home Assistant companion app does). This is optional and configurable in settings.

On wall tablets you can also switch on **Extra device sensors** under **Settings › Device**: screen on/off, screen brightness, the Wi-Fi network name and the device's local IP address. They are added to this device's existing registration and reported **only to your own Home Assistant server**. Reading the Wi-Fi name needs the location permission while the app is open; without it that one sensor reports unavailable.

### Device camera (optional local stream)

The app only uses this device's camera if you switch on **Live camera stream** under **Settings › Device**. It then serves the front or back camera as an MJPEG video stream on your **local network**, so your own Home Assistant can show it as a camera:

- The stream is bound to the device's local network address, not to a VPN or the internet.
- Every request must carry a secret token that is part of the stream URL; requests without it are rejected. Anyone on your local network who has that URL can view the camera.
- Video is sent only to whoever opens that URL, normally your own Home Assistant. Nothing is recorded or stored by the app, and nothing is sent to the developer or any third party.
- While the stream runs, Android shows an ongoing notification. Switching the setting off stops the stream and releases the camera.

### Paired Wear OS watch

If you install the Wear OS app, your phone sends it the Home Assistant server address, a session token, and the shortcuts and rooms you chose to show on it. This transfer happens over Google's Wear OS Data Layer, which is encrypted between your paired devices; it does not pass through any server operated by the developer.

The watch then talks to **your own Home Assistant server** directly, using its own session. If you instead sign in on the watch itself, the login page opens in your phone's browser and the watch receives only the resulting token — your password is never entered on, or seen by, the watch.

The watch reports nothing about itself unless you switch on **Report watch battery**, which sends its battery level and charging state to your own Home Assistant server and nothing else. The app does not request location, body sensors, heart rate, or microphone access on the watch.

### Android Auto

The Android Auto screen shows the shortcuts you chose and calls the corresponding services on **your own Home Assistant server**. Nothing about your vehicle, your location, or your driving is collected, and no data is sent anywhere other than the Home Assistant instance you configured.

### NFC tags

When you tap an NFC tag, the app reads the tag's ID and sends it **only to your own Home Assistant server**, together with this phone's Home Assistant device registration, so automations can react to it. Writing a tag stores an ID and, if you leave **Read tags while HKI 7 is closed** on, the app's package name on the tag itself. An optional label you give a tag, and a list of your recent scans and writes, stay on your device.

### Connected apps (self-hosted services)

Under **Settings › Connected Apps** you can connect the app directly to services that you or your household host yourself, such as NZBHydra, Immich, MeTube, Tautulli, Duplicacy, your_spotify, Stash, OpenBooks and Calibre-Web:

- The address and, where a service needs one, the API key or username and password you enter are stored on your device, separately for each Home Assistant home. They are sent **only to that service**, are never included in the app's backups, and are never passed on through Family Sharing.
- What the app shows (photos, download queues, play history, books, and so on) is fetched **from that service** for display and is not sent anywhere else.
- If a service sits behind a single sign-on proxy (such as Authentik, Authelia or oauth2-proxy), you sign in on its own page inside the app. The resulting session cookies are kept on your device and are only sent back to that service and its sign-on provider.
- An Authentik app password you enter under **Settings › Connected Apps › Authentik** is encrypted with the Android Keystore and stored on your device, separately for each Home Assistant home, and is never included in backups. It is sent only over https, only to the connected apps you allow it for, and only when a sign-in has to be renewed.
- Books you download are saved on your device: Calibre-Web downloads go through Android's download manager to your Downloads folder, and OpenBooks saves to a folder you pick yourself.
- If you share a link with **Send to MeTube** from Android's share menu, the app receives only that link and sends it to your own MeTube.

Nothing is exchanged with a service you have not connected. Disconnecting a service removes its saved details from the device.

### Connected apps (TidyShop)

If you connect the app to a TidyShop family connector under **Settings › Connected Apps**, the app exchanges shopping-list items with **that connector, which you or your household host**. Connecting generates a key pair in the Android Keystore; only the public key is sent, and the private key never leaves the device and is excluded from backups. Nothing is exchanged unless you connect, and the connection is only open while the app is on screen.

### Home Assistant data (entities, cameras, media)

Dashboards, entity states, history, camera streams, and media are fetched **from your own Home Assistant server** for display on your device. Camera streams are viewed live and are not recorded or stored by the app. This includes the home lab pages for UniFi and Unraid, which read their data from the integrations in your Home Assistant. Clips from a UniFi Protect camera are downloaded from your own Home Assistant to the app's private cache so they can play.

### App lock and page locks

If you set an app PIN or lock a page or room, the PIN itself is never stored: the app keeps only a salted hash of it, on your device, separately for each Home Assistant login. It is never included in backups or passed on through Family Sharing. If you switch on **Biometrics**, unlocking uses Android's own fingerprint, face or screen-lock prompt; the app only learns whether Android accepted it and never receives any biometric data.

### Notifications

Notifications are delivered directly from your own Home Assistant server to the app over your configured connection. No third-party push service operated by the developer is involved.

### App settings and backups

Your app settings (dashboards, preferences, connection configuration) are stored locally on your device.

Android's own system backup and device-to-device transfer are switched off for the app, so none of its data leaves your device that way.

Optionally, you can enable **cloud backup to Google Drive**. If you do, the app asks for Google's `drive.appdata` permission and stores a backup of your app configuration in the private app-data area of **your own Google Drive account**. This data is accessible only to the app and to you; the developer has no access to it. Google's handling of your Drive data is governed by the [Google Privacy Policy](https://policies.google.com/privacy). You can disable backups and delete them at any time from the app's settings, or by removing the app's access in your Google account settings.

## What the app does NOT do

- No data is sent to the developer — there are no developer-operated servers.
- No analytics, crash-reporting, advertising, or tracking SDKs.
- No sale or sharing of personal data with third parties.
- No collection of contacts, messages, or the photos and files on your device. The device camera is used only for the optional local stream described above, and nothing from it is stored.

## Third-party services

The app uses **Google Play services** on your device for location (fused location / geofencing) and, if you enable cloud backup, for **Google Drive** authorization. These services are provided by Google and are subject to the [Google Privacy Policy](https://policies.google.com/privacy).

Maps (a person's location, the Find Devices widget) are drawn from [OpenStreetMap](https://www.openstreetmap.org/)'s public tile server. To show a map, the app downloads the map images for the area being shown, so OpenStreetMap receives your device's IP address and which map area was requested, as with any website. No account, identifier, or location history is sent. Their handling is governed by the [OpenStreetMap Foundation Privacy Policy](https://osmfoundation.org/wiki/Privacy_Policy).

A few optional features load public content from other services. None of them is sent an account, an identifier, or anything from your Home Assistant beyond what is listed here, and each, like any website, sees your device's IP address:

- **Addresses for a person's location.** When you open a person's details, the coordinates shown are looked up on OpenStreetMap's [Nominatim](https://nominatim.openstreetmap.org/) service to show a street address. This falls under the same [OpenStreetMap Foundation Privacy Policy](https://osmfoundation.org/wiki/Privacy_Policy).
- **Screensaver photos.** If you choose the **Photo** screensaver, a random landscape photo is loaded from [Lorem Picsum](https://picsum.photos/), with a few fixed photos from [Unsplash](https://unsplash.com/) as a fallback.
- **UniFi product pictures.** The UniFi page and widgets look up product names and pictures in Ubiquiti's public device catalogue (`static.ui.com` and `images.svc.ui.com`), the same one Ubiquiti's own apps use. Only the public catalogue and pictures are downloaded; nothing about your network is sent. Ubiquiti's own privacy policy applies to these downloads.
- **Backup notification delivery.** Off by default. If you turn on **Backup delivery with a push app** (Settings › Notifications), your Home Assistant server sends notifications it can't deliver to the app directly to the push server that you chose in a push app you installed yourself, such as ntfy. That server receives the notification's text and data unencrypted, along with your Home Assistant server's IP address. Its operator's own privacy policy applies; you can run such a server yourself. Turning the option off removes the push server's address from your Home Assistant server.
- **Update checks.** With **Tell me about new releases** on (Settings › About, on by default), the daily update notification works like this: a copy of the app that was not installed from Google Play asks GitHub's public API for the newest release, and a copy installed from Google Play asks Google Play first and only contacts GitHub once Google Play has an update for it. To show a newer version at the bottom of Settings and on the About page, any copy also asks GitHub's public API for the newest release while Settings is open (at most every six hours), and a copy newer than that release (a development build) reads the version number on the project's develop branch from `raw.githubusercontent.com`. With the setting off, none of these checks run. See the [GitHub Privacy Statement](https://docs.github.com/site-policy/privacy-policies/github-general-privacy-statement).
- **Home Assistant versions.** To show when a newer Home Assistant is available, the app first uses the Version integration's sensors on your own server. Without them, while Settings is open (at most every six hours), it reads Home Assistant's public version files at `www.home-assistant.io` or `version.home-assistant.io`. Nothing about your server is sent; see the [Home Assistant privacy policy](https://www.home-assistant.io/privacy/).

Services you connect yourself (see *Connected apps* above) and your self-hosted Home Assistant server are operated by you (or your server's administrator) and are outside the scope of this policy.

## Data retention and deletion

All app data lives on your device, on your Home Assistant server, on the services you connected, or (if you enabled backups) in your own Google Drive. To delete it:

- **On device:** clear the app's data or uninstall the app.
- **On your Home Assistant server:** remove the device/entities from your Home Assistant instance.
- **Google Drive backups:** delete them from the app's settings, or revoke the app's access at [myaccount.google.com/permissions](https://myaccount.google.com/permissions).

## Children's privacy

The app is not directed at children under 13 and does not knowingly collect personal information from children.

## Changes to this policy

Changes to this policy will be published at this same location, with the "Last updated" date revised. Significant changes will be noted in the app's release notes.

## Contact

If you have questions about this policy or your data, open an issue at [github.com/jimz011/android-hki7](https://github.com/jimz011/android-hki7/issues) or contact the developer at **jimz011apps@gmail.com**.
