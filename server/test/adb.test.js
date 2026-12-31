import assert from 'node:assert/strict';
import { test } from 'node:test';

import { Adb } from '../src/adb.js';

const SERIAL = '127.0.0.1:16384';

/** Adb dengan jawaban yang sudah ditentukan; jawaban berupa Error dilempar. */
function scripted(answers) {
  const adb = new Adb('adb.exe', SERIAL);
  const calls = [];
  adb.run = async (args) => {
    const command = args.filter((arg) => arg !== '-s' && arg !== SERIAL).join(' ');
    calls.push(command);
    const answer = answers[command]?.shift();
    if (answer === undefined) throw new Error(`panggilan tidak terduga: ${command}`);
    if (answer instanceof Error) throw answer;
    return answer;
  };
  return { adb, calls };
}

test('sambungan baru dan sambungan yang sudah ada sama-sama diterima', async () => {
  for (const answer of [`connected to ${SERIAL}\r\n`, `already connected to ${SERIAL}\r\n`]) {
    const { adb } = scripted({ connect: [answer], 'get-state': ['device\r\n'] });
    await adb.connect();
  }
});

test('sisa sambungan offline diputus lalu disambung lagi', async () => {
  const { adb, calls } = scripted({
    connect: [`already connected to ${SERIAL}`, `connected to ${SERIAL}`],
    'get-state': [new Error('error: device offline'), 'device'],
    disconnect: ['disconnected'],
  });
  await adb.connect();
  assert.deepEqual(calls, ['connect', 'get-state', 'disconnect', 'connect', 'get-state']);
});

test('kegagalan "adb connect" terbaca dari teksnya, karena kode keluarnya tetap 0', async () => {
  const { adb } = scripted({ connect: [`cannot connect to ${SERIAL}: No connection could be made (10061)`] });
  await assert.rejects(adb.connect(), /cannot connect to/);
});

test('MuMu yang masih booting dan ADB yang belum diizinkan punya pesan sendiri', async () => {
  const booting = scripted({ connect: [Object.assign(new Error('lama'), { timedOut: true })] });
  await assert.rejects(booting.adb.connect(), /MuMu masih booting/);
  const denied = scripted({ connect: [`connected to ${SERIAL}`], 'get-state': [new Error('error: device unauthorized.')] });
  await assert.rejects(denied.adb.connect(), /belum siap: error: device unauthorized/);
});
