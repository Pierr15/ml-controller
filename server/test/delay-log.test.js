import assert from 'node:assert/strict';
import { test } from 'node:test';

import { DelayLog } from '../src/delay-log.js';

test('satu baris tiap 10 detik, dengan lonjakan yang tersembunyi di angka satu sesi', () => {
  const lines = [];
  const log = new DelayLog((line) => lines.push(line));
  for (let i = 0; i <= 1000; i++) log.add(i >= 600 && i < 610 ? 90 : 4, i * 20);
  assert.equal(lines.length, 2);
  assert.match(lines[0], /^50 fps, telat p50 4 p95 4 maks 4 ms, beruntun di atas 30 ms: 0 ms, jeda putaran Node \d+ ms$/);
  assert.match(lines[1], /p50 4 p95 4 maks 90 ms, beruntun di atas 30 ms: 180 ms/);
});

test('video berikutnya tidak tercampur dengan yang sebelumnya, dan layar diam bukan keterlambatan', () => {
  const lines = [];
  const log = new DelayLog((line) => lines.push(line));
  for (let i = 0; i <= 150; i++) log.add(4, i * 20);
  log.end();
  assert.match(lines[0], /^50 fps/, 'sisa yang belum 10 detik tetap ditulis');
  for (let i = 0; i <= 100; i++) log.add(i === 0 || i === 50 ? 90 : 4, 300_000 + i * 20 + (i >= 50 ? 5000 : 0));
  log.end();
  log.end();
  assert.equal(lines.length, 2);
  assert.match(lines[1], /beruntun di atas 30 ms: 0 ms/);
});
