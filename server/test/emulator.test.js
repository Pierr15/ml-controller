import assert from 'node:assert/strict';
import { once } from 'node:events';
import net from 'node:net';
import { afterEach, beforeEach, test } from 'node:test';
import { setTimeout as sleep } from 'node:timers/promises';

import { Emulator } from '../src/emulator.js';
import { FakeAdb } from './fake-adb.js';

let adb;
let emulator;

beforeEach(async () => {
  adb = new FakeAdb();
  await adb.listen();
  emulator = new Emulator({ adb, serverFile: 'scrcpy-server-v3.3.4', retryMs: 20 });
});

afterEach(async () => {
  for (const socket of adb.sockets) socket.destroy();
  await emulator.stop();
  adb.device.close();
});

async function waitReady() {
  while (!emulator.ready) await once(emulator, 'status', { signal: AbortSignal.timeout(2000) });
}

test('mencoba ulang sampai byte pembuka diterima, lalu siap', async () => {
  emulator.start();
  await waitReady();
  assert.deepEqual(emulator.describe(), { siap: true, lebar: 1920, tinggi: 1080 });
  assert.equal(adb.calls.at(-1), 'removeForward');
});

test('scrcpy-server dijalankan dalam mode kontrol saja dengan scid yang sama seperti nama soket', async () => {
  emulator.start();
  await waitReady();
  const args = adb.shellArgs.join(' ');
  assert.match(args, /app_process \/ com\.genymobile\.scrcpy\.Server 3\.3\.4 /);
  for (const option of ['tunnel_forward=true', 'video=false', 'audio=false', 'control=true']) {
    assert.ok(adb.shellArgs.includes(option), option);
  }
  const scid = args.match(/scid=([0-9a-f]{8})/)[1];
  assert.ok(parseInt(scid, 16) <= 0x7fffffff, 'scid harus 31 bit');
  assert.ok(adb.calls.includes(`forward scrcpy_${scid}`));
});

test('pecahan layar diubah ke piksel dan tidak pernah keluar layar', async () => {
  emulator.start();
  await waitReady();
  emulator.touch(0, 5, 0, 0);
  emulator.touch(2, 5, 32768, 32768);
  emulator.touch(1, 5, 65535, 65535);
  while (adb.received.length < 96) await sleep(5);

  const read = (i) => {
    const m = adb.received.subarray(i * 32, (i + 1) * 32);
    return {
      type: m[0], action: m[1], id: m.readBigUInt64BE(2), x: m.readInt32BE(10), y: m.readInt32BE(14),
      w: m.readUInt16BE(18), h: m.readUInt16BE(20), pressure: m.readUInt16BE(22),
    };
  };
  const base = { type: 2, id: 5n, w: 1920, h: 1080 };
  assert.deepEqual(read(0), { ...base, action: 0, x: 0, y: 0, pressure: 0xffff });
  assert.deepEqual(read(1), { ...base, action: 2, x: 960, y: 540, pressure: 0xffff });
  assert.deepEqual(read(2), { ...base, action: 1, x: 1919, y: 1079, pressure: 0 });
});

test('tulisan dan tombol keyboard dikirim berurutan; tulisan kosong tidak dikirim', async () => {
  emulator.type('terlalu cepat');
  emulator.start();
  await waitReady();
  emulator.type('');
  emulator.type('gg');
  emulator.pressKey(66);
  while (adb.received.length < 7 + 28) await sleep(5);
  const key = (action) => `00${action}0000004200000000${'00000000'}`;
  assert.equal(adb.received.toString('hex'), '01000000026767' + key('00') + key('01'));
});

test('soket putus: status turun, lalu menyambung ulang sendiri', async () => {
  emulator.start();
  await waitReady();
  adb.sockets[0].destroy();
  await once(emulator, 'status');
  assert.deepEqual(emulator.describe(), { siap: false, pesan: 'Sambungan ke MuMu terputus' });
  assert.equal(adb.killed, true);
  await waitReady();
  assert.equal(adb.sockets.length, 2);
});

for (const [name, kill] of [['ditutup', (socket) => socket.end()], ['direset', (socket) => socket.resetAndDestroy()]]) {
  test(`soket ${name} tepat setelah jabat tangan: sesi diulang, server tidak macet atau berhenti`, async () => {
    adb.duringRemoveForward = async () => {
      adb.duringRemoveForward = null;
      kill(adb.sockets[0]);
      await sleep(40);
    };
    emulator.start();
    await waitReady();
    assert.equal(adb.sockets.length, 2);
    emulator.touch(0, 0, 0, 0);
    while (adb.touches.length < 1) await sleep(5);
  });
}

