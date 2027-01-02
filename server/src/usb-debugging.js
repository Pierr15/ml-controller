import { execFile } from 'node:child_process';
import { EventEmitter } from 'node:events';
import { setTimeout as sleep } from 'node:timers/promises';

/** HP ini sendiri. Lewat "adb reverse", port server di PC muncul di alamat ini di HP. */
export const DEBUG_ADDRESS = '127.0.0.1';

/** Jenis antarmuka USB yang dipakai adb di Windows, sama untuk semua merek HP. */
const ADB_INTERFACE = '{f72fe0d4-cbcb-407d-8814-9ed673d0dd6b}';

const REVERSE_LIMIT_MS = 3000;
const RESTART_WAITS_MS = [5000, 15_000, 60_000];


/**
 * Jembatan untuk HP yang tercolok dengan USB debugging menyala: portnya diteruskan adb lewat kabel, jadi
 * HP bisa menyambung tanpa tethering, WiFi, atau izin Windows Firewall.
 *
 * adb 37 bisa kehilangan HP setelah jalur USB-nya berkedip: kabelnya sudah tersambung lagi, tapi adb tidak membuka
 * HP itu sampai dicolok ulang (51 dan 61 detik pada 2027-01-01). Kalau itu terjadi, adb dijalankan ulang di sini.
 * [countPlugged] menghitung HP yang masih tercolok menurut Windows, yang membedakannya dari kabel yang dicabut.
 * [mayRestart] false menundanya, karena MuMu ikut terputus sebentar.
 *
 * Event: "lost" saat adb akan dijalankan ulang, lalu "restarted".
 */
export class UsbDebugging extends EventEmitter {
  /** Nomor seri HP yang sudah dipasangi jembatan. */
  #bridged = new Set();
  #refreshing = null;
  #closed = false;

  /** Pernah ada HP yang dipasangi jembatan. Sebelum itu, HP yang tidak terlihat adb belum tentu hilang. */
  #used = false;
  #lostAt = null;
  #checkedAt = -Infinity;
  #restarts = 0;
  #restartedAt = -Infinity;

  constructor({
    adb, port, countPlugged = countAdbInterfaces, mayRestart = () => true,
    lostMs = 2500, unwatchedMs = 10_000, restartWaitsMs = RESTART_WAITS_MS,
  }) {
    super();
    this.adb = adb;
    this.port = port;
    this.countPlugged = countPlugged;
    this.mayRestart = mayRestart;
    this.lostMs = lostMs;
    this.unwatchedMs = unwatchedMs;
    this.restartWaitsMs = restartWaitsMs;
  }

  /** Ada HP yang bisa dijangkau lewat kabel, menurut pemeriksaan terakhir. */
  get ready() {
    return this.#bridged.size > 0;
  }

