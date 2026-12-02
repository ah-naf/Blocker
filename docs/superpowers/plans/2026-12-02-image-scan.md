# Image Scan Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Block adult pictures on screen in browsers, social, video and gallery apps by classifying on-screen images with an on-device model, even when no text on the page is adult.

**Architecture:** `BlockerService` debounces accessibility events, takes a screenshot with `takeScreenshot()` (API 30+), crops each image node's bounds and classifies the crops with a float16 TFLite MobileNetV2 (GantMan `nsfw_model`) through LiteRT. Pure rules (`ImageScan.kt`) decide which apps to scan, which crops to use and when to block. A block reuses the existing `block()` path.

**Tech Stack:** Kotlin, Jetpack Compose, AccessibilityService, LiteRT (TFLite), JUnit 4. Python + TensorFlow only for the one-time model conversion in `tools/nsfw/`.

**Spec:** `docs/superpowers/specs/2026-12-02-image-scan-design.md`

## Global Constraints

- minSdk 29, targetSdk 34. The feature runs only on API ≥ 30. On API 29 the settings row is hidden and the service never scans.
- R8 stays off. Do not add `isMinifyEnabled`.
- Release build type gets `ndk { abiFilters += "arm64-v8a" }`. Debug keeps all ABIs.
- Model: GantMan `nsfw_model` MobileNetV2 224×224, float16 TFLite, at `app/src/main/assets/nsfw.tflite`. Output class order: `drawings, hentai, neutral, porn, sexy`. Input RGB, 224×224, values `pixel / 255f`.
- No screenshot or crop is written to disk, logged or sent anywhere. Bitmaps are recycled and `HardwareBuffer`s closed right after use.
- Prefs keys: `imageScan` (Boolean, default false), `imageScanStrict` (Boolean, default false).
- Thresholds: adult when `porn + hentai >= 0.70`; strict also when `sexy >= 0.85`; sure hit when `porn + hentai >= 0.90`.
- Timing: debounce 300 ms, at least 1000 ms between screenshots, periodic rescan 2000 ms, borderline re-check 1000 ms after a hit, confirmation window 5000 ms.
- Crops: drop rects under 64 px on either side or under 50% on screen; at most 12 crops, largest first. Fallback: full screen plus a 2×3 grid with 20% overlap.
- Turning `imageScan` or `imageScanStrict` off needs an open unlock. Turning on is always allowed.
- Scanning ignores the unlock window: it runs during LOCKED, WAITING and OPEN.
- Scroll events only feed the scan scheduler. They never reach the sealed-app, Chrome URL or Settings branches.
- Debug readout only when `BuildConfig.DEBUG`.
- New dependencies go through `gradle/libs.versions.toml`. Pin exact versions released at least 2 weeks ago.
- Commit messages in plain English, ending with the project's Co-Authored-By line.

## Review Focus

- The block overlay is on screen and events keep arriving: no scan may start, or the scan would classify Blocker's own overlay. Task 2: `shouldScan(..., overlayShowing = true)` is false.
- The person switches apps while a scan is running: a hit from the old app must not block the new one. Task 2: `Confirm.onScan` with a different `pkg` resets instead of blocking. Task 5: scan results tagged with the package they started in are discarded if the foreground package changed.
- A page with 40 images, images half off-screen, zero-size or negative bounds: no crash, at most 12 crops, nothing outside the screen. Task 2 `pickCrops` tests.
- Android 10 phone with image scan pref somehow on (e.g. restored prefs): no crash, no scan. Task 2: `imageScanSupported(29)` false; Task 5 checks it before scheduling.
- Unlock window open: adult images are still blocked. Task 2: `shouldScan` takes no unlock input; Task 7 device check 6.

---

### Task 1: Model conversion tooling and asset

**Files:**
- Create: `tools/nsfw/convert.py`, `tools/nsfw/requirements.txt`, `tools/nsfw/README.md`
- Create: `app/src/main/assets/nsfw.tflite` (generated)
- Modify: `.gitignore` (add `tools/nsfw/.venv/`, `tools/nsfw/work/`)

