import assert from 'node:assert/strict';
import { EventEmitter } from 'node:events';
import { existsSync, mkdtempSync, readFileSync, rmSync, writeFileSync } from 'node:fs';
import { tmpdir } from 'node:os';
import path from 'node:path';
import { after, test } from 'node:test';

import { appendTo, logLinks } from '../src/link-log.js';

const dir = mkdtempSync(path.join(tmpdir(), 'mlc-'));
after(() => rmSync(dir, { recursive: true, force: true }));

test('hanya putus yang tidak disengaja yang dicatat, dengan lama pulihnya', () => {
  const phones = new EventEmitter();
  const cable = new EventEmitter();
  const lines = [];
  let time = 0;
  logLinks({ phones, cable }, (line) => lines.push(line), () => time);

  phones.emit('connected', '127.0.0.1');
  phones.emit('disconnected', '127.0.0.1', true);
  phones.emit('connected', '127.0.0.1');
  assert.deepEqual(lines, []);

  phones.emit('disconnected', '127.0.0.1', false);
  cable.emit('lost');
  time = 5230;
  phones.emit('connected', '192.168.1.4');
  phones.emit('connected', '192.168.1.4');
  phones.emit('replaced', '192.168.1.4', '192.168.1.4', 3100);
  phones.emit('replaced', '192.168.1.4', '192.168.1.9', 300);
  assert.deepEqual(lines, [
    'HP terputus dari kabel',
    'HP masih tercolok tapi tidak terlihat adb, jadi adb dijalankan ulang',
    'HP tersambung lagi lewat jaringan setelah 5,2 detik',
    'HP menyambung ulang lewat jaringan, terakhir terdengar dari jaringan 3,1 detik sebelumnya',
  ]);
});

test('catatan berjam, foldernya dibuat sendiri, dan yang terlalu besar dimulai lagi', () => {
  const file = path.join(dir, 'baru', 'catatan.txt');
  appendTo(file)('satu');
  appendTo(file)('dua');
  assert.match(readFileSync(file, 'utf8'), /^\d{4}-\d\d-\d\d \d\d:\d\d:\d\d  satu\n.*  dua\n$/);
  writeFileSync(file, 'x'.repeat(200_001));
  const write = appendTo(file);
  assert.equal(existsSync(file), false);
  write('tiga');
  assert.match(readFileSync(file, 'utf8'), /^\d.*  tiga\n$/);
  assert.doesNotThrow(() => appendTo(dir)('folder, bukan berkas'));
});
