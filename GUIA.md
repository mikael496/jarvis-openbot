# Guía completa: Jarvis + OpenBot, todo desde el celular

Vas a necesitar unos 40 minutos, el Galaxy A54 y una tarjeta para pagar el servidor.

| Pieza | Para qué | Costo aprox. |
| --- | --- | --- |
| Servidor (VPS) con Ubuntu 24.04, 4 GB de RAM o más | Donde viven Jorge, Claudia y el puente | 5–10 USD al mes |
| Suscripción de IA (Claude Pro/Max, ChatGPT Plus, etc.) | El "cerebro" de los agentes. OpenBot no trae IA propia | La que ya tengas |
| App **OpenBot** (Play Store) | Crear y manejar tus agentes | Gratis |
| App **Termius** (Play Store) | Escribir comandos en el servidor desde el celular | Gratis |
| App **Tailscale** (Play Store) | Conexión privada y cifrada celular ↔ servidor | Gratis |
| **Jarvis.apk** | El asistente de voz con la isla | Gratis |

---

## Paso 1. Contratar el servidor

Cualquier proveedor de VPS sirve (Hetzner, DigitalOcean, Vultr, Contabo…). Ejemplo con **Hetzner**,
desde Chrome en el celular:

1. Entra a **hetzner.com/cloud**, crea una cuenta y verifícala (pide tarjeta y a veces un documento).
2. En la consola: **Create Server**.
   - **Location**: Ashburn o Hillsboro (Estados Unidos, lo más cercano a Ecuador).
   - **Image**: **Ubuntu 24.04**.
   - **Type**: uno con **4 GB de RAM o más** (8 GB si vas a tener varios agentes trabajando a la vez).
   - **SSH key**: déjalo vacío. Así te llega la contraseña de `root` por correo.
3. **Create & Buy**. Anota la **IP** del servidor (algo como `5.161.x.x`) y busca el correo con la contraseña.

## Paso 2. Entrar al servidor desde el celular

1. Instala **Termius** desde la Play Store.
2. **Hosts › +**: en *Address* pon la IP, *Username* `root`, *Password* la del correo. Guarda y toca el host.
3. La primera vez te pedirá cambiar la contraseña: escribe la actual y luego una nueva dos veces.

## Paso 3. Instalar todo con un solo comando

Pega esto en Termius y dale Enter:

```sh
curl -fsSL https://github.com/mikael496/jarvis-openbot/releases/download/latest/install-jarvis.sh | sudo bash
```

El instalador te va a pedir, en este orden:

1. **Tu correo de OpenBot** y el **código** que te llega. Usa el mismo correo que vas a usar en la app del celular.
2. **Un enlace de Tailscale**. Ábrelo en el celular (mantén presionado › abrir) e inicia sesión con Google. Es la cuenta que usarás también en la app de Tailscale.
3. **Tu nombre**, para que los agentes sepan quién es el dueño.
4. **Tu contraseña hablada**: una frase de varias palabras, por ejemplo *"la luna es de queso"*. Se guarda solo un hash, no la frase.

Al final verás algo así. **Cópialo**, lo vas a pegar en la app:

```
   URL del puente:  http://100.101.102.103:8787
   Token de la app: Xk3...
```

> Si el repositorio es privado, el comando `curl` no puede descargar el instalador. En ese caso,
> descarga `install-jarvis.sh` desde GitHub en el celular, súbelo con **Termius › SFTP** a `/root`
> y corre `sudo bash /root/install-jarvis.sh`.

## Paso 4. OpenBot en el celular: crear a Jorge y a Claudia

1. Instala **OpenBot** desde la Play Store (de *nightly-labs*, paquete `run.openbot.mobile`).
2. **Continue with email** con el mismo correo del paso 3. Aparecerá tu servidor: ábrelo.
3. **Conecta tu IA**: la app te muestra el paso de *providers*. Elige Claude (o el que tengas) e inicia sesión. Para Claude se abre una página y pegas el código de vuelta en la app.
4. **Crea los agentes**: describe lo que quieres, por ejemplo *"Crea un agente llamado Jorge, mi asistente personal, que hable en español"*. Repite para Claudia. Ponles la foto que quieras.
5. En **cada agente**: **Ajustes del agente › Permissions › Local scripts = ON**. Sin esto, Jarvis no puede hablar con ese agente.
6. **Server Settings › Agent defaults › Local scripts › Requests an hour**: súbelo a **120** o **300**. Por defecto son solo 30 mensajes por hora y por agente.

