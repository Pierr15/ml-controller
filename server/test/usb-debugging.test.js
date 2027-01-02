import assert from 'node:assert/strict';
import { test } from 'node:test';
import { setTimeout as sleep } from 'node:timers/promises';

import { shutdown } from '../src/lifecycle.js';
import { pairingUrl, sortAddresses } from '../src/network.js';
import { renderPairing } from '../src/terminal.js';
import { UsbDebugging, parseAdbInterfaces, parseDevices } from '../src/usb-debugging.js';

const HEADER = 'List of devices attached\r\n';
const phone = (state = 'device') => `HPTIRUAN\t${state}\r\n`;
const MUMU = '127.0.0.1:16384\tdevice\r\n';

class CableAdb {
  serial = '127.0.0.1:16384';
  devices = '';
  calls = [];
  started = 0;

  async startServer() {
    this.started += 1;
  }

  async run(args) {
    if (args[0] === 'devices') return HEADER + this.devices;
    this.calls.push(args.join(' '));
    if (this.broken) throw new Error('device offline');
    return '';
  }

  restarts = 0;
  async restartServer() {
    this.restarts += 1;
    this.onRestart?.();
  }
}

// Windows tiruan tanpa HP; pnputil sungguhan akan membaca HP yang sedang tercolok di PC ini.
const bridge = (adb, options) => new UsbDebugging({ adb, port: 8765, countPlugged: async () => 0, ...options });
const REVERSE = '-s HPTIRUAN reverse tcp:8765 tcp:8765';

test('keluaran adb devices dibaca, termasuk HP yang belum diizinkan', () => {
  assert.deepEqual(parseDevices(`${HEADER}${phone()}${MUMU}ABC\tunauthorized\r\n\r\n`), [
    { serial: 'HPTIRUAN', state: 'device' },
    { serial: '127.0.0.1:16384', state: 'device' },
    { serial: 'ABC', state: 'unauthorized' },
  ]);
  assert.deepEqual(parseDevices(''), []);
});

test('HP yang tercolok dipasangi jembatan, dan dipasang ulang di setiap pemeriksaan', async () => {
  const adb = new CableAdb();
  adb.devices = MUMU + phone();
  const cable = bridge(adb);
  const expected = [{ address: '127.0.0.1', name: 'adb', kind: 'debug' }];
  assert.deepEqual(await cable.addresses(), expected);
  // Daemon adb yang dimulai ulang menghapus jembatannya, padahal daftar HP-nya terlihat sama.
  assert.deepEqual(await cable.addresses(), expected);
  assert.deepEqual(adb.calls, [REVERSE, REVERSE]);
  assert.equal(adb.started, 2, 'daemon dipastikan hidup sebelum perintah yang memakai pipa');
});

test('MuMu, emulator lain, adb lewat WiFi, dan HP yang belum diizinkan tidak dipakai', async () => {
  const adb = new CableAdb();
  adb.devices = `${MUMU}emulator-5554\tdevice\r\n192.168.1.4:5555\tdevice\r\n`
    + `adb-HPTIRUAN-abc._adb-tls-connect._tcp\tdevice\r\n${phone('unauthorized')}`;
  assert.deepEqual(await bridge(adb).addresses(), []);
  assert.deepEqual(adb.calls, []);
});

test('alamatnya hilang saat kabel dicabut dan kembali saat dicolok lagi', async () => {
  const adb = new CableAdb();
  const cable = bridge(adb);
  assert.equal(cable.ready, false);
  adb.devices = phone();
  assert.equal((await cable.addresses()).length, 1);
  assert.equal(cable.ready, true);
  adb.devices = '';
  assert.deepEqual(await cable.addresses(), []);
  assert.equal(cable.ready, false);
  adb.devices = phone();
  assert.equal((await cable.addresses()).length, 1);
});

