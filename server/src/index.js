import { createHash } from 'node:crypto';
import { appendFile, readFileSync } from 'node:fs';
import { networkInterfaces } from 'node:os';
import { fileURLToPath } from 'node:url';

import { Adb, findAdb } from './adb.js';
import { USAGE, loadConfig } from './config.js';
import { DelayLog } from './delay-log.js';
import { Emulator } from './emulator.js';
import { keepVideoReady, shutdown, watchScreenSize } from './lifecycle.js';
import { listAddresses, pairingUrl, readAdapterDescriptions, sortAddresses } from './network.js';
import { PhoneServer } from './phone-server.js';
import { SCRCPY_SHA256, SCRCPY_VERSION } from './scrcpy-protocol.js';
import { makeSessionCode } from './session.js';
import { log, renderPairing } from './terminal.js';
import { DEBUG_ADDRESS, UsbDebugging } from './usb-debugging.js';
import { VideoStandby, VideoStream, launchVideo } from './video.js';

const CONFIG_FILE = fileURLToPath(new URL('../config.json', import.meta.url));
const SCRCPY_FILE = fileURLToPath(new URL(`../vendor/scrcpy-server-v${SCRCPY_VERSION}`, import.meta.url));

const VIDEO_LOG = fileURLToPath(new URL('../video.log', import.meta.url));

const ADDRESS_POLL_MS = 3000;

const REJECT_REASON = {
  400: 'permintaan tidak valid',
  401: 'kode sesi salah',
  403: 'berasal dari peramban, bukan aplikasi HP',
  409: 'video diminta tanpa HP yang tersambung',
  426: 'versi aplikasi tidak cocok dengan server',
  429: 'terlalu banyak kode salah',
};

async function main() {
  const config = loadConfig(CONFIG_FILE, process.argv.slice(2));
  if (config.help) {
    console.log(USAGE);
    return;
  }

  checkScrcpyFile();
  const adb = new Adb(await findAdb(config.adbExe), config.adb);
  const emulator = new Emulator({ adb, serverFile: SCRCPY_FILE });
  const code = makeSessionCode();
  const standby = new VideoStandby(() => launchVideo({ adb, size: config.videoSize, fps: config.videoFps }));
  const phones = new PhoneServer({ code, emulator, createVideo: () => new VideoStream(() => standby.take()) });

  await phones.listen(config.port);

  const cable = new UsbDebugging({ adb, port: config.port });
  watchAddresses({ phones, cable }, (addresses) => {
    if (addresses.length === 0) {
      log('PC belum punya alamat jaringan. Nyalakan USB tethering atau USB debugging di HP, atau sambungkan WiFi.');
      return;
    }
    const url = pairingUrl(addresses, config.port, code);
    console.log(renderPairing({ url, addresses, port: config.port, code }));
  });

  emulator.on('status', () => {
    const { siap, lebar, tinggi, pesan } = emulator.describe();
    log(siap ? `MuMu siap, layar ${lebar}×${tinggi}` : pesan);
  });
  const nameOf = (ip) => (ip === DEBUG_ADDRESS ? 'USB debugging' : ip);
  phones.on('connected', (ip) => log(`HP tersambung dari ${nameOf(ip)}`));
  phones.on('disconnected', (ip) => log(`HP ${nameOf(ip)} terputus, semua sentuhan dilepas`));
  phones.on('video', (on, reason, delay) => {
    if (on) {
      log('Video layar MuMu dikirim ke HP');
      return;
    }
    log(reason ? `Video berhenti: ${reason}` : 'Video dimatikan');
    if (delay.usual !== null) {
      log(`Gambar biasanya ${delay.usual} ms di belakang yang tercepat; 1% lebih dari ${delay.slow} ms`);
    }
  });
  if (config.videoLog) {
    const delays = new DelayLog((line) => {
      appendFile(VIDEO_LOG, `${new Date().toLocaleTimeString('sv')}  ${line}\n`, () => {}); // catatan boleh gagal
    });
    phones.on('delay', (late) => delays.add(late));
    phones.on('video', (on) => {
      if (!on) delays.end();
    });
  }
  phones.on('late', ({ durationMs, worstMs }) => {
    const seconds = (durationMs / 1000).toFixed(1).replace('.', ',');
    log(`Gambar dari MuMu sempat telat sampai ${Math.round(worstMs)} ms, selama ${seconds} detik`);
  });
  phones.on('silent', (count) => log(`HP tidak terdengar, ${count} sentuhan dilepas`));
  phones.on('rejected', (ip, status, waitSeconds) => {
    const wait = waitSeconds > 0 ? `, tunggu ${waitSeconds} detik` : '';
    log(`Koneksi dari ${nameOf(ip)} ditolak: ${REJECT_REASON[status]}${wait}`);
  });

  watchScreenSize({ phones, emulator });
  keepVideoReady({ phones, emulator, standby });
  emulator.start();

  let stopping = false;
  const stop = async () => {
    if (stopping) return;
    stopping = true;
    setTimeout(() => process.exit(0), 2000).unref();
    await shutdown({ phones, emulator, cable, standby });
    process.exit(0);
  };
  for (const signal of ['SIGINT', 'SIGTERM', 'SIGBREAK', 'SIGHUP']) process.on(signal, stop);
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
  const poll = async () => {
    if (busy) return;
    busy = true;
    await check().catch(() => {});
    busy = false;
  };
  await poll();
  setInterval(poll, ADDRESS_POLL_MS);
}

main().catch((error) => {
  if (error.code === 'EADDRINUSE') {
    console.error(`Port ${error.port} sudah dipakai. Tutup server yang lama atau ganti "port" di server/config.json.`);
  } else {
    console.error(`Gagal: ${error.message}`);
  }
  process.exit(1);
});
