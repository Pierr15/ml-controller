import assert from 'node:assert/strict';
import { EventEmitter, once } from 'node:events';
import http from 'node:http';
import { networkInterfaces } from 'node:os';
import { afterEach, beforeEach, test } from 'node:test';
import { setTimeout as sleep } from 'node:timers/promises';
import WebSocket from 'ws';

import { CLOSE_REPLACED, PhoneServer } from '../src/phone-server.js';
import { CodeGuard } from '../src/session.js';

const CODE = '0427';
const WRONG = '7305';
const DOWN = 0;
const UP = 1;
const MOVE = 2;

class FakeEmulator extends EventEmitter {
  ready = true;
  sent = [];
  png = Buffer.from('89504e47', 'hex');

  describe() {
    return this.ready ? { siap: true, lebar: 1920, tinggi: 1080 } : { siap: false, pesan: 'MuMu mati' };
  }

  touch(...event) {
    this.sent.push(event);
  }

  typed = [];

  type(text) {
    this.typed.push(text);
  }

  pressKey(keycode) {
    this.typed.push(keycode);
  }

  async screenshot() {
    if (!this.ready) throw new Error('MuMu belum tersambung');
    return this.png;
  }
}

/** Klien yang menyimpan pesan sejak awal, supaya "halo" tidak terlewat. */
class Phone {
  texts = [];
  binaries = [];

  constructor(port, { kode = CODE, v = 1, path = '/', origin } = {}) {
    this.ws = new WebSocket(`ws://127.0.0.1:${port}${path}?v=${v}&kode=${kode}`, { origin });
    this.ws.on('message', (data, isBinary) => {
      if (isBinary) this.binaries.push(data);
      else this.texts.push(JSON.parse(data));
    });
    this.closed = new Promise((resolve) => {
      this.ws.on('close', (code) => resolve(code));
    });
    this.status = new Promise((resolve) => {
      this.ws.on('open', () => resolve(101));
      this.ws.on('unexpected-response', (_req, res) => {
        this.retryAfter = res.headers['retry-after'];
        res.resume();
        resolve(res.statusCode);
      });
      this.ws.on('error', () => {});
    });
  }

  touch(...items) {
    const b = Buffer.alloc(2 + items.length * 6);
    b[0] = 1;
    b[1] = items.length;
    items.forEach(([action, id, x, y], i) => {
      b[2 + i * 6] = action;
      b[3 + i * 6] = id;
      b.writeUInt16BE(x, 4 + i * 6);
      b.writeUInt16BE(y, 6 + i * 6);
    });
    this.ws.send(b);
  }
}

async function until(check, what) {
  for (let i = 0; i < 200; i++) {
    if (check()) return;
    await sleep(5);
  }
  assert.fail(`tidak terjadi dalam 1 detik: ${what}`);
}

let emulator;
let server;
let port;

async function startServer(options = {}) {
  emulator = new FakeEmulator();
  server = new PhoneServer({ code: CODE, emulator, ...options });
  port = await server.listen(0, '127.0.0.1');
}

beforeEach(() => startServer());
afterEach(() => server.close());

test('kode benar diterima dan langsung mendapat keadaan MuMu', async () => {
  const phone = new Phone(port);
  assert.equal(await phone.status, 101);
  await until(() => phone.texts.length > 0, 'halo');
  assert.deepEqual(phone.texts[0], { tipe: 'halo', versi: 1, video: false, keyboard: false, mumu: { siap: true, lebar: 1920, tinggi: 1080 } });
});

test('kode dengan spasi di ujungnya tetap diterima', async () => {
  assert.equal(await new Phone(port, { kode: `${CODE}%20` }).status, 101);
});

test('kode salah, kosong, tanpa nol di depan, atau kepanjangan ditolak 401 dan tidak pernah tersambung', async () => {
  for (const kode of [WRONG, '', CODE.slice(1), `${CODE}0`]) {
    assert.equal(await new Phone(port, { kode }).status, 401, `kode "${kode}"`);
  }
  assert.equal(server.connected, false);
});

test('versi protokol lain ditolak 426', async () => {
  assert.equal(await new Phone(port, { v: 2 }).status, 426);
});

