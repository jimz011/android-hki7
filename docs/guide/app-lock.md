# App lock and page locks

**Settings › App lock** protects HKI 7 with a PIN, biometrics, or both. It can lock the whole app,
single pages, single rooms, or any mix of them.

!!! info "Added in 1.4.0"

    Older versions only have [button locks](dashboards.md#locking-a-button), which stop a single
    button being pressed by accident.

## It stays on this phone

Your PIN and your locks are **personal**:

- They are kept only on this device, separately for each Home Assistant login, so only the person
  signed in can change them.
- They are **not** in [backups](backup.md), not part of a shared
  [family dashboard](family-sharing.md), and not sent to Home Assistant.
- The PIN itself is never stored, only a salted hash of it.

That also means a lock protects the app on this phone, not the things behind it: Home Assistant
and its other apps are unaffected.

## Set a PIN

Open **Settings › App lock** and choose **Set a PIN**: 4 to 8 digits, entered twice. From there:

**Lock the app**

: Ask for the PIN or biometrics whenever HKI 7 opens.

**Biometrics**

: Unlock with fingerprint, face or the device's screen lock, through Android's own prompt. Only
  offered when the device has one of those set up.

**Lock again after**

: How long HKI 7 may be in the background before it asks again: **Immediately**, 30 seconds, 1
  minute, 5 minutes or 15 minutes. Leaving the app for less than 5 seconds never costs a PIN, and
  Android's biometric prompt does not count as leaving.

**Change PIN** and **Remove PIN** ask for the current PIN first. The screen also says how many pages
are locked.

After five wrong PINs in a row, HKI 7 makes you wait before the next try, a little longer each
time.

## Lock a page or a room

Any page in the navigation bar can be locked from its page settings, under **Lock**, and any room
from its room settings. A locked page asks for the PIN or biometrics before it shows anything,
including its header.

**PIN for this page**

: The **App PIN**, or an **Own PIN** that only this page uses.

**Lock again after leaving**

: **Immediately** when you leave the page, after 30 seconds to 15 minutes, or **With the app**.
  Swiping to another page or leaving HKI 7 both count as leaving. A neighbouring page that the
  navigation keeps ready in the background counts as left too.

Turning a page lock off, switching its PIN, or choosing a later timer asks for that page's PIN, and
a locked page hides its lock settings until it is unlocked.

## Forgot the PIN

**Forgot PIN** removes it after you confirm with the **device's screen lock** (the PIN, pattern or
password that unlocks the phone):

- For the **app PIN**, App lock and every page lock that uses the app PIN are turned off. Pages with
  their own PIN stay locked.
- For a **page PIN**, that page's lock and PIN are removed.

Nothing else is lost; you can set a new PIN straight away.
