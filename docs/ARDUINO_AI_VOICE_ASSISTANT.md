# Asistente de Voz IA Local ("Alexa Casero"): Teléfono Antiguo + Arduino Ethernet + Smart TV

Esta arquitectura convierte un **teléfono Android antiguo**, un **Arduino con Ethernet Shield (W5100 / W5500)** y tu **Smart TV con HyperCosmic TV OS** en un sistema de control doméstico e inteligente por voz **100% tuyo y sin cuotas mensuales**. El límite principal para integrarlo es la memoria y latencia del televisor, que se deben medir en el hardware objetivo; este repositorio no impone un techo fijo al tamaño del APK.

---

## Arquitectura General

```mermaid
flowchart LR
    M["Teléfono Antiguo (Micrófono 24/7 + Wake Word + LLM Gemini/Whisper)"] -->|"HTTP/JSON LAN"| R["Router Wi-Fi / LAN"]
    R -->|"Cable Ethernet RJ45"| A["Arduino Uno/Mega + Ethernet Shield W5100/W5500"]
    A -->|"Relés 5V / Optoacopladores"| L["Luces, Ventilador, Tiras LED, Relé TV"]
    A -->|"Emisor IR 38kHz (opcional)"| T["Smart TV (Power / HDMI / Vol si está apagada)"]
    M -->|"ADB TCP / Addon HTTP Broadcast"| TV["Android TV (HyperCosmic Launcher / Apps)"]
```

### Por qué separar responsabilidades funciona mucho mejor
1. **El televisor (MT9611 / 2 GB RAM)** queda libre de modelos de voz pesados en segundo plano, preservando 60 FPS fluidos en todo momento.
2. **El teléfono antiguo** ya incluye micrófono decente, Wi-Fi, pantalla para estado visual, reconocimiento de voz (Android `SpeechRecognizer` / `Porcupine` wake word / Whisper) y acceso directo a una API LLM (por ejemplo **Gemini Flash** o **OpenAI** / modelo local Ollama en tu PC) que traduce lenguaje natural (*"modo cine, pon YouTube y apaga la luz del techo"*) a un JSON de acciones exactas.
3. **El Arduino con Ethernet Shield** ofrece **estabilidad cableada por RJ45** sin caídas de Wi-Fi para controlar relés físicos (lámparas, regletas, ventiladores) o un LED infrarrojo cuando el televisor está en deep sleep.

---

## Protocolo JSON Sugerido entre Teléfono -> Arduino y Teléfono -> TV

Cuando el usuario habla al teléfono antiguo, el parser IA devuelve una lista estructurada de acciones:

```json
{
  "speech": "Activando modo cine, abriendo HBO Max y apagando la luz principal.",
  "arduino": [
    { "pin": 7, "state": 0 },
    { "pin": 8, "state": 1 }
  ],
  "tv": {
    "action": "launch_app",
    "package": "com.wbd.stream"
  }
}
```

### 1. Sketch mínimo para Arduino + Ethernet Shield (`W5100` / `W5500`)
El Arduino levanta un micro-servidor HTTP local en el puerto `8080` con rutas simples (`/relay?pin=7&state=0` o `POST /cmd`), con autenticación mediante token corto de cabecera o restricción de subred LAN:

- Conecta el Ethernet Shield al router por cable RJ45.
- Usa `Ethernet.begin(mac, ip)` (IP estática recomendada en tu router LAN).
- Lee `client.readStringUntil('\n')` buscando `GET /relay?pin=7&state=0` y aplica `digitalWrite(pin, state)` respondiendo `200 OK {"ok":true}`.
- **Seguridad eléctrica:** usa siempre módulos de relé optoacoplados (LOW/HIGH-level trigger con fuente externa de 5V si manejas cargas AC), nunca alimentes bobinas pesadas directo desde un pin del MCU.

### 2. Acciones directas sobre la Smart TV desde el Teléfono Antiguo
Desde el teléfono antiguo (o un pequeño relay Python/Node en la red o Android `adb-shell` en Termux / Companion App):

| Comando de voz | Acción sobre el TV |
|---|---|
| *"Pon YouTube / Disney / Xuper TV"* | `am start` o categoría `LEANBACK_LAUNCHER` del paquete destino |
| *"Sube/baja el volumen / silencia"* | `input keyevent 24` / `25` / `164` |
| *"Cambia a HDMI 1 / Inicio"* | `input keyevent KEYCODE_HOME` o Intent `VIEW` sobre el `inputId` |
| *"Apaga / suspende la tele"* | `input keyevent 223` (`KEYCODE_SLEEP`) o LED IR desde Arduino |

---

## Ruta de Expansión Futura sin Ensuciar el Core
Siguiendo las reglas modulares de `CleanYourTV`:
- Un receptor ligero opcional en `addons/voice-bridge/` (como APK independiente con tarjeta opcional en el dock) puede escuchar comandos locales autenticados por HMAC/PIN desde tu teléfono antiguo sin pedir permisos extra ni aumentar el tamaño del launcher principal.
- En el README y roadmap de tu repositorio en GitHub, este documento sirve de guía oficial para quienes quieran replicar tu ecosistema IoT + TV.
