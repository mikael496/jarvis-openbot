#!/usr/bin/env bash
# Instalador de Jarvis para OpenBot (servidor Ubuntu 24.04).
# Instala: OpenBot (si falta) + Jarvis Bridge + Tailscale, y te da la URL y el token para la app.
# Uso:  curl -fsSL <url de este archivo> | sudo bash
set -euo pipefail

say()  { printf '\n\033[1;36m==> %s\033[0m\n' "$*"; }
warn() { printf '\033[1;33m%s\033[0m\n' "$*"; }
ask()  { local v; read -r -p "$1" v < /dev/tty; printf '%s' "$v"; }

[ "$(id -u)" = 0 ] || { echo "Corre esto con sudo."; exit 1; }

# ---------- 1. OpenBot ----------
if ! command -v openbot >/dev/null 2>&1; then
  say "Instalando OpenBot (servidor sin pantalla)…"
  curl -fsSL https://raw.githubusercontent.com/nightly-labs/openbot/main/scripts/install-server.sh | bash
fi
if ! openbot status 2>/dev/null | grep -q 'Account: .*@'; then
  say "Inicia sesión en OpenBot con el MISMO correo que usas en la app del celular"
  openbot login < /dev/tty || true
fi

OB_USER="$(systemctl show -p User --value openbot.service 2>/dev/null || true)"
[ -n "$OB_USER" ] || OB_USER=openbot
OB_HOME="$(getent passwd "$OB_USER" | cut -d: -f6)"
say "OpenBot corre como el usuario: $OB_USER ($OB_HOME)"

# ---------- 2. Node + puente ----------
if ! command -v node >/dev/null 2>&1 || [ "$(node -p 'process.versions.node.split(".")[0]')" -lt 18 ]; then
  say "Instalando Node.js…"
  apt-get update -qq && apt-get install -y -qq nodejs >/dev/null
fi

say "Instalando Jarvis Bridge en /opt/jarvis/bridge…"
mkdir -p /opt/jarvis/bridge
base64 -d > /opt/jarvis/bridge/server.mjs <<'B64'
__SERVER_MJS_B64__
B64
cat > /opt/jarvis/bridge/package.json <<'JSON'
{ "name": "jarvis-bridge", "type": "module", "private": true }
JSON

# ---------- 3. Tailscale (conexión privada celular <-> servidor) ----------
if ! command -v tailscale >/dev/null 2>&1; then
  say "Instalando Tailscale…"
  curl -fsSL https://tailscale.com/install.sh | sh
fi
if ! tailscale ip -4 >/dev/null 2>&1; then
  say "Abre el enlace que sale abajo en tu celular e inicia sesión en Tailscale (misma cuenta que en el celular)"
  tailscale up
fi
TS_IP="$(tailscale ip -4 | head -n1)"

# ---------- 4. Configuración ----------
CFG=/opt/jarvis/bridge/config.json
if [ ! -f "$CFG" ]; then
  OWNER="$(ask '¿Cómo te llamas? (para que el agente sepa quién es el dueño): ')"
  TOKEN="$(head -c 32 /dev/urandom | base64 | tr -d '/+=' | head -c 43)"
  node -e '
    const [cfg, ip, token, owner] = process.argv.slice(1);
    require("fs").writeFileSync(cfg, JSON.stringify({
      host: ip, port: 8787, appToken: token, passphraseHash: "", ownerName: owner || "el dueño",
      openbotAutomationDir: process.argv[5],
      sessionMinutes: 15, maxWrongAttempts: 5, lockoutMinutes: 10, waitSeconds: 25,
      wakePrefixes: ["hey", "oye", "ok", "hola"], aliases: {}
    }, null, 2));
  ' "$CFG" "$TS_IP" "$TOKEN" "$OWNER" "$OB_HOME/.config/OpenBot/automation"
fi
chown -R "$OB_USER" /opt/jarvis
chmod 600 "$CFG"

if ! grep -q 'scrypt\$' "$CFG"; then
  say "Elige tu CONTRASEÑA HABLADA (una frase de varias palabras, ej. \"la luna es de queso\")"
  (cd /opt/jarvis/bridge && sudo -u "$OB_USER" node server.mjs set-passphrase < /dev/tty)
fi

# ---------- 5. Servicio ----------
cat > /etc/systemd/system/jarvis-bridge.service <<UNIT
[Unit]
Description=Jarvis Bridge (app de voz -> agentes de OpenBot)
After=network-online.target tailscaled.service openbot.service
Wants=network-online.target

[Service]
User=$OB_USER
WorkingDirectory=/opt/jarvis/bridge
ExecStart=$(command -v node) /opt/jarvis/bridge/server.mjs
Restart=always
RestartSec=3

[Install]
WantedBy=multi-user.target
UNIT
systemctl daemon-reload
systemctl enable --now jarvis-bridge >/dev/null
systemctl restart jarvis-bridge
sleep 2

TOKEN="$(node -p "require('$CFG').appToken")"
say "¡Listo! Pon esto en la app Jarvis del celular:"
echo
echo "   URL del puente:  http://$TS_IP:8787"
echo "   Token de la app: $TOKEN"
echo
if command -v qrencode >/dev/null 2>&1 || apt-get install -y -qq qrencode >/dev/null 2>&1; then
  echo "   (El token como QR, por si quieres escanearlo con la cámara y copiarlo:)"
  qrencode -t ANSIUTF8 "$TOKEN" || true
fi
warn "Falta en la app de OpenBot: en cada agente (Jorge, Claudia…) activa Permissions > Local scripts."
warn "Estado del puente: systemctl status jarvis-bridge   ·   Logs: journalctl -u jarvis-bridge -f"
