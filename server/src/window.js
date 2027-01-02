import { createInterface } from 'node:readline';
import { encode } from 'uqr';

import { Adb, findAdb } from './adb.js';
import { DEFAULTS, checkConfig } from './config.js';
import { logDelays, openController } from './controller.js';
import { appendTo, logLinks } from './link-log.js';
import { pairingUrl } from './network.js';
import { isSessionCode, makeSessionCode } from './session.js';
import { DEBUG_ADDRESS } from './usb-debugging.js';

const FIND_ADB_MS = 5000;

/**
 * Server di balik jendela PC (folder desktop/). Jendela dan server bertukar satu JSON per baris: laporan lewat
 * stdout, perintah lewat stdin. Bentuk pesannya ada di docs/jendela.md.
 *
 * stdin yang tertutup berarti jendelanya sudah tidak ada, jadi server ikut berhenti dan melepas semua sentuhan.
 */
async function main() {
  const lines = createInterface({ input: process.stdin });
  let controller = null;
  let run = null;
  lines.on('line', (line) => {
    const command = parse(line);
    if (command?.tipe === 'mulai') run ??= start(command).then((started) => { controller = started; }, fail);
    else if (command?.tipe === 'berhenti') quit();
    else if (command) run?.then(() => controller?.obey(command)); // servernya bisa masih disiapkan
  });
  lines.on('close', () => quit());

  async function quit() {
    await run;
    if (controller) controller.exit();
    else process.exit(0);
  }
}

async function start({ kode, catatan, catatanSambungan, ...wanted }) {
  const settings = pick(wanted);
  const code = isSessionCode(kode) ? kode : makeSessionCode();
  const adb = new Adb(await findAdb(settings.adbExe).catch(() => null), settings.adb);
  const controller = await openController({ adb, code, settings });
  const { emulator, phones } = controller;
  report({ tipe: 'jalan', kode: code, port: settings.port, adb: adb.exe });
  if (!adb.exe) waitForAdb(adb, settings.adbExe);

  let addresses = [];
  emulator.on('status', () => report({ tipe: 'mumu', ...emulator.describe() }));
  phones.on('connected', (ip, { name, version, via }) => report({
    tipe: 'hp',
    tersambung: true,
    nama: name,
    versi: version,
    lewat: ip === DEBUG_ADDRESS ? 'debug' : addresses.find((entry) => entry.address === via)?.kind ?? null,
  }));
  phones.on('disconnected', (_ip, clean) => report({ tipe: 'hp', tersambung: false, sengaja: clean }));
  phones.on('rejected', (_ip, status, waitSeconds) => report({ tipe: 'ditolak', status, tunggu: waitSeconds }));
  if (catatan) logDelays(phones, catatan, () => settings.videoLog);
  if (catatanSambungan) logLinks(controller, appendTo(catatanSambungan));

  controller.start((found) => {
    addresses = found;
    report({
      tipe: 'alamat',
      alamat: found.map(({ address, kind }) => ({ alamat: address, jenis: kind })),
      qr: found.length > 0 ? drawQr(pairingUrl(found, settings.port, code)) : [],
    });
  });

  return {
    exit: controller.exit,
    obey(command) {
      let next;
      try {
        next = pick({ ...settings, ...command, port: settings.port });
      } catch (error) {
        report({ tipe: 'peringatan', pesan: error.message });
        return;
      }
      const video = next.videoSize !== settings.videoSize || next.videoFps !== settings.videoFps;
      Object.assign(settings, next);
      if (video) controller.renewVideo();
      if (adb.serial !== settings.adb) {
        adb.serial = settings.adb;
        emulator.reconnect();
      }
    },
  };
}

/** Pengaturan yang dikenal saja, sudah diperiksa. */
function pick(values) {
  const known = Object.keys(DEFAULTS).filter((key) => values[key] !== undefined && values[key] !== null);
  return checkConfig({ ...DEFAULTS, ...Object.fromEntries(known.map((key) => [key, values[key]])) });
}

/** MuMu bisa baru dipasang selama jendelanya terbuka, dan adb.exe datang bersamanya. */
function waitForAdb(adb, configured) {
  const timer = setInterval(async () => {
    const found = await findAdb(configured).catch(() => null);
    if (!found || adb.exe) return;
    adb.exe = found;
    clearInterval(timer);
    report({ tipe: 'adb', lokasi: found });
  }, FIND_ADB_MS);
}

/** Baris-baris QR berisi 0 dan 1, tanpa tepi. */
function drawQr(text) {
  return encode(text, { ecc: 'L', border: 0 }).data.map((row) => row.map((on) => (on ? '1' : '0')).join(''));
}

function parse(line) {
  try {
    return JSON.parse(line.replace(/^\uFEFF/, ''));
  } catch {
    return null;
  }
}

function report(message) {
  process.stdout.write(`${JSON.stringify(message)}\n`);
}

function fail(error) {
  const cause = error.code === 'EADDRINUSE' ? 'port' : 'lain';
  // Tunggu sampai laporannya benar-benar terkirim; process.exit() membuang isi pipa yang belum terbaca.
  process.stdout.write(`${JSON.stringify({ tipe: 'gagal', sebab: cause, pesan: error.message })}\n`, () => process.exit(1));
}

main();
