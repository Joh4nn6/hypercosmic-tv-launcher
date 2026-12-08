<p align="right">
  <a href="#licencia"><img src="docs/assets/chile-glass-badge-4k.png" width="96" alt="Chile"></a>
</p>

<div align="center">

<img src="docs/assets/hero-banner-4k.png" alt="HyperSpace TV — Tu Smart TV elevada al cosmos" width="100%">

<br><br>

<p>
  <a href="#compatibilidad"><img src="https://img.shields.io/badge/Android%20TV%20%2F%20Google%20TV-8.0%2B-0ea5e9?style=for-the-badge&logo=android&logoColor=white" alt="Android TV 8.0+"></a>
  <a href="#capturas"><img src="https://img.shields.io/badge/Dise%C3%B1o-HyperOS%20Glass-4f46e5?style=for-the-badge" alt="Diseño HyperOS Glass"></a>
  <a href="#quick-start"><img src="https://img.shields.io/badge/Instalaci%C3%B3n-1%20Comando-7c3aed?style=for-the-badge" alt="Instalación en 1 comando"></a>
  <a href="LICENSE"><img src="https://img.shields.io/badge/Licencia-MIT-10b981?style=for-the-badge" alt="Licencia MIT"></a>
</p>

<p>
  <a href="#capturas">📸 Capturas</a> &nbsp;&bull;&nbsp;
  <a href="#que-cambia">✨ Qué incluye</a> &nbsp;&bull;&nbsp;
  <a href="#quick-start">⚡ Instalar</a> &nbsp;&bull;&nbsp;
  <a href="#compatibilidad">📺 Televisores</a>
</p>

<br>

<img src="docs/screenshots/home-orbital-galaxy3d.png" alt="HyperSpace TV en pantalla principal" width="900">

<p><em>🌍 Captura real en televisor (1920×1080) — la Tierra cambia según la hora del día, la Luna muestra su fase real y una galaxia gira al fondo sin volver lenta la tele.</em></p>

</div>

---

<a id="capturas"></a>

## 🎨 Capturas reales en Smart TV

<table>
  <tr>
    <td width="50%" align="center">
      <img src="docs/screenshots/app-library-glass.png" alt="Biblioteca horizontal de apps"><br>
      <b>📚 Todas tus apps con estilo uniforme</b><br>
      <sub>Adapta automáticamente cualquier app instalada a tarjetas oscuras translúcidas.</sub>
    </td>
    <td width="50%" align="center">
      <img src="docs/screenshots/launcher-settings-hyperos.png" alt="Ajustes en pantalla"><br>
      <b>⚙️ Ajustes limpios en pantalla</b><br>
      <sub>Cambia columnas, filas, transparencia, animaciones y clima en segundos.</sub>
    </td>
  </tr>
  <tr>
    <td width="50%" align="center">
      <img src="docs/screenshots/hud-weather-focus.png" alt="Reloj y clima minimalistas"><br>
      <b>🌤️ Reloj y clima en una esquina</b><br>
      <sub>Solo la hora y tu ciudad arriba a la izquierda, sin anuncios ni tarjetas estorbando.</sub>
    </td>
    <td width="50%" align="center">
      <img src="docs/screenshots/home-orbital-galaxy3d.png" alt="Vista espacial completa"><br>
      <b>🪐 Cosmos vivo y fluido</b><br>
      <sub>Pensado para correr suave incluso en televisores económicos con poca memoria.</sub>
    </td>
  </tr>
  <tr>
    <td width="50%" align="center">
      <img src="docs/screenshots/home-cosmos-clean-dec08.png" alt="Vista orbital limpia en reposo"><br>
      <b>🌍 Vista orbital limpia en reposo</b><br>
      <sub>La Tierra rota según la hora y la Luna avanza siguiendo su órbita y fase real.</sub>
    </td>
    <td width="50%" align="center">
      <img src="docs/screenshots/home-apps-dock-dec08.png" alt="Dock activo con aplicaciones instaladas"><br>
      <b>🎯 Dock activo con apps en vivo</b><br>
      <sub>Tarjetas translúcidas con halo de foco, hora actual y pronóstico de tu ciudad.</sub>
    </td>
  </tr>
</table>

---

<a id="que-cambia"></a>

## ✨ ¿Por qué usar HyperSpace TV?

<table>
  <tr>
    <td width="50%" valign="top">
      <h3>🌌 Espacio vivo en tu tele</h3>
      La Tierra cambia de iluminación hora por hora junto a estrellas en movimiento, la Luna con sus fases reales y una galaxia girando suavemente.
    </td>
    <td width="50%" valign="top">
      <h3>🪟 Cualquier app se ve bien</h3>
      Funciona con Netflix, YouTube, Disney+, Stremio o cualquier APK que instales: limpia el ícono y genera su borde luminoso automáticamente.
    </td>
  </tr>
  <tr>
    <td width="50%" valign="top">
      <h3>🎛️ Cero anuncios ni relleno</h3>
      Elimina las filas pesadas de recomendaciones y deja únicamente tus aplicaciones favoritas, el reloj y el clima de tu ciudad.
    </td>
    <td width="50%" valign="top">
      <h3>🛡️ Seguro y siempre reversible</h3>
      No borra aplicaciones del sistema ni requiere root. Si algún día quieres volver a como venía de fábrica, se revierte con un comando.
    </td>
  </tr>
