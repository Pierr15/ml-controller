import { EventEmitter } from 'node:events';

import { launchScrcpy } from './scrcpy-session.js';

const CODEC_H264 = 0x68323634; // "h264"
const STREAM_HEADER_SIZE = 12; // codec, lebar, tinggi (Streamer.writeVideoHeader)
const PACKET_HEADER_SIZE = 12; // tanda + pts, panjang (Streamer.writeFrameMeta)
const FLAG_CONFIG = 0x80;
const FLAG_KEY = 0x40;
const PTS_MASK = (1n << 62n) - 1n; // mikrodetik, jam MuMu

const BIT_RATE = 8_000_000;
/**
 * MuMu hanya punya encoder software. Dengan complexity bawaannya, 1280×720 60 fps tidak terkejar dan
 * gambarnya telat ratusan milidetik; dengan 0 telatnya sekitar 25 ms.
 *
 * Tanpa batas mutu (qp-min), encoder menghabiskan jatah datanya untuk detail yang tidak terlihat: gambar
 * kuncinya 260 KB, dan shop yang terbuka membuat lonjakan yang telat sampai 235 ms. Dengan 24, sekitar
 * 85 KB dan paling lama 60 ms.
 */
const CODEC_OPTIONS = 'complexity:int=0,video-qp-min:int=24';

/**
 * Gambar yang tertahan selama ini berarti sambungan ke HP tidak mengejar. Sendatan yang lebih singkat dibiarkan:
 * HP mengejarnya dalam sepersekian detik, sedangkan membuang gambar berarti berhenti sampai gambar kunci berikutnya.
 */
const MAX_LAG_MS = 500;

const SCREEN_FPS = 60;
const CLOCK_DRIFT = 0.0002;
/** Layar yang diam tidak mengirim gambar; jeda selama ini bukan bagian dari keterlambatan. */
const PAUSE_MS = 250;
const MAX_COUNTED_MS = 2000;

/** Memotong aliran video scrcpy menjadi paket H.264. */
export class VideoParser {
  #pending = Buffer.alloc(0);
  #started = false;

  constructor({ onSize, onPacket }) {
    this.onSize = onSize;
    this.onPacket = onPacket;
  }

