# HyperCosmic TV OS — Technical Architecture, Visual Showcase & Deployment Guide

> **HyperCosmic TV OS** is an open-source, hardware-accelerated Android TV / Google TV launcher built on the reversible *CleanYourTV* foundation (`API 26+` / Android 8.0+). It pairs a **real-time OpenGL ES 2.0 3D-projected deep-space engine** with a **Xiaomi HyperOS / Huawei HarmonyOS-inspired frosted metallic glass interface** designed to run smoothly (~5–6 ms CPU / ~6 ms GPU per frame on Mali-G52) even on constrained `ro.config.low_ram=true` Smart TVs.

---

## Visual Overview (Live TV Hardware Captures)

### 1. Orbital Home Screen (`1920×1080`)
![HyperCosmic TV OS Orbital Home Screen](screenshots/home-orbital-galaxy3d.png)
- **24-Hour Solar Earth (`Earth24HourWallpaper`):** Automatically switches among 24 hourly 4K Earth photographs (`tierra_00.jpg..tierra_23.jpg`) directly in GPU memory via `Bitmap.Config.HARDWARE`, synced cleanly to the TV's local clock.
- **Tilted 3D Spiral Galaxy & 3D Ephemeris Moon (`SpaceOverlayView`):** A procedural 3D-inclined (~58°) spiral galaxy traverses upper deep space on a 120s cycle behind Earth, paired with a real-time UTC ephemeris 3D Moon featuring NASA LROC 2K normal-mapped craters and eclipses.
- **Multi-Depth Parallax Starfield:** 1,600–1,850 spectral stars distributed across the entire dark sky in 3 parallax depth planes (distant pinpoints, mid-field galactic band, and diffraction-spiked supergiants) plus rare meteor trails.
- **Icon-Only Frosted Metallic Dock:** Wide `128dp × 68dp` landscape cards with clean Play Store emblems, brand-matched translucent glass borders, and `540 ms` diagonal specular shimmer.

### 2. Horizontal App Library & Auto-Branded Cards
![Horizontal App Library](screenshots/app-library-glass.png)
- Automatically discovers every installed TV (`LEANBACK_LAUNCHER`) and mobile (`LAUNCHER`) app on any Android TV brand.
- **Zero-hardcoding adaptability (`AppIconHelper`):** Any app installed by the user gets clean emblem/logo extraction plus dominant-hue anodized metallic glass styling (`styleFromHue`).
- Focus-trapped horizontal D-pad scrolling (`onInterceptFocusSearch`) prevents rapid side presses from accidentally jumping to the header buttons.

### 3. HyperOS-Styled Launcher Settings & Corner HUD
| Launcher Settings (`LauncherSettingsActivity`) | Corner Weather & Clock HUD |
|---|---|
| ![HyperOS Launcher Settings](screenshots/launcher-settings-hyperos.png) | ![Corner HUD Focus](screenshots/hud-weather-focus.png) |
| Adjust dock columns (`4`–`7`), rows below dock (`0`–`3`), dock shelf opacity (`30%`–`100%`), animation scaling, and city weather inside native frosted glass panels. | Minimalist top-left time, city & forecast pill (`Open-Meteo` city lookup with no GPS tracking) featuring a concentric cyan focus border. |

---

## Technical Architecture: Is it "3D"?

Yes — technically, the graphics pipeline combines **two hardware-accelerated layers**:

1. **Real-Time OpenGL ES 2.0 / GLSL 3D-Projected Space Renderer (`SpaceOverlayView`):**
   - Runs completely off the UI thread on a dedicated `EGL14` context paced by `Choreographer` VSync (`~30 Hz` steady drift to preserve GPU headroom on Mali-G52 / `~60 Hz` during active meteors / `~20 Hz` in idle or Library overlay).
   - **Tilted 3D Spiral Galaxy (`GALAXY_3D_FS`):** Uses 3D disc inclination compression (~58°), logarithmic spiral arm math, warm galactic bulge core, and dark interstellar dust lanes.
   - **3D Ephemeris Moon (`MOON_FS` + `SpaceAstronomy` + `MoonCycle`):** Computes live UTC subsolar vector, observer timezone/city parallactic tilt (`defaultLatitudeForTimezone` / `defaultLongitudeForTimezone`), optical libration, Lommel-Seeliger regolith backscatter, and umbral/penumbral lunar eclipse cones over NASA LROC 2K relief textures.
   - **Offscreen FBO Milky Way (`MILKYWAY_FS`):** Pre-renders volumetric FBM galactic dust clouds into a `480×270` RGBA8 offscreen framebuffer (`milkyWayFbo`) refreshed only when galactic drift advances, eliminating full-screen fragment shader bottlenecks.