test('lima kode salah memblokir alamat itu, juga untuk kode yang benar', async () => {
  await server.close();
  let now = 0;
  await startServer({ guard: new CodeGuard({ now: () => now }) });
  for (let i = 0; i < 5; i++) assert.equal(await new Phone(port, { kode: WRONG }).status, 401);
  assert.equal(await new Phone(port).status, 429);
  now = 29_999;
  assert.equal(await new Phone(port).status, 429);
  now = 30_000;
  assert.equal(await new Phone(port).status, 101);
});

test('lama tunggu dikirim di Retry-After dan di peristiwa rejected, dibulatkan ke atas', async () => {
  await server.close();
  let blockedMs = 0;
  await startServer({ guard: { blockedFor: () => blockedMs, fail() {}, clear() {} } });
  const rejected = [];
  server.on('rejected', (...event) => rejected.push(event));

  const wrong = new Phone(port, { kode: WRONG });
  assert.equal(await wrong.status, 401);
  assert.equal(wrong.retryAfter, undefined);
  for (const [ms, seconds] of [[60_000, 60], [59_001, 60], [1, 1]]) {
    blockedMs = ms;
    const phone = new Phone(port);
    assert.equal(await phone.status, 429);
    assert.equal(phone.retryAfter, String(seconds));
  }
  assert.deepEqual(rejected, [
    ['127.0.0.1', 401, 0], ['127.0.0.1', 429, 60], ['127.0.0.1', 429, 60], ['127.0.0.1', 429, 1],
  ]);
});

test('halaman web di peramban ditolak 403, juga dengan kode yang benar, dan tidak dihitung salah', async () => {
  for (let i = 0; i < 6; i++) {
    assert.equal(await new Phone(port, { origin: 'https://contoh.id', kode: WRONG }).status, 403);
  }
  assert.equal(await new Phone(port, { origin: 'null' }).status, 403);
  assert.equal(await new Phone(port).status, 101);
});

/** Permintaan tombol Kabel USB; [headers] yang undefined tidak dikirim. */
async function askCode({ host = '127.0.0.1', path = '/kode', method = 'GET', headers = {} } = {}) {
  const all = { Host: `127.0.0.1:${port}`, 'X-ML-Controller': 'kabel', ...headers };
  const sent = Object.fromEntries(Object.entries(all).filter(([, value]) => value !== undefined));
  const request = http.request({ host, port, path, method, headers: sent, agent: false }).end();
  const [response] = await once(request, 'response');
  let body = '';
  for await (const chunk of response) body += chunk;
  return { status: response.statusCode, headers: response.headers, body };
}

test('permintaan HTTP biasa tidak membocorkan kode', async () => {
  await server.close();
  await startServer({ cableReady: () => true });
  const response = await fetch(`http://127.0.0.1:${port}/`);
  assert.equal(response.status, 404);
  assert.doesNotMatch(await response.text(), new RegExp(CODE));
});

test('HP yang tercolok mendapat kodenya, dan kode itu langsung bisa dipakai', async () => {
  await server.close();
  await startServer({ cableReady: () => true });
  const { status, headers, body } = await askCode();
  assert.equal(status, 200);
  assert.equal(headers['cache-control'], 'no-store');
  assert.deepEqual(JSON.parse(body), { kode: CODE });
  assert.equal(await new Phone(port, { kode: JSON.parse(body).kode }).status, 101);
});

test('selama belum ada HP yang tercolok, kodenya ditahan dan HP disuruh mencoba lagi', async () => {
  await server.close();
  let plugged = false;
  await startServer({ cableReady: () => plugged });
  assert.deepEqual(await askCode().then(({ status, body }) => [status, body]), [503, '']);
  plugged = true;
  assert.equal((await askCode()).status, 200);
});

test('halaman web dan permintaan yang tidak lengkap tidak mendapat kode', async () => {
  await server.close();
  await startServer({ cableReady: () => true });
  const refused = {
    'tanpa header khusus': { headers: { 'X-ML-Controller': undefined } },
    'dari halaman web': { headers: { Origin: 'https://contoh.id' } },
    'dari halaman tanpa asal': { headers: { Origin: 'null' } },
    'situs yang diarahkan ke 127.0.0.1': { headers: { Host: `contoh.id:${port}` } },
    'situs yang namanya mirip': { headers: { Host: `127.0.0.1.contoh.id:${port}` } },
    'pertanyaan izin dari peramban': { method: 'OPTIONS' },
    'cara lain': { method: 'POST' },
    'alamat lain': { path: '/kode/' },
  };
  for (const [name, request] of Object.entries(refused)) {
    const { status, headers, body } = await askCode(request);
    assert.equal(status, 404, name);
    assert.doesNotMatch(body, new RegExp(CODE), name);
    assert.equal(headers['access-control-allow-origin'], undefined, name);
  }
});

