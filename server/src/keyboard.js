import { EventEmitter } from 'node:events';

/**
 * Dijalankan di MuMu. Android 14 ke atas mencatat setiap permintaan membuka dan menutup keyboard di logcat, jadi
 * keadaannya cukup ditanyakan saat ada catatan baru, tanpa adb.exe berkala yang menahan sentuhan dan gambar.
 *
 * Permintaan membuka selalu dilaporkan walaupun keyboard-nya sudah terbuka: kolom yang diketuk lagi berarti pemakai
 * ingin mengetik lagi setelah menutup keyboard di HP.
 */
const WATCH_SCRIPT = [
  'logcat -b main -T 1 -v raw -s ImeTracker:I | {',
  'last=;',
  'look() { sleep 0.1; now=$(dumpsys input_method 2>/dev/null | grep -m1 -o mInputShown=[a-z]*);',
  '[ x$now = x$last ] || { last=$now; echo $now; }; };',
  'look;',
  'while read -r line; do case $line in',
  '*:\\ onRequestShow*) last=; look;;',
  '*:\\ onRequestHide*|*:\\ onShown*|*:\\ onHidden*) look;;',
  'esac; done; }',
].join(' ');

/**
 * Mengikuti apakah aplikasi di MuMu sedang meminta keyboard, antara start() dan stop(). Mengirim event "open"(terbuka).
 *
 * Di MuMu dengan Android 12 catatannya tidak ada, jadi hanya keadaan saat start() yang terbaca.
 */
export class KeyboardWatch extends EventEmitter {
  #process = null;
  #timer = null;
  #waitMs;

  /** Keyboard di MuMu sedang diminta. */
  open = false;

  constructor({ adb, retryMs = 2000, maxRetryMs = 60_000 }) {
    super();
    this.adb = adb;
    this.retryMs = retryMs;
    this.maxRetryMs = maxRetryMs;
    this.#waitMs = retryMs;
  }

  start() {
    if (this.#process || this.#timer) return;
    this.#waitMs = this.retryMs;
    this.#launch();
  }

  stop() {
    clearTimeout(this.#timer);
    this.#timer = null;
    const running = this.#process;
    this.#process = null;
    this.open = false;
    running?.kill();
  }

  #launch() {
    this.#timer = null;
    const running = this.adb.spawnShell([WATCH_SCRIPT]);
    this.#process = running;
    let rest = '';
    running.stdout.on('data', (chunk) => {
      const lines = (rest + chunk).split('\n');
      rest = lines.pop();
      if (this.#process === running) lines.forEach((line) => this.#read(line.trim()));
    });
    running.stderr.on('data', () => {}); // harus dikuras supaya prosesnya tidak tertahan
    const ended = () => {
      if (this.#process === running) this.#retry();
    };
    running.once('error', ended);
    running.once('exit', ended);
  }

  #read(line) {
    const open = line === 'mInputShown=true';
    if (!open && !this.open) return;
    this.#waitMs = this.retryMs;
    this.open = open;
    this.emit('open', open);
  }

  /** Jedanya memanjang, karena proses yang selalu langsung mati sama buruknya dengan adb berkala. */
  #retry() {
    this.#process = null;
    this.#timer = setTimeout(() => this.#launch(), this.#waitMs);
    this.#timer.unref?.();
    this.#waitMs = Math.min(this.#waitMs * 2, this.maxRetryMs);
  }
}
