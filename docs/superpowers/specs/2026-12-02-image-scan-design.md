# Image scan (on-device adult image detection) — design

Date: 2026-12-02

## Intent

Blocker already stops adult content by name: the CleanBrowsing DNS filter, `ADULT_KEYWORDS` and the website block list. That misses the case the person cares about here: a page or app that never says anything adult but shows an adult picture. Example: a movie-download site whose poster thumbnails are explicit. Keyword and DNS checks see a clean domain and clean text.

Image scan looks at what is actually on screen. It finds each picture, classifies it with a small model on the phone, and blocks with the existing stamp overlay when a picture is adult. The person is building this for their own self-control on their own phone. They are not a Kotlin developer, so the feature must work with as few knobs as possible and be easy to tune from plain-language feedback ("it blocked a beach photo").

## Goals

- Detect explicit images on screen in browsers and social/video/image apps, even when no text on the page is adult.
- Block within about 1 second of the image appearing, using the existing `block()` path (go Home, show the overlay, count the attempt).
- Work fully on the phone: no network, no screenshots saved to disk.
- One on/off switch and one strictness choice in SETTINGS. Off by default.
- A debug-build-only score readout so thresholds can be tuned on the person's own phone.

## Non-goals

- Blurring or covering individual images while keeping the page usable (possible later; needs scroll tracking).
- Collecting or uploading misclassified images, or fine-tuning a model (possible later, opt-in, local only).
- Android 10 (API 29) support. `takeScreenshot()` needs API 30. On API 29 the setting is hidden.
- Scanning every app. Launchers, keyboards, Settings, Blocker itself and apps outside the scanned set are never scanned.
- Perfect accuracy. Some misses and some false blocks are expected; the strictness setting is the main control.

## Anti-goals

- Noticeable battery drain or phone stutter while browsing. If scanning costs more than a few percent of battery per hour of browsing, it has failed even if it detects correctly.
- Any screenshot or crop leaving memory: no files, no logs with image data, no network.
- False blocks on ordinary content (news, family photos, gym and beach photos at normal strictness) frequent enough that the person turns the feature off.
- A new permission prompt or a new setup step. It must ride on the Accessibility permission the person already granted.

## Constraints

- Kotlin + Jetpack Compose. minSdk 29, targetSdk 34, compileSdk 36. AGP 9.1.1, Kotlin 2.2.10. Dependencies are declared in `gradle/libs.versions.toml`.
- Release builds are **not** minified: R8 was turned off in commit 980bf09 because it broke the AppModel prefs listener. The release APK is about 18.6 MB. This feature assumes R8 stays off. Re-enabling R8 is a separate task; if it happens later, it must add LiteRT keep rules.
- All detection lives in `BlockerService` (the AccessibilityService). Its config is `res/xml/accessibility_config.xml`. Heavy work must stay off the main thread (the service already owns a single-thread `worker` executor and a main-thread `Handler h`).
- State is in `SharedPreferences` via `prefs()`. `AppModel` reloads on prefs changes, so a new key shows up in SETTINGS automatically once wired.
- `block()` has a 1-second debounce and goes Home before showing the overlay. Starting activities from the background is unreliable on HyperOS/MIUI, which is why the overlay is a `TYPE_ACCESSIBILITY_OVERLAY` window.
- The person tests on a Xiaomi/HyperOS phone with `installDebug` ("Blocker Dev", package `com.example.blocker.dev`).

## Approaches considered

### Getting the pixels

- **A. `AccessibilityService.takeScreenshot()` (chosen).** API 30+. Needs only `android:canTakeScreenshot="true"` in the service config: no new prompt, no notification. Android rate-limits it to roughly one call per 333 ms. Secure windows (`FLAG_SECURE`, e.g. Chrome Incognito) come back black.
- **B. MediaProjection.** Works on API 29, but asks for consent each session and shows a persistent cast indicator. Breaks the "no new prompt" anti-goal. Dropped.

### What to classify

- **A. Each on-screen image separately (chosen).** Walk the accessibility tree for image nodes (Chrome/WebView expose `<img>` as `android.widget.Image` with screen bounds), crop each from the screenshot, classify each. Catches small posters in a busy page. Cost grows with the number of images.
- **B. Whole screenshot once.** Cheapest, but a 150 px poster shrinks to almost nothing at 224×224 and is missed. That is exactly the case the person described. Kept only as part of the fallback.
- **Fallback:** when the tree has no usable image nodes (canvas-drawn apps, some social apps), classify the whole screen plus a grid of overlapping tiles.

### Model

- **A. GantMan `nsfw_model`, MobileNetV2, 224×224, converted to TFLite (chosen).** MIT license. Five classes: `drawings`, `hentai`, `neutral`, `porn`, `sexy`. The separate `sexy` class gives a strictness dial for suggestive posters. About 3–4 MB after int8 quantization (about 9 MB as float16 if int8 hurts accuracy). Same model family as `nsfwjs`.
- **B. Yahoo `open_nsfw`.** BSD-2. One 0–1 score, no suggestive/explicit split, original in Caffe. Fallback if A cannot be converted cleanly.
- **C. NudeNet detector or ViT classifiers.** Better on partial nudity / higher accuracy, but 100–300 ms per image (NudeNet, ONNX runtime) or far too large for per-crop use on a phone (ViT, ~86M params). Dropped for v1.