test('perangkat di jaringan tidak mendapat kode, walaupun ada HP yang tercolok', async (t) => {
  const lan = Object.values(networkInterfaces()).flat().find((entry) => entry.family === 'IPv4' && !entry.internal);
  if (!lan) {
    t.skip('PC ini tidak punya alamat jaringan');
    return;
  }
  await server.close();
  server = new PhoneServer({ code: CODE, emulator, cableReady: () => true });
  port = await server.listen(0, lan.address);
  const { status, body } = await askCode({ host: lan.address });
  assert.equal(status, 404);
  assert.doesNotMatch(body, new RegExp(CODE));
});

test('kode yang diminta lewat kabel membuka blokir karena salah ketik', async () => {
  await server.close();
  await startServer({ cableReady: () => true });
  for (let i = 0; i < 5; i++) assert.equal(await new Phone(port, { kode: WRONG }).status, 401);
  assert.equal(await new Phone(port).status, 429);
  assert.equal((await askCode()).status, 200);
  assert.equal(await new Phone(port).status, 101);
});

test('sentuhan dari dua jari diteruskan sesuai urutan', async () => {
  const phone = new Phone(port);
  await phone.status;
  phone.touch([DOWN, 0, 100, 200]);
  phone.touch([DOWN, 1, 300, 400], [MOVE, 0, 110, 200]);
  phone.touch([UP, 1, 300, 400]);
  await until(() => emulator.sent.length === 4, '4 sentuhan');
  assert.deepEqual(emulator.sent, [[DOWN, 0, 100, 200], [DOWN, 1, 300, 400], [MOVE, 0, 110, 200], [UP, 1, 300, 400]]);
});

test('koneksi putus melepas semua sentuhan', async () => {
  const phone = new Phone(port);
  await phone.status;
  phone.touch([DOWN, 0, 1, 2], [DOWN, 3, 5, 6]);
  await until(() => emulator.sent.length === 2, 'jari turun');
  phone.ws.terminate();
  await until(() => emulator.sent.length === 4, 'jari dilepas');
  assert.deepEqual(emulator.sent.slice(2), [[UP, 0, 1, 2], [UP, 3, 5, 6]]);
  await until(() => !server.connected, 'server melupakan HP');
});

test('permintaan lepas semua dari HP (aplikasi diminimalkan)', async () => {
  const phone = new Phone(port);
  await phone.status;
  phone.touch([DOWN, 0, 1, 2]);
  phone.ws.send(Buffer.from([2]));
  await until(() => emulator.sent.length === 2, 'jari dilepas');
  assert.deepEqual(emulator.sent[1], [UP, 0, 1, 2]);
});

test('HP yang diam dianggap putus walaupun soketnya masih terbuka', async () => {
  await server.close();
  await startServer({ silentMs: 60, deadMs: 240 });
  const phone = new Phone(port);
  await phone.status;
  phone.touch([DOWN, 0, 1, 2]);
  await until(() => emulator.sent.length === 2, 'jari dilepas karena diam');
  assert.deepEqual(emulator.sent[1], [UP, 0, 1, 2]);
  assert.equal(server.connected, true);
  await until(() => phone.texts.some((m) => m.tipe === 'lepas'), 'HP diberi tahu');

  phone.touch([MOVE, 0, 9, 9]);
  await sleep(30);
  assert.equal(emulator.sent.length, 2, 'geser setelah dilepas tidak boleh menghidupkan jari');

  assert.equal(await phone.closed, 1006);
  await until(() => !server.connected, 'server melupakan HP');
});

test('HP yang diam dua kali dilepas dua kali', async () => {
  await server.close();
  await startServer({ silentMs: 60, deadMs: 2000 });
  const phone = new Phone(port);
  await phone.status;
  for (const round of [1, 2]) {
    phone.touch([DOWN, 0, round, round]);
    await until(() => emulator.sent.length === round * 2, `jari dilepas ke-${round}`);
    assert.deepEqual(emulator.sent.at(-1), [UP, 0, round, round]);
  }
});

