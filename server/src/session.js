import { randomInt, timingSafeEqual } from 'node:crypto';

// Tanpa 0/O, 1/I/L supaya tidak tertukar saat diketik manual di HP.
const ALPHABET = '23456789ABCDEFGHJKMNPQRSTUVWXYZ';
const CODE_LENGTH = 6;

export function makeSessionCode() {
  return Array.from({ length: CODE_LENGTH }, () => ALPHABET[randomInt(ALPHABET.length)]).join('');
}

export function isSameCode(given, expected) {
  const a = Buffer.from(String(given ?? '').trim().toUpperCase());
  const b = Buffer.from(expected);
  return a.length === b.length && timingSafeEqual(a, b);
}

/** Menahan alamat yang berkali-kali salah kode, supaya kode 6 huruf tidak bisa ditebak paksa. */
export class CodeGuard {
  #failures = new Map();

  constructor({ maxFailures = 5, blockMs = 30_000, now = Date.now } = {}) {
    this.maxFailures = maxFailures;
    this.blockMs = blockMs;
    this.now = now;
  }

  /** Sisa waktu blokir dalam milidetik, 0 kalau boleh mencoba. */
  blockedFor(ip) {
    const entry = this.#failures.get(ip);
    if (!entry) return 0;
    const left = entry.last + this.blockMs - this.now();
    if (left <= 0) {
      this.#failures.delete(ip);
      return 0;
    }
    return entry.count >= this.maxFailures ? left : 0;
  }

  fail(ip) {
    const entry = this.#failures.get(ip) ?? { count: 0, last: 0 };
    entry.count += 1;
    entry.last = this.now();
    this.#failures.set(ip, entry);
  }

  clear(ip) {
    this.#failures.delete(ip);
  }
}