test('jari yang tertinggal di sesi lama dibatalkan dengan susunan slot yang sama', async () => {
  emulator.start();
  await waitReady();
  emulator.touch(0, 3, 0, 0); // slot 0
  emulator.touch(0, 7, 32768, 32768); // slot 1
  emulator.touch(0, 9, 0, 0); // slot 2
  emulator.touch(1, 3, 0, 0); // slot 0 kosong lagi
  emulator.touch(2, 9, 65535, 65535);
  while (adb.touches.length < 5) await sleep(5);

  adb.received = Buffer.alloc(0);
  adb.sockets[0].destroy();
  await once(emulator, 'status');
  await waitReady();
  emulator.touch(0, 4, 0, 0);
  while (adb.touches.length < 8) await sleep(5);

  const slot1 = [960, 540];
  const slot2 = [1919, 1079];
  assert.deepEqual(adb.touches, [
    [2, 0, 0, 0], [2, 1, ...slot1], [2, 2, ...slot2], // bentuk ulang susunan slot 0, 1, 2
    [1, 0, 0, 0], // slot 0 memang sudah diangkat
    [3, 1, ...slot1],
    [1, 1, ...slot1], [1, 2, ...slot2], // kosongkan daftar pointer scrcpy
    [0, 4, 0, 0], // sentuhan baru
  ]);
});

test('tanpa jari yang tertinggal tidak ada pesan pembuka', async () => {
  emulator.start();
  await waitReady();
  emulator.touch(0, 0, 0, 0);
  emulator.touch(1, 0, 0, 0);
  while (adb.touches.length < 2) await sleep(5);
  adb.received = Buffer.alloc(0);
  adb.sockets[0].destroy();
  await once(emulator, 'status');
  await waitReady();
  await sleep(30);
  assert.deepEqual(adb.touches, []);
});

test('kesalahan yang sama hanya dilaporkan sekali', async () => {
  adb.connectError = 'device offline';
  let reports = 0;
  emulator.on('status', () => {
    reports += 1;
  });
  emulator.start();
  await sleep(150);
  assert.ok(adb.calls.length > 2, 'tetap mencoba ulang');
  assert.equal(reports, 1);
  assert.deepEqual(emulator.describe(), { siap: false, pesan: 'device offline' });
});

test('scrcpy-server yang berhenti di awal dilaporkan beserta alasannya', async () => {
  adb.refuseFirst = Infinity;
  adb.crash = 'java.lang.IllegalArgumentException: The server version (3.3.4) does not match the client (3.3.3)\n';
  emulator.start();
  await once(emulator, 'status', { signal: AbortSignal.timeout(2000) });
  assert.match(emulator.describe().pesan, /^scrcpy-server berhenti: .*does not match/);
});

test('rotasi layar mengubah hitungan piksel berikutnya', async () => {
  adb.size = { width: 1080, height: 1920 };
  emulator.start();
  await waitReady();
  adb.size = { width: 1920, height: 1080 };
  await emulator.refreshSize();
  assert.deepEqual(emulator.describe(), { siap: true, lebar: 1920, tinggi: 1080 });
  emulator.touch(0, 0, 65535, 0);
  while (adb.received.length < 32) await sleep(5);
  assert.equal(adb.received.readInt32BE(10), 1919);
});

test('port MuMu yang tertutup dilaporkan tanpa memanggil adb', async () => {
  const probe = net.createServer();
  probe.listen(0, '127.0.0.1');
  await once(probe, 'listening');
  adb.serial = `127.0.0.1:${probe.address().port}`;
  probe.close();
  await once(probe, 'close');

  emulator.start();
  await once(emulator, 'status', { signal: AbortSignal.timeout(4000) });
  assert.match(emulator.describe().pesan, /^MuMu tidak menjawab di 127\.0\.0\.1:/);
  assert.deepEqual(adb.calls, []);
});

test('sentuhan sebelum MuMu siap dibuang, screenshot ditolak', async () => {
  emulator.touch(0, 0, 1, 1);
  await assert.rejects(emulator.screenshot(), /belum tersambung/);
});

test('hurry() memotong jeda sebelum menyambung lagi, dan tidak mengganggu yang sudah siap', async () => {
  emulator.retryMs = 60_000;
  adb.refuseFirst = 0;
  adb.connectError = 'adb dijalankan ulang';
  emulator.start();
  await once(emulator, 'status');
  adb.connectError = null;
  await sleep(20);
  assert.equal(emulator.ready, false);
  emulator.hurry();
  await waitReady();
  emulator.hurry();
  await sleep(20);
  assert.equal(emulator.ready, true);
});

test('reconnect() menyambung lagi ke alamat ADB yang baru', async () => {
  emulator.start();
  await waitReady();
  const before = adb.sockets.length;
  emulator.reconnect();
  await once(emulator, 'status', { signal: AbortSignal.timeout(2000) });
  assert.equal(emulator.ready, false);
  await waitReady();
  assert.ok(adb.sockets.length > before);
});

test('alamat yang diganti selagi menyambung: MuMu yang lama tidak dipakai', async () => {
  adb.duringRemoveForward = () => {
    adb.duringRemoveForward = null;
    adb.serial = 'emulator-5556';
    emulator.reconnect();
  };
  emulator.start();
  await waitReady();
  assert.equal(adb.sockets.length, 2);
  assert.ok(adb.sockets[0].destroyed || adb.sockets[0].readableEnded, 'sambungan pertama ditutup');
});
