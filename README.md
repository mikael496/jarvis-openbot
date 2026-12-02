# Jarvis para OpenBot

Di **"oye Jorge"** o **"hey Claudia"** y te contesta ese agente de OpenBot, que corre en tu servidor.
Arriba de la pantalla aparece una **isla** (como la Dynamic Island del iPhone, alrededor de la cámara
del Galaxy A54) con la **foto del agente** y **barritas**: del color de la foto cuando habla el agente,
blancas cuando hablas tú, y el color cambia en 20 frames. Cuando el agente toca el celular, ves su
**cursor** deslizarse hasta el lugar y hacer una onda al tocar.

```
 Celular (app Jarvis)                         Servidor pagado (VPS)
 ┌──────────────────────────┐   Tailscale   ┌──────────────────────────────┐
 │ "oye Jorge" (offline)    │  (cifrado)    │ Jarvis Bridge  :8787         │
 │ contraseña hablada  ─────┼──────────────▶│  · revisa contraseña         │
 │ isla + barritas + cursor │               │  · modo dueño / visitante    │
 │ Accesibilidad: toca,     │◀──────────────┼─ · manda a "Jorge"           │
 │ abre apps, WhatsApp…     │  respuesta +  │        │ 127.0.0.1           │
 │ PIN cifrado (Keystore)   │  acciones     │        ▼                     │
 └──────────────────────────┘               │ OpenBot (Local scripts API)  │
                                            │  Jorge · Claudia · …         │
                                            └──────────────────────────────┘
```

## Dos formas de usarlo

- **Servidor de OpenBot** (el que se compra dentro de OpenBot, recomendado): la app habla con cada agente por una routine con webhook, y el agente responde por un canal privado de ntfy. No hay que instalar nada en el servidor. Ver [GUIA.md](GUIA.md).
- **VPS propio**: el puente `bridge/` corre junto a OpenBot (instalador `install-jarvis.sh`) y la app se conecta por Tailscale. Es lo que describe el resto de este archivo.

## Qué hace

| Pides | Qué pasa |
| --- | --- |
| "oye Jorge" | Lo detecta un reconocedor de voz **offline** (Vosk) limitado a los nombres de tus agentes. El audio no sale del celular. |
| Primera vez (o cada 15 min) | "¿Cuál es la contraseña?" Si es correcta: **modo dueño**. Si no: **modo visitante** (conversa, pero no lee correos, no revela memorias, no toca el celular). 5 errores = 10 min solo visitante. |
| "lee mis correos de hoy" | El agente lo hace en el servidor (con el Gmail/IMAP que tenga configurado en OpenBot) y te lo lee. |
| "abre el chat de mamá en WhatsApp" | El agente responde con acciones y la app las ejecuta: abre WhatsApp, busca "Mamá", entra. Solo **envía** si lo pides explícitamente. |
| "abre Spotify", "baja", "toca Aceptar" | Abre apps por nombre, desliza, toca botones por su texto o coordenadas, escribe. |
| "¿qué hay en la pantalla?" | El agente pide `read_screen`, la app le manda el texto visible y él sigue la tarea (hasta 4 vueltas). |
| "recuerda que…" | Lo guarda la memoria del propio agente en OpenBot. |
| "desbloquea el celular" | Usa el PIN guardado **solo en el celular**, cifrado con el Android Keystore. El servidor y el agente nunca lo ven. |
| "gracias" / "adiós" | Cierra la isla y vuelve a escuchar. Mantener presionada la isla también la cierra; tocarla la expande. |

## Instalación

### 1. Servidor (una vez)

En tu VPS con Ubuntu 24.04:

```sh
# OpenBot sin pantalla
curl -fsSL https://raw.githubusercontent.com/nightly-labs/openbot/main/scripts/install-server.sh | sudo bash
sudo openbot login
```

Desde la app de OpenBot (escritorio o openbot.run/app) conecta el servidor, crea a **Jorge** y a
**Claudia** y, en cada uno: **Ajustes del agente › Permissions › Local scripts = ON**.
Sube el límite en **Server Settings › Agent defaults › Local scripts › Requests an hour** (por
defecto son 30 mensajes por hora y por agente).

Luego el puente (necesita Node 18+):

