# Prompt Maestro: Instalación y Optimización Universal de Smart TV

Copia y pega el siguiente bloque cambiando `<IP_DE_TU_TV:5555>` (o déjalo para que el asistente la descubra en tu red local):

```text
Actúa como un Ingeniero Principal de Android TV OS (siguiendo estrictamente las reglas de seguridad de `AGENTS.md` y `PROMPT.md`).

Mi televisor es Android TV / Google TV en la IP: <IP_DE_TU_TV:5555> (si está en blanco, pregúntamela o descúbrela con ADB/ARP).

Sigue este flujo paso a paso sin atajos:
1. Conéctate por ADB y haz respaldo completo de paquetes instalados, paquetes deshabilitados, `getprop` y ajustes DNS antes de tocar nada.
2. Verifica el modelo exacto de placa/TV, firmware, arquitectura GPU y si existen reglas específicas en `examples/` o `docs/devices/`.
3. Antes de deshabilitar nada:
   - Jamás toques paquetes core de Android, TV inputs HDMI, emparejamiento Bluetooth del control remoto, teclados ni Play Services.
   - Respeta mis apps instaladas y pregúntame antes de desactivar cualquier servicio de streaming, casting o asistente de voz.
   - Usa únicamente `pm disable-user --user 0` (nunca `pm uninstall`) y deja Private DNS en `off` salvo que te pida bloqueador explícitamente (algunas apps de anime/streaming con publicidad requieren DNS libre para reproducir).
4. Instala el launcher HyperCosmic TV OS desde `launcher/`:
   - Compila `./gradlew --no-daemon testReleaseUnitTest lintRelease assembleRelease` y verifica 0 fallos de tests, 0 errores de Lint y que el APK (`app-release.apk`) esté por debajo de 2 MB (~1.05 MB incluyendo la textura lunar NASA LROC 2K).
   - Usa `launcher/build-and-install.ps1` (Windows) o `launcher/build-and-install.sh` (Linux/macOS) para instalar el APK, configurar `MainActivity` como HOME, compilar ART AOT (`cmd package compile -m speed`) y subir automáticamente las 24 texturas solares de `wallpapers/earth_24h/` a `/sdcard/Android/data/com.gathin.tvhome/files/`.
   - Nota sobre control remoto y volumen continuo: solo activa `HomeKeyService` / `InputKeyService` si el control del televisor necesita reasignar botones globales (`KEYCODE_ALL_APPS` o botones dedicados). En firmwares Android TV / Google TV (como Xiaomi Mi TV o TCL) donde `flagRequestFilterKeyEvents` impide que `VOL+`/`VOL-` repita al mantenerlo presionado, empuja `"key_filter": false` en `config.json` (o desactiva el servicio si la TV ya responde al botón Home nativo).
   - Todas las apps instaladas del usuario se adaptan automáticamente mediante detección de logos/emblemas y color metálico dominante en `AppIconHelper` (`fill_dock=true` rellena el dock con sus apps reales).
5. Verifica en vivo en mi televisor:
   - Toma capturas reales del Inicio y de la Biblioteca (`adb shell screencap`) e inspecciónalas visualmente.
   - Verifica `dumpsys gfxinfo` (objetivo 60 FPS / <8 ms por frame), que `HomeKeyService` esté en `Bound services` con `Crashed services: []`, y que las apps de mi televisor tengan logos limpios y tarjetas metálicas translúcidas coherentes.
6. Al finalizar y comprobar todo, desconecta ADB (`adb disconnect`) y déjame un resumen claro y verificable.
```
