# Auto Clicker (Android)

Floating auto clicker with three modes, built with an `AccessibilityService` (`dispatchGesture`) — no root needed.

## Features

- **Interval units:** microseconds, milliseconds, seconds, minutes, hours, days, weeks
  - Android's accessibility API can't truly tap faster than **~20 ms**; smaller values are raised to that minimum (µs values simply run at max speed).
  - Long intervals (hours/days/weeks) keep running while the screen is on; Doze/sleep pauses them.
- **Tap mode (multi-tap):** save several points with **＋** (numbered markers appear), and it taps them in order 1 → 2 → 3 → 1 … Drag any marker to adjust. With no points it taps the crosshair itself.
- **Scroll mode:** repeats a swipe at the crosshair (up or down, ~300 dp).
- **Shape mode:** traces a circle, square, triangle or star around the crosshair (size/radius in px).
- **Random jitter ±% (0–50):** human-like random variation on every interval.
- **Auto-stop after N cycles:** stop automatically after N taps/swipes/shapes (0 = never).
- **Look & feel:** textured gradient background with dot grid + glow, gradient buttons, glowing crosshair with double ring and center dot, vertical neon floating menu, haptic feedback.
- **Vertical floating menu (docked right by default):** **▶ Start / ■ Stop**, **＋ Add**, **⇄ Move**, **－ Remove**, **⚙ Settings**, **⋯ More**. Tap **⇄ Move** to switch Left/Right, or drag the **Move** button or **⋮⋮** grip to reposition the menu; release to snap it to the nearest side. While running, crosshair/markers become touch-through so gestures land on the app underneath.
- **More tools & fixes:** dock Left/Right, quick mode cycle, Add + mode cycle, Ghost/HUD toggles, reset panel to top-right, center target, and clear all targets.
- Settings and points are saved between sessions.

## Build the APK in the cloud (GitHub Actions)

1. Create a GitHub account (free) and a new repository, e.g. `autoclicker`.
2. Upload the contents of this `AutoClicker` folder into the repo root (must contain `settings.gradle`, `app/`, `.github/`).
   - On a PC: drag the files into the repo page, commit.
   - On a phone only: open the repo in Chrome → [github.dev](https://github.dev) or GitHub Codespaces to paste files, or install Termux and push with git.
3. The workflow **Build Debug APK** runs on push; you can also run it manually in **Actions → Build Debug APK → Run workflow**.
4. Open the finished run → download artifact **AutoClicker-debug-apk** (zip) → extract `app-debug.apk`.
5. Install the APK on the phone (allow "Install unknown apps" when asked).

Toolchain: AGP 8.5.2, Gradle 8.7, JDK 17, Kotlin 2.0.21, compileSdk 34, minSdk 26.

## Use the app

1. Open **Auto Clicker** → **Enable accessibility service**.
2. Settings → Accessibility → Downloaded apps → enable **Auto Clicker**.
   - Android 13+ may grey out the toggle with "Restricted setting" for sideloaded APKs: Settings → Apps → **Auto Clicker** → ⋮ → **Allow restricted settings**, then try again.
3. Pick interval value + unit, mode (Tap / Scroll / Shape), and tap **Save settings**.
4. The vertical neon menu appears on the right side with the floating red crosshair and HUD:
   - Drag the crosshair onto the target.
   - Tap **＋ Add** to add 3 smart multi-point targets; drag numbered markers to fix them; **－ Remove** removes the last target (long-press to clear all).
   - Tap **⇄ Move** to dock the menu on the left or right. Drag the **⇄ Move** button or the **⋮⋮** grip anywhere, then release to snap to the nearest side.
   - Tap **⚙ Settings** for menu side, UI size, opacity, Ghost mode, HUD, and quick mode/add-mode cycling.
   - Tap **⋯ More** for extra tools: dock Left/Right, quick mode/add mode, Ghost/HUD toggles, reset panel to top-right, center target, and clear all targets.
   - Tap **▶ Start** to start (turns red **■ Stop**), tap **■ Stop** to stop.
5. In Scroll mode choose swipe direction; in Shape mode choose shape and radius.

## Project layout

- `app/src/main/java/com/example/autoclicker/MainActivity.kt` — settings UI and accessibility status
- `app/src/main/java/com/example/autoclicker/AutoClickService.kt` — overlays, markers, click/scroll/shape engine
- `app/src/main/res/layout/activity_main.xml` — settings screen
- `app/src/main/res/xml/accessibility_service_config.xml` — gesture capability
- `.github/workflows/build.yml` — builds and uploads the debug APK
