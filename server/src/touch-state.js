import { ACTION_DOWN, ACTION_MOVE, ACTION_UP, MAX_POINTERS } from './scrcpy-protocol.js';

/**
 * Catatan jari yang sedang menempel di MuMu.
 *
 * scrcpy-server membuat pointer baru untuk id apa pun yang belum dikenal, juga pada pesan geser
 * dan angkat. Karena itu hanya urutan turun → geser → angkat yang boleh lewat.
 */
export class TouchState {
  #active = new Map();
  #inject;

  /** @param {(action: number, id: number, x: number, y: number) => void} inject */
  constructor(inject) {
    this.#inject = inject;
  }

  get size() {
    return this.#active.size;
  }

  apply({ action, id, x, y }) {
    const held = this.#active.get(id);

    if (action === ACTION_DOWN) {
      if (held) this.#release(id, held);
      if (this.#active.size >= MAX_POINTERS) return;
      this.#active.set(id, { x, y });
      this.#inject(ACTION_DOWN, id, x, y);
      return;
    }

    if (!held) return;

    if (action === ACTION_MOVE) {
      if (held.x === x && held.y === y) return;
      held.x = x;
      held.y = y;
      this.#inject(ACTION_MOVE, id, x, y);
    } else if (action === ACTION_UP) {
      this.#release(id, { x, y });
    }
  }

  /** Angkat semua jari di posisi terakhirnya. Mengembalikan jumlah jari yang dilepas. */
  releaseAll() {
    const count = this.#active.size;
    for (const [id, at] of [...this.#active]) this.#release(id, at);
    return count;
  }

  /** Kosongkan catatan tanpa mengirim apa pun, untuk saat sambungan ke MuMu sudah hilang. */
  forget() {
    const count = this.#active.size;
    this.#active.clear();
    return count;
  }

  #release(id, { x, y }) {
    this.#active.delete(id);
    this.#inject(ACTION_UP, id, x, y);
  }
}