**Interfaces:**
- Produces: `app/src/main/assets/nsfw.tflite`. One input `[1, 224, 224, 3]` float32, one output `[1, 5]` float32 in the order `drawings, hentai, neutral, porn, sexy`.

- [ ] **Step 1: Find the source model.** Check the GantMan `nsfw_model` GitHub releases for the MobileNetV2 224 Keras model (`.h5` or SavedModel). Record its download URL, release tag, SHA-256 and the MIT license in `tools/nsfw/README.md`. If no MobileNetV2 Keras release can be loaded, stop and report back. Do not switch models without the person agreeing.

- [ ] **Step 2: Write `requirements.txt`** with exact pins of a TensorFlow version that loads that model (a Keras-2 era build such as `tensorflow==2.15.1` for `.h5`), plus `numpy` and `pillow`.

- [ ] **Step 3: Write `convert.py`.** It:
  1. downloads the source into `tools/nsfw/work/` and fails if the SHA-256 differs from the README,
  2. converts to TFLite with `optimizations = [tf.lite.Optimize.DEFAULT]` and `target_spec.supported_types = [tf.float16]`,
  3. validates: runs the Keras model and the TFLite model on 20 random-noise inputs plus every `.jpg`/`.png` in an optional `--images` folder (normal photos only), resized to 224×224 and divided by 255, and exits non-zero if any class score differs by more than 0.05,
  4. writes `app/src/main/assets/nsfw.tflite` and prints its size and SHA-256.

- [ ] **Step 4: Run it**

Run: `cd tools/nsfw && python3 -m venv .venv && .venv/bin/pip install -r requirements.txt && .venv/bin/python -I convert.py`
Expected: `validation OK (max diff < 0.05)`, then a size around 9 MB and a SHA-256. Add that SHA-256 to the README.

- [ ] **Step 5: Commit**

```bash
git add tools/nsfw .gitignore app/src/main/assets/nsfw.tflite
git commit -m "Add NSFW model conversion script and float16 TFLite model"
```

---

### Task 2: Pure scan rules

**Files:**
- Create: `app/src/main/java/com/example/blocker/ImageScan.kt` (pure rules only; the only Android import is `ApplicationInfo` for its category constants)
- Test: `app/src/test/java/com/example/blocker/ImageScanTest.kt`

The spec puts these rules in `Logic.kt`. They go in a new file because `Logic.kt` is already long; behaviour is the same.

**Interfaces:**
- Produces:
  - `data class Scores(val drawings: Float, val hentai: Float, val neutral: Float, val porn: Float, val sexy: Float)` with `companion fun from(out: FloatArray): Scores` (order as in Global Constraints)
  - `data class Box(val left: Int, val top: Int, val right: Int, val bottom: Int)` with `width`, `height`, `area`. Used instead of `android.graphics.Rect`, which is stubbed in JVM unit tests.
  - constants: `ADULT_LINE = 0.70f`, `SURE_LINE = 0.90f`, `SEXY_LINE = 0.85f`, `MIN_CROP_PX = 64`, `MAX_CROPS = 12`, `SCAN_DEBOUNCE_MS = 300L`, `MIN_SHOT_GAP_MS = 1000L`, `RESCAN_MS = 2000L`, `RECHECK_MS = 1000L`, `CONFIRM_WINDOW_MS = 5000L`, `MODEL_INPUT = 224`
  - `val SCAN_BROWSERS: Set<String>` = `com.android.chrome, org.mozilla.firefox, com.sec.android.app.sbrowser, com.brave.browser, com.microsoft.emmx, com.opera.browser, com.duckduckgo.mobile.android, com.mi.globalbrowser`
  - `val SCAN_GALLERIES: Set<String>` = `com.miui.gallery, com.google.android.apps.photos`
  - `val NEVER_SCAN: Set<String>` = `com.android.settings, com.android.systemui`
  - `fun imageScanSupported(sdk: Int): Boolean` (true for ≥ 30)
  - `fun isAdult(s: Scores, strict: Boolean): Boolean`
  - `fun isSure(s: Scores): Boolean`
  - `fun shouldScan(pkg: String, category: Int, ownPkg: String, overlayShowing: Boolean): Boolean`: false if `overlayShowing`, `pkg == ownPkg` or `pkg in NEVER_SCAN`; true if in browsers, galleries, or category is `CATEGORY_SOCIAL`, `CATEGORY_VIDEO` or `CATEGORY_IMAGE`
  - `fun canShoot(now: Long, lastShot: Long, running: Boolean): Boolean`
  - `fun pickCrops(rects: List<Box>, screenW: Int, screenH: Int): List<Box>`
  - `enum class Verdict { CLEAR, RECHECK, BLOCK }`
  - `class Confirm { fun onScan(pkg: String, now: Long, scores: List<Scores>, strict: Boolean): Verdict; fun reset() }`

