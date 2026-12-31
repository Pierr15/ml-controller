import assert from 'node:assert/strict';
import { beforeEach, test } from 'node:test';

import { TouchState } from '../src/touch-state.js';

const DOWN = 0;
const UP = 1;
const MOVE = 2;

let sent;
let state;

beforeEach(() => {
  sent = [];
  state = new TouchState((...event) => sent.push(event));
});

test('joystick dan skill berjalan bersamaan dengan id masing-masing', () => {
  state.apply({ action: DOWN, id: 0, x: 10, y: 20 });
  state.apply({ action: DOWN, id: 1, x: 30, y: 40 });
  state.apply({ action: MOVE, id: 0, x: 11, y: 20 });
  state.apply({ action: UP, id: 1, x: 35, y: 45 });
  assert.deepEqual(sent, [[DOWN, 0, 10, 20], [DOWN, 1, 30, 40], [MOVE, 0, 11, 20], [UP, 1, 35, 45]]);
  assert.equal(state.size, 1);
});

test('geser dan angkat tanpa turun tidak diteruskan', () => {
  state.apply({ action: MOVE, id: 4, x: 1, y: 1 });
  state.apply({ action: UP, id: 4, x: 1, y: 1 });
  assert.deepEqual(sent, []);
});

test('geser ke titik yang sama tidak dikirim ulang', () => {
  state.apply({ action: DOWN, id: 0, x: 5, y: 5 });
  state.apply({ action: MOVE, id: 0, x: 5, y: 5 });
  assert.equal(sent.length, 1);
});

test('turun dua kali dengan id sama melepas yang lama dulu', () => {
  state.apply({ action: DOWN, id: 2, x: 1, y: 1 });
  state.apply({ action: DOWN, id: 2, x: 9, y: 9 });
  assert.deepEqual(sent, [[DOWN, 2, 1, 1], [UP, 2, 1, 1], [DOWN, 2, 9, 9]]);
});

test('jari ke-11 diabaikan sampai ada yang lepas', () => {
  for (let id = 0; id < 11; id++) state.apply({ action: DOWN, id, x: id, y: id });
  assert.equal(state.size, 10);
  state.apply({ action: MOVE, id: 10, x: 50, y: 50 });
  assert.equal(sent.length, 10);
});

test('releaseAll mengangkat semua jari di posisi terakhir', () => {
  state.apply({ action: DOWN, id: 0, x: 1, y: 1 });
  state.apply({ action: DOWN, id: 5, x: 2, y: 2 });
  state.apply({ action: MOVE, id: 0, x: 7, y: 8 });
  sent.length = 0;
  assert.equal(state.releaseAll(), 2);
  assert.deepEqual(sent, [[UP, 0, 7, 8], [UP, 5, 2, 2]]);
  assert.equal(state.releaseAll(), 0);
});

test('forget mengosongkan catatan tanpa mengirim', () => {
  state.apply({ action: DOWN, id: 0, x: 1, y: 1 });
  sent.length = 0;
  assert.equal(state.forget(), 1);
  assert.deepEqual(sent, []);
  assert.equal(state.size, 0);
});