test('adb yang macet atau rusak tidak menahan alamat lain', async () => {
  const adb = new CableAdb();
  const cable = bridge(adb);
  let release;
  adb.startServer = () => new Promise((resolve) => {
    release = resolve;
  });
  adb.devices = phone();
  assert.deepEqual(await cable.addresses(20), []);
  assert.deepEqual(await cable.addresses(20), [], 'pemeriksaan yang macet tidak ditumpuk');
  release();
  assert.equal((await cable.addresses()).length, 1);

  adb.startServer = async () => {
    throw new Error('adb start-server gagal');
  };
  assert.deepEqual(await cable.addresses(), []);
});

test('jembatan yang gagal dipasang tidak ditampilkan, lalu dicoba lagi', async () => {
  const adb = new CableAdb();
  const cable = bridge(adb);
  adb.devices = phone();
  adb.broken = true;
  assert.deepEqual(await cable.addresses(), []);
  adb.broken = false;
  assert.equal((await cable.addresses()).length, 1);
});

test('jembatan dilepas saat server berhenti, dan HP yang sudah dicabut tidak menghalangi', async () => {
  const adb = new CableAdb();
  const cable = bridge(adb);
  adb.devices = phone();
  await cable.addresses();
  adb.broken = true;
  const stopped = [];
  await shutdown({
    phones: { close: async () => stopped.push('hp') }, emulator: { stop: async () => stopped.push('mumu') }, cable,
  });
  assert.deepEqual(stopped, ['hp', 'mumu']);
  assert.equal(adb.calls.at(-1), '-s HPTIRUAN reverse --remove tcp:8765');
});

test('USB debugging tampil setelah tethering dan sebelum WiFi, di terminal dan di QR', () => {
  const addresses = sortAddresses([
    { address: '192.168.1.3', kind: 'wifi' }, { address: '127.0.0.1', kind: 'debug' }, { address: '192.168.42.7', kind: 'usb' },
  ]);
  assert.deepEqual(addresses.map((entry) => entry.kind), ['usb', 'debug', 'wifi']);
  const url = pairingUrl(addresses.slice(1), 8765, '7305');
  assert.equal(url, 'ws://127.0.0.1:8765/?v=1&kode=7305&lain=192.168.1.3');
  const text = renderPairing({ url, addresses, port: 8765, code: '7305' });
  assert.match(text, /127\.0\.0\.1:8765\s+USB debugging\n/);
  assert.match(text, /Kode\s+7305\n/);
  assert.match(text, /tekan Kabel USB di HP/);
  const wifi = renderPairing({ url, addresses: addresses.slice(2), port: 8765, code: '7305' });
  assert.doesNotMatch(wifi, /Kabel USB/);
});

/** HP yang sudah pernah dijembatani, lalu hilang dari adb; [plugged] adalah jumlah HP menurut Windows. */
async function lostPhone({ plugged = 1, devices = '', ...options } = {}) {
  const adb = new CableAdb();
  const windows = { plugged };
  adb.devices = phone();
  const cable = bridge(adb, { countPlugged: async () => windows.plugged, lostMs: 0, restartWaitsMs: [0, 0], ...options });
  const events = [];
  for (const name of ['lost', 'restarted']) cable.on(name, () => events.push(name));
  await cable.addresses();
  assert.equal(adb.restarts, 0, 'HP yang terlihat adb tidak diutak-atik');
  adb.devices = devices;
  return { adb, cable, windows, events };
}

test('HP yang masih tercolok tapi hilang dari adb dipulihkan tanpa dicolok ulang', async () => {
  const { adb, cable, events } = await lostPhone();
  adb.onRestart = () => {
    adb.devices = phone();
  };
  assert.deepEqual(await cable.addresses(), []);
  assert.equal(adb.restarts, 1);
  assert.deepEqual(events, ['lost', 'restarted']);
  assert.equal((await cable.addresses()).length, 1);
  assert.equal(adb.calls.at(-1), REVERSE, 'adb yang baru belum punya jembatan');
  assert.equal(adb.restarts, 1);
});

