import { EventEmitter } from 'node:events';
import net from 'node:net';
import { setTimeout as sleep } from 'node:timers/promises';

import {
  ACTION_CANCEL, ACTION_DOWN, ACTION_MOVE, ACTION_UP, encodeKey, encodeText, encodeTouch,
} from './scrcpy-protocol.js';
import { REMOTE_JAR, openScrcpy } from './scrcpy-session.js';

/**
 * Menjaga sambungan kontrol ke scrcpy-server di MuMu dan menyambung ulang sendiri.
 * Mengirim event "status" setiap kali kesiapan, ukuran layar, atau pesan kesalahan berubah.
 */
export class Emulator extends EventEmitter {
  #socket = null;
  #size = null;
  #message = 'Menyambung ke MuMu';
  #abort = new AbortController();
  #loop = null;
  #wake = null;

  /** Jari yang menempel di MuMu: id → slot pemberian scrcpy dan posisi terakhir. */
  #held = new Map();

  constructor({ adb, serverFile, retryMs = 2000 }) {
    super();
    this.adb = adb;
    this.serverFile = serverFile;
    this.retryMs = retryMs;
  }

  get ready() {
    return this.#socket !== null;
  }

  /** Keadaan MuMu dalam bentuk yang dikirim ke HP. */
  describe() {
    return this.ready
      ? { siap: true, lebar: this.#size.width, tinggi: this.#size.height }
      : { siap: false, pesan: this.#message };
  }

  start() {
    this.#loop ??= this.#run();
  }

  async stop() {
    this.#abort.abort();
    this.#wake?.abort();
    // end() mengirim sisa pesan angkat sebelum menutup soket.
    this.#socket?.end();
    await this.#loop;
  }

  /** Putuskan, lalu sambung lagi; dipakai setelah alamat ADB-nya diganti. */
  reconnect() {
    this.#socket?.destroy();
  }

  /** Sambung lagi sekarang, tanpa menunggu jedanya habis; dipakai setelah adb dijalankan ulang. */
  hurry() {
    this.#wake?.abort();
  }

  /** x dan y berupa pecahan layar dalam 0..65535. */
  touch(action, id, x, y) {
    if (!this.#socket?.writable) return;
    this.#track(action, id, x, y);
    this.#inject(action, id, x, y);
  }

  /** Ketik di kolom yang sedang aktif. */
  type(text) {
    if (this.#socket?.writable && text !== '') this.#socket.write(encodeText(text));
  }

  /** Tekan lalu lepas satu tombol keyboard. */
  pressKey(keycode) {
    if (!this.#socket?.writable) return;
    for (const action of [ACTION_DOWN, ACTION_UP]) this.#socket.write(encodeKey({ action, keycode }));
  }

  #inject(action, id, x, y) {
    const { width, height } = this.#size;
    this.#socket.write(encodeTouch({
      action,
      pointerId: id,
      x: toPixel(x, width),
      y: toPixel(y, height),
      width,
      height,
      pressure: action === ACTION_UP ? 0 : 1,
    }));
  }

  #track(action, id, x, y) {
    if (action === ACTION_UP) {
      this.#held.delete(id);
      return;
    }
    const finger = this.#held.get(id);
    if (finger) {
      finger.x = x;
      finger.y = y;
      return;
    }
    // Sama seperti PointersState.nextUnusedLocalId() di scrcpy: slot kosong terkecil.
    const used = [...this.#held.values()].map((other) => other.slot);
    let slot = 0;
    while (used.includes(slot)) slot += 1;
    this.#held.set(id, { slot, x, y });
  }

  /**
   * Batalkan jari yang masih menempel saat sesi sebelumnya mati mendadak. Android tetap menganggap
   * jari itu ada dan membuang sentuhan baru yang susunan jarinya berbeda, jadi pembatalan harus
   * dikirim dengan susunan slot yang persis sama. Kalau MuMu ternyata sudah dimulai ulang, semua
   * pesan ini diabaikan Android.
   */
  #cancelStaleTouches() {
    const stale = new Map([...this.#held.values()].map((finger) => [finger.slot, finger]));
    this.#held.clear();
    if (stale.size === 0) return;

    const send = (action, slot) => {
      const { x, y } = stale.get(slot) ?? { x: 0, y: 0 };
      this.#inject(action, slot, x, y);
    };
    // Di sesi baru scrcpy membagikan slot berurutan dari 0, jadi slot di antaranya diisi dulu
    // lalu dikosongkan lagi.
    const slots = Array.from({ length: Math.max(...stale.keys()) + 1 }, (_, slot) => slot);
    for (const slot of slots) send(ACTION_MOVE, slot);
    for (const slot of slots) if (!stale.has(slot)) send(ACTION_UP, slot);
    send(ACTION_CANCEL, Math.min(...stale.keys()));
    for (const slot of stale.keys()) send(ACTION_UP, slot);
  }

  /** Baca ulang ukuran layar; berubah kalau MuMu berputar dari potret ke lanskap. False kalau gagal dibaca. */
  async refreshSize() {
    if (!this.ready) return true; // dibaca lagi saat tersambung
    const size = await this.adb.displaySize().catch(() => null);
    if (!size) return false;
    if (!this.ready || (size.width === this.#size.width && size.height === this.#size.height)) return true;
    this.#size = size;
    this.emit('status');
    return true;
  }

  async screenshot() {
    if (!this.ready) throw new Error('MuMu belum tersambung');
    return this.adb.screencap();
  }

  async #run() {
    const { signal } = this.#abort;
    while (!signal.aborted) {
      let reason = 'Sambungan ke MuMu terputus';
      try {
        await this.#session(signal);
      } catch (error) {
        reason = error.message;
      }
      if (signal.aborted) return;
      this.#setMessage(reason);
      this.#wake = new AbortController();
      await sleep(this.retryMs, undefined, { signal: this.#wake.signal }).catch(() => {});
      this.#wake = null;
    }
  }

  async #session(signal) {
    const { serial } = this.adb;
    await this.#requireOpenPort();
    await this.adb.startServer();
    await this.adb.connect();
    const size = await this.adb.displaySize();
    await this.adb.push(this.serverFile, REMOTE_JAR);
    signal.throwIfAborted();

    const { socket, server } = await openScrcpy({
      adb: this.adb,
      signal,
      options: ['video=false', 'audio=false', 'control=true', 'clipboard_autosync=false'],
      onData: () => {}, // pesan perangkat (papan klip) tidak dipakai, tapi harus dikuras
    });
    try {
      // Alamatnya diganti selagi menyambung: yang terbuka ini MuMu yang lama.
      if (this.adb.serial === serial) await this.#serve(socket, size);
      else socket.destroy();
    } finally {
      server.kill();
    }
  }

  #serve(socket, size) {
    // Soket bisa sudah mati selama penerusan port dihapus, dan "close" tidak akan muncul lagi.
    if (socket.destroyed) return Promise.resolve();
    return new Promise((resolve) => {
      socket.once('close', () => {
        this.#socket = null;
        resolve();
      });
      this.#socket = socket;
      this.#size = size;
      this.#cancelStaleTouches();
      this.emit('status');
    });
  }

  /** "adb connect" ke port tertutup butuh 2 detik; cek langsung supaya pesannya cepat dan jelas. */
  async #requireOpenPort() {
    const [host, port] = this.adb.serial.split(':');
    if (!port || await isPortOpen(host, Number(port))) return;
    throw new Error(`MuMu tidak menjawab di ${this.adb.serial}. Buka MuMu, atau cek alamat ADB-nya`);
  }

  #setMessage(message) {
    const text = message.split('\n')[0].trim();
    if (this.#message === text && !this.#size) return;
    this.#message = text;
    this.#size = null;
    this.emit('status');
  }
}

function toPixel(fraction, size) {
  return Math.min(size - 1, Math.round((fraction / 65535) * size));
}

function isPortOpen(host, port, timeout = 1000) {
  return new Promise((resolve) => {
    const socket = net.connect({ host, port });
    const finish = (open) => {
      socket.destroy();
      resolve(open);
    };
    socket.setTimeout(timeout, () => finish(false));
    socket.once('connect', () => finish(true));
    socket.once('error', () => finish(false));
  });
}
