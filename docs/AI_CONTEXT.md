# AI Context — HyperCosmic TV OS (`hypercosmic-tv-launcher`)

Concise architectural onboarding brief for any coding assistant (`Antigravity`, `Claude Code`, `Codex`, `Gemini CLI`, `Cursor`) working in this repository.

---

## 1. Repository Map

| Path | Responsibility |
|---|---|
| [`launcher/`](../launcher) | Android TV launcher (`com.gathin.tvhome`, minSdk 26 / targetSdk 34, Java + Gradle, zero heavy game-engine deps). |
| [`tools/`](../tools) | Pure-Python ADB client (`tv.py`), safe debloat scripts (`disable.sh` / `disable.ps1`), rollback (`restore.sh` / `restore.ps1`), Earth 24h uploader (`push_earth_24h.*`), theme pusher (`theme.*`), telemetry (`bench.py`, `trace.py`, `flamechart.py`, `screendiff.py`). |
| [`prompts/`](../prompts/README.md) | Ready-to-paste setup, customization, and expert launcher prompts. |
| [`skills/`](../skills/android-tv-launcher-architect/SKILL.md) | Reusable agent skill encoding Android TV / Mali-G52 OpenGL ES 2.0 / D-pad rules. |
| [`themes/`](../themes) & [`wallpapers/`](../wallpapers) | Runtime `config.json` visual presets and bundled backdrop assets (incl. 24h Earth & NASA LROC 2K Moon assets). |
| [`examples/`](../examples) | Brand-verified reversible ADB package debloat lists (`pm disable-user --user 0`). |
| [`tests/`](../tests) | Python CI suite validating docs reachability, `AGENTS.md` safety invariants, `config.xml` keys, and ADB tooling. |
| [`docs/`](../docs/HYPERCOSMIC_TV_OS.md) | Deep architecture walkthrough, Arduino AI voice bridge idea, and device troubleshooting notes. |

---

## 2. Core Java Classes (`launcher/app/src/main/java/com/gathin/tvhome/`)

### Home, Navigation & Universal App Adaptation
- **`MainActivity.java`**: Entry launcher (`CATEGORY_HOME`). Coordinates dock + grid, focus restoration across `onResume()` / `LauncherSettingsActivity`, HUD status pill, `Earth24HourWallpaper`, and `SpaceOverlayView`.
- **`AppAdapter.java`**: Horizontal dock / grid adapter. Uses `updateFocusVisualsFast` on D-pad focus moves—updates `#focusLed` alpha and hardware-backed card scale/elevation **without** calling `setBackground()`, `requestLayout()`, or `invalidateOutline()`.
- **`AppIconHelper.java`**: Universal app-branding engine. Runs background icon work on `ICON_POOL` (2 threads) and prewarming on a separate `PREWARM_POOL` (single thread) so visible dock cards never wait on hidden library icons. `extractCleanMark()` trims opaque uniform plates/borders and `styleFromHue()` synthesizes translucent metallic gradients for **any** installed Android app (even unbranded/sideloaded APKs). `compensateShimmerDurationMs()` targets `540 ms` real duration adjusted for TV animator duration scale, and `startFocusBreathing()` settles `#focusLed` alpha in `140 ms` on RenderThread (no infinite 60 Hz `ValueAnimator`).
- **`AppLibraryDialog.java`**: Horizontal D-pad app library dialog with hardware-rendered glass chrome and dynamic app drawer management.
- **`LauncherSettingsActivity.java` / `HomeSettingsActivity.java`**: HyperOS / HarmonyOS-inspired translucent settings UI backed by `Config.java` (`SETTINGS_REVISION_KEY` triggers deterministic refresh on Home resume).
- **`Config.java` + `res/values/config.xml`**: Universal launcher defaults (`dock_apps`, `fill_dock`, `rows_below_dock`, `dock_opacity`, `home_guard`, `key_filter`, etc.) overridable at runtime without recompiling via `/sdcard/Android/data/com.gathin.tvhome/files/config.json`.

