import { EventEmitter } from 'node:events';
import http from 'node:http';
import { WebSocketServer } from 'ws';

import {
  MAX_FRAME_SIZE, PROTOCOL_VERSION, decodeFrame, encodePong, encodeScreenshot, encodeVideo,
} from './phone-protocol.js';
import { KEY_DELETE, KEY_ENTER } from './scrcpy-protocol.js';
import { CodeGuard, isLoopback, isSameCode } from './session.js';
import { TouchState } from './touch-state.js';
import { LateWatch, VideoGate } from './video.js';

export const CLOSE_REPLACED = 4001;
const CLOSE_NORMAL = 1000;
const CLOSE_GOING_AWAY = 1001;

const MAX_NAME_LENGTH = 40;
const MAX_TYPED_LENGTH = 200;

const VIDEO_PATH = '/video';
const CODE_PATH = '/kode';

const REJECT = {
  400: 'Bad Request',
  401: 'Unauthorized',
  403: 'Forbidden',
  409: 'Conflict',
  426: 'Upgrade Required',
  429: 'Too Many Requests',
};

/**
 * WebSocket untuk HP. Satu HP aktif dalam satu waktu; HP baru dengan kode benar mengambil alih,
 * karena HP yang menyambung ulang sering datang sebelum soket lamanya terlihat putus.
 *
 * Video berjalan di WebSocket kedua milik HP yang sama, supaya gambar yang mengantre tidak menahan
 * jawaban ping. Tanpa [createVideo], HP diberi tahu bahwa server ini tidak punya video.
 *
 * [keyboard] adalah KeyboardWatch; tanpa itu, HP diberi tahu bahwa server ini tidak menerima ketikan.
 *
 * [cableReady] menjawab apakah ada HP yang tercolok lewat adb. Hanya selama itu kode sesinya boleh diminta; lihat
 * #onRequest.
 *
 * Event: "connected"(ip, { name, version, via }), "disconnected"(ip, sengaja), "rejected"(ip, status, detik sampai boleh mencoba lagi),
 * "silent"(jumlah jari), "video"(menyala, alasan berhenti), "replaced"(ip lama, ip baru, lama HP sebelumnya diam dalam ms).
 */
export class PhoneServer extends EventEmitter {
  #phone = null;
  #http;
  #sockets;
  #watch = null;

  constructor({
    code, emulator, createVideo = null, keyboard = null, cableReady = () => false, silentMs = 1500, deadMs = 6000, guard = new CodeGuard(),
  }) {
    super();
    this.code = code;
    this.emulator = emulator;
    this.createVideo = createVideo;
    this.keyboard = keyboard;
    this.cableReady = cableReady;
    this.silentMs = silentMs;
    this.deadMs = deadMs;
    this.guard = guard;

    this.#sockets = new WebSocketServer({ noServer: true, maxPayload: MAX_FRAME_SIZE });
    this.#http = http.createServer((req, res) => this.#onRequest(req, res));
    this.#http.on('upgrade', (req, socket, head) => this.#onUpgrade(req, socket, head));

    emulator.on('status', () => this.#onEmulatorStatus());
    keyboard?.on('open', (open) => {
      if (this.#phone) send(this.#phone.ws, { tipe: 'keyboard', buka: open });
    });
  }

  get connected() {
    return this.#phone !== null;
  }

  /** Jumlah jari yang sedang menempel di MuMu. */
  get activeTouches() {
    return this.#phone?.touches.size ?? 0;
  }

  async listen(port, host = '0.0.0.0') {
    await new Promise((resolve, reject) => {
      this.#http.once('error', reject);
      this.#http.listen(port, host, () => {
        this.#http.off('error', reject);
        resolve();
      });
    });
    this.#watch = setInterval(() => this.#checkSilence(), Math.min(100, this.silentMs / 3));
    return this.#http.address().port;
  }

