# Prompt de Personalización: Nuevas Apps, Clima y Estilo Visual

Copia y pega este bloque cuando quieras adaptar el launcher a tus aplicaciones, idioma o ciudad:

```text
Analiza `launcher/app/src/main/java/com/gathin/tvhome/` antes de editar:
- Estética y colores metálicos universales de tarjetas: `AppIconHelper.java` y `AppAdapter.java`.
- Clima por ciudad elegida manualmente: `WeatherLocation.java` and `PuertoMonttWeather.java`.
- Atajos de botones Rojo/Verde/Amarillo/Azul y menú contextual: `GlassContextMenu.java`.
- Ajustes visuales estilo HyperOS / HarmonyOS: `LauncherSettingsActivity.java` y `res/layout/activity_launcher_settings.xml`.

Quiero que realices las siguientes personalizaciones manteniendo compatibilidad con todo tipo de TV:
1. El usuario elige su ciudad desde Ajustes del lanzador. Mantén la búsqueda y la selección de Open-Meteo; no cambies la ubicación compartida por todos ni pidas ubicación GPS.
2. Si tengo aplicaciones específicas nuevas (<PAQUETE_1>, <PAQUETE_2>), agrega sus paletas de vidrio metálico translúcido en `AppIconHelper.presetStyle` sin romper el difuminado automático para el resto de apps del mundo.
3. Asigna los accesos por defecto de los botones Rojo, Verde, Amarillo y Azul a mis apps favoritas (manteniendo el manejo limpio de `ACTION_DOWN`, `ACTION_UP`, `repeatCount == 0` y scancodes `398..401`).
4. Corre `./gradlew --no-daemon testReleaseUnitTest lintRelease assembleRelease` para validar 0 errores de Lint, todos los tests verdes y APK < 576 KB antes de instalar en la TV.
```
