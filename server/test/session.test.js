import assert from 'node:assert/strict';
import { beforeEach, test } from 'node:test';

import { CodeGuard, isSameCode } from '../src/session.js';

const PHONE = '192.168.42.129';
const OTHER = '192.168.1.7';
const SECOND = 1000;
const MINUTE = 60 * SECOND;
const HOUR = 60 * MINUTE;

let now;
let guard;

beforeEach(() => {
  now = 1_000_000;
  guard = new CodeGuard({ now: () => now });
});

function fail(times, ip = PHONE) {
  for (let i = 0; i < times; i++) guard.fail(ip);
}

/** Lima salah berulang kali, masing-masing tepat setelah blokir sebelumnya selesai. */
function blockTimes(rounds, ip = PHONE) {
  return Array.from({ length: rounds }, () => {
    fail(5, ip);
    const blocked = guard.blockedFor(ip);
    now += blocked;
    return blocked;
  });
}

test('nol di depan kode ikut dihitung', () => {
  assert.equal(isSameCode('0042', '0042'), true);
  assert.equal(isSameCode(' 0042 ', '0042'), true);
  for (const given of ['42', '042', '00042', '', null, undefined]) {
    assert.equal(isSameCode(given, '0042'), false, String(given));
  }
});

test('empat salah belum diblokir, yang kelima diblokir 30 detik', () => {
  assert.equal(guard.blockedFor(PHONE), 0);
  fail(4);
  assert.equal(guard.blockedFor(PHONE), 0);
  fail(1);
  assert.equal(guard.blockedFor(PHONE), 30 * SECOND);
  now += 30 * SECOND - 1;
  assert.equal(guard.blockedFor(PHONE), 1);
  now += 1;
  assert.equal(guard.blockedFor(PHONE), 0);
});

test('empat salah lalu menunggu tidak menghapus hitungan', () => {
  fail(4);
  now += 59 * MINUTE;
  assert.equal(guard.blockedFor(PHONE), 0);
  fail(1);
  assert.equal(guard.blockedFor(PHONE), 30 * SECOND);
});

test('lama blokir memanjang tiap kali terulang dan berhenti di 10 menit', () => {
  assert.deepEqual(blockTimes(8).map((ms) => ms / MINUTE), [0.5, 1, 2, 4, 8, 10, 10, 10]);
});

test('menunggu setelah blokir selesai tidak mengembalikan lamanya ke awal', () => {
  blockTimes(2);
  now += 59 * MINUTE;
  fail(5);
  assert.equal(guard.blockedFor(PHONE), 2 * MINUTE);
});

test('percobaan selama diblokir tidak menambah hitungan atau lama blokir', () => {
  fail(5);
  now += 10 * SECOND;
  fail(20);
  assert.equal(guard.blockedFor(PHONE), 20 * SECOND);
  now += 20 * SECOND;
  fail(4);
  assert.equal(guard.blockedFor(PHONE), 0);
  fail(1);
  assert.equal(guard.blockedFor(PHONE), MINUTE);
});

test('kode benar mengembalikan hitungan dan lama blokir ke awal', () => {
  blockTimes(3);
  fail(4);
  guard.clear(PHONE);
  fail(4);
  assert.equal(guard.blockedFor(PHONE), 0);
  fail(1);
  assert.equal(guard.blockedFor(PHONE), 30 * SECOND);
});

test('hitungan salah dilupakan 1 jam setelah salah terakhir', () => {
  fail(3);
  now += 30 * MINUTE;
  fail(1);
  now += HOUR;
  fail(4);
  assert.equal(guard.blockedFor(PHONE), 0);
  fail(1);
  assert.equal(guard.blockedFor(PHONE), 30 * SECOND);
});

test('satu jam dihitung dari salah terakhir, bukan dari yang pertama', () => {
  fail(3);
  now += 59 * MINUTE;
  fail(1);
  now += HOUR - 1;
  fail(1);
  assert.equal(guard.blockedFor(PHONE), 30 * SECOND);
});

test('lama blokir dilupakan 1 jam setelah blokirnya selesai, bukan setelah salah terakhir', () => {
  blockTimes(5);
  fail(5);
  assert.equal(guard.blockedFor(PHONE), 10 * MINUTE);
  now += 10 * MINUTE + HOUR - 1;
  fail(5);
  assert.equal(guard.blockedFor(PHONE), 10 * MINUTE, 'belum 1 jam');
  now += 10 * MINUTE + HOUR;
  fail(5);
  assert.equal(guard.blockedFor(PHONE), 30 * SECOND);
});

test('loopback selalu diblokir 30 detik, karena dipakai semua HP lewat USB debugging', () => {
  for (const ip of ['127.0.0.1', '::1', '::ffff:127.0.0.1']) {
    assert.deepEqual(blockTimes(7, ip), Array(7).fill(30 * SECOND), ip);
    fail(4, ip);
    assert.equal(guard.blockedFor(ip), 0, `${ip}: hitungan dimulai lagi sesudah blokir`);
  }
});

test('alamat berbeda tidak saling memengaruhi', () => {
  blockTimes(2);
  fail(5);
  fail(4, OTHER);
  assert.equal(guard.blockedFor(PHONE), 2 * MINUTE);
  assert.equal(guard.blockedFor(OTHER), 0);
  guard.clear(PHONE);
  fail(1, OTHER);
  assert.equal(guard.blockedFor(PHONE), 0);
  assert.equal(guard.blockedFor(OTHER), 30 * SECOND);
});
