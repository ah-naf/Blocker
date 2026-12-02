# Celebrations and motion polish — design

Date: 2026-12-02

## Intent

Blocker should reward the person when they resist. Today the app only animates friction (the BLOCKED stamp slam on the block screen). The person wants the opposite moments celebrated too, especially **streaks** and **finished focus sessions**, in the app's existing rubber-stamp / receipt style. They also asked for a general pass on where motion improves the UI.

## Goals

- Celebrate four "resist" moments:
  1. **Focus finished**: a focus session ran to zero (not ended early, not killed by a reboot).
  2. **Streak grew**: a new completed day clean (no tries on blocked apps) or under the screen-time goal. Bigger celebration at milestones.
  3. **Unlock cancelled**: the person requested an unlock, then cancelled it during the cooldown wait.
  4. **Block screen closed**: the person hit a blocked app and went back. Small acknowledgement only.
- Focus and streaks celebrate **twice**: a notification at the time it happens, and a full-screen stamp the next time the app opens (decided: option C). Cancels get the in-app stamp only (see calls below).
- Small motion polish across the app (listed below).

## Non-goals

- No new stats, screens or settings beyond one on/off toggle for the celebration notifications.
- No changes to blocking logic, unlock rules, or the widget layout.
- No sound.

## Anti-goals

- Generic confetti or stock animation that breaks the brutalist stamp/receipt look.
- Celebrations that interrupt another app full-screen (in-the-moment is a notification only).
- Replaying the same celebration twice, or celebrating something that didn't happen (e.g. a focus session ended early).
- Notification spam: no streak notification every single day.

## Constraints

- Kotlin + Jetpack Compose, no new dependencies (no Lottie). minSdk 29.
- State lives in `SharedPreferences` (`prefs()` = "blocker", plus the "daylog" file from `Streaks.kt`). The accessibility service (`BlockerService`) and the app both read/write it; `AppModel` reloads on any prefs change.
- Notifications use the existing `Notify` object (custom RemoteViews, `NotifSpec`, channels) and `ic_stat_blocker`.
- Must survive app kill and reboot without losing or duplicating a celebration.

## Approaches considered

- **A. Running totals + "last seen" (chosen).** The service keeps monotonic counters (focus sessions finished, unlocks cancelled) and the streak values are already computable. The service posts a notification when a counter rises. The app stores the values it last celebrated; on open, anything above "last seen" plays once, then "last seen" is updated. Robust to kills/reboots, cannot double-play. Trade-off: several events of one kind between opens merge into one stamp ("2 FOCUS SESSIONS HELD").
- **B. Event queue.** Each moment stored as an item; app plays and clears them. Per-event detail, but more state to keep correct (trimming, partial clears, replays).
- **C. Animation library (Lottie).** Dropped: new dependency and a generic look that clashes with the stamp style.

The person handed the choice to Claude; A was chosen for robustness and simplicity.

## Design

### 1. Detecting the moments (Logic / service)

New keys in `prefs()`:

- `focusDone` (Int, all-time count of focus sessions that ran to zero)
- `focusCountedStart` (Long, the `KEY_FOCUS_ELAPSED` value of the last session already counted)
- `unlockCancels` (Int, all-time count of unlocks cancelled during WAITING)
- `cheerStreakDay` (Int, dayKey of the last morning streak check)
- `seen*` keys for the app's "last seen": `seenFocusDone`, `seenUnlockCancels`, `seenClean`, `seenGoal`

**Focus finished.** `Context.settleFocus(): Boolean` — if `KEY_FOCUS_ELAPSED` is set, the boot count matches, `focusLeft() == 0` (ran out naturally) and `focusCountedStart != KEY_FOCUS_ELAPSED`, then increment `focusDone`, store `focusCountedStart`, return true. `endFocus()` removes the keys, so an early end is never counted; a reboot changes the boot count, so it's never counted either. Called from: the service's minute loop, the service's existing focus-end `widgetRefresh` runnable (fires ~0.5 s after focus ends), and `AppModel.tick()`. When it returns true in the service, post the focus notification. Pure helper `focusRanOut(...)` gets unit tests.

**Unlock cancelled.** `clearUnlock()` gains a parameter: `clearUnlock(byUser: Boolean = false)`. When `byUser`, the phase was `WAITING`, and the wait had run at least `min(10 s, waitMs / 2)`, increment `unlockCancels` (no notification). Callers that pass `byUser = true`: CooldownActivity "CANCEL UNLOCK" (only shown during WAITING) and the notification's RELOCK action. LOCK NOW during OPEN and the boot receiver do not count.