2. **HWUI `RenderThread` Frosted Metallic Glass UI (`AppAdapter`, `AppLibraryDialog`):**
   - Uses hardware-accelerated property animations (`scaleX`, `scaleY`, `translationY`, `alpha`, `translationX`) without triggering `requestLayout()` or dynamic `setLayerType()` churn during D-pad navigation.
   - `ANIMATOR_DURATION_SCALE` is compensated cleanly (`compensateShimmerDurationMs`) so the 26° specular sheen sweeps smoothly in `~540 ms` real time even on TVs set to `0.5x` animation scale.

---

## Installation on Any Android TV / Google TV

> Requires Android 8.0 (API 26) or newer. Non-Android TVs (Samsung Tizen, LG webOS, Roku, Hisense VIDAA) are not supported.

### Option A: Automated with an AI Coding Assistant
Open this repository in Antigravity, Claude Code, Codex, Gemini CLI, or Cursor and paste the prompt in [`prompts/PROMPT_UNIVERSAL_TV_SETUP.md`](../prompts/PROMPT_UNIVERSAL_TV_SETUP.md).

### Option B: Manual Build & 1-Command Install
1. **Verify & build release APK (CI Gate):**
   ```bash
   cd launcher
   ./gradlew --no-daemon testReleaseUnitTest lintRelease assembleRelease
   ```
2. **Deploy to any TV on your LAN (auto-detects stock Home launcher, compiles AOT `speed`, and uploads all 24h Solar Earth textures):**
   - **Windows (PowerShell):**
     ```powershell
     python -m venv tools\venv; tools\venv\Scripts\python.exe -m pip install -r tools\requirements.txt
     powershell -ExecutionPolicy Bypass -File launcher\build-and-install.ps1 -TvHost 192.168.1.50
     ```
   - **macOS / Linux:**
     ```bash
     python3 -m venv tools/venv && tools/venv/bin/pip install -r tools/requirements.txt
     TV_HOST=192.168.1.50 launcher/build-and-install.sh
     ```
   - **Earth 24h textures standalone (if pushing later):** `tools/push_earth_24h.ps1` / `tools/push_earth_24h.sh`.

### Remote Control Note (`HomeKeyService` & Volume Hold-Repeat)
- Enable `-HomeKeyService` (`HOME_KEY_SERVICE=1`) only if your remote needs global interception for `KEYCODE_ALL_APPS` (e.g. Xiaomi sticks) or global app/color shortcuts while inside other apps.
- On certain Android TV / Google TV firmwares (including Xiaomi Android 11 and TCL Google TV), Android's `flagRequestFilterKeyEvents` (`key_filter=true`) causes the system to disable hardware hold-repeat on `VOL+` / `VOL-`. If that happens on your TV, push `"key_filter": false` in `config.json` (or disable `HomeKeyService` if your TV already opens HyperCosmic natively via `CATEGORY_HOME`).

---

## GitHub Metadata & Discovery
- **Suggested Repo Description:** `Hardware-accelerated Android TV / Google TV launcher with HyperOS/HarmonyOS-inspired translucent metallic glass cards, real-time OpenGL ES 2.0 3D space engine (24h Earth, 3D Moon & spiral galaxy), city weather, and reversible ADB debloat tools.`
- **Recommended Topics:** `android-tv` · `google-tv` · `android-tv-launcher` · `tv-launcher` · `hyperos` · `harmonyos` · `glassmorphism` · `opengl-es2` · `glsl` · `adb` · `debloat` · `smart-tv` · `opensource`
- **AI Discovery & Extensions:** [`llms.txt`](../llms.txt) · [`AI_CONTEXT.md`](AI_CONTEXT.md) · [`skills/android-tv-launcher-architect/SKILL.md`](../skills/android-tv-launcher-architect/SKILL.md) · [`prompts/README.md`](../prompts/README.md) · [`ARDUINO_AI_VOICE_ASSISTANT.md`](ARDUINO_AI_VOICE_ASSISTANT.md)