Si algún ajuste no aparece en la app de Android, entra a **openbot.run/app** desde Chrome con el
mismo correo: es la misma app, en versión web.

**Para que lea tus correos**: pídeselo a Jorge desde OpenBot, por ejemplo *"Quiero que puedas leer mi
Gmail. Guíame para darte acceso por IMAP con una contraseña de aplicación"*. Las contraseñas de
aplicación de Google se crean en *myaccount.google.com › Seguridad › Contraseñas de aplicaciones*
(hay que tener la verificación en 2 pasos activa).

## Paso 5. Tailscale en el celular

1. Instala **Tailscale** desde la Play Store.
2. Inicia sesión con la **misma cuenta** del paso 3 y actívalo. Deberías ver tu servidor en la lista.

Tailscale tiene que estar encendido para que Jarvis llegue al servidor. Consume muy poca batería.

## Paso 6. Instalar Jarvis

1. En Chrome, abre **github.com/mikael496/jarvis-openbot/releases** y descarga **Jarvis.apk**.
2. Ábrelo. Samsung te pedirá permitir que Chrome instale apps: **Ajustes › permitir de esta fuente**. Si Play Protect avisa, toca **Instalar de todas formas** (es tu propia app, no está en la tienda).
3. Abre **Jarvis** y sigue la pantalla, de arriba hacia abajo:
   1. Pega la **URL del puente** y el **token** → **Guardar y probar conexión**. Deben aparecer Jorge y Claudia.
   2. (Opcional) El **PIN del celular**, si quieres que pueda desbloquearlo. Queda cifrado solo en el teléfono.
   3. **Micrófono y notificaciones** → Permitir.
   4. **Control del celular** → *Apps instaladas › Jarvis: control del celular* → Activar.
   5. **Mostrar la isla sobre otras apps** → Permitir.
   6. **Que la batería no la apague** → Permitir.
   7. **Permitir aparecer en pantalla bloqueada** → Activar.
   8. **Descargar modelo de voz** (40 MB, una sola vez, mejor con Wi-Fi).
   9. **Foto** de cada agente: de ahí sale el color de las barritas y del cursor.
   10. **Encender Jarvis**.
4. Importante en el A54: **Ajustes › Batería › Límites de uso en segundo plano › Aplicaciones que nunca entran en suspensión** › agrega **Jarvis** y **Tailscale**. Si no, One UI les quita el micrófono o la conexión al rato.

## Paso 7. Probar

1. Di **"oye Jorge"**. Arriba aparece la isla con su foto.
2. Te pregunta la contraseña: dila. Si la dices mal, quedas en **modo visitante**.
3. Pide algo: *"abre WhatsApp"*, *"abre el chat de mamá"*, *"¿qué correos tengo hoy?"*, *"recuerda que mañana tengo dentista"*.
4. Di **"gracias"** para cerrar. Tocar la isla la expande y mantenerla presionada la cierra.

La contraseña dura 15 minutos. Después de eso te la vuelve a pedir.

---

## Si algo falla

| Síntoma | Solución |
| --- | --- |
| "No pude conectar con el servidor" | Tailscale apagado en el celular, o el puente caído. En Termius: `systemctl status jarvis-bridge`. |
| Conecta, pero no salen agentes | Falta **Local scripts = ON** en el agente (paso 4.5). |
| "Llegué al límite de mensajes por hora" | Sube *Requests an hour* (paso 4.6). |
| No reacciona a "oye Jorge" | ¿Descargaste el modelo de voz? ¿Jarvis está en "nunca entran en suspensión"? Prueba con el botón **Probar ahora**. |
| Abre la isla pero no toca nada | Activa **Control del celular** (Accesibilidad). Samsung a veces la apaga después de actualizar la app. |
| Ver qué pasa en el servidor | `journalctl -u jarvis-bridge -f` |
| Reinstalar o cambiar la contraseña | Vuelve a correr el comando del paso 3. Para la contraseña: `cd /opt/jarvis/bridge && sudo -u openbot node server.mjs set-passphrase` |

## Seguridad, en corto

- Quien te escuche decir la contraseña puede repetirla. No la digas en público, y no guardes el PIN si te preocupa.
- El PIN nunca sale del celular. El servidor solo guarda un hash de la contraseña hablada.
- El puente solo es accesible por Tailscale, no desde internet.
- Los agentes de OpenBot tienen acceso total al servidor: no guardes ahí nada que no quieras que vean.
- OpenBot tiene licencia no comercial: para uso personal está bien, para venderlo no.
