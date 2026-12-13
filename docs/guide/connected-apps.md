# Connected apps

Some things a household wants on its dashboard do not live in Home Assistant. **Settings ›
Connected Apps** is where HKI 7 is pointed at another app that already holds them, so a widget can
show the real thing instead of a copy that drifts.

| App | What HKI 7 does with it | Since |
| --- | --- | --- |
| [TidyShop](#tidyshop) | Family shopping lists in the to-do widget | 1.3.0 |
| [NZBHydra](#nzbhydra) | Searches your indexers and sends a result to your downloader | 1.4.0 |
| [Immich](#immich) | Photo frame widget and a page with your photo library | 1.4.0 |
| [MeTube](#metube) | Download queue, and links sent from Android's share menu | 1.4.0 |
| [Tautulli](#tautulli) | Who is watching what on Plex | 1.4.0 |
| [Duplicacy](#duplicacy) | Backup status, storage growth and manual runs | 1.4.0 |
| [your_spotify](#your_spotify) | Your listening statistics | 1.4.0 |
| [Stash](#stash) | Scene library page and widget | 1.4.0 |
| [OpenBooks](#openbooks) | Ebook search that saves books to this phone | 1.4.0 |
| [Calibre-Web](#calibre-web) | Your book library: browse, search and download | 1.4.0 |

Each of these is a service **you host yourself**. HKI 7 talks to it directly, from this phone, at
the address you give; nothing passes through Home Assistant, the HKI 7 Cloud component or any
server of the developer. That means the address has to be reachable from wherever the phone is: at
home, over a VPN, or through your reverse proxy.

Most of them also bring a widget in the widget picker's Homelab category, and NZBHydra, Immich,
Stash and Calibre-Web a page of their own in the navigation bar.
[:octicons-arrow-right-24: Home lab](home-lab.md)

## How connections are kept

TidyShop works differently and has [its own section](#tidyshop). For every other connected app:

- **Per home, on this device.** Addresses, API keys and sign-ins are stored on the phone, separately
  for each [Home Assistant home](multiple-homes.md). Switching homes switches to that home's
  connections.
- **Never in a backup.** None of them are part of HKI 7's [backups](backup.md) or of a shared
  family dashboard, so a copied backup gives nobody access to your services. After a reinstall you
  connect them again.
- **Only sent to their own service.** An API key goes in a request header to the service it belongs
  to, never into a web address, so it does not end up in an image URL or a log.
- **Test before saving.** A **Test** button tries the address and key and says what it found.
- **Disconnect** removes the address, key and sign-in from this device. Widgets that used it ask you
  to set it up again.

## Single sign-on

Many home labs put a sign-in page in front of their services: Authentik, Authelia, oauth2-proxy or
another OIDC proxy. Every connected app except TidyShop has a **Single sign-on** section for that.

1. Fill in the address, then tap **Sign in to …**.
2. The service's own page opens full screen inside HKI 7, with back, reload and **Done** in a top
   bar. Sign in as you would in a browser.
3. Tap **Done**. HKI 7 keeps the session and tests the connection with it.

The session's cookies stay in the app and are only ever sent to that service. Cookies the proxy
renews are kept, and when the proxy session runs out HKI 7 follows the sign-on redirects itself, as
a browser would, so you are only asked again once the identity provider's own session has ended.
When that happens, the service is left alone for ten minutes instead of being retried every few
seconds, and its widgets show **Signed out** with a **Sign in** button that opens the sign-in page
directly. **Sign out** clears the session.

### How long a sign-in lasts

Behind an OIDC proxy, being signed in is two cookies, and each runs out on its own schedule:

| Cookie | Set by | When it runs out |
| --- | --- | --- |
| **The proxy's cookie** for one app: `authentik_proxy_…` with Authentik's proxy provider, `_oauth2_proxy` with oauth2-proxy | The proxy in front of that app | The proxy sends HKI 7 to the identity provider, which signs it in again without asking, as long as the second cookie is still valid. HKI 7 follows those OIDC redirects in the background; you notice nothing |
| **The identity provider's own sign-in**: `authentik_session` with Authentik | The login page, when you sign in | The background renewal ends on the login page. Widgets show **Signed out** until you sign in again |

So a sign-out always means the **second** cookie has gone. The proxy's cookie only decides how
often HKI 7 has to renew: with a lifetime of one hour, every hour is another chance for an ended
login to show up. (Authelia keeps one `authelia_session` cookie for both.)

These settings decide it. Change them only for the apps and login flows the phone uses, since a
longer sign-in is also a longer window for anyone holding the phone.

=== "Authentik"

    - **Token validity** of each proxy provider (**Applications › Providers › *provider* › Edit ›
      Advanced protocol settings**) is how long its `authentik_proxy_…` cookie lasts. A short
      value such as `hours=1` is not a sign-out by itself, but it makes HKI 7 renew every hour.
      `days=30` is a sensible value for apps HKI 7 talks to. Sign-ins that already exist keep their
      old expiry; the next one gets the new value.
    - **Session duration** of the **User Login** stage in your authentication flow is how long
      Authentik's own sign-in lasts. `seconds=0` keeps it only until the browser session ends; give
      it a real duration such as `days=30`, or set a **Remember me offset** and tick **Remember me
      on this device** when you sign in inside HKI 7. Every flow has its own User Login stage: a
      passkey flow and a password or social-login flow can behave differently, so check the one
      you use on the phone.
    - **Network binding** and **GeoIP binding** of that same User Login stage end the sign-in when
      the network it came from changes. A phone changes networks every time it switches between
      Wi-Fi and mobile data, which counts: with a binding on, every switch is a sign-out. Authentik
      logs those as a logout with the reason *Session binding broken* (**Events › Logs**). Leave
      the bindings off on the flow your phone signs in with.
    - An [app password](#authentik-app-password) sidesteps all of this: HKI 7 renews the proxy's
      cookie with it directly, even after Authentik's own sign-in has ended.

=== "Authelia"

    The session settings in Authelia's configuration decide it: `expiration` (default one hour),
    `inactivity` (default five minutes: a sign-in that is not used for that long ends) and
    `remember_me` (default one month, used when you tick **Remember me** on the login page).
    Tick **Remember me** when you sign in inside HKI 7, or raise `expiration` and `inactivity`.

=== "oauth2-proxy"

    `--cookie-expire` (default `168h`, one week) is how long the `_oauth2_proxy` cookie lasts; `0`
    makes it end with the browser session. After it expires, oauth2-proxy sends HKI 7 through your
    identity provider, so it is the identity provider's own session length that decides whether
    you are asked to sign in again.

Before 1.4.1, a bug in HKI 7 itself also signed you out: after a video had played anywhere in the
app, a failed renewal left the identity provider's *signed-out* cookie behind, and every later
renewal sent it next to the real one until the app restarted. 1.4.1 fixes that.

### Authentik app password

A browser sign-in lasts only as long as Authentik's own session; after that, someone has to open
the sign-in page again. With an **app password**, HKI 7 renews the sign-in by itself. Under
**Settings › Connected Apps › Authentik**:

1. In Authentik, create the app password under **Directory › Tokens and App passwords**, with
   **App password** as its intent. Use a separate Authentik account that may only open the apps
   HKI 7 needs: an app password skips two-factor sign-in.
2. Enter that account's username and the app password.
3. Under **Use it for**, turn on the connected apps it may be sent to. Only apps with an `https`
   address can be chosen, so the password never travels unencrypted.
4. Tap **Save and test**. The test says whether Authentik accepted it, refused it, or whether the
   address is not behind Authentik at all (then the password is not sent).

The app password is only sent when a session has to be renewed, as an ordinary HTTP Basic sign-in
to Authentik's proxy; from then on HKI 7 uses the session Authentik answers with, exactly like a
browser sign-in. It is encrypted with the Android Keystore, kept per home on this device and never
part of a backup. **Remove app password** makes HKI 7 forget it; revoke it in Authentik as well
if the phone is lost.

!!! note "Authentik's proxy has to read it"

    Authentik's proxy provider only takes an app password from the `Authorization` header when
    its **Intercept header authentication** setting is on. How long a sign-in lasts before it is
    renewed is the proxy provider's **Token validity**; see
    [How long a sign-in lasts](#how-long-a-sign-in-lasts).

## TidyShop

[TidyShop](https://jimz011.github.io/tidyshop-connector/) is a family shopping-list app. It syncs
through a **connector you host yourself** — there is no account with anyone else, and no cloud
service in the middle. Once this device is connected, the
[to-do widget](widgets.md#syncing-with-tidyshop) can show the family's real lists.

### What you need

- **The TidyShop app**, on the phone of whoever runs the family lists. Lists, sharing and invites
  are all made there; HKI 7 shows the lists and ticks items off, but cannot create a family, a
  list or an invite. TidyShop is in closed testing on Google Play — the
  [beta page](https://jimz011.github.io/tidyshop-connector/beta/) explains how to join.
- **The TidyShop connector**, running on a server you own and reachable from this phone. It is a
  single small container for Docker or Unraid:
  [jimz011/tidyshop-connector](https://github.com/jimz011/tidyshop-connector) on GitHub, with
  [installation instructions](https://jimz011.github.io/tidyshop-connector/server/docker/) in its
  documentation.

The TidyShop screen in HKI 7 lists the same requirements, with links to the setup guide and the
connector on GitHub, until this device is connected.

### Connecting this device

You need two things: the address of your connector (for example
`https://tidyshop.example.com`), and a code from it.

| Code | Where it comes from | What it does |
| --- | --- | --- |
| **Invite code** | The family owner, from TidyShop | Adds you to the household as a new member |
| **Device code** | Another of your own phones | Adds this device to the member you already are |
| **Recovery code** | Written down when you first enrolled | Restores your identity after a reinstall |
| **Master pairing key** | The server's own configuration | The break-glass path, if you run the server |

Use a **device code** rather than an invite when you already use TidyShop on your phone —
otherwise you join your own household twice, as two separate people, and see none of your own
lists.

### How this device proves who it is

There is no password. On connecting, this phone generates a key pair inside the Android Keystore
and sends only the public half to your connector. Every request is signed with the private half,
which:

- never leaves the device,
- cannot be read by HKI 7 itself, and
- **cannot be included in a backup**.

That last point is deliberate and worth knowing: restoring an HKI 7 backup onto a new phone brings
your dashboards but not your family access. The new phone gets back in with one of the codes above.
The upside is that a copied backup file grants nobody access to your family's lists.

**Leave family** deletes that key. The device stops signing immediately, and rejoining needs a new
code.

### Keeping up to date

While HKI 7 is on screen it holds one idle connection to your connector, so a change made by
anyone in the household appears within seconds. When the app is closed or in your pocket it holds
no connection, keeps no wakelock and schedules no background work — the same rule the rest of the
app follows for [presence](presence.md).

Whatever changed while you were away arrives in a single update the moment you look again, so
nothing is missed by not polling for it.

### Permissions

TidyShop decides, per list, whether you may **view**, **tick off**, or **edit**. HKI 7 shows
exactly that and no more, and its own
[family permissions](family-sharing.md#permissions) still apply on top: whichever is stricter wins.

!!! note "Notifications stay in TidyShop"

    HKI 7 does not raise notifications for family lists. That would mean holding a connection open
    while the app is closed, which is a cost the dashboard should not impose — TidyShop's own app
    already does it, per device, with its own quiet hours and per-list muting.

## NZBHydra

[NZBHydra](https://github.com/theotherp/nzbhydra2) searches all your Usenet indexers at once. HKI 7
adds an **NZBHydra** tab (or a page opened from its widget) to search from the phone and send a
result straight to your downloader.

**Settings › Connected Apps › NZBHydra** takes:

- The **NZBHydra server**: its address and API key (in NZBHydra: *Config › Main › Security › API
  key*).
- A **Downloader** for results: **SABnzbd** or **NZBGet** with its address and login, a default
  category, or **NZBHydra's downloader**, which hands results to the downloader NZBHydra itself is
  set up with so its own category mapping applies. Fill in NZBHydra's username and password only if
  NZBHydra has authentication turned on.

The search filters by category (Movies, TV, Audio, Books, Console, PC, Other), sorts by best match,
newest, size or most grabbed, can hide passworded results, and remembers recent searches. Results
show their size, age, grabs and indexer, and cover art when the indexer provides it; tap the
picture to see it larger.

**Sending a result never downloads the NZB to the phone.** The downloader is given NZBHydra's link
and fetches the file from NZBHydra itself.

The **NZBHydra** widget opens a quick search with the same send button.

## Immich

[Immich](https://immich.app/) is a self-hosted photo library. Connect it with its address and an
API key, created in Immich under *Account Settings › API Keys*. Read access to assets, albums,
people, memories and server info is enough; add asset update to mark favourites from the app.

The key is only added to requests for that Immich server's `/api/` addresses, so thumbnails never
carry it in their web address.

**The Immich widget** is a **Photo frame** (full bleed, a new picture every 10 seconds to 5
minutes), a **Grid** of thumbnails, or library **Statistics**. Pictures come from **On this day**,
**Recent**, **Random**, **Favourites**, an **Album** or a **Person**. **Tapping opens** chooses
between the photo on screen and the whole library.

**The Immich page** has your memories, recent photos, favourites, albums and people. The viewer
swipes between pictures, plays videos, marks favourites and opens the picture in Immich.

Immich 3 servers are supported, as are older ones.

## MeTube

[MeTube](https://github.com/alexta69/metube) is a web front end for yt-dlp. MeTube has no API key,
so a MeTube behind a sign-in page uses [single sign-on](#single-sign-on).

**The MeTube widget** shows the download queue (progress, speed and time left) or recent downloads.
Its dialog has three tabs:

- **Add** — paste a video or playlist link and pick a format: best video, 1080p, 720p, MP3 or M4A.
  The widget's **Default format** is preselected.
- **Queue** — start or remove items.
- **Done** — finished downloads, with **Clear history** to empty the list. The files stay, unless
  MeTube itself is set up to delete them along with the list.

**Send to MeTube** appears in Android's share menu. Share a link from any app, pick it, and the link
goes to the active home's MeTube without opening HKI 7.

## Tautulli

[Tautulli](https://tautulli.com/) monitors a Plex server. Connect it with its address and API key
(Tautulli: *Settings › Web Interface › API key*). The key travels in a request header, also for the
posters Tautulli serves, so it is never part of an image address.

**The Tautulli widget** shows what is playing now (who, how far along, and whether it is direct
play, direct stream or transcoding), what was watched recently, or the most watched titles over a
chosen number of days. The dialog adds a **Users** tab.

## Duplicacy

[Duplicacy Web](https://duplicacy.com/) runs scheduled backups. It has no API, so HKI 7 reads the
same pages its web interface shows. If Duplicacy asks for a password or sits behind a sign-in page,
sign in once with [single sign-on](#single-sign-on).

**The Duplicacy widget** shows each backup's status (*All backups OK*, running, failed, or not run
yet) or the storage growth chart. A backup can be started or stopped from the dialog.

## your_spotify

[your_spotify](https://github.com/Yooooomi/your_spotify) records your Spotify listening history.
HKI 7 reads it with the API address (usually ending in `/api`) and a public token, created in
your_spotify under *Settings › Account › Generate public token*.

**The your_spotify widget** shows top artists, songs or albums for today, this week, this month,
this year or all time, or your recent plays, with play counts and listening time.

## Stash

[Stash](https://stashapp.cc/) organises a video library. Connect it with its address; an API key
(Stash: *Settings › Security › API key*) is only needed when Stash has a username and password.

**The Stash page** has a search and **Recently added**, **Most played**, **Random**, **Performers**
and **Studios**. **Blur previews** keeps pictures blurred until you open a scene. A scene shows its
animated preview with a **Play** button; the player has a timeline, 10-second skip and full screen
(landscape, with the system bars hidden), and picks up where you left off. **Open in Stash** opens
the scene in Stash itself.

**The Stash widget** shows library statistics or a slideshow of recent, random or most played
scenes.

An admin can hide the Stash page from family members under
[Family Sharing](family-sharing.md#parental-controls); combine it with a
[page lock](app-lock.md) to keep it to yourself on a shared device.

## OpenBooks

[OpenBooks](https://github.com/evan-buss/openbooks) searches IRC ebook channels. HKI 7 connects to
it directly. OpenBooks accepts one connection at a time, so close its web page while searching from
the phone.

**The OpenBooks widget** opens a search by title or author. Joining the book channel takes a few
seconds and results can take up to a minute; filter them by format. A book you pick is saved to a
folder you choose (asked on the first download, changeable in the dialog), or to
*Downloads/OpenBooks* if you do not choose one, and the dialog lists the books already there so you
can open them in a reader app.

## Calibre-Web

[Calibre-Web](https://github.com/janeczku/calibre-web) is a web front end for a Calibre library.
HKI 7 reads its OPDS catalogue, the feed e-reader apps use. Connect it with the address and the
login of an account that may browse and download books, written as `username:password`.

**The Calibre-Web page** has **New**, **Random**, **Top rated** and **Popular** tabs and a search of
the library. Pick a format to download a book; it is saved to *Downloads* through Android's
download manager. With [OpenBooks](#openbooks) also connected, a search can continue there for a
title the library does not have.

**The Calibre-Web widget** shows new, random or top-rated books.

!!! tip "A list says it is hidden"

    Calibre-Web hides some lists from accounts that may not see them, most often the Guest
    account. HKI 7 says so instead of reporting a wrong address; sign in with a real account.