The person asked which model to use and accepted the recommendation (A).

## Design

### 1. Model asset and runtime

- Convert the model with a script committed at `tools/nsfw/convert.py`, with pinned Python package versions in `tools/nsfw/requirements.txt` and a short `tools/nsfw/README.md`. The script prints the SHA-256 of the output.
- Validation (the person chose this): the script runs the original and the converted model on neutral, non-explicit images only (public sample photos, plus random-noise inputs) and fails if any class score differs by more than 0.05. No explicit test images are used or committed. The real accuracy check is on the phone with the debug readout.
- Because the conversion can't be checked on explicit images, use **float16** (about 9 MB), not int8. float16 changes scores far less than int8, so it is the safer choice without explicit test data. (Claude's call.)
- Output: `app/src/main/assets/nsfw.tflite`, committed. Record the source model URL, its version/commit and license in `tools/nsfw/README.md`.
- Runtime: LiteRT (`com.google.ai.edge.litert:litert`, plus `litert-support` only if it saves real code). Add to `libs.versions.toml`. Use 2 CPU threads. GPU delegate is the builder's call after measuring; skip it if it is unreliable on the test phone.
- Asset must not be compressed (`androidResources { noCompress += "tflite" }`) so it can be memory-mapped.
- R8 is off, so no keep rules are needed now. Still confirm a release build runs a classification on the phone.
- APK size: restrict release to `arm64-v8a` with `ndk { abiFilters }` in the release build type, so LiteRT's native library ships once instead of four times. Debug keeps all ABIs for emulators.

### 2. `NsfwClassifier.kt` (new)

- Loads the model once, lazily, on the `worker` thread. Closed in `onDestroy`.
- `classify(crops: List<Bitmap>): List<Scores>` where `Scores` has the five class probabilities.
- Preprocessing must match the source model exactly (RGB, 224×224, values scaled to 0..1 for GantMan). Verified on device with the debug readout against the Python script's scores for the same image.
- No Android screen logic in this file.

### 3. Decision logic (pure, in `Logic.kt`)

Pure functions so they get JUnit tests in `LogicTest.kt`:

- `isAdult(s: Scores, strict: Boolean): Boolean`
  - Always: `porn + hentai >= 0.70`.
  - Strict only: also `sexy >= 0.85`.
  - Starting values; tuned on device. Keep them as named constants in one place.
- `Confirm` state, two tiers:
  - **Sure hit** (`porn + hentai >= 0.90`): block on that single scan.
  - **Borderline hit** (adult by `isAdult` but below the sure line): schedule a follow-up scan 1 s later. Block if that scan is also adult in the same app within 5 s.
  - A clean scan or an app switch resets it.
  - Result: sure hits block in about 0.5–1 s, borderline ones in about 1.5–2 s, and confirmation never depends on the periodic rescan.
- `shouldScan(pkg, ...)`: true for the scanned set (below), false for Blocker itself, launchers, keyboards, `com.android.settings`, system UI.
- `pickCrops(rects, screenW, screenH)`: drops rects smaller than 64 px on either side or less than 50% on screen, clamps to the screen, de-duplicates heavy overlaps, caps at 12 crops (largest first). If none survive, returns the fallback set: the full screen plus a 2×3 grid of tiles with about 20% overlap.

### 4. Which apps get scanned

- Known browsers: Chrome, Firefox, Samsung Internet, Brave, Edge, Opera, DuckDuckGo, Mi Browser. Package list as a constant in `Logic.kt`.
- Any installed app whose `ApplicationInfo.category` is `CATEGORY_SOCIAL`, `CATEGORY_VIDEO` or `CATEGORY_IMAGE` (Telegram, Reddit, X, Instagram, gallery apps). The service already caches categories in `categories`.
- Gallery apps are in on purpose (the person decided): they catch downloaded adult images. The person's own photos are the likeliest false blocks; if that happens, the fix is tuning thresholds, not dropping galleries. Also add the phone's gallery package explicitly (e.g. `com.miui.gallery`, `com.google.android.apps.photos`) in case its category isn't set.

### 5. Scan loop (in `BlockerService`)

- Config: add `android:canTakeScreenshot="true"` and `typeViewScrolled` to `accessibility_config.xml`. Existing behaviour for other event types must not change.
- Trigger: in `onAccessibilityEvent`, when image scan is on, API ≥ 30, the event's package passes `shouldScan`, the screen is on, and the block overlay is not showing:
  - On `TYPE_WINDOW_STATE_CHANGED`, `TYPE_WINDOW_CONTENT_CHANGED` or `TYPE_VIEW_SCROLLED`, (re)schedule one scan 300 ms later on `h` (debounce: scroll bursts produce one scan when scrolling stops).
  - While the foreground app stays in the scanned set, also rescan every 2 s, to catch video and content that changes without events. Stop when the app leaves the set or the screen turns off. This loop is only for video; dropping it later for battery must not break blocking of still images.
  - Scroll events must only feed the scan scheduler. They must not reach the existing sealed-app, Chrome-URL or Settings branches of `onAccessibilityEvent`.
