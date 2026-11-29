# Blocker

Self-control tool for your own phone. Kotlin, minSdk 29, targetSdk 34, no dependencies.
Package: `com.example.blocker`.

## Build / install
Needs the Android SDK (`local.properties` → `sdk.dir`) and JDK 17+.

    ./gradlew assembleDebug test
    ./gradlew installDebug        # phone connected, USB debugging on

## Setup (in this order)
1. **Device Admin** (before Accessibility, or the service bounces you out of the prompt; if already on, use `adb shell dpm set-active-admin com.example.blocker/.AdminReceiver`): open Blocker → "Activate Device Admin" → Activate. App can't be uninstalled while active.
2. **Accessibility**: Settings → Accessibility → Blocker → on.
   Android 13+ greys it out for sideloaded apps: Settings → Apps → Blocker → ⋮ → **Allow restricted settings**, then retry.
3. **Private DNS**: from your computer, once:

       adb shell pm grant com.example.blocker android.permission.WRITE_SECURE_SETTINGS

   Then tap "Enforce DNS filter". Service re-applies every minute.
4. Tap "Block social media preset", tweak the app/domain lists.
5. **Then hand your phone's USB-debugging toggle to a friend, or turn Developer options off.**
   Anyone with adb can `pm revoke`, clear data, or uninstall. The cooldown does nothing against adb.

## Unlock window
Editing = *removing* apps/domains. Adding is always allowed. Opening Settings pages that mention
Blocker, Accessibility, Device admin, Private DNS, VPN or Developer options is also blocked.
Tap "Request unlock" → 10 min wait → 5 min open.

## Always blocked (not editable)
Play Store, package installers, Firefox, Brave, Opera, Tor/Orbot, common VPN apps.

## Known limits
- Other browsers with their own DoH bypass Private DNS (Firefox/Brave/Opera are blocked, but a new browser is not until you add it).
- adb access defeats everything (see step 5). Clearing app data resets the unlock timer; Settings is blocked so only adb can do it.
- Safe mode disables the accessibility service; a reboot into safe mode is a bypass.
- CleanBrowsing's filter isn't 100%: brand-new domains slip through. Chrome keyword list is a second layer only.
- Only Chrome's URL bar is inspected. YouTube/Reddit etc. in other browsers/apps are covered only by blocking the apps themselves.
- Chrome's `url_bar` view id can change across versions; update the constant in `BlockerService.kt`.
- OEM Settings apps with a different package than `com.android.settings` aren't covered.
