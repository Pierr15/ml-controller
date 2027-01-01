import assert from 'node:assert/strict';
import { createHash } from 'node:crypto';
import { readFileSync } from 'node:fs';
import { test } from 'node:test';

import { parseDisplaySize, trimToPng } from '../src/adb.js';
import { decodeFrame, encodePong, encodeScreenshot } from '../src/phone-protocol.js';
import { KEY_ENTER, SCRCPY_SHA256, encodeKey, encodeText, encodeTouch } from '../src/scrcpy-protocol.js';

test('pesan sentuh sama persis dengan unit test scrcpy v3.3.4', () => {
  // Nilai dari test_serialize_inject_touch_event di app/tests/test_control_msg_serialize.c
  const actual = encodeTouch({
    action: 0,
    pointerId: 0x1234567887654321n,
    x: 100,
    y: 200,
    width: 1080,
    height: 1920,
    pressure: 1,
    actionButton: 1,
    buttons: 1,
  });
  assert.deepEqual([...actual], [
    0x02, 0x00,
    0x12, 0x34, 0x56, 0x78, 0x87, 0x65, 0x43, 0x21,
    0x00, 0x00, 0x00, 0x64, 0x00, 0x00, 0x00, 0xc8,
    0x04, 0x38, 0x07, 0x80,
    0xff, 0xff,
    0x00, 0x00, 0x00, 0x01,
    0x00, 0x00, 0x00, 0x01,
  ]);
});

test('pesan tombol dan tulisan sama persis dengan unit test scrcpy v3.3.4', () => {
  // Nilai dari test_serialize_inject_keycode dan test_serialize_inject_text
  const key = encodeKey({ action: 1, keycode: KEY_ENTER, repeat: 5, metaState: 0x41 });
  assert.equal(key.toString('hex'), '0001' + '00000042' + '00000005' + '00000041');
  assert.equal(encodeText('hello, world!').toString('hex'), '01' + '0000000d' + Buffer.from('hello, world!').toString('hex'));
});

test('jari dikirim tanpa tombol mouse, tekanan 0 saat diangkat', () => {
  const up = encodeTouch({ action: 1, pointerId: 3, x: 0, y: 0, width: 1920, height: 1080, pressure: 0 });
  assert.equal(up.length, 32);
  assert.equal(up.readUInt16BE(22), 0);
  assert.equal(up.readUInt32BE(24), 0);
  assert.equal(up.readUInt32BE(28), 0);
});

test('berkas scrcpy-server di vendor adalah rilis resmi 3.3.4', () => {
  const file = readFileSync(new URL('../vendor/scrcpy-server-v3.3.4', import.meta.url));
  assert.equal(createHash('sha256').update(file).digest('hex'), SCRCPY_SHA256);
});

test('decodeFrame membaca contoh di docs/protokol.md', () => {
  const frame = decodeFrame(Buffer.from('0101000180004000', 'hex'));
  assert.deepEqual(frame, { op: 'touch', items: [{ action: 0, id: 1, x: 0x8000, y: 0x4000 }] });
});

test('decodeFrame membaca beberapa jari sekaligus', () => {
  const frame = decodeFrame(Buffer.from('0102' + '02000001ffff' + '011f00000000', 'hex'));
  assert.deepEqual(frame.items, [
    { action: 2, id: 0, x: 1, y: 65535 },
    { action: 1, id: 31, x: 0, y: 0 },
  ]);
});

test('decodeFrame menolak isi yang tidak sesuai protokol', () => {
  const invalid = {
    kosong: '',
    'kode tidak dikenal': '7f',
    'nol jari': '0100',
    'jumlah jari kebanyakan': '010b' + '000000000000'.repeat(11),
    'data kurang': '01010001800040',
    'data lebih': '010100018000400000',
    'aksi tidak dikenal': '0101030180004000',
    'id terlalu besar': '0101002080004000',
    'lepas dengan ekor': '0200',
    'ping terlalu pendek': '0301020304',
  };
  for (const [name, hex] of Object.entries(invalid)) {
    assert.equal(decodeFrame(Buffer.from(hex, 'hex')), null, name);
  }
});

test('pong mengembalikan token yang sama', () => {
  const ping = decodeFrame(Buffer.from('030102030405060708', 'hex'));
  assert.equal(encodePong(ping.token).toString('hex'), '830102030405060708');
});

test('screenshot diawali 0x84 lalu isi PNG', () => {
  assert.equal(encodeScreenshot(Buffer.from('89504e47', 'hex')).toString('hex'), '8489504e47');
});

test('ukuran layar diambil dari layar 0, bukan layar virtual', () => {
  const dump = [
    'WINDOW MANAGER DISPLAY CONTENTS (dumpsys window displays)',
    '  Display: mDisplayId=7 (organized)',
    '    init=1612x720 320dpi cur=1612x720 app=1612x720 rng=720x720-1612x1612',
    '  Display: mDisplayId=0 (organized)',
    '    init=1080x1920 280dpi mMinSizeOfResizeableTaskDp=220 cur=1920x1080 app=1920x1080 rng=1080x1080-1920x1920',
  ].join('\n');
  assert.deepEqual(parseDisplaySize(dump), { width: 1920, height: 1080 });
  assert.equal(parseDisplaySize('tidak ada'), null);
});

test('peringatan sebelum PNG dibuang, keluaran tanpa PNG menjadi kesalahan', () => {
  const png = Buffer.from('89504e470d0a1a0a0102', 'hex');
  assert.deepEqual(trimToPng(Buffer.concat([Buffer.from('[Warning] Multiple displays\n'), png])), png);
  assert.throws(() => trimToPng(Buffer.from('error: closed')), /screencap gagal: error: closed/);
});