- [ ] **Step 1: Write the failing tests** in `ImageScanTest.kt`:

```kotlin
private fun s(porn: Float = 0f, hentai: Float = 0f, sexy: Float = 0f) =
    Scores(drawings = 0f, hentai = hentai, neutral = 1f - porn - hentai - sexy, porn = porn, sexy = sexy)

@Test fun scoresFromModelOrder() =
    assertEquals(Scores(.1f, .2f, .3f, .4f, .5f), Scores.from(floatArrayOf(.1f, .2f, .3f, .4f, .5f)))

@Test fun adultThresholds() {
    assertTrue(isAdult(s(porn = .5f, hentai = .2f), strict = false))   // 0.70 sum counts
    assertFalse(isAdult(s(porn = .69f), strict = false))
    assertFalse(isAdult(s(sexy = .9f), strict = false))                // suggestive ignored when not strict
    assertTrue(isAdult(s(sexy = .85f), strict = true))
    assertFalse(isAdult(s(sexy = .84f), strict = true))
    assertTrue(isSure(s(porn = .9f)))
    assertFalse(isSure(s(porn = .89f)))
}

@Test fun supportedFromApi30() { assertFalse(imageScanSupported(29)); assertTrue(imageScanSupported(30)) }

@Test fun whichAppsAreScanned() {
    val own = "com.example.blocker"
    assertTrue(shouldScan("com.android.chrome", -1, own, false))
    assertTrue(shouldScan("com.miui.gallery", -1, own, false))
    assertTrue(shouldScan("org.telegram.messenger", ApplicationInfo.CATEGORY_SOCIAL, own, false))
    assertTrue(shouldScan("x.video", ApplicationInfo.CATEGORY_VIDEO, own, false))
    assertTrue(shouldScan("x.photos", ApplicationInfo.CATEGORY_IMAGE, own, false))
    assertFalse(shouldScan("com.miui.home", -1, own, false))
    assertFalse(shouldScan(own, ApplicationInfo.CATEGORY_SOCIAL, own, false))
    assertFalse(shouldScan("com.android.settings", -1, own, false))
    assertFalse(shouldScan("com.android.chrome", -1, own, overlayShowing = true))
}

@Test fun screenshotGap() {
    assertTrue(canShoot(now = 5_000, lastShot = 4_000, running = false))
    assertFalse(canShoot(now = 4_999, lastShot = 4_000, running = false))
    assertFalse(canShoot(now = 9_000, lastShot = 0, running = true))
}

@Test fun cropsFilterClampAndCap() {
    val w = 1080; val h = 2400
    // tiny icon dropped
    assertTrue(pickCrops(listOf(Box(0, 0, 40, 40), Box(0, 100, 500, 600)), w, h).none { it.width < 64 })
    // half off the bottom: 300 of 400 px on screen, kept and clamped
    assertEquals(listOf(Box(0, 2100, 400, 2400)), pickCrops(listOf(Box(0, 2100, 400, 2500)), w, h))
    // mostly off screen dropped (100 of 400 px visible) -> fallback, not this box
    assertFalse(Box(0, 2300, 400, 2400) in pickCrops(listOf(Box(0, 2300, 400, 2700)), w, h))
    // near-duplicate boxes collapse to one
    assertEquals(1, pickCrops(listOf(Box(0, 0, 500, 500), Box(2, 2, 500, 500)), w, h).size)
    // 40 images -> 12, largest first
    val many = (0 until 40).map { Box(0, it * 50, 100 + it, it * 50 + 100 + it) }
    val picked = pickCrops(many, w, h)
    assertEquals(12, picked.size)
    assertTrue(picked.zipWithNext().all { (a, b) -> a.area >= b.area })
    // zero/negative size ignored
    assertTrue(pickCrops(listOf(Box(10, 10, 10, 10), Box(50, 50, 0, 0)), w, h).let { it.size == 7 }) // fallback
}

@Test fun fallbackIsFullScreenPlusSixTiles() {
    val f = pickCrops(emptyList(), 1080, 2400)
    assertEquals(7, f.size)
    assertEquals(Box(0, 0, 1080, 2400), f.first())
    assertTrue(f.all { it.left >= 0 && it.top >= 0 && it.right <= 1080 && it.bottom <= 2400 })
    // neighbouring tiles overlap
    assertTrue(f[1].right > f[2].left)
}

@Test fun confirmSureBlocksAtOnce() =
    assertEquals(Verdict.BLOCK, Confirm().onScan("a", 0, listOf(s(), s(porn = .95f)), strict = false))

@Test fun confirmBorderlineNeedsSecondHit() {
    val c = Confirm()
    assertEquals(Verdict.RECHECK, c.onScan("a", 0, listOf(s(porn = .75f)), false))
    assertEquals(Verdict.BLOCK, c.onScan("a", 1_000, listOf(s(porn = .75f)), false))
}

@Test fun confirmResets() {
    val c = Confirm()
    c.onScan("a", 0, listOf(s(porn = .75f)), false)
    assertEquals(Verdict.CLEAR, c.onScan("a", 1_000, listOf(s()), false))           // clean scan resets
    assertEquals(Verdict.RECHECK, c.onScan("a", 2_000, listOf(s(porn = .75f)), false))
    assertEquals(Verdict.RECHECK, c.onScan("b", 2_500, listOf(s(porn = .75f)), false)) // app switch resets
    assertEquals(Verdict.RECHECK, c.onScan("b", 8_000, listOf(s(porn = .75f)), false)) // outside 5 s window
}

@Test fun confirmEmptyScanIsClear() = assertEquals(Verdict.CLEAR, Confirm().onScan("a", 0, emptyList(), false))
```