test('ping menjaga sentuhan yang ditahan dan dijawab dengan token yang sama', async () => {
  await server.close();
  await startServer({ silentMs: 80, deadMs: 300 });
  const phone = new Phone(port);
  await phone.status;
  phone.touch([DOWN, 0, 1, 2]);
  for (let i = 0; i < 10; i++) {
    phone.ws.send(Buffer.from([3, 0, 0, 0, 0, 0, 0, 0, i]));
    await sleep(20);
  }
  assert.deepEqual(emulator.sent, [[DOWN, 0, 1, 2]]);
  assert.equal(phone.binaries[0].toString('hex'), '830000000000000000');
});

test('HP baru mengambil alih; sentuhan HP lama dilepas dan ditutup 4001', async () => {
  const first = new Phone(port);
  await first.status;
  first.touch([DOWN, 0, 1, 2]);
  await until(() => emulator.sent.length === 1, 'jari HP lama turun');

  const second = new Phone(port);
  await second.status;
  assert.equal(await first.closed, CLOSE_REPLACED);
  assert.deepEqual(emulator.sent, [[DOWN, 0, 1, 2], [UP, 0, 1, 2]]);
  assert.equal(server.connected, true);

  second.touch([DOWN, 0, 7, 7]);
  await until(() => emulator.sent.length === 3, 'HP baru bisa menyentuh');
});

test('pesan yang masih datang dari HP lama setelah diambil alih diabaikan', async () => {
  const first = new Phone(port);
  await first.status;
  first.ws.pause(); // HP lama belum membaca penutupan, jadi masih menganggap dirinya tersambung
  await new Phone(port).status;
  first.touch([DOWN, 0, 1, 2]);
  await sleep(50);
  assert.deepEqual(emulator.sent, []);
  first.ws.resume();
  assert.equal(await first.closed, CLOSE_REPLACED);
});

test('MuMu hilang: catatan jari dikosongkan dan HP diberi tahu', async () => {
  const phone = new Phone(port);
  await phone.status;
  phone.touch([DOWN, 0, 1, 2]);
  await until(() => emulator.sent.length === 1, 'jari turun');

  emulator.ready = false;
  emulator.emit('status');
  await until(() => phone.texts.some((m) => m.tipe === 'mumu'), 'status MuMu');
  assert.deepEqual(phone.texts.slice(1), [{ tipe: 'lepas' }, { tipe: 'mumu', siap: false, pesan: 'MuMu mati' }]);
  phone.touch([MOVE, 0, 5, 5], [DOWN, 1, 5, 5]);

  await sleep(30);
  assert.equal(emulator.sent.length, 1, 'tidak ada sentuhan selama MuMu mati');
  assert.equal(server.activeTouches, 0);
});

test('screenshot dikirim biner, kegagalan dikirim sebagai pesan', async () => {
  const phone = new Phone(port);
  await phone.status;
  phone.ws.send(JSON.stringify({ tipe: 'screenshot' }));
  await until(() => phone.binaries.length === 1, 'screenshot');
  assert.equal(phone.binaries[0].toString('hex'), '8489504e47');

  emulator.ready = false;
  phone.ws.send(JSON.stringify({ tipe: 'screenshot' }));
  await until(() => phone.texts.some((m) => m.tipe === 'screenshot_gagal'), 'pesan gagal');
});

test('ketikan diteruskan, lalu Enter kalau diminta', async () => {
  const phone = new Phone(port);
  await phone.status;
  const say = (message) => phone.ws.send(JSON.stringify(message));
  say({ tipe: 'ketik', teks: 'gg, wp! "ok"', enter: true });
  say({ tipe: 'ketik', teks: 'lagi' });
  say({ tipe: 'hapus' });
  await until(() => emulator.typed.length === 4, 'ketikan');
  assert.deepEqual(emulator.typed, ['gg, wp! "ok"', 66, 'lagi', 67]);
});

