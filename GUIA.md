# Guía completa: Jarvis con un servidor de OpenBot, todo desde el celular

Unos 20 minutos, solo con el Galaxy A54. No hace falta Termius, Tailscale ni instalar nada en el servidor.

```
 Celular (Jarvis)                                  Servidor de OpenBot (comprado en OpenBot)
 "oye Jorge" + contraseña ──webhook firmado──▶   routine "Jarvis" de Jorge
 isla, barritas, cursor   ◀──respuesta (ntfy)──  Jorge contesta y dice qué hacer en el celular
```

| Pieza | Para qué | Costo |
| --- | --- | --- |
| Servidor de OpenBot (plan Starter, Standard o Pro) | Donde viven Jorge y Claudia, encendido aunque tu PC esté apagada | El precio que muestre OpenBot |
| Suscripción de IA (Claude Pro/Max, ChatGPT Plus, etc.) | El "cerebro" de los agentes. OpenBot no trae IA propia | La que ya tengas |
| App **OpenBot** (Play Store) | Crear y manejar tus agentes | Gratis |
| **Jarvis.apk** | El asistente de voz con la isla | Gratis |

---

## Paso 1. OpenBot en el celular y comprar el servidor

1. Instala **OpenBot** desde la Play Store (de *nightly-labs*).
2. **Continue with email**: escribe tu correo y el código que te llega.
3. **Agregar servidor**: elige un plan y paga. Si la app de Android no te muestra la opción de compra, entra a **openbot.run/app** desde Chrome con el mismo correo: es la misma app en versión web, y la compra está en **Billing** (o en "Add server").
4. Abre el servidor. Te pedirá **conectar tu IA**: elige Claude (o la que tengas) e inicia sesión. Para Claude se abre una página y pegas el código de vuelta en la app.

## Paso 2. Crear a Jorge y a Claudia

En el servidor, crea cada agente describiéndolo, por ejemplo:
*"Crea un agente llamado Jorge, mi asistente personal, que hable en español"*.
Repite con Claudia. Ponles la foto que quieras.

## Paso 3. Instalar Jarvis

1. En Chrome abre **github.com/mikael496/jarvis-openbot/releases** y descarga **Jarvis.apk**.
2. Ábrelo. Samsung pedirá permitir que Chrome instale apps: **Ajustes › permitir de esta fuente**. Si Play Protect avisa, toca **Instalar de todas formas** (es tu app, no está en la tienda).
3. Abre **Jarvis**. En **1. Tu servidor** deja marcado **"Servidor de OpenBot"**.
4. Escribe **tu nombre** y tu **contraseña hablada** (una frase de varias palabras, por ejemplo *"la luna es de queso"*) y toca **Guardar nombre y contraseña**.

## Paso 4. Conectar cada agente con Jarvis

Para **Jorge** (y luego igual para Claudia):

1. En Jarvis escribe **Jorge** en *Nombre del agente* y toca **Copiar instrucciones para pegarle al agente**.
2. Abre **OpenBot**, entra al chat de **Jorge**, **pega** el texto y envíalo. Jorge crea una routine llamada "Jarvis" y aparece una **tarjeta con el enlace del webhook**.
3. En esa tarjeta toca **regenerar secreto** (el botón de las flechas) y **copia el secreto** (`whsec_…`). OpenBot lo muestra una sola vez.
4. Copia también el **enlace** de la tarjeta (empieza con `https://`).
5. Vuelve a Jarvis, pega el **enlace** y el **secreto** y toca **Agregar agente**.

El texto que copias trae un canal privado de respuestas con un nombre aleatorio. Por ahí Jorge le devuelve sus respuestas al celular. No lo compartas.

**Para que lea tus correos**: pídeselo a Jorge en OpenBot, por ejemplo *"Quiero que puedas leer mi Gmail.
Guíame para darte acceso por IMAP con una contraseña de aplicación"*. Las contraseñas de aplicación
se crean en *myaccount.google.com › Seguridad › Contraseñas de aplicaciones* (necesitas la verificación
en 2 pasos activa).

## Paso 5. Permisos y encender

En Jarvis, de arriba hacia abajo:

1. **Opciones**: (opcional) el **PIN del celular** para que pueda desbloquearlo. Queda cifrado solo en el teléfono. Toca **Guardar opciones**.
2. **Micrófono y notificaciones** → Permitir.
3. **Control del celular** → *Apps instaladas › Jarvis: control del celular* → Activar.
4. **Mostrar la isla sobre otras apps** → Permitir.
5. **Que la batería no la apague** → Permitir.
6. **Permitir aparecer en pantalla bloqueada** → Activar.
7. **Descargar modelo de voz** (40 MB, una sola vez, mejor con Wi-Fi).
8. **Foto** de cada agente: de ahí sale el color de las barritas y del cursor.
9. **Encender Jarvis**.

En el A54, además: **Ajustes › Batería › Límites de uso en segundo plano › Aplicaciones que nunca
entran en suspensión** › agrega **Jarvis**. Si no, One UI le quita el micrófono al rato.

## Paso 6. Probar

1. Di **"oye Jorge"**. Arriba aparece la isla con su foto.
2. Te pide la contraseña. Si la dices mal, entras en **modo visitante**: puedes conversar, pero no toca el celular ni da datos tuyos.
3. Pide algo: *"abre WhatsApp"*, *"abre el chat de mamá"*, *"¿qué correos tengo hoy?"*, *"recuerda que mañana tengo dentista"*.
4. Di **"gracias"** para cerrar. Tocar la isla la expande y mantenerla presionada la cierra.

**Ojo con la primera vez del día:** el servidor de OpenBot se duerme tras unos 15 minutos sin uso. Al
llamarlo, Jarvis lo despierta solo (la isla dice *"Despertando a Jorge…"*), pero esa primera
respuesta puede tardar de 1 a 3 minutos. Las siguientes son rápidas.

---

## Si algo falla

| Síntoma | Solución |
| --- | --- |
| "La firma no coincide" | El secreto no es el último que generaste. Regenéralo en la tarjeta de la routine y pégalo de nuevo (quita al agente y vuelve a agregarlo). |
| "El enlace del webhook ya no existe" | Se borró o se cambió la routine. Copia el enlace nuevo. |
| "No respondió a tiempo" | Abre el chat de Jorge en OpenBot y mira el historial de la routine "Jarvis". Revisa que haya usado el comando `curl` del final de las instrucciones. |
| Se queda en "Despertando…" | El servidor está apagado o sin plan activo. Ábrelo una vez en la app de OpenBot. |
| No reacciona a "oye Jorge" | ¿Descargaste el modelo de voz? ¿Jarvis está en "nunca entran en suspensión"? Prueba con **Probar ahora**. |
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