- [ ] **Step 2: Run, expect failure**

Run: `./gradlew testDebugUnitTest --tests 'com.example.blocker.ImageScanTest'`
Expected: compilation fails, `Unresolved reference: Scores`.

- [ ] **Step 3: Implement `ImageScan.kt`** with the Interfaces above. `pickCrops` algorithm:
  1. drop boxes with width or height ≤ 0,
  2. clamp to `[0, screenW] × [0, screenH]`; drop if clamped area < 50% of original area, or clamped width or height < `MIN_CROP_PX`,
  3. sort by area, descending; drop a box whose intersection with an already kept box is ≥ 80% of the smaller box's area,
  4. take the first `MAX_CROPS`,
  5. if nothing is left, return the fallback: `Box(0, 0, screenW, screenH)` then a 2-column × 3-row grid in row order, left to right, each tile 20% larger than `screenW/2 × screenH/3` and centred on its cell, clamped to the screen.

- [ ] **Step 4: Run, expect pass**

Run: `./gradlew testDebugUnitTest`
Expected: `BUILD SUCCESSFUL`, all `ImageScanTest` and `LogicTest` tests pass.

- [ ] **Step 5: Commit**

```bash
git add app/src/main/java/com/example/blocker/ImageScan.kt app/src/test/java/com/example/blocker/ImageScanTest.kt
git commit -m "Add pure rules for image scan: thresholds, crops, confirmation"
```

