# Celebrations and Motion Polish Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Reward resisting (finished focus, growing streaks, cancelled unlocks, closing the block screen) with notifications and a full-screen stamp celebration, plus small motion polish.

**Architecture:** Monotonic counters in `prefs()` plus "last seen" values. Pure helpers in a new `Wins.kt` decide what counts; the service and `AppModel` call them. A `CelebrationOverlay` composable in MainActivity plays pending wins on resume.

**Tech Stack:** Kotlin, Jetpack Compose (BOM 2024.12.01), RemoteViews notifications, JUnit 4.

**Spec:** `docs/superpowers/specs/2026-12-02-celebrations-design.md`

## Global Constraints

- No new dependencies (no Lottie). minSdk 29.
- Style: existing palette (`Ink`, `Paper`, `Receipt`, `Lime`, `Vermilion`, `Cobalt`), stamp/receipt look; no generic confetti.
- Streak celebrations use **completed** days ("7 FULL DAYS CLEAN"), never the live count.
- Milestones: 3, 7, 14, 21, 30, then every 30 (60, 90…).
- Streak notification at most once a day, first service tick at or after 07:00, only on a milestone.
- Cancels: never notify; count only if the cooldown ran ≥ `min(10_000, waitMs / 2)` ms.
- Pending wins computed only in `AppModel.reload()` (on resume).
- First run: initialise every `seen*` silently to the current value.

## Review Focus

- Focus ended early with "END FOCUS MODE" must not count (test in Task 1: `focusRanOut` false when start key removed).
- Reboot during focus must not count (Task 1: boot mismatch → false).
- Same session settled twice (service tick and AppModel tick) counts once (Task 1: `countedStart == start` → false).
- App updated with an existing 20-day streak must not celebrate on first open (Task 3: `pendingWins` with uninitialised seen returns empty and initialises).
- Accidental request-then-instant-cancel must not count (Task 1: `cancelCounts(elapsedMs = 2_000, waitMs = 600_000)` false).

---

### Task 1: Pure win rules + counters

**Files:**
- Create: `app/src/main/java/com/example/blocker/Wins.kt`
- Modify: `Logic.kt` (`clearUnlock`), `CooldownActivity.kt:126`, `Notify.kt` (RELOCK handler), `Streaks.kt` (`Streaks` gains `cleanDone`, `goalDone`)
- Test: `app/src/test/java/com/example/blocker/LogicTest.kt`

**Interfaces:**
- Produces:
  - `fun isMilestone(n: Int): Boolean`
  - `fun focusRanOut(start: Long, nowElapsed: Long, startBoot: Int, nowBoot: Int, lengthMs: Long, countedStart: Long): Boolean`
  - `fun cancelCounts(elapsedMs: Long, waitMs: Long): Boolean`
  - `fun Context.settleFocus(): Boolean` (increments `KEY_FOCUS_DONE`, stores `KEY_FOCUS_COUNTED`; posts `Notify.focusDone` unless `appInForeground`)
  - `var appInForeground: Boolean` (top-level `@Volatile`, set by MainActivity)
  - `fun Context.clearUnlock(byUser: Boolean = false)`
  - keys `KEY_FOCUS_DONE="focusDone"`, `KEY_FOCUS_COUNTED="focusCountedStart"`, `KEY_UNLOCK_CANCELS="unlockCancels"`, `KEY_CHEER_DAY="cheerStreakDay"`
  - `Streaks(clean, cleanBest, goal, goalBest, cleanDone: Int, goalDone: Int?)`

- [ ] **Step 1: Failing tests**

