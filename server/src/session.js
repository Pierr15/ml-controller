import { randomInt, timingSafeEqual } from 'node:crypto';

const CODE_LENGTH = 4;
const MINUTE = 60_000;

/** Hanya angka, supaya cepat diketik di HP. Selalu teks: nol di depan ikut dihitung. */
export function makeSessionCode() {
  return String(randomInt(10 ** CODE_LENGTH)).padStart(CODE_LENGTH, '0');
}

export function isSessionCode(text) {
  return typeof text === 'string' && text.length === CODE_LENGTH && /^\d+$/.test(text);
}

export function isSameCode(given, expected) {
  const a = Buffer.from(String(given ?? '').trim().toUpperCase());
  const b = Buffer.from(expected);
  return a.length === b.length && timingSafeEqual(a, b);
}

/**
 * Menahan alamat yang berkali-kali salah kode, karena 4 angka hanya punya 10.000 kemungkinan.
 * Menunggu sebentar tidak menghapus hitungan; kalau dihapus, "4 salah, tunggu, ulangi" tidak
 * pernah diblokir. Hitungan hilang oleh kode benar, atau setelah [forgetAfterMs] tanpa salah.
 */
export class CodeGuard {
  #entries = new Map();

  /** [blockStepsMs]: lama blokir pertama, kedua, dan seterusnya; yang terakhir dipakai terus. */
  constructor({
    maxFailures = 5,
    blockStepsMs = [0.5 * MINUTE, MINUTE, 2 * MINUTE, 4 * MINUTE, 8 * MINUTE, 10 * MINUTE],
    forgetAfterMs = 60 * MINUTE,
    now = Date.now,
  } = {}) {
    this.maxFailures = maxFailures;
    this.blockStepsMs = blockStepsMs;
    this.forgetAfterMs = forgetAfterMs;
    this.now = now;
  }

  /** Sisa waktu blokir dalam milidetik, 0 kalau boleh mencoba. */
  blockedFor(ip) {
    const entry = this.#recall(ip);
    return entry ? Math.max(0, entry.blockedUntil - this.now()) : 0;
  }

  fail(ip) {
    if (this.blockedFor(ip) > 0) return;
    const now = this.now();
    const entry = this.#recall(ip) ?? { failures: 0, blocks: 0, blockedUntil: 0, forgetAt: 0 };
    entry.failures += 1;
    entry.forgetAt = now + this.forgetAfterMs;
    if (entry.failures >= this.maxFailures) {
      entry.blockedUntil = now + this.#blockMs(ip, entry.blocks);
      entry.forgetAt = entry.blockedUntil + this.forgetAfterMs;
      entry.blocks += 1;
      entry.failures = 0;
    }
    this.#entries.set(ip, entry);
  }

  clear(ip) {
    this.#entries.delete(ip);
  }

  /**
   * Semua HP lewat USB debugging datang dari loopback, jadi blokir panjang akan ikut menahan HP
   * yang tidak salah. Perangkat lain di jaringan tidak bisa datang dari alamat itu.
   */
  #blockMs(ip, blocks) {
    const step = isLoopback(ip) ? 0 : Math.min(blocks, this.blockStepsMs.length - 1);
    return this.blockStepsMs[step];
  }

  #recall(ip) {
    const entry = this.#entries.get(ip);
    if (!entry || this.now() < entry.forgetAt) return entry;
    this.#entries.delete(ip);
    return undefined;
  }
}

export function isLoopback(ip) {
  return ip === '::1' || /^(::ffff:)?127\./.test(ip);
}