---

### Task 3: LiteRT dependency and `NsfwClassifier`

**Files:**
- Modify: `gradle/libs.versions.toml`, `app/build.gradle.kts`
- Create: `app/src/main/java/com/example/blocker/NsfwClassifier.kt`
- Test: `app/src/test/java/com/example/blocker/ImageScanTest.kt` (preprocessing only)

**Interfaces:**
- Consumes: `Scores`, `Scores.from`, `MODEL_INPUT` (Task 2); `assets/nsfw.tflite` (Task 1).
- Produces:
  - `fun toModelInput(argb: IntArray, out: FloatArray, offset: Int)`: pure. Writes R, G, B as `channel / 255f` for 224×224 pixels starting at `offset`.
  - `class NsfwClassifier(context: Context) : Closeable { fun classify(crops: List<Bitmap>): List<Scores> }`. Loads `nsfw.tflite` lazily via a memory-mapped `FileChannel` from `assets.openFd`, interpreter with 2 threads, CPU. Scales each crop to 224×224 with `Bitmap.createScaledBitmap(..., filter = true)`, recycles the scaled copy, runs one inference per crop. Not thread-safe: call only from the service's `worker`.

- [ ] **Step 1: Failing test**

```kotlin
@Test fun preprocessingIsRgbOver255() {
    val px = IntArray(MODEL_INPUT * MODEL_INPUT) { 0xFF336699.toInt() }
    val out = FloatArray(MODEL_INPUT * MODEL_INPUT * 3 + 2)
    toModelInput(px, out, offset = 2)
    assertEquals(0x33 / 255f, out[2], 1e-6f)
    assertEquals(0x66 / 255f, out[3], 1e-6f)
    assertEquals(0x99 / 255f, out[4], 1e-6f)
    assertEquals(0f, out[0], 0f) // before offset untouched
}
```

- [ ] **Step 2: Run, expect failure**

Run: `./gradlew testDebugUnitTest --tests 'com.example.blocker.ImageScanTest.preprocessingIsRgbOver255'`
Expected: `Unresolved reference: toModelInput`.

- [ ] **Step 3: Gradle.**
  - `libs.versions.toml`: add `litert = "<pinned>"` and `litert = { group = "com.google.ai.edge.litert", name = "litert", version.ref = "litert" }`. Add `litert-support` only if `NsfwClassifier` would otherwise need its own image-buffer code beyond `toModelInput`.
  - `app/build.gradle.kts`: `implementation(libs.litert)`; in `android {}` add `androidResources { noCompress += "tflite" }`; in `release {}` add `ndk { abiFilters += "arm64-v8a" }`.

- [ ] **Step 4: Implement `toModelInput` and `NsfwClassifier`** per the Interfaces.

- [ ] **Step 5: Run tests and both builds**

Run: `./gradlew testDebugUnitTest assembleDebug assembleRelease`
Expected: `BUILD SUCCESSFUL`. `unzip -l app/build/outputs/apk/release/*.apk | grep -E 'nsfw.tflite|lib/'` shows `assets/nsfw.tflite` and only `lib/arm64-v8a/`.

- [ ] **Step 6: Commit**

```bash
git add gradle/libs.versions.toml app/build.gradle.kts app/src/main/java/com/example/blocker/NsfwClassifier.kt app/src/test/java/com/example/blocker/ImageScanTest.kt
git commit -m "Add LiteRT and an on-device NSFW image classifier"
```

---

### Task 4: Settings: prefs, AppModel, SETTINGS rows

