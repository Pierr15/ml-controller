import { monitorEventLoopDelay } from 'node:perf_hooks';

const LATE_MS = 30;
/** Layar yang diam tidak mengirim gambar; jeda selama ini memutus hitungan beruntun. */
const PAUSE_MS = 250;
const LOOP_STEP_MS = 10;

/**
 * Ringkasan keterlambatan gambar tiap [everyMs] selama video menyala. Angka untuk seluruh sesi menyembunyikan
 * lonjakan sesaat, padahal itu yang terasa. Jeda putaran Node sampai sekitar 20 ms wajar: timer Windows memang kasar.
 */
export class DelayLog {
  #late = [];
  #since = null;
  #last = 0;
  #runStart = null;
  #longestRun = 0;
  #loop = monitorEventLoopDelay({ resolution: LOOP_STEP_MS });

  constructor(write, everyMs = 10_000) {
    this.write = write;
    this.everyMs = everyMs;
    this.#loop.enable();
  }

  /** [late] adalah keterlambatan satu gambar dalam milidetik. */
  add(late, now = performance.now()) {
    if (this.#since === null) {
      this.#since = now;
      this.#loop.reset();
    }
    if (now - this.#last > PAUSE_MS) this.#runStart = null;
    this.#last = now;
    this.#late.push(late);
    if (late > LATE_MS) {
      this.#runStart ??= now;
      this.#longestRun = Math.max(this.#longestRun, now - this.#runStart);
    } else {
      this.#runStart = null;
    }
    if (now - this.#since >= this.everyMs) this.#flush(now);
  }

  /** Videonya dimatikan: tulis sisanya, dan jangan campur dengan video berikutnya. */
  end() {
    if (this.#late.length > 1) this.#flush(this.#last);
    this.#late = [];
    this.#since = null;
    this.#runStart = null;
    this.#longestRun = 0;
  }

  #flush(now) {
    const sorted = this.#late.sort((a, b) => a - b);
    const at = (share) => Math.round(sorted[Math.floor((sorted.length - 1) * share)]);
    const fps = Math.round((sorted.length * 1000) / (now - this.#since));
    this.write(`${fps} fps, telat p50 ${at(0.5)} p95 ${at(0.95)} maks ${at(1)} ms, `
      + `beruntun di atas ${LATE_MS} ms: ${Math.round(this.#longestRun)} ms, jeda putaran Node ${Math.max(0, Math.round(this.#loop.max / 1e6) - LOOP_STEP_MS)} ms`);
    this.#loop.reset();
    this.#late = [];
    this.#since = now;
    this.#longestRun = 0;
  }
}