test('huruf yang tidak ada di keyboard biasa dibuang, dan isi yang salah bentuk diabaikan', async () => {
  const phone = new Phone(port);
  await phone.status;
  for (const teks of [5, null, 'a\n\u0000é😀b', 'x'.repeat(300)]) phone.ws.send(JSON.stringify({ tipe: 'ketik', teks }));
  await until(() => emulator.typed.length === 2, 'ketikan');
  assert.deepEqual(emulator.typed, ['ab', 'x'.repeat(200)]);
});

test('HP diberi tahu saat MuMu meminta keyboard, juga HP yang baru mengambil alih', async () => {
  await server.close();
  const keyboard = Object.assign(new EventEmitter(), { open: false });
  await startServer({ keyboard });
  const asks = (phone) => phone.texts.filter((m) => m.tipe === 'keyboard').map((m) => m.buka);

  const first = new Phone(port);
  await until(() => first.texts.length > 0, 'halo');
  assert.equal(first.texts[0].keyboard, true);
  keyboard.open = true;
  keyboard.emit('open', true);
  await until(() => asks(first).length === 1, 'keyboard dibuka');

  const second = new Phone(port);
  await until(() => asks(second).length === 1, 'keyboard yang sudah terbuka');
  keyboard.open = false;
  keyboard.emit('open', false);
  await until(() => asks(second).length === 2, 'keyboard ditutup');
  assert.deepEqual([asks(first), asks(second)], [[true], [true, false]]);
});

test('pesan rusak menutup koneksi dan melepas sentuhan', async () => {
  const phone = new Phone(port);
  await phone.status;
  phone.touch([DOWN, 0, 1, 2]);
  phone.ws.send(Buffer.from([0x55]));
  assert.equal(await phone.closed, 1002);
  await until(() => emulator.sent.length === 2, 'jari dilepas');
});

test('menutup server melepas sentuhan', async () => {
  const phone = new Phone(port);
  await phone.status;
  phone.touch([DOWN, 0, 1, 2]);
  await until(() => emulator.sent.length === 1, 'jari turun');
  await server.close();
  assert.deepEqual(emulator.sent[1], [UP, 0, 1, 2]);
  assert.equal(await phone.closed, 1001);
  await startServer();
});

test('port yang sudah dipakai melempar EADDRINUSE', async () => {
  const other = new PhoneServer({ code: CODE, emulator: new FakeEmulator() });
  await assert.rejects(other.listen(port, '127.0.0.1'), { code: 'EADDRINUSE' });
});

class FakeVideo extends EventEmitter {
  started = false;
  stopped = false;

  start() {
    this.started = true;
  }

  stop() {
    this.stopped = true;
  }
}

/** Server dengan video palsu, HP yang tersambung, dan catatan video yang pernah dibuat. */
async function startWithVideo(options = {}) {
  await server.close();
  const videos = [];
  await startServer({
    createVideo: () => {
      videos.push(new FakeVideo());
      return videos.at(-1);
    },
    ...options,
  });
  const phone = new Phone(port);
  await phone.status;
  const watch = async () => {
    const viewer = new Phone(port, { path: '/video' });
    assert.equal(await viewer.status, 101);
    return viewer;
  };
  return { videos, phone, watch };
}

test('video dikirim lewat koneksi kedua dan tidak mengganti HP yang tersambung', async () => {
  const { videos, phone, watch } = await startWithVideo();
  await until(() => phone.texts.length > 0, 'halo');
  assert.equal(phone.texts[0].video, true);

  const viewer = await watch();
  assert.equal(videos[0].started, true);
  videos[0].emit('size', { width: 1280, height: 720 });
  videos[0].emit('packet', { config: true, key: false, data: Buffer.from('aa', 'hex') });
  videos[0].emit('packet', { config: false, key: true, data: Buffer.from('bbcc', 'hex') });
  videos[0].emit('packet', { config: false, key: false, data: Buffer.from('dd', 'hex') });
  await until(() => viewer.binaries.length === 3, 'tiga paket');
  assert.deepEqual(viewer.texts, [{ tipe: 'video', lebar: 1280, tinggi: 720 }]);
  assert.deepEqual(viewer.binaries.map((b) => b.toString('hex')), ['8502aa', '8501bbcc', '8500dd']);

  phone.touch([DOWN, 0, 1, 2]);
  await until(() => emulator.sent.length === 1, 'sentuhan tetap jalan');
});

