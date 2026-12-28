# Auto Clicker Pro v1.3.0 (Android)

Floating neon auto clicker built with an `AccessibilityService` (`dispatchGesture`) — no root needed.

## What's new in v1.3.0

- **Real time units:** nanoseconds (ns), microseconds (µs), milliseconds (ms), seconds (s), minutes (min), hours (h), days (d), weeks (wk), picoseconds (ps) and femtoseconds (fs). Values are stored and scheduled in nanoseconds with true conversion — never rounded to milliseconds just to run.
- **Verified high-speed timing:** CPS above **300** and **ns / ps / fs** units require advanced verification (auto-detected on advanced phones, otherwise a one-time manual confirmation). The live HUD and app show **Target vs Real measured CPS** using `elapsedRealtimeNanos`.
- **Quick timing popup:** tap the HUD in the overlay, the green CPS value / interval info in the app, or **⋯ More → ⏱ Quick timing…** to adjust timing quickly.
- **Multi-button targets:** add multiple buttons, each with its own position, CPS and **Tap / Scroll ↑ ↓ ← →** action. Buttons run **one-at-a-time** in the floating overlay.
  - Presets: **1×100**, **1×500**, **5×100 each**, **5×500 each**, global-CPS tap/scroll, and custom count/CPS/action — with live total-CPS preview.
  - Tap numbered markers in the overlay (or rows in the app) to edit CPS, action or delete; drag markers to reposition.
  - Floating menu has **＋ Add** (adds one button at the global CPS) and a separate right-side **＋** button for quick presets/actions/custom editor.
- **Rotation-safe overlays:** on rotation, overlay positions, markers, panel and popup are rescaled and rebuilt without duplicates, losses or off-screen targets.
- **Profile & customization:** local profile name, emoji or gallery-photo avatar, custom app display name, icon presets (Neon Crosshair, Neon Bolt, Pulse Ring, Target Pro — switches the real launcher icon via activity aliases) and a pinned custom shortcut with your chosen name/icon where the launcher supports it.
- **Report a Bug:** describe the issue; the app collects device, display, timing, targets and recent-event log info, copies it to the clipboard, or opens a pre-filled GitHub issue (nothing is sent until you submit).
- **Credits:** tappable **TikTok @eduardoferraz903**, **Made with AndroidCode**, AndroidCode GitHub project and this project's GitHub — shown in the app and floating menu.
- **Close UI + remembered reopen method:** tap **✕ Close UI**; choose floating bubble, volume button, notification or shake. The choice is remembered and the UI can be restored at any time.
- **25+ improvements:** refreshed neon visuals and icons, clearer labels, quicker scheduler with batching/backlog protection, per-target HUD, safer v1.2.x settings/preset migration, richer target editor, improved quick settings, better help text, richer logs and more.

All v1.2.1 features remain: 1–9,000+ CPS across 10 modes (Single Tap, Multi-Button Targets, Swipe straight/curved, Draw Path, Hold, Burst, Pinch/Zoom, Auto-Scroll, Geometric Shape, Record & Replay Macro), presets save/load/rename/delete/export/import, pixel color trigger, volume shortcuts, auto-stop cycles/timer, low-battery stop, overlay Ghost/HUD/opacity/size/side, recorders and update checker.

## Build the APK in the cloud (GitHub Actions)

1. Create a GitHub account (free) and a repository (for example `AutoClicker`).
2. Upload the contents of this `AutoClicker` folder into the repo root (must contain `settings.gradle`, `app/`, `.github/`).
3. The workflow **Build Signed Release APK** runs on push or manually via **Actions → Build Signed Release APK → Run workflow**. It builds `app-release.apk`, signs it with `.github/signing/autoclicker.keystore` and publishes **AutoClicker.apk** to the GitHub release for the current version tag.
4. Download `AutoClicker.apk` from **Releases**, then install it on the phone (allow "Install unknown apps" when asked).

Toolchain: AGP 8.5.2, Gradle 8.7, JDK 17, Kotlin 2.0.21, compileSdk/targetSdk 34, minSdk 26. No AndroidX/Material dependencies.

## Use the app

1. Open **Auto Clicker** → **Enable accessibility service** → enable **Auto Clicker** in Settings → Accessibility.
   - Android 13+ sideloaded builds may need Settings → Apps → Auto Clicker → ⋮ → **Allow restricted settings** first.
2. Set **Interval & CPS** with real units (or quick-timing chips). Above 300 CPS or with ns/ps/fs units, confirm **Advanced verification**. Watch **Target vs Real CPS** in the Advanced card or HUD.
3. Add **Multi-Button Targets** with the preset buttons (1×100, 1×500, 5×100, 5×500) or **＋ Add custom button**; edit each row to set its CPS/action.
4. Choose a mode (10 available), timing/limits, humanization, pixel trigger, etc., then **Save settings**.
5. Use the floating overlay:
   - Drag the red/cyan crosshair to the target; drag numbered markers to reposition them; tap a marker to edit CPS/action/delete.
   - Vertical neon menu (right by default): **▶ Start / ■ Stop**, **＋ Add**, right-side **＋** presets, **⇄ Move**, **－ Remove** (long-press clears all), **⚙ Settings**, **⋯ More**, **✕ Close UI**.
   - **⋯ More** includes quick timing, multi-button presets, Ghost/HUD toggles, reset panel, center target and clear targets.
   - **✕ Close UI** asks how to restore the UI: floating **AC** bubble, volume button, notification, or shake. The choice is remembered.
6. **Profile & Customization:** edit profile name, choose emoji or gallery avatar, save a custom display name, switch launcher icons with **Apply icon**, and **Pin custom shortcut**.
7. **Report a Bug:** type details, then **Copy report + device info** or **Open GitHub issue**.
8. Tap any **credits** line (TikTok, Made with AndroidCode, AndroidCode GitHub, project GitHub) to open the link.

## Project layout

- `app/src/main/java/com/example/autoclicker/Config.kt` — real units, targets, presets, advanced verification, migration
- `app/src/main/java/com/example/autoclicker/AutoClickService.kt` — overlays, targets, nanosecond scheduler, HUD, close/reopen
- `app/src/main/java/com/example/autoclicker/MainActivity.kt` — settings, quick timing, targets, profile, bug report, credits
- `app/src/main/java/com/example/autoclicker/Extras.kt` — profile, icons, pinned shortcut, logs, bug report, reopen receiver
- `app/src/main/java/com/example/autoclicker/OverlayViews.kt` — crosshair, recorders, neon styling
- `app/src/main/res/layout/activity_main.xml` — settings screen
- `app/src/main/res/xml/accessibility_service_config.xml` — gesture and key-event capability
- `.github/workflows/build.yml` — builds, signs and publishes `AutoClicker.apk`
