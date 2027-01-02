import assert from 'node:assert/strict';
import { spawn } from 'node:child_process';
import { once } from 'node:events';
import { test } from 'node:test';
import { setTimeout as sleep } from 'node:timers/promises';
import WebSocket from 'ws';

/** Server lengkap dengan adb tiruan: satu HP tercolok, MuMu mati. Diberi proses sendiri karena tidak pernah selesai. */
const SERVER = `
  import { openController } from ${JSON.stringify(new URL('../src/controller.js', import.meta.url).href)};
  const adb = {
    serial: '127.0.0.1:1',
    async startServer() {},
    async connect() { throw new Error('MuMu mati'); },
    async run(args) {
      if (args[2] === 'reverse') console.log('jembatan');
      return args[0] === 'devices' ? 'List of devices attached\\nHPTIRUAN\\tdevice\\n' : '';
    },
  };
  const controller = await openController({ adb, code: '0427', settings: { port: Number(process.argv[1]) } });
  console.log('terbuka');
  process.stdin.once('data', () => controller.start(() => {}));
`;

async function openServer(t, offset) {
  const port = 20_000 + ((process.pid + offset) % 20_000);
  const child = spawn(process.execPath, ['--input-type=module', '-e', SERVER, String(port)], { stdio: ['pipe', 'pipe', 'inherit'] });
  t.after(() => child.kill());
  await once(child.stdout, 'data');
  return { child, port };
}

test('kode bisa diminta lewat kabel setelah jembatan ke HP terpasang, dan tidak sebelumnya', async (t) => {
  const { child, port } = await openServer(t, 0);
  const ask = () => fetch(`http://127.0.0.1:${port}/kode`, { headers: { 'X-ML-Controller': 'kabel' } });
  assert.equal((await ask()).status, 503);
  child.stdin.write('mulai\n');
  // Pemeriksaan pertama menunggu daftar adaptor dari PowerShell, yang butuh beberapa detik.
  let response;
  for (let i = 0; i < 100; i++) {
    response = await ask();
    if (response.status !== 503) break;
    await sleep(200);
  }
  assert.equal(response.status, 200);
  assert.deepEqual(await response.json(), { kode: '0427' });
});

test('jembatan langsung dipasang lagi begitu HP yang lewat kabel terputus', async (t) => {
  const { child, port } = await openServer(t, 1);
  const bridged = [];
  child.stdout.on('data', (chunk) => {
    for (const _ of String(chunk).matchAll(/jembatan/g)) bridged.push(performance.now());
  });
  const hp = new WebSocket(`ws://127.0.0.1:${port}/?v=1&kode=0427`);
  await once(hp, 'open');
  child.stdin.write('mulai\n');
  while (bridged.length === 0) await sleep(50);
  await sleep(200);
  const before = bridged.length;
  const lostAt = performance.now();
  hp.terminate();
  await sleep(1000);
  assert.ok(bridged.length >= before + 2, `${bridged.length - before} kali dalam satu detik`);
  assert.ok(bridged[before] - lostAt < 250, `${bridged[before] - lostAt} ms`);
});
