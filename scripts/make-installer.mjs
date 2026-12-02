// Genera install-jarvis.sh con server.mjs incrustado (un solo archivo para pegar o descargar).
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
const root = path.join(path.dirname(fileURLToPath(import.meta.url)), '..');
const b64 = fs.readFileSync(path.join(root, 'bridge/server.mjs')).toString('base64').replace(/(.{76})/g, '$1\n');
const tpl = fs.readFileSync(path.join(root, 'scripts/installer-template.sh'), 'utf8');
fs.writeFileSync(path.join(root, 'install-jarvis.sh'), tpl.replace('__SERVER_MJS_B64__', b64), { mode: 0o755 });
console.log('install-jarvis.sh generado');
