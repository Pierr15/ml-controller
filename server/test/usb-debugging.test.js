import assert from 'node:assert/strict';
import { test } from 'node:test';

import { shutdown } from '../src/lifecycle.js';
import { pairingUrl, sortAddresses } from '../src/network.js';
import { renderPairing } from '../src/terminal.js';
import { UsbDebugging, parseDevices } from '../src/usb-debugging.js';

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
}

const bridge = (adb) => new UsbDebugging({ adb, port: 8765 });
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
