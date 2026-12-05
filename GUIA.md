# Guía completa: Jarvis con un servidor de OpenBot, todo desde el celular

Unos 20 minutos, solo con el Galaxy A54. No hace falta Termius, Tailscale ni instalar nada en el servidor.

```
 Celular (Jarvis)                                  Servidor de OpenBot
 "oye <tu agente>" + frase  ──webhook──▶       tu agente de OpenBot
 esfera, isla, voz       ◀──respuesta (ntfy)──   Jarvis contesta y dice qué hacer en el celular
```

| Pieza | Para qué | Costo |
| --- | --- | --- |
| Servidor de OpenBot (plan Starter, Standard o Pro) | Donde vive tu agente Jarvis, encendido aunque tu PC esté apagada | El precio que muestre OpenBot |
| Suscripción de IA (Claude Pro/Max, ChatGPT Plus, etc.) | El "cerebro" de los agentes. OpenBot no trae IA propia | La que ya tengas |
| App **OpenBot** (Play Store) | Crear y manejar tus agentes | Gratis |
| **Jarvis.apk** | El asistente de voz con la isla | Gratis |

---

## Paso 1. OpenBot en el celular y comprar el servidor

1. Instala **OpenBot** desde la Play Store (de *nightly-labs*).
2. **Continue with email**: escribe tu correo y el código que te llega.
3. **Agregar servidor**: elige un plan y paga. Si la app de Android no te muestra la opción de compra, entra a **openbot.run/app** desde Chrome con el mismo correo: es la misma app en versión web, y la compra está en **Billing** (o en "Add server").
4. Abre el servidor. Te pedirá **conectar tu IA**: elige Claude (o la que tengas) e inicia sesión. Para Claude se abre una página y pegas el código de vuelta en la app.

## Paso 2. Tu agente

Sirve **el agente que ya tienes** en OpenBot, con el nombre que tenga. Solo si todavía no tienes
ninguno, crea uno (por ejemplo escribiendo *"Crea un agente llamado Jarvis, mi asistente personal, que hable en español"*).

## Paso 3. Instalar la app y dejar que Jarvis te guíe

1. En Chrome abre **github.com/mikael496/jarvis-openbot/releases** y descarga **Jarvis.apk**.
2. **Si ya tenías Jarvis instalado de antes del 5 de diciembre, desinstálalo primero** (mantén presionado el ícono › Desinstalar). Es una sola vez: desde ahora las versiones nuevas se instalan encima.
3. Ábrelo. Samsung pedirá permitir que Chrome instale apps: **Ajustes › permitir de esta fuente**. Si Play Protect avisa, toca **Instalar de todas formas**.
4. Abre **Jarvis** y toca **Empezar**. Desde ahí **Jarvis te habla y te pregunta**, una cosa por pantalla:
   - **¿Cómo te llamas?** Respóndele en voz alta.
   - **Tu frase secreta** (varias palabras, por ejemplo *"la luna es de queso"*). La dices dos veces.
   - **Permisos**: toca *Dar permisos* y Jarvis te lleva a cada uno. Activa el interruptor y regresa.
   - **¿Cómo se llama tu agente?** Dile el nombre del que ya tienes.
   - **Conectar tu agente**: Jarvis copia un mensaje solo. Toca *Abrir OpenBot*, entra al chat de tu agente y **pégalo**. Él crea una routine y aparece una tarjeta con un **enlace**. Cópialo. En la tarjeta toca **regenerar secreto** y copia el **secreto** (`whsec_…`). Vuelve a la app: **los lee sola** del portapapeles.
5. Mientras tanto Jarvis descarga su "oído" (40 MB, una sola vez) y al final dice **"Todo listo"**.

Siempre puedes tocar **🎤** para repetir o **Prefiero escribir** si no quieres hablar.

