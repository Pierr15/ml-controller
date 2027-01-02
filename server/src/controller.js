import { createHash } from 'node:crypto';
import { appendFile, readFileSync } from 'node:fs';
import { networkInterfaces } from 'node:os';
import { fileURLToPath } from 'node:url';

import { DelayLog } from './delay-log.js';
import { Emulator } from './emulator.js';
import { KeyboardWatch } from './keyboard.js';
import { keepVideoReady, shutdown, watchKeyboard, watchScreenSize } from './lifecycle.js';
import { listAddresses, readAdapterDescriptions, sortAddresses } from './network.js';
import { PhoneServer } from './phone-server.js';
import { isLoopback } from './session.js';
import { SCRCPY_SHA256, SCRCPY_VERSION } from './scrcpy-protocol.js';
import { UsbDebugging } from './usb-debugging.js';
import { VideoStandby, VideoStream, launchVideo } from './video.js';

const SCRCPY_FILE = fileURLToPath(new URL(`../vendor/scrcpy-server-v${SCRCPY_VERSION}`, import.meta.url));
const ADDRESS_POLL_MS = 3000;
const HURRIED_POLL_MS = 300;
const HURRIED_FOR_MS = 30_000;
const STOP_LIMIT_MS = 2000;

/**
 * Bagian yang sama untuk server di terminal (index.js) dan di balik jendela PC (window.js): sentuhan, video, dan
 * alamat. Pemanggil memasang pendengar pada [emulator] dan [phones] dulu, baru memanggil start().
 *
 * [settings] dibaca setiap kali video dijalankan, jadi isinya boleh diubah selama server jalan; panggil
 * renewVideo() sesudahnya.
 */
export async function openController({ adb, code, settings }) {
  checkScrcpyFile();
  const emulator = new Emulator({ adb, serverFile: SCRCPY_FILE });
  const standby = new VideoStandby(() => launchVideo({ adb, size: settings.videoSize, fps: settings.videoFps }));
  const cable = new UsbDebugging({ adb, port: settings.port, mayRestart: () => !phones.connected });
  const keyboard = new KeyboardWatch({ adb });
  const phones = new PhoneServer({
    code, emulator, keyboard, createVideo: () => new VideoStream(() => standby.take()), cableReady: () => cable.ready,
  });
  await phones.listen(settings.port);
  watchKeyboard({ phones, emulator, keyboard });
  cable.on('restarted', () => emulator.hurry());

  let stopping = false;
  return {
    emulator,
    phones,
    cable,
    renewVideo: keepVideoReady({ phones, emulator, standby }),

    /** [onAddresses] dipanggil di awal dan setiap kali alamat PC berubah. */
    start(onAddresses) {
      watchAddresses({ phones, cable }, onAddresses);
      watchScreenSize({ phones, emulator });
      emulator.start();
    },

    /** Lepas semua sentuhan, lalu tutup prosesnya. */
    async exit() {
      if (stopping) return;
      stopping = true;
      setTimeout(() => process.exit(0), STOP_LIMIT_MS).unref();
      await shutdown({ phones, emulator, cable, standby, keyboard });
      process.exit(0);
    },
  };
}

/** Catat keterlambatan gambar ke [file] selama [isOn] mengembalikan true. */
export function logDelays(phones, file, isOn = () => true) {
  const delays = new DelayLog((line) => {
    appendFile(file, `${new Date().toLocaleTimeString('sv')}  ${line}\n`, () => {}); // catatan boleh gagal
  });
  phones.on('delay', (late) => {
    if (isOn()) delays.add(late);
  });
  phones.on('video', (on) => {
    if (!on) delays.end();
  });
}

function checkScrcpyFile() {
  let hash;
  try {
    hash = createHash('sha256').update(readFileSync(SCRCPY_FILE)).digest('hex');
  } catch {
    throw new Error(`Berkas tidak ditemukan: ${SCRCPY_FILE}`);
  }
  if (hash !== SCRCPY_SHA256) {
    throw new Error(`${SCRCPY_FILE} bukan scrcpy-server ${SCRCPY_VERSION} yang asli (SHA-256 berbeda)`);
  }
}

/** Panggil onChange di awal dan setiap kali alamatnya berubah, misalnya saat tethering dinyalakan atau HP dicolok. */
async function watchAddresses({ phones, cable }, onChange) {
  let descriptions = new Map();
  const asked = new Set(); // Get-NetAdapter butuh 2 detik, jadi hanya untuk adaptor yang baru muncul
  let known = null;

  const check = async () => {
    // Selama HP tersambung, QR baru hanya akan mendorong log keluar layar, dan networkInterfaces()
    // menahan penerusan sentuhan sampai belasan milidetik.
    if (known !== null && phones.connected) return;

    const names = Object.keys(networkInterfaces());
    if (names.some((name) => !asked.has(name))) {
      names.forEach((name) => asked.add(name));
      descriptions = await readAdapterDescriptions();
    }

    const addresses = sortAddresses([...listAddresses(descriptions), ...await cable.addresses()]);
    const key = addresses.map((entry) => entry.address).join();
    if (key === known) return;
    known = key;
    onChange(addresses);
  };

  // Adaptor yang baru dicolok bisa gagal dibaca sesaat; dicoba lagi pada giliran berikutnya.
  let busy = false;
  let timer = null;
  let hurriedUntil = 0;
  const poll = async () => {
    if (busy) return;
    busy = true;
    clearTimeout(timer);
    await check().catch(() => {});
    busy = false;
    timer = setTimeout(poll, performance.now() < hurriedUntil ? HURRIED_POLL_MS : ADDRESS_POLL_MS);
  };
  // Jalur USB yang berkedip menghapus jembatannya, padahal kabelnya biasanya kembali dalam satu detik.
  phones.on('disconnected', (ip, clean) => {
    if (clean || !isLoopback(ip)) return;
    hurriedUntil = performance.now() + HURRIED_FOR_MS;
    poll();
  });
  await poll();
}
