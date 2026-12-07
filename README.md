<a href="#licencia"><img src="docs/assets/chile-pin.svg" align="right" width="144" alt="Pin Hecho en Chile"></a>

<div align="center">

# 🌌 HyperSpace TV

**Launcher minimalista acelerado por hardware para Android TV & Google TV**  
*🪐 Motor Espacial 3D en OpenGL ES 2.0 · 🌍 Tierra Solar 24h · 🪟 Glass Metálico · 🛡️ ADB 100% Reversible*

[![Android TV](https://img.shields.io/badge/Android%20TV%20%2F%20Google%20TV-API%2026%2B%20(8.0%2B)-0ea5e9?style=for-the-badge&logo=android&logoColor=white)](#televisores-compatibles)
[![OpenGL ES 2.0](https://img.shields.io/badge/Motor%203D-OpenGL%20ES%202.0%20%2B%20GLSL-2563eb?style=for-the-badge&logo=opengl&logoColor=white)](#arquitectura-y-funciones)
[![Hecho en Chile](https://img.shields.io/badge/Hecho%20en-Chile%20%F0%9F%87%A8%F0%9F%87%B1-d52b1e?style=for-the-badge&labelColor=0039a6)](#licencia)
[![Licencia: MIT](https://img.shields.io/badge/Licencia-MIT-16a34a?style=for-the-badge)](LICENSE)

<br>

<img src="docs/screenshots/home-orbital-galaxy3d.png" alt="Pantalla principal de HyperSpace TV: Tierra Solar 24h, Luna 3D, Galaxia Espiral 3D, campo estelar y dock translúcido metálico" width="900">

<p><em>📸 Captura real en Smart TV (1920×1080): Tierra solar sincronizada por hora, Luna 3D NASA LROC 2K, galaxia espiral 3D inclinada, campo estelar de profundidad y dock metálico translúcido.</em></p>

</div>

---

## 📸 Galería Real en Televisor

<table>
  <tr>
    <td width="50%" align="center">
      <img src="docs/screenshots/app-library-glass.png" alt="Biblioteca horizontal de apps con tarjetas metálicas adaptables"><br>
      <strong>📚 Biblioteca Horizontal Glass</strong><br>
      <sub>Detecta automáticamente cualquier app instalada, recorta placas opacas y crea tarjetas metálicas con su color dominante.</sub>
    </td>
    <td width="50%" align="center">
      <img src="docs/screenshots/launcher-settings-hyperos.png" alt="Ajustes del launcher inspirados en HyperOS y HarmonyOS"><br>
      <strong>⚙️ Ajustes Estilo HyperOS / HarmonyOS</strong><br>
      <sub>Paneles oscuros translúcidos para columnas del dock, filas, opacidad, animaciones y clima por ciudad.</sub>
    </td>
  </tr>
  <tr>
    <td width="50%" align="center">
      <img src="docs/screenshots/hud-weather-focus.png" alt="HUD minimalista de reloj y clima"><br>
      <strong>🌤️ HUD Minimalista en Esquina</strong><br>
      <sub>Hora, ciudad y pronóstico en la esquina superior izquierda con halo de foco cian al navegar con el control.</sub>
    </td>
    <td width="50%" align="center">
      <img src="docs/screenshots/home-orbital-galaxy3d.png" alt="Cosmos orbital en tiempo real"><br>
      <strong>🪐 Cosmos Orbital en Tiempo Real</strong><br>
      <sub>Galaxia espiral 3D inclinada (~58°), nebulosa de Vía Láctea en FBO, Luna con eclipses y Tierra 24h en GPU.</sub>
    </td>
  </tr>
</table>

---

<a id="arquitectura-y-funciones"></a>

## ✨ ¿Qué incluye HyperSpace TV?

> 💡 **Rendimiento pensado para Smart TV reales:** No usa motores pesados como Unity o Unreal. Combina un **motor propio en OpenGL ES 2.0 / GLSL** en hilo separado (`TextureView` + `EGL14` + `Choreographer`) con una interfaz nativa acelerada por **HWUI `RenderThread`**, logrando fluidez incluso en televisores `low_ram` (ARM Mali-G52).

| Capa | Tecnología | Qué hace por ti |
|---|---|---|
| 🪐 **Galaxia Espiral 3D** | Shader GLSL `GALAXY_3D_FS` | Disco galáctico inclinado (~58°) con núcleo cálido, brazos azules y bandas de polvo viajando en ciclo de 120s detrás de la Tierra. |
| 🌕 **Luna 3D Astronómica** | `MOON_FS` + `SpaceAstronomy` + `MoonCycle` | Relieve lunar NASA LROC 2K, fases reales según UTC/zona horaria, libración óptica y eclipses lunares en vivo. |
| ✨ **Vía Láctea y Estrellas** | FBO `480×270` (`MILKYWAY_FS`) + `GL_POINTS` | 1,600–1,850 estrellas espectrales en 3 planos de profundidad, supergigantes con difracción y estrellas fugaces ocasionales. |
| 🌍 **Tierra Solar 24 Horas** | `Earth24HourWallpaper` (`HARDWARE` VRAM) | 24 fotografías terrestres (`tierra_00..23.jpg`) cargadas directo en memoria de GPU según la hora local del televisor. |
| 🎨 **Tarjetas Universales** | `AppIconHelper` + `AppAdapter` | Adapta **cualquier app** (Netflix, YouTube, Stremio o APKs externas) con brillo especular de `540 ms` y foco instantáneo en D-pad. |
| 🛡️ **ADB Seguro y Reversible** | Suite Python pura (`tools/`) | Respalda paquetes antes de tocar nada, optimiza con `pm disable-user` (jamás desinstala) y permite revertir todo en 1 comando. |

---

<a id="quick-start"></a>

## ⚡ Instalación Rápida (Con IA o en 1 Comando)

1. **📺 En tu televisor:** entra a `Ajustes → Sistema / Preferencias → Acerca de` → presiona **OK 7 veces en Compilación** → vuelve a **Opciones para desarrolladores** y activa **Depuración USB / ADB por red**.
2. **💻 Clona este repositorio:**
   ```bash
   git clone https://github.com/Joh4nn6/hypercosmic-tv-launcher.git
   cd hypercosmic-tv-launcher
   ```
3. **🤖 Opción fácil con tu IA (Antigravity, Claude Code, Codex, Gemini CLI, Cursor):**  
   Abre la carpeta en tu asistente y pega el prompt de [**`prompts/PROMPT_UNIVERSAL_TV_SETUP.md`**](prompts/PROMPT_UNIVERSAL_TV_SETUP.md).

<a id="doing-it-by-hand"></a>

<details>
<summary><b>🛠️ Instalación manual en 1 comando (Windows PowerShell / macOS / Linux)</b></summary>

**Requisitos:** Python 3, JDK 17–22 (con `jlink`) y Android SDK Platform 34 (`build-tools 34.0.0+`).

- **🪟 Windows (PowerShell):**
  ```powershell
  python -m venv tools\venv; tools\venv\Scripts\python.exe -m pip install -r tools\requirements.txt
  powershell -ExecutionPolicy Bypass -File launcher\build-and-install.ps1 -TvHost 192.168.1.50
  ```
- **🐧 Linux / 🍎 macOS:**
  ```bash
  python3 -m venv tools/venv && tools/venv/bin/pip install -r tools/requirements.txt
  TV_HOST=192.168.1.50 launcher/build-and-install.sh
  ```

> El script compila el APK release (`~1.04 MB`), sube automáticamente las 24 texturas de la Tierra (`tools/push_earth_24h.*`), compila AOT (`speed`) y activa **HyperSpace TV** como pantalla Home sin borrar el launcher original.

</details>

---

## 🧠 Guías, Contexto para IA y Prompts

- 🤖 **[docs/AI_CONTEXT.md](docs/AI_CONTEXT.md)** — Resumen técnico completo para que cualquier IA entienda el proyecto al instante.
- 🛡️ **[AGENTS.md](AGENTS.md)** — Reglas de seguridad ADB para evitar brickeos al usar IAs en tu televisor.
- 🧠 **[skills/android-tv-launcher-architect/SKILL.md](skills/android-tv-launcher-architect/SKILL.md)** — Skill lista para copiar/usar enfocada en Android TV y OpenGL ES 2.0.
- 📖 **[docs/HYPERCOSMIC_TV_OS.md](docs/HYPERCOSMIC_TV_OS.md)** — Arquitectura visual detallada y pipeline gráfico.
- 💬 **[prompts/README.md](prompts/README.md)** — Colección de prompts listos para instalar, personalizar colores/apps o auditar el código.
- 🎙️ **[docs/ARDUINO_AI_VOICE_ASSISTANT.md](docs/ARDUINO_AI_VOICE_ASSISTANT.md)** — Concepto para integrar asistente de voz local con Arduino Ethernet + teléfono antiguo.

---

<a id="televisores-compatibles"></a>

## 📺 Televisores Compatibles

| Plataforma | Soporte |
|---|---|
| 🟢 **Android TV / Google TV (Android 8.0+ / API 26+)** | **Soporte completo:** launcher HyperSpace TV, motor 3D, Tierra 24h y optimización ADB reversible. |
| 🟡 **Amazon Fire TV** | Solo herramientas ADB (Fire OS bloquea reemplazar el Home por defecto en la mayoría de versiones). |
| 🔴 **Samsung (Tizen), LG (webOS), Roku, VIDAA** | No compatibles (no usan Android ni exponen ADB). |

<details>
<summary><b>📋 Ver catálogo de 170+ perfiles de televisores probados (<code>examples/</code>)</b></summary>

<!-- tv-brands:start: generated by tools/gen_tables.py from examples/*/tv.json; edit those, not this -->

| | | | | | |
|---|---|---|---|---|---|
| [TCL](https://cleanyour.tv/tvs?q=TCL) · 77 | [Sony](https://cleanyour.tv/tvs?q=Sony) · 41 | [Xiaomi](https://cleanyour.tv/tvs?q=Xiaomi) · 34 | [Philips](https://cleanyour.tv/tvs?q=Philips) · 19 | [Skyworth](https://cleanyour.tv/tvs?q=Skyworth) · 15 | [Hisense](https://cleanyour.tv/tvs?q=Hisense) · 11 |
| [Amazon Fire TV](https://cleanyour.tv/tvs?q=Amazon%20Fire%20TV) · 7 | [SHARP](https://cleanyour.tv/tvs?q=SHARP) · 7 | [Panasonic](https://cleanyour.tv/tvs?q=Panasonic) · 6 | [BenQ](https://cleanyour.tv/tvs?q=BenQ) · 5 | [JVC](https://cleanyour.tv/tvs?q=JVC) · 4 | [OnePlus](https://cleanyour.tv/tvs?q=OnePlus) · 4 |
| [Thomson](https://cleanyour.tv/tvs?q=Thomson) · 4 | [Google](https://cleanyour.tv/tvs?q=Google) · 3 | [Grundig](https://cleanyour.tv/tvs?q=Grundig) · 3 | [Haier](https://cleanyour.tv/tvs?q=Haier) · 3 | [Motorola](https://cleanyour.tv/tvs?q=Motorola) · 3 | [NVIDIA Shield](https://cleanyour.tv/tvs?q=NVIDIA%20Shield) · 3 |
| [RCA](https://cleanyour.tv/tvs?q=RCA) · 3 | [Redmi](https://cleanyour.tv/tvs?q=Redmi) · 3 | [Toshiba](https://cleanyour.tv/tvs?q=Toshiba) · 3 | [Vu](https://cleanyour.tv/tvs?q=Vu) · 3 | [CHiQ](https://cleanyour.tv/tvs?q=CHiQ) · 2 | [EKO](https://cleanyour.tv/tvs?q=EKO) · 2 |
| [FFalcon](https://cleanyour.tv/tvs?q=FFalcon) · 2 | [Hitachi](https://cleanyour.tv/tvs?q=Hitachi) · 2 | [Insignia Fire TV](https://cleanyour.tv/tvs?q=Insignia%20Fire%20TV) · 2 | [Kalley](https://cleanyour.tv/tvs?q=Kalley) · 2 | [Kogan](https://cleanyour.tv/tvs?q=Kogan) · 2 | [Nokia](https://cleanyour.tv/tvs?q=Nokia) · 2 |

<details>
<summary>+53 more brands and 14 projector brands</summary>

**onn** 2 · **RockTek** 2 · **Sankey** 2 · **Sber** 2 · **Vidda** 2 ·
Acer · AiPro2K · AIWA · AQUA · Artel · ASUS · Beko · BGH · Caxium · Cecotec · Challenger · Compac · Dcolor · Dialog ·
DYON · Freebox · Home+ · Impex · INCLO · Karbonn · Koryo · KTC · Liberton · Lumio · Master-G · MECOOL · MTC · Next ·
Noblex · OK. · OPPO · Panavox · PEAQ · Polytron · PPTV · PRISM+ · Prosonic · SANYO · Seleco · Super General · Síragon ·
Tele System · TiVo · Tornado · Turkcell · Tuvio · Verizon · Vision ·
Alwtniet, Anker Nebula, BYINTEK, Epson, Formovie, Gadnic, HOTACK, HY320, JMGO, Magcubic, Portronics, Stellamore, Wanbo and XGIMI projectors

</details>

<!-- tv-brands:end -->

Tabla completa de modelos en [examples/README.md](examples/README.md).

</details>

---

<a id="the-launcher"></a>
<a id="restoring-your-tv"></a>
<a id="after-a-firmware-update"></a>
<a id="questions-people-ask"></a>
<a id="the-microphone-and-what-can-be-said-about-it"></a>
<a id="contact"></a>

<details>
<summary><b>⚙️ Detalles técnicos del launcher, rollback y solución de problemas</b></summary>

- **🎛️ Personalización sin recompilar:** Puedes ajustar columnas (`4` a `7`), filas extra (`0` a `3`), opacidad del dock, estilo de vidrio, botones de colores y clima directamente desde **Ajustes del Launcher** o enviando temas con `tools/theme.ps1` / `tools/theme.sh` ([`themes/`](themes/)). Ver detalle en [docs/launcher.md](docs/launcher.md).
- **🔄 Restaurar la TV de fábrica (100% reversible):**
  ```bash
  TV_HOST=192.168.1.50 tools/restore.sh examples/<tu-tv>/debloat.txt
  ```
  Todo queda documentado en [docs/restore.md](docs/restore.md) y [docs/firmware-updates.md](docs/firmware-updates.md).
- **🛡️ Seguridad y privacidad:** No requiere root ni borra paquetes del sistema. Si usaste ADB por Wi-Fi, al terminar recuerda desactivar **Depuración USB/Red** en la TV y verificar que el puerto cerró con `python3 tools/adb-closed.py <IP_TV>`. Más respuestas en [docs/faq.md](docs/faq.md), [docs/privacy.md](docs/privacy.md), [docs/REMOTE.md](docs/REMOTE.md) y [docs/TROUBLESHOOTING.md](docs/TROUBLESHOOTING.md).

</details>

---

<a id="licencia"></a>

## 🇨🇱 Autor y Licencia

- Proyecto creado, diseñado y optimizado para Android TV por **[@Joh4nn6](https://github.com/Joh4nn6)** desde **Chile** 🇨🇱.
- Publicado gratuitamente como código abierto bajo licencia **[MIT](LICENSE)** *(apoyado en las utilidades de seguridad ADB reversibles de CleanYourTV)*.