- Never start a scan while one is running, and keep at least 1 s between screenshots.
- Scan steps:
  1. Collect image node bounds from `rootInActiveWindow` (new helper beside `collectText`). Recycle nothing manually beyond what the existing code does.
  2. `takeScreenshot(Display.DEFAULT_DISPLAY, worker, callback)`. Convert the `HardwareBuffer` to a software `Bitmap`, then close the buffer.
  3. `pickCrops`, crop, scale each to 224×224, `classify` on `worker`.
  4. Recycle all bitmaps immediately.
  5. Update `Confirm`. On the second hit, post to `h`: `block("Adult image", pkg, "<voice line>", countsAsAttempt = true)`.
- Errors from `takeScreenshot` (rate limit, internal error) skip that scan silently.

### 6. Secure windows / Incognito

- Chrome Incognito sets `FLAG_SECURE`, so screenshots of it are black and the scan sees nothing. While image scan is on, block Chrome Incognito tabs outright with the existing `block()` and a line like "Private tabs are off while image scan is on."
- Detection method is the builder's call, verified on the person's phone (e.g. an Incognito indicator node or text in Chrome's toolbar). Other browsers' private modes: same treatment only where reliable detection is found; otherwise noted as a known gap.

### 7. Unlock and turning it off

- Image scan stays on during an unlock window, like the DNS filter. Unlock is for time-wasting apps, not adult content. (Claude's call; see below.)
- Turning image scan **off**, or turning Strict **off**, follows the same rule as other weakening changes (`weakens()` in `Logic.kt`): allowed only while the unlock phase is OPEN, otherwise the toggle explains that an unlock is needed. Turning either **on** is always allowed. (Claude's call.)

### 8. Settings UI

- SETTINGS gets a new "Image scan" row with the existing `StampToggle` (`ToggleRow` pattern): "Blocks adult pictures on screen, even on sites that don't say what they are. Android 11+." Hidden on API 29.
- Below it, when on: "Strict" toggle, "Also block suggestive pictures."
- Keys in `prefs()`: `imageScan` (Boolean, default false), `imageScanStrict` (Boolean, default false). Exposed through `AppModel` like the existing alert toggles.

### 9. Debug readout (debug builds only)

- When `BuildConfig.DEBUG` and image scan is on, a small `TYPE_ACCESSIBILITY_OVERLAY` label in a screen corner shows the top crop's scores and the scan time in ms, e.g. `porn .91 sexy .05 · 4 crops · 140 ms`. Not touchable (`FLAG_NOT_TOUCHABLE`), never shown in release.
- The label must be excluded from what is classified. Hide it during the screenshot, or crop it out.

### 10. Testing

- JUnit in `LogicTest.kt`: `isAdult` thresholds (normal and strict), `Confirm` (two hits needed, reset on clean scan, reset on app switch, 5 s window), `pickCrops` (small-rect filter, clamping, overlap de-dup, cap of 12, fallback grid), `shouldScan`.
- `./gradlew assembleDebug test` must pass.
- `./gradlew assembleRelease` must succeed. A release build on the phone must classify.
- On-device checklist the person runs (debug build), reporting in plain words:
  1. Normal browsing: news, Instagram, beach/gym photos. No blocks at normal strictness.
  2. A page with an explicit picture and no adult text: blocked within about 1 s.
  3. Strict on: a suggestive poster gets blocked.
  4. Chrome Incognito: blocked.
  5. 30 minutes of mixed browsing: phone does not get warm or stutter. Battery use for Blocker in Android settings stays small.

## Calls Claude made (please check)

1. Image scan keeps running during an unlock window.
2. Turning image scan off needs the unlock to be open. Turning it on is always allowed.
3. Block action is the same as for blocked apps: go Home, show the overlay, count an attempt.
4. Scanned apps: known browsers plus social, video and image-category apps. (Gallery included: the person confirmed.)
5. Periodic rescan every 2 s inside scanned apps, to catch video. Costs some battery; can be dropped if battery suffers.
6. Release APK ships `arm64-v8a` only, to keep size down. Very old 32-bit-only phones would not run it.
7. The debug score readout exists only in debug builds.
8. Two-tier confirmation: very sure scores block at once, borderline scores get one quick re-check.
9. R8 stays off for this feature.
10. float16 model instead of int8, since the conversion check uses no explicit images.

## Left to the builder

- LiteRT versions and whether `litert-support` is worth adding.
- GPU delegate or CPU only, after measuring on the phone.
- Exact Incognito detection.
- Wording of the block voice line and settings text, in the app's existing tone.