test('HP yang menetap offline juga dipulihkan', async () => {
  const { adb, cable } = await lostPhone({ devices: phone('offline') });
  await cable.addresses();
  assert.equal(adb.restarts, 1);
});

test('adb dibiarkan selama masih ada HP lain yang siap, karena bisa sedang dipasangi aplikasi', async () => {
  const { adb, cable } = await lostPhone({ plugged: 2, devices: phone() });
  await cable.addresses();
  await cable.addresses();
  assert.equal(adb.restarts, 0);
});

test('adb tidak dijalankan ulang kalau kabelnya dicabut, izinnya ditunggu, atau HP lain tersambung', async () => {
  for (const options of [{ plugged: 0 }, { devices: phone('unauthorized') }, { mayRestart: () => false }]) {
    const { adb, cable, events } = await lostPhone(options);
    await cable.addresses();
    await cable.addresses();
    assert.equal(adb.restarts, 0, JSON.stringify(options));
    assert.deepEqual(events, []);
  }
});

test('adb tidak dijalankan ulang untuk HP yang belum pernah dijembatani', async () => {
  const adb = new CableAdb();
  const cable = bridge(adb, { countPlugged: async () => 1, lostMs: 0 });
  await cable.addresses();
  await cable.addresses();
  assert.equal(adb.restarts, 0);
});

test('HP yang baru tercolok diberi waktu sampai dikenali adb', async () => {
  const { adb, cable } = await lostPhone({ lostMs: 60 });
  await cable.addresses();
  assert.equal(adb.restarts, 0, 'baru saja hilang');
  adb.devices = phone();
  await cable.addresses();
  await sleep(80);
  adb.devices = '';
  await cable.addresses();
  assert.equal(adb.restarts, 0, 'hitungannya mulai lagi setelah HP sempat terlihat');
  await sleep(80);
  await cable.addresses();
  assert.equal(adb.restarts, 1);
});

test('hilang yang teramati sebelum jeda panjang tanpa pemeriksaan tidak ikut dihitung', async () => {
  const { adb, cable } = await lostPhone({ lostMs: 50, unwatchedMs: 100 });
  await cable.addresses();
  await sleep(150);
  await cable.addresses();
  assert.equal(adb.restarts, 0);
  await sleep(60);
  await cable.addresses();
  assert.equal(adb.restarts, 1);
});

test('HP yang tetap tidak terlihat tidak membuat adb dijalankan ulang terus, sampai dicolok lagi', async () => {
  const { adb, cable, windows } = await lostPhone();
  for (let i = 0; i < 10; i++) await cable.addresses();
  assert.equal(adb.restarts, 3);
  windows.plugged = 0;
  await cable.addresses();
  windows.plugged = 1;
  await cable.addresses();
  assert.equal(adb.restarts, 4);

  const slow = await lostPhone({ restartWaitsMs: [60_000] });
  for (let i = 0; i < 5; i++) await slow.cable.addresses();
  assert.equal(slow.adb.restarts, 1, 'yang kedua menunggu gilirannya');
});

test('HP yang masih tercolok dihitung dari keluaran pnputil dalam bahasa apa pun', () => {
  const guid = '{f72fe0d4-cbcb-407d-8814-9ed673d0dd6b}';
  const output = [
    'Microsoft PnP Utility', '',
    `Interface Path:         \\\\?\\USB#VID_22D9&PID_2769#HPTIRUAN#${guid}`,
    'Interface Description:  CPH2579', `Interface Class GUID:   ${guid}`, 'Interface Status:       Enabled', '',
    `Jalur Antarmuka:        \\\\?\\usb#vid_04e8&pid_6860&adb#7&91e837e&4&0003#${guid.toUpperCase()}`, '',
  ].join('\r\n');
  assert.equal(parseAdbInterfaces(output), 2);
  assert.equal(parseAdbInterfaces('Microsoft PnP Utility\r\n\r\nNo interfaces were found on the system.\r\n'), 0);
});