  async close() {
    clearInterval(this.#watch);
    if (this.#phone) this.#drop(this.#phone, CLOSE_GOING_AWAY, 'server berhenti');
    await new Promise((resolve) => {
      this.#http.close(resolve);
      this.#http.closeAllConnections();
    });
  }

  /**
   * Tombol Kabel USB di HP meminta kode sesi ke sini. Lewat "adb reverse" permintaannya datang dari loopback, yang
   * tidak bisa dipakai perangkat lain di jaringan.
   */
  #onRequest(req, res) {
    if (!isCodeRequest(req)) {
      res.writeHead(404, { 'Content-Type': 'text/plain; charset=utf-8' });
      res.end('Server ML Controller. Sambungkan lewat aplikasi di HP.\n');
      return;
    }
    if (!this.cableReady()) {
      // Dibedakan dari 404, jawaban server sebelum 1.7.0: HP mencoba lagi, bukan meminta kodenya diketik.
      res.writeHead(503);
      res.end();
      return;
    }
    // Kode yang baru diberikan tidak perlu ditebak, jadi salah ketik sebelumnya tidak boleh menahannya.
    this.guard.clear(remoteIp(req));
    res.writeHead(200, { 'Content-Type': 'application/json', 'Cache-Control': 'no-store' });
    res.end(JSON.stringify({ kode: this.code }));
  }

  #onUpgrade(req, socket, head) {
    socket.on('error', () => {}); // HP bisa putus di tengah jabat tangan
    const ip = remoteIp(req);

    let params;
    let isVideo;
    try {
      const url = new URL(req.url, 'http://server');
      params = url.searchParams;
      isVideo = url.pathname === VIDEO_PATH;
    } catch {
      this.#reject(socket, ip, 400);
      return;
    }

    // Peramban selalu mengirim Origin, aplikasi HP tidak. Tanpa ini, halaman web mana pun yang terbuka di PC
    // bisa menebak kode lewat 127.0.0.1, yang blokirnya tidak memanjang.
    if (req.headers.origin !== undefined) {
      this.#reject(socket, ip, 403);
      return;
    }

    const blockedMs = this.guard.blockedFor(ip);
    if (blockedMs > 0) {
      this.#reject(socket, ip, 429, Math.ceil(blockedMs / 1000));
      return;
    }
    if (!isSameCode(params.get('kode'), this.code)) {
      this.guard.fail(ip);
      this.#reject(socket, ip, 401);
      return;
    }
    this.guard.clear(ip);
    if (params.get('v') !== String(PROTOCOL_VERSION)) {
      this.#reject(socket, ip, 426);
      return;
    }

    if (!isVideo) {
      this.#sockets.handleUpgrade(req, socket, head, (ws) => this.#adopt(ws, ip, readPhone(req, params)));
    } else if (this.#phone && this.createVideo) {
      const phone = this.#phone;
      this.#sockets.handleUpgrade(req, socket, head, (ws) => this.#startVideo(phone, ws));
    } else {
      this.#reject(socket, ip, 409);
    }
  }