```kotlin
@Test fun milestones() {
    listOf(3, 7, 14, 21, 30, 60, 90).forEach { assertTrue(isMilestone(it)) }
    listOf(0, 1, 2, 4, 8, 29, 31, 45).forEach { assertFalse(isMilestone(it)) }
}
@Test fun focusCountsOnlyWhenItRanOut() {
    assertTrue(focusRanOut(1_000, 1_000 + 25 * 60_000L, 5, 5, 25 * 60_000L, 0))
    assertFalse(focusRanOut(1_000, 1_000 + 60_000, 5, 5, 25 * 60_000L, 0))      // still running
    assertFalse(focusRanOut(0, 99_999_999, 5, 5, 25 * 60_000L, 0))               // ended early (keys removed)
    assertFalse(focusRanOut(1_000, 1_000 + 25 * 60_000L, 5, 6, 25 * 60_000L, 0)) // rebooted
    assertFalse(focusRanOut(1_000, 1_000 + 25 * 60_000L, 5, 5, 25 * 60_000L, 1_000)) // already counted
}
@Test fun instantCancelsDontCount() {
    assertFalse(cancelCounts(2_000, 600_000))
    assertTrue(cancelCounts(10_000, 600_000))
    assertTrue(cancelCounts(3_000, 5_000))   // debug wait: half of 5 s
    assertFalse(cancelCounts(2_000, 5_000))
}
```

- [ ] **Step 2: Run** `./gradlew -q :app:testDebugUnitTest` — expect compile FAIL (unresolved).
- [ ] **Step 3: Implement** the helpers, keys, `settleFocus`, `clearUnlock(byUser)` (count when phase was WAITING and `cancelCounts(elapsedRealtime - KEY_UNLOCK_ELAPSED, waitMs())`); CooldownActivity's CANCEL UNLOCK and `NotifActionReceiver.RELOCK` pass `byUser = true`. `Streaks.cleanDone = currentRun(clean.drop(1))`, `goalDone = currentRun(underGoal.drop(1))`.
- [ ] **Step 4: Run** tests — PASS.
- [ ] **Step 5: Commit** `Add win rules: focus finished, cancels, milestones`.

### Task 2: Notifications for focus and streak milestones

**Files:** Modify `Notify.kt`, `BlockerService.kt`, `ui/screens/SettingsScreen.kt`

**Interfaces:**
- Consumes: Task 1 helpers.
- Produces: `Alert.WINS(KEY_ALERT_WINS = "alertWins")`, channel `wins` ("Wins", IMPORTANCE_DEFAULT), `fun focusDoneSpec(minutes: Int): NotifSpec`, `fun streakSpec(clean: Int?, goal: Int?): NotifSpec`, `Notify.focusDone(c, minutes)`, `Notify.streak(c, clean, goal)`, ids `ID_FOCUS_DONE = 1004`, `ID_STREAK = 1005`.

Copy (exact): focus — badge `HELD`, title "Focus done: {N} min held", body "Nothing got through. Nice.", primary "SEE TODAY", secondary "OK". Streak — badge `{N}`, title "{N} full days clean" / "{N} full days under your goal" / "{A} days clean · {B} under goal", body "Keep the streak going today.", primary "SEE HISTORY", secondary "OK". Lime badge (`bg_badge_lime`).

- [ ] **Step 1:** Add specs, channel, `Alert.WINS` (respected via `alertOn`), test button in Settings → ALERTS ("A notification when you finish focus mode or keep a streak.").
- [ ] **Step 2:** Service minute loop: call `settleFocus()`; the existing focus-end `widgetRefresh` runnable also calls it. Once per day at hour ≥ 7 and `KEY_CHEER_DAY != today`: set the day, compute `cleanDone` (via `streaks(UsageReport.EMPTY, false)`) and `gpRun` from `goalStreakLive`, notify if either `isMilestone`.
- [ ] **Step 3:** Build + install; Settings test button posts the Wins notification. Commit `Notify on finished focus and streak milestones`.

### Task 3: Pending wins + celebration overlay

**Files:**
- Create: `app/src/main/java/com/example/blocker/ui/Celebration.kt`
- Modify: `Wins.kt`, `AppModel.kt`, `MainActivity.kt`, `ui/screens/HistoryScreen.kt` (reuse shared stamp)
- Test: `LogicTest.kt`