### Real-Time OpenGL ES 2.0 3D Space Engine
- **`SpaceOverlayView.java`**: Dedicated off-UI-thread `TextureView` (`EGL14` + `Choreographer` VSync), decoupled from HWUI `RenderThread`:
  - `MILKYWAY_FS`: Volumetric Milky Way nebula rendered once/cached into a `480×270` offscreen FBO (`MILKYWAY_FBO_W × MILKYWAY_FBO_H`) and blitted at zero fragment cost per frame.
  - `GALAXY_3D_FS`: Real-time inclined 3D spiral galaxy traversing upper deep space on a `120_000 ms` cycle.
  - `MOON_FS` + **`SpaceAstronomy.java`** + **`MoonCycle.java`**: NASA LROC 2K relief-mapped 3D Moon with Lommel-Seeliger regolith shading, libration, lunar eclipses, and timezone-derived observer coordinates (`defaultLatitudeForTimezone` / `defaultLongitudeForTimezone`) + optional city override.
  - Spectral `GL_POINTS` starfield (`1,600` stars on `low_ram` / `1,850` on normal displays) + shooting stars.
- **`SpaceRenderQuality.java`**: Caps surface resolution at `1080p` (`<= 1920`) and selects adaptive `vsyncDivisor`: `1` (60 Hz) during active meteors, `2` (~30 Hz) during steady drift, `3` (~20 Hz) in idle/screensaver mode.
- **`Earth24HourWallpaper.java`**: Maps local hour `00..23` to `tierra_00.jpg..tierra_23.jpg` decoded directly into `Bitmap.Config.HARDWARE` VRAM with memory trim protection (`MemoryTrimPolicy.java`).

### Remote Keys, Accessibility & Clock/Weather
- **`HomeKeyService.java`** + **`GlassContextMenu.java`**: Optional AccessibilityService listening for `KEYCODE_ALL_APPS`, Red/Green/Yellow/Blue remote shortcuts (`F1–F4` and Linux evdev scancodes `398–401`), and clean Home interception.
- **`VolumeKeys.java`**: Dispatches `AudioManager.STREAM_MUSIC` volume adjustments when software volume routing is active. **Important firmware note:** `flagRequestFilterKeyEvents` (`key_filter=true` in `config.json`) can block Android firmware hardware hold-repeat on `VOL+` / `VOL-` on some Xiaomi/TCL builds; set `"key_filter": false` or disable `HomeKeyService` when native Home works directly.
- **`WeatherLocation.java` + `PuertoMonttWeather.java`**: Optional manually searched city weather via Open-Meteo (zero GPS/location permissions).

---

## 3. Non-Negotiable Engineering & TV Safety Rules

1. **Follow [`AGENTS.md`](../AGENTS.md) strictly:**
   - Never run `pm uninstall`; only `pm disable-user --user 0` (always backup packages/state first via `tools/disable.*`).
   - Protect core Android/TV middleware, setup wizards, input frameworks, and `android` system packages.
   - Keep `Home` recoverable at all times (never disable the stock launcher without first confirming `com.gathin.tvhome` handles `CATEGORY_HOME`).
   - Do not break `tests/` invariants—every new `.md` file under `docs/` must be linked from another markdown page (`test_docs_pages_reachable.py`), and keep `<!-- tv-brands:start ... -->` markers intact (`tools/gen_tables.py --check`).
2. **Respect Mali-G52 TBDR & `low_ram` Smart TV limits:**
   - Target `<= 1920×1080` UI/FBO surfaces even on 4K TVs.
   - Never animate `ValueAnimator` indefinitely on HWUI views just for ambient glow; settle transitions via `ViewPropertyAnimator` (`RenderThread`) and keep multi-pass space shading offloaded to `SpaceOverlayView`'s `EGL14` thread + cached FBOs.
   - Never use `RenderEffect` blur filters on GPU tile renderers that fall back or choke at 1080p; use precomputed/shader soft gradients and translucent drawables.

---

## 4. Verification Commands

Run these from the repository root (`hypercosmic-tv-launcher/`) after edits:

```powershell
# 1. Verify README/generated tables
python tools/gen_tables.py --check

# 2. Run all Python repository tests (docs, safety rules, config keys, tools)
python -m unittest discover -s tests

# 3. Build, run JUnit tests, and lint Android launcher (JDK 17-22 + Android SDK 34 required)
cd launcher
.\gradlew.bat testReleaseUnitTest lintRelease assembleRelease --console=plain
```

Deploy and live-verify on any Android TV over Wi-Fi ADB:

```powershell
.\launcher\build-and-install.ps1 -TvHost <TV_IP>:5555
```