</table>

---

<a id="quick-start"></a>

## ⚡ Cómo instalarlo en 3 pasos

1. **📺 En tu televisor:** entra a `Ajustes → Sistema / Acerca de` → presiona **OK 7 veces en Compilación** → entra a **Opciones para desarrolladores** y activa **Depuración USB / ADB por red**.
2. **💻 En tu computador:** descarga este repositorio:
   ```bash
   git clone https://github.com/Joh4nn6/hyperspace-tv.git
   cd hyperspace-tv
   ```
3. **🚀 Elige cómo instalarlo:**

> [!TIP]
> **¿Usas un asistente de IA (Antigravity, Claude Code, Codex, Gemini CLI, Cursor)?**  
> Abre la carpeta `hyperspace-tv` y pídele que siga [`prompts/PROMPT_UNIVERSAL_TV_SETUP.md`](prompts/PROMPT_UNIVERSAL_TV_SETUP.md). Se encarga de respaldar tu tele, optimizarla sin riesgos e instalar el launcher por ti.

<a id="doing-it-by-hand"></a>

<details>
<summary><b>🛠️ O ejecútalo manualmente en 1 comando (Windows / macOS / Linux)</b></summary>

Requiere Python 3, JDK 17–22 y Android SDK 34.

**🪟 Windows (PowerShell):**
```powershell
python -m venv tools\venv; tools\venv\Scripts\python.exe -m pip install -r tools\requirements.txt
powershell -ExecutionPolicy Bypass -File launcher\build-and-install.ps1 -TvHost 192.168.1.50
```

**🐧 Linux / 🍎 macOS:**
```bash
python3 -m venv tools/venv && tools/venv/bin/pip install -r tools/requirements.txt
TV_HOST=192.168.1.50 launcher/build-and-install.sh
```

</details>

---

<a id="compatibilidad"></a>

## 📺 ¿Funciona en mi televisor?

| Plataforma | Soporte |
|---|---|
| 🟢 **Android TV / Google TV (Android 8.0+)** | **Completo:** launcher, fondo espacial, tarjetas adaptables y limpieza ADB reversible. |
| 🟡 **Amazon Fire TV** | **Parcial:** funcionan las herramientas ADB, pero Fire OS bloquea cambiar la pantalla de inicio. |
| 🔴 **Samsung (Tizen), LG (webOS), Roku, VIDAA** | **No compatible:** no usan Android ni permiten instalar launchers externos. |

<details>
<summary><b>📋 Ver más de 170 perfiles de televisores probados (<code>examples/</code>)</b></summary>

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

Lista completa en [examples/README.md](examples/README.md).

</details>

---

<a id="the-launcher"></a>
<a id="restoring-your-tv"></a>
<a id="after-a-firmware-update"></a>
<a id="questions-people-ask"></a>
<a id="the-microphone-and-what-can-be-said-about-it"></a>
<a id="contact"></a>

<details>
<summary><b>📚 Documentación técnica, rollback y recursos para desarrolladores</b></summary>

- **Arquitectura y contexto IA:** [docs/AI_CONTEXT.md](docs/AI_CONTEXT.md) · [docs/HYPERCOSMIC_TV_OS.md](docs/HYPERCOSMIC_TV_OS.md) · [skills/android-tv-launcher-architect/SKILL.md](skills/android-tv-launcher-architect/SKILL.md)
- **Reglas de seguridad y prompts:** [AGENTS.md](AGENTS.md) · [prompts/README.md](prompts/README.md) · [docs/ARDUINO_AI_VOICE_ASSISTANT.md](docs/ARDUINO_AI_VOICE_ASSISTANT.md)
- **Uso avanzado y restauración:** [docs/launcher.md](docs/launcher.md) · [docs/restore.md](docs/restore.md) · [docs/firmware-updates.md](docs/firmware-updates.md) · [docs/faq.md](docs/faq.md) · [docs/privacy.md](docs/privacy.md) · [docs/REMOTE.md](docs/REMOTE.md) · [docs/TROUBLESHOOTING.md](docs/TROUBLESHOOTING.md)
- **Temas personalizados:** `tools/theme.ps1` / `tools/theme.sh` ([`themes/`](themes/))

</details>

---

<a id="licencia"></a>

<p align="center">
  <sub>Hecho por <a href="https://github.com/Joh4nn6">@Joh4nn6</a> 🇨🇱 &bull; Código abierto bajo licencia <a href="LICENSE">MIT</a> (con base de utilidades ADB de CleanYourTV).</sub>
</p>
