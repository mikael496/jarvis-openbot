// Prueba de punta a punta con un OpenBot falso que imita la Local scripts API real.
import test from 'node:test';
import assert from 'node:assert/strict';
import http from 'node:http';
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import { createBridge, hashPassphrase, parseAnswer, normalize } from '../server.mjs';

function listen(server) {
  return new Promise((r) => server.listen(0, '127.0.0.1', () => r(server.address().port)));
}

async function startMockOpenBot(dir) {
  const token = 'secret-openbot-token';
  const agents = [{ id: 'a-jorge', name: 'Jorge', routines: [] }, { id: 'a-claudia', name: 'Claudia', routines: [] }];
  const deliveries = new Map();
  const received = [];
  let port;
  const server = http.createServer(async (req, res) => {
    const json = (s, o) => { res.writeHead(s, { 'Content-Type': 'application/json' }); res.end(JSON.stringify(o)); };
    if (req.headers.host !== `127.0.0.1:${port}` || req.headers.origin) return json(403, { error: 'host' });
    if (req.headers.authorization !== `Bearer ${token}`) return json(401, { error: 'token' });
    let raw = ''; for await (const c of req) raw += c;
    const m = req.url.match(/^\/v1\/agents(?:\/([^/]+)\/(messages|deliveries)(?:\/([^/]+))?)?$/);
    if (req.method === 'GET' && req.url === '/v1/agents') return json(200, agents);
    if (m && m[2] === 'messages' && req.method === 'POST') {
      const body = JSON.parse(raw); received.push({ agentId: m[1], ...body });
      const id = `d${deliveries.size + 1}`;
      const isGuest = body.text.includes('MODO VISITANTE');
      deliveries.set(id, {
        id, status: 'completed', turnId: 't', error: null,
        answer: isGuest
          ? 'Hola visitante. ```phone-actions\n[{"type":"open_app","name":"Gmail"}]\n```'
          : `Abriendo WhatsApp, ${m[1]}.\n\`\`\`phone-actions\n[{"type":"whatsapp_chat","name":"Mamá","message":"hola"}]\n\`\`\``,
      });
      return json(202, { messageId: 'm', deliveries: [{ id, recipientAgentId: m[1], status: 'queued', position: 0 }] });
    }
    if (m && m[2] === 'deliveries') return json(200, deliveries.get(m[3]));
    return json(404, {});
  });
  port = await listen(server);
  fs.writeFileSync(path.join(dir, 'url'), `http://127.0.0.1:${port}`);
  fs.writeFileSync(path.join(dir, 'token'), token);
  return { server, received };
}

test('normalize', () => {
  assert.equal(normalize('¡Oye, JORGE!'), 'oye jorge');
  assert.equal(normalize('La Luna es de Quéso.'), 'la luna es de queso');
});

test('parseAnswer quita acciones en modo visitante', () => {
  const a = 'Listo ```phone-actions\n[{"type":"unlock"},{"type":"open_url","url":"https://x"}]\n```';
  assert.equal(parseAnswer(a, 'owner').actions.length, 2);
  assert.deepEqual(parseAnswer(a, 'guest').actions.map((x) => x.type), ['open_url']);
  assert.equal(parseAnswer(a, 'guest').speech, 'Listo');
});

test('flujo completo: dueño y visitante', async () => {
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), 'ob-'));
  const mock = await startMockOpenBot(dir);
  const bridge = createBridge({
    host: '127.0.0.1', port: 0, appToken: 'app-token', passphraseHash: hashPassphrase('la luna es de queso'),
    sessionMinutes: 15, maxWrongAttempts: 5, lockoutMinutes: 10, waitSeconds: 5,
    openbotAutomationDir: dir, ownerName: 'Mikael', wakePrefixes: ['hey', 'oye'], aliases: {},
  });
  const port = await listen(bridge);
  const call = async (method, p, body, tok = 'app-token') => {
    const r = await fetch(`http://127.0.0.1:${port}${p}`, {
      method, headers: { Authorization: `Bearer ${tok}`, 'Content-Type': 'application/json' },
      body: body ? JSON.stringify(body) : undefined,
    });
    return { status: r.status, body: await r.json() };
  };
  try {
    assert.equal((await call('GET', '/agents', null, 'wrong')).status, 401);
    const agents = (await call('GET', '/agents')).body;
    assert.deepEqual(agents.map((a) => a.name), ['Jorge', 'Claudia']);
    assert.ok(agents[0].wakePhrases.includes('oye jorge'));

    const owner = (await call('POST', '/auth', { passphrase: 'La luna es de queso' })).body;
    assert.equal(owner.mode, 'owner');
    const r1 = (await call('POST', '/ask', { session: owner.session, agent: 'oye Jorge', text: 'abre el chat de mamá' })).body;
    assert.equal(r1.status, 'done');
    assert.equal(r1.agent, 'Jorge');
    assert.equal(r1.actions[0].type, 'whatsapp_chat');
    assert.match(r1.speech, /Abriendo WhatsApp/);
    assert.match(mock.received[0].text, /MODO DUEÑO/);

    const guest = (await call('POST', '/auth', { passphrase: 'no sé' })).body;
    assert.equal(guest.mode, 'guest');
    const r2 = (await call('POST', '/ask', { session: guest.session, agent: 'hey claudia', text: 'lee mis correos' })).body;
    assert.equal(r2.agent, 'Claudia');
    assert.equal(r2.actions.length, 0, 'el visitante no puede ejecutar acciones');
    assert.match(mock.received[1].text, /MODO VISITANTE/);

    assert.equal((await call('POST', '/ask', { session: 'x', agent: 'jorge', text: 'hola' })).status, 401);
    assert.equal((await call('POST', '/ask', { session: owner.session, agent: 'pedro', text: 'hola' })).status, 404);
  } finally {
    bridge.close(); mock.server.close();
  }
});
