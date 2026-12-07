---
name: android-tv-launcher-architect
description: Principal Architect skill for HyperCosmic TV OS (Android TV / Google TV Launcher, OpenGL ES 2.0 3D Space Engine, Mali-G52 TBDR optimization, D-pad Focus/HWUI Glass UI, and safe ADB verification). Use whenever designing, auditing, or extending features in this repository.
---

# Android TV Launcher Architect — HyperCosmic TV OS

Read [`docs/AI_CONTEXT.md`](../../docs/AI_CONTEXT.md) and [`AGENTS.md`](../../AGENTS.md) alongside this skill before editing Java, GLSL, XML, or ADB scripts.

---

## 1. Visual & Architectural Standards (HyperOS / HarmonyOS Glass + 3D Space)

1. **Dual-Engine Layer Separation:**
   - Keep volumetric shaders, parallax starfields, shooting stars, the `120 s` inclined 3D spiral galaxy (`GALAXY_3D_FS`), and the NASA LROC 2K ephemeris Moon (`MOON_FS`) inside `SpaceOverlayView` (`TextureView` with `EGL14` + `Choreographer` off the UI thread).
   - Keep `MainActivity` cards, dock, HUD pills, and `LauncherSettingsActivity` in HWUI `RenderThread` drawables/views with zero blocking work on `MAIN`.
2. **GPU & `low_ram` Budget Guardrails (`SpaceRenderQuality`):**
   - Cap backing surfaces at `1080p` (`width <= 1920`) even on 4K HDMI outputs (`tv_ui`).
   - Keep heavy multi-octave nebula shaders (`MILKYWAY_FS`) cached in the `480×270` FBO (`MILKYWAY_FBO_W × MILKYWAY_FBO_H`) rather than re-evaluating per fragment every frame.
   - Maintain adaptive `vsyncDivisor`: `1` (`60 Hz`) for active meteors/flash, `2` (`~30 Hz`) for steady orbital drift, `3` (`~20 Hz`) in idle/screensaver mode.
   - Decode the 24 hourly solar Earth textures (`tierra_00..23.jpg`) into `Bitmap.Config.HARDWARE` (`Earth24HourWallpaper`) and release stale caches under `MemoryTrimPolicy`.
3. **Universal App Adaptation (`AppIconHelper` + `AppAdapter`):**
   - Never hardcode visual polish solely for curated streaming apps. Any installed or sideloaded app must look cohesive through `extractCleanMark()` + `styleFromHue()` translucent anodized gradients.
   - Keep D-pad focus jumps snappy (`updateFocusVisualsFast`): adjust `#focusLed` alpha and scale/translation without calling `setBackground()`, `requestLayout()`, or `invalidateOutline()`.
   - Keep icon prewarming in `PREWARM_POOL` (single thread) separated from visible icon requests (`ICON_POOL`, 2 threads).
   - Keep `#focusLed` settle (`140 ms`) and diagonal specular shimmer (`compensateShimmerDurationMs` targeting `540 ms`) on `RenderThread`; never reintroduce infinite 60 Hz `ValueAnimator` loops on UI overlays.

---

## 2. D-Pad, Volume & Firmware Compatibility Checklist

- **Settings Return Consistency:** `LauncherSettingsActivity` changes increment `Config.SETTINGS_REVISION_KEY`; `MainActivity.onResume()` checks `Config.settingsChanged()` so returning Home rebuilds cleanly without half-clipped card states.
- **Volume Hold-Repeat vs `HomeKeyService`:** Know that `flagRequestFilterKeyEvents` (`"key_filter": true` in `config.json`) can disable hardware hold-repeat on `VOL+` / `VOL-` on some Xiaomi/TCL Android TV firmwares. Document or default `key_filter` responsibly (`false` if continuous hardware volume hold is required when `HomeKeyService` is active) and support `AudioManager.STREAM_MUSIC` fallback in `VolumeKeys`.
- **Safe ADB Lifecycle:** Never `pm uninstall`, never disable critical system/input packages (`AGENTS.md`), and verify Home activity resolution (`cmd package resolve-activity`) after every install.

---

## 3. Mandatory Verification Gate Before Completing Changes

Run and report real observed outputs after your final edit:

1. **Repo Invariants:** `python tools/gen_tables.py --check` and `python -m unittest discover -s tests`
2. **Android Build & Tests:** `cd launcher && .\gradlew.bat testReleaseUnitTest lintRelease assembleRelease` (or `./gradlew`)
3. **Optional Live TV Verification (only when a user TV is connected over ADB):** Capture Home, App Library, and Settings screens cleanly without modifying user-only configs inside the public repo.
