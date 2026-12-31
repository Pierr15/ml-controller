import assert from 'node:assert/strict';
import { mkdtempSync, rmSync, writeFileSync } from 'node:fs';
import { tmpdir } from 'node:os';
import path from 'node:path';
import { after, test } from 'node:test';

import { loadConfig } from '../src/config.js';
import { classifyAdapter, listAddresses, pairingUrl } from '../src/network.js';
import { makeSessionCode } from '../src/session.js';
import { renderQr } from '../src/terminal.js';

const dir = mkdtempSync(path.join(tmpdir(), 'mlc-'));
after(() => rmSync(dir, { recursive: true, force: true }));

function configFile(text) {
  const file = path.join(dir, 'config.json');
  writeFileSync(file, text);
  return file;
}

test('tanpa config.json memakai alamat MuMu bawaan', () => {
  const config = loadConfig(path.join(dir, 'tidak-ada.json'));
  assert.equal(config.adb, '127.0.0.1:16384');
  assert.equal(config.port, 8765);
});

test('config.json mengalahkan bawaan, argumen mengalahkan config.json', () => {
  const file = configFile('\uFEFF{"adb":"127.0.0.1:7555","port":9000}');
  assert.equal(loadConfig(file).adb, '127.0.0.1:7555');
  const config = loadConfig(file, ['--adb', '127.0.0.1:16416', '--port', '9100']);
  assert.equal(config.adb, '127.0.0.1:16416');
  assert.equal(config.port, 9100);
});

test('konfigurasi yang salah ditolak dengan pesan jelas', () => {
  assert.throws(() => loadConfig(configFile('{adb:')), /config\.json tidak bisa dibaca/);
  assert.throws(() => loadConfig(configFile('{"port":0}')), /port harus angka/);
  assert.throws(() => loadConfig(configFile('{"videoFps":90}')), /videoFps harus angka 10 sampai 60/);
  assert.throws(() => loadConfig(configFile('{"videoSize":"besar"}')), /videoSize harus angka/);
  assert.throws(() => loadConfig(configFile('{"adb":"127.0.0.1:16384 & calc"}')), /Alamat ADB tidak valid/);
});

test('kode sesi 4 angka, termasuk yang diawali nol, dan berbeda tiap kali', () => {
  const codes = new Set(Array.from({ length: 500 }, makeSessionCode));
  // Dari 10.000 kemungkinan, sekitar 12 dari 500 wajar kembar; 100 kembar tidak mungkin kebetulan.
  assert.ok(codes.size > 400, String(codes.size));
  for (const code of codes) assert.match(code, /^\d{4}$/);
  assert.ok([...codes].some((code) => code.startsWith('0')));
});

test('jenis adaptor dikenali dari nama perangkat kerasnya', () => {
  const cases = [
    ['Ethernet 5', 'Remote NDIS based Internet Sharing Device', '192.168.42.7', 'usb'],
    ['Ethernet 6', 'UsbNcm Host Device', '10.12.1.4', 'usb'],
    ['Wi-Fi', 'MediaTek Wi-Fi 6 MT7920 Wireless LAN Card', '192.168.1.3', 'wifi'],
    ['Ethernet', 'Realtek PCIe GbE Family Controller', '192.168.1.9', 'lan'],
    ['Ethernet 4', 'VirtualBox Host-Only Ethernet Adapter', '10.10.10.1', 'virtual'],
    ['Local Area Connection', 'TAP-ProtonVPN Windows Adapter V9', '10.8.0.2', 'virtual'],
    ['Local Area Connection* 10', 'Microsoft Wi-Fi Direct Virtual Adapter', '192.168.137.1', 'hotspot'],
  ];
  for (const [name, description, address, kind] of cases) {
    assert.equal(classifyAdapter(name, description, address), kind, description);
  }
});

test('alamat USB didahulukan, adaptor virtual dan 169.254 dibuang', () => {
  const v4 = (address, internal = false) => ({ family: 'IPv4', address, internal });
  const interfaces = {
    'Loopback Pseudo-Interface 1': [v4('127.0.0.1', true)],
    'Wi-Fi': [{ family: 'IPv6', address: 'fe80::1', internal: false }, v4('192.168.1.3')],
    'Ethernet 4': [v4('10.10.10.1')],
    'Ethernet 5': [v4('192.168.42.7')],
    'Local Area Connection* 1': [v4('169.254.205.190')],
  };
  const descriptions = new Map([
    ['Ethernet 4', 'VirtualBox Host-Only Ethernet Adapter'],
    ['Ethernet 5', 'Remote NDIS based Internet Sharing Device'],
  ]);
  const addresses = listAddresses(descriptions, interfaces);
  assert.deepEqual(addresses.map((a) => a.address), ['192.168.42.7', '192.168.1.3']);
  assert.equal(pairingUrl(addresses, 8765, '0427'), 'ws://192.168.42.7:8765/?v=1&kode=0427&lain=192.168.1.3');
  assert.equal(pairingUrl(addresses.slice(1), 8765, '0427'), 'ws://192.168.1.3:8765/?v=1&kode=0427');

  const onlyVirtual = listAddresses(descriptions, { 'Ethernet 4': [v4('10.10.10.1')] });
  assert.deepEqual(onlyVirtual.map((a) => a.address), ['10.10.10.1']);
});

test('QR berupa baris sama panjang dengan tepi kosong', () => {
  const lines = renderQr('ws://192.168.42.7:8765/?v=1&kode=0427').split('\n')
    .map((line) => line.replace(/\x1b\[[\d;]*m/g, '').slice(2));
  assert.equal(new Set(lines.map((line) => line.length)).size, 1);
  assert.match(lines[0], /^ +$/);
  assert.ok(lines.length < 24, 'muat di jendela terminal biasa');
});
