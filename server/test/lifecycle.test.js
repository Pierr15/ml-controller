import assert from 'node:assert/strict';
import { EventEmitter, once } from 'node:events';
import { test } from 'node:test';
import { setTimeout as sleep } from 'node:timers/promises';
import WebSocket from 'ws';

import { Emulator } from '../src/emulator.js';
import { keepVideoReady, shutdown, watchScreenSize } from '../src/lifecycle.js';
import { PhoneServer } from '../src/phone-server.js';
import { FakeAdb } from './fake-adb.js';

test('server dihentikan saat jari ditahan: jari diangkat sebelum soket MuMu ditutup', async () => {
  const adb = new FakeAdb();
  await adb.listen();
  const emulator = new Emulator({ adb, serverFile: 'scrcpy-server-v3.3.4', retryMs: 20 });
  const phones = new PhoneServer({ code: '7305', emulator });
  const port = await phones.listen(0, '127.0.0.1');
  emulator.start();
  while (!emulator.ready) await once(emulator, 'status');

  const phone = new WebSocket(`ws://127.0.0.1:${port}/?v=1&kode=7305`);
  await once(phone, 'open');
  phone.send(Buffer.from('0102' + '000000000000' + '00018000ffff', 'hex'));
  while (adb.touches.length < 2) await sleep(5);

  const ended = once(adb.sockets[0], 'end');
  await shutdown({ phones, emulator });
  await ended;
  assert.deepEqual(adb.touches.slice(2), [[1, 0, 0, 0], [1, 1, 960, 1079]]);
  adb.device.close();
});

class FakePhones extends EventEmitter {
  connected = false;
  activeTouches = 0;
}

test('ukuran layar dibaca begitu HP tersambung, dan tidak pernah saat jari menempel', async () => {
  const phones = new FakePhones();
  let reads = 0;
  const emulator = { refreshSize: () => { reads += 1; } };
  const timer = watchScreenSize({ phones, emulator, everyMs: 300 });
  try {
    await sleep(320);
    assert.equal(reads, 0, 'tanpa HP');

    phones.connected = true;
    phones.emit('connected');
    assert.equal(reads, 1, 'langsung saat tersambung');

    phones.activeTouches = 1;
    await sleep(600);
    assert.equal(reads, 1, 'jari menempel');

    phones.activeTouches = 0;
    await sleep(300);
    assert.equal(reads, 2, 'giliran yang tertunda dikejar segera setelah jari diangkat');
  } finally {
    clearInterval(timer);
  }
});

test('proses video disiapkan hanya selama HP tersambung, MuMu siap, dan tidak sedang ditonton', () => {
  const phones = Object.assign(new EventEmitter(), { connected: false });
  const emulator = Object.assign(new EventEmitter(), { ready: true });
  const calls = [];
  const standby = { prepare: () => calls.push('siap'), drop: () => calls.push('buang') };
  const next = () => calls.splice(0).join();
  keepVideoReady({ phones, emulator, standby });

  phones.connected = true;
  phones.emit('connected');
  assert.equal(next(), 'siap');
  phones.emit('video', true);
  assert.equal(next(), '', 'yang menunggu sedang dipakai');
  phones.emit('video', false);
  assert.equal(next(), 'siap');
  emulator.ready = false;
  emulator.emit('status');
  assert.equal(next(), 'buang', 'berkas scrcpy-server akan ditulis ulang');
  emulator.ready = true;
  emulator.emit('status');
  assert.equal(next(), 'siap');
  phones.connected = false;
  phones.emit('disconnected');
  assert.equal(next(), 'buang');
});

test('selama video menyala ukuran layar hanya dibaca saat gambarnya berganti ukuran', async () => {
  const phones = Object.assign(new EventEmitter(), { connected: true, activeTouches: 0 });
  let reads = 0;
  const timer = watchScreenSize({ phones, emulator: { refreshSize: () => { reads += 1; } }, everyMs: 1 });
  try {
    phones.emit('video', true);
    phones.emit('screen');
    assert.equal(reads, 1);
    await sleep(600);
    assert.equal(reads, 1, 'tidak berkala');
    phones.activeTouches = 1;
    phones.emit('screen');
    assert.equal(reads, 1, 'menunggu jarinya diangkat');
    phones.activeTouches = 0;
    await sleep(300);
    assert.equal(reads, 2);
    phones.emit('video', false);
    await sleep(600);
    assert.ok(reads >= 3, 'berkala lagi tanpa video');
  } finally {
    clearInterval(timer);
  }
});

test('ukuran layar yang gagal dibaca selama video dicoba lagi', async () => {
  const phones = Object.assign(new EventEmitter(), { connected: true, activeTouches: 0 });
  let reads = 0;
  const timer = watchScreenSize({ phones, emulator: { refreshSize: async () => ++reads > 1 }, everyMs: 1 });
  try {
    phones.emit('video', true);
    phones.emit('screen');
    await sleep(900);
    assert.equal(reads, 2, 'berhenti setelah berhasil');
  } finally {
    clearInterval(timer);
  }
});

test('layar yang berputar selagi ukurannya dibaca, dibaca sekali lagi sesudahnya', async () => {
  const phones = Object.assign(new EventEmitter(), { connected: true, activeTouches: 0 });
  let running = 0;
  let most = 0;
  let reads = 0;
  const refreshSize = async () => {
    reads += 1;
    most = Math.max(most, ++running);
    await sleep(100);
    running -= 1;
    return true;
  };
  const timer = watchScreenSize({ phones, emulator: { refreshSize } });
  try {
    phones.emit('video', true);
    phones.emit('screen');
    await sleep(20);
    phones.emit('screen');
    await sleep(900);
    assert.equal(most, 1, 'tidak pernah bersamaan');
    assert.equal(reads, 2);
  } finally {
    clearInterval(timer);
  }
});

test('pengaturan video yang berubah mengganti proses yang menunggu, kecuali sedang ditonton', () => {
  const phones = Object.assign(new EventEmitter(), { connected: true });
  const emulator = Object.assign(new EventEmitter(), { ready: true });
  const calls = [];
  const standby = { drop: () => calls.push('buang'), prepare: () => calls.push('siapkan') };
  const renew = keepVideoReady({ phones, emulator, standby });

  renew();
  assert.deepEqual(calls.splice(0), ['buang', 'siapkan']);
  phones.emit('video', true);
  renew();
  assert.deepEqual(calls.splice(0), ['buang']);
  phones.connected = false;
  phones.emit('video', false);
  calls.length = 0;
  renew();
  assert.ok(!calls.includes('siapkan'), 'tanpa HP tidak ada yang disiapkan');
});
