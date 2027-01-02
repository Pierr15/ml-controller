import assert from 'node:assert/strict';
import { spawn } from 'node:child_process';
import { once } from 'node:events';
import { mkdtempSync, readFileSync, rmSync } from 'node:fs';
import net from 'node:net';
import { tmpdir } from 'node:os';
import path from 'node:path';
import { afterEach, test } from 'node:test';
import { setTimeout as sleep } from 'node:timers/promises';
import { fileURLToPath } from 'node:url';
import WebSocket from 'ws';

const SCRIPT = fileURLToPath(new URL('../src/window.js', import.meta.url));
// adb sungguhan bisa menyentuh HP yang sedang tercolok, jadi tes ini berjalan tanpa adb dan tanpa MuMu.
const NO_ADB = path.join(path.dirname(SCRIPT), 'tidak-ada', 'adb.exe');
const NO_MUMU = '127.0.0.1:1';

let windows = [];
afterEach(() => {
  for (const window of windows) window.process.kill();
  windows = [];
});

/** Jendela tiruan: mengirim perintah dan menyimpan semua laporan server. */
class FakeWindow {
  reports = [];
  #waiting = [];
  #rest = '';

  constructor() {
    this.process = spawn(process.execPath, [SCRIPT], { stdio: ['pipe', 'pipe', 'inherit'] });
    this.exit = once(this.process, 'exit').then(([code]) => code);
    this.process.stdout.setEncoding('utf8').on('data', (chunk) => {
      const lines = (this.#rest + chunk).split('\n');
      this.#rest = lines.pop();
      for (const line of lines) this.reports.push(JSON.parse(line));
      this.#waiting = this.#waiting.filter((check) => !check());
    });
    windows.push(this);
  }

  send(command) {
    this.process.stdin.write(`${JSON.stringify(command)}\n`);
  }

  /** Laporan pertama yang cocok, dari yang sudah datang atau yang akan datang. */
  next(match) {
    return new Promise((resolve, reject) => {
      const timer = setTimeout(() => reject(new Error(`tidak ada laporan: ${match}`)), 20_000);
      const check = () => {
        const found = this.reports.find(match);
        if (!found) return false;
        clearTimeout(timer);
        resolve(found);
        return true;
      };
      if (!check()) this.#waiting.push(check);
    });
  }
}

async function freePort() {
  const probe = net.createServer().listen(0, '127.0.0.1');
  await once(probe, 'listening');
  const { port } = probe.address();
  probe.close();
  return port;
}

async function openWindow(extra = {}) {
  const window = new FakeWindow();
  const port = await freePort();
  window.send({ tipe: 'mulai', port, adb: NO_MUMU, adbExe: NO_ADB, ...extra });
  return { window, port, started: await window.next((r) => r.tipe === 'jalan') };
}

test('jalan walaupun adb.exe tidak ada, dengan kode yang diminta jendela', async () => {
  const { port, started } = await openWindow({ kode: '0427' });
  assert.deepEqual(started, { tipe: 'jalan', kode: '0427', port, adb: null });
});

test('tanpa kode, atau dengan kode yang rusak, server membuatnya sendiri', async () => {
  for (const kode of [undefined, null, '12', 'abcd']) {
    const { started } = await openWindow({ kode });
    assert.match(started.kode, /^\d{4}$/);
  }
});

test('HP yang tersambung dilaporkan dengan nama dan versinya, lalu alasan putusnya', async () => {
  const { window, port } = await openWindow({ kode: '0427' });
  const url = `ws://127.0.0.1:${port}/?v=1&kode=0427`;

  const phone = new WebSocket(`${url}&hp=OPPO%20A38&app=1.5.0`);
  const joined = await window.next((r) => r.tipe === 'hp' && r.tersambung);
  assert.deepEqual(joined, { tipe: 'hp', tersambung: true, nama: 'OPPO A38', versi: '1.5.0', lewat: 'debug' });
  phone.close(1000);
  assert.equal((await window.next((r) => r.tersambung === false)).sengaja, true);

  window.reports.length = 0;
  const old = new WebSocket(url);
  old.on('error', () => {});
  assert.equal((await window.next((r) => r.tersambung)).nama, null, 'aplikasi 1.4.0 tidak mengirim nama');
  old.terminate();
  assert.equal((await window.next((r) => r.tersambung === false)).sengaja, false);
});

test('putus yang tidak disengaja dicatat ke berkas yang diminta jendela', async (t) => {
  const dir = mkdtempSync(path.join(tmpdir(), 'mlc-'));
  t.after(() => rmSync(dir, { recursive: true, force: true }));
  const file = path.join(dir, 'catatan-sambungan.txt');
  const { window, port } = await openWindow({ kode: '0427', catatanSambungan: file });
  for (let i = 0; i < 2; i++) {
    window.reports.length = 0;
    const phone = new WebSocket(`ws://127.0.0.1:${port}/?v=1&kode=0427`);
    phone.on('error', () => {});
    await window.next((r) => r.tersambung);
    phone.terminate();
    await window.next((r) => r.tersambung === false);
  }
  const read = () => readFileSync(file, 'utf8').trim().split('\n').map((line) => line.slice(21));
  // Server melapor ke jendela dulu, baru menulis catatannya.
  for (let i = 0; i < 100 && read().length < 3; i++) await sleep(20);
  const lines = read();
  assert.equal(lines.length, 3);
  assert.equal(lines[0], 'HP terputus dari kabel');
  assert.match(lines[1], /^HP tersambung lagi lewat kabel setelah \d+,\d detik$/);
});

test('kode salah dilaporkan, dan sisa blokirnya ikut', async () => {
  const { window, port } = await openWindow({ kode: '0427' });
  for (let i = 0; i < 6; i++) {
    const phone = new WebSocket(`ws://127.0.0.1:${port}/?v=1&kode=7305`);
    phone.on('error', () => {});
    await new Promise((resolve) => phone.on('close', resolve));
  }
  assert.deepEqual(await window.next((r) => r.status === 401), { tipe: 'ditolak', status: 401, tunggu: 0 });
  assert.equal((await window.next((r) => r.status === 429)).tunggu, 30);
});

test('QR berupa bujur sangkar berisi 0 dan 1', async () => {
  const { window } = await openWindow();
  const { alamat, qr } = await window.next((r) => r.tipe === 'alamat');
  if (alamat.length === 0) return; // PC tanpa jaringan
  assert.ok(qr.length >= 21);
  for (const row of qr) assert.match(row, new RegExp(`^[01]{${qr.length}}$`));
});

test('pengaturan yang salah ditolak tanpa menghentikan server', async () => {
  const { window, port } = await openWindow({ kode: '0427' });
  window.send({ tipe: 'atur', videoSize: 99999 });
  assert.match((await window.next((r) => r.tipe === 'peringatan')).pesan, /videoSize harus angka/);
  window.process.stdin.write('bukan json\n');
  window.send({ tipe: 'atur', videoSize: 720, adb: '127.0.0.1:2' });
  await window.next((r) => r.tipe === 'mumu' && r.pesan.includes('127.0.0.1:2'));
  const phone = new WebSocket(`ws://127.0.0.1:${port}/?v=1&kode=0427`);
  await once(phone, 'open');
});

test('alamat MuMu yang datang selagi server disiapkan tidak hilang', async () => {
  const window = new FakeWindow();
  window.send({ tipe: 'mulai', port: await freePort(), adb: NO_MUMU, adbExe: NO_ADB });
  window.send({ tipe: 'atur', adb: '127.0.0.1:2' });
  await window.next((r) => r.tipe === 'mumu' && r.pesan.includes('127.0.0.1:2'));
});

test('port yang sudah dipakai dilaporkan sebelum berhenti', async () => {
  const { port } = await openWindow();
  const second = new FakeWindow();
  second.send({ tipe: 'mulai', port, adb: NO_MUMU, adbExe: NO_ADB });
  assert.equal((await second.next((r) => r.tipe === 'gagal')).sebab, 'port');
  assert.equal(await second.exit, 1);
});

test('berhenti sendiri kalau jendelanya hilang, dan HP diberi tahu dulu', async () => {
  const { window, port } = await openWindow({ kode: '0427' });
  const phone = new WebSocket(`ws://127.0.0.1:${port}/?v=1&kode=0427`);
  await once(phone, 'open');
  const closed = once(phone, 'close');
  window.process.stdin.end();
  assert.equal((await closed)[0], 1001);
  assert.equal(await window.exit, 0);

  const unused = new FakeWindow();
  unused.process.stdin.end();
  assert.equal(await unused.exit, 0, 'jendela yang tidak pernah memulai server');
});