**Streak grew (notification).** In the service minute loop, once per day on the first tick at or after 07:00 (`cheerStreakDay != today`): compute the **completed** runs, i.e. the streak as of yesterday (`currentRun(list.drop(1))` for clean days; `gpRun` from `goalStreakLive` for goal). Notify only when a completed run is a **milestone**: 3, 7, 14, 21, 30, then every 30 (60, 90…). Pure `isMilestone(n)` gets unit tests. If both streaks hit a milestone the same morning, one notification names both.

### 2. Notifications

- New channel `wins`, "Wins", IMPORTANCE_DEFAULT, description "When you finish focus mode, keep a streak, or cancel an unlock".
- New `Alert.WINS` (key `alertWins`, default on) with a toggle and "SEND A TEST" in Settings → ALERTS, like the others.
- Copy (badge / title / body), receipt style, Lime badge:
  - Focus: `HELD` / "Focus done: 25 min held" / "Nothing got through. Nice."
  - Streak: `7` / "7 days clean" (or "… under your goal", or both) / "Keep the streak going today."
- Tapping opens MainActivity (History tab for streaks, Today for the others).

### 3. In-app celebration (on open)

`AppModel` computes pending wins on `reload()` (after streaks are computed): `focusDone - seenFocusDone`, `unlockCancels - seenUnlockCancels`, completed clean run vs `seenClean` (only if it grew), completed goal run vs `seenGoal` (only if it grew). First run after install/update: initialise every `seen*` to the current value silently, so existing totals don't celebrate.

`CelebrationOverlay` composable, drawn by MainActivity above the tabs when wins are pending:

- Paper scrim fades in. A large double-ruled stamp (same construction as the History `Stamp`, Lime fill for focus/cancel, Vermilion for clean, Ink for goal) slams from scale 2.6 to 1 with a spring and a tilt, like `SealedStamp`, with a haptic `LongPress` on impact.
- The number counts up (0 to N) during the slam. Text examples: "25 MIN HELD", "2 FOCUS SESSIONS HELD", "1 UNLOCK CANCELLED", "7 DAYS CLEAN", "5 DAYS UNDER GOAL".
- Ink splatter: 10–14 small ink/vermilion dots burst outward from the stamp on impact and fade (Canvas, random but seeded per win). Milestones get a second ring of dots and a short "MILESTONE" tag.
- Tap anywhere (or "NEXT →" / "DONE") to go to the next pending win; after the last, the overlay fades out and all `seen*` values are written. Back also dismisses (and marks seen).
- Order: focus, cancels, clean streak, goal streak.

### 4. Block screen "good call"

When the person taps the block screen's close button, swap the button area for a small tilted "GOOD CALL" Lime stamp for ~700 ms (with a light haptic), then hide the overlay as today. Not counted, no notification.

### 5. Motion polish

- **Count-up numbers**: Today hero hours/minutes, notifications-blocked number, History streak stamp numbers. Animate from 0 on first composition and between values (`animateIntAsState`, ~600 ms).
- **Charts build in**: `BarChart` bars grow from the baseline (staggered ~30 ms per bar), `PunchStrip` cells fill left to right, `SegmentBar` fills to its fraction. On first composition and when the range changes.
- **Expanding lists**: "SEE BY APP" (notifications card) and "SEE WHICH APPS" (focus card) use `AnimatedVisibility` expand/shrink + fade.
- **Chips**: `BrutalChip` sinks into its shadow on press like `BrutalButton`.
- **Streak stamps on History**: small wobble-in when the tab opens (no slam; the slam is reserved for the celebration).

## Calls made after the builder check (Claude's, the person said "don't ask")

1. **Streak numbers in celebrations are completed days**, never the live count. The notification and the overlay say "7 FULL DAYS CLEAN" / "7 full days clean", so they never contradict History or the widget, which count today while it lasts. `Streaks` gains `cleanDone` / `goalDone` (run up to yesterday); `seenClean` / `seenGoal` store those, and milestones use them.
2. **Wins found while the app is open wait for the next resume.** Pending wins are computed only in `AppModel.reload()` (on resume), never in the prefs listener, so the overlay never pops mid-use. The focus notification is posted by `settleFocus()` itself, whichever caller wins, so there is no race. The focus notification is skipped when MainActivity is resumed (a `foreground` flag set in onResume/onPause); the overlay plays on the next resume.
3. **Unlock cancels never send a notification.** The person is always in Blocker or its notification when cancelling, so the in-app stamp is enough and spam is impossible. A cancel only counts if the cooldown ran at least `min(10 s, waitMs / 2)`. Instant "oops" cancels don't count.

## Left to the builder

- Exact spring/tween values, dot counts, colours within the existing palette.
- Where the shared stamp composable lives (likely `ui/Brutal.kt`) and refactoring the History `Stamp` to use it.
- Respect the system "remove animations" setting if cheap (`Settings.Global.ANIMATOR_DURATION_SCALE == 0` → skip slam/splatter, show final state).
- Unit tests for the pure helpers (`focusRanOut`, `isMilestone`, pending-win diffing).