test('video ditolak tanpa kode yang benar, tanpa HP, dan di server tanpa video', async () => {
  assert.equal(await new Phone(port, { path: '/video' }).status, 409, 'tanpa HP');
  await new Phone(port).status;
  assert.equal(await new Phone(port, { path: '/video' }).status, 409, 'server tanpa video');

  const { videos, phone } = await startWithVideo();
  assert.equal(await new Phone(port, { path: '/video', kode: WRONG }).status, 401);
  assert.deepEqual(videos, []);
  assert.equal(phone.ws.readyState, WebSocket.OPEN);
});

test('kode yang ditebak lewat /video ikut dihitung dan diblokir', async () => {
  for (let i = 0; i < 5; i++) assert.equal(await new Phone(port, { path: '/video', kode: WRONG }).status, 401);
  assert.equal(await new Phone(port, { path: '/video' }).status, 429);
  assert.equal(await new Phone(port).status, 429);
});

test('video berhenti saat penontonnya pergi, HP putus, atau penonton baru datang', async () => {
  const { videos, phone, watch } = await startWithVideo();
  const first = await watch();
  first.ws.close();
  await until(() => videos[0].stopped, 'penonton pergi');

  const second = await watch();
  const third = await watch();
  assert.equal(await second.closed, 1000);
  assert.equal(videos[1].stopped, true);
  assert.equal(videos[2].stopped, false);

  phone.ws.terminate();
  assert.equal(await third.closed, 1000);
  assert.equal(videos[2].stopped, true);
});

test('video yang gagal dilaporkan ke HP; kontrolnya tetap tersambung', async () => {
  const { videos, phone, watch } = await startWithVideo();
  const viewer = await watch();
  videos[0].emit('end', 'MuMu tidak bisa membuat video H.264');
  assert.equal(await viewer.closed, 1000);
  assert.deepEqual(viewer.texts, [{ tipe: 'video_gagal', pesan: 'MuMu tidak bisa membuat video H.264' }]);
  assert.equal(phone.ws.readyState, WebSocket.OPEN);

  const other = await watch();
  emulator.ready = false;
  emulator.emit('status');
  assert.equal(await other.closed, 1000);
  assert.equal(videos[1].stopped, true);

  const early = await watch();
  assert.equal(await early.closed, 1000);
  assert.equal(videos[2].started, false, 'tidak dimulai selama MuMu mati');
});

test('video HP yang putus baru dihentikan setelah HP-nya dianggap pergi', async () => {
  const { phone, watch } = await startWithVideo();
  await watch();
  const seen = [];
  server.on('video', (on) => { if (!on) seen.push(server.connected); });
  phone.ws.terminate();
  await until(() => seen.length === 1, 'video berhenti');
  assert.deepEqual(seen, [false], 'supaya tidak ada proses video baru yang disiapkan untuk HP yang sudah pergi');
});

test('gambar yang lama telat dilaporkan ke pemakai server', async () => {
  const { videos, watch } = await startWithVideo();
  await watch();
  const late = once(server, 'late', { signal: AbortSignal.timeout(3000) });
  const show = (age) => videos[0].emit('packet', {
    config: false, key: true, capturedAt: performance.now() - age, data: Buffer.from('aa', 'hex'),
  });
  show(0);
  for (let i = 0; i < 12; i++) {
    show(200);
    await sleep(40);
  }
  show(0);
  const [{ worstMs }] = await late;
  assert.ok(worstMs > 150, String(worstMs));
});

test('nama HP dibersihkan dan dipendekkan, versi yang bukan angka diabaikan', async () => {
  const seen = [];
  server.on('connected', (_ip, about) => seen.push(about));
  const query = (name, version) => `&hp=${encodeURIComponent(name)}&app=${encodeURIComponent(version)}`;
  await new Phone(port, { kode: CODE + query(' OPPO\u0000 A38\n', '1.5.0') }).status;
  await new Phone(port, { kode: CODE + query('x'.repeat(500), '1.5.0; calc') }).status;
  await new Phone(port, { kode: CODE }).status;
  assert.deepEqual(seen, [
    { name: 'OPPO A38', version: '1.5.0', via: '127.0.0.1' },
    { name: 'x'.repeat(40), version: null, via: '127.0.0.1' },
    { name: null, version: null, via: '127.0.0.1' },
  ]);
});
