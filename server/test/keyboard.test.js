import assert from 'node:assert/strict';
import { EventEmitter } from 'node:events';
import { beforeEach, test } from 'node:test';
import { setTimeout as sleep } from 'node:timers/promises';

import { KeyboardWatch } from '../src/keyboard.js';
import { watchKeyboard } from '../src/lifecycle.js';

let shells;
let heard;
let watch;

beforeEach(() => {
  shells = [];
  heard = [];
  const adb = {
    spawnShell(args) {
      const shell = Object.assign(new EventEmitter(), {
        args, stdout: new EventEmitter(), stderr: new EventEmitter(), killed: false, kill() { this.killed = true; },
      });
      shells.push(shell);
      return shell;
    },
  };
  watch = new KeyboardWatch({ adb, retryMs: 10, maxRetryMs: 40 });
  watch.on('open', (open) => heard.push(open));
});

test('kabar dari MuMu diteruskan, juga kalau terpotong di tengah baris', () => {
  watch.start();
  watch.start();
  assert.equal(shells.length, 1);
  const say = (text) => shells[0].stdout.emit('data', Buffer.from(text));
  say('mInputShown=false\r\n');
  assert.deepEqual(heard, [], 'sejak awal memang tertutup');
  say('mInputSh');
  say('own=true\n');
  assert.equal(watch.open, true);
  say('mInputShown=true\nmInputShown=false\n');
  assert.deepEqual(heard, [true, true, false], 'kolom yang diketuk lagi dikabarkan lagi');
});

test('setelah dihentikan, prosesnya mati dan sisa kabarnya diabaikan', async () => {
  watch.start();
  shells[0].stdout.emit('data', 'mInputShown=true\n');
  watch.stop();
  assert.equal(shells[0].killed, true);
  assert.equal(watch.open, false);
  shells[0].stdout.emit('data', 'mInputShown=true\n');
  shells[0].emit('exit', 1);
  await sleep(30);
  assert.deepEqual(heard, [true]);
  assert.equal(shells.length, 1);
});

test('proses yang mati dijalankan lagi dengan jeda yang memanjang', async () => {
  watch.start();
  const started = [];
  for (let i = 0; i < 4; i++) {
    const before = performance.now();
    shells.at(-1).emit('exit', 1);
    while (shells.length === i + 1) await sleep(1);
    started.push(performance.now() - before);
  }
  watch.stop();
  assert.ok(started[3] > started[0] + 15, `jeda: ${started.map(Math.round)}`);
  await sleep(60);
  assert.equal(shells.length, 5);
});

test('keyboard hanya diikuti selama HP tersambung dan MuMu siap', () => {
  const phones = Object.assign(new EventEmitter(), { connected: false });
  const emulator = Object.assign(new EventEmitter(), { ready: true });
  const calls = [];
  watchKeyboard({ phones, emulator, keyboard: { start: () => calls.push('ikuti'), stop: () => calls.push('berhenti') } });
  phones.connected = true;
  phones.emit('connected');
  emulator.ready = false;
  emulator.emit('status');
  emulator.ready = true;
  emulator.emit('status');
  phones.connected = false;
  phones.emit('disconnected');
  assert.deepEqual(calls, ['ikuti', 'berhenti', 'ikuti', 'berhenti']);
});
