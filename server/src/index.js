import { fileURLToPath } from 'node:url';

import { Adb, findAdb } from './adb.js';
import { USAGE, loadConfig } from './config.js';
import { logDelays, openController } from './controller.js';
import { pairingUrl } from './network.js';
import { makeSessionCode } from './session.js';
import { log, renderPairing } from './terminal.js';
import { DEBUG_ADDRESS } from './usb-debugging.js';

const CONFIG_FILE = fileURLToPath(new URL('../config.json', import.meta.url));
const VIDEO_LOG = fileURLToPath(new URL('../video.log', import.meta.url));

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

  const code = makeSessionCode();
  const adb = new Adb(await findAdb(config.adbExe), config.adb);
  const controller = await openController({ adb, code, settings: config });
  const { emulator, phones, cable } = controller;

  emulator.on('status', () => {
    const { siap, lebar, tinggi, pesan } = emulator.describe();
    log(siap ? `MuMu siap, layar ${lebar}×${tinggi}` : pesan);
  });
  const nameOf = (ip) => (ip === DEBUG_ADDRESS ? 'USB debugging' : ip);
  phones.on('connected', (ip) => log(`HP tersambung dari ${nameOf(ip)}`));
  phones.on('disconnected', (ip) => log(`HP ${nameOf(ip)} terputus, semua sentuhan dilepas`));
  cable.on('lost', () => log('HP masih tercolok tapi tidak terlihat adb, jadi adb dijalankan ulang'));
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
  if (config.videoLog) logDelays(phones, VIDEO_LOG);
  phones.on('late', ({ durationMs, worstMs }) => {
    const seconds = (durationMs / 1000).toFixed(1).replace('.', ',');
    log(`Gambar dari MuMu sempat telat sampai ${Math.round(worstMs)} ms, selama ${seconds} detik`);
  });
  phones.on('silent', (count) => log(`HP tidak terdengar, ${count} sentuhan dilepas`));
  phones.on('rejected', (ip, status, waitSeconds) => {
    const wait = waitSeconds > 0 ? `, tunggu ${waitSeconds} detik` : '';
    log(`Koneksi dari ${nameOf(ip)} ditolak: ${REJECT_REASON[status]}${wait}`);
  });

  controller.start((addresses) => {
    if (addresses.length === 0) {
      log('PC belum punya alamat jaringan. Nyalakan USB tethering atau USB debugging di HP, atau sambungkan WiFi.');
      return;
    }
    const url = pairingUrl(addresses, config.port, code);
    console.log(renderPairing({ url, addresses, port: config.port, code }));
  });
  for (const signal of ['SIGINT', 'SIGTERM', 'SIGBREAK', 'SIGHUP']) process.on(signal, controller.exit);
}

main().catch((error) => {
  if (error.code === 'EADDRINUSE') {
    console.error(`Port ${error.port} sudah dipakai. Tutup server yang lama atau ganti "port" di server/config.json.`);
  } else {
    console.error(`Gagal: ${error.message}`);
  }
  process.exit(1);
});