**Files:**
- Modify: `app/src/main/java/com/example/blocker/Logic.kt:341-346` (`weakens`), and add keys + readers next to the other `KEY_` constants
- Modify: `app/src/main/java/com/example/blocker/AppModel.kt` (state, reload, setter)
- Modify: `app/src/main/java/com/example/blocker/ui/screens/SettingsScreen.kt` (new card)
- Test: `app/src/test/java/com/example/blocker/LogicTest.kt`

**Interfaces:**
- Consumes: `imageScanSupported` (Task 2).
- Produces:
  - `const val KEY_IMAGE_SCAN = "imageScan"`, `const val KEY_IMAGE_SCAN_STRICT = "imageScanStrict"`
  - `fun Context.imageScanOn(): Boolean`, `fun Context.imageScanStrict(): Boolean` (both default false)
  - `weakens(KEY_IMAGE_SCAN | KEY_IMAGE_SCAN_STRICT, old, new)` is true when `old == 1L && new == 0L`
  - `AppModel.imageScan: Boolean`, `AppModel.imageScanStrict: Boolean` (Compose state, refreshed in `reload()`), `fun AppModel.setImageScan(key: String, on: Boolean)`: if `weakens(key, old, new)` and `!requireOpen()` return; else write the pref.

- [ ] **Step 1: Failing test**

```kotlin
@Test fun turningImageScanOffWeakens() {
    for (k in listOf(KEY_IMAGE_SCAN, KEY_IMAGE_SCAN_STRICT)) {
        assertTrue(weakens(k, 1, 0))
        assertFalse(weakens(k, 0, 1))
        assertFalse(weakens(k, 1, 1))
    }
}
```

- [ ] **Step 2: Run, expect failure**

Run: `./gradlew testDebugUnitTest --tests 'com.example.blocker.LogicTest.turningImageScanOffWeakens'`
Expected: `Unresolved reference: KEY_IMAGE_SCAN`.

- [ ] **Step 3: Implement** keys, readers, the `weakens` branch, and the `AppModel` state + setter.

- [ ] **Step 4: SETTINGS card.** Add a card titled `IMAGE SCAN` directly after the `ALERTS` card, shown only when `imageScanSupported(Build.VERSION.SDK_INT)`. Use the existing `ToggleRow`:
  - `ToggleRow("Image scan", "Blocks adult pictures on screen, even on sites that don't say what they are. Android 11+.", model.imageScan) { model.setImageScan(KEY_IMAGE_SCAN, it) }`
  - when `model.imageScan`: `ToggleRow("Strict", "Also block suggestive pictures.", model.imageScanStrict) { model.setImageScan(KEY_IMAGE_SCAN_STRICT, it) }`
  - `Hint("Turning these off needs an unlock.")`

- [ ] **Step 5: Run**

Run: `./gradlew testDebugUnitTest assembleDebug`
Expected: `BUILD SUCCESSFUL`.

- [ ] **Step 6: Commit**

```bash
git add app/src/main/java/com/example/blocker/Logic.kt app/src/main/java/com/example/blocker/AppModel.kt app/src/main/java/com/example/blocker/ui/screens/SettingsScreen.kt app/src/test/java/com/example/blocker/LogicTest.kt
git commit -m "Add image scan and strict toggles to Settings; turning off needs an unlock"
```

---

### Task 5: Scan loop in `BlockerService`

**Files:**
- Modify: `app/src/main/res/xml/accessibility_config.xml`
- Modify: `app/src/main/java/com/example/blocker/BlockerService.kt` (`onAccessibilityEvent` at :198, `onDestroy` at :187, overlay at :243-273, helper next to `collectText` at :293)

**Interfaces:**
- Consumes: everything in Task 2's Produces; `NsfwClassifier` (Task 3); `imageScanOn()`, `imageScanStrict()` (Task 4); existing `block()`, `worker`, `h`, `categories`, `appCategory`.
- Produces (private to the service): `scheduleScan(pkg: String, delayMs: Long)`, `runScan(pkg: String)`, `collectImageBoxes(n: AccessibilityNodeInfo, out: MutableList<Box>)`, field `scanPkg: String?` (foreground package being scanned), `var scanLabel: ((String) -> Unit)?` hook used by Task 6.

