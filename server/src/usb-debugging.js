import { setTimeout as sleep } from 'node:timers/promises';

/** HP ini sendiri. Lewat "adb reverse", port server di PC muncul di alamat ini di HP. */
export const DEBUG_ADDRESS = '127.0.0.1';

/**
 * Jembatan untuk HP yang tercolok dengan USB debugging menyala: portnya diteruskan adb lewat kabel, jadi
 * HP bisa menyambung tanpa tethering, WiFi, atau izin Windows Firewall.
 */
export class UsbDebugging {
  /** Nomor seri HP yang sudah dipasangi jembatan. */
  #bridged = new Set();
  #refreshing = null;

  constructor({ adb, port }) {
    this.adb = adb;
    this.port = port;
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
    const phones = parseDevices(await this.adb.run(['devices']))
      .filter(({ serial, state }) => state === 'device' && isCable(serial) && serial !== this.adb.serial)
      .map(({ serial }) => serial);

    for (const serial of this.#bridged) if (!phones.includes(serial)) this.#bridged.delete(serial);
    // Dipasang setiap kali: kabel yang dicabut atau adb yang dimulai ulang menghapusnya tanpa memberi tahu,
    // dan memasang jembatan yang masih ada tidak mengubah apa pun.
    for (const serial of phones) {
      try {
        await this.adb.run(['-s', serial, 'reverse', `tcp:${this.port}`, `tcp:${this.port}`]);
        this.#bridged.add(serial);
      } catch {
        this.#bridged.delete(serial);
      }
    }
  }

  async close() {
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