Al terminar ves la **pantalla de Jarvis**: una esfera animada. Toca la esfera para hablar ya, o mantenla
presionada para encender/apagar. Los ajustes están detrás del **⚙** de arriba (ahí está la foto del agente,
el PIN opcional y, en *Avanzado*, el modo VPS).

**Para que lea tus correos**: pídeselo a Jarvis en OpenBot, por ejemplo *"Quiero que puedas leer mi Gmail.
Guíame para darte acceso por IMAP con una contraseña de aplicación"*. Las contraseñas de aplicación
se crean en *myaccount.google.com › Seguridad › Contraseñas de aplicaciones* (necesitas la verificación
en 2 pasos activa).

## Paso 4. Un ajuste del A54

En el A54, además: **Ajustes › Batería › Límites de uso en segundo plano › Aplicaciones que nunca
entran en suspensión** › agrega **Jarvis**. Si no, One UI le quita el micrófono al rato.

## Paso 5. Probar

1. Di **"oye Jarvis"**. Arriba aparece la isla con su foto.
2. Te pide la contraseña. Si la dices mal, entras en **modo visitante**: puedes conversar, pero no toca el celular ni da datos tuyos.
3. Pide algo: *"abre WhatsApp"*, *"abre el chat de mamá"*, *"¿qué correos tengo hoy?"*, *"recuerda que mañana tengo dentista"*.
4. Di **"gracias"** para cerrar. Tocar la isla la expande y mantenerla presionada la cierra.

**Ojo con la primera vez del día:** el servidor de OpenBot se duerme tras unos 15 minutos sin uso. Al
llamarlo, Jarvis lo despierta solo (la isla dice *"Despertando a Jarvis…"*), pero esa primera
respuesta puede tardar de 1 a 3 minutos. Las siguientes son rápidas.

---

## Si algo falla

| Síntoma | Solución |
| --- | --- |
| "La firma no coincide" | El secreto no es el último que generaste. Regenéralo en la tarjeta de la routine y pégalo de nuevo (quita al agente y vuelve a agregarlo). |
| "El enlace del webhook ya no existe" | Se borró o se cambió la routine. Copia el enlace nuevo. |
| "No respondió a tiempo" | Abre el chat de Jarvis en OpenBot y mira el historial de la routine "Jarvis". Revisa que haya usado el comando `curl` del final de las instrucciones. |
| Se queda en "Despertando…" | El servidor está apagado o sin plan activo. Ábrelo una vez en la app de OpenBot. |
| No reacciona a "oye Jarvis" | ¿Descargaste el modelo de voz? ¿Jarvis está en "nunca entran en suspensión"? Toca la esfera para probar sin decir nada. |
| Abre la isla pero no toca nada | Activa **Control del celular** (Accesibilidad). Samsung a veces lo apaga al actualizar la app. |

## Seguridad, en corto

- Quien te escuche decir la contraseña puede repetirla. No la digas en público, y no guardes el PIN si te preocupa.
- La contraseña y el PIN se guardan cifrados solo en el celular.
- Las respuestas pasan por **ntfy.sh**, un servicio público de notificaciones, en un canal con nombre aleatorio. El celular solo acepta respuestas que traen el código del pedido que acaba de enviar. Aun así, el texto de las respuestas pasa por ese servicio: no le pidas a Jarvis que te lea en voz alta cosas muy privadas.
- Los agentes de OpenBot tienen acceso total a su servidor.
- OpenBot tiene licencia no comercial: para uso personal está bien, para venderlo no.

---

## Alternativa: VPS propio

Si prefieres tu propio servidor (por ejemplo, para que no se duerma), en Jarvis marca **"VPS propio
con el puente Jarvis"** y en el servidor (Ubuntu 24.04) corre:

```sh
curl -fsSL https://github.com/mikael496/jarvis-openbot/releases/download/latest/install-jarvis.sh | sudo bash
```

Instala OpenBot, el puente y Tailscale, y al final te da la URL y el token para la app. Más detalles en el [README](README.md).
