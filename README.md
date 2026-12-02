# Blocker

Self-control tool for your own phone. Kotlin, minSdk 29, targetSdk 34, no dependencies.
Package `com.example.blocker`, app name "Blocker", screen title "Self Control".

## Build / install
Needs the Android SDK (`local.properties` → `sdk.dir`) and JDK 17+.

    ./gradlew assembleDebug test
    ./gradlew installDebug        # phone connected, USB debugging on

Debug builds are a separate app, `com.example.blocker.dev` ("Blocker Dev"), so they install next to the release app from Firebase App Tester and never replace it.
Release updates through App Tester install in place (same release key, `versionCode` = CI run number), keeping device admin, accessibility and your lists. If App Tester asks to uninstall first, the installed copy has a different signature.

Note: `adb shell am force-stop com.example.blocker` switches the accessibility service off. Turn it back on in Settings (or over adb) afterwards.

## Setup (in this order)
No computer, adb or Developer options needed for app blocking.

1. **Device Admin**: open Blocker → tap the "Device admin" row → Activate. While active, the app can't be uninstalled.
   Do this before step 2: once the service runs it can bounce you out of Settings screens.
2. **Accessibility**: tap the "Accessibility service" row → Blocker → on.
   Android 13+ greys it out for apps not installed from a store. Long-press the row to open App info → ⋮ → **Allow restricted settings**, then retry.
3. Tap "Block social media preset", then adjust the app and domain lists.

The Protection card at the top shows ON/OFF for each item. Tap a row to open the screen that turns it on. The card hides itself once Accessibility and Device admin are ON.

### Optional: adult DNS filter (needs a computer once)
Private DNS needs a permission only adb can grant:

    adb shell pm grant com.example.blocker android.permission.WRITE_SECURE_SETTINGS

Tapping the "Adult DNS filter" row copies this command. After the grant, tap the row again to enforce `adult-filter-dns.cleanbrowsing.org`; the service re-applies it every minute. The grant survives app updates signed with the same key, but not an uninstall.
Afterwards, hand the USB-debugging toggle to a friend or turn Developer options off: anyone with adb can `pm revoke`, clear data, or uninstall. The cooldown does nothing against adb.

## Xiaomi / Redmi (HyperOS, MIUI)
Without these the service connects but gets no events, so nothing is blocked:
- Autostart: ON for Blocker (Settings → Apps → Permissions → Autostart). adb shortcut: `adb shell cmd appops set com.example.blocker 10008 allow`.
- Battery saver: "No restrictions" for Blocker (Settings → Apps → Manage apps → Blocker).
- Reinstalling resets Autostart to off. After every `installDebug`, re-run the adb line above, then turn the accessibility service off and on again.

## What it blocks
Every block sends you Home and covers the screen with a "Blocked" notice that names the app, site or page. "Back to home" closes it. The notice is an accessibility overlay, not an activity, because HyperOS/MIUI silently drops activity launches from the background.

- **Apps** you tick in the list: sent Home when opened.
- **Chrome URL bar** (`com.android.chrome:id/url_bar`): blocked if the host is a blocked domain or a subdomain of one, or the text contains an adult-site keyword (`ADULT_KEYWORDS` in `Logic.kt`). The bar only shows the host, so add archive, cache, translate and web-proxy sites (web.archive.org, archive.ph, translate.google.com, …) to your domain list if you need them closed: they can hide the real site.
- **Nothing is blocked by default**, except the Chrome adult keywords above. Add apps and domains yourself, or tap "Block social media preset". Blocked apps are pinned to the top of the app list; a search box filters it. Play Store, installers, other browsers and VPN apps are open until you add them.
- **Adult sites at the DNS level**: CleanBrowsing adult filter via Private DNS.
- **Three Settings pages**, while locked: Blocker's App info (Clear data / Force stop / Uninstall), Blocker's accessibility toggle page, and the Private DNS dialog. Matched by page title (see limits).

## Unlock window
Tap **Request unlock** → 10 minute cooldown (5 seconds in debug builds) → 5 minute open window.
- Adding apps or domains is always allowed.
- Removing apps or domains, and opening the three protected Settings pages, needs the open window.
- The timeline on the Unlock card shows the wait (hatched), the open window (orange) and where you are.

## Known limits
- **adb defeats everything** (see the optional DNS setup). Clearing app data resets the unlock timer, and the timer uses the wall clock. Settings page blocking means only adb can clear data.
- **Settings matching is by English page title** on Samsung/AOSP layouts (`action_bar`, `collapsing_app_bar`, `alertTitle`). Other languages, OEMs or OS updates can break it. Re-test after updates.
- **Not blocked in Settings:** the Accessibility list, VPN, Developer options, and Device admin deactivation. Someone with Settings access can switch the accessibility service off or deactivate the admin. Uninstall is stopped by Device admin while it's active and by the blocked App info page.
- **Browsers:** other browsers with their own DoH bypass Private DNS. Browsers other than Chrome aren't inspected, so adult sites open there unless the DNS filter catches them. Add them to your app list if that's a problem.
- **Safe mode** disables the accessibility service.
- **DNS filter isn't 100%:** brand-new domains slip through. The Chrome keyword list is a second layer only.
- **Chrome only:** only Chrome's URL bar is inspected. YouTube, Reddit and the like in other browsers or apps are covered only by blocking the apps. Chrome's `url_bar` id can change between versions; update the constant in `BlockerService.kt`.
- Settings packages other than `com.android.settings` aren't covered.

## Layout
- `Logic.kt`: blocklists, URL/keyword matching, unlock timing, DNS helpers (unit-tested).
- `BlockerService.kt`: accessibility service and device-admin receiver.
- `MainActivity.kt`: the whole UI, built in code. Fonts (Space Grotesk, Inter, JetBrains Mono, OFL) are in `app/src/main/assets/fonts`.