- [ ] **Step 1: Config.** In `accessibility_config.xml` add `typeViewScrolled` to `accessibilityEventTypes` and `android:canTakeScreenshot="true"`.

- [ ] **Step 2: Route events.** At the top of `onAccessibilityEvent`, after the own-package check: if `e.eventType == TYPE_VIEW_SCROLLED`, call the scan scheduler and `return`. Scroll events must not reach the existing `when` branches. For the other event types, call the scheduler and then fall through to the existing `when` unchanged.

- [ ] **Step 3: Scheduler** `scheduleScan(pkg, SCAN_DEBOUNCE_MS)`. Scans only when `imageScanSupported(Build.VERSION.SDK_INT)`, `imageScanOn()`, the screen is interactive (`PowerManager.isInteractive`), and `shouldScan(pkg, categories.getOrPut(pkg) { appCategory(pkg) }, packageName, overlayShowing = overlay != null)`. Otherwise it clears `scanPkg`, removes pending scan callbacks from `h`, and calls `Confirm.reset()`. Each call replaces the pending callback (debounce). After every finished scan, if `scanPkg` is still the same package, schedule the next scan at `RESCAN_MS`, or at `RECHECK_MS` after a `Verdict.RECHECK`.

- [ ] **Step 4: `runScan(pkg)`.**
  1. If `!canShoot(now, lastShot, running)`, reschedule after the remaining gap and return.
  2. Collect boxes from `rootInActiveWindow` with `collectImageBoxes`: nodes whose `className == "android.widget.Image"` or `"android.widget.ImageView"`, using `getBoundsInScreen`.
  3. `takeScreenshot(Display.DEFAULT_DISPLAY, worker, callback)`. On success: `Bitmap.wrapHardwareBuffer(...)`, copy to `ARGB_8888` software bitmap, close the `HardwareBuffer`, recycle the hardware bitmap. On failure: mark not running and return.
  4. On `worker`: `pickCrops(boxes, w, h)`, `Bitmap.createBitmap(screen, l, t, w, h)` per crop, `classifier.classify(crops)`, recycle the crops and the screen bitmap.
  5. Post to `h`: if `scanPkg != pkg`, discard the result. Otherwise `confirm.onScan(pkg, now, scores, imageScanStrict())`. `BLOCK` calls `block("Adult image", pkg, "Not this. Not now.", countsAsAttempt = true)` and resets `confirm`.
  6. Call `scanLabel?.invoke(...)` with the top crop's scores, crop count and elapsed ms (used by Task 6).

- [ ] **Step 5: Cleanup.** In `onDestroy`/`onUnbind`: remove scan callbacks, `classifier.close()` on `worker`.

- [ ] **Step 6: Build and run unit tests**

Run: `./gradlew testDebugUnitTest assembleDebug`
Expected: `BUILD SUCCESSFUL`.