  #reject(socket, ip, status, waitSeconds = 0) {
    const headers = waitSeconds > 0 ? `Retry-After: ${waitSeconds}\r\n` : '';
    socket.end(`HTTP/1.1 ${status} ${REJECT[status]}\r\n${headers}Connection: close\r\nContent-Length: 0\r\n\r\n`);
    this.emit('rejected', ip, status, waitSeconds);
  }

  #adopt(ws, ip, about) {
    if (this.#phone) {
      this.emit('replaced', this.#phone.ip, ip, performance.now() - this.#phone.lastSeen);
      this.#drop(this.#phone, CLOSE_REPLACED, 'diambil alih HP lain');
    }

    const phone = {
      ws,
      ip,
      touches: new TouchState((action, id, x, y) => this.emulator.touch(action, id, x, y)),
      lastSeen: performance.now(),
      silent: false,
      capturing: false,
      stopVideo: null,
    };
    this.#phone = phone;

    ws.on('error', () => {}); // selalu diikuti "close"
    ws.on('close', (code) => this.#lose(phone, code === CLOSE_NORMAL));
    ws.on('message', (data, isBinary) => {
      if (this.#phone !== phone) return;
      phone.lastSeen = performance.now();
      phone.silent = false;
      if (isBinary) this.#onFrame(phone, data);
      else this.#onText(phone, data.toString());
    });

    send(ws, {
      tipe: 'halo',
      versi: PROTOCOL_VERSION,
      video: this.createVideo !== null,
      keyboard: this.keyboard !== null,
      mumu: this.emulator.describe(),
    });
    // HP yang mengambil alih tidak mendengar kabar yang sudah dikirim ke HP sebelumnya.
    if (this.keyboard?.open) send(ws, { tipe: 'keyboard', buka: true });
    this.emit('connected', ip, about);
  }

  #onFrame(phone, data) {
    const frame = decodeFrame(data);
    if (!frame) {
      phone.ws.close(1002, 'pesan tidak dikenal');
      return;
    }
    if (frame.op === 'ping') {
      phone.ws.send(encodePong(frame.token));
    } else if (frame.op === 'release') {
      phone.touches.releaseAll();
    } else if (this.emulator.ready) {
      for (const item of frame.items) phone.touches.apply(item);
    }
  }

  #onText(phone, text) {
    let message;
    try {
      message = JSON.parse(text);
    } catch {
      return;
    }
    if (message?.tipe === 'screenshot') this.#sendScreenshot(phone);
    else if (message?.tipe === 'ketik') this.#type(message);
    else if (message?.tipe === 'hapus') this.emulator.pressKey(KEY_DELETE);
  }

  #type({ teks, enter }) {
    if (typeof teks === 'string') this.emulator.type(teks.replace(/[^ -~]/g, '').slice(0, MAX_TYPED_LENGTH));
    if (enter === true) this.emulator.pressKey(KEY_ENTER);
  }

  async #sendScreenshot(phone) {
    if (phone.capturing) return;
    phone.capturing = true;
    try {
      const png = await this.emulator.screenshot();
      if (phone.ws.readyState === phone.ws.OPEN) phone.ws.send(encodeScreenshot(png));
    } catch (error) {
      send(phone.ws, { tipe: 'screenshot_gagal', pesan: error.message });
    } finally {
      phone.capturing = false;
    }
  }

  /** Satu proses video untuk satu penonton; membuka lagi menggantikan yang lama. */
  #startVideo(phone, ws) {
    phone.stopVideo?.();
    const video = this.createVideo();
    const gate = new VideoGate();
    const watch = new LateWatch();
    const reportLate = (episode) => {
      if (episode) this.emit('late', episode);
    };
    let stopped = false;

    const stop = (reason = null) => {
      if (stopped) return;
      stopped = true;
      if (phone.stopVideo === stop) phone.stopVideo = null;
      video.stop();
      reportLate(watch.end());
      if (reason) send(ws, { tipe: 'video_gagal', pesan: reason });
      ws.close(CLOSE_NORMAL);
      this.emit('video', false, reason, { usual: watch.percentile(0.5), slow: watch.percentile(0.99) });
    };
    phone.stopVideo = stop;

    ws.on('error', () => {}); // selalu diikuti "close"
    ws.on('close', () => stop());
    video.on('size', ({ width, height }) => send(ws, { tipe: 'video', lebar: width, tinggi: height }));
    video.on('packet', (packet) => {
      if (stopped || ws.readyState !== ws.OPEN) return;
      if (packet.config) {
        this.emit('screen');
      } else {
        reportLate(watch.add(packet.capturedAt));
        this.emit('delay', watch.late);
      }
      if (gate.admits(packet, ws.bufferedAmount)) ws.send(encodeVideo(packet));
    });
    video.on('end', (reason) => stop(reason));

    if (!this.emulator.ready) {
      stop('MuMu belum tersambung');
      return;
    }
    this.emit('video', true, null);
    video.start();
  }

  #onEmulatorStatus() {
    const phone = this.#phone;
    if (!phone) return;
    // Sesi MuMu berikutnya menulis ulang berkas scrcpy-server, jadi tidak boleh ada yang masih memakainya.
    if (!this.emulator.ready) phone.stopVideo?.('Sambungan ke MuMu terputus');
    if (!this.emulator.ready && phone.touches.forget() > 0) send(phone.ws, { tipe: 'lepas' });
    send(phone.ws, { tipe: 'mumu', ...this.emulator.describe() });
  }

  /**
   * Kabel dicabut atau WiFi hilang tidak langsung menutup TCP. HP mengirim ping tiap 0,5 detik,
   * jadi diam lebih lama dari itu dianggap putus dan semua jari dilepas.
   */
  #checkSilence() {
    const phone = this.#phone;
    if (!phone) return;
    const quietMs = performance.now() - phone.lastSeen;
    if (quietMs > this.deadMs) {
      phone.ws.terminate();
    } else if (quietMs > this.silentMs && !phone.silent) {
      phone.silent = true;
      const released = phone.touches.releaseAll();
      if (released > 0) {
        send(phone.ws, { tipe: 'lepas' });
        this.emit('silent', released);
      }
    }
  }

  #drop(phone, code, reason) {
    phone.touches.releaseAll();
    this.#phone = null;
    phone.stopVideo?.();
    phone.ws.close(code, reason);
    setTimeout(() => phone.ws.terminate(), 1000).unref();
  }

  #lose(phone, clean) {
    phone.touches.releaseAll();
    const current = this.#phone === phone;
    if (current) this.#phone = null;
    phone.stopVideo?.();
    if (current) this.emit('disconnected', phone.ip, clean);
  }
}

function remoteIp(req) {
  return (req.socket.remoteAddress ?? '').replace(/^::ffff:/, '');
}

/**
 * Halaman web yang terbuka di PC juga datang dari loopback. Header khusus dan Origin menahan halaman dari situs lain,
 * dan Host menahan situs yang namanya diarahkan ke 127.0.0.1.
 */
function isCodeRequest(req) {
  return req.method === 'GET' && req.url === CODE_PATH
    && isLoopback(remoteIp(req))
    && /^(127\.0\.0\.1|localhost)(:\d+)?$/i.test(req.headers.host ?? '')
    && req.headers['x-ml-controller'] !== undefined
    && req.headers.origin === undefined;
}

/**
 * Nama HP dan versi aplikasinya, yang baru dikirim sejak 1.5.0; null kalau tidak ada. [via] adalah alamat PC yang
 * dipakai HP itu, jadi ketahuan lewat jaringan yang mana.
 */
function readPhone(req, params) {
  const name = (params.get('hp') ?? '').replace(/\p{C}/gu, '').trim().slice(0, MAX_NAME_LENGTH);
  const version = params.get('app') ?? '';
  return {
    name: name || null,
    version: /^\d{1,4}(\.\d{1,4}){1,3}$/.test(version) ? version : null,
    via: (req.socket.localAddress ?? '').replace(/^::ffff:/, ''),
  };
}

function send(ws, message) {
  if (ws.readyState === ws.OPEN) ws.send(JSON.stringify(message));
}