```sh
sudo apt install -y nodejs
sudo mkdir -p /opt/jarvis && sudo cp -r bridge /opt/jarvis/ && sudo chown -R openbot /opt/jarvis
cd /opt/jarvis/bridge
sudo -u openbot node server.mjs new-app-token     # copia el token que imprime
sudo -u openbot node server.mjs set-passphrase    # tu contraseña hablada, ej. "la luna es de queso"
sudo cp jarvis-bridge.service /etc/systemd/system/
sudo systemctl enable --now jarvis-bridge
```

El puente debe correr con el **mismo usuario** que OpenBot (por defecto `openbot`), porque lee el
token de OpenBot de `~/.config/OpenBot/automation/`. Si está en otra carpeta, ponla en
`openbotAutomationDir` dentro de `config.json`.

**Conexión segura celular ↔ servidor (recomendado: Tailscale, gratis):** instala Tailscale en el
VPS y en el celular, y en `config.json` pon `"host": "0.0.0.0"` (o la IP 100.x de Tailscale). En la
app usa `http://100.x.y.z:8787`. Así el puente no queda expuesto a internet. Si prefieres un dominio
público, pon Caddy delante con HTTPS y deja `host` en `127.0.0.1`.

### 2. App en el celular

1. Instala `app-debug.apk` (ver "Compilar el APK" abajo). Samsung te pedirá permitir "fuentes desconocidas".
2. Abre **Jarvis** y sigue los pasos de la pantalla:
   1. URL del puente + token → **Guardar y probar conexión** (deben salir tus agentes).
   2. Permisos: micrófono y notificaciones, **Accesibilidad** (Ajustes › Accesibilidad › Apps instaladas › Jarvis: control del celular), mostrar sobre otras apps, batería sin restricciones, pantalla bloqueada.
   3. **Descargar modelo de voz** (40 MB, una vez).
   4. Elige la **foto** de cada agente (de ahí sale el color de las barritas y del cursor).
   5. **Encender Jarvis**.
3. En el Galaxy A54, además: Ajustes › Batería › Límites de uso en segundo plano → agrega Jarvis a
   **"Aplicaciones que nunca entran en suspensión"**. Si no, One UI apaga el micrófono al rato.

### Compilar el APK

No hace falta Android Studio: sube esta carpeta a un repositorio de GitHub y la acción
**Compilar APK** (`.github/workflows/android.yml`) genera `jarvis-apk` en la pestaña *Actions*.
Con Android Studio: abre la carpeta `android/` y dale a *Run*.

## Seguridad: lo que conviene saber

- **La contraseña hablada es débil**: quien te oiga decirla puede repetirla. Úsala como filtro,
  no como candado. Siguiente paso recomendado: **verificación de hablante** (que reconozca tu voz),
  y pedir confirmación en pantalla para acciones delicadas como enviar mensajes.
- **El PIN del celular**: se guarda cifrado con el Android Keystore y nunca sale del teléfono. Aun
  así, quien tenga la contraseña hablada puede pedir "desbloquea". Si no te sientes cómodo, deja el
  campo vacío.
- **Accesibilidad** le da a la app control total de la pantalla. Solo actúa en modo dueño.
- **OpenBot** corre los agentes con acceso completo al servidor. Usa un VPS dedicado.
- **Licencia**: OpenBot es PolyForm Noncommercial: uso personal sí, venderlo no.

## Para desarrolladores

- Guía paso a paso solo con el celular: [GUIA.md](GUIA.md). Instalador del servidor: `install-jarvis.sh` (se genera con `node scripts/make-installer.mjs`).
- `bridge/server.mjs`: sin dependencias. Rutas: `GET /agents`, `POST /auth`, `POST /ask`,
  `POST /result`, `POST /new-chat`. Pruebas: `cd bridge && npm test`.
- El agente recibe en cada mensaje la lista de acciones del celular y responde con un bloque
  `` ```phone-actions [...] ``` `` que el puente separa del texto (en modo visitante lo descarta).
- `android/`: Kotlin, sin AppCompat ni Compose. `WakeService` (Vosk), `AssistantActivity` +
  `IslandView` (isla), `ActionRunner` (acciones), `PhoneControlService` + `CursorOverlay`
  (Accesibilidad y cursor), `Prefs` (almacenamiento cifrado).