  /**
   * Pasang jembatan ke semua HP yang tercolok, lalu kembalikan alamatnya dalam bentuk yang sama dengan
   * listAddresses(). adb yang macet tidak boleh menahan QR, jadi ditunggu paling lama [limitMs].
   */
  async addresses(limitMs = 4000) {
    this.#refreshing ??= this.#refresh()
      .catch(() => this.#bridged.clear())
      .finally(() => {
        this.#refreshing = null;
      });
    const limit = new AbortController();
    await Promise.race([this.#refreshing, sleep(limitMs, null, { signal: limit.signal }).catch(() => {})]);
    limit.abort();
    return this.ready ? [{ address: DEBUG_ADDRESS, name: 'adb', kind: 'debug' }] : [];
  }

  async #refresh() {
    await this.adb.startServer();
    const plugged = parseDevices(await this.adb.run(['devices']))
      .filter(({ serial }) => isCable(serial) && serial !== this.adb.serial);
    const phones = plugged.filter(({ state }) => state === 'device').map(({ serial }) => serial);

    for (const serial of this.#bridged) if (!phones.includes(serial)) this.#bridged.delete(serial);
    // Dipasang setiap kali: kabel yang dicabut atau adb yang dimulai ulang menghapusnya tanpa memberi tahu,
    // dan memasang jembatan yang masih ada tidak mengubah apa pun.
    for (const serial of phones) {
      try {
        await this.adb.run(['-s', serial, 'reverse', `tcp:${this.port}`, `tcp:${this.port}`], { timeout: REVERSE_LIMIT_MS });
        this.#bridged.add(serial);
        this.#used = true;
      } catch {
        this.#bridged.delete(serial);
      }
    }
    // "offline" yang menetap sama saja dengan hilang; yang menunggu izin di layar HP tidak. Selama masih ada HP yang
    // siap, adb dibiarkan: HP itu bisa sedang dipasangi aplikasi.
    const waiting = plugged.filter(({ state }) => state !== 'offline').length;
    const lost = this.#used && phones.length === 0 && await this.countPlugged() > waiting;
    if (lost) await this.#restoreLost();
    else {
      this.#lostAt = null;
      this.#restarts = 0;
    }
  }

  async #restoreLost() {
    // HP yang baru tercolok juga belum terlihat adb selama sesaat, jadi hilangnya harus teramati terus. Selama ada HP
    // yang tersambung tidak ada pemeriksaan, dan hitungan dari sebelumnya tidak berlaku lagi.
    const now = performance.now();
    if (now - this.#checkedAt > this.unwatchedMs) this.#lostAt = null;
    this.#checkedAt = now;
    this.#lostAt ??= now;
    if (now - this.#lostAt < this.lostMs || this.#closed || !this.mayRestart()) return;
    // Kalau tetap tidak terlihat, penyebabnya lain, misalnya dipakai program lain. Jangan diulang terus.
    if (this.#restarts > this.restartWaitsMs.length) return;
    if (this.#restarts > 0 && now - this.#restartedAt < this.restartWaitsMs[this.#restarts - 1]) return;

    this.#restarts += 1;
    this.#restartedAt = now;
    this.#lostAt = null;
    this.emit('lost');
    await this.adb.restartServer();
    this.emit('restarted');
  }

  async close() {
    this.#closed = true;
    const serials = [...this.#bridged];
    this.#bridged.clear();
    await Promise.allSettled(serials.map((serial) => (
      this.adb.run(['-s', serial, 'reverse', '--remove', `tcp:${this.port}`]))));
  }
}

/** Emulator dan HP yang disambungkan adb lewat WiFi tidak dihitung: tidak ada kabel yang bisa dipakai. */
function isCable(serial) {
  return !/:|^emulator-|\._tcp/.test(serial);
}

/** Baca keluaran "adb devices". */
export function parseDevices(output) {
  return output.split(/\r?\n/).slice(1)
    .map((line) => line.trim().match(/^(\S+)\s+(\S+)/))
    .filter(Boolean)
    .map(([, serial, state]) => ({ serial, state }));
}

/**
 * Jumlah HP dengan USB debugging yang masih tercolok menurut Windows, atau 0 kalau tidak bisa dibaca. Yang sudah
 * dicabut tetap dikenal Windows, tapi antarmukanya tidak lagi "enabled".
 */
export function countAdbInterfaces() {
  if (process.platform !== 'win32') return Promise.resolve(0);
  return new Promise((resolve) => {
    execFile('pnputil.exe', ['/enum-interfaces', '/enabled', '/class', ADB_INTERFACE],
      { timeout: 5000, windowsHide: true }, (error, stdout) => resolve(error ? 0 : parseAdbInterfaces(stdout)));
  });
}

/** Hitung alamat antarmuka di keluaran pnputil; tulisan di sekitarnya mengikuti bahasa Windows. */
export function parseAdbInterfaces(output) {
  return output.split(/\r?\n/).filter((line) => /\\\\\?\\usb#/i.test(line) && line.toLowerCase().includes(ADB_INTERFACE)).length;
}
