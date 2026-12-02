# Blocker

Self-control tool for your own phone: app and site blocker plus screen-time tracker. Kotlin + Jetpack Compose, minSdk 29, targetSdk 34.
Package `com.example.blocker`, app name "Blocker".

## Design: receipts, rubber stamps, hazard tape
- **Time is a ledger.** Screen time is a till receipt with dotted leaders, a torn zig-zag edge and a barcode.
- **Blocking is a stamp.** The on/off control is a rubber stamp that wobbles into place, not a switch.
- **Hard shadows, thick ink borders**, paper + ink + vermilion / lime / cobalt. No gradients, no soft blur.
- Three voices: Sans Black (numbers), Monospace (ledger), Serif italic (the human nudge).

Four tabs: **TODAY** (screen time, daily budget, hour-by-hour strip, receipt, focus session), **LEDGER** (day / week / month chart, per-app bars, a "pattern spotted" note), **SEALS** (setup, unlock, sites, app list with stamps), **ALERTS** (live previews of the three notifications, on/off stamps).

## Build / install
Needs the Android SDK (`local.properties` → `sdk.dir`) and JDK 17+.

    ./gradlew assembleDebug test
    ./gradlew installDebug        # phone connected, USB debugging on

Debug builds are a separate app, `com.example.blocker.dev` ("Blocker Dev"), so they install next to the release app from Firebase App Tester and never replace it.
Release updates through App Tester install in place (same release key, `versionCode` = CI run number), keeping device admin, accessibility and your lists. If App Tester asks to uninstall first, the installed copy has a different signature.

Note: `adb shell am force-stop com.example.blocker` switches the accessibility service off. Turn it back on in Settings (or over adb) afterwards.

## Setup (in this order)
No computer, adb or Developer options needed for app blocking.

All steps are rows in the SETUP card on the SEALS tab.

1. **Device Admin**: tap the "Device admin" row → Activate. While active, the app can't be uninstalled.
   Do this before step 2: once the service runs it can bounce you out of Settings screens.
2. **Accessibility**: tap the "Accessibility" row → Blocker → on.
   Android 13+ greys it out for apps not installed from a store. Long-press the row to open App info → ⋮ → **Allow restricted settings**, then retry.
3. **Usage access**: tap the row → Blocker → Allow. Needed for TODAY, LEDGER, nudges and the receipt; blocking works without it.
4. **Notifications**: allow when asked (Android 13+).
5. Tap "Seal social media preset", then stamp more apps and add sites.

The SETUP card hides itself once all required rows are ON.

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
Every block sends you Home and covers the screen with a vermilion SEALED screen (slamming stamp, marching hazard tape) that names the app, site or page and shows today's attempt count, or the focus countdown. "Back to real life" closes it. The notice is an accessibility overlay, not an activity, because HyperOS/MIUI silently drops activity launches from the background.

- **Apps** you stamp SEALED: sent Home when opened.
- **Focus session** (TODAY tab): for 25 minutes, every game, social, video and news app (by the category the app declares) is sealed on top of your list. Ending it early needs the unlock window.
- **Chrome URL bar** (`com.android.chrome:id/url_bar`): blocked if the host is a blocked domain or a subdomain of one, or the text contains an adult-site keyword (`ADULT_KEYWORDS` in `Logic.kt`). The bar only shows the host, so add archive, cache, translate and web-proxy sites (web.archive.org, archive.ph, translate.google.com, …) to your domain list if you need them closed: they can hide the real site.
- **Nothing is blocked by default**, except the Chrome adult keywords above. Add apps and domains yourself, or tap "Seal social media preset". Sealed apps are pinned to the top of the app list; a search box filters it. Play Store, installers, other browsers and VPN apps are open until you add them.
- **Adult sites at the DNS level**: CleanBrowsing adult filter via Private DNS.
- **Three Settings pages**, while locked: Blocker's App info (Clear data / Force stop / Uninstall), Blocker's accessibility toggle page, and the Private DNS dialog. Matched by page title (see limits).

## Unlock window
Tap **Request unlock** → 10 minute cooldown (5 seconds in debug builds) → 5 minute open window.
- Adding apps or domains is always allowed.
- Removing apps or domains, and opening the three protected Settings pages, needs the open window.
- The Unlock card and the cooldown screen show the countdown on a segment meter.

## Alerts
Same layout for every notification: stamped badge, title, monospace body, ink meter and two blocky buttons (custom RemoteViews in `res/layout/notif_*.xml`). Copy and colours come from one `NotifSpec`, which also drives the previews on the ALERTS tab.
- **Nudge**: at 80% and 95% of the daily budget (1H–5H, set on TODAY). "SEAL <APP>" seals today's top unsealed app.
- **Seal alert**: when a sealed app is opened.
- **Daily receipt**: once a night after 22:00. Off by default.
- **Unlock**: ongoing cooldown notification with a live meter; the open window alert has "LOCK NOW".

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
- `Logic.kt`: blocklists, URL/keyword matching, unlock and focus timing, budget nudges, DNS helpers (unit-tested).
- `Usage.kt`: screen time from `UsageStatsManager` events (foreground spans, opens, pickups).
- `BlockerService.kt`: accessibility service, Compose block overlay, once-a-minute alert checks, device-admin and boot receivers.
- `BlockScreen.kt`: the SEALED overlay. `Notify.kt`: notification specs, RemoteViews notifications and their button receiver.
- `AppModel.kt`: screen state and actions. `MainActivity.kt`: tabs. `ui/screens/`: the four tabs. `ui/Theme.kt`, `ui/Brutal.kt`, `ui/Charts.kt`: palette, type and components.