- [ ] **Step 7: Device smoke test** (needs the person's phone; skip and report if not connected)

Run: `./gradlew installDebug`, turn on Accessibility for Blocker Dev, turn on Image scan, open Chrome on a news site and scroll.
Expected: no crash (`adb logcat -s AndroidRuntime` empty), the app's existing blocking of a block-listed site in Chrome still works.

- [ ] **Step 8: Commit**

```bash
git add app/src/main/res/xml/accessibility_config.xml app/src/main/java/com/example/blocker/BlockerService.kt
git commit -m "Scan on-screen images in browsers, social, video and gallery apps and block adult ones"
```

---

### Task 6: Debug score readout

**Files:**
- Modify: `app/src/main/java/com/example/blocker/BlockerService.kt`

**Interfaces:**
- Consumes: `scanLabel` hook (Task 5).

- [ ] **Step 1: Readout.** When `BuildConfig.DEBUG` and image scan is on, add a small `TYPE_ACCESSIBILITY_OVERLAY` `TextView` in the top-end corner with `FLAG_NOT_TOUCHABLE or FLAG_NOT_FOCUSABLE`, showing e.g. `porn .91 sexy .05 · 4 crops · 140 ms`. Remove it when the scan stops or the service is destroyed.

- [ ] **Step 2: Keep it out of the classification.** Add its screen bounds to an exclusion: in `runScan`, the readout's box is never a crop, and in the fallback full-screen crop and tiles its area is painted black before classifying.

- [ ] **Step 3: Build**

Run: `./gradlew assembleDebug assembleRelease`
Expected: `BUILD SUCCESSFUL`. Release never creates the readout (guarded by `BuildConfig.DEBUG`).

- [ ] **Step 4: Commit**

```bash
git add app/src/main/java/com/example/blocker/BlockerService.kt
git commit -m "Show live image scan scores in debug builds"
```

---

### Task 7: Chrome Incognito block

**Files:**
- Modify: `app/src/main/java/com/example/blocker/ImageScan.kt`, `BlockerService.kt` (Chrome branch at :202)
- Test: `ImageScanTest.kt`

**Interfaces:**
- Produces: `fun isIncognito(viewIds: Collection<String>, texts: String): Boolean`

- [ ] **Step 1: Find the marker on the person's phone.** With an Incognito tab open in Chrome: `adb shell uiautomator dump /sdcard/u.xml && adb pull /sdcard/u.xml`, then the same with a normal tab. Find a resource-id or text present only in Incognito (for example an Incognito badge in the toolbar). Record it as a constant in `ImageScan.kt` with a comment naming the Chrome version it was checked on.

- [ ] **Step 2: Failing test** using the recorded marker in one positive and one negative case (normal tab's ids/texts from the dump).

- [ ] **Step 3: Implement** `isIncognito`, and in the Chrome branch: if image scan is on and `isIncognito(...)`, `block("Incognito", CHROME, "Private tabs are off while image scan is on.", countsAsAttempt = true)`.

- [ ] **Step 4: Run**

Run: `./gradlew testDebugUnitTest assembleDebug`
Expected: `BUILD SUCCESSFUL`.

- [ ] **Step 5: Commit**

```bash
git add app/src/main/java/com/example/blocker/ImageScan.kt app/src/main/java/com/example/blocker/BlockerService.kt app/src/test/java/com/example/blocker/ImageScanTest.kt
git commit -m "Block Chrome Incognito while image scan is on"
```

---

### Task 8: Device check and tuning (with the person)

No new files unless tuning changes constants in `ImageScan.kt`.

- [ ] **Step 1:** `./gradlew installDebug`. The person turns on Image scan with the debug readout visible.
- [ ] **Step 2:** The person runs the spec's checklist and reports in plain words:
  1. News, Instagram, beach/gym photos, own gallery: no blocks at normal strictness.
  2. A page with an explicit picture and no adult text: blocked within about 1–2 s.
  3. Strict on: a suggestive poster gets blocked.
  4. Chrome Incognito: blocked.
  5. 30 minutes of mixed browsing: no heat, no stutter; Blocker's battery use in Android settings stays small.
  6. During an open unlock window, item 2 still blocks.
- [ ] **Step 3:** For each false block or miss, adjust only the constants (`ADULT_LINE`, `SURE_LINE`, `SEXY_LINE`, `RESCAN_MS`) and update the matching assertions in `ImageScanTest.kt`. Run `./gradlew testDebugUnitTest`, reinstall, re-check.
- [ ] **Step 4:** Install a release build on the phone and confirm one block happens (catches release-only packaging problems).
- [ ] **Step 5:** Update `README.md` with a short "Image scan" section (what it does, Android 11+, Incognito is blocked, turning off needs an unlock). Commit:

```bash
git add README.md app/src/main/java/com/example/blocker/ImageScan.kt app/src/test/java/com/example/blocker/ImageScanTest.kt
git commit -m "Tune image scan thresholds and document the feature"
```