**Interfaces:**
- Produces: `enum class WinKind { FOCUS, CANCEL, CLEAN, GOAL }`, `data class Win(val kind: WinKind, val count: Int, val milestone: Boolean)`, `fun pendingWins(focusDone: Int, seenFocus: Int, cancels: Int, seenCancels: Int, cleanDone: Int, seenClean: Int, goalDone: Int?, seenGoal: Int): List<Win>` (pure; order FOCUS, CANCEL, CLEAN, GOAL; streak only when it grew), `AppModel.wins: List<Win>`, `AppModel.markWinsSeen()`, `@Composable fun CelebrationOverlay(wins: List<Win>, focusMinutes: Int, onDone: () -> Unit)`, `@Composable fun RubberStamp(...)` in `ui/Brutal.kt`.
- Seen keys: `seenFocusDone`, `seenUnlockCancels`, `seenClean`, `seenGoal`; `-1` = uninitialised → initialise to current, no wins.

- [ ] **Step 1: Failing test**

```kotlin
@Test fun pendingWinsDiff() {
    assertEquals(listOf(Win(WinKind.FOCUS, 2, false), Win(WinKind.CLEAN, 7, true)),
        pendingWins(5, 3, 1, 1, 7, 6, 2, 2))
    assertEquals(emptyList<Win>(), pendingWins(5, 5, 1, 1, 3, 4, 0, 2)) // streak shrank: nothing
}
```

- [ ] **Step 2:** Run — FAIL. **Step 3:** Implement `pendingWins`; AppModel computes `wins` in `reload()` after streaks, with first-run initialisation. **Step 4:** PASS.
- [ ] **Step 5:** `CelebrationOverlay`: Paper scrim fade; `RubberStamp` slams 2.6→1 (spring dampingRatio 0.42, stiffness 650, tilt −6°) with `HapticFeedbackType.LongPress`; number counts up over ~600 ms; 12 ink/vermilion dots burst (Canvas, seeded per win; milestone adds a second ring and a "MILESTONE" tag). Texts: FOCUS 1 → "{focusMinutes} MIN HELD", FOCUS n → "{n} FOCUS SESSIONS HELD"; CANCEL → "{n} UNLOCK(S) CANCELLED"; CLEAN → "{n} FULL DAYS CLEAN"; GOAL → "{n} FULL DAYS UNDER GOAL". Fill: FOCUS/CANCEL Lime, CLEAN Vermilion, GOAL Ink with Paper text. Tap or "NEXT →"/"DONE" advances; Back dismisses; done → `markWinsSeen()`. If `ANIMATOR_DURATION_SCALE == 0`, show final state without slam/dots.
- [ ] **Step 6:** MainActivity draws the overlay above tabs when `model.wins` non-empty; sets `appInForeground` in onResume/onPause. Install, verify by setting `focusDone` higher than `seenFocusDone` through run-as prefs edit. Commit `Celebrate wins with a stamp when the app opens`.

### Task 4: Block screen "good call" + motion polish

**Files:** Modify `BlockScreen.kt`, `ui/Brutal.kt` (`BrutalChip`), `ui/Charts.kt`, `ui/screens/TodayScreen.kt`, `ui/screens/HistoryScreen.kt`

- [ ] **Step 1:** BlockScreen close: show tilted Lime "GOOD CALL" stamp ~700 ms with `TextHandleMove` haptic, then call the existing dismiss.
- [ ] **Step 2:** `BrutalChip` press-sink like `BrutalButton` (offset to shadow on press, tween 60 ms).
- [ ] **Step 3:** `BarChart` bars grow from baseline (Animatable 0→1, 30 ms stagger, keyed on values), `PunchStrip` fills left to right, `SegmentBar` animates fraction.
- [ ] **Step 4:** Count-up (`animateIntAsState`, 600 ms) on Today hero H/M, notifications number, History streak numbers; History stamps wobble-in (rotation spring from 0 to tilt).
- [ ] **Step 5:** `AnimatedVisibility(expandVertically()+fadeIn, shrinkVertically()+fadeOut)` on "SEE BY APP" and "SEE WHICH APPS".
- [ ] **Step 6:** Build, install, screenshot Today/History, check gfxinfo jank not worse than 1%. Commit `Motion polish: count-ups, chart build-in, expanding lists, chip press`.