  push(chunk) {
    this.#pending = this.#pending.length ? Buffer.concat([this.#pending, chunk]) : chunk;
    if (!this.#started && !this.#readStreamHeader()) return;

    while (this.#pending.length >= PACKET_HEADER_SIZE) {
      const end = PACKET_HEADER_SIZE + this.#pending.readUInt32BE(8);
      if (this.#pending.length < end) return;
      const flags = this.#pending[0];
      const capturedAt = Number(this.#pending.readBigUInt64BE(0) & PTS_MASK) / 1000;
      const data = this.#pending.subarray(PACKET_HEADER_SIZE, end);
      this.#pending = this.#pending.subarray(end);
      this.onPacket({ config: (flags & FLAG_CONFIG) !== 0, key: (flags & FLAG_KEY) !== 0, capturedAt, data });
    }
  }

  #readStreamHeader() {
    if (this.#pending.length < 4) return false;
    // Kalau encoder gagal disiapkan, scrcpy-server hanya mengirim angka 0 atau 1 di sini.
    if (this.#pending.readUInt32BE(0) !== CODEC_H264) throw new Error('MuMu tidak bisa membuat video H.264');
    if (this.#pending.length < STREAM_HEADER_SIZE) return false;
    const size = { width: this.#pending.readUInt32BE(4), height: this.#pending.readUInt32BE(8) };
    this.#pending = this.#pending.subarray(STREAM_HEADER_SIZE);
    this.#started = true;
    this.onSize(size);
    return true;
  }
}

/**
 * Memilih paket yang dikirim ke HP. Setiap gambar H.264 bergantung pada gambar sebelumnya, jadi
 * begitu ada yang dibuang, sisanya ikut dibuang sampai gambar kunci berikutnya.
 */
export class VideoGate {
  #waiting = false;

  /** Paket yang mungkin masih mengantre: jumlah byte sampai akhir paket itu, dan kapan dikirim. */
  #sent = [];
  #total = 0;

  constructor(maxLagMs = MAX_LAG_MS) {
    this.maxLagMs = maxLagMs;
  }

  /** [backlog] adalah jumlah byte yang masih mengantre ke HP, [now] dalam milidetik. */
  admits(packet, backlog, now = performance.now()) {
    const delivered = this.#total - backlog;
    while (this.#sent.length > 0 && this.#sent[0].end <= delivered) this.#sent.shift();
    const lag = this.#sent.length > 0 ? now - this.#sent[0].at : 0;

    if (!packet.config) {
      if (lag > this.maxLagMs) this.#waiting = true;
      else if (packet.key) this.#waiting = false;
      if (this.#waiting) return false;
    }
    this.#total += packet.data.length;
    this.#sent.push({ end: this.#total, at: now });
    return true;
  }
}

/**
 * Menemukan gambar yang telat tanpa berhenti: encoder MuMu tertinggal, jadi videonya mulus tapi semua yang terlihat
 * sudah lewat, dan tombol terasa lambat. Jam MuMu dan PC berbeda, jadi patokannya perjalanan tercepat sejauh ini,
 * yang dinaikkan pelan sekali untuk mengikuti pergeseran kedua jam.
 */
export class LateWatch {
  #fastest = Infinity;
  #previous = 0;
  #since = null;
  #last = 0;
  #worst = 0;

  /** Keterlambatan gambar terakhir, dalam milidetik. */
  late = 0;

  /** Jumlah gambar untuk setiap milidetik keterlambatan. */
  #counts = [];
  #total = 0;

  constructor({ lateMs = 60, minMs = 300, reportMs = 10_000 } = {}) {
    this.lateMs = lateMs;
    this.minMs = minMs;
    this.reportMs = reportMs;
  }

  /**
   * Mengembalikan { durationMs, worstMs } begitu keterlambatan yang cukup lama berakhir, dan setiap [reportMs] selama
   * masih berlangsung. Selain itu null.
   */
  add(capturedAt, now = performance.now()) {
    const trip = now - capturedAt;
    this.#fastest = Math.min(trip, this.#fastest + (now - this.#previous) * CLOCK_DRIFT);
    this.#previous = now;
    const late = trip - this.#fastest;
    this.late = late;
    const slot = Math.min(Math.round(late), MAX_COUNTED_MS);
    this.#counts[slot] = (this.#counts[slot] ?? 0) + 1;
    this.#total += 1;

    const over = late <= this.lateMs || now - this.#last > PAUSE_MS || now - this.#since >= this.reportMs;
    const episode = over ? this.end() : null;
    if (late > this.lateMs) {
      this.#since ??= now;
      this.#last = now;
      this.#worst = Math.max(this.#worst, late);
    }
    return episode;
  }

  /** Keterlambatan yang tidak dilampaui oleh [share] bagian gambar, dalam milidetik. Null kalau belum ada gambar. */
  percentile(share) {
    let left = this.#total * share;
    for (let ms = 0; ms < this.#counts.length; ms++) {
      left -= this.#counts[ms] ?? 0;
      if (left <= 0) return this.#total === 0 ? null : ms;
    }
    return null;
  }

  /** Tutup keterlambatan yang masih berlangsung, misalnya karena videonya dimatikan. */
  end() {
    if (this.#since === null) return null;
    const episode = { durationMs: this.#last - this.#since, worstMs: this.#worst };
    this.#since = null;
    this.#worst = 0;
    return episode.durationMs >= this.minMs ? episode : null;
  }
}

/**
 * Layar MuMu sudah 60 Hz, jadi 60 berarti tanpa batas. Pembatas Android membagi waktu menjadi petak kaku 1/fps detik
 * dan membuang gambar kedua di petak yang sama, yaitu yang lebih baru. Pada 60 petaknya bergeser pelan terhadap irama
 * layar, sehingga di sebagian waktu banyak gambar hilang dan HP terasa telat.
 */
function fpsLimit(fps) {
  return fps < SCREEN_FPS ? [`max_fps=${fps}`] : [];
}

/** Jalankan scrcpy-server khusus video. Gambarnya baru dibuat setelah ada yang menyambung. */
export function launchVideo({ adb, size, fps }) {
  return launchScrcpy({
    adb,
    options: [
      'video=true', 'audio=false', 'control=false', 'video_codec=h264',
      `max_size=${size}`, ...fpsLimit(fps), `video_bit_rate=${BIT_RATE}`,
      // Encoder menghitung jaraknya dalam gambar pada 60 fps; dengan begini gambar kunci tetap datang tiap detik.
      `video_codec_options=i-frame-interval:float=${fps / SCREEN_FPS},${CODEC_OPTIONS}`,
    ],
  });
}

/**
 * Satu proses video yang sudah jalan dan tinggal disambung. Menjalankannya dari awal butuh sekitar 0,7 detik,
 * dan itu terasa setiap kali Layar ML dibuka untuk belanja; menyambung ke yang sudah siap hanya 0,2 detik.
 * Selama menunggu, prosesnya tidak memakai CPU.
 */
export class VideoStandby {
  #waiting = null;

  /** [launch] menjalankan proses baru, lihat launchVideo(). */
  constructor(launch) {
    this.launch = launch;
  }

  /** Boleh dipanggil berulang; proses yang ternyata sudah mati diganti. */
  async prepare() {
    const waiting = this.#waiting;
    if (waiting) {
      const ready = await waiting;
      if (ready?.alive || this.#waiting !== waiting) return;
      ready?.discard();
    }
    this.#waiting = this.launch().catch(() => null);
  }

  /** Proses yang siap, atau yang baru kalau belum ada atau sudah mati. */
  async take() {
    const waiting = this.#waiting;
    this.#waiting = null;
    const ready = await waiting;
    if (ready?.alive) return ready;
    ready?.discard();
    return this.launch();
  }

  async drop() {
    const waiting = this.#waiting;
    this.#waiting = null;
    await (await waiting)?.discard();
  }
}

/**
 * Layar MuMu sebagai video H.264, dari proses scrcpy-server yang terpisah dari sentuhan supaya
 * kegagalan encoder tidak memutus kontrol. Hidup selama ada yang menonton.
 *
 * Event: "size"({ width, height }), "packet"({ config, key, data }), "end"(alasan, null kalau dihentikan).
 */
export class VideoStream extends EventEmitter {
  #abort = new AbortController();

  /** [launch] mengembalikan proses scrcpy-server yang siap disambung. */
  constructor(launch) {
    super();
    this.launch = launch;
  }

  start() {
    this.#run().then(
      () => 'Video dari MuMu terputus',
      (error) => error.message,
    ).then((reason) => this.emit('end', this.#abort.signal.aborted ? null : reason));
  }

  stop() {
    this.#abort.abort();
  }

  async #run() {
    const { signal } = this.#abort;
    let problem = null;
    let opened = null;
    const parser = new VideoParser({
      onSize: (size) => this.emit('size', size),
      onPacket: (packet) => this.emit('packet', packet),
    });
    const onData = (chunk) => {
      if (problem || signal.aborted) return;
      try {
        parser.push(chunk);
      } catch (error) {
        problem = error;
        opened?.socket.destroy();
      }
    };

    opened = await (await this.launch()).connect({ signal, onData });
    const { socket, server } = opened;
    try {
      if (!problem && !signal.aborted && !socket.destroyed) {
        await new Promise((resolve) => {
          socket.once('close', resolve);
          signal.addEventListener('abort', () => socket.destroy(), { once: true });
        });
      }
    } finally {
      socket.destroy();
      server.kill();
    }
    if (problem) throw problem;
  }
}
