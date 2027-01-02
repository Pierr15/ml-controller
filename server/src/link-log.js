import { appendFileSync, mkdirSync, rmSync, statSync } from 'node:fs';
import path from 'node:path';

import { DEBUG_ADDRESS } from './usb-debugging.js';

const MAX_SIZE = 200_000;
const QUIET_MS = 1500; // HP mengirim ping tiap 0,5 detik

/**
 * Catat kapan HP putus dan pulih, supaya putus yang terjadi saat bermain bisa dicari sebabnya sesudahnya. Hanya putus
 * yang tidak disengaja yang dicatat, beserta berapa lama sampai tersambung lagi.
 */
export function logLinks({ phones, cable }, write, now = () => performance.now()) {
  let lostAt = null;
  const seconds = (ms) => (ms / 1000).toFixed(1).replace('.', ',');
  const via = (ip) => (ip === DEBUG_ADDRESS ? 'kabel' : 'jaringan');
  phones.on('disconnected', (ip, clean) => {
    lostAt = clean ? null : now();
    if (!clean) write(`HP terputus dari ${via(ip)}`);
  });
  phones.on('connected', (ip) => {
    if (lostAt === null) return;
    write(`HP tersambung lagi lewat ${via(ip)} setelah ${seconds(now() - lostAt)} detik`);
    lostAt = null;
  });
  // HP yang sama bisa menyambung ulang sebelum server tahu sambungan lamanya mati.
  phones.on('replaced', (before, ip, quietMs) => {
    if (quietMs > QUIET_MS) write(`HP menyambung ulang lewat ${via(ip)}, terakhir terdengar dari ${via(before)} ${seconds(quietMs)} detik sebelumnya`);
  });
  cable.on('lost', () => write('HP masih tercolok tapi tidak terlihat adb, jadi adb dijalankan ulang'));
}

/** Penulis baris berjam ke [file]. Catatan yang sudah besar dimulai lagi dari kosong, dan boleh gagal ditulis. */
export function appendTo(file) {
  try {
    mkdirSync(path.dirname(file), { recursive: true });
    if (statSync(file).size > MAX_SIZE) rmSync(file);
  } catch {
    // Belum ada.
  }
  return (line) => {
    try {
      appendFileSync(file, `${new Date().toLocaleString('sv')}  ${line}\n`);
    } catch {
      // Permainan tidak boleh terganggu oleh catatan.
    }
  };
}
